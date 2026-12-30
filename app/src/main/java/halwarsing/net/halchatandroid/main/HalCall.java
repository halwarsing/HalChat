package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.type.HalVoiceE2EEI;
import halwarsing.net.halchatandroid.type.HalVoiceRoomI;

/* state - состояние звонка
0 - исходящий или принятый: подключение к комнате, затем «Звоним» до входа собеседника
1 - входящий, ещё не принят
2 - собеседник в комнате, ключа ещё нет
3 - разговор: ключ согласован
4 - конец, причина в endReason
*/

/* endReason
0 - положил я
1 - собеседник ушёл
2 - нет ответа (45 с)
3 - отклонён
4 - голосовой сервер недоступен
5 - нет связи с сервером HalChat
6 - входящий закончился до ответа здесь (отклонил, пропущен, принят на другом устройстве) - экран закрывается без итога
7 - соединение потеряно
*/

//Личный звонок HalVoice, как halvoice.js: voice.* HalChat, комната LiveKit, ключ через HalVoiceE2EE. Живёт дольше экрана звонка
public class HalCall implements HalVoiceRoomI {
    private static final String TAG="HCACall";
    public static final int STATE_OUTGOING=0;
    public static final int STATE_INCOMING=1;
    public static final int STATE_WAIT_KEY=2;
    public static final int STATE_TALK=3;
    public static final int STATE_END=4;
    public static final int END_HANGUP=0;
    public static final int END_PEER=1;
    public static final int END_NO_ANSWER=2;
    public static final int END_DECLINED=3;
    public static final int END_FAILED_SERVER=4;
    public static final int END_FAILED_NETWORK=5;
    public static final int END_INCOMING_GONE=6;
    public static final int END_LOST=7;
    //2000 - опрос voice.callStatus, 5000 - ошибки расшифровки сразу после смены ключа нормальны, 45 - звонок по умолчанию,
    //2000 - сколько входящее уведомление ждёт аватар (обычно он уже на устройстве)
    private static final long STATUS_MS=2000;
    private static final long AVATAR_WAIT_MS=2000;
    private static final long KEY_ERROR_GRACE_MS=5000;
    private static final long DEFAULT_EXPIRES_SEC=45;

    private static HalCall current;
    //Отклонённый здесь: пока сервер не узнал об отказе, voice.callIncoming ещё возвращает этот звонок
    private static String declinedUid;
    private static final List<Runnable> listeners=new ArrayList<>();
    private static final Handler handler=new Handler(Looper.getMainLooper());

    private final Context context;
    private final HalChat hc;
    public final long peerId;
    public String nickname;
    public String icon;
    public String uid;
    public int state;
    public int endReason;
    public String code;
    public boolean connected=false;
    public boolean reconnecting=false;
    public boolean decryptError=false;
    public boolean micMuted=false;
    public boolean cameraOn=false;
    //Время входа собеседника (часы устройства, как startedAt в вебе) - от него таймер; 0 - ещё не входил
    public long talkStartMs=0;
    //Аватар собеседника для уведомлений, null - ещё не загружен или его нет
    public Bitmap avatar;
    private long incomingExpiresAt=0;
    private boolean incomingPosted=false;

    private HalVoiceRoom room;
    private HalVoiceE2EE pairing;
    private boolean micStarted=false;
    private long keyAgreedAt=0;
    private final Runnable statusRunnable=this::requestStatus;
    private final Runnable expireRunnable=()->{
        if(state==STATE_INCOMING)end(END_INCOMING_GONE);
    };

    private HalCall(Context context,long peerId,String nickname,int state) {
        this.context=context.getApplicationContext();
        this.hc=((HalChatApp)this.context).getHalChat();
        this.peerId=peerId;
        this.nickname=nickname==null||nickname.isEmpty()?"ID "+peerId:nickname;
        this.state=state;
    }

    public static HalCall getCurrent() {
        return current;
    }

    /**
     * Ник для экрана и уведомлений: «~ник», а если ника ещё нет - «ID n»
     *
     * @return Строка для показа
     */
    public String getDisplayName() {
        return nickname.startsWith("ID ")?nickname:"~"+nickname;
    }

    /**
     * Идёт ли звонок (входящий, исходящий или разговор). Закончившийся - нет
     *
     * @return true, если звонок не закончен
     */
    public static boolean isActive() {
        return current!=null&&current.state!=STATE_END;
    }

    /**
     * Подписка на любое изменение звонка (UI-поток). Подписчики: экран звонка, сервис, полосы свёрнутого звонка
     *
     * @param listener Вызывается в UI-потоке
     * @return void
     */
    public static void addListener(Runnable listener) {
        if(!listeners.contains(listener))listeners.add(listener);
    }

    public static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static void notifyChanged() {
        for(Runnable r:new ArrayList<>(listeners))r.run();
    }

    /**
     * Убирает закончившийся звонок (экран звонка закрыт)
     *
     * @return void
     */
    public static void clear() {
        if(current!=null&&current.state==STATE_END) {
            current=null;
            notifyChanged();
        }
    }

    /**
     * Исходящий звонок: voice.callStart → комната. Вызывать из UI-потока, когда разрешение на микрофон уже есть
     * (сервис с микрофоном можно запустить только с открытого экрана)
     *
     * @param context Контекст
     * @param peerId Кому звоним
     * @param nickname Ник для экрана до ответа сервера, может быть null
     * @return Звонок или null, если уже идёт другой
     */
    public static HalCall startOutgoing(Context context,long peerId,String nickname) {
        JSONObject p=new JSONObject();
        if(isActive())return null;
        //Групповой голосовой и звонок вместе не идут: звонок важнее
        if(HalVoiceGroup.isActive())HalVoiceGroup.getCurrent().leave();
        current=new HalCall(context,peerId,nickname,STATE_OUTGOING);
        CallService.start(current.context);
        try {
            p.put("toId",peerId);
        } catch(JSONException e) {
            return current;
        }
        current.request("voice.callStart",p);
        notifyChanged();
        return current;
    }

    /**
     * Push t=call. По ring push не верим: что звонит, решает voice.callIncoming. end для звонка, который идёт
     * на этом устройстве, приходит и после ответа здесь - его не трогаем. Вызывать не из UI-потока (ждёт ответа сервера)
     *
     * @param context Контекст
     * @param uid UID звонка
     * @param event ring или end
     * @return void
     */
    public static void onPush(Context context,String uid,String event) {
        if("end".equals(event)) {
            handler.post(()->{
                if(current!=null&&current.state==STATE_INCOMING&&current.uid.equals(uid))current.end(END_INCOMING_GONE);
            });
        } else if("ring".equals(event)) {
            try {
                checkIncoming(context).get();
            } catch(Exception e) {
                Log.e(TAG,"callIncoming",e);
            }
        }
    }

    /**
     * Есть ли входящий звонок (voice.callIncoming): по push ring и при открытии приложения,
     * потому что события звонков WS HalChat не получает
     *
     * @param context Контекст
     * @return Future, завершается после ответа сервера
     */
    public static CompletableFuture<Void> checkIncoming(Context context) {
        HalChat hc=((HalChatApp)context.getApplicationContext()).getHalChat();
        if(!hc.isLogIn)return CompletableFuture.completedFuture(null);
        return hc.hcapi.apiReq("voice.callIncoming",new JSONObject()).handle((res,err)->{
            JSONObject call=res==null?null:res.optJSONObject("call");
            if(err!=null)Log.e(TAG,"callIncoming",err);
            if(call!=null)handler.post(()->showIncoming(context,call));
            return null;
        });
    }

    /**
     * Показывает входящий звонок: экран, если приложение открыто, и уведомление
     *
     * @param context Контекст
     * @param call Звонок из voice.callIncoming
     * @return void
     */
    private static void showIncoming(Context context,JSONObject call) {
        String uid=call.optString("uid");
        long expires=call.optLong("expiresIn",DEFAULT_EXPIRES_SEC);
        HalCall c;
        if(uid.equals(declinedUid))return;
        if(isActive()) {
            if(!uid.equals(current.uid))Log.d(TAG,"Входящий "+uid+" во время другого звонка, не показываем");
            return;
        }
        c=new HalCall(context,call.optLong("fromId"),call.optString("nickname"),STATE_INCOMING);
        c.uid=uid;
        c.icon=call.optString("icon");
        c.incomingExpiresAt=System.currentTimeMillis()+expires*1000;
        current=c;
        handler.postDelayed(c.expireRunnable,expires*1000);
        // Уведомление - когда загрузится аватар, но не позже чем через AVATAR_WAIT_MS
        c.loadAvatar();
        handler.postDelayed(c::postIncoming,AVATAR_WAIT_MS);
        // Приложение открыто - сразу полноэкранный звонок (решение владельца), иначе - full-screen intent уведомления
        if(((HalChatApp)c.context).isAppVisible())c.context.startActivity(CallActivity.openIntent(c.context,false));
        notifyChanged();
    }

    private void postIncoming() {
        if(incomingPosted||state!=STATE_INCOMING)return;
        incomingPosted=true;
        NotificationHelper.showIncomingCall(context,getDisplayName(),avatar,Math.max(1000,incomingExpiresAt-System.currentTimeMillis()));
    }

    //Аватар из HalDrive (с устройства или скачивается); готов - входящее уведомление и уведомление сервиса обновляются
    private void loadAvatar() {
        if(icon==null||icon.isEmpty()) {
            postIncoming();
            return;
        }
        hc.hd.getFileById(icon).handle((file,err)->{
            Bitmap b=file==null?null:BitmapFactory.decodeFile(file.getPath());
            handler.post(()->{
                avatar=b;
                postIncoming();
                notifyChanged();
            });
            return null;
        });
    }

    /**
     * Включает или выключает свою камеру (только в разговоре: до ключа ничего не отправляется). Разрешение CAMERA уже есть
     *
     * @param on true - включить
     * @return void
     */
    public void setCameraEnabled(boolean on) {
        if(room==null||state!=STATE_TALK)return;
        cameraOn=on;
        room.setCameraEnabled(on);
        // Сервис перезапускается с типом camera: иначе Android отключит камеру у свёрнутого приложения
        if(on)CallService.start(context);
        notifyChanged();
    }

    public void flipCamera() {
        if(room!=null&&cameraOn)room.switchCamera();
    }

    public boolean isPeerScreenShare() {
        return room!=null&&room.isScreenShare(peerIdentity());
    }

    /**
     * Видео собеседника (экран или камера) в контейнер, кадр целиком. Без видео контейнер очищается
     *
     * @param container Контейнер экрана звонка
     * @return true - дорожка получена и привязана
     */
    public boolean bindPeerVideo(FrameLayout container) {
        return room!=null&&room.bindTileVideo(peerIdentity(),container,true);
    }

    /**
     * Своя камера в контейнер превью. Без видео контейнер очищается
     *
     * @param container Контейнер превью
     * @return true - камера опубликована и привязана
     */
    public boolean bindSelfVideo(FrameLayout container) {
        return room!=null&&room.bindTileVideo(null,container,false);
    }

    /**
     * Освобождает видео одного контейнера: прежний экран звонка может закрыться позже, чем новый привяжет своё
     *
     * @param container Контейнер
     * @return void
     */
    public void unbindVideo(FrameLayout container) {
        if(room!=null)room.unbindTileVideo(container);
    }

    /**
     * Принять входящий: voice.callJoin → комната. Из UI-потока, разрешение на микрофон уже есть
     *
     * @return void
     */
    public void accept() {
        JSONObject p=new JSONObject();
        if(state!=STATE_INCOMING)return;
        handler.removeCallbacks(expireRunnable);
        NotificationHelper.cancelIncomingCall(context);
        if(HalVoiceGroup.isActive())HalVoiceGroup.getCurrent().leave();
        state=STATE_OUTGOING;
        CallService.start(context);
        try {
            p.put("uid",uid);
        } catch(JSONException e) {
            return;
        }
        request("voice.callJoin",p);
        notifyChanged();
    }

    /**
     * Отклонить входящий (voice.callDecline)
     *
     * @return void
     */
    public void decline() {
        JSONObject p=new JSONObject();
        if(state!=STATE_INCOMING)return;
        declinedUid=uid;
        try {
            p.put("uid",uid);
            hc.hcapi.apiReq("voice.callDecline",p);
        } catch(JSONException e) {
            Log.e(TAG,"decline",e);
        }
        end(END_INCOMING_GONE);
    }

    /**
     * Положить трубку = выйти из комнаты, статус ставит вебхук сервера. Входящий - отклонить
     *
     * @return void
     */
    public void hangup() {
        if(state==STATE_INCOMING)decline();
        else end(END_HANGUP);
    }

    public void setMicMuted(boolean muted) {
        micMuted=muted;
        if(room!=null&&micStarted)room.setMicrophoneEnabled(!muted);
        notifyChanged();
    }

    //Ответ voice.callStart и voice.callJoin одинаковый: token, wsUrl, call
    private void request(String req,JSONObject p) {
        hc.hcapi.apiReq(req,p).whenComplete((res,err)->handler.post(()->onJoinResponse(res,err)));
    }

    private void onJoinResponse(JSONObject res,Throwable err) {
        JSONObject call;
        int e;
        if(state==STATE_END)return;
        if(err!=null||res==null) {
            end(END_FAILED_NETWORK);
            return;
        }
        e=res.optInt("errorCode",-1);
        if(e!=0) {
            Log.e(TAG,"voice: "+e+" "+res.optString("error"));
            // 5 - звонок уже завершён (собеседник положил, пока принимали)
            end(e==5?END_INCOMING_GONE:END_FAILED_SERVER);
            return;
        }
        call=res.optJSONObject("call");
        if(call!=null) {
            uid=call.optString("uid",uid);
            if(!call.optString("nickname").isEmpty())nickname=call.optString("nickname");
            icon=call.optString("icon",icon);
            if(avatar==null)loadAvatar();
        }
        room=new HalVoiceRoom(context,this);
        room.connect(res.optString("wsUrl"),res.optString("token"));
        notifyChanged();
    }

    private String peerIdentity() {
        return String.valueOf(peerId);
    }

    private void startPairing() {
        pairing=new HalVoiceE2EE(new HalVoiceE2EEI() {
            @Override
            public void send(JSONObject msg) {
                HalVoiceRoom r=room;
                if(r==null||!r.hasParticipant(peerIdentity()))return;
                r.sendData(peerIdentity(),HalVoiceE2EE.TOPIC,msg.toString().getBytes(StandardCharsets.UTF_8));
            }

            @Override
            public void onReady(String key,String code) {
                handler.post(()->onKey(key,code));
            }
        });
        pairing.start();
    }

    private void onKey(String key,String code) {
        if(state==STATE_END||room==null)return;
        room.setKey(key);
        this.code=code;
        keyAgreedAt=System.currentTimeMillis();
        decryptError=false;
        onPeerJoined();
        state=STATE_TALK;
        // Микрофон только после ключа: без него ничего не отправляется
        if(!micStarted) {
            micStarted=true;
            room.setMicrophoneEnabled(!micMuted);
        }
        notifyChanged();
    }

    private void onPeerJoined() {
        if(talkStartMs==0)talkStartMs=System.currentTimeMillis();
        if(state==STATE_OUTGOING)state=STATE_WAIT_KEY;
    }

    //Только сервер знает, что звонок отклонён или не отвечен, пока собеседник не вошёл
    private void requestStatus() {
        JSONObject p=new JSONObject();
        if(state!=STATE_OUTGOING||uid==null)return;
        try {
            p.put("uid",uid);
        } catch(JSONException e) {
            return;
        }
        hc.hcapi.apiReq("voice.callStatus",p).whenComplete((res,err)->handler.post(()->{
            int status=res==null?-1:res.optInt("status",-1);
            if(state!=STATE_OUTGOING)return;
            if(status==2)end(END_PEER);
            else if(status==3)end(END_NO_ANSWER);
            else if(status==4)end(END_DECLINED);
            else handler.postDelayed(statusRunnable,STATUS_MS);
        }));
    }

    private void end(int reason) {
        if(state==STATE_END)return;
        state=STATE_END;
        endReason=reason;
        handler.removeCallbacks(statusRunnable);
        handler.removeCallbacks(expireRunnable);
        NotificationHelper.cancelIncomingCall(context);
        if(pairing!=null)pairing.stop();
        pairing=null;
        if(room!=null)room.disconnect();
        room=null;
        notifyChanged();
    }

    /**
     * Длительность для таймера и итога: мм:сс, после часа чч:мм:сс
     *
     * @param sec Секунды
     * @return Строка
     */
    public static String formatDuration(long sec) {
        if(sec>=3600)return String.format(Locale.US,"%02d:%02d:%02d",sec/3600,sec%3600/60,sec%60);
        return String.format(Locale.US,"%02d:%02d",sec/60,sec%60);
    }

    /**
     * Секунды разговора с входа собеседника
     *
     * @return Секунды, 0 - собеседник ещё не входил
     */
    public long getTalkSeconds() {
        return talkStartMs==0?0:Math.max(0,(System.currentTimeMillis()-talkStartMs)/1000);
    }

    @Override
    public void onConnected() {
        if(state==STATE_END||room==null)return;
        connected=true;
        startPairing();
        // Собеседник, который уже в комнате (принятый входящий), не приходит событием ParticipantConnected
        if(room.hasParticipant(peerIdentity()))onPeerJoined();
        else handler.postDelayed(statusRunnable,STATUS_MS);
        notifyChanged();
    }

    @Override
    public void onConnectError(String message) {
        Log.e(TAG,"Не удалось подключиться: "+message);
        end(END_FAILED_SERVER);
    }

    @Override
    public void onDisconnected(String reason) {
        Log.w(TAG,"Отключены: "+reason);
        end(END_LOST);
    }

    @Override
    public void onReconnecting() {
        reconnecting=true;
        notifyChanged();
    }

    @Override
    public void onReconnected() {
        reconnecting=false;
        notifyChanged();
    }

    @Override
    public void onParticipantConnected(String identity) {
        if(!identity.equals(peerIdentity())||state==STATE_END)return;
        onPeerJoined();
        notifyChanged();
    }

    @Override
    public void onParticipantDisconnected(String identity) {
        // Личный звонок кончается, когда собеседник уходит
        if(room!=null&&!room.hasParticipant(peerIdentity()))end(END_PEER);
    }

    @Override
    public void onData(String identity,String topic,byte[] data) {
        if(pairing==null||!HalVoiceE2EE.TOPIC.equals(topic)||!identity.equals(peerIdentity()))return;
        pairing.receive(new String(data,StandardCharsets.UTF_8));
    }

    @Override
    public void onVideoChanged() {
        if(room!=null)cameraOn=room.isCameraEnabled();
        notifyChanged();
    }

    @Override
    public void onEncryptionError() {
        Log.w(TAG,"Ошибка шифрования кадров");
        if(keyAgreedAt!=0&&!decryptError&&System.currentTimeMillis()-keyAgreedAt>KEY_ERROR_GRACE_MS) {
            decryptError=true;
            notifyChanged();
        }
    }
}
