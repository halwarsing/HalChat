package halwarsing.net.halchatandroid.main;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.type.HCAction;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HCSpace;
import halwarsing.net.halchatandroid.type.HNUser;
import halwarsing.net.halchatandroid.type.HalChatSpacesI;

//HalChatSpaces: пространства чата — дерево с кэшем в БД, управление, сообщения пространств, прочитанное, кто в голосовом
public class HalChatSpaces {
    private static final String TAG="HCASPACES";
    public static final int NAME_MAX=100;
    public static final int ID_MAX=32;
    private static final int MESSAGES_LIMIT=100;
    //Как на сервере (hcspace.create/rename)
    private static final Pattern NAME_PATTERN=Pattern.compile("^[а-яА-ЯЁёa-zA-Z0-9 \\[\\]\\(\\),.!?|]+$");
    private static final Pattern ID_PATTERN=Pattern.compile("^[a-zA-Zа-яА-ЯёЁ0-9]([a-zA-Zа-яА-ЯёЁ0-9_\\-]*[a-zA-Zа-яА-ЯёЁ0-9])?$");
    private static final Set<String> RESERVED_IDS=new HashSet<>(Arrays.asList("main","main-voice","main-chat"));

    private final SQLiteDatabase db;
    private final HalChat hc;
    //Шапка чата, панель пространств, голосовой и список чатов слушают одновременно
    private final List<HalChatSpacesI> listeners=new CopyOnWriteArrayList<>();

    //Права приходят только в getTree: без сети управление недоступно
    private final ConcurrentHashMap<Long,Boolean> manageRights=new ConcurrentHashMap<>();
    //Чаты, по которым идёт reloadTree
    private final ConcurrentHashMap<Long,Boolean> treeReloads=new ConcurrentHashMap<>();
    //chatId => пространство (строкой, как в getTree.voice.space и data действий 15/16) => кто в голосовом
    private final ConcurrentHashMap<Long,ConcurrentHashMap<String,List<HNUser>>> voiceUsers=new ConcurrentHashMap<>();

    public HalChatSpaces(SQLiteDatabase db,HalChat hc) {
        this.db=db;
        this.hc=hc;
    }

    //REST API

    /**
     * Загружает дерево (hcspace.getTree): пространства и непрочитанные — в БД, права и голосовые — в память.
     * Вызывается при открытии чата, после своих правок и по действиям 19 (права) и 22 (правка дерева)
     *
     * @param chatId UID чата
     * @return Future: true - дерево обновлено, false - ошибка (в БД остаётся прошлое дерево)
     */
    public CompletableFuture<Boolean> loadTree(long chatId) {
        return req("hcspace.getTree",params(chatId)).handle((res,error)->{
            if(error!=null||!isOk(res)) {
                Log.e(TAG,"getTree: "+(error!=null?error:res));
                return false;
            }
            try {
                saveTree(chatId,res);
            } catch (Exception e) {
                Log.e(TAG,"getTree",e);
                return false;
            }
            manageRights.put(chatId,res.optBoolean("canManage",false));
            voiceUsers.put(chatId,parseVoice(res.optJSONArray("voice")));
            JSONObject positions=res.optJSONObject("positions");
            long mainPos=positions==null?0:positions.optLong("0",0);
            if(mainPos>0)hc.chatGroupChats.setLastSeen(chatId,mainPos);
            notifySpaces(chatId);
            notifyVoice(chatId);
            return true;
        });
    }

    /**
     * getTree по действию: пачка действий (getActions после офлайна) даёт один запрос на чат,
     * действие во время запроса - ещё один после него
     *
     * @param chatId UID чата
     * @return void
     */
    protected void reloadTree(long chatId) {
        //Значение: true - после текущего запроса нужен ещё один
        if(treeReloads.compute(chatId,(k,again)->again!=null))return;
        loadTree(chatId).whenComplete((ok,error)->{
            if(Boolean.TRUE.equals(treeReloads.remove(chatId)))reloadTree(chatId);
        });
    }

    /**
     * Новое пространство (только при canManage). id и name проверяются до запроса
     *
     * @param chatId UID чата
     * @param parentUid uid родителя, 0 - корень
     * @param name Название
     * @param type HCSpace.TYPE_TEXT или HCSpace.TYPE_VOICE
     * @param id Короткий id (для ссылок /s/{id} и голосовых)
     * @return Future с ответом: spaceId - uid нового. Ошибки: 3 - параметр (или нет прав), 4 - id занят, 5 - лимит 100 пространств или глубина 4
     */
    public CompletableFuture<JSONObject> create(long chatId,long parentUid,String name,int type,String id) {
        String error=checkName(name);
        if(error==null)error=checkId(id);
        if(error!=null)return CompletableFuture.completedFuture(errorRes(error));
        return edit("hcspace.create",chatId,params(chatId,"spaceId",parentUid,"name",name,"type",type,"id",id,"level",0));
    }

    /**
     * Переименование (только при canManage)
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @param name Новое название
     * @return Future с ответом сервера, errorCode 3 - параметр или нет прав
     */
    public CompletableFuture<JSONObject> rename(long chatId,long spaceUid,String name) {
        String error=checkName(name);
        if(error!=null)return CompletableFuture.completedFuture(errorRes(error));
        return edit("hcspace.rename",chatId,params(chatId,"spaceId",spaceUid,"name",name));
    }

    /**
     * Удаление вместе с вложенными (только при canManage)
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @return Future с ответом сервера, errorCode 3 - параметр или нет прав
     */
    public CompletableFuture<JSONObject> delete(long chatId,long spaceUid) {
        return edit("hcspace.delete",chatId,params(chatId,"spaceId",spaceUid));
    }

    /**
     * Перенос и порядок среди соседей (только при canManage)
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @param parentUid uid нового родителя, 0 - корень
     * @param index Позиция среди соседей
     * @return Future с ответом сервера. Ошибки: 3 - параметр или нет прав, 5 - перенос в себя или глубже 4
     */
    public CompletableFuture<JSONObject> move(long chatId,long spaceUid,long parentUid,int index) {
        return edit("hcspace.move",chatId,params(chatId,"spaceId",spaceUid,"parentId",parentUid,"index",index));
    }

    /**
     * Загружает сообщения пространства в БД (fromSpace). Уведомлений не даёт: о новых сообщениях уведомляют WS и push.
     * С noRead: прочитанное отмечает экран через viewMessages
     *
     * @param chatId UID чата
     * @param spaceUid uid текстового пространства
     * @param isNew true - новее последнего сохранённого, false - старше первого
     * @return Future с количеством полученных сообщений (MESSAGES_LIMIT - есть ещё), -1 - ошибка
     */
    public CompletableFuture<Integer> loadMessages(long chatId,long spaceUid,boolean isNew) {
        HCChat chat=hc.chatGroupChats.getChatInfo(chatId);
        if(chat==null)return CompletableFuture.completedFuture(-1);
        long start=getEdgeMessageId(chatId,spaceUid,isNew);
        JSONObject p=params(chatId,"spaceId",spaceUid,"limit",MESSAGES_LIMIT);
        try {
            if(isNew) {
                p.put("start",start);
                p.put("isNew",1);
            } else if(start!=-1) {
                p.put("start",start);
            }
        } catch (JSONException e) {
            Log.e(TAG,"loadMessages",e);
        }
        return hc.chatGroupChats.getMessagesReq(p).handle((res,error)->{
            if(error!=null||!isOk(res)) {
                Log.e(TAG,"getMessages: "+(error!=null?error:res));
                return -1;
            }
            JSONArray msgs=res.optJSONArray("messages");
            if(msgs==null)return 0;
            hc.chatGroupChats.insertMessagesBatch(msgs,chat,false,false);
            return msgs.length();
        });
    }

    private CompletableFuture<JSONObject> edit(String reqAction,long chatId,JSONObject p) {
        return req(reqAction,p).thenApply(res->{
            if(isOk(res))loadTree(chatId);
            return res;
        });
    }

    private CompletableFuture<JSONObject> req(String reqAction,JSONObject p) {
        return hc.hcapi.apiReq(reqAction,p);
    }

    /**
     * Параметры запроса: chatId и пары ключ-значение
     *
     * @param chatId UID чата
     * @param kv Ключ, значение, ключ, значение...
     * @return JSON параметров
     */
    private static JSONObject params(long chatId,Object... kv) {
        JSONObject p=new JSONObject();
        try {
            p.put("chatId",chatId);
            for(int i=0;i+1<kv.length;i+=2)p.put((String)kv[i],kv[i+1]);
        } catch (JSONException e) {
            Log.e(TAG,"params",e);
        }
        return p;
    }

    private static JSONObject errorRes(String error) {
        JSONObject out=new JSONObject();
        try {
            out.put("errorCode",3);
            out.put("error",error);
        } catch (JSONException e) {
            Log.e(TAG,"errorRes",e);
        }
        return out;
    }

    public static boolean isOk(JSONObject res) {
        return res!=null&&res.optInt("errorCode",-1)==0;
    }

    //Check

    /**
     * Проверка названия, как на сервере
     *
     * @param name Название
     * @return Текст ошибки или null, если подходит
     */
    public static String checkName(String name) {
        if(name==null||name.isEmpty())return "Введите название";
        if(name.length()>NAME_MAX)return "Название — не больше "+NAME_MAX+" символов";
        if(!NAME_PATTERN.matcher(name).matches())return "В названии можно буквы, цифры, пробел и [ ] ( ) , . ! ? |";
        return null;
    }

    /**
     * Проверка id, как на сервере: буквы и цифры, внутри можно _ и -, не main, main-voice, main-chat (без учёта регистра)
     *
     * @param id Короткий id
     * @return Текст ошибки или null, если подходит
     */
    public static String checkId(String id) {
        if(id==null||id.isEmpty())return "Введите id";
        if(id.length()>ID_MAX)return "id — не больше "+ID_MAX+" символов";
        if(!ID_PATTERN.matcher(id).matches())return "В id можно буквы и цифры, внутри ещё _ и -";
        if(RESERVED_IDS.contains(id.toLowerCase(Locale.ROOT)))return "Этот id зарезервирован";
        return null;
    }

    //Local

    /**
     * Дерево из БД (работает без сети) в порядке показа, с непрочитанными и позицией прочитанного
     *
     * @param chatId UID чата
     * @return Пространства, пустой список - дерево ещё не загружалось или пространств нет
     */
    public List<HCSpace> getSpaces(long chatId) {
        List<HCSpace> out=new ArrayList<>();
        Cursor cur=db.rawQuery("SELECT s.`spaceUid`,s.`id`,s.`subId`,s.`type`,s.`name`,s.`sortOrder`,IFNULL(r.`unread`,0),IFNULL(r.`lastReaded`,0)" +
                " FROM `spaces` s LEFT JOIN `space_read` r ON r.`chatId`=s.`chatId` AND r.`spaceUid`=s.`spaceUid`" +
                " WHERE s.`chatId`=? ORDER BY s.`sortOrder`",new String[]{String.valueOf(chatId)});
        while(cur.moveToNext()) {
            HCSpace space=new HCSpace(cur.getLong(0),cur.getString(1),cur.getLong(2),cur.getInt(3),cur.getString(4),cur.getInt(5));
            space.unread=cur.getInt(6);
            space.lastReaded=cur.getLong(7);
            out.add(space);
        }
        cur.close();
        return out;
    }

    /**
     * Одно пространство из БД
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @return Пространство или null - нет в дереве (удалено или дерево не загружалось)
     */
    public HCSpace getSpace(long chatId,long spaceUid) {
        for(HCSpace s:getSpaces(chatId))if(s.uid==spaceUid)return s;
        return null;
    }

    /**
     * Есть ли сохранённое дерево (getTree хоть раз удался): иначе при ошибке панель показывает «Не удалось загрузить»
     *
     * @param chatId UID чата
     * @return true - кэш есть
     */
    public boolean hasCache(long chatId) {
        String id=String.valueOf(chatId);
        Cursor cur=db.rawQuery("SELECT EXISTS(SELECT 1 FROM `spaces` WHERE `chatId`=?) OR EXISTS(SELECT 1 FROM `space_read` WHERE `chatId`=?)",new String[]{id,id});
        boolean out=cur.moveToFirst()&&cur.getInt(0)==1;
        cur.close();
        return out;
    }

    /**
     * Сумма непрочитанных в пространствах чата (без основного чата и удалённых пространств)
     *
     * @param chatId UID чата
     * @return Количество сообщений
     */
    public int getUnreadTotal(long chatId) {
        Cursor cur=db.rawQuery("SELECT IFNULL(SUM(r.`unread`),0) FROM `space_read` r INNER JOIN `spaces` s ON s.`chatId`=r.`chatId` AND s.`spaceUid`=r.`spaceUid`" +
                " WHERE r.`chatId`=?",new String[]{String.valueOf(chatId)});
        int out=cur.moveToFirst()?cur.getInt(0):0;
        cur.close();
        return out;
    }

    /**
     * Непрочитанные в пространствах по всем чатам одним запросом (метка в списке чатов)
     *
     * @return chatId => количество (чатов без непрочитанных в пространствах нет)
     */
    public Map<Long,Integer> getUnreadTotals() {
        Map<Long,Integer> out=new HashMap<>();
        Cursor cur=db.rawQuery("SELECT r.`chatId`,SUM(r.`unread`) FROM `space_read` r INNER JOIN `spaces` s ON s.`chatId`=r.`chatId` AND s.`spaceUid`=r.`spaceUid`" +
                " WHERE r.`unread`>0 GROUP BY r.`chatId`",null);
        while(cur.moveToNext())out.put(cur.getLong(0),cur.getInt(1));
        cur.close();
        return out;
    }

    public boolean canManage(long chatId) {
        return manageRights.getOrDefault(chatId,false);
    }

    /**
     * Кто сейчас в голосовом
     *
     * @param chatId UID чата
     * @param space Пространство, как в getTree.voice.space (для «Голосового канала» - HCSpace.MAIN_VOICE_ID)
     * @return Пользователи (копия), пустой список - никого или getTree ещё не загружался
     */
    public List<HNUser> getVoiceUsers(long chatId,String space) {
        ConcurrentHashMap<String,List<HNUser>> chatVoice=voiceUsers.get(chatId);
        List<HNUser> users=chatVoice==null?null:chatVoice.get(space);
        return users==null?Collections.emptyList():new ArrayList<>(users);
    }

    /**
     * Пространство показано до сообщения msgId (вызывает экран пространства)
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @param msgId Последнее показанное сообщение
     * @return void
     */
    public void setLastReaded(long chatId,long spaceUid,long msgId) {
        if(raiseLastReaded(chatId,spaceUid,msgId)) {
            recountUnread(chatId,spaceUid,msgId);
            notifySpaces(chatId);
        }
    }

    /**
     * Сохраняет ответ getTree одной транзакцией: дерево заменяется целиком, непрочитанные — значениями сервера,
     * позиция прочитанного только растёт. notifyMode пространств не трогается
     *
     * @param chatId UID чата
     * @param res Ответ hcspace.getTree
     * @return void
     */
    private void saveTree(long chatId,JSONObject res) throws JSONException {
        JSONArray spaces=res.optJSONArray("spaces");
        JSONArray unread=res.optJSONArray("unread");
        //Пустой массив PHP приходит как [], а не {}
        JSONObject positions=res.optJSONObject("positions");
        String[] chatArg={String.valueOf(chatId)};
        db.beginTransaction();
        try {
            db.delete("spaces","chatId=?",chatArg);
            if(spaces!=null) {
                for(int i=0;i<spaces.length();i++) {
                    JSONObject s=spaces.getJSONObject(i);
                    ContentValues v=new ContentValues();
                    v.put("chatId",chatId);
                    v.put("spaceUid",s.getLong("uid"));
                    v.put("id",s.getString("id"));
                    v.put("subId",s.optLong("subId",0));
                    v.put("type",s.optInt("type",HCSpace.TYPE_TEXT));
                    v.put("name",s.getString("name"));
                    v.put("sortOrder",i);
                    db.insertWithOnConflict("spaces",null,v,SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            ContentValues zero=new ContentValues();
            zero.put("unread",0);
            db.update("space_read",zero,"chatId=?",chatArg);
            if(unread!=null) {
                for(int i=0;i<unread.length();i++) {
                    JSONObject u=unread.getJSONObject(i);
                    setUnread(chatId,u.getLong("space"),u.getInt("count"));
                }
            }
            if(positions!=null) {
                Iterator<String> keys=positions.keys();
                while(keys.hasNext()) {
                    String key=keys.next();
                    raiseLastReaded(chatId,Long.parseLong(key),positions.getLong(key));
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static ConcurrentHashMap<String,List<HNUser>> parseVoice(JSONArray voice) {
        ConcurrentHashMap<String,List<HNUser>> out=new ConcurrentHashMap<>();
        if(voice==null)return out;
        for(int i=0;i<voice.length();i++) {
            JSONObject v=voice.optJSONObject(i);
            if(v==null)continue;
            List<HNUser> users=new CopyOnWriteArrayList<>();
            JSONArray jusers=v.optJSONArray("users");
            for(int j=0;jusers!=null&&j<jusers.length();j++) {
                JSONObject u=jusers.optJSONObject(j);
                if(u!=null)users.add(new HNUser(-1,u.optLong("id"),u.optString("nickname"),u.optString("icon",null),false,null));
            }
            out.put(v.optString("space"),users);
        }
        return out;
    }

    private void ensureRead(long chatId,long spaceUid) {
        db.execSQL("INSERT OR IGNORE INTO `space_read` (`chatId`,`spaceUid`) VALUES (?,?)",new Object[]{chatId,spaceUid});
    }

    private void setUnread(long chatId,long spaceUid,int count) {
        ensureRead(chatId,spaceUid);
        db.execSQL("UPDATE `space_read` SET `unread`=? WHERE `chatId`=? AND `spaceUid`=?",new Object[]{count,chatId,spaceUid});
    }

    /**
     * Поднимает позицию прочитанного (назад не двигается)
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @param msgId uid последнего прочитанного сообщения
     * @return true, если позиция изменилась
     */
    private boolean raiseLastReaded(long chatId,long spaceUid,long msgId) {
        ensureRead(chatId,spaceUid);
        SQLiteStatement st=db.compileStatement("UPDATE `space_read` SET `lastReaded`=? WHERE `chatId`=? AND `spaceUid`=? AND `lastReaded`<?");
        st.bindLong(1,msgId);
        st.bindLong(2,chatId);
        st.bindLong(3,spaceUid);
        st.bindLong(4,msgId);
        int changed=st.executeUpdateDelete();
        st.close();
        return changed>0;
    }

    /**
     * Непрочитанные после новой позиции: не больше, чем чужих сообщений после неё в БД.
     * В БД есть не все сообщения пространства, поэтому счётчик только уменьшается, точное значение даст getTree
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @param msgId Позиция прочитанного
     * @return void
     */
    private void recountUnread(long chatId,long spaceUid,long msgId) {
        db.execSQL("UPDATE `space_read` SET `unread`=MIN(`unread`,(SELECT COUNT(*) FROM `groupChatsMessages` WHERE `chatId`=? AND `fromSpace`=?" +
                " AND `commentMsg`=-1 AND `isDelete`=0 AND `fromId`!=? AND `msgId`>?)) WHERE `chatId`=? AND `spaceUid`=?",
                new Object[]{chatId,spaceUid,hc.idUser,msgId,chatId,spaceUid});
    }

    /**
     * Первое или последнее сообщение пространства в БД (комментарии не считаются)
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @param isLast true - последнее, false - первое
     * @return uid сообщения, -1 - сообщений нет
     */
    private long getEdgeMessageId(long chatId,long spaceUid,boolean isLast) {
        Cursor cur=db.rawQuery("SELECT IFNULL("+(isLast?"MAX":"MIN")+"(`msgId`),-1) FROM `groupChatsMessages` WHERE `chatId`=? AND `fromSpace`=? AND `commentMsg`=-1 AND `isDelete`=0",
                new String[]{String.valueOf(chatId),String.valueOf(spaceUid)});
        long out=cur.moveToFirst()?cur.getLong(0):-1;
        cur.close();
        return out;
    }

    //Events

    /**
     * Новое сообщение пространства (из HalChat.dispatchNewMessage): чужое и не комментарий увеличивает непрочитанные
     *
     * @param msg Сообщение, уже сохранённое в БД (fromSpace≠0)
     * @return void
     */
    protected void onNewMessage(HCMessage msg) {
        if(msg.fromId==hc.idUser||msg.commentMsg!=-1)return;
        ensureRead(msg.chatId,msg.fromSpace);
        db.execSQL("UPDATE `space_read` SET `unread`=`unread`+1 WHERE `chatId`=? AND `spaceUid`=? AND `lastReaded`<?",
                new Object[]{msg.chatId,msg.fromSpace,msg.msgId});
        notifySpaces(msg.chatId);
    }

    /**
     * Догрузка сохранила пропущенные сообщения пространства: непрочитанных не меньше, чем чужих после позиции в БД.
     * По одному не прибавляются, как в onNewMessage: getTree мог уже посчитать их
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства
     * @return void
     */
    protected void onMissedMessages(long chatId,long spaceUid) {
        ensureRead(chatId,spaceUid);
        db.execSQL("UPDATE `space_read` SET `unread`=MAX(`unread`,(SELECT COUNT(*) FROM `groupChatsMessages` m WHERE m.`chatId`=? AND m.`fromSpace`=?" +
                        " AND m.`commentMsg`=-1 AND m.`isDelete`=0 AND m.`fromId`!=? AND m.`msgId`>`space_read`.`lastReaded`)) WHERE `chatId`=? AND `spaceUid`=?",
                new Object[]{chatId,spaceUid,hc.idUser,chatId,spaceUid});
        notifySpaces(chatId);
    }

    /**
     * Действие 20 (только WS, только свои устройства): позиция прочитанного сдвинулась на другом устройстве.
     * fromMsg - новая позиция, data {"space": uid}, 0 - основной чат
     *
     * @param action Действие
     * @return void
     */
    protected void onReadPosition(HCAction action) {
        long spaceUid;
        try {
            spaceUid=new JSONObject(action.data).optLong("space",0);
        } catch (JSONException e) {
            Log.e(TAG,"Действие 20: "+action.data,e);
            return;
        }
        if(spaceUid==0) {
            hc.chatGroupChats.setLastSeen(action.fromChat,action.fromMsg);
            return;
        }
        setLastReaded(action.fromChat,spaceUid,action.fromMsg);
    }

    /**
     * Действия 15/16 (только WS): пользователь вошёл в голосовое или вышел.
     * 15: data - JSON {"id": текстовый id пространства, "nickname", "icon"}, fromId - кто вошёл.
     * 16: data - текстовый id, fromId=0 - канал закрыт, убрать всех
     *
     * @param action Действие
     * @param isJoin true - вход (15), false - выход (16)
     * @return Future, завершается после обновления списка
     */
    protected CompletableFuture<Void> onVoiceAction(HCAction action,boolean isJoin) {
        String space=action.data;
        JSONObject info=null;
        if(isJoin) {
            try {
                info=new JSONObject(action.data);
                space=info.getString("id");
            } catch (JSONException e) {
                Log.e(TAG,"Действие 15: "+action.data,e);
                return CompletableFuture.completedFuture(null);
            }
        }
        List<HNUser> users=voiceUsers.computeIfAbsent(action.fromChat,k->new ConcurrentHashMap<>())
                .computeIfAbsent(space,k->new CopyOnWriteArrayList<>());
        if(!isJoin&&action.fromId==0)users.clear();
        else users.removeIf(u->u.id==action.fromId);
        if(isJoin)users.add(new HNUser(-1,action.fromId,info.optString("nickname",String.valueOf(action.fromId)),info.optString("icon",null),false,null));
        notifyVoice(action.fromChat);
        return CompletableFuture.completedFuture(null);
    }

    public void addListener(HalChatSpacesI listener) {
        if(!listeners.contains(listener))listeners.add(listener);
    }

    public void removeListener(HalChatSpacesI listener) {
        listeners.remove(listener);
    }

    private void notifySpaces(long chatId) {
        for(HalChatSpacesI l:listeners)l.onSpacesChanged(chatId);
    }

    private void notifyVoice(long chatId) {
        for(HalChatSpacesI l:listeners)l.onVoiceChanged(chatId);
    }
}
