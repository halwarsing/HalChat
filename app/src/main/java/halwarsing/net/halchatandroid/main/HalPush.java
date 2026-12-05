package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailabilityLight;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

//Push-уведомления (FCM). На устройствах без Google Play Services (Huawei, часть Honor) push нет - там остаётся WebSocketService
public class HalPush {
    private static final String TAG="HalPush";
    private static final String PROVIDER="fcm";
    private static final String PREFS="halPush";
    //Токен, который сервер уже принял: повторно не отправляется
    private static final String KEY_SENT_TOKEN="sentToken";
    //10 с: при выходе из аккаунта дольше не ждём, сервер всё равно удалит токены сессии при exit
    private static final long UNREGISTER_TIMEOUT_S=10;

    /**
     * Есть ли на устройстве Google Play Services, то есть работает ли FCM
     *
     * @param context Контекст
     * @return true - push через FCM, false - нужен запасной путь (WebSocketService в фоне)
     */
    protected static boolean isAvailable(Context context) {
        try {
            return GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context)==ConnectionResult.SUCCESS;
        } catch(Exception e) {
            Log.e(TAG,"isAvailable",e);
            return false;
        }
    }

    /**
     * Берёт текущий токен FCM и отправляет серверу, если он ещё не отправлен (после входа, переустановки, смены токена)
     *
     * @param hc HalChat (вход в аккаунт выполнен)
     * @return void
     */
    protected static void syncToken(HalChat hc) {
        if(!hc.isLogIn)return;
        if(!isAvailable(hc.context)) {
            Log.w(TAG,"Google Play Services нет: push FCM не работает, запасной путь WebSocketService");
            return;
        }
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task->{
            if(!task.isSuccessful()||task.getResult()==null) {
                Log.e(TAG,"getToken",task.getException());
                return;
            }
            sendToken(hc,task.getResult());
        });
    }

    /**
     * Отправляет токен серверу (setPushToken). Запоминается только принятый сервером токен, иначе отправка повторится при следующем запуске
     *
     * @param hc HalChat
     * @param token Токен FCM
     * @return void
     */
    protected static void sendToken(HalChat hc,String token) {
        if(!hc.isLogIn||token==null)return;
        SharedPreferences prefs=hc.context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        if(token.equals(prefs.getString(KEY_SENT_TOKEN,null)))return;
        try {
            JSONObject postData=new JSONObject();
            postData.put("provider",PROVIDER);
            postData.put("token",token);
            hc.hcapi.apiReq("setPushToken",postData).whenComplete((res,error)->{
                if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
                    Log.e(TAG,"setPushToken: "+(res==null?error:res.optString("error")));
                    return;
                }
                prefs.edit().putString(KEY_SENT_TOKEN,token).apply();
            });
        } catch(Exception e) {
            Log.e(TAG,"sendToken",e);
        }
    }

    /**
     * Отвязывает устройство от push при выходе из аккаунта: removePushToken на сервере и удаление токена FCM.
     * Блокирует поток (не UI), не дольше UNREGISTER_TIMEOUT_S на каждый шаг
     *
     * @param hc HalChat
     * @return void
     */
    protected static void unregister(HalChat hc) {
        if(!isAvailable(hc.context))return;
        SharedPreferences prefs=hc.context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        String token=prefs.getString(KEY_SENT_TOKEN,null);
        try {
            if(token!=null) {
                JSONObject postData=new JSONObject();
                postData.put("provider",PROVIDER);
                postData.put("token",token);
                hc.hcapi.apiReq("removePushToken",postData).get(UNREGISTER_TIMEOUT_S,TimeUnit.SECONDS);
            }
        } catch(Exception e) {
            Log.e(TAG,"removePushToken",e);
        }
        prefs.edit().remove(KEY_SENT_TOKEN).apply();
        try {
            Tasks.await(FirebaseMessaging.getInstance().deleteToken(),UNREGISTER_TIMEOUT_S,TimeUnit.SECONDS);
        } catch(Exception e) {
            Log.e(TAG,"deleteToken",e);
        }
    }
}
