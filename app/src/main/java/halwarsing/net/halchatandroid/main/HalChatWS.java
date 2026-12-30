package halwarsing.net.halchatandroid.main;

import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.crypto.Cipher;

import halwarsing.net.halchatandroid.type.HCAction;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HalChatWSI;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class HalChatWS extends WebSocketListener {
    private HalChatWSI func;
    private String token;
    private static final String TAG="HCWS";
    private volatile WebSocket ws;
    private HalChat hc;
    private Map<String, CompletableFuture<JSONObject>> pendingRequests = new ConcurrentHashMap<>();
    protected volatile boolean isAuth;
    private volatile boolean manuallyClosed;

    //Timeout 10с
    private static final long API_TIMEOUT_MS=10000;
    private static final ScheduledExecutorService timeoutExecutor=Executors.newSingleThreadScheduledExecutor();

    public HalChatWS(HalChatWSI func,String token,HalChat hc) {
        this.func=func;
        this.token=token;
        this.hc=hc;
        this.isAuth=false;
        this.manuallyClosed=false;
    }

    private void sendAuth(WebSocket socket) {
        JSONObject jdata=new JSONObject();
        try {
            jdata.put("action", "auth");
            jdata.put("token", token);
            //Переподключение в фоне не должно считаться входом в сеть
            jdata.put("presence",hc.presence.isActive()?1:0);
            socket.send(jdata.toString());
            Log.d(TAG,"Successfully send auth");
        } catch (JSONException e) {
            Log.e(TAG,"sendAuth",e);
        }
    }

    /**
     * Сообщает серверу, пользуется ли человек приложением. Без авторизации ничего не отправляет
     *
     * @param active true - приложение на экране, false - ушло с экрана
     * @return void
     */
    protected void sendPresence(boolean active) {
        WebSocket currentSocket=ws;
        if(currentSocket==null||!isReady())return;
        JSONObject jdata=new JSONObject();
        try {
            jdata.put("action","presence");
            jdata.put("active",active?1:0);
            currentSocket.send(jdata.toString());
        } catch(JSONException e) {
            Log.e(TAG,"sendPresence",e);
        }
    }

    private String generateRequestId() {
        try {
            return UUID.randomUUID().toString(); // Генерация UUID
        } catch (Exception e) {
            // Если UUID не поддерживается, создаём случайный идентификатор
            SecureRandom random = new SecureRandom();
            return "req_" + Long.toString(random.nextLong(), 36).substring(2, 11);
        }
    }

    public void close() {
        manuallyClosed=true;
        WebSocket currentSocket=ws;
        if(currentSocket!=null)currentSocket.close(1000,"Close connection");
        this.isAuth=false;
        this.ws=null;
        failPendingRequests(new IOException("WebSocket closed"));
        if(hc.chatWS==this)hc.chatWS=null;
        hc.runEvent("onClose",new JSONObject());
    }

    protected boolean isReady() {
        return isAuth&&ws!=null&&!manuallyClosed;
    }

    /**
     * Запрос к API HalChat через WebSocket
     *
     * @param req Название действия API (req)
     * @param postData Параметры запроса
     * @return Future с JSON-ответом сервера. Без ответа за API_TIMEOUT_MS завершается TimeoutException
     */
    protected CompletableFuture<JSONObject> apiReq(String req,JSONObject postData) {
        CompletableFuture<JSONObject> future=new CompletableFuture<>();
        WebSocket currentSocket=ws;
        if(currentSocket==null||manuallyClosed) {
            future.completeExceptionally(new IOException("WebSocket is not connected"));
            return future;
        }
        // 1. Генерируем requestId
        String requestId = generateRequestId();

        // 2. Сохраняем в pendingRequests
        pendingRequests.put(requestId, future);

        try {
            // 3. Формируем JSON
            postData.put("req", req);
            JSONObject payload = new JSONObject();
            payload.put("action", "api");
            payload.put("reqId", requestId);
            payload.put("data", postData);

            // 4. Отправляем через WebSocket
            if(!currentSocket.send(payload.toString())) {
                pendingRequests.remove(requestId);
                future.completeExceptionally(new IOException("WebSocket rejected outgoing request"));
                return future;
            }

            Log.e(TAG,"Req: "+req+";"+requestId);
            timeoutExecutor.schedule(()->onApiTimeout(requestId),API_TIMEOUT_MS,TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            pendingRequests.remove(requestId);
            future.completeExceptionally(e);
        }

        return future;
    }

    /**
     * Запрос остался без ответа: завершает его ошибкой. Соединение не рвётся: медленный ответ сервера не значит, что сокет мёртв,
     * обрыв сети OkHttp находит сам по ping (pingInterval в WebSocketService)
     *
     * @param requestId reqId запроса
     * @return void
     */
    private void onApiTimeout(String requestId) {
        CompletableFuture<JSONObject> future=pendingRequests.remove(requestId);
        if(future!=null)future.completeExceptionally(new TimeoutException("WebSocket request timeout: "+requestId));
    }

    @Override
    public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
        Log.d(TAG, "Соединение установлено");
        this.ws=webSocket;
        this.manuallyClosed=false;
        sendAuth(webSocket);
    }

    @Override
    public void onMessage(@NonNull WebSocket webSocket, String text) {
        if(text.equals("pong")){
            if(!isAuth) {
                isAuth=true;
                NetRoute.reportDirect(true);
                hc.chatWS=this;
                //Приложение могли открыть или свернуть, пока шла авторизация
                sendPresence(hc.presence.isActive());
                TaskExecutorManager.getInstance().submitRealtime("ws-auth", () -> {
                    hc.runEvent("onAuth",new JSONObject());
                    return null;
                });
            }
            return;
        }
        JSONObject data;

        try {
            data=new JSONObject(text);
        } catch (JSONException e) {
            Log.e(TAG,"Received non-JSON data, length "+text.length());
            return;
        }
        //Содержимое не пишем: там бывают пароли чатов
        Log.d(TAG,"Новое сообщение: "+data.optString("rtype",data.optString("action")));

        try {
            if(data.has("action")) {
                String action = data.getString("action");
                if (action.equals("api")) {
                    String requestId = data.optString("reqId");
                    if (data.has("reqId") && this.pendingRequests.containsKey(requestId)) {
                        CompletableFuture<JSONObject> future = pendingRequests.remove(requestId);
                        if (future != null) {
                            future.complete(data.optJSONObject("result"));
                        }
                    }
                }
                return;
            }
        } catch (JSONException e) {
            Log.e(TAG,"onMessage",e);
        }

        if(data.has("rtype")) {
            TaskExecutorManager.getInstance().submitRealtime("ws-realtime-event", () -> {
                handleRealtimeEvent(data);
                return null;
            });
        }
    }

    /**
     * Событие сервера (сообщение, действие, пароль) из WebSocket или опроса HalChatPoll
     *
     * @param data JSON события с полем rtype
     * @return void
     */
    void handleRealtimeEvent(JSONObject data) {
        String rtype=data.optString("rtype");
        if(rtype.equals("act")) {
            HCAction action=HCAction.getFromJSON(data);
            hc.runEvent("onNewAction",data,action);
        } else if(rtype.equals("msg")) {
            try {
                HCMessage msg=hc.chatGroupChats.jsonMsgToHCMSG(data);
                HCChat chat=hc.chatGroupChats.getChatInfo(msg.chatId);
                hc.runEvent("onNewMessage",data,msg,chat);
            } catch (JSONException e) {
                Log.e(TAG,"msg",e);
            }
        } else if(rtype.equals("sendPSW")) {
            hc.runEvent("onReceivePassword",data);
        } else if(rtype.equals("checkPSW")) {
            hc.runEvent("onCheckPassword",data);
        }
    }

    @Override
    public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable t, Response response) {
        //Сервер ответил (response есть) - путь рабочий; "Canceled" - сокет закрыли мы сами (смена сети, переподключение)
        if(response==null&&!"Canceled".equals(t.getMessage()))NetRoute.reportDirect(false);
        Log.e(TAG, "Ошибка соединения", t);
        isAuth=false;
        if(ws==webSocket)ws=null;
        if(hc.chatWS==this)hc.chatWS=null;
        failPendingRequests(t);
        if(!manuallyClosed)func.reconnectWebSocket();
    }

    @Override
    public void onClosed(@NonNull WebSocket webSocket,int code,@NonNull String reason) {
        isAuth=false;
        if(ws==webSocket)ws=null;
        if(hc.chatWS==this)hc.chatWS=null;
        failPendingRequests(new IOException("WebSocket closed: "+code+" "+reason));
        if(!manuallyClosed)func.reconnectWebSocket();
    }

    private void failPendingRequests(Throwable error) {
        for(Map.Entry<String,CompletableFuture<JSONObject>> entry:pendingRequests.entrySet()) {
            CompletableFuture<JSONObject> future=pendingRequests.remove(entry.getKey());
            if(future!=null)future.completeExceptionally(error);
        }
    }
}
