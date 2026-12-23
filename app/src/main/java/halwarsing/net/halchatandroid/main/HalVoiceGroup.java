package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import halwarsing.net.halchatandroid.type.HNUser;
import halwarsing.net.halchatandroid.type.HalVoiceRoomI;

/* state - групповой голосовой
0 - вход: voice.roomJoin и подключение к комнате
1 - в голосовом
2 - конец, причина в endReason
*/

/* endReason
0 - вышел сам
1 - сервер отказал (errorText: 3 формат, 4 нет голосового, 7 не участник, 8 голос не настроен)
2 - нет связи с сервером HalChat
3 - голосовой сервер недоступен или соединение потеряно
*/

//Групповой голосовой (голосовое пространство, «Голосовой канал»): voice.roomJoin, комната LiveKit с общим ключом из пароля чата
//(HalVoiceKey, без pairing и кода сверки). Живёт дольше экрана, как HalCall
public class HalVoiceGroup implements HalVoiceRoomI {
    private static final String TAG="HCAVoiceGroup";
    public static final int STATE_JOIN=0;
    public static final int STATE_LIVE=1;
    public static final int STATE_END=2;
    public static final int END_LEAVE=0;
    public static final int END_SERVER=1;
    public static final int END_NETWORK=2;
    public static final int END_LOST=3;

    private static HalVoiceGroup current;
    private static final List<Runnable> listeners=new ArrayList<>();
    private static final Handler handler=new Handler(Looper.getMainLooper());

    private final Context context;
    private final HalChat hc;
    public final long chatId;
    public final String voiceId;
    public String title;
    public final String chatName;
    public int state=STATE_JOIN;
    public int endReason;
    public String errorText;
    public boolean connected=false,reconnecting=false,micMuted=false,cameraOn=false,decryptError=false;
    //Начало комнаты (startedAt сервера) в мс устройства, 0 - неизвестно
    public long startedAtMs=0;
    //Только у себя: identity => громкость в процентах (100 - обычная), «слушать только» одного
    private final Map<String,Integer> volumes=new HashMap<>();
    public String soloIdentity=null;
    public final Set<String> speaking=new HashSet<>();
    //Порядок входа (identity), «Вы» в participants() добавляется последней
    private final List<String> order=new ArrayList<>();
    private final Map<String,HNUser> users=new HashMap<>();

    private HalVoiceRoom room;
    private String key;

    private HalVoiceGroup(Context context,long chatId,String voiceId,String title,String chatName) {
        this.context=context.getApplicationContext();
        this.hc=((HalChatApp)this.context).getHalChat();
        this.chatId=chatId;
        this.voiceId=voiceId;
        this.title=title;
        this.chatName=chatName;
    }

    public static HalVoiceGroup getCurrent() {
        return current;
    }

    public static boolean isActive() {
        return current!=null&&current.state!=STATE_END;
    }

    /**
     * Идёт ли этот голосовой
     *
     * @param chatId UID чата
     * @param voiceId Текстовый id голосового
     * @return true - уже в нём
     */
    public static boolean isIn(long chatId,String voiceId) {
        return isActive()&&current.chatId==chatId&&current.voiceId.equals(voiceId);
    }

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
     * Вход: ключ из пароля чата → voice.roomJoin → комната. Из UI-потока, разрешение на микрофон уже есть
     * (сервис с микрофоном запускается только с открытого экрана). Прежний голосовой закрывается
     *
     * @param context Контекст
     * @param chatId UID чата
     * @param voiceId Текстовый id голосового или «main-voice»
     * @param title Название для экрана
     * @param chatName Название чата
     * @return Голосовой или null - нет пароля чата или идёт личный звонок
     */
    public static HalVoiceGroup join(Context context,long chatId,String voiceId,String title,String chatName) {
        HalChat hc=((HalChatApp)context.getApplicationContext()).getHalChat();
        String password=hc.chatGroupChats.getPasswordChat(chatId);
        HalVoiceGroup g;
        if(password==null||HalCall.isActive())return null;
        if(isIn(chatId,voiceId))return current;
        if(isActive())current.leave();
        g=new HalVoiceGroup(context,chatId,voiceId,title,chatName);
        try {
            g.key=HalVoiceKey.derive(password,chatId,voiceId);
        } catch(Exception e) {
            Log.e(TAG,"Ключ не получен",e);
            return null;
        }
        current=g;
        CallService.start(g.context);
        JSONObject p=new JSONObject();
        try {
            p.put("chatId",chatId);
            p.put("spaceId",voiceId);
        } catch(JSONException e) {
            return g;
        }
        hc.hcapi.apiReq("voice.roomJoin",p).whenComplete((res,err)->handler.post(()->g.onJoinResponse(res,err)));
        notifyChanged();
        return g;
    }

    private void onJoinResponse(JSONObject res,Throwable err) {
        if(state==STATE_END)return;
        if(err!=null||res==null) {
            end(END_NETWORK,null);
            return;
        }
        int e=res.optInt("errorCode",-1);
        if(e!=0) {
            Log.e(TAG,"roomJoin: "+e+" "+res.optString("error"));
            end(END_SERVER,res.optString("error"));
            return;
        }
        if(!res.optString("title").isEmpty())title=res.optString("title");
        long started=res.optLong("startedAt",0);
        //Секунды или миллисекунды - как пришло
        startedAtMs=started<=0?System.currentTimeMillis():started<100000000000L?started*1000:started;
        room=new HalVoiceRoom(context,this);
        //Порядок как на вебе: ключ → connect → микрофон
        room.setKey(key);
        room.connect(res.optString("wsUrl"),res.optString("token"));
        notifyChanged();
    }

    /**
     * Участники в порядке входа, «Вы» последней (identity, null - я)
     *
     * @return Список
     */
    public List<String> participants() {
        List<String> out=new ArrayList<>(order);
        out.add(null);
        return out;
    }

    /**
     * Пользователь для плитки: из getTree.voice / действий 15, иначе из HalNet (подгружается, потом обновление)
     *
     * @param identity id пользователя строкой, null - я
     * @return Пользователь или null - ещё не загружен
     */
    public HNUser getUser(String identity) {
        long id;
        if(identity==null)id=hc.idUser;
        else try {
            id=Long.parseLong(identity);
        } catch(NumberFormatException e) {
            return null;
        }
        String k=String.valueOf(id);
        //null в карте - уже загружается
        if(users.containsKey(k))return users.get(k);
        for(HNUser v:hc.chatSpaces.getVoiceUsers(chatId,voiceId))if(v.id==id) {
            users.put(k,v);
            return v;
        }
        users.put(k,null);
        hc.hnUsers.getUserByUserId(id).thenAccept(user->handler.post(()->{
            if(user==null)return;
            users.put(k,user);
            notifyChanged();
        }));
        return null;
    }

    public int getVolume(String identity) {
        Integer v=volumes.get(identity);
        return v==null?100:v;
    }

    /**
     * Громкость участника только у себя
     *
     * @param identity Участник
     * @param percent 0-200, 100 - обычная
     * @return void
     */
    public void setVolume(String identity,int percent) {
        volumes.put(identity,percent);
        applyVolumes();
    }

    /**
     * «Слушать только его»: остальные у себя замолкают
     *
     * @param identity Участник, null - вернуть всех
     * @return void
     */
    public void setSolo(String identity) {
        soloIdentity=identity;
        applyVolumes();
        notifyChanged();
    }

    private void applyVolumes() {
        if(room==null)return;
        for(String id:order) {
            boolean muted=soloIdentity!=null&&!soloIdentity.equals(id);
            room.setVolume(id,muted?0:getVolume(id)/100.0);
        }
    }

    public void setMicMuted(boolean muted) {
        micMuted=muted;
        if(room!=null&&state==STATE_LIVE)room.setMicrophoneEnabled(!muted);
        notifyChanged();
    }

    /**
     * Своя камера (разрешение CAMERA уже есть). В голосовом по умолчанию выключена
     *
     * @param on true - включить
     * @return void
     */
    public void setCameraEnabled(boolean on) {
        if(room==null||state!=STATE_LIVE)return;
        cameraOn=on;
        room.setCameraEnabled(on);
        if(on)CallService.start(context);
        notifyChanged();
    }

    public boolean isMicOn(String identity) {
        return room!=null&&(identity==null?state==STATE_LIVE&&!micMuted:room.isMicOn(identity));
    }

    public boolean hasVideo(String identity) {
        return room!=null&&room.hasVideo(identity);
    }

    /**
     * Видео участника в контейнер (без видео - контейнер очищается)
     *
     * @param identity Участник, null - я
     * @param container Контейнер плитки
     * @param fit true - кадр целиком (крупно), false - по плитке
     * @return true - видео показано
     */
    public boolean bindVideo(String identity,FrameLayout container,boolean fit) {
        if(room==null)return false;
        return room.bindTileVideo(identity,container,fit);
    }

    public boolean isScreenShare(String identity) {
        return room!=null&&room.isScreenShare(identity);
    }

    public void unbindVideo(FrameLayout container) {
        if(room!=null)room.unbindTileVideo(container);
    }

    public void unbindAllVideo() {
        if(room!=null)room.unbindAllTiles();
    }

    /**
     * Секунды с начала комнаты
     *
     * @return Секунды, 0 - ещё не вошли
     */
    public long getSeconds() {
        return startedAtMs==0?0:Math.max(0,(System.currentTimeMillis()-startedAtMs)/1000);
    }

    public void leave() {
        end(END_LEAVE,null);
    }

    private void end(int reason,String error) {
        if(state==STATE_END)return;
        state=STATE_END;
        endReason=reason;
        errorText=error;
        key=null;
        if(room!=null)room.disconnect();
        room=null;
        notifyChanged();
    }

    /**
     * Убирает закончившийся голосовой (экран закрыт)
     *
     * @return void
     */
    public static void clear() {
        if(current!=null&&current.state==STATE_END) {
            current=null;
            notifyChanged();
        }
    }

    private void syncOrder() {
        if(room==null)return;
        List<String> now=room.participants();
        order.retainAll(now);
        for(String id:now)if(!order.contains(id))order.add(id);
        if(soloIdentity!=null&&!order.contains(soloIdentity))soloIdentity=null;
    }

    @Override
    public void onConnected() {
        if(state==STATE_END||room==null)return;
        connected=true;
        state=STATE_LIVE;
        room.setMicrophoneEnabled(!micMuted);
        syncOrder();
        applyVolumes();
        notifyChanged();
    }

    @Override
    public void onConnectError(String message) {
        Log.e(TAG,"Не удалось подключиться: "+message);
        end(END_LOST,null);
    }

    @Override
    public void onDisconnected(String reason) {
        Log.w(TAG,"Отключены: "+reason);
        end(END_LOST,null);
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
        syncOrder();
        applyVolumes();
        notifyChanged();
    }

    @Override
    public void onParticipantDisconnected(String identity) {
        syncOrder();
        speaking.remove(identity);
        notifyChanged();
    }

    @Override
    public void onData(String identity,String topic,byte[] data) {}

    @Override
    public void onEncryptionError() {
        Log.w(TAG,"Ошибка шифрования кадров");
        if(!decryptError) {
            decryptError=true;
            notifyChanged();
        }
    }

    @Override
    public void onVideoChanged() {
        if(room!=null)cameraOn=room.isCameraEnabled();
        notifyChanged();
    }

    @Override
    public void onSpeakersChanged(List<String> identities) {
        Set<String> now=new HashSet<>();
        String me=room==null?null:room.localIdentity();
        for(String id:identities)now.add(id.equals(me)?"":id);
        if(now.equals(speaking))return;
        speaking.clear();
        speaking.addAll(now);
        notifyChanged();
    }

    @Override
    public void onMicChanged(boolean on) {
        //Кнопка показывает микрофон по факту: не опубликовался - выключен, нажатие попробует снова
        if(state!=STATE_LIVE||micMuted==!on)return;
        micMuted=!on;
        notifyChanged();
    }

    /**
     * Передняя камера ↔ задняя (только при включённой камере), как в личном звонке
     *
     * @return void
     */
    public void flipCamera() {
        if(room!=null&&cameraOn)room.switchCamera();
    }

    /**
     * Говорит ли участник
     *
     * @param identity Участник, null - я
     * @return true - говорит
     */
    public boolean isSpeaking(String identity) {
        return speaking.contains(identity==null?"":identity);
    }
}
