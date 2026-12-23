package halwarsing.net.halchatandroid.main;

import androidx.annotation.NonNull;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Загрузка одного файла напрямую в S3: HalDrive по WebSocket выдаёт ссылку (uploadStart), файл уходит PUT-запросом мимо HalDrive,
 * затем HalDrive проверяет его и записывает (uploadFinish). Загрузка на сервере не привязана к соединению, поэтому на каждый запрос свой сокет.
 * Ссылка даёт право записи: в логи её не писать
 */
class HalDriveUploader {
    private static final String WS_URL="wss://haldrive.halwarsing.net/ws/";
    private static final long WS_TIMEOUT_MS=120_000;
    private static final int MAX_ATTEMPTS=5;
    private static final long RETRY_MS=2_000; // умножается на номер попытки
    private static final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();

    private final OkHttpClient client;
    private final String codeUser;
    private final File file;
    private final String contentType;
    private final ProgressRequestBody.ProgressCallback listener;
    private final CompletableFuture<JSONObject> result=new CompletableFuture<>();
    private volatile Call putCall;

    //Сервер отказал: повторять бесполезно
    static class UploadException extends IOException {
        final int errorCode;
        final boolean isTooLarge;

        UploadException(String message,int errorCode) {
            super(message);
            this.errorCode=errorCode;
            this.isTooLarge=errorCode==413||"bad_size".equals(message);
        }
    }

    HalDriveUploader(OkHttpClient client,String codeUser,File file,String contentType,ProgressRequestBody.ProgressCallback listener) {
        //S3 отвечает только после приёма всего файла
        this.client=client.newBuilder().readTimeout(2,TimeUnit.MINUTES).writeTimeout(1,TimeUnit.MINUTES).build();
        this.codeUser=codeUser;
        this.file=file;
        this.contentType="*/*".equals(contentType)?"application/octet-stream":contentType;
        this.listener=listener;
    }

    /**
     * Загружает файл в папку чата
     *
     * @param chatId ID чата
     * @return Future с данными файла HalDrive (id, name). Отмена Future прерывает загрузку, отказ сервера - UploadException
     */
    CompletableFuture<JSONObject> start(long chatId) {
        result.whenComplete((data,error)->{
            Call call=putCall;
            if(result.isCancelled()&&call!=null)call.cancel();
        });
        JSONObject start=new JSONObject();
        try {
            start.put("action","uploadStart").put("name",file.getName()).put("size",file.length()).put("contentType",contentType)
                    .put("generateName",true).put("chatId",String.valueOf(chatId)).put("systemType",1).put("publicType",1);
        } catch(JSONException e) {
            result.completeExceptionally(e);
            return result;
        }

        retry(()->request(start,"uploadReady")).thenCompose(ready->{
            JSONObject finish=new JSONObject();
            try {
                finish.put("action","uploadFinish").put("uploadId",ready.getString("uploadId"));
            } catch(JSONException e) {
                throw new CompletionException(e);
            }
            String url=ready.optString("uploadUrl");
            return retry(()->put(url)).thenCompose(v->retry(()->request(finish,"uploadDone")));
        }).whenComplete((done,error)->{
            if(error==null)result.complete(done.optJSONObject("data"));
            else result.completeExceptionally(error instanceof CompletionException&&error.getCause()!=null?error.getCause():error);
        });
        return result;
    }

    private <T> CompletableFuture<T> retry(Supplier<CompletableFuture<T>> step) {
        CompletableFuture<T> out=new CompletableFuture<>();
        attempt(step,out,1);
        return out;
    }

    //Обрыв сети и смена Wi-Fi/мобильной: шаг повторяется, отказ сервера - нет
    private <T> void attempt(Supplier<CompletableFuture<T>> step,CompletableFuture<T> out,int num) {
        if(result.isDone()) {
            out.cancel(false);
            return;
        }
        step.get().whenComplete((value,error)->{
            if(error==null)out.complete(value);
            else if(error instanceof UploadException||num>=MAX_ATTEMPTS||result.isDone())out.completeExceptionally(error);
            else timer.schedule(()->attempt(step,out,num+1),RETRY_MS*num,TimeUnit.MILLISECONDS);
        });
    }

    /**
     * Один запрос к WebSocket HalDrive: соединение, вход, запрос, ответ
     *
     * @param data Запрос с action
     * @param answer action успешного ответа
     * @return Future с ответом
     */
    private CompletableFuture<JSONObject> request(JSONObject data,String answer) {
        CompletableFuture<JSONObject> future=new CompletableFuture<>();
        String reqId=UUID.randomUUID().toString();
        String auth,message;
        try {
            auth=new JSONObject().put("action","auth").put("token",codeUser).toString();
            message=data.put("reqId",reqId).toString();
        } catch(JSONException e) {
            future.completeExceptionally(e);
            return future;
        }

        WebSocket ws=client.newWebSocket(new Request.Builder().url(WS_URL).build(),new WebSocketListener() {
            @Override
            public void onOpen(@NonNull WebSocket webSocket,@NonNull Response response) {
                webSocket.send(auth);
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket,@NonNull String text) {
                //pong - вход выполнен
                if(text.equals("pong")) {
                    webSocket.send(message);
                    return;
                }
                JSONObject json;
                try {
                    json=new JSONObject(text);
                } catch(JSONException e) {
                    return;
                }
                String action=json.optString("action");
                boolean isError=action.equals("uploadError")||action.equals("serverError");
                if(isError&&(json.isNull("reqId")||reqId.equals(json.optString("reqId")))) {
                    future.completeExceptionally(new UploadException(json.optString("error"),json.optInt("errorCode")));
                } else if(action.equals(answer)&&reqId.equals(json.optString("reqId"))) {
                    future.complete(json);
                }
            }

            @Override
            public void onClosing(@NonNull WebSocket webSocket,int code,@NonNull String reason) {
                webSocket.close(1000,null);
                future.completeExceptionally(new IOException("WebSocket closed: "+code));
            }

            @Override
            public void onFailure(@NonNull WebSocket webSocket,@NonNull Throwable t,Response response) {
                future.completeExceptionally(t);
            }
        });
        ScheduledFuture<?> timeout=timer.schedule(()->future.completeExceptionally(new TimeoutException("HalDrive WebSocket timeout")),WS_TIMEOUT_MS,TimeUnit.MILLISECONDS);
        future.whenComplete((json,error)->{
            timeout.cancel(false);
            if(error==null)ws.close(1000,null);
            else ws.cancel();
        });
        return future;
    }

    /**
     * Отправляет файл в S3. Content-Type должен совпадать с указанным в uploadStart
     *
     * @param url Подписанная ссылка
     * @return Future, завершается после приёма файла
     */
    private CompletableFuture<Void> put(String url) {
        CompletableFuture<Void> future=new CompletableFuture<>();
        Call call=client.newCall(new Request.Builder().url(url).put(new ProgressRequestBody(file,contentType,listener)).build());
        putCall=call;
        if(result.isCancelled())call.cancel();
        call.enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call,@NonNull IOException e) {
                future.completeExceptionally(e);
            }

            @Override
            public void onResponse(@NonNull Call call,@NonNull Response response) {
                int code=response.code();
                response.close();
                if(code>=200&&code<300)future.complete(null);
                else if(code>=500)future.completeExceptionally(new IOException("S3 HTTP "+code));
                else future.completeExceptionally(new UploadException("S3 HTTP "+code,code));
            }
        });
        return future;
    }
}
