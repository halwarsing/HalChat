package halwarsing.net.halchatandroid.main;

import android.net.Uri;
import android.util.JsonReader;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class HalChatAPI {
    private static final String TAG="HALCHATAPI";
    private static final String API_URL="https://halchat.halwarsing.net/api";
    private static final String PROMPTS_URL="https://halchat.halwarsing.net/ai/rubert-tiny2-int8/db.json";
    private static final int MAX_REDIRECTS=4;

    private final OkHttpClient client;
    private final String codeUser;

    public HalChatAPI(OkHttpClient client, String codeUser) {
        this.client=client;
        this.codeUser=codeUser;
    }

    public CompletableFuture<JSONObject> apiGet(String reqAction, JSONObject params) {
        CompletableFuture<JSONObject> future=new CompletableFuture<>();

        HttpUrl.Builder urlBuilder=HttpUrl.parse(API_URL).newBuilder();
        urlBuilder.addQueryParameter("req",reqAction);

        if(params!=null) {
            Iterator<String> keys=params.keys();
            while(keys.hasNext()) {
                String key=keys.next();
                try {
                    urlBuilder.addQueryParameter(key,String.valueOf(params.get(key)));
                } catch (Exception e) {
                    Log.e(TAG, "Error parse param: "+key,e);
                }
            }
        }

        Request request=new Request.Builder()
                .url(urlBuilder.build())
                .addHeader("Cookie","uid="+codeUser)
                .get()
                .build();

        executeRequest(request, future);
        return future;
    }

    public CompletableFuture<JSONObject> apiReq(String reqAction, JSONObject params) {
        CompletableFuture<JSONObject> future = new CompletableFuture<>();

        HttpUrl url = HttpUrl.parse(API_URL).newBuilder()
                .addQueryParameter("req", reqAction)
                .build();

        FormBody.Builder formBuilder=new FormBody.Builder();

        if(params!=null) {
            Iterator<String> keys=params.keys();
            while(keys.hasNext()) {
                String key=keys.next();
                try {
                    formBuilder.add(key,String.valueOf(params.get(key)));
                } catch (Exception e) {
                    Log.e(TAG,"Error add param: "+key,e);
                }
            }
        }

        RequestBody body=formBuilder.build();

        Request request = new Request.Builder()
                .url(url)
                .addHeader("Cookie", "uid=" + codeUser)
                .post(body)
                .build();

        executeRequest(request, future);
        return future;
    }

    /**
     * Поиск людей по нику (hcdir.searchPeople). Детей до 14 лет взрослым сервер не показывает, поэтому не searchPeople HalNet
     *
     * @param query Ник или его часть без «~», 2-90 символов
     * @return Future с ответом: users [{id,nickname,icon,isBot}], до 20
     */
    public CompletableFuture<JSONObject> searchPeople(String query) {
        JSONObject params=new JSONObject();
        try {
            params.put("query",query);
        } catch(JSONException e) {
            Log.e(TAG,"searchPeople",e);
        }
        return apiReq("hcdir.searchPeople",params);
    }

    /**
     * Приглашение, на которое ведёт короткая ссылка halch.at/c/код. В нём пароль чата, в лог не писать
     *
     * @param link Короткая ссылка
     * @return Future со ссылкой /join/..., null - ссылка не найдена. Нет сети - завершается ошибкой
     */
    public CompletableFuture<Uri> resolveShortLink(Uri link) {
        OkHttpClient noRedirects=client.newBuilder().followRedirects(false).followSslRedirects(false).build();
        return CompletableFuture.supplyAsync(()->{
            Uri at=link;
            //Сначала может быть переход на https или halchat.halwarsing.net с той же /c/код
            for(int i=0;i<MAX_REDIRECTS&&at!=null&&HalLinks.isShort(at);i++) {
                try(Response response=noRedirects.newCall(new Request.Builder().url(at.toString()).build()).execute()) {
                    String location=response.header("Location");
                    at=location==null?null:HalLinks.parseHal(location);
                } catch(IOException e) {
                    throw new CompletionException(e);
                }
            }
            return at==null||HalLinks.isShort(at)?null:at;
        });
    }

    /**
     * База шаблонов промптов HalChat-RP, та же, что у promptGenerator.js на вебе. Векторы embeddings пропускаются: они для модели сравнения
     *
     * @return Future с шаблонами, база не прочиталась или пустая - завершается ошибкой
     */
    CompletableFuture<List<PromptGenerator.Template>> getPromptTemplates() {
        return CompletableFuture.supplyAsync(()->{
            Request request=new Request.Builder().url(PROMPTS_URL).addHeader("Cookie","uid="+codeUser).build();
            try(Response response=client.newCall(request).execute();JsonReader reader=new JsonReader(response.body().charStream())) {
                if(!response.isSuccessful())throw new IOException("HTTP "+response.code());
                List<PromptGenerator.Template> out=new ArrayList<>();
                reader.beginObject();
                while(reader.hasNext()) {
                    if(!reader.nextName().equals("templates")) {
                        reader.skipValue();
                        continue;
                    }
                    reader.beginArray();
                    while(reader.hasNext()) {
                        String desc="",text="";
                        reader.beginObject();
                        while(reader.hasNext()) {
                            String key=reader.nextName();
                            if(key.equals("desc"))desc=reader.nextString();
                            else if(key.equals("text"))text=reader.nextString();
                            else reader.skipValue();
                        }
                        reader.endObject();
                        out.add(new PromptGenerator.Template(desc,text));
                    }
                    reader.endArray();
                }
                if(out.isEmpty())throw new IOException("No prompt templates");
                return out;
            } catch(IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    /**
     * POST-запрос к API HalChat с JSON-телом, как hcapi в вебе. Нужен, когда параметр - массив (теги HalChatMeet)
     *
     * @param reqAction Название действия API (req)
     * @param params Параметры запроса, может быть null
     * @return Future с JSON-ответом сервера
     */
    public CompletableFuture<JSONObject> apiReqJson(String reqAction, JSONObject params) {
        CompletableFuture<JSONObject> future=new CompletableFuture<>();

        HttpUrl url=HttpUrl.parse(API_URL).newBuilder()
                .addQueryParameter("req",reqAction)
                .build();

        RequestBody body=RequestBody.create((params==null?new JSONObject():params).toString(),MediaType.get("application/json; charset=utf-8"));

        Request request=new Request.Builder()
                .url(url)
                .addHeader("Cookie","uid="+codeUser)
                .post(body)
                .build();

        executeRequest(request,future);
        return future;
    }

    private void executeRequest(Request request, CompletableFuture<JSONObject> future) {
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                Log.e(TAG, "Ошибка сети при запросе: " + request.url(), e);
                future.completeExceptionally(e);
            }

            @Override
            public void onResponse(Call call, Response response) {
                try {
                    if (!response.isSuccessful()) {
                        Log.e(TAG, "Сервер вернул ошибку HTTP " + response.code());
                        JSONObject errorJson = new JSONObject();
                        errorJson.put("errorCode", response.code());
                        errorJson.put("error", "HTTP Error: " + response.code());
                        future.complete(errorJson);
                        return;
                    }

                    String responseData = response.body() != null ? response.body().string() : "{}";

                    try {
                        JSONObject jsonResponse = new JSONObject(responseData);
                        future.complete(jsonResponse);
                    } catch (JSONException e) {
                        Log.e(TAG,"HCAPI Error: "+responseData,e);
                        future.completeExceptionally(e);
                    }

                } catch (Exception e) {
                    Log.e(TAG, "Ошибка парсинга ответа: " + request.url(), e);
                    future.completeExceptionally(e);
                } finally {
                    if (response.body() != null) {
                        response.body().close();
                    }
                }
            }
        });
    }
}
