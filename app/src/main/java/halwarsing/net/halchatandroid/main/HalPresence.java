package halwarsing.net.halchatandroid.main;

import android.os.Handler;
import android.os.Looper;

//Сигнал серверу «я в сети»: пока приложение на экране, раз в INTERVAL_MS, при уходе с экрана - один раз «вышел».
//В режиме релея сокета нет, признак передаёт сам опрос (HalChatPoll)
public class HalPresence {
    private static final long INTERVAL_MS=30_000L;

    private final HalChat hc;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable tick=this::tick;
    private volatile boolean isActive=false;

    protected HalPresence(HalChat hc) {
        this.hc=hc;
    }

    /**
     * Приложение появилось на экране или ушло с него. Вызывать из UI-потока
     *
     * @param active true - человек пользуется приложением
     * @return void
     */
    protected void setActive(boolean active) {
        if(isActive==active)return;
        isActive=active;
        handler.removeCallbacks(tick);
        if(active)tick();
        else send();
    }

    protected boolean isActive() {
        return isActive;
    }

    private void tick() {
        send();
        handler.postDelayed(tick,INTERVAL_MS);
    }

    //Без соединения не отправляется: состояние уйдёт вместе с авторизацией сокета
    private void send() {
        HalChatWS ws=hc.chatWS;
        if(ws!=null)ws.sendPresence(isActive);
    }
}
