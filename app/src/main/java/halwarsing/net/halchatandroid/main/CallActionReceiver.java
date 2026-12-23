package halwarsing.net.halchatandroid.main;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

//Кнопки уведомлений звонка «Отклонить», «Положить» и группового голосового «Выйти» («Ответить» открывает экран звонка)
public class CallActionReceiver extends BroadcastReceiver {
    public static final String ACTION_DECLINE="halwarsing.net.halchatandroid.CALL_DECLINE";
    public static final String ACTION_HANGUP="halwarsing.net.halchatandroid.CALL_HANGUP";
    public static final String ACTION_VOICE_LEAVE="halwarsing.net.halchatandroid.VOICE_LEAVE";

    @Override
    public void onReceive(Context context,Intent intent) {
        if(ACTION_VOICE_LEAVE.equals(intent.getAction())) {
            HalVoiceGroup group=HalVoiceGroup.getCurrent();
            if(group!=null)group.leave();
            return;
        }
        HalCall call=HalCall.getCurrent();
        if(call==null)return;
        if(ACTION_DECLINE.equals(intent.getAction()))call.decline();
        else if(ACTION_HANGUP.equals(intent.getAction()))call.hangup();
    }
}
