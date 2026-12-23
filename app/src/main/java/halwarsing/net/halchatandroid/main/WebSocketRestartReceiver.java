package halwarsing.net.halchatandroid.main;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class WebSocketRestartReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if(HalPush.isAvailable(context))return;
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);

        Intent serviceIntent = new Intent(context, WebSocketService.class);
        context.startService(serviceIntent);

        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        long at=System.currentTimeMillis()+2*60*1000; // Раз в 2 минуты
        //Без разрешения на точные будильники (Android 12+) - неточный: экран настроек из фона не открываем
        if(android.os.Build.VERSION.SDK_INT>=android.os.Build.VERSION_CODES.S&&!alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pendingIntent);
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pendingIntent);
        }

        Log.d("WebSocketRestartReceiver", "Запланирован новый будильник через 2 минуты");
    }
}