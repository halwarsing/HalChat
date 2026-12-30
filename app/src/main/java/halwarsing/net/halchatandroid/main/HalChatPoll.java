package halwarsing.net.halchatandroid.main;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Замена WebSocket в режиме релея: опрашивает /poll.php через Yandex Cloud Function
 * и отдаёт события в тот же обработчик, что и HalChatWS.
 * Интервал плавающий: чем активнее пользователь, тем чаще опрос.
 */
public final class HalChatPoll {
    private static final String TAG="HCPoll";
    private static final String POLL_URL="https://halchat.halwarsing.net/poll.php";

    public static final int UI_BACKGROUND=0;
    public static final int UI_APP=1;
    public static final int UI_CHAT=2;

    private static final long INTERVAL_CHAT_MS=4_000;
    private static final long INTERVAL_APP_MS=20_000;
    private static final long INTERVAL_BACKGROUND_MS=60_000;
    private static final long INTERVAL_BURST_MS=1_000;   //сразу после пришедших событий: идёт переписка
    private static final long INTERVAL_ERROR_MS=10_000;

    private static volatile int uiState=UI_BACKGROUND;
    private static volatile HalChatPoll current;

    /** Вызывать из главного потока: ChatActivity onResume → UI_CHAT, onPause → UI_APP; видимость приложения — HalChatApp */
    public static void setUiState(int state) {
        int old=uiState;
        uiState=state;
        HalChatPoll p=current;
        if(p!=null&&state>old)p.schedule(0); //пользователь открыл чат: не ждём старый длинный интервал
    }

    private final HalChat hc;
    private final OkHttpClient client;
    private final HalChatWS dispatcher;
    private final ScheduledExecutorService exec=Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> next;
    private volatile boolean running;

    private long ack=0;
    private String epoch="";

    public HalChatPoll(HalChat hc,OkHttpClient client) {
        this.hc=hc;
        this.client=client;
        //Используем только обработчик событий, сам сокет не открывается
        this.dispatcher=new HalChatWS(()->{},hc.codeUser,hc);
    }

    public void start() {
        running=true;
        current=this;
        schedule(0);
    }

    //synchronized вместе с schedule: после shutdownNow новая задача не ставится (иначе RejectedExecutionException)
    public synchronized void stop() {
        running=false;
        if(current==this)current=null;
        exec.shutdownNow();
    }

    private synchronized void schedule(long delayMs) {
        if(!running)return;
        if(next!=null)next.cancel(false);
        next=exec.schedule(this::pollOnce,delayMs,TimeUnit.MILLISECONDS);
    }

    private long baseInterval() {
        switch(uiState) {
            case UI_CHAT: return INTERVAL_CHAT_MS;
            case UI_APP: return INTERVAL_APP_MS;
            default: return INTERVAL_BACKGROUND_MS;
        }
    }

    private void pollOnce() {
        if(!running)return;
        NetRoute.maybeRecheckDirect();
        if(!NetRoute.isRelay())return; //WebSocketService получит событие от NetRoute и вернёт WebSocket

        long delay=baseInterval();
        try {
            HttpUrl url=NetRoute.rewrite(HttpUrl.parse(POLL_URL).newBuilder()
                    .addQueryParameter("ack",Long.toString(ack))
                    .addQueryParameter("epoch",epoch)
                    .addQueryParameter("active",hc.presence.isActive()?"1":"0")
                    .build());
            Request req=new Request.Builder()
                    .url(url)
                    .addHeader("Cookie","uid="+hc.codeUser)
                    //Клиент WebSocketService без RelayInterceptor: заголовок для функции ставим сами
                    .addHeader("X-HalChat-Cookie","uid="+hc.codeUser)
                    .get()
                    .build();
            try(Response r=client.newCall(req).execute()) {
                String body=r.body()!=null?r.body().string():"";
                JSONObject j=new JSONObject(body);
                if(j.has("error")) {
                    Log.w(TAG,"poll error: "+body);
                    delay=Math.max(delay,INTERVAL_ERROR_MS);
                } else if(handle(j)>0) {
                    delay=INTERVAL_BURST_MS;
                }
            }
        } catch(Exception e) {
            Log.w(TAG,"poll failed",e);
            delay=Math.max(delay,INTERVAL_ERROR_MS);
        }
        schedule(delay);
    }

    /** @return сколько новых событий пришло */
    private int handle(JSONObject j) {
        String ep=j.optString("epoch");
        boolean resync=j.optBoolean("reset")||!ep.equals(epoch);
        if(!ep.equals(epoch)) {
            epoch=ep;
            ack=0;
        }

        if(resync) {
            //Тот же путь, что после авторизации WebSocket: догрузка пропущенного
            TaskExecutorManager.getInstance().submitRealtime("poll-auth",()->{
                hc.runEvent("onAuth",new JSONObject());
                return null;
            });
        }

        JSONArray events=j.optJSONArray("events");
        if(events==null)return 0;
        int count=0;
        for(int i=0;i<events.length();i++) {
            JSONObject e=events.optJSONObject(i);
            if(e==null)continue;
            long s=e.optLong("s");
            if(s<=ack)continue;
            ack=s;
            count++;
            try {
                JSONObject data=new JSONObject(e.optString("d"));
                if(data.has("rtype")) {
                    TaskExecutorManager.getInstance().submitRealtime("poll-realtime-event",()->{
                        dispatcher.handleRealtimeEvent(data);
                        return null;
                    });
                }
            } catch(Exception ex) {
                Log.w(TAG,"bad event",ex);
            }
        }
        return count;
    }
}
