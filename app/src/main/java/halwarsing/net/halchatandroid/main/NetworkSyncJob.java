package halwarsing.net.halchatandroid.main;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.util.Log;

//Догрузка пропущенного в фоне, даже если приложение закрыто: сразу после появления сети и раз в PERIOD_MS. Нужна там, где push FCM не доходит (нет сервисов Google, белые списки)
public class NetworkSyncJob extends JobService {
    private static final String TAG="HCANETJOB";
    //Номера заданий: любые, но не меняются между версиями
    private static final int ID_PERIODIC=7301;
    private static final int ID_NETWORK=7302;
    private static final long PERIOD_MS=30*60*1000;

    /**
     * Включает проверку раз в PERIOD_MS. Уже запланированная не переносится, иначе частые запуски приложения её откладывали бы
     *
     * @param context Контекст приложения
     * @return void
     */
    protected static void schedule(Context context) {
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(scheduler.getPendingJob(ID_PERIODIC)!=null)return;
        scheduler.schedule(buildJob(context,ID_PERIODIC).setPeriodic(PERIOD_MS).build());
    }

    /**
     * Сеть пропала: задание ждёт её и запустится, даже если система за это время закроет приложение
     *
     * @param context Контекст приложения
     * @return void
     */
    protected static void scheduleOnNetwork(Context context) {
        context.getSystemService(JobScheduler.class).schedule(buildJob(context,ID_NETWORK).build());
    }

    protected static void cancel(Context context) {
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        scheduler.cancel(ID_PERIODIC);
        scheduler.cancel(ID_NETWORK);
    }

    private static JobInfo.Builder buildJob(Context context,int id) {
        JobInfo.Builder builder=new JobInfo.Builder(id,new ComponentName(context,NetworkSyncJob.class)).setPersisted(true);
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.P)return builder.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        //NETWORK_TYPE_ANY требует сеть, которую Android проверил через Google, а при белых списках проверка не проходит
        return builder.setRequiredNetwork(new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        HalChatApp app=(HalChatApp)getApplicationContext();
        HalChat hc=app.getHalChat();
        //На экране сообщения и так приходят по WebSocket
        if(!hc.isLogIn||app.isAppVisible())return false;
        Log.d(TAG,"Проверка, задание "+params.getJobId());
        TaskExecutorManager.getInstance().submitAPI("networkJob",()->{
            try {
                hc.chatGroupChats.onNetworkAvailable();
                hc.onPushSync();
            } catch(Exception e) {
                Log.e(TAG,"onStartJob",e);
            } finally {
                jobFinished(params,false);
            }
            return null;
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
