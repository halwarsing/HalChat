package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

//Сервис идущего звонка или группового голосового (тип microphone, с видео ещё camera): разговор продолжается со свёрнутым приложением,
//уведомление CallStyle с «Положить» / «Выйти»
public class CallService extends Service {
    private static final String TAG="HCACallService";
    public static final int NOTIFY_ID=4501;
    private final Runnable listener=this::update;

    /**
     * Запуск с открытого экрана: сервис с микрофоном из фона Android не разрешает
     *
     * @param context Контекст
     * @return void
     */
    public static void start(Context context) {
        ContextCompat.startForegroundService(context,new Intent(context,CallService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        HalCall.addListener(listener);
        HalVoiceGroup.addListener(listener);
    }

    @Override
    public int onStartCommand(Intent intent,int flags,int startId) {
        // Тип camera - только с разрешением на камеру, иначе Android 14 не запустит сервис. Повторный start добавляет его, когда камеру включили
        int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        //startForeground обязателен после startForegroundService, даже если звонок уже закончился
        ServiceCompat.startForeground(this,NOTIFY_ID,build(),type);
        update();
        return START_NOT_STICKY;
    }

    //Групповой голосовой и личный звонок одновременно не идут (HalVoiceGroup.join отказывает во время звонка)
    private Notification build() {
        HalVoiceGroup group=HalVoiceGroup.getCurrent();
        if(HalVoiceGroup.isActive())return NotificationHelper.buildOngoingVoice(this,group);
        return NotificationHelper.buildOngoingCall(this,HalCall.getCurrent());
    }

    private void update() {
        HalCall call=HalCall.getCurrent();
        boolean callOn=call!=null&&call.state!=HalCall.STATE_END;
        if(!callOn&&!HalVoiceGroup.isActive()) {
            ServiceCompat.stopForeground(this,ServiceCompat.STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFY_ID,build());
    }

    @Override
    public void onDestroy() {
        HalCall.removeListener(listener);
        HalVoiceGroup.removeListener(listener);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
