package halwarsing.net.halchatandroid.main;

import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import halwarsing.net.halchatandroid.type.HCAction;
import halwarsing.net.halchatandroid.type.HCChat;

public class HalChatActions {
    private static final String TAG="HCActions";
    private final SQLiteDatabase db;
    private final String codeUser;
    private final long userId;
    private final HalChat hc;
    private final AtomicBoolean syncInProgress=new AtomicBoolean(false);
    private final AtomicBoolean syncAgain=new AtomicBoolean(false);

    public HalChatActions(SQLiteDatabase db,String codeUser,long userId,HalChat hc) {
        this.db=db;
        this.codeUser=codeUser;
        this.userId=userId;
        this.hc=hc;
    }


    protected void syncActions() {
        if(!syncInProgress.compareAndSet(false,true)) {
            syncAgain.set(true);
            return;
        }

        try {
            long lastAction=hc.uidSystem.getUID("actions");

            JSONObject postData=new JSONObject();
            postData.put("lastAction",lastAction<0?-1:lastAction);
            hc.hcapi.apiReq("getActions",postData).whenComplete((data,error)->{
                try {
                    if(error!=null) {
                        Log.e(TAG,"Unable to sync actions",error);
                        return;
                    }
                    if(data.getLong("errorCode")==0) {
                        JSONArray actions=data.optJSONArray("actions");
                        if(actions==null)actions=new JSONArray();

                        long newestActionId=getNewestActionId(actions);

                        if(actions.length()==0)return;
                        for(int i=actions.length()-1;i>=0;i--) {
                            HCAction action=HCAction.getFromJSONAPI(actions.getJSONObject(i));
                            if(action!=null)processAction(action,true,lastAction>=0).join();
                        }

                        if(newestActionId>lastAction) {
                            hc.uidSystem.setUID("actions",newestActionId);
                        }
                    } else {
                        Log.e(TAG,"getActionsError: "+data.getLong("errorCode")+";"+data.getString("error"));
                    }
                } catch (Exception e) {
                    Log.e(TAG,"getActions",e);
                } finally {
                    syncInProgress.set(false);
                    if(syncAgain.getAndSet(false))syncActions();
                }
            });
        } catch (Exception e) {
            syncInProgress.set(false);
            if(syncAgain.getAndSet(false))syncActions();
            Log.e(TAG,"syncActions",e);
        }
    }

    private long getNewestActionId(JSONArray actions) {
        long newest=-1;
        for(int i=0;i<actions.length();i++) {
            JSONObject action=actions.optJSONObject(i);
            if(action!=null)newest=Math.max(newest,action.optLong("uid",-1));
        }
        return newest;
    }



    /**
     * Применяет действие к локальным данным
     *
     * @param action Действие с сервера
     * @param isSync true - из getActions (могло уже прийти по WS), false - по WS
     * @param notify true - показать уведомление о приглашении, если чата ещё не было в БД
     * @return Future, завершается после применения действия
     */
    protected CompletableFuture<Void> processAction(HCAction action,boolean isSync,boolean notify) {
        CompletableFuture<?> actionFuture=CompletableFuture.completedFuture(null);
        switch (action.type) {
            case 0:
                //Delete message
                hc.chatGroupChats.deleteMessageById(action.fromMsg);
                break;
            case 1:
                //Edit message
                if(action.newmsg==null) {
                    actionFuture=hc.chatGroupChats.updateMessage(action.fromChat,action.fromMsg);
                }
                break;
            case 3:
                //Invite User
                if(action.toId==hc.idUser) {
                    boolean isNewChat=!hc.chatGroupChats.hasChatInDB(action.fromChat);
                    actionFuture=hc.chatGroupChats.addNewChat(action.fromChat).handle((v,error)->{
                        if(error!=null)Log.e(TAG,"Invite addNewChat",error);
                        else if(notify&&isNewChat)hc.notifNewChat(action.fromChat,action.fromId);
                        return null;
                    });
                }
                break;
            case 5:
                //Update Chat Bot Info
                break;
            case 7:
                //Read message
                hc.chatGroupChats.markMessageRead(action.fromChat,action.fromMsg);
                break;
            case 10:
                //exit chat
                HCChat exitChat=hc.chatGroupChats.getChatInfo(action.fromChat);
                //Из личного чата выход любого участника удаляет чат на сервере (exitChat: isDelete=1, isExit=1 обоим)
                boolean isPrivate=exitChat!=null&&(exitChat.chatType==1||exitChat.chatType==3);
                if(isPrivate) {
                    hc.chatGroupChats.deleteChat(action.fromChat);
                } else if(action.fromId==hc.idUser) {
                    removeMyChat(action.fromChat,isSync);
                } else {
                    hc.chatGroupChats.deleteChatUser(action.fromChat,action.fromId);
                }
                break;
            case 11:
                //Delete Chat
                hc.chatGroupChats.deleteChat(action.fromChat);
                break;
            case 12:
                //Block user
                break;
            case 13:
                //Pin message
                actionFuture=hc.chatGroupChats.updateMessage(action.fromChat,action.fromMsg);
                break;
            case 14:
                //Unpin message
                actionFuture=hc.chatGroupChats.updateMessage(action.fromChat,action.fromMsg);
                break;
            case 15:
                //Join Voice
                actionFuture=hc.chatSpaces.onVoiceAction(action,true);
                break;
            case 16:
                //Exit Voice
                actionFuture=hc.chatSpaces.onVoiceAction(action,false);
                break;
            case 17:
                //Message reaction changed
                if(action.newmsg==null) {
                    actionFuture=hc.chatGroupChats.updateMessage(action.fromChat,action.fromMsg);
                }
                break;
            case 18:
                //Chat settings changed (name, icon, id, description, public, type)
                actionFuture=hc.chatGroupChats.refreshChat(action.fromChat);
                break;
            case 19:
                //User permissions changed. Без permissions - setNotifyMode с веба, режим уведомлений в HCA локальный
                JSONObject perm=parseData(action.data);
                if(perm!=null&&perm.has("permissions")) {
                    hc.chatGroupChats.setUserPermissions(action.fromChat,action.toId,perm.optInt("permissions",0));
                    if(action.toId==hc.idUser&&hc.chatGroupChats.hasChatInDB(action.fromChat))hc.chatSpaces.reloadTree(action.fromChat);
                }
                break;
            case 20:
                //Read position (пространство или основной чат)
                hc.chatSpaces.onReadPosition(action);
                break;
            case 21:
                //Views changed (только WS), data {uid: число}
                hc.chatGroupChats.onViewsAction(action.fromChat,action.data);
                break;
            case 22:
                //Spaces tree changed. Ошибку 3 (приглашён, isJoin=0) loadTree только пишет в лог
                if(hc.chatGroupChats.hasChatInDB(action.fromChat))hc.chatSpaces.reloadTree(action.fromChat);
                break;
            case 23:
                //Poll votes changed (только WS): перечитать, если открыт чат
                if(hc.chatInterface!=null) {
                    actionFuture=hc.chatGroupChats.updatePoll(action.fromChat,action.fromMsg).thenAccept(ok->{
                        if(ok&&hc.chatInterface!=null)hc.chatInterface.onPollChanged(action.fromChat,action.fromMsg);
                    });
                }
                break;
            case 24:
                //User kicked: меня - убрать чат, как при выходе; другого (только getActions) - из списка участников
                if(action.toId==hc.idUser) {
                    removeMyChat(action.fromChat,isSync);
                } else {
                    hc.chatGroupChats.deleteChatUser(action.fromChat,action.toId);
                }
                break;
        }
        return actionFuture.thenApply(ignored->null);
    }

    /**
     * Убирает чат, из которого я вышел или меня исключили. getActions отдаёт действие и после того, как я вошёл снова:
     * тогда удалять ли чат, решает список чатов сервера, иначе пропали бы сообщения и пароль
     *
     * @param chatId UID чата
     * @param isSync true - действие из getActions, false - по WS
     * @return void
     */
    private void removeMyChat(long chatId,boolean isSync) {
        if(!isSync)hc.chatGroupChats.deleteChat(chatId);
        else if(hc.chatGroupChats.hasChatInDB(chatId))hc.chatGroupChats.checkChats();
    }

    /**
     * data действия как JSON
     *
     * @param data Строка data
     * @return JSON или null, если data не JSON
     */
    private static JSONObject parseData(String data) {
        if(data==null||data.isEmpty())return null;
        try {
            return new JSONObject(data);
        } catch (Exception e) {
            return null;
        }
    }
}
