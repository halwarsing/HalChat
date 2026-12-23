package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

//Что ещё показать после первого входа на этом устройстве: приветствие, лист «Позовите друзей», две части обучения
public final class HalTraining {
    private static final String TAG="HCATRAINING";
    private static final String PREFS="halTraining";
    //true - ещё не показано, ключа нет - на этом устройстве ещё не входили
    protected static final String KEY_WELCOME="welcome";
    protected static final String KEY_INVITE="invite";
    protected static final String KEY_MAIN="main";
    protected static final String KEY_CHAT="chat";
    //Обучение закончено, но сервер об этом ещё не знает
    private static final String KEY_SEND="send";

    //Текущий шаг каждой части: после поворота экрана обучение продолжается с него
    protected static int mainStep=0,chatStep=0;
    //Ждём от сервера, не пройдено ли обучение на другом устройстве: до ответа не начинаем
    protected static volatile boolean isChecking=false;

    private HalTraining() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }

    /**
     * Вход выполнен. Приветствие и обучение - только при первом входе на этом устройстве
     *
     * @param hc HalChat
     * @return void
     */
    protected static void onLogIn(HalChat hc) {
        if(prefs(hc.context).contains(KEY_WELCOME))return;
        prefs(hc.context).edit().putBoolean(KEY_WELCOME,true).putBoolean(KEY_INVITE,true).putBoolean(KEY_MAIN,true).putBoolean(KEY_CHAT,true).apply();
        checkServer(hc);
    }

    /**
     * Спрашивает сервер, пройдено ли обучение на другом устройстве. Пройдено - обе части отменяются, нет ответа - показываем
     *
     * @param hc HalChat
     * @return void
     */
    protected static void checkServer(HalChat hc) {
        if(isChecking||!isPending(hc.context,KEY_MAIN)&&!isPending(hc.context,KEY_CHAT))return;
        isChecking=true;
        hc.hnapi.apiReq("getInfoUser",new JSONObject()).whenComplete((res,error)->{
            if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
                Log.e(TAG,"getInfoUser: "+(res==null?"":res.optString("error")),error);
            } else if(res.optInt("trainingHalChat")==1||res.optBoolean("trainingHalChat")) {
                setShown(hc.context,KEY_MAIN);
                setShown(hc.context,KEY_CHAT);
            }
            isChecking=false;
        });
    }

    protected static boolean isPending(Context context,String key) {
        return prefs(context).getBoolean(key,false);
    }

    protected static void setShown(Context context,String key) {
        prefs(context).edit().putBoolean(key,false).apply();
    }

    /**
     * Часть обучения закончена. «Пропустить» отменяет и вторую часть
     *
     * @param hc HalChat
     * @param key KEY_MAIN или KEY_CHAT
     * @param isSkipped Нажали «Пропустить»
     * @return void
     */
    protected static void finishPart(HalChat hc,String key,boolean isSkipped) {
        setShown(hc.context,key);
        if(isSkipped) {
            setShown(hc.context,KEY_MAIN);
            setShown(hc.context,KEY_CHAT);
        }
        if(isPending(hc.context,KEY_MAIN)||isPending(hc.context,KEY_CHAT))return;
        prefs(hc.context).edit().putBoolean(KEY_SEND,true).apply();
        sendComplete(hc);
    }

    /**
     * Сообщает серверу, что обучение пройдено. Не дошло - повтор при следующем открытии списка чатов
     *
     * @param hc HalChat
     * @return void
     */
    protected static void sendComplete(HalChat hc) {
        if(!isPending(hc.context,KEY_SEND))return;
        hc.hcapi.apiReq("trainingComplete",new JSONObject()).whenComplete((res,error)->{
            if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
                Log.e(TAG,"trainingComplete: "+(res==null?"":res.optString("error")),error);
                return;
            }
            setShown(hc.context,KEY_SEND);
        });
    }
}
