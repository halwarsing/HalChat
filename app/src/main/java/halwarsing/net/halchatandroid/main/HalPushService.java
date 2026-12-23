package halwarsing.net.halchatandroid.main;

import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

//Приём push FCM. Push только будит приложение: текста в нём нет, сообщение берётся по HTTP и расшифровывается на устройстве
public class HalPushService extends FirebaseMessagingService {
    private static final String TAG="HalPushService";

    @Override
    public void onNewToken(@NonNull String token) {
        HalChat hc=((HalChatApp)getApplicationContext()).getHalChat();
        HalPush.sendToken(hc,token);
    }

    /**
     * Push от сервера (data, priority high). Выполняется в фоновом потоке FCM, на работу около 10-20 с, поэтому
     * всё загружается синхронно. Типы: msg - новое сообщение (chatId, msgId): догружаются все пропущенные во всех чатах,
     * act - новые действия (приглашение, удаление): список чатов, действия и сообщения, psw - пришёл или запрошен пароль чата,
     * call - личный звонок (uid, e: ring или end), ntf - уведомление HalNet (uid)
     *
     * @param message Push
     * @return void
     */
    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        HalChat hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn)return;
        Map<String,String> data=message.getData();
        String type=data.get("t");
        logDelivery(message,type);
        if(NetRoute.IGNORE_PUSH) {
            Log.w(TAG,"Push пропущен (IGNORE_PUSH, проверка без FCM): "+type);
            return;
        }
        try {
            if("msg".equals(type)) {
                hc.onPushMessage(Long.parseLong(data.get("chatId")),Long.parseLong(data.get("msgId")));
            } else if("act".equals(type)) {
                hc.onPushSync();
            } else if("psw".equals(type)) {
                hc.passwordSync.runAll();
            } else if("call".equals(type)) {
                HalCall.onPush(getApplicationContext(),data.get("uid"),data.get("e"));
            } else if("ntf".equals(type)) {
                HalNotifications.onPush(getApplicationContext(),hc,Long.parseLong(data.get("uid")));
            }
        } catch(Exception e) {
            Log.e(TAG,"onMessageReceived",e);
        }
    }

    /**
     * Диагностика доставки: через сколько push дошёл и не понизил ли FCM приоритет. Понижение (high → normal) значит,
     * что push в Doze ждёт пробуждения телефона: FCM так делает, если high-push не приводили к видимому уведомлению,
     * или приложение в ограниченном режиме батареи
     *
     * @param message Push
     * @param type Тип push (t)
     * @return void
     */
    private void logDelivery(RemoteMessage message,String type) {
        long delayMs=System.currentTimeMillis()-message.getSentTime();
        boolean lowered=message.getOriginalPriority()==RemoteMessage.PRIORITY_HIGH&&message.getPriority()!=RemoteMessage.PRIORITY_HIGH;
        String info="Push: "+type+", задержка "+delayMs+" мс, приоритет "+message.getOriginalPriority()+"→"+message.getPriority();
        if(lowered||message.getOriginalPriority()!=RemoteMessage.PRIORITY_HIGH) {
            Log.w(TAG,info+(lowered?" (FCM понизил приоритет)":" (сервер отправил не high)"));
        } else {
            Log.d(TAG,info);
        }
    }

    /**
     * FCM удалил накопленные push (устройство долго было без сети и их набралось больше 100 или истёк срок хранения):
     * отдельные push уже не придут, поэтому полная синхронизация
     *
     * @return void
     */
    @Override
    public void onDeletedMessages() {
        HalChat hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(hc.isLogIn&&!NetRoute.IGNORE_PUSH)hc.onPushSync();
    }
}
