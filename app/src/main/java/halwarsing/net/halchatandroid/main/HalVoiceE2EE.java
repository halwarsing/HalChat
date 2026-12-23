package halwarsing.net.halchatandroid.main;

import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import halwarsing.net.halchatandroid.type.HalVoiceE2EEI;

//Согласование ключа личного звонка HalVoice (halvoice-e2ee.js), машина pairing и криптография в HalChatCore/HalVoiceE2EE.c
public class HalVoiceE2EE {
    private static final String TAG="HCAVoiceE2EE";
    public static final String TOPIC="hv-e2ee";
    private static final long RESEND_MS=1500;

    static {
        System.loadLibrary("hal_chatcore");
    }

    private static native long nativeInit();
    private native void nativeReceive(long ptr,String t,String s,String to,String h,String pub);
    private native void nativeTick(long ptr);
    private static native void nativeStop(long ptr);
    private static native String[] nativeDeriveCallSecrets(byte[] priv,String myPubHex,String peerPubHex);

    private final HalVoiceE2EEI listener;
    //Все вызовы C идут через этот поток: HalVoiceE2EE.c однопоточный
    private final ScheduledExecutorService exec=Executors.newSingleThreadScheduledExecutor();
    private long ptr;
    private boolean stopped=false;

    /**
     * Создаёт pairing со своей новой сессией (createPairing в JS)
     *
     * @param listener Отправка сообщений и готовый ключ
     * @throws IllegalStateException Не удалось запустить генератор случайных чисел
     */
    public HalVoiceE2EE(HalVoiceE2EEI listener) {
        this.listener=listener;
        this.ptr=nativeInit();
        if(this.ptr==0) {
            exec.shutdown();
            throw new IllegalStateException("HalVoiceE2EE: не удалось запустить генератор случайных чисел");
        }
    }

    /**
     * Запускает pairing: hello сразу и повтор раз в 1500 мс, пока ключ не согласован
     *
     * @return void
     */
    public synchronized void start() {
        if(stopped)return;
        exec.scheduleWithFixedDelay(()->{
            if(ptr!=0)nativeTick(ptr);
        },0,RESEND_MS,TimeUnit.MILLISECONDS);
    }

    /**
     * Принятое data-сообщение собеседника с topic TOPIC
     *
     * @param data Текст сообщения (JSON)
     * @return void
     */
    public synchronized void receive(String data) {
        if(stopped)return;
        exec.execute(()->{
            JSONObject o;
            if(ptr==0)return;
            try {
                o=new JSONObject(data);
            } catch(JSONException e) {
                Log.d(TAG,"Не JSON: "+e.getMessage());
                return;
            }
            nativeReceive(ptr,getStr(o,"t"),getStr(o,"s"),getStr(o,"to"),getStr(o,"h"),getStr(o,"pub"));
        });
    }

    /**
     * Останавливает повтор и стирает ключи. После вызова объект не используется
     *
     * @return void
     */
    public synchronized void stop() {
        if(stopped)return;
        stopped=true;
        exec.execute(()->{
            nativeStop(ptr);
            ptr=0;
        });
        //Повтор tick отменяется сразу, уже поставленные задачи (receive и стирание) выполнятся
        exec.shutdown();
    }

    /**
     * Ключ и код звонка по заданным ключам, для сверки с тест-векторами из веба
     *
     * @param privHex Закрытый ключ P-256, 64 hex (d из JWK в hex)
     * @param myPubHex Свой открытый ключ, 130 hex
     * @param peerPubHex Открытый ключ собеседника, 130 hex
     * @return {key, code} или null при неверных ключах
     */
    public static String[] deriveCallSecrets(String privHex,String myPubHex,String peerPubHex) {
        byte[] priv;
        String[] out;
        if(privHex==null||privHex.length()!=64)return null;
        priv=new byte[32];
        for(int i=0;i<32;i++) {
            int hi=Character.digit(privHex.charAt(i*2),16),lo=Character.digit(privHex.charAt(i*2+1),16);
            if(hi<0||lo<0)return null;
            priv[i]=(byte)(hi<<4|lo);
        }
        out=nativeDeriveCallSecrets(priv,myPubHex,peerPubHex);
        Arrays.fill(priv,(byte)0);
        return out;
    }

    //Только строка, как typeof x === 'string' в JS; иначе null
    private static String getStr(JSONObject o,String name) {
        Object v=o.opt(name);
        return v instanceof String?(String)v:null;
    }

    //Из halvoice_jni.c, поток exec
    private void onNativeSend(String t,String s,String to,String h,String pub) {
        JSONObject msg=new JSONObject();
        try {
            msg.put("t",t);
            msg.put("s",s);
            if(to!=null)msg.put("to",to);
            if(h!=null)msg.put("h",h);
            if(pub!=null)msg.put("pub",pub);
        } catch(JSONException e) {
            Log.e(TAG,"Ошибка сборки сообщения: "+e.getMessage());
            return;
        }
        //Исключение ушло бы в C и отменило бы повтор tick
        try {
            listener.send(msg);
        } catch(RuntimeException e) {
            Log.e(TAG,"Ошибка send: "+e.getMessage(),e);
        }
    }

    //Из halvoice_jni.c, поток exec
    private void onNativeReady(String key,String code) {
        try {
            listener.onReady(key,code);
        } catch(RuntimeException e) {
            Log.e(TAG,"Ошибка onReady: "+e.getMessage(),e);
        }
    }
}
