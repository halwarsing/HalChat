package halwarsing.net.halchatandroid.main;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCUser;
import halwarsing.net.halchatandroid.type.HNUser;

//Класс для взаимодействия с пользователями чатов
public class HalChatUsers {
    private final SQLiteDatabase db;
    private HalChat hc;
    private static final String TAG="HCU";

    public HalChatUsers(SQLiteDatabase sdb,HalChat hc) {
        db=sdb;this.hc=hc;
    }

    public boolean addUser(HCUser user) {
        Cursor userCursor=db.rawQuery("SELECT * FROM `groupChatsUsers` WHERE id=?",new String[]{String.valueOf(user.id)});
        if (!userCursor.moveToFirst()) {
            userCursor.close();
            db.execSQL("INSERT INTO `groupChatsUsers` (`id`, `chatId`, `toId`, `permissions`, `isJoin`) VALUES (?, ?, ?, ?, ?)",new String[]{String.valueOf(user.id),String.valueOf(user.chatId),String.valueOf(user.toId),String.valueOf(user.permissions),user.isJoin?"1":"0"});
            return true;
        }
        userCursor.close();
        //Права могли измениться, а приглашённый - войти
        db.execSQL("UPDATE `groupChatsUsers` SET `permissions`=?, `isJoin`=? WHERE `id`=?",new String[]{String.valueOf(user.permissions),user.isJoin?"1":"0",String.valueOf(user.id)});
        return false;
    }

    /**
     * Сколько участников чата известно устройству, без приглашённых
     *
     * @param chatId UID чата
     * @return Количество
     */
    public int getCountUsers(long chatId) {
        Cursor cursor=db.rawQuery("SELECT COUNT(*) FROM `groupChatsUsers` WHERE `chatId`=? AND `isJoin`=1",new String[]{String.valueOf(chatId)});
        int count=cursor.moveToFirst()?cursor.getInt(0):0;
        cursor.close();
        return count;
    }

    /**
     * Последний ли я из вступивших: после моего выхода сервер удалит чат, даже если остались приглашённые
     *
     * @param chatId UID чата
     * @return Future: true - последний. Сервер не отдал участников - по списку на устройстве. Нет сети - завершается ошибкой
     */
    public CompletableFuture<Boolean> isLastUser(long chatId) {
        return getChatUsers(chatId).thenApply(users->{
            if(users==null)return getCountUsers(chatId)==1;
            boolean isMeJoin=false;
            for(HCUser user:users) {
                if(!user.isJoin)continue;
                if(user.toId!=hc.idUser)return false;
                isMeJoin=true;
            }
            return isMeJoin;
        });
    }

    /**
     * Исключает участника из чата (deleteUser). Приглашённого, который ещё не вошёл, сервер не исключает
     *
     * @param chatId UID чата
     * @param userId id пользователя
     * @return Future с ответом сервера. Ошибки: 4 - админа может исключить только владелец, 5 - чат не найден или нет прав
     */
    public CompletableFuture<JSONObject> deleteUser(long chatId,long userId) {
        return hc.hcapi.apiReq("deleteUser",userParams(chatId,userId));
    }

    /**
     * Меняет права участника. Может только владелец
     *
     * @param chatId UID чата
     * @param userId id пользователя
     * @param permissions 0 - обычный, 1 - админ
     * @return Future с ответом сервера, errorCode 3 - чат не найден или вы не владелец
     */
    public CompletableFuture<JSONObject> changeUserPermissions(long chatId,long userId,int permissions) {
        JSONObject params=userParams(chatId,userId);
        try {
            params.put("permissions",permissions);
        } catch (JSONException e) {
            Log.e(TAG,"changeUserPermissions",e);
        }
        return hc.hcapi.apiReq("changeUserPermissions",params);
    }

    private static JSONObject userParams(long chatId,long userId) {
        JSONObject params=new JSONObject();
        try {
            params.put("chatId",chatId);
            params.put("userId",userId);
        } catch (JSONException e) {
            Log.e(TAG,"userParams",e);
        }
        return params;
    }

    public CompletableFuture<HCUser> getChatUser(long chatId,long userId) {
        CompletableFuture<HCUser> future=new CompletableFuture<>();
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("userId",userId);
            hc.hcapi.apiReq("getChatUser",postData).thenAccept(res->{
                try {
                    if(res.getInt("errorCode")==0) {
                        HNUser hnuser=hc.hnUsers.getUserByUserId(userId).get();
                        HCUser hcuser=getChatUserFromJson(res.getJSONObject("user"),chatId,hnuser);
                        future.complete(hcuser);
                    } else {
                        future.complete(null);
                    }
                } catch (Exception e) {
                    Log.e(TAG,"getChatUserWS",e);
                    future.completeExceptionally(e);
                }
            });
        } catch (Exception e) {
            Log.e(TAG,"getChatUser",e);
            future.completeExceptionally(e);
        }
        return future;
    }

    /**
     * Все участники и приглашённые чата с сервера
     *
     * @param chatId UID чата
     * @return Future со списком, null - ошибка сервера. Нет сети - завершается ошибкой
     */
    public CompletableFuture<List<HCUser>> getChatUsers(long chatId) {
        return loadPage(chatId,-1,new ArrayList<>());
    }

    /**
     * Страница участников и все следующие за ней
     *
     * @param chatId UID чата
     * @param lastId -1 - с начала, дальше из ответа
     * @param users Куда добавлять
     * @return Future с users
     */
    private CompletableFuture<List<HCUser>> loadPage(long chatId,long lastId,List<HCUser> users) {
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("count",1000);
            postData.put("lastId",lastId);
            return hc.hcapi.apiReq("getChatUsers",postData).thenCompose(res->{
                try {
                    if(res.getInt("errorCode")==0) {
                        JSONArray usersArr=res.getJSONArray("users");
                        for(int i=0;i<usersArr.length();i++) {
                            JSONObject userJson=usersArr.getJSONObject(i);
                            HNUser hnUser=hc.hnUsers.jsonInfoUserToHNUser(userJson);
                            hc.hnUsers.addUser(hnUser);
                            HCUser chatUser=getChatUserFromJson(userJson,chatId,hnUser);
                            addUser(chatUser);
                            users.add(chatUser);
                        }
                        long next=res.optLong("lastId",-1);
                        return next>0?loadPage(chatId,next,users):CompletableFuture.completedFuture(users);
                    } else {
                        Log.e(TAG,"getChatsUsersCW: "+res);
                    }
                } catch (Exception e) {
                    Log.e(TAG,"getChatUsersCW",e);
                }
                return CompletableFuture.completedFuture(null);
            });
        } catch (Exception e) {
            Log.e(TAG,"getChatUsers",e);
        }
        return CompletableFuture.completedFuture(null);
    }

    public long getOtherChatUserId(long chatId,long currentUserId) {
        Cursor userCursor=db.rawQuery(
                "SELECT `toId` FROM `groupChatsUsers` " +
                        "WHERE `chatId`=? AND `toId`!=? AND `isJoin`=1 " +
                        "ORDER BY `uid` DESC LIMIT 1",
                new String[]{String.valueOf(chatId),String.valueOf(currentUserId)}
        );
        try {
            return userCursor.moveToFirst()?userCursor.getLong(0):-1;
        } finally {
            userCursor.close();
        }
    }

    protected HCUser getChatUserFromJson(JSONObject user,long chatId,HNUser hnUser) throws JSONException {
        HCUser out=new HCUser(
                -1,
                user.getLong("uid"),
                chatId,
                user.getLong("id"),
                (byte)user.getInt("permissions"),
                user.optInt("isJoin",1)==1,
                hnUser
        );
        out.joined=user.optLong("time");
        out.lastOnline=user.optLong("lastOnline");
        out.isOwner=user.optInt("isOwner")==1;
        return out;
    }
}
