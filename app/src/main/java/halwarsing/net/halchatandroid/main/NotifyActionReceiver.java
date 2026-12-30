package halwarsing.net.halchatandroid.main;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import androidx.core.app.RemoteInput;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

//Кнопки уведомления чата «Ответить» и «Прочитано»
public class NotifyActionReceiver extends BroadcastReceiver {
    private static final String TAG="HCANTFACT";
    public static final String ACTION_REPLY="halwarsing.net.halchatandroid.NOTIFY_REPLY";
    public static final String ACTION_READ="halwarsing.net.halchatandroid.NOTIFY_READ";
    public static final String KEY_TEXT="text";
    public static final String EXTRA_CHAT="chatId";
    public static final String EXTRA_SPACE="spaceUid";
    public static final String EXTRA_COMMENT="commentId";
    public static final String EXTRA_MSG="msgId";
    //8 с: система даёт приёмнику около 10
    private static final long WAIT_S=8;

    @Override
    public void onReceive(Context context,Intent intent) {
        Context app=context.getApplicationContext();
        HalChat hc=((HalChatApp)app).getHalChat();
        if(!hc.isLogIn)return;
        PendingResult result=goAsync();
        TaskExecutorManager.getInstance().submitSend("notifyAction",()->{
            try {
                process(app,hc,intent);
            } catch(Exception e) {
                Log.e(TAG,"onReceive",e);
            } finally {
                result.finish();
            }
            return null;
        });
    }

    /**
     * Ответ уходит через очередь отправки: без сети он сохранится и отправится, когда она появится. И ответ, и «Прочитано»
     * отмечают прочитанным всё место до последнего сообщения уведомления. Ждёт сеть - не UI-поток
     *
     * @param context Контекст приложения
     * @param hc HalChat
     * @param intent Intent кнопки
     * @return void
     */
    private static void process(Context context,HalChat hc,Intent intent) throws Exception {
        long chatId=intent.getLongExtra(EXTRA_CHAT,-1);
        long spaceUid=intent.getLongExtra(EXTRA_SPACE,0);
        long commentId=intent.getLongExtra(EXTRA_COMMENT,-1);
        if(ACTION_REPLY.equals(intent.getAction())) {
            Bundle input=RemoteInput.getResultsFromIntent(intent);
            CharSequence entered=input==null?null:input.getCharSequence(KEY_TEXT);
            String text=entered==null?"":entered.toString().trim();
            if(!text.isEmpty())hc.sendReply(chatId,spaceUid,commentId,text);
            NotificationHelper.addReply(context,chatId,spaceUid,commentId,text);
            if(text.isEmpty())return;
        } else {
            NotificationHelper.clearPlaceNotification(context,chatId,spaceUid,commentId);
        }
        CompletableFuture<Boolean> read=hc.chatGroupChats.readUpTo(chatId,spaceUid,commentId,intent.getLongExtra(EXTRA_MSG,0));
        read.get(WAIT_S,TimeUnit.SECONDS);
    }
}
