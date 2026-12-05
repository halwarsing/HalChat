package halwarsing.net.halchatandroid.main;

import static halwarsing.net.halchatandroid.main.HalChatFunctionsLib.getTimeFromSeconds;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;


import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;


import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import halwarsing.net.halchatandroid.encryption.AESGCMHelper;
import halwarsing.net.halchatandroid.encryption.HalChatCipher;
import halwarsing.net.halchatandroid.type.AILoRA;
import halwarsing.net.halchatandroid.type.AIModel;
import halwarsing.net.halchatandroid.type.ChatListI;
import halwarsing.net.halchatandroid.type.ChatPlugin;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCFile;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HCPlugin;
import halwarsing.net.halchatandroid.type.HCUser;
import halwarsing.net.halchatandroid.type.HNUser;
import halwarsing.net.halchatandroid.type.MessageReaction;
import halwarsing.net.halchatandroid.type.PersonAI;
import halwarsing.net.halchatandroid.type.Pixel;
import okhttp3.HttpUrl;
import okhttp3.MultipartBody;
import okhttp3.Request;


//Класс для взаимодействия с чатами
public class HalChatGroupChats {
    private static final String TAG="HCAHCGC";
    private static final int MESSAGE_SEARCH_INDEX_BATCH_SIZE=200;
    private static final String QUEUED_ATTACHMENTS_KEY="_queuedAttachments";
    private static final long[] SEND_RETRY_DELAYS_MS={1000,2000,5000,10000,30000};
    private final SQLiteDatabase db;
    private final String codeUser;
    private final long userId;
    private final HalChat hc;

    private static final ForkJoinPool cryptoPool = new ForkJoinPool(Math.max(2, Runtime.getRuntime().availableProcessors() - 1));

    private HCGCSendMessage sendMessageEvent;

    private List<HCFileOrder> orderChatFiles=new ArrayList<>();
    private HCFileUploadEvent fileUploadEvent;

    private final ConcurrentHashMap<Long,Long> lastChatIds=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long,CompletableFuture<HCMessage>> messageUpdateChains=
            new ConcurrentHashMap<>();
    private final Set<Long> readMessages=ConcurrentHashMap.newKeySet();
    private final Set<Long> sendMessagesInFlight=ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<Long,Integer> sendMessageRetryAttempts=new ConcurrentHashMap<>();
    private final AtomicBoolean sendMessageRetryScheduled=new AtomicBoolean(false);
    private final Handler sendMessageRetryHandler=new Handler(Looper.getMainLooper());
    private final AtomicBoolean checkChatsInProgress = new AtomicBoolean(false);
    private final AtomicBoolean checkChatsAgain = new AtomicBoolean(false);

    public boolean hasPrivateChat(long toId) {
        Cursor userCur=db.rawQuery("SELECT * FROM `groupChatsUsers` WHERE `toId`=?",new String[]{String.valueOf(toId)});
        if(userCur.moveToFirst()) {
            do {
                Cursor userChat = db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=? AND `chatType`=1",new String[]{String.valueOf(userCur.getLong(2))});
                //TODO Добавить проверку что пользователь тоже находится в этом чате.
                if(userChat.moveToFirst()) {
                    userChat.close();
                    return true;
                }
                userChat.close();
            } while (userCur.moveToNext());
        }
        userCur.close();
        return false;
    }

    public long getPrivateChat(long toId) {
        Cursor userCur=db.rawQuery("SELECT * FROM `groupChatsUsers` WHERE `toId`=?",new String[]{String.valueOf(toId)});
        if(userCur.moveToFirst()) {
            do {
                Cursor userChat = db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=? AND `chatType`=1",new String[]{String.valueOf(userCur.getLong(2))});
                //Добавить проверку что пользователь тоже находится в этом чате.
                if(userChat.moveToFirst()) {
                    long out=userChat.getLong(1);
                    userChat.close();
                    return out;
                }
                userChat.close();
            } while (userCur.moveToNext());
        }
        userCur.close();
        return -1;
    }

    public CompletableFuture<HCChat> getInfoChatOnline(long chatId) {
        CompletableFuture<HCChat> future=new CompletableFuture<>();
        if(hasChatInDB(chatId)) {
            future.complete(getChatInfo(chatId));
            return future;
        }

        try {
            JSONObject params = new JSONObject();
            params.put("chatId", chatId);
            hc.hcapi.apiReq("getChat", params).thenAccept(data -> {
                try {
                    if(data.getInt("errorCode")==0) {
                        future.complete(getChatFromJSON(data.getJSONObject("data")));
                    } else {
                        Log.e(TAG,"Error getChat: "+data.getInt("errorCode")+";"+data.getString("error"));
                        future.complete(null);
                    }
                } catch (JSONException e) {
                    Log.e(TAG,"getChat",e);
                    future.complete(null);
                }
            });
        } catch (JSONException e) {
            Log.e(TAG,"getInfoChatOnline",e);
            future.complete(null);
        }

        return future;
    }

    public boolean hasMessagesChat(long chatId) {
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? LIMIT 1",new String[]{String.valueOf(chatId)});
        if(cursor.moveToFirst()) {
            cursor.close();
            return true;
        }

        cursor.close();
        return false;
    }

    //Get AI Model
    public AIModel getAIModel(long ai_model) {
        Cursor cursor=db.rawQuery("SELECT * FROM `ai_models` WHERE `modelId`=?",new String[]{String.valueOf(ai_model)});
        if(cursor.moveToFirst()) {
            AIModel out=AIModel.fromCursor(cursor);
            cursor.close();
            return out;
        }

        cursor.close();
        return null;
    }

    //Get AI LoRA
    public AILoRA getAILoRA(long ai_lora) {
        Cursor cursor=db.rawQuery("SELECT * FROM `ai_lora` WHERE `loraId`=?",new String[]{String.valueOf(ai_lora)});
        if(cursor.moveToFirst()) {
            AILoRA out=AILoRA.fromCursor(cursor);
            cursor.close();
            return out;
        }

        cursor.close();
        return null;
    }

    //Add Plugin If Not Exists
    public void addPlugin(HCPlugin plugin) {
        Cursor cursor=db.rawQuery("SELECT * FROM `plugins` WHERE `pluginId`=?",new String[]{String.valueOf(plugin.pluginId)});

        if(cursor.moveToFirst()) {
            //Проверка на новую версию
            HCPlugin origPlugin=HCPlugin.fromCursor(cursor);
            if(plugin.versionCode>origPlugin.versionCode) {
                db.execSQL("UPDATE `plugins` SET `versionCode`=?, `version`=? WHERE `pluginId`=?",new String[]{String.valueOf(plugin.versionCode),plugin.version,String.valueOf(plugin.pluginId)});
                //Чтобы обновила файл при повторной загрузке
                hc.hd.deleteFile(plugin.plugin);
            }

            cursor.close();
            return;
        }

        cursor.close();
        db.execSQL("INSERT INTO `plugins` (`pluginId`, `name`, `description`, `icon`, `plugin`, `type`, `version`, `versionCode`) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",new String[]{
                String.valueOf(plugin.pluginId),
                plugin.name,
                plugin.description,
                plugin.icon,
                plugin.plugin,
                String.valueOf(plugin.type),
                plugin.version,
                String.valueOf(plugin.versionCode)
        });
    }

    //Add Chat Plugin If Not Exists
    public void addChatPlugin(ChatPlugin chatPlugin) {
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsPlugins` WHERE `chatPluginId`=?",new String[]{String.valueOf(chatPlugin.chatPluginId)});

        if(cursor.moveToFirst()) {
            cursor.close();
            return;
        }

        cursor.close();
        db.execSQL("INSERT INTO `groupChatsPlugins` (`chatPluginId`, `chatId`, `pluginId`, `dataId`, `dataType`) VALUES (?, ?, ?, ?, ?)",new String[]{
                String.valueOf(chatPlugin.chatPluginId),
                String.valueOf(chatPlugin.chatId),
                String.valueOf(chatPlugin.plugin.pluginId),
                String.valueOf(chatPlugin.dataId),
                String.valueOf(chatPlugin.dataType)
        });
    }

    //Add AI Person If Not Exists
    public void addPersonAI(PersonAI personAI) {
        Cursor cursor=db.rawQuery("SELECT * FROM `ai_person` WHERE `personId`=?",new String[]{String.valueOf(personAI.personId)});

        if(cursor.moveToFirst()) {
            cursor.close();
            return;
        }

        cursor.close();
        db.execSQL("INSERT INTO `ai_person` (`personId`, `name`, `description`, `version`, `pluginId`, `ai_model`, `ai_loras`, `deviceConfig`, `aiConfig`, `personConfig`) VALUES (?,?,?,?,?,?,?,?,?,?)",new String[]{
                String.valueOf(personAI.personId),
                personAI.name,
                personAI.description,
                String.valueOf(personAI.version),
                String.valueOf(personAI.pluginId),
                String.valueOf(personAI.ai_model),
                personAI.ai_loras.toString(),
                personAI.deviceConfig.toString(),
                personAI.aiConfig.toString(),
                personAI.personConfig.toString()
        });
    }

    //Add AI Model If Not Exists
    public void addAIModel(AIModel model) {
        Cursor cursor=db.rawQuery("SELECT * FROM `ai_models` WHERE `modelId`=?",new String[]{String.valueOf(model.modelId)});

        if(cursor.moveToFirst()) {
            cursor.close();;
            return;
        }

        cursor.close();
        db.execSQL("INSERT INTO `ai_models` (`modelId`, `files`, `name`, `description`, `countFiles`, `sizeFiles`, `quantanization`, `countParameters`, `isMobileSupport`) VALUES (?,?,?,?,?,?,?,?,?)",new String[]{
                String.valueOf(model.modelId),
                model.files.toString(),
                model.name,
                model.description,
                String.valueOf(model.countFiles),
                String.valueOf(model.sizeFiles),
                String.valueOf(model.quantanization),
                String.valueOf(model.countParameters),
                model.isMobileSupport?"1":"0"
        });
    }

    //Add AI LoRA If Not Exists
    public void addAILoRA(AILoRA loRA) {
        Cursor cursor=db.rawQuery("SELECT * FROM `ai_lora` WHERE `loraId`=?",new String[]{String.valueOf(loRA.loraId)});

        if(cursor.moveToFirst()) {
            cursor.close();
            return;
        }

        cursor.close();
        db.execSQL("INSERT INTO `ai_lora` (`loraId`, `name`, `description`, `file`, `size`, `ai`) VALUES(?,?,?,?,?,?)",new String[]{
                String.valueOf(loRA.loraId),
                loRA.name,
                loRA.description,
                loRA.file,
                String.valueOf(loRA.size),
                String.valueOf(loRA.ai)
        });
    }

    public CompletableFuture<List<ChatPlugin>> getPluginsChat(long chatId) {
        CompletableFuture<List<ChatPlugin>> future=new CompletableFuture<>();

        JSONObject postData=new JSONObject();
        try {
            postData.put("chatId",chatId);
            hc.hcapi.apiReq("getInfoPlugins",postData).thenAccept(odata->{
                try {
                    if(odata.getLong("errorCode")==0) {
                        JSONArray plugins=odata.getJSONArray("plugins");

                        for(int j=0;j<plugins.length();j++) {
                            JSONObject data=plugins.getJSONObject(j);

                            long pluginId = data.getLong("pluginId");
                            String name = data.getString("name");
                            String description = data.getString("description");
                            String icon = data.getString("icon");
                            String plugin = data.getString("plugin");
                            String version = data.getString("version");
                            int versionCode = data.getInt("versionCode");
                            long chatPluginId = data.getLong("chatPluginId");
                            long dataId = data.getLong("dataId");
                            int dataType = data.getInt("dataType");
                            int type = data.getInt("type");

                            HCPlugin pluginNew = new HCPlugin(0, pluginId, name, description, icon, plugin, type, version, versionCode);
                            ChatPlugin chatPluginNew = new ChatPlugin(pluginNew, 0, chatPluginId, chatId, dataType, dataId);

                            addPlugin(pluginNew);
                            addChatPlugin(chatPluginNew);

                            switch (dataType) {
                                //Person AI
                                case 1:
                                    JSONObject dataJ = data.getJSONObject("data");
                                    PersonAI personAI = new PersonAI(0, dataJ.getLong("uid"), dataJ.getString("name"), dataJ.getString("description"), dataJ.getInt("version"),
                                            pluginNew.pluginId, dataJ.getLong("ai_model"), dataJ.getJSONArray("ai_loras"), dataJ.getJSONObject("deviceConfig"), dataJ.getJSONObject("aiConfig"),
                                            dataJ.getJSONObject("personConfig"));

                                    addPersonAI(personAI);

                                    AIModel aiModel = new AIModel(0, personAI.ai_model, dataJ.getJSONArray("ai_model_files"), dataJ.getString("ai_model_name"),
                                            dataJ.getString("ai_model_desc"), dataJ.getInt("ai_model_count_files"), dataJ.getLong("ai_model_size_files"),
                                            dataJ.getInt("ai_model_quantanization"), (float) dataJ.getDouble("ai_model_cparameters"), dataJ.getBoolean("ai_model_is_mobile_support"));

                                    addAIModel(aiModel);

                                    JSONArray ai_loras_info = dataJ.getJSONArray("ai_loras_info");
                                    JSONArray ai_loras_files = dataJ.getJSONArray("ai_loras_files");

                                    for (int i = 0; i < personAI.ai_loras.length(); i++) {
                                        JSONArray loraIDWeight=personAI.ai_loras.getJSONArray(i);
                                        long loraId = loraIDWeight.getLong(0);
                                        JSONObject loraInfo = ai_loras_info.getJSONObject(i);
                                        String loraFile = ai_loras_files.getString(i);

                                        AILoRA loRA = new AILoRA(0, loraId, loraInfo.getString("name"), loraInfo.getString("description"), loraFile, loraInfo.getLong("size"), personAI.ai_model);
                                        addAILoRA(loRA);
                                    }

                                    break;
                                default:
                                    break;
                            }
                        }
                    }

                    List<ChatPlugin> out=new ArrayList<>();
                    Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsPlugins` WHERE `chatId`=?", new String[]{String.valueOf(chatId)});

                    if(cursor.moveToFirst()) {
                        int pluginIdIDX=cursor.getColumnIndex("pluginId");
                        if(pluginIdIDX>=0) {
                            do {
                                Cursor aiCursor = db.rawQuery("SELECT * FROM `plugins` WHERE `pluginId`=?", new String[]{cursor.getString(pluginIdIDX)});

                                if(aiCursor.moveToFirst()) {
                                    HCPlugin plugin=HCPlugin.fromCursor(aiCursor);
                                    ChatPlugin chatPlugin=ChatPlugin.fromCursor(cursor,plugin);

                                    //Значит указаны данные и их нужно получить
                                    if(chatPlugin.dataType>0&&chatPlugin.dataId>0) {
                                        switch (chatPlugin.dataType) {
                                            case 1:
                                                //Person AI
                                                Cursor personAICursor=db.rawQuery("SELECT * FROM `ai_person` WHERE `personId`=?",new String[]{String.valueOf(chatPlugin.dataId)});

                                                if(personAICursor.moveToFirst()) {
                                                    chatPlugin.data=PersonAI.fromCursor(personAICursor);
                                                } else {
                                                    Log.e(TAG,"Person AI no found!");
                                                }

                                                personAICursor.close();
                                                break;
                                            default:
                                                break;
                                        }
                                    }

                                    out.add(chatPlugin);
                                }

                                aiCursor.close();
                            } while (cursor.moveToNext());
                        }
                    }

                    cursor.close();

                    future.complete(out);
                } catch (JSONException e) {
                    Log.e(TAG,"Error JSON getInfoPlugins: ",e);
                }
            }).exceptionally(v->{

                List<ChatPlugin> out=new ArrayList<>();
                Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsPlugins` WHERE `chatId`=?", new String[]{String.valueOf(chatId)});

                if(cursor.moveToFirst()) {
                    int pluginIdIDX=cursor.getColumnIndex("pluginId");
                    if(pluginIdIDX>=0) {
                        do {
                            Cursor aiCursor = db.rawQuery("SELECT * FROM `plugins` WHERE `pluginId`=?", new String[]{cursor.getString(pluginIdIDX)});

                            if(aiCursor.moveToFirst()) {
                                HCPlugin plugin=HCPlugin.fromCursor(aiCursor);
                                ChatPlugin chatPlugin=ChatPlugin.fromCursor(cursor,plugin);

                                //Значит указаны данные и их нужно получить
                                if(chatPlugin.dataType>0&&chatPlugin.dataId>0) {
                                    switch (chatPlugin.dataType) {
                                        case 1:
                                            //Person AI
                                            Cursor personAICursor=db.rawQuery("SELECT * FROM `ai_person` WHERE `personId`=?",new String[]{String.valueOf(chatPlugin.dataId)});

                                            if(personAICursor.moveToFirst()) {
                                                chatPlugin.data=PersonAI.fromCursor(personAICursor);
                                            } else {
                                                Log.e(TAG,"Person AI no found!");
                                            }

                                            personAICursor.close();
                                            break;
                                        default:
                                            break;
                                    }
                                }

                                out.add(chatPlugin);
                            }

                            aiCursor.close();
                        } while (cursor.moveToNext());
                    }
                }

                cursor.close();

                future.complete(out);
                return null;
            });
        } catch (JSONException e) {
            Log.e(TAG,"Error JSON getPluginsChat: ",e);
        }

        return future;
    }

    private static class HCFileOrder {
        protected File file;
        protected String contentType;
        protected long chatId;
        protected int uid;
        public HCFileOrder(File file,String contentType,long chatId,int uid) {
            this.file=file;
            this.contentType=contentType;
            this.chatId=chatId;
            this.uid=uid;
        }
    }

    protected interface HCFileUploadEvent {
        void onUpload(HCFile file, int uid);
        void onProgress(HCFile file,int uid,int percent);
    }

    public HalChatGroupChats(SQLiteDatabase sdb,String codeUser, long userId,HalChat hc) {
        db=sdb;
        this.codeUser=codeUser;
        this.hc=hc;
        this.userId=userId;
    }



    //Проверка есть ли список пользователей
    public void checkChatsUsers() {
        Log.d(TAG,"Start scanning chats users");
    }

    protected void deleteChatUser(long chatId,long toId) {
        db.execSQL("DELETE FROM `groupChatsUsers` WHERE `chatId`=? AND `toId`=?", new String[]{String.valueOf(chatId),String.valueOf(toId)});
    }

    public void updateIcon(String id,long uid) {
        db.execSQL("UPDATE `groupChats` SET `icon`=? WHERE `uid`=?",new String[]{id,String.valueOf(uid)});
    }

    protected CompletableFuture<Void> addNewChat(long chatId) {
        try {
            if (!hasChatInDB(chatId)) {
                JSONObject postData = new JSONObject();
                postData.put("chatId", chatId);
                return hc.hcapi.apiReq("getChat", postData).thenAccept(data -> {
                    try {
                        if(data.getInt("errorCode")==0) {
                            HCChat chat=getChatFromJSON(data.getJSONObject("data"));
                            if (!hasChatInDB(chatId)) {
                                Log.e(TAG,"NEW CHAT: "+chat.icon);
                                db.execSQL("INSERT OR IGNORE INTO `groupChats` (`chatUID`, `id`, `name`, `icon`, `fromMe`, `created`, `publicType`, `isAllowMessages`, `chatType`, `isAllowComments`, `description`, `isAI`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", new String[]{
                                        String.valueOf(chat.chatUID),
                                        chat.id,
                                        chat.name,
                                        chat.icon,
                                        chat.fromMe ? "1" : "0",
                                        String.valueOf(chat.created),
                                        String.valueOf(chat.publicType),
                                        chat.isAllowMessages ? "1" : "0",
                                        String.valueOf(chat.chatType),
                                        chat.isAllowComments ? "1" : "0",
                                        chat.description,
                                        chat.isAI?"1":"0"
                                });
                            }
                            hc.passwordSync.requestMissingPassword(chat.chatUID);
                            hc.hd.addHalDriveFile(chat.icon);
                            hc.onNewChat(getChatInfo(chatId));
                        } else {
                            Log.e(TAG,"getChat: "+data.getString("error")+";"+data.getInt("errorCode"));
                        }
                    } catch (Exception e) {
                        Log.e(TAG,"getChat",e);
                    }
                });
            }
        } catch (Exception e) {
            Log.e(TAG,"Error in addNewChat",e);
        }
        return CompletableFuture.completedFuture(null);
    }

    //Проверка на отправку сообщений
    protected void checkSendMessages() {
        Cursor sendCur=db.rawQuery("SELECT * FROM `sendMessages`",null);
        if(sendCur.moveToFirst()) {
            do {
                long queueUid=-1;
                try {
                    queueUid=sendCur.getLong(sendCur.getColumnIndexOrThrow("uid"));
                    final long uid=queueUid;
                    if(!sendMessagesInFlight.add(uid))continue;
                    long t=System.currentTimeMillis();
                    JSONObject mdata=null;
                    String sdata=sendCur.getString(sendCur.getColumnIndexOrThrow("data"));
                    if(sdata!=null&&!sdata.equals("null")&&!sdata.equals("NULL"))mdata=new JSONObject(sdata);
                    JSONArray attachments=new JSONArray();
                    if(mdata!=null) {
                        JSONArray queuedAttachments=mdata.optJSONArray(QUEUED_ATTACHMENTS_KEY);
                        if(queuedAttachments!=null)attachments=queuedAttachments;
                        mdata.remove(QUEUED_ATTACHMENTS_KEY);
                        if(mdata.length()==0)mdata=null;
                    }
                    HCMessage msg=new HCMessage(-1,-1,
                            sendCur.getLong(sendCur.getColumnIndexOrThrow("chatId")),
                            sendCur.getLong(sendCur.getColumnIndexOrThrow("fromId")),t/1000L,
                            sendCur.getLong(sendCur.getColumnIndexOrThrow("answerMsg")),
                            sendCur.getLong(sendCur.getColumnIndexOrThrow("commentMsg")),
                            sendCur.getString(sendCur.getColumnIndexOrThrow("message")),attachments,
                            sendCur.getString(sendCur.getColumnIndexOrThrow("soundMsg")),
                            sendCur.getString(sendCur.getColumnIndexOrThrow("dataBot")),
                            sendCur.getString(sendCur.getColumnIndexOrThrow("recordMic")),
                            getEncryptIdFromCursor(sendCur,sendCur.getColumnIndexOrThrow("encryptId")),
                            false,false,false,sendCur.getInt(sendCur.getColumnIndexOrThrow("type")),true,true,
                            mdata,sendCur.getLong(sendCur.getColumnIndexOrThrow("shareId")),
                            sendCur.getLong(sendCur.getColumnIndexOrThrow("pixelId")),false,
                            sendCur.getInt(sendCur.getColumnIndexOrThrow("v")));

                    sendMessage(msg,null).whenComplete((data,error)->{
                        try {
                            if(error!=null) {
                                Log.e(TAG,"Unable to resend queued message "+uid,error);
                                scheduleSendMessagesRetry(uid);
                                return;
                            }
                            if(data==null||data.optInt("errorCode",-1)!=0) {
                                Log.e(TAG,"Queued message was not accepted: "+data);
                                return;
                            }

                            db.delete("sendMessages","uid=?",new String[]{String.valueOf(uid)});
                            sendMessageRetryAttempts.remove(uid);
                            JSONObject deliveredJSON=data.optJSONObject("message");
                            if(deliveredJSON!=null) {
                                HCMessage delivered=jsonMsgToHCMSG(deliveredJSON);
                                hc.runEvent("onNewMessage",data,delivered);
                            }
                        } catch(Exception parseError) {
                            Log.e(TAG,"Unable to process queued message response",parseError);
                        } finally {
                            sendMessagesInFlight.remove(uid);
                        }
                    });
                } catch (Exception e) {
                    if(queueUid!=-1)sendMessagesInFlight.remove(queueUid);
                    Log.e(TAG,"SM",e);
                }
            } while (sendCur.moveToNext());
        }
        sendCur.close();
    }

    protected void onNetworkAvailable() {
        sendMessageRetryAttempts.clear();
        checkSendMessages();
    }

    private void scheduleSendMessagesRetry(long uid) {
        int attempt=sendMessageRetryAttempts.merge(uid,1,Integer::sum);
        if(attempt>SEND_RETRY_DELAYS_MS.length)return;
        if(!sendMessageRetryScheduled.compareAndSet(false,true))return;

        sendMessageRetryHandler.postDelayed(()->{
            sendMessageRetryScheduled.set(false);
            TaskExecutorManager.getInstance().submitSend("queuedMessagesRetry",()->{
                checkSendMessages();
                return null;
            });
        },SEND_RETRY_DELAYS_MS[attempt-1]);
    }

    //Проверка новых сообщений
    protected void checkChats() {
        if (!checkChatsInProgress.compareAndSet(false, true)) {
            checkChatsAgain.set(true);
            return;
        }

        //Copy Message LastIDS Chats
        //Чаты, которые были до запроса: созданные во время запроса не удаляются, даже если их ещё нет в ответе
        Set<Long> localChats=new HashSet<>();
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `isDelete`=0",null);
        if (chatCur.moveToFirst()) {
            do {
                try {
                    HCChat chat=getChatFromCursor(chatCur);
                    localChats.add(chat.chatUID);
                    HCMessage lmsg=getLastMessage(chat);
                    if(lmsg==null) {
                        lastChatIds.put(chat.chatUID,-1L);
                    } else {
                        lastChatIds.put(chat.chatUID,lmsg.uid);
                    }
                } catch (JSONException e) {
                    Log.e(TAG,"CopyLIDS",e);
                }
            } while (chatCur.moveToNext());
        }

        chatCur.close();

        Log.e(TAG,"Successfully CopyLIDS");


        Log.d(TAG,"Start scanning chats");

        hc.hcapi.apiReq("getListChats",new JSONObject()).whenComplete((jsonObject, error)->{
            try {
                if (error != null) {
                    Log.e(TAG, "Unable to check chats", error);
                    return;
                }

                if (jsonObject.getInt("errorCode") == 0) {
                    JSONArray chats = jsonObject.getJSONArray("chats");
                    deleteChatsAbsentOnServer(localChats,chats);

                    if (chats.length()>0) {
                        List<JSONObject> listChats=new ArrayList<>();

                        for (int i=0;i<chats.length();i++) {
                            JSONObject addOut=chats.getJSONObject(i);
                            if (addOut.isNull("lastMessage")||!hasPasswordChat(addOut.getLong("uid"))) {
                                addOut.put("chatTime",addOut.getLong("created"));
                            } else {
                                addOut.put("chatTime",addOut.getJSONObject("lastMessage").getLong("time"));
                            }
                            listChats.add(addOut);
                        }

                        listChats.sort((o1, o2) -> {
                            try {
                                return o1.getLong("chatTime") < o2.getLong("chatTime") ? 1 : -1;
                            } catch (JSONException e) {
                                Log.e(TAG, "Error json in sort", e);
                            }
                            return 0;
                        });

                        for (int i=0;i<listChats.size();i++) {
                            JSONObject chat=listChats.get(i);
                            if (!hasChatInDB(chat.getLong("uid"))) {
                                addNewChat(chat.getLong("uid"));
                                Log.e(TAG,"Add new chat");
                            } else {
                                checkNUpdateChatInfo(getChatFromJSON(chat));
                                updateAllPollsChat(chat.getLong("uid"));
                            }
                        }

                        Log.e(TAG,"Scanning chats is over");
                        Log.e(TAG,"Start loading messages");
                        hc.chatGroupChats.loadMessages();
                    } else {
                        Log.e(TAG,"No chats");
                    }
                } else {
                    Log.d(TAG, "Error checkChats: " + jsonObject.getInt("errorCode") + ";" + jsonObject.getString("error"));
                }
            } catch (Exception e) {
                Log.e(TAG,"getListChats",e);
            } finally {
                finishCheckChats();
            }
        });
    }

    /**
     * Удаляет локальные чаты, которых нет в списке чатов пользователя на сервере (чат удалён, пользователь вышел или исключён)
     *
     * @param localChats UID чатов, которые были в БД до запроса getListChats
     * @param chats Список чатов из ответа getListChats
     * @return void
     */
    private void deleteChatsAbsentOnServer(Set<Long> localChats,JSONArray chats) {
        Set<Long> serverChats=new HashSet<>();
        for(int i=0;i<chats.length();i++) {
            JSONObject chat=chats.optJSONObject(i);
            if(chat!=null)serverChats.add(chat.optLong("uid",-1));
        }
        for(long chatId:localChats) {
            if(serverChats.contains(chatId))continue;
            Log.e(TAG,"Чата нет на сервере, удаляем: "+chatId);
            deleteChat(chatId);
        }
    }

    private void finishCheckChats() {
        checkChatsInProgress.set(false);
        if (checkChatsAgain.getAndSet(false)) {
            checkChats();
        }
    }

    private void checkNUpdateChatInfo(HCChat chat) {
        if (chat == null) {
            return;
        }

        boolean changed=false;
        HCChat origChat=getChatInfo(chat.chatUID);
        if (origChat == null) {
            db.execSQL(
                    "UPDATE `groupChats` SET `isDelete`=0 WHERE `chatUID`=?",
                    new String[]{String.valueOf(chat.chatUID)}
            );
            origChat=getChatInfo(chat.chatUID);
            changed=origChat!=null;
        }
        if (origChat == null) {
            return;
        }

        if(origChat.chatType!=chat.chatType) {
            updateChatType(origChat.uid,chat);
            changed=true;
        }

        if(!origChat.description.equals(chat.description)) {
            db.execSQL("UPDATE `groupChats` SET `description`=? WHERE `uid`=?",new String[]{String.valueOf(chat.description),String.valueOf(origChat.uid)});
            changed=true;
        }

        if(origChat.fromMe!=chat.fromMe) {
            //Сменился владелец чата
            db.execSQL("UPDATE `groupChats` SET `fromMe`=? WHERE `uid`=?",new String[]{chat.fromMe?"1":"0",String.valueOf(origChat.uid)});
            changed=true;
        }

        if(!origChat.icon.equals(chat.icon)) {
            db.execSQL("UPDATE `groupChats` SET `icon`=? WHERE `uid`=?", new String[]{String.valueOf(chat.icon), String.valueOf(origChat.uid)});
            hc.hd.addHalDriveFile(chat.icon);
            changed=true;
        }

        if(!origChat.name.equals(chat.name)) {
            db.execSQL("UPDATE `groupChats` SET `name`=? WHERE `uid`=?",new String[]{String.valueOf(chat.name),String.valueOf(origChat.uid)});
            changed=true;
        }

        if(origChat.isAllowComments!=chat.isAllowComments) {
            db.execSQL("UPDATE `groupChats` SET `isAllowComments`=? WHERE `uid`=?",new String[]{chat.isAllowComments?"1":"0",String.valueOf(origChat.uid)});
            changed=true;
        }

        if(origChat.isAllowMessages!=chat.isAllowMessages) {
            db.execSQL("UPDATE `groupChats` SET `isAllowMessages`=? WHERE `uid`=?",new String[]{chat.isAllowMessages?"1":"0",String.valueOf(origChat.uid)});
            changed=true;
        }

        if(origChat.isDelete!=chat.isDelete) {
            //Это либо чат был удалён, либо восстановлен
            db.execSQL("UPDATE `groupChats` SET `isDelete`=? WHERE `uid`=?",new String[]{chat.isDelete?"1":"0",String.valueOf(origChat.uid)});
            changed=true;
        }

        if(!origChat.id.equals(chat.id)) {
            db.execSQL("UPDATE `groupChats` SET `id`=? WHERE `uid`=?",new String[]{chat.id,String.valueOf(origChat.uid)});
            changed=true;
        }

        if(origChat.publicType!=chat.publicType) {
            //Сменился тип публичности
            db.execSQL("UPDATE `groupChats` SET `publicType`=? WHERE `uid`=?",new String[]{String.valueOf(chat.publicType),String.valueOf(origChat.uid)});
            changed=true;
        }

        if(origChat.isAI!=chat.isAI) {
            db.execSQL("UPDATE `groupChats` SET `isAI`=? WHERE `uid`=?",new String[]{chat.isAI?"1":"0",String.valueOf(origChat.uid)});
            changed=true;
        }

        if(changed && hc.chatListI!=null) {
            hc.chatListI.onChatUpdated(getChatInfo(chat.chatUID));
        }
    }

    private void updateChatType(long uid,HCChat chat) {
        db.execSQL("UPDATE `groupChats` SET `chatType`=? WHERE `uid`=?",new String[]{String.valueOf(chat.chatType),String.valueOf(uid)});
    }

    @SuppressLint("Range")
    protected Future<Void> checkChat(long chatId) {
        //TODO FIX SYNC

        return TaskExecutorManager.getInstance().submitDecryptChatActivity("sync-chat:"+chatId,()->{
            Cursor chatCur =db.rawQuery("SELECT * FROM `groupChats` WHERE `isDelete`=0 AND `password`!='-1' AND `chatUID`=?",new String[]{String.valueOf(chatId)});
            if (chatCur.moveToFirst()) {
                try {
                    HCChat chat=getChatFromCursor(chatCur);
                    boolean isEnd=chatCur.getShort(chatCur.getColumnIndex("isEnd"))==1;

                    try {
                        //TODO FIX LOAD MESSAGES
                        HCMessage lmsg=getLastMessage(chat);
                        long lastMessageId=lmsg==null?-1:lmsg.msgId;
                        syncChatNewMessages(chat,lastMessageId,lmsg!=null);
                    } catch (Exception e) {
                        Log.e(TAG,"loadMessages",e);
                    }
                    if(!isEnd) {
                        try {
                            Log.e(TAG,"LOAD OLD MESSAGES CHECK CHAT");
                            loadOldMessagesChat(chat).get();
                        } catch (Exception e) {
                            Log.e(TAG,"loadOldMessages",e);
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG,"GetCountMessages",e);
                }
            }
            chatCur.close();
            return null;
        });
    }

    private CompletableFuture<Boolean> loadOldMessagesChat(HCChat chat) {
        JSONObject postData=new JSONObject();
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        try {
            HCMessage oldMsg = getFirstMessage(chat);

            postData.put("chatId", chat.chatUID);
            postData.put("limit", 100);

            if (oldMsg != null) {
                postData.put("start", oldMsg.msgId);
            }
            hc.hcapi.apiReq("getMessages", postData).thenAccept(res -> {
                try {
                    if (res.getInt("errorCode") == 0) {
                        JSONArray msgs = res.getJSONArray("messages");
                        List<HCMessage> messages=new ArrayList<>();

                        long startTime = System.currentTimeMillis();

                        Log.e(TAG, "Начинаем параллельную расшифровку " + messages.size() + " сообщений...");

                        for (int i = 0; i < msgs.length(); i++) {
                            HCMessage msg=jsonMsgToHCMSG(msgs.getJSONObject(i));

                            msg=decryptMessage(msg,chat.password);

                            if(msg.isHalEnc) {
                                msg=deencryptMessage(msg,chat.password);
                            }
                            messages.add(msg);
                        }

                        Log.e(TAG, "Расшифровка завершена за " + (System.currentTimeMillis() - startTime) + " мс");

                        for (int i = 0; i < messages.size(); i++) {
                            Log.e(TAG, "LOAD GOID: " + i);
                            HCMessage msg=messages.get(i);
                            addMessageToChat(msg, false);
                        }

                        if (msgs.length() < 100) {
                            db.execSQL("UPDATE `groupChats` SET `isEnd`=1 WHERE `chatUID`=?",new String[]{String.valueOf(chat.chatUID)});
                            future.complete(false);
                            return;
                        }
                    } else {
                        Log.e(TAG, "getMessages: " + res);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "getMessages", e);
                }
                future.complete(true);
            });
        } catch (Exception e) {
            Log.e(TAG, "loadLastMessages", e);
            future.complete(false);
        }

        return future;
    }

    protected void loadAllMessages(long chatId) throws JSONException, ExecutionException, InterruptedException {
        JSONObject postData=new JSONObject();
        postData.put("chatId",chatId);
        postData.put("limit",1000);

        while(true) {
            JSONObject res=hc.hcapi.apiReq("getMessages", postData).get();
            if(res.getInt("errorCode")==0) {
                JSONArray msgs = res.getJSONArray("messages");

                for(int i=0;i<msgs.length();i++) {
                    HCMessage msg=jsonMsgToHCMSG(msgs.getJSONObject(i));
                    addMessageToChat(msg,false);
                }
                if(msgs.length()<1000)break;
                HCMessage lastMsg=jsonMsgToHCMSG(msgs.getJSONObject(999));
                postData.put("start",lastMsg.msgId);
            } else {
                Log.e(TAG,"loadAllMessagesError: "+res);
                break;
            }
        }
    }

    protected boolean addChatWithoutThread(long uid, String password) {
        if(!hasChatInDB(uid)) {
            try {
                JSONObject postData=new JSONObject();
                postData.put("chatId",uid);
                JSONObject jsonObject=hc.hcapi.apiReq("getChat",postData).get();
                if (jsonObject.getInt("errorCode") == 0) {
                    JSONObject chat = jsonObject.getJSONObject("data");
                    if (!hasChatInDB(chat.getLong("uid"))) {
                        db.execSQL("INSERT INTO `groupChats` (`chatUID`, `id`, `name`, `icon`, `fromMe`, `created`, `publicType`, `isAllowMessages`, `chatType`, `isAllowComments`, `password`, `description`, `isAI`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", new String[]{
                                String.valueOf(chat.getLong("uid")),
                                chat.getString("id"),
                                chat.getString("name"),
                                chat.getString("icon"),
                                chat.getBoolean("fromMe") ? "1" : "0",
                                String.valueOf(chat.getLong("created")),
                                String.valueOf(chat.getInt("publicType")),
                                String.valueOf(chat.getInt("isAllowMessages")),
                                String.valueOf(chat.getInt("chatType")),
                                String.valueOf(chat.getInt("isAllowComments")),
                                password,
                                chat.getString("description"),
                                chat.optBoolean("isAI",false)?"1":"0"
                        });
                        hc.passwordSync.requestMissingPassword(chat.getLong("uid"));
                        hc.hd.addHalDriveFile(chat.getString("icon"));
                        Cursor chatCur=getChatCursorById(chat.getLong("uid"));
                        HCChat hchat = getChatFromCursor(chatCur);
                        chatCur.close();
                        while(loadLastMessagesWithoutThread(hchat).get());
                        hc.onNewChat(hchat);
                        loadChatUsers(hchat.chatUID);
                        Log.d(TAG, "Add new chat");
                        return true;
                    }
                }
                Log.d(TAG, "Successful add new chat");
            } catch (Exception e) {
                Log.e(TAG, "Failed to fetch HalChat API", e);
            }
        }
        return false;
    }

    //Добавление нового чата
    protected CompletableFuture<Void> addChat(long uid,String password) {
        CompletableFuture<Void> future= new CompletableFuture<>();
        TaskExecutorManager.getInstance().submitChatSync("addChat:"+uid,()->{
            addChatWithoutThread(uid,password);
            future.complete(null);
            return null;
        });
        return future;
    }

    //Запрос пароля на чат
    protected boolean requestPasswordChat(long uid) {
        Log.d(TAG,"Start request password");
        /*if (hasPasswordChat(uid)){return true;}
        try {
            RSACipher rsa= new RSACipher(uid);

            JSONObject postData=new JSONObject();
            postData.put("chatId",uid);
            postData.put("publicKey",Base64.encodeToString(Objects.requireNonNull(rsa.getPublicKey("pkcs8-pem")).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            JSONObject jsonObject=hc.hcapi.apiReq("requestPasswordChat",postData).get();

            if (jsonObject.getInt("errorCode") == 0) {
                Log.d(TAG,"Successful requestPasswordChat");
                return true;
            } else {
                Log.d(TAG, "Error requestPasswordChat: " + jsonObject.getInt("errorCode") + ";" + jsonObject.getString("error"));
            }
        } catch (Exception e) {
            Log.e(TAG,"Failed to fetch HalChat API",e);
        }*/
        return false;
    }


    private int getTimeFromChat(long chatCreated,HCMessage msg) {
        long out=chatCreated;

        if (msg!=null) {
            out=msg.time;
        }

        out=System.currentTimeMillis()-out*1000;
        out/=1000;
        return (int)out;
    }

    protected boolean hasLastMessageChat(long uid) {
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `isDelete`=0",new String[]{String.valueOf(uid)});
        if (cursor.moveToFirst()) {
            cursor.close();
            return true;
        }
        cursor.close();
        return false;
    }

    public List<ChatInfoList> getChatInfoList() {
        List<ChatInfoList> chats = new ArrayList<>();
        List<HCChat> chatList = new ArrayList<>();
        StringBuilder chatIds = new StringBuilder();

        // 1. Получаем все чаты
        Cursor chatCur = db.rawQuery("SELECT * FROM `groupChats` WHERE `isDelete`=0", null);
        if (chatCur.moveToFirst()) {
            do {
                HCChat chat = getChatFromCursor(chatCur);
                chatList.add(chat);

                // Собираем ID чатов для второго запроса
                if (chatIds.length() > 0) chatIds.append(",");
                chatIds.append(chat.chatUID);
            } while (chatCur.moveToNext());
        }
        chatCur.close();

        // Если чатов нет, сразу возвращаем пустой список
        if (chatList.isEmpty()) return chats;

        // 2. Получаем последние сообщения для всех этих чатов
        @SuppressLint("UseSparseArrays")
        HashMap<Long, HCMessage> lastMessages = new HashMap<>();

        String msgQuery = "SELECT m.* FROM `groupChatsMessages` m " +
                "INNER JOIN (SELECT chatId, MAX(msgId) as maxMsgId FROM `groupChatsMessages` " +
                "WHERE `isDelete`=0 AND `commentMsg`=-1 AND `chatId` IN (" + chatIds.toString() + ") GROUP BY chatId) max_m " +
                "ON m.chatId = max_m.chatId AND m.msgId = max_m.maxMsgId";

        Cursor msgCur = db.rawQuery(msgQuery, null);
        if (msgCur.moveToFirst()) {
            do {
                HCMessage msg = getMessageFromCursor(msgCur, userId);
                lastMessages.put(msg.chatId, msg);
            } while (msgCur.moveToNext());
        }
        msgCur.close();
        HashMap<Long,Integer> unread=getUnreadCounts();

        // 3. Собираем всё вместе в памяти
        for (HCChat chat : chatList) {
            HCEncryptedMessage lmsg;

            boolean hasPassword = chat.password != null && !chat.password.equals("-1");

            if (!hasPassword) {
                lmsg = new HCEncryptedMessage("Введите пароль чтобы прочитать", false, null);
            } else {
                HCMessage msg = lastMessages.get(chat.chatUID);
                if (msg == null) {
                    lmsg = new HCEncryptedMessage("Создан новый чат", false, null);
                } else {
                    if (msg.message == null || msg.message.isEmpty()) {
                        lmsg = new HCEncryptedMessage("Прикреплён файл", false, msg);
                    } else {
                        //TODO REPLACE EMOJI
                        lmsg = new HCEncryptedMessage("", true, msg);
                    }
                }
            }

            int time = getTimeFromChat(chat.created, lmsg.msg);
            chats.add(new ChatInfoList(
                    chat.chatUID,
                    chat.name,
                    lmsg,
                    chat.icon,
                    getTimeFromSeconds(time),
                    time,
                    chat.chatType,
                    chat.isAI,
                    unread.getOrDefault(chat.chatUID,0),
                    chat.notifyMode
            ));
        }

        return chats;
    }

    public HCChat getChatInfo(long chatId) {
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=? AND `isDelete`=0",new String[]{String.valueOf(chatId)});
        if(chatCur.moveToFirst()) {
            HCChat chat=getChatFromCursor(chatCur);
            chatCur.close();
            return chat;
        }
        chatCur.close();
        return null;
    }

    protected HCEncryptedMessage getChatLastMessage(Cursor cursorChat) {
        if (!hasPasswordChat(cursorChat.getLong(1))) {
            return new HCEncryptedMessage("Введите пароль чтобы прочитать",false,null);
        }
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `isDelete`=0 ORDER BY `msgId` DESC LIMIT 1",new String[]{String.valueOf(cursorChat.getLong(1))});

        if(cursor.moveToFirst()) {
            HCMessage msg=getMessageFromCursor(cursor,userId);
            cursor.close();
            if (msg.message.isEmpty()) {
                return new HCEncryptedMessage("Прикреплён файл",false,msg);
            }

            //TODO REPLACE EMOJI
            return new HCEncryptedMessage("",true,msg);
        }
        cursor.close();
        return new HCEncryptedMessage("Создан новый чат",false,null);
    }

    protected boolean hasChatInDB(long uid) {
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=?",new String[]{String.valueOf(uid)});
        if (chatCur.moveToFirst()) {
            chatCur.close();
            return true;
        }
        chatCur.close();
        return false;
    }

    protected boolean hasPasswordChat(long uid) {
        return getPasswordChat(uid)!=null;
    }

    protected String getPasswordChat(long uid) {
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=?",new String[]{String.valueOf(uid)});
        if (chatCur.moveToFirst()) {
            String password=chatCur.getString(12);
            chatCur.close();
            return password.equals("-1")?null:password;
        }
        chatCur.close();
        return null;
    }

    //Заход в новый чат по паролю
    protected CompletableFuture<Boolean> enterNewChatWithoutThread(long chatId,String origPassword,String password) {

        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("password",password);

            CompletableFuture<Boolean> future=new CompletableFuture<>();

            hc.hcapi.apiReq("joinChat",postData).thenAccept(jsonObject -> {
                try {
                    if (jsonObject.getInt("errorCode") == 0) {
                        Log.d(TAG, "Successful enter chat");
                        addNewChat(chatId).thenAccept(v->{
                            db.execSQL("UPDATE `groupChats` SET `password`=? WHERE `chatUID`=?", new String[]{origPassword, String.valueOf(chatId)});
                            HCChat hcchat = getChatInfo(chatId);
                            TaskExecutorManager.getInstance().submitDecrypt("chat"+chatId, () -> {
                                while (loadLastMessagesWithoutThread(hcchat).get()) ;
                                HCMessage lmsg=getLastMessage(hcchat);
                                lmsg=decryptMessage(lmsg,getPasswordChat(chatId));
                                hc.chatListI.onNewMessage(hcchat, lmsg);
                                loadChatUsers(chatId);
                                return null;
                            });

                            future.complete(true);
                        });

                    } else {
                        Log.e(TAG,"joinChat Error: "+jsonObject.getInt("errorCode")+";"+jsonObject.getString("error"));
                        future.complete(false);
                    }
                } catch (Exception e) {
                    Log.e(TAG,"joinChat",e);
                    future.complete(false);
                }
            }).exceptionally(error->{
                //Нет сети: без этого кнопка входа осталась бы выключенной навсегда
                Log.e(TAG,"joinChat",error);
                future.complete(false);
                return null;
            });

            return future;
        } catch (Exception e) {
            Log.e(TAG,"Error in enterChatWithoutThread",e);
        }
        return CompletableFuture.completedFuture(false);
    }

    //Заход в чат по паролю
    protected CompletableFuture<Boolean> enterChatWithoutThread(long uid,String origPassword,String password) {
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=?",new String[]{String.valueOf(uid)});
        if (chatCur.moveToFirst()) {
            if (!chatCur.getString(12).equals("-1")){chatCur.close();return CompletableFuture.completedFuture(true);}
            try {
                long chatId=chatCur.getLong(1);

                JSONObject postData=new JSONObject();
                postData.put("chatId",chatId);
                postData.put("password",password);
                chatCur.close();

                CompletableFuture<Boolean> future=new CompletableFuture<>();

                hc.hcapi.apiReq("joinChat",postData).thenAccept(jsonObject -> {
                    try {
                        if (jsonObject.getInt("errorCode") == 0) {
                            Log.d(TAG, "Successful enter chat");
                            db.execSQL("UPDATE `groupChats` SET `password`=? WHERE `chatUID`=?", new String[]{origPassword, String.valueOf(uid)});
                            HCChat hcchat = getChatInfo(chatId);
                            TaskExecutorManager.getInstance().submitDecrypt("chat"+uid, () -> {
                                while (loadLastMessagesWithoutThread(hcchat).get()) ;
                                HCMessage lmsg=getLastMessage(hcchat);
                                lmsg=decryptMessage(lmsg,getPasswordChat(chatId));
                                hc.chatListI.onNewMessage(hcchat, lmsg);
                                loadChatUsers(chatId);
                                return null;
                            });
                            future.complete(true);

                        } else {
                            Log.e(TAG,"joinChat Error: "+jsonObject.getInt("errorCode")+";"+jsonObject.getString("error"));
                            future.complete(false);
                        }
                    } catch (Exception e) {
                        Log.e(TAG,"joinChat",e);
                        future.complete(false);
                    }
                }).exceptionally(error->{
                    Log.e(TAG,"joinChat",error);
                    future.complete(false);
                    return null;
                });

                return future;
            } catch (Exception e) {
                Log.e(TAG,"Error in enterChatWithoutThread",e);
            }
        }
        chatCur.close();
        Log.d(TAG,"Unsuccessful enter chat");
        return CompletableFuture.completedFuture(false);
    }

    protected Cursor getChatCursorById(long id) {
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `chatUID`=?",new String[]{String.valueOf(id)});
        if(chatCur.moveToFirst()) {
            return chatCur;
        }
        chatCur.close();
        return null;
    }

    //Загрузка сообщений которые были пропущены во время выключения или пропущены приложением
    public void loadMessages() {
        //Scanning and loading messages from not start messages loaded chats
        Log.e(TAG,"Start loading start messages");

        TaskExecutorManager.getInstance().submitChatSync("loadMessages",()->{
            hc.syncMissedMessages();
            return null;
        });
    }

    /**
     * Догружает во всех чатах (с паролем) сообщения после последнего сохранённого: всё, что пришло, пока не было сети
     * или приложение было выгружено. Новые сообщения дают уведомления (звук только у последнего в пачке чата)
     *
     * @return Future, завершается, когда все чаты догружены (ошибки отдельных чатов только пишутся в лог)
     */
    protected CompletableFuture<Void> syncMissedMessages() {
        List<CompletableFuture<Void>> syncs=new ArrayList<>();
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `isDelete`=0 AND `password`!='-1'",null);
        try {
            if(chatCur.moveToFirst()) {
                do {
                    try {
                        HCChat chat=HalChatGroupChats.getChatFromCursor(chatCur);
                        HCMessage lmsg=getLastMessage(chat);
                        long lastMessageId=lmsg==null?-1:lmsg.msgId;
                        syncs.add(syncChatNewMessages(chat,lastMessageId,lmsg!=null));
                    } catch (Exception e) {
                        Log.e(TAG,"syncMissedMessages",e);
                    }
                } while (chatCur.moveToNext());
            }
        } finally {
            chatCur.close();
        }
        return CompletableFuture.allOf(syncs.toArray(new CompletableFuture[0]));
    }

    /**
     * Догружает с сервера сообщения чата после lastMessageId (по 100 за запрос, пока не догрузит всё)
     *
     * @param chat Чат
     * @param lastMessageId Последнее сообщение в БД, -1 если сообщений нет
     * @param isNotify true - показывать уведомления о догруженных сообщениях (false при первой загрузке чата, чтобы не уведомлять о всей истории)
     * @return Future, завершается после последней пачки. Ошибка сети не пробрасывается (только в лог), чтобы один чат не ронял общую догрузку
     */
    private CompletableFuture<Void> syncChatNewMessages(HCChat chat, long lastMessageId, boolean isNotify) {
        JSONObject postData = new JSONObject();
        try {
            postData.put("chatId", chat.chatUID);
            postData.put("limit", 100);
            postData.put("start", lastMessageId);
            postData.put("isNew",1);
        } catch (JSONException e) {
            Log.e(TAG,"syncChatNewMessages",e);
            return CompletableFuture.completedFuture(null);
        }

        return hc.hcapi.apiReq("getMessages", postData).thenCompose(res -> {
            try {
                if (res.getInt("errorCode") == 0) {
                    JSONArray msgs = res.getJSONArray("messages");

                    insertMessagesBatch(msgs,chat,true,isNotify);

                    if (msgs.length() == 100) {
                        long newLastId = lastMessageId;
                        for (int i = 0; i < msgs.length(); i++) {
                            newLastId = Math.max(newLastId, msgs.getJSONObject(i).getLong("uid"));
                        }
                        if (newLastId > lastMessageId) {
                            return syncChatNewMessages(chat, newLastId, isNotify);
                        }
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Sync error", e);
            }
            return CompletableFuture.<Void>completedFuture(null);
        }).exceptionally(error->{
            Log.e(TAG,"Sync error chat "+chat.chatUID,error);
            return null;
        });
    }

    /**
     * Сохраняет пачку сообщений с сервера одной транзакцией, новые передаёт дальше
     *
     * @param msgs Сообщения в JSON с сервера
     * @param chat Чат
     * @param isNew true - передать вставленные сообщения открытому чату
     * @param isNotify true - передать через hc.dispatchNewMessage (список чатов и уведомления), иначе только открытому чату
     * @return void
     */
    protected void insertMessagesBatch(JSONArray msgs, HCChat chat,boolean isNew,boolean isNotify) {
        List<HCMessage> insertedMessages=new ArrayList<>();
        boolean committed=false;
        synchronized(this) {
            db.beginTransaction();
            try {
                for (int i = 0; i < msgs.length(); i++) {
                    HCMessage msg = jsonMsgToHCMSG(msgs.getJSONObject(i));
                    if(addMessageToChatIfAbsent(msg)) {
                        insertedMessages.add(msg);
                    }
                }
                db.setTransactionSuccessful();
                committed=true;

            } catch (Exception e) {
                Log.e(TAG, "Batch insert error", e);
            } finally {
                db.endTransaction();
            }
        }

        if(!committed||!isNew)return;
        for(int i=0;i<insertedMessages.size();i++) {
            HCMessage message=insertedMessages.get(i);
            try {
                //Звук только у последнего, чтобы пачка пропущенных сообщений не звенела много раз подряд
                if(isNotify) {
                    hc.dispatchNewMessage(message,i<insertedMessages.size()-1);
                } else if(hc.chatInterface!=null) {
                    hc.chatInterface.onNewMessage(message);
                }
            } catch (Exception e) {
                Log.e(TAG,"insertMessagesBatch dispatch",e);
            }
        }
    }

    //Загрузка старых сообщений
    protected CompletableFuture<Boolean> loadOldMessagesWithoutThread(HCChat chat) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        JSONObject postData=new JSONObject();

        try {
            HCMessage oldMsg=getFirstMessage(chat);

            postData.put("chatId",chat.chatUID);
            postData.put("limit", 100);

            if(oldMsg!=null) {
                postData.put("start",oldMsg.msgId);
            }
            hc.hcapi.apiReq("getMessages", postData).thenAccept(res->{
                try {
                    if(res.getInt("errorCode")==0) {
                        JSONArray msgs = res.getJSONArray("messages");
                        Log.d(TAG, "Successfully load messages: "+jsonMsgToHCMSG(msgs.getJSONObject(msgs.length()-1)).msgId+";"+oldMsg.msgId);

                        for(int i=0;i<msgs.length();i++) {
                            HCMessage msg=jsonMsgToHCMSG(msgs.getJSONObject(i));
                            addMessageToChat(msg,false);
                        }

                        if(msgs.length()==100) {
                            future.complete(true);
                            return;
                        }
                        future.complete(false);
                    } else {
                        Log.e(TAG,"getMessages: "+ res);
                        future.complete(false);
                    }
                } catch (Exception e) {
                    Log.e(TAG,"getMessages",e);
                    future.complete(false);
                }
            });
        } catch (Exception e) {
            Log.e(TAG,"loadLastMessages",e);
            future.complete(false);
        }
        return future;
    }

    //Загрузка последнего сообщения чата
    protected CompletableFuture<Boolean> loadLastMessagesWithoutThread(HCChat chat) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        JSONObject postData=new JSONObject();

        try {
            postData.put("chatId",chat.chatUID);
            postData.put("limit", 100);
            postData.put("isNew","1");

            if(lastChatIds.containsKey(chat.chatUID)&&lastChatIds.get(chat.chatUID)!=-1) {
                postData.put("start",lastChatIds.get(chat.chatUID));
            }

            hc.hcapi.apiReq("getMessages", postData).thenAccept(res->{
                try {
                    if(res.getInt("errorCode")==0) {
                        Log.d(TAG, "Successfully load messages");
                        JSONArray msgs = res.getJSONArray("messages");

                        for(int i=0;i<msgs.length();i++) {
                            HCMessage msg=jsonMsgToHCMSG(msgs.getJSONObject(i));
                            addMessageToChat(msg,false);
                        }

                        if(msgs.length()==100) {
                            future.complete(true);
                            return;
                        }
                        future.complete(false);
                    } else {
                        Log.e(TAG,"getMessages: "+ res);
                        future.complete(false);
                    }
                } catch (Exception e) {
                    Log.e(TAG,"getMessages",e);
                    future.complete(false);
                }
            });
        } catch (Exception e) {
            Log.e(TAG,"loadLastMessages",e);
            future.complete(false);
        }
        return future;
    }

    protected long getCountMessages(long chatId) {
        Cursor cursor=db.rawQuery("SELECT COUNT(*) FROM `groupChatsMessages` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        long count = 0;
        if (cursor.moveToFirst()) {
            count = cursor.getLong(0);
        }
        cursor.close();
        return count;
    }

    protected boolean isChatHistoryEnd(long chatId) {
        Cursor cursor=db.rawQuery(
                "SELECT `isEnd` FROM `groupChats` WHERE `chatUID`=? LIMIT 1",
                new String[]{String.valueOf(chatId)}
        );
        boolean isEnd=cursor.moveToFirst() && cursor.getInt(0)==1;
        cursor.close();
        return isEnd;
    }

    protected CompletableFuture<Long> getCountMessagesServer(long chatId) {
        CompletableFuture<Long> future=new CompletableFuture<>();
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            hc.hcapi.apiReq("getCountMessages",postData).thenAccept(res->{
                try {
                    if(res.getInt("errorCode")==0) {
                        future.complete(res.getLong("count"));
                        return;
                    }
                    future.complete(0L);
                } catch (Exception e) {
                    Log.e(TAG,"getCountMessages",e);
                    future.completeExceptionally(e);
                }
            });
        } catch (Exception e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    public void loadMessage(long chatId,long msgId) {
        Log.e(TAG,"Start loading message");
        TaskExecutorManager.getInstance().submitChatSync("loadMessage:msgId:"+msgId,()->{
            try {
                JSONObject postData=new JSONObject();
                postData.put("chatId",chatId);
                postData.put("msgId",msgId);
                JSONObject res= hc.hcapi.apiReq("getMessage",postData).get();
                if (res.getInt("errorCode") == 0) {
                    Log.e(TAG,"Successfully load message");
                    HCMessage msg=jsonMsgToHCMSG(res.getJSONObject("msg"));
                    boolean wasInserted=addMessageToChatIfAbsent(msg);
                    if(wasInserted && hc.chatInterface!=null) {
                        hc.chatInterface.onLoadMessage(msg);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG,"Error in loadMessage",e);
            }
            return null;
        });
    }

    public CompletableFuture<HCMessage> updateMessage(long chatId,long msgId) {
        Log.e(TAG,"Update Message: "+msgId);
        CompletableFuture<HCMessage> updateFuture=messageUpdateChains.compute(msgId,(id,previous)->{
            CompletableFuture<?> start=previous==null ? CompletableFuture.completedFuture(null) : previous.handle((message,error)->null);
            return start.thenCompose(ignored->
                    TaskExecutorManager.getInstance().submitCompletableChatSyncTask(()->fetchAndUpdateMessage(chatId,msgId))
            );
        });
        updateFuture.whenComplete((message,error)->
                messageUpdateChains.remove(msgId,updateFuture)
        );
        return updateFuture;
    }

    private HCMessage fetchAndUpdateMessage(long chatId,long msgId) {
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("msgId",msgId);
            JSONObject res=hc.hcapi.apiReq("getMessage",postData).get();
            try {
                if(res.getInt("errorCode")==0) {
                    HCMessage msg=jsonMsgToHCMSG(res.getJSONObject("msg"));
                    return editMessage(msg);
                }
                Log.e(TAG,"getMessage failed: "+res.optString("error"));
            } catch(JSONException error) {
                Log.e(TAG,"getMessageUM: ",error);
            }
        } catch(Exception error) {
            Log.e(TAG,"Error in updateMessage",error);
        }
        return null;
    }

    protected CompletableFuture<Boolean> setReaction(long chatId,long msgId,long emojiId) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("msgId",msgId);
            postData.put("emojiId",emojiId);
            hc.hcapi.apiReq("setReaction",postData).thenAccept(res->{
                if(res.optInt("errorCode",-1)!=0) {
                    Log.e(TAG,"setReaction: "+res.optString("error"));
                    future.complete(false);
                    return;
                }

                updateMessage(chatId,msgId).whenComplete((message,error)->{
                    if(error!=null) {
                        Log.e(TAG,"Unable to refresh reactions for message "+msgId,error);
                        future.completeExceptionally(error);
                    } else {
                        future.complete(message!=null);
                    }
                });
            }).exceptionally(error->{
                future.completeExceptionally(error);
                return null;
            });
        } catch(JSONException error) {
            future.completeExceptionally(error);
        }
        return future;
    }

    protected CompletableFuture<Boolean> readMessage(long chatId,long msgId) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("msgId",msgId);
            hc.hcapi.apiReq("readMessage",postData).thenAccept(res->{
                if(res.optInt("errorCode",-1)==0) {
                    markMessageRead(chatId,msgId);
                    future.complete(true);
                } else {
                    Log.e(TAG,"readMessage: "+res.optString("error"));
                    future.complete(false);
                }
            }).exceptionally(error->{
                Log.e(TAG,"readMessage",error);
                future.completeExceptionally(error);
                return null;
            });
        } catch(JSONException error) {
            future.completeExceptionally(error);
        }
        return future;
    }

    protected synchronized void markMessageRead(long chatId,long msgId) {
        ContentValues values=new ContentValues();
        values.put("isReceived",1);
        int updated=db.update(
                "groupChatsMessages",
                values,
                "chatId=? AND msgId=? AND isDelete=0",
                new String[]{String.valueOf(chatId),String.valueOf(msgId)}
        );
        if(updated==0) {
            readMessages.add(msgId);
        } else {
            readMessages.remove(msgId);
        }
        if(hc.chatInterface!=null)hc.chatInterface.onReadMessage(chatId,msgId);
    }

    protected CompletableFuture<Boolean> pinMessage(long chatId,long msgId) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("msgId",msgId);
            hc.hcapi.apiReq("pinMessage",postData).thenAccept(res->{
                if(res.optInt("errorCode",-1)!=0) {
                    future.completeExceptionally(
                            new IllegalStateException(res.optString("error","Unable to pin message"))
                    );
                    return;
                }

                boolean isPinned=res.optBoolean("isPinned");
                future.complete(isPinned);
                updateMessage(chatId,msgId).exceptionally(error->{
                    Log.e(TAG,"Unable to refresh pinned message "+msgId,error);
                    return null;
                });
            }).exceptionally(error->{
                future.completeExceptionally(error);
                return null;
            });
        } catch(JSONException error) {
            future.completeExceptionally(error);
        }
        return future;
    }

    protected HCMessage jsonMsgToHCMSG(JSONObject msg) throws JSONException {
        HCMessage message=new HCMessage(
                -1,msg.getLong("uid"),msg.getLong("fromChat"),msg.getLong("fromId"),
                msg.getLong("time"),msg.getLong("answerMsg"),msg.getLong("commentMsg"),
                msg.getString("message"),msg.getJSONArray("attachments"),msg.getString("soundMsg"),
                msg.getString("dataBot"),msg.getString("recordMic"), HalChatFunctionsLib.hexStringToByteArray(msg.getString("encryptId")),
                false,true,msg.getBoolean("isReaded"),msg.getInt("type"),msg.getLong("fromId")==userId,true,
                msg.isNull("data") ? null:msg.getJSONObject("data"),0,msg.getLong("pixelId"),msg.getBoolean("isPinned"),msg.getLong("v")
        );
        message.setReactions(
                parseMessageReactions(msg.optJSONObject("reactions")),
                parseSelectedReaction(msg.opt("selectedReaction"))
        );
        if(readMessages.remove(message.msgId))message.isReceived=true;
        return message;
    }

    private List<MessageReaction> parseMessageReactions(JSONObject reactionsObject) {
        List<MessageReaction> reactions=new ArrayList<>();
        if(reactionsObject==null) {
            return reactions;
        }

        Iterator<String> keys=reactionsObject.keys();
        while(keys.hasNext()) {
            String emojiKey=keys.next();
            try {
                long emojiId=Long.parseLong(emojiKey);
                long count=reactionsObject.optLong(emojiKey,0);
                if(count>0) {
                    reactions.add(new MessageReaction(emojiId,count));
                }
            } catch(NumberFormatException error) {
                Log.e(TAG,"Invalid reaction emoji id: "+emojiKey,error);
            }
        }
        reactions.sort(MessageReaction.DISPLAY_ORDER);
        return reactions;
    }

    private long parseSelectedReaction(Object selectedReaction) {
        if(selectedReaction==null || selectedReaction==JSONObject.NULL || selectedReaction instanceof Boolean) {
            return -1;
        }
        if(selectedReaction instanceof Number) {
            return ((Number)selectedReaction).longValue();
        }
        try {
            return Long.parseLong(String.valueOf(selectedReaction));
        } catch(NumberFormatException error) {
            return -1;
        }
    }

    private void storeMessageReactions(HCMessage message) {
        if(message==null || !message.hasReactionData || message.msgId<0) {
            return;
        }

        String[] messageArgs=new String[]{
                String.valueOf(message.chatId),
                String.valueOf(message.msgId)
        };
        db.delete("groupChatsMessagesReactions","chatId=? AND msgId=?",messageArgs);

        for(MessageReaction reaction : message.reactions) {
            ContentValues reactionValues=new ContentValues();
            reactionValues.put("chatId",message.chatId);
            reactionValues.put("msgId",message.msgId);
            reactionValues.put("emojiId",reaction.emojiId);
            reactionValues.put("reactionCount",reaction.count);
            db.insertWithOnConflict(
                    "groupChatsMessagesReactions",
                    null,
                    reactionValues,
                    SQLiteDatabase.CONFLICT_REPLACE
            );
        }

        db.delete(
                "groupChatsMessagesSelectedReaction",
                "fromId=? AND chatId=? AND msgId=?",
                new String[]{
                        String.valueOf(userId),
                        String.valueOf(message.chatId),
                        String.valueOf(message.msgId)
                }
        );
        ContentValues selectedValues=new ContentValues();
        selectedValues.put("fromId",userId);
        selectedValues.put("chatId",message.chatId);
        selectedValues.put("msgId",message.msgId);
        selectedValues.put("emojiId",message.selectedReaction);
        db.insertWithOnConflict(
                "groupChatsMessagesSelectedReaction",
                null,
                selectedValues,
                SQLiteDatabase.CONFLICT_REPLACE
        );
    }

    private void loadMessageReactions(HCMessage message,long currentUserId) {
        List<MessageReaction> reactions=new ArrayList<>();
        Cursor reactionsCursor=db.rawQuery(
                "SELECT `emojiId`, `reactionCount` FROM `groupChatsMessagesReactions` " +
                        "WHERE `chatId`=? AND `msgId`=? " +
                        "ORDER BY `reactionCount` DESC, `emojiId` ASC",
                new String[]{String.valueOf(message.chatId),String.valueOf(message.msgId)}
        );
        if(reactionsCursor.moveToFirst()) {
            do {
                reactions.add(new MessageReaction(reactionsCursor.getLong(0),reactionsCursor.getLong(1)));
            } while(reactionsCursor.moveToNext());
        }
        reactionsCursor.close();

        long selectedReaction=-1;
        boolean hasReactionData=false;
        Cursor selectedCursor=db.rawQuery(
                "SELECT `emojiId` FROM `groupChatsMessagesSelectedReaction` " +
                        "WHERE `fromId`=? AND `chatId`=? AND `msgId`=? LIMIT 1",
                new String[]{
                        String.valueOf(currentUserId),
                        String.valueOf(message.chatId),
                        String.valueOf(message.msgId)
                }
        );
        if(selectedCursor.moveToFirst()) {
            selectedReaction=selectedCursor.getLong(0);
            hasReactionData=true;
        }
        selectedCursor.close();
        if(hasReactionData) {
            message.setReactions(reactions,selectedReaction);
        }
    }

    protected Cursor getCursorMessageById(long id) {
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `msgId`=? AND `isDelete`=0",new String[]{String.valueOf(id)});
        if(msgCur.moveToLast()) {
            return msgCur;
        }
        msgCur.close();
        return null;
    }

    protected boolean hasMessageById(long id) {
        Cursor msgCur=db.rawQuery(
                "SELECT 1 FROM `groupChatsMessages` WHERE `msgId`=? AND `isDelete`=0 LIMIT 1",
                new String[]{String.valueOf(id)}
        );
        boolean exists=msgCur.moveToFirst();
        msgCur.close();
        return exists;
    }

    protected boolean hasStoredMessageById(long id) {
        Cursor msgCur=db.rawQuery(
                "SELECT 1 FROM `groupChatsMessages` WHERE `msgId`=? LIMIT 1",
                new String[]{String.valueOf(id)}
        );
        boolean exists=msgCur.moveToFirst();
        msgCur.close();
        return exists;
    }

    protected CompletableFuture<Boolean> sendDeleteMessage(HCMessage message) {
        if(message.isDelete){deleteMessageById(message.msgId);return CompletableFuture.completedFuture(true);}

        CompletableFuture<Boolean> future=new CompletableFuture<>();
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",message.chatId);
            postData.put("msgId",message.msgId);
            hc.hcapi.apiReq("deleteMessage", postData).thenAccept(res->{
                if(res.optInt("errorCode",-1)==0) {
                    deleteMessageById(message.msgId);
                    future.complete(true);
                } else {
                    future.complete(false);
                }
            });
        } catch (Exception e) {
            Log.e(TAG,"sendDeleteMessage",e);
            future.completeExceptionally(e);
        }
        return future;
    }

    protected void deleteMessageById(long id) {
        // Чат нужен, чтобы обновить его строку в списке (последнее сообщение, счётчик)
        long chatId=-1;
        Cursor chatCur=db.rawQuery("SELECT `chatId` FROM `groupChatsMessages` WHERE `msgId`=? AND `isDelete`=0",new String[]{String.valueOf(id)});
        if(chatCur.moveToFirst())chatId=chatCur.getLong(0);
        chatCur.close();

        db.execSQL("UPDATE `groupChatsMessages` SET `isDelete`=1 WHERE `msgId`=? AND `isDelete`=0",new String[]{
                String.valueOf(id)
        });
        db.delete("groupChatsMessagesReactions","msgId=?",new String[]{String.valueOf(id)});
        db.delete("groupChatsMessagesSelectedReaction","msgId=?",new String[]{String.valueOf(id)});
        db.delete("groupChatsPollSelectedVariant","msgId=?",new String[]{String.valueOf(id)});
        NotificationHelper.removeMessageNotification(hc.context,id);
        if(chatId!=-1)notifyChatListUpdated(chatId);

        if(hc.chatInterface != null) {
            hc.chatInterface.onDeleteMessage(id);
        }
    }

    /**
     * Строка чата в списке пересобирается (последнее сообщение, статус, счётчик) - после удаления или правки сообщения
     *
     * @param chatId UID чата
     * @return void
     */
    private void notifyChatListUpdated(long chatId) {
        ChatListI listI=hc.chatListI;
        if(listI==null)return;
        HCChat chat=getChatInfo(chatId);
        if(chat!=null)listI.onChatUpdated(chat);
    }

    protected CompletableFuture<Boolean> sendEditMessage(HCMessage msg) {
        if(msg.isDelete){deleteMessageById(msg.msgId);return CompletableFuture.completedFuture(false);}
        if(!hasPasswordChat(msg.chatId)){Log.e(TAG,"Нет пароля чата "+msg.chatId+", редактирование заблокировано");return CompletableFuture.completedFuture(false);}

        CompletableFuture<Boolean> future=new CompletableFuture<>();
        try {
            String encryptId = generateEncryptId(System.currentTimeMillis(), msg.chatId);
            msg.encryptId = HalChatFunctionsLib.hexStringToByteArray(encryptId);
            msg.message = encryptMessage(msg.decryptedMessage, getPasswordChat(msg.chatId), msg.chatId, msg.encryptId);
            msg.v=HalChatCipher.VER_MSG;
            try {
                JSONObject postData=new JSONObject();
                postData.put("msgId",msg.msgId);
                postData.put("message",msg.message);
                postData.put("attachments",msg.attachments.toString());
                postData.put("encryptId",encryptId);
                postData.put("v",msg.v);
                postData.put("chatId",msg.chatId);
                postData.put("soundMsg",-1);
                if(!msg.recordMic.equals("-1")) {
                    postData.put("recordMic",msg.recordMic);
                }
                if(msg.answerMsg!=-1) {
                    postData.put("answerMsg",msg.answerMsg);
                }

                Log.e(TAG,"PostData: "+ postData);

                hc.hcapi.apiReq("editMessage",postData).thenAccept(res->{
                    if(res.optInt("errorCode",-1)==0) {
                        future.complete(true);
                    } else {
                        future.complete(false);
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Error in sendMessage", e);
            }
        } catch (Exception e) {
            Log.e(TAG,"sendDeleteMessage",e);
            future.completeExceptionally(e);
        }
        return future;
    }

    protected HCMessage editMessage(HCMessage message) {
        try {
            if(addMessageToChatIfAbsent(message)) {
                if(hc.chatInterface!=null) {
                    hc.chatInterface.onLoadMessage(message);
                }
                return message;
            }
            //deleteMessageById(message.msgId);
            //addMessageToChat(message);
            message=deencryptMessage(message,getPasswordChat(message.chatId));
            boolean ownsTransaction=!db.inTransaction();
            if(ownsTransaction) {
                db.beginTransaction();
            }
            try {
                db.execSQL("UPDATE `groupChatsMessages` SET `message`=?, `encryptId`=?, `attachments`=?, `time`=?, `answerMsg`=?, `commentMsg`=?, `type`=?, `soundMsg`=?, `recordMic`=?, `isSended`=?, `isReceived`=?, `isHalEnc`=?, `isPinned`=?, `data`=?, `v`=? WHERE `msgId`=? AND `isDelete`=0",new Object[]{
                        message.message, message.encryptId, message.attachments.toString(), String.valueOf(message.time), String.valueOf(message.answerMsg), String.valueOf(message.commentMsg),
                        String.valueOf(message.type), message.soundMsg, message.recordMic,message.isSended?"1":"0",message.isReceived?"1":"0",
                        message.isHalEnc?"1":"0", message.isPinned?"1":"0",
                        message.data==null?null:message.data.toString(),String.valueOf(message.v),String.valueOf(message.msgId)
                });
                storeMessageReactions(message);
                if(ownsTransaction) {
                    db.setTransactionSuccessful();
                }
            } finally {
                if(ownsTransaction) {
                    db.endTransaction();
                }
            }

            if(hc.chatInterface!=null) {
                hc.chatInterface.onEditMessage(message);
            }
            hc.updateMessageNotification(message);
            notifyChatListUpdated(message.chatId);

            return message;
        } catch (JSONException e) {
            Log.e(TAG,"editMessage",e);
        }
        return message;
    }

    protected HCMessage addMessageToChat(HCMessage msg,boolean isNew) throws JSONException {
        addMessageToChatIfAbsent(msg);
        return msg;
    }

    protected synchronized boolean addMessageToChatIfAbsent(HCMessage msg) throws JSONException {
        if(!hasStoredMessageById(msg.msgId)) {
            if(readMessages.remove(msg.msgId))msg.isReceived=true;
            if(!lastChatIds.containsKey(msg.chatId)||msg.msgId>lastChatIds.get(msg.chatId)) {
                lastChatIds.put(msg.chatId,msg.msgId);
            }
            //Вложения и голосовые не скачиваются заранее: только при показе в чате или по нажатию (MessageAdapter)
            String password=getPasswordChat(msg.chatId);
            if(password!=null) {
                deencryptMessage(msg,password);
            }
            boolean ownsTransaction=!db.inTransaction();
            if(ownsTransaction) {
                db.beginTransaction();
            }
            try {
                db.execSQL("INSERT OR IGNORE INTO `groupChatsMessages` (`msgId`, `chatId`, `fromId`, `message`, `encryptId`, `attachments`, `time`, `isDelete`, `answerMsg`," +
                                " `commentMsg`, `type`, `soundMsg`, `dataBot`, `recordMic`, `isSended`, `isReceived`, `isHalEnc`, `data`, `shareId`, `pixelId`, `isPinned`, `v`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        new Object[]{String.valueOf(msg.msgId),String.valueOf(msg.chatId),String.valueOf(msg.fromId),msg.message,
                                msg.encryptId,msg.attachments.toString(),String.valueOf(msg.time),msg.isDelete?"1":"0",
                                String.valueOf(msg.answerMsg),String.valueOf(msg.commentMsg),String.valueOf(msg.type),msg.soundMsg,
                                msg.dataBot,msg.recordMic,msg.isSended?"1":"0",msg.isReceived?"1":"0",msg.isHalEnc?"1":"0",msg.data==null?null:msg.data.toString(),
                                String.valueOf(msg.shareId),String.valueOf(msg.pixelId),msg.isPinned?"1":"0",String.valueOf(msg.v)});
                storeMessageReactions(msg);
                if(ownsTransaction) {
                    db.setTransactionSuccessful();
                }
            } finally {
                if(ownsTransaction) {
                    db.endTransaction();
                }
            }
            return true;
        }
        return false;
    }

    /**
     * encryptId из БД. Новые записи хранятся как BLOB, старые как hex в TEXT или INTEGER
     *
     * @param cur Курсор на строке groupChatsMessages или sendMessages
     * @param column Номер столбца encryptId
     * @return encryptId (8 байт, пустой, если его нет)
     */
    private static byte[] getEncryptIdFromCursor(Cursor cur,int column) {
        switch(cur.getType(column)) {
            case Cursor.FIELD_TYPE_BLOB:
                return cur.getBlob(column);
            case Cursor.FIELD_TYPE_NULL:
                return new byte[0];
            case Cursor.FIELD_TYPE_INTEGER:
                return HalChatFunctionsLib.hexStringToByteArray(String.format(Locale.ROOT,"%016d",cur.getLong(column)));
            case Cursor.FIELD_TYPE_FLOAT:
                Log.w(TAG,"encryptId сохранён как REAL, восстановить нельзя: "+cur.getString(column));
                return HalChatFunctionsLib.hexStringToByteArray(cur.getString(column));
            default:
                return HalChatFunctionsLib.hexStringToByteArray(cur.getString(column));
        }
    }

    @SuppressLint("Range")
    protected HCMessage getMessageFromCursor(Cursor msgCur, long userId) {
        long uid,msgId,chatId,fromId,time,answerMsg,commentMsg,pixelId,v;
        String message,soundMsg,dataBot,recordMic;
        JSONArray attachments;
        byte[] encryptId;
        boolean isDelete,isSended,isReceived,isHalEnc,isPinned;
        int type;
        JSONObject data;
        uid=msgCur.getLong(msgCur.getColumnIndex("uid"));
        msgId=msgCur.getLong(msgCur.getColumnIndex("msgId"));
        chatId=msgCur.getLong(msgCur.getColumnIndex("chatId"));
        fromId=msgCur.getLong(msgCur.getColumnIndex("fromId"));
        message=msgCur.getString(msgCur.getColumnIndex("message"));
        encryptId=getEncryptIdFromCursor(msgCur,msgCur.getColumnIndex("encryptId"));
        try {
            attachments=new JSONArray(msgCur.getString(msgCur.getColumnIndex("attachments")));
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
        time=msgCur.getLong(msgCur.getColumnIndex("time"));
        isDelete=msgCur.getInt(msgCur.getColumnIndex("isDelete"))==1;
        answerMsg=msgCur.getLong(msgCur.getColumnIndex("answerMsg"));
        commentMsg=msgCur.getLong(msgCur.getColumnIndex("commentMsg"));
        type=msgCur.getInt(msgCur.getColumnIndex("type"));
        soundMsg=msgCur.getString(msgCur.getColumnIndex("soundMsg"));
        dataBot=msgCur.getString(msgCur.getColumnIndex("dataBot"));
        recordMic=msgCur.getString(msgCur.getColumnIndex("recordMic"));
        isSended=msgCur.getInt(msgCur.getColumnIndex("isSended"))==1;
        isReceived=msgCur.getInt(msgCur.getColumnIndex("isReceived"))==1;
        isHalEnc=msgCur.getInt(msgCur.getColumnIndex("isHalEnc"))==1;
        data=null;
        if(!msgCur.isNull(msgCur.getColumnIndex("data"))) {
            try {
                data = new JSONObject(msgCur.getString(msgCur.getColumnIndex("data")));
            } catch (JSONException e) {
                Log.e(TAG, "Parse Data", e);
            }
        }
        pixelId=msgCur.getLong(msgCur.getColumnIndex("pixelId"));
        v=msgCur.getLong(msgCur.getColumnIndex("v"));
        isPinned=msgCur.getInt(msgCur.getColumnIndex("isPinned"))==1;

        HCMessage result=new HCMessage(uid,msgId,chatId,fromId,time,answerMsg,commentMsg,message,attachments,soundMsg,dataBot,recordMic,encryptId,isDelete,isSended,isReceived,type,userId==fromId,isHalEnc,
                data,0,pixelId,isPinned,v);
        loadMessageReactions(result,userId);
        if(type==4) {
            result.selectedPollVariant=getSelectedPollVariant(chatId,msgId);
            result.hasPollResult=true;
        }
        return result;
    }

    public HCMessage getLastMessage(HCChat chat) throws JSONException {
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `isDelete`=0 ORDER BY `msgId` DESC LIMIT 1",new String[]{String.valueOf(chat.chatUID)});
        if(msgCur.moveToLast()) {
            return getMessageFromCursor(msgCur,userId);
        }
        msgCur.close();
        return null;
    }

    //Unread
    //Непрочитанные: после lastSeen чата, не мои, не комментарии, не удалённые. Параметр ? - мой id
    private static final String UNREAD_FROM=" FROM `groupChatsMessages` m INNER JOIN `groupChats` c ON c.`chatUID`=m.`chatId`" +
            " WHERE c.`isDelete`=0 AND m.`msgId`>c.`lastSeen` AND m.`fromId`!=? AND m.`commentMsg`=-1 AND m.`isDelete`=0";

    private int queryUnreadCount(String sql,String... args) {
        Cursor cur=db.rawQuery(sql,args);
        int out=cur.moveToFirst()?cur.getInt(0):0;
        cur.close();
        return out;
    }

    /**
     * Непрочитанные в чате
     *
     * @param chatId UID чата
     * @return Количество сообщений
     */
    public int getUnreadCount(long chatId) {
        return queryUnreadCount("SELECT COUNT(*)"+UNREAD_FROM+" AND m.`chatId`=?",String.valueOf(userId),String.valueOf(chatId));
    }

    /**
     * Непрочитанные во всех чатах одним запросом
     *
     * @return chatUID => количество (чатов без непрочитанных нет в списке)
     */
    @SuppressLint("UseSparseArrays")
    private HashMap<Long,Integer> getUnreadCounts() {
        HashMap<Long,Integer> out=new HashMap<>();
        Cursor cur=db.rawQuery("SELECT m.`chatId`, COUNT(*)"+UNREAD_FROM+" GROUP BY m.`chatId`",new String[]{String.valueOf(userId)});
        while(cur.moveToNext())out.put(cur.getLong(0),cur.getInt(1));
        cur.close();
        return out;
    }

    /**
     * Сумма непрочитанных для вкладки «Чаты». Чаты без звука и с выключенными уведомлениями не входят
     *
     * @return Количество сообщений
     */
    public int getUnreadTotal() {
        return queryUnreadCount("SELECT COUNT(*)"+UNREAD_FROM+" AND c.`notifyMode`=0",String.valueOf(userId));
    }

    /**
     * Режим уведомлений чата. Строка в списке чатов обновляется (серый счётчик, значок)
     *
     * @param chatId UID чата
     * @param mode 0 - обычные, 1 - без звука, 2 - выключены
     * @return void
     */
    public void setNotifyMode(long chatId,int mode) {
        db.execSQL("UPDATE `groupChats` SET `notifyMode`=? WHERE `chatUID`=?",new String[]{String.valueOf(mode),String.valueOf(chatId)});
        if(hc.chatListI!=null)hc.chatListI.onChatUpdated(getChatInfo(chatId));
    }

    /**
     * Чат показан до сообщения msgId: счётчик непрочитанных сбрасывается, строка в списке чатов обновляется
     *
     * @param chatId UID чата
     * @param msgId Последнее показанное сообщение
     * @return void
     */
    public void setLastSeen(long chatId,long msgId) {
        SQLiteStatement st=db.compileStatement("UPDATE `groupChats` SET `lastSeen`=? WHERE `chatUID`=? AND `lastSeen`<?");
        st.bindLong(1,msgId);
        st.bindLong(2,chatId);
        st.bindLong(3,msgId);
        int changed=st.executeUpdateDelete();
        st.close();
        if(changed>0&&hc.chatListI!=null)hc.chatListI.onChatUpdated(getChatInfo(chatId));
    }

    public HCMessage getFirstMessage(HCChat chat) throws JSONException {
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `isDelete`=0 ORDER BY `msgId` ASC LIMIT 1",new String[]{String.valueOf(chat.chatUID)});
        if(msgCur.moveToLast()) {
            return getMessageFromCursor(msgCur,userId);
        }
        msgCur.close();
        return null;
    }

    protected static HCChat getChatFromCursor(Cursor chatCur) {
        long uid,chatUID,created;
        String id,name,icon,password,description;
        int publicType,chatType;
        boolean fromMe,isAllowMessages,isDelete,isAllowComments;
        uid=chatCur.getLong(chatCur.getColumnIndexOrThrow("uid"));
        chatUID=chatCur.getLong(chatCur.getColumnIndexOrThrow("chatUID"));
        id=chatCur.getString(chatCur.getColumnIndexOrThrow("id"));
        name=chatCur.getString(chatCur.getColumnIndexOrThrow("name"));
        icon=chatCur.getString(chatCur.getColumnIndexOrThrow("icon"));
        fromMe=chatCur.getInt(chatCur.getColumnIndexOrThrow("fromMe"))==1;
        created=chatCur.getLong(chatCur.getColumnIndexOrThrow("created"));
        publicType=chatCur.getInt(chatCur.getColumnIndexOrThrow("publicType"));
        isAllowMessages=chatCur.getInt(chatCur.getColumnIndexOrThrow("isAllowMessages"))==1;
        isDelete=chatCur.getInt(chatCur.getColumnIndexOrThrow("isDelete"))==1;
        chatType=chatCur.getInt(chatCur.getColumnIndexOrThrow("chatType"));
        isAllowComments=chatCur.getInt(chatCur.getColumnIndexOrThrow("isAllowComments"))==1;
        password=chatCur.getString(chatCur.getColumnIndexOrThrow("password"));
        description=chatCur.getString(chatCur.getColumnIndexOrThrow("description"));
        HCChat chat=new HCChat(uid,chatUID,created,publicType,chatType,id,name,icon,password,fromMe,isAllowMessages,isDelete,isAllowComments,description);
        chat.lastSeen=chatCur.getLong(chatCur.getColumnIndexOrThrow("lastSeen"));
        chat.isAI=chatCur.getInt(chatCur.getColumnIndexOrThrow("isAI"))==1;
        chat.notifyMode=chatCur.getInt(chatCur.getColumnIndexOrThrow("notifyMode"));
        return chat;
    }

    protected static HCChat getChatFromJSON(JSONObject data) {
        try {
            long uid,chatUID,created;
            String id,name,icon,password,description;
            int publicType,chatType;
            boolean fromMe,isAllowMessages,isAllowComments;

            uid=-1;
            chatUID=data.getLong("uid");
            created=data.getLong("created");
            id=data.getString("id");
            name=data.getString("name");
            icon=data.getString("icon");
            password="";
            publicType=data.getInt("publicType");
            chatType=data.getInt("chatType");
            fromMe=data.getBoolean("fromMe");
            isAllowMessages=data.getInt("isAllowMessages")==1;
            isAllowComments=data.getInt("isAllowComments")==1;
            description=data.getString("description");
            HCChat chat=new HCChat(uid,chatUID,created,publicType,chatType,id,name,icon,password,fromMe,isAllowMessages, false,isAllowComments,description);
            //isAI - в чате есть плагин ИИ (type 1 или 2), есть в getListChats и getChat
            chat.isAI=data.optBoolean("isAI",false);
            return chat;
        } catch (Exception e) {
            Log.e(TAG,"getChatFromJSON",e);
        }
        return null;
    }

    protected ArrayList<HCMessage> getChatLastMessages(long chatId,long commentMsg,int count,boolean is_decrypt) {
        //FUA Проверку есть ли именно этот пользователь в чате
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `commentMsg`=? AND `isDelete`=0 ORDER BY `msgId` DESC LIMIT ?",new String[]{String.valueOf(chatId),String.valueOf(commentMsg),String.valueOf(count)});
        ArrayList<HCMessage> out=new ArrayList<>();
        String password=getPasswordChat(chatId);
        if(msgCur.moveToFirst()) {
            do {
                HCMessage msg=getMessageFromCursor(msgCur,userId);
                if(is_decrypt) {
                    msg=decryptMessage(msg,password);
                }
                if(msg.isHalEnc) {
                    msg=deencryptMessage(msg,password);
                }
                out.add(msg);
            } while (msgCur.moveToNext());
        }
        msgCur.close();
        return out;
    }

    protected ArrayList<HCMessage> getChatLastMessages(long chatId,long commentMsg,int count,boolean is_decrypt,long msgId) {
        //FUA Проверку есть ли именно этот пользователь в чате
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `commentMsg`=? AND `isDelete`=0 AND `msgId`<? ORDER BY `msgId` DESC LIMIT ?",new String[]{String.valueOf(chatId),String.valueOf(commentMsg),String.valueOf(msgId),String.valueOf(count)});
        ArrayList<HCMessage> out=new ArrayList<>();
        String password=getPasswordChat(chatId);
        if(msgCur.moveToFirst()) {
            do {
                HCMessage msg=getMessageFromCursor(msgCur,userId);
                if(is_decrypt) {
                    msg=decryptMessage(msg,password);
                }
                if(msg.isHalEnc) {
                    msg=deencryptMessage(msg,password);
                }
                out.add(msg);
            } while (msgCur.moveToNext());
        }
        msgCur.close();
        return out;
    }

    protected ArrayList<HCMessage> getChatNextMessages(long chatId,long commentMsg,int count,boolean is_decrypt,long msgId) {
        //FUA Проверку есть ли именно этот пользователь в чате
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `commentMsg`=? AND `isDelete`=0 AND `msgId`>? ORDER BY `msgId` ASC LIMIT ?",new String[]{String.valueOf(chatId),String.valueOf(commentMsg),String.valueOf(msgId),String.valueOf(count)});
        ArrayList<HCMessage> out=new ArrayList<>();
        String password=getPasswordChat(chatId);
        if(msgCur.moveToFirst()) {
            do {
                HCMessage msg=getMessageFromCursor(msgCur,userId);
                if(is_decrypt) {
                    msg=decryptMessage(msg,password);
                }
                if(msg.isHalEnc) {
                    msg=deencryptMessage(msg,password);
                }
                out.add(msg);
            } while (msgCur.moveToNext());
        }
        msgCur.close();
        return out;
    }

    protected HCMessage getLocalMessage(long chatId,long commentMsg,long msgId) {
        Cursor msgCur=db.rawQuery(
                "SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `commentMsg`=? AND `msgId`=? AND `isDelete`=0 LIMIT 1",
                new String[]{String.valueOf(chatId),String.valueOf(commentMsg),String.valueOf(msgId)}
        );
        HCMessage message=null;
        if(msgCur.moveToFirst()) {
            message=getMessageFromCursor(msgCur,userId);
        }
        msgCur.close();
        return message;
    }

    protected List<HCMessage> decryptMessages(long chatId,List<HCMessage> messages) {
        String password=getPasswordChat(chatId);
        List<HCMessage> out=new ArrayList<>(messages.size());

        for(HCMessage message : messages) {
            HCMessage decrypted=message;
            if(password!=null) {
                if(decrypted.isHalEnc) {
                    decrypted=deencryptMessage(decrypted,password);
                }
                decrypted=decryptMessage(decrypted,password);
            }
            out.add(decrypted);
        }
        return out;
    }

    protected void buildLocalMessageSearchIndex(long chatId, long commentMsg, Consumer<Map<Long,String>> onBatch) {
        Map<Long,String> batch=new LinkedHashMap<>();
        String password=getPasswordChat(chatId);
        int failedMessages=0;
        Cursor cursor=db.rawQuery(
                "SELECT `msgId`,`fromId`,`message`,`encryptId`,`isHalEnc`,`v` "
                        +"FROM `groupChatsMessages` "
                        +"WHERE `chatId`=? AND `commentMsg`=? AND `isDelete`=0 "
                        +"ORDER BY `msgId` DESC",
                new String[]{String.valueOf(chatId),String.valueOf(commentMsg)}
        );

        try {
            int msgIdColumn=cursor.getColumnIndexOrThrow("msgId");
            int messageColumn=cursor.getColumnIndexOrThrow("message");
            int encryptIdColumn=cursor.getColumnIndexOrThrow("encryptId");
            int isHalEncColumn=cursor.getColumnIndexOrThrow("isHalEnc");
            int fromIdColumn=cursor.getColumnIndexOrThrow("fromId");
            int vColumn=cursor.getColumnIndexOrThrow("v");

            while(cursor.moveToNext()) {
                if(Thread.currentThread().isInterrupted()) {
                    break;
                }

                long msgId=cursor.getLong(msgIdColumn);
                try {
                    String text=decryptStoredMessageText(
                            cursor.getString(messageColumn),
                            getEncryptIdFromCursor(cursor,encryptIdColumn),
                            cursor.getInt(isHalEncColumn)==1,
                            chatId,
                            cursor.getLong(fromIdColumn),
                            cursor.getLong(vColumn),
                            password
                    );
                    batch.put(msgId,MessageSearch.normalizeText(text));
                    if(batch.size()>=MESSAGE_SEARCH_INDEX_BATCH_SIZE) {
                        publishMessageSearchIndexBatch(batch,onBatch);
                    }
                } catch(Exception error) {
                    failedMessages++;
                    if(failedMessages<=3) {
                        Log.w(TAG,"Unable to index message "+msgId,error);
                    }
                }
            }
        } finally {
            cursor.close();
        }

        publishMessageSearchIndexBatch(batch,onBatch);
        if(failedMessages>3) {
            Log.w(TAG,"Skipped "+failedMessages+" messages while building search index");
        }
    }

    private void publishMessageSearchIndexBatch(Map<Long,String> batch, Consumer<Map<Long,String>> onBatch) {
        if(batch.isEmpty()) {
            return;
        }
        onBatch.accept(new LinkedHashMap<>(batch));
        batch.clear();
    }

    /**
     * Расшифровывает текст сообщения из БД для поискового индекса
     *
     * @param storedMessage Сообщение из БД (AES-GCM hex, HalEncryption hex или base64 v>=2)
     * @param encryptId encryptId сообщения
     * @param isHalEnc Сообщение зашифровано паролем чата (не локальным AES-GCM)
     * @param chatId UID чата
     * @param fromId ID отправителя
     * @param v Версия шифрования сообщения
     * @param password Пароль чата
     * @return Текст сообщения
     * @throws Exception Если расшифровать не удалось
     */
    private String decryptStoredMessageText(String storedMessage, byte[] encryptId, boolean isHalEnc, long chatId, long fromId, long v, String password) throws Exception {
        if(storedMessage==null || storedMessage.isEmpty() || password==null) {
            return storedMessage;
        }

        if(isHalEnc&&v>=HalChatCipher.VER_MSG) {
            String text=HalChatCipher.decrypt(storedMessage,password,chatId,v,fromId,HalChatFunctionsLib.bytesToHex(encryptId));
            if(text==null)throw new IllegalArgumentException("Unable to decrypt message");
            return text;
        }

        byte[] encryptedMessage=HalChatFunctionsLib.hexStringToByteArray(storedMessage);

        if(!isHalEnc) {
            return AESGCMHelper.decrypt(encryptedMessage,chatId);
        }

        return new String(
                hc.he.decodeByHash(encryptedMessage, password+HalChatFunctionsLib.bytesToHex(encryptId), 10, 100000, ""),
                StandardCharsets.UTF_8
        );
    }

    protected void decryptMessagesAndAdd(Activity activity, long chatId, List<HCMessage> messages, HalChatAddMessage am) {
        Log.e(TAG,"DECRYPT MESSAGES");

        TaskExecutorManager.getInstance().submitDecryptChatActivity("decryptMessagesAndAdd:chatId:"+chatId,()->{
            Log.e(TAG,"Начинаем параллеьную расшифровку "+messages.size());
            long startTime = System.currentTimeMillis();

            List<HCMessage> out=decryptMessages(chatId,messages);

            Log.e(TAG, "Расшифровка завершена за " + (System.currentTimeMillis() - startTime) + " мс");

            activity.runOnUiThread(()->am.addMessages(out));
            return null;
        });
    }

    protected HCMessage decryptMessage(HCMessage msg,String password) {
        if(password==null)return msg;
        boolean hasPoll=msg.type==4&&msg.data!=null&&msg.data.has("variants");
        if(msg.message.isEmpty()) {
            msg.setDecryptedMessage("");
            if(hasPoll&&msg.decryptedPollVariants==null) {
                decryptPollVariants(msg,password,msg.isHalEnc);
            }
            return msg;
        }
        if(msg.isDecrypted) {
            if(hasPoll&&msg.decryptedPollVariants==null) {
                decryptPollVariants(msg,password,msg.isHalEnc);
            }
            return msg;
        }
        if(msg.isHalEnc) {
            String decryptedMessage=tryDecryptHalMessage(msg.message,msg,password);
            if(decryptedMessage==null)return msg;
            msg.setDecryptedMessage(decryptedMessage);

            if(hasPoll) {
                decryptPollVariants(msg,password,true);
            }
            return msg;
        }
        LocalMessageDecryption localDecryption=decryptLocalMessage(msg,password);
        if(localDecryption==null)return msg;
        msg.setDecryptedMessage(localDecryption.text);

        if(msg.uid!=-1&&(localDecryption.layers>1||localDecryption.usedLegacyEncryption)) {
            try {
                String repairedMessage=AESGCMHelper.encrypt(localDecryption.text,msg.chatId);
                msg.message=repairedMessage;
                db.execSQL(
                        "UPDATE `groupChatsMessages` SET `message`=?, `isHalEnc`=0 WHERE `uid`=?",
                        new String[]{repairedMessage,String.valueOf(msg.uid)}
                );
            } catch(Exception e) {
                Log.e(TAG,"Unable to repair message encryption for msgId="+msg.msgId,e);
            }
        }

        if(hasPoll) {
            decryptPollVariants(msg,password,false);
        }

        return msg;
    }

    private LocalMessageDecryption decryptLocalMessage(HCMessage msg,String password) {
        String encryptedLayer=msg.message;
        String decryptedText=null;
        int decryptedLayers=0;

        // Some records produced by older clients were wrapped in the local AES
        // encryption more than once. Peel authenticated layers until the value is
        // plain text. A user-authored hex string is preserved because the next GCM
        // authentication attempt simply fails.
        for(int i=0;i<3;i++) {
            try {
                decryptedText=AESGCMHelper.decrypt(
                        HalChatFunctionsLib.hexStringToByteArray(encryptedLayer),
                        msg.chatId
                );
                decryptedLayers++;
            } catch(Exception error) {
                if(decryptedLayers>0) {
                    return new LocalMessageDecryption(decryptedText,decryptedLayers,false);
                }

                // Compatibility with rows saved by old versions with an incorrect
                // isHalEnc flag. Unlike the previous unconditional fallback, accept
                // the result only when it is valid readable UTF-8.
                String legacyText=tryDecryptHalMessage(encryptedLayer,msg,password);
                if(legacyText!=null) {
                    return new LocalMessageDecryption(legacyText,0,true);
                }
                Log.w(TAG,"Unable to decrypt local message msgId="+msg.msgId,error);
                return null;
            }

            if(!isHexString(decryptedText)) {
                return new LocalMessageDecryption(decryptedText,decryptedLayers,false);
            }
            encryptedLayer=decryptedText;
        }

        return new LocalMessageDecryption(decryptedText,decryptedLayers,false);
    }

    /**
     * Расшифровывает текст сообщения, зашифрованный паролем чата (HalEncryption для v<2, XChaCha20 для v>=2)
     *
     * @param encryptedMessage Зашифрованный текст
     * @param msg Сообщение (chatId, fromId, encryptId, v)
     * @param password Пароль чата
     * @return Текст или null, если расшифровать не удалось
     */
    private String tryDecryptHalMessage(String encryptedMessage,HCMessage msg,String password) {
        if(msg.v>=HalChatCipher.VER_MSG)return HalChatCipher.decrypt(encryptedMessage,password,msg.chatId,msg.v,msg.fromId,HalChatFunctionsLib.bytesToHex(msg.encryptId));
        if(!isHexString(encryptedMessage))return null;
        try {
            String decryptedMessage=new String(
                    hc.he.decodeByHash(
                            HalChatFunctionsLib.hexStringToByteArray(encryptedMessage),
                            password+HalChatFunctionsLib.bytesToHex(msg.encryptId),
                            10,
                            100000,
                            ""
                    ),
                    StandardCharsets.UTF_8
            );
            if(decryptedMessage.indexOf('\uFFFD')!=-1)return null;
            for(int i=0;i<decryptedMessage.length();i++) {
                char c=decryptedMessage.charAt(i);
                if(Character.isISOControl(c)&&!Character.isWhitespace(c))return null;
            }
            return decryptedMessage;
        } catch(Exception error) {
            return null;
        }
    }

    private static class LocalMessageDecryption {
        final String text;
        final int layers;
        final boolean usedLegacyEncryption;

        LocalMessageDecryption(String text,int layers,boolean usedLegacyEncryption) {
            this.text=text;
            this.layers=layers;
            this.usedLegacyEncryption=usedLegacyEncryption;
        }
    }

    private void decryptPollVariants(HCMessage msg,String password,boolean isHalEncrypted) {
        try {
            JSONArray oldVariants=msg.data.getJSONArray("variants");
            JSONArray newVariants=new JSONArray();
            List<String> decryptedVariants=new ArrayList<>();
            boolean isPlainVariants=false;
            boolean isStoredEncrypted=isHalEncrypted&&msg.v>=HalChatCipher.VER_MSG; // v>=2 в БД остаётся зашифрованным, варианты в data не подменяем

            for(int i=0;!isStoredEncrypted&&i<oldVariants.length();i++) {
                if(!isHexString(oldVariants.getString(i))) {
                    isPlainVariants=true;
                    break;
                }
            }

            for(int i=0;i<oldVariants.length();i++) {
                String variant=oldVariants.getString(i);
                String decryptedVariant=isPlainVariants
                        ? variant
                        : isHalEncrypted
                            ? decryptHalPollVariant(variant,msg,password)
                            : decryptLocalPollVariant(variant,msg,password);
                newVariants.put(decryptedVariant);
                decryptedVariants.add(decryptedVariant);
            }

            if(!isStoredEncrypted)msg.data.put("variants",newVariants);
            msg.setPollVariants(decryptedVariants);
        } catch(Exception e) {
            Log.e(TAG,"Failed to decrypt poll:",e);
        }
    }

    private String decryptLocalPollVariant(String variant,HCMessage msg,String password) throws Exception {
        String decryptedVariant=variant;
        boolean isLocalEncrypted=false;

        for(int i=0;i<3;i++) {
            try {
                decryptedVariant=AESGCMHelper.decrypt(
                        HalChatFunctionsLib.hexStringToByteArray(decryptedVariant),
                        msg.chatId
                );
                isLocalEncrypted=true;
            } catch(Exception e) {
                break;
            }
        }

        if(!isLocalEncrypted) {
            String oldHalEncryptedVariant=tryDecryptHalPollVariant(variant,msg,password);
            return oldHalEncryptedVariant==null ? variant : oldHalEncryptedVariant;
        }

        String oldHalEncryptedVariant=tryDecryptHalPollVariant(decryptedVariant,msg,password);
        return oldHalEncryptedVariant==null ? decryptedVariant : oldHalEncryptedVariant;
    }

    private String decryptHalPollVariant(String variant,HCMessage msg,String password) {
        String decryptedVariant=tryDecryptHalPollVariant(variant,msg,password);
        if(decryptedVariant==null) {
            throw new IllegalArgumentException("Unable to decrypt poll variant");
        }
        return decryptedVariant;
    }

    /**
     * Расшифровывает вариант опроса, зашифрованный паролем чата (HalEncryption для v<2, XChaCha20 для v>=2)
     *
     * @param variant Зашифрованный вариант
     * @param msg Сообщение опроса (chatId, fromId, encryptId, v)
     * @param password Пароль чата
     * @return Текст варианта или null, если расшифровать не удалось
     */
    private String tryDecryptHalPollVariant(String variant,HCMessage msg,String password) {
        if(msg.v>=HalChatCipher.VER_MSG)return HalChatCipher.decrypt(variant,password,msg.chatId,msg.v,msg.fromId,HalChatFunctionsLib.bytesToHex(msg.encryptId));
        if(!isHexString(variant))return null;
        try {
            String decryptedVariant=new String(
                    hc.he.decodeByHash(
                            HalChatFunctionsLib.hexStringToByteArray(variant),
                            password+HalChatFunctionsLib.bytesToHex(msg.encryptId),
                            10,
                            100000,
                            ""
                    ),
                    StandardCharsets.UTF_8
            );
            if(decryptedVariant.indexOf('\uFFFD')!=-1)return null;
            for(int i=0;i<decryptedVariant.length();i++) {
                char c=decryptedVariant.charAt(i);
                if(Character.isISOControl(c)&&!Character.isWhitespace(c))return null;
            }
            return decryptedVariant;
        } catch(Exception e) {
            return null;
        }
    }

    private boolean isHexString(String value) {
        if(value==null||value.isEmpty()||value.length()%2!=0)return false;
        for(int i=0;i<value.length();i++) {
            if(Character.digit(value.charAt(i),16)==-1)return false;
        }
        return true;
    }

    /**
     * Шифрует текст для отправки на сервер текущей версией HalChatCipher.VER_MSG
     *
     * @param msg Текст сообщения или варианта опроса
     * @param password Пароль чата
     * @param chatId UID чата
     * @param encryptId encryptId сообщения
     * @return base64 шифротекст
     */
    protected String encryptMessage(String msg,String password,long chatId,byte[] encryptId) {
        return HalChatCipher.encrypt(msg,password,chatId,hc.idUser,HalChatFunctionsLib.bytesToHex(encryptId));
    }

    //Load group chats users from network
    protected void loadChatUsers(long chatId) {
        long lastId=-1;
        int countLoad=100;
        while (true) {
            try {
                JSONObject postData=new JSONObject();
                postData.put("chatId",chatId);
                postData.put("count",countLoad);
                postData.put("lastId",lastId);
                JSONObject jsonObject=hc.hcapi.apiReq("getChatUsers",postData).get();

                if (jsonObject.getInt("errorCode") == 0) {
                    Log.e(TAG, "Successful load users");
                    JSONArray users = jsonObject.getJSONArray("users");
                    int i;
                    JSONObject user;
                    HNUser hnuser;
                    HCUser hcuser;
                    if (users.length() > 0) {
                        lastId = users.getJSONObject(users.length() - 1).getLong("uid");
                    }
                    for (i = 0; i < users.length(); i++) {
                        user = users.getJSONObject(i);
                        hnuser = new HNUser(-1, user.getLong("id"), user.getString("nickname"), user.getString("icon"), user.getInt("isBot") == 1, hc.hd.getFileById(user.getString("icon")).get().getAbsolutePath());
                        hcuser = new HCUser(-1, user.getLong("uid"), chatId, user.getLong("id"), (byte) user.getInt("permissions"), user.getInt("isJoin") == 1, hnuser);
                        hc.hnUsers.addUser(hnuser);
                        hc.chatUsers.addUser(hcuser);
                        Log.e(TAG, "Add user: " + hcuser.chatId + ":" + hcuser.toId + ":" + hcuser.id + ":" + hnuser.nickname);
                    }
                    Log.e(TAG, "LAST_ID: " + lastId);
                    if(users.length()<countLoad) {
                        break;
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error in loadChatUser", e);
                break;
            }
        }
    }

    protected HCChat updateLocalChatSetting(HCChat chat,UpdateChatSetting updateChatSetting) {
        switch (updateChatSetting.name) {
            case "name":
                chat.name=updateChatSetting.valueStr;
                db.execSQL("UPDATE `groupChats` SET `name`=? WHERE `uid`=?",new String[]{chat.name,String.valueOf(chat.uid)});
                break;
            case "id":
                chat.id=updateChatSetting.valueStr;
                db.execSQL("UPDATE `groupChats` SET `id`=? WHERE `uid`=?",new String[]{chat.id,String.valueOf(chat.uid)});
                break;
            case "public":
                chat.publicType=updateChatSetting.valueInt;
                db.execSQL("UPDATE `groupChats` SET `publicType`=? WHERE `uid`=?",new String[]{String.valueOf(chat.publicType),String.valueOf(chat.uid)});
                break;
            case "type":
                chat.chatType=updateChatSetting.valueInt;
                db.execSQL("UPDATE `groupChats` SET `chatType`=? WHERE `uid`=?",new String[]{String.valueOf(chat.chatType),String.valueOf(chat.uid)});
                break;
            default:
                break;
        }
        return chat;
    }

    protected void updateChatSettings(HCChat chat,List<UpdateChatSetting> updateChatSettingList, Function<HCChat,Void> endFunc) {
        TaskExecutorManager.getInstance().submitSend("updateSettingsChat:chatId:"+chat.chatUID,()->{
            HCChat nc=chat;
            for(UpdateChatSetting updateChatSetting:updateChatSettingList) {
                try {
                    String apiReq="";
                    JSONObject postData=new JSONObject();
                    switch (updateChatSetting.name) {
                        case "name":
                            apiReq="changeName";
                            postData.put("name",updateChatSetting.valueStr);
                            break;
                        case "id":
                            apiReq="changeId";
                            postData.put("newId",updateChatSetting.valueStr);
                            break;
                        case "public":
                            apiReq="changePublic";
                            postData.put("public",updateChatSetting.valueInt==1?"true":"false");
                            break;
                        case "type":
                            apiReq="changeType";
                            postData.put("type",updateChatSetting.valueInt);
                            break;
                        default:
                            break;
                    }

                    postData.put("chatId",nc.chatUID);
                    JSONObject jsonObject=hc.hcapi.apiReq(apiReq,postData).get();

                    if (jsonObject.getInt("errorCode") == 0) {
                        Log.e(TAG, "Successful update setting");
                        nc=updateLocalChatSetting(nc,updateChatSetting);
                    }
                } catch (Exception e) {
                    Log.e(TAG,"Error in updateChatSettings",e);
                    endFunc.apply(nc);
                    return null;
                }
            }
            endFunc.apply(nc);
            return null;
        });
    }

    protected HCMessage getMessageById(long chatId,long id) {
        Cursor cursor=getCursorMessageById(id);
        if(cursor==null) {
            loadMessage(chatId,id);
            return null;
        }
        HCMessage out=getMessageFromCursor(cursor,hc.idUser);
        cursor.close();
        return out;
    }

    protected void loadComments(long chatId,long msgId) {
        TaskExecutorManager.getInstance().submitChatSync("loadComments:msgId:"+msgId,()->{
            return null;
        });
    }

    protected int loadCountComments(long chatId,long msgId) {
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `isDelete`=0 AND `commentMsg`=?",new String[]{String.valueOf(chatId),String.valueOf(msgId)});
        loadComments(chatId,msgId);

        int count=cursor.getCount();

        if(cursor.moveToFirst()) {
            count=cursor.getCount();
        }
        cursor.close();
        return count;
    }

    protected String generateEncryptId(long a,long b) {
        String out=Long.toHexString(a+b);
        if(out.length()<16){return "0".repeat(16-out.length())+out;}
        return out.substring(out.length()-16,out.length());
    }

    protected void setSendMessageEvent(HCGCSendMessage sendMessageEvent) {
        this.sendMessageEvent=sendMessageEvent;
    }

    protected CompletableFuture<JSONObject> sendMessage(HCMessage msg, List<String> variants) {
        if(!hasPasswordChat(msg.chatId)){Log.e(TAG,"Нет пароля чата "+msg.chatId+", отправка заблокирована");return CompletableFuture.completedFuture(null);}
        prepareMessageForSend(msg);
        String encryptId=HalChatFunctionsLib.bytesToHex(msg.encryptId);

        JSONArray variantsJSON=null;
        if(variants!=null&&variants.size()>1&&variants.size()<13) {

            try {
                variantsJSON = new JSONArray();

                for (String vr : variants) {
                    variantsJSON.put(encryptMessage(vr, getPasswordChat(msg.chatId), msg.chatId, msg.encryptId));
                }

                if(msg.data==null)msg.data=new JSONObject();
                msg.data.put("variants",variantsJSON);
            } catch (Exception e) {
                Log.e(TAG,"Failed to prepare poll: ",e);
                return CompletableFuture.completedFuture(null);
            }
        } else if(msg.type==4&&msg.data!=null) {
            variantsJSON=msg.data.optJSONArray("variants");
        }

        if(variantsJSON!=null&&variantsJSON.length()>1&&variantsJSON.length()<13) {
            try {

                JSONObject postData = new JSONObject();
                postData.put("message", msg.message);
                postData.put("encryptId", encryptId);
                postData.put("v", msg.v);
                postData.put("chatId", msg.chatId);
                postData.put("variants",variantsJSON);

                msg.type=4;

                return hc.hcapi.apiReq("sendPoll",postData);
            } catch (Exception e) {
                Log.e(TAG,"Failed to send poll: ",e);
                return CompletableFuture.completedFuture(null);
            }
        }

        try {
            JSONObject postData=new JSONObject();
            postData.put("message",msg.message);
            postData.put("attachments",msg.attachments.toString());
            postData.put("encryptId",encryptId);
            postData.put("v",msg.v);
            postData.put("chatId",msg.chatId);
            postData.put("commentMsg",msg.commentMsg);
            postData.put("soundMsg",-1);
            if(msg.dataBot!=null&&!msg.dataBot.isEmpty()&&!"-1".equals(msg.dataBot)) {
                JSONObject dataBot=new JSONObject(msg.dataBot);
                JSONObject plugins=dataBot.optJSONObject("plugins");
                if(plugins!=null)postData.put("plugins",plugins.toString());
            }
            if(!msg.recordMic.equals("-1")) {
                postData.put("recordMic",msg.recordMic);
            }

            if(msg.answerMsg!=-1) {
                postData.put("answerMsg",msg.answerMsg);
            }

            Log.e(TAG,"PostData: "+ postData);

            return hc.hcapi.apiReq("sendMessage",postData);
        } catch (Exception e) {
            Log.e(TAG, "Error in sendMessage", e);
        }
        return CompletableFuture.completedFuture(null);
    }

    protected void addToSendMessage(HCMessage msg) {
        if(!hasPasswordChat(msg.chatId)){Log.e(TAG,"Нет пароля чата "+msg.chatId+", в очередь не добавлено");return;}
        prepareMessageForSend(msg);
        String encryptId=HalChatFunctionsLib.bytesToHex(msg.encryptId);

        //BLOB - новые записи, hex - старые (TEXT или INTEGER)
        SQLiteStatement existing=db.compileStatement("SELECT COUNT(*) FROM `sendMessages` WHERE `encryptId`=? OR `encryptId`=?");
        existing.bindBlob(1,msg.encryptId);
        existing.bindString(2,encryptId);
        boolean alreadyQueued=existing.simpleQueryForLong()>0;
        existing.close();
        if(alreadyQueued) {
            checkSendMessages();
            return;
        }

        JSONObject queueData;
        try {
            queueData=msg.data==null ? new JSONObject() : new JSONObject(msg.data.toString());
            queueData.put(QUEUED_ATTACHMENTS_KEY,msg.attachments==null?new JSONArray():msg.attachments);
        } catch(JSONException error) {
            Log.e(TAG,"Unable to prepare queued message metadata",error);
            queueData=new JSONObject();
        }

        db.execSQL("INSERT INTO `sendMessages` (`chatId`, `fromId`, `answerMsg`, `commentMsg`, `message`, `soundMsg`, `dataBot`, `recordMic`, `encryptId`," +
                "`type`, `data`, `shareId`, `pixelId`, `v`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",new Object[]{String.valueOf(msg.chatId),String.valueOf(msg.fromId),
        String.valueOf(msg.answerMsg),String.valueOf(msg.commentMsg),msg.message,String.valueOf(msg.soundMsg),msg.dataBot,msg.recordMic,msg.encryptId,
        String.valueOf(msg.type),queueData.toString(),String.valueOf(msg.shareId),String.valueOf(msg.pixelId),String.valueOf(msg.v)});

        checkSendMessages();
    }

    private void prepareMessageForSend(HCMessage msg) {
        if(msg.isHalEnc)return;
        String encryptId=generateEncryptId(System.currentTimeMillis(),msg.chatId);
        msg.encryptId=HalChatFunctionsLib.hexStringToByteArray(encryptId);
        msg.message=encryptMessage(msg.decryptedMessage,getPasswordChat(msg.chatId),msg.chatId,msg.encryptId);
        msg.v=HalChatCipher.VER_MSG;
        msg.isHalEnc=true;
    }

    protected CompletableFuture<JSONObject> sendPixel(Pixel pixel, long chatId, long commentMsg) {
        try {
            JSONObject postData=new JSONObject();
            postData.put("pixelId",pixel.pixelId);
            postData.put("commentMsg",commentMsg);
            postData.put("chatId",chatId);

            Log.e(TAG,"PostData: "+ postData);

            return hc.hcapi.apiReq("sendPixel",postData);
        } catch (Exception e) {
            Log.e(TAG, "Error in sendMessage", e);
        }
        return CompletableFuture.completedFuture(null);
    }

    protected CompletableFuture<HCFile> uploadChatFile(File file, String contentType, long chatId, int uidf) {
        CompletableFuture<HCFile> future=new CompletableFuture<>();
        TaskExecutorManager.getInstance().submitUpload("uploadChatFile:chatId" + chatId + ":" + uidf, () -> {
            try {
                HttpUrl url = HttpUrl.parse("https://haldrive.halwarsing.net/api").newBuilder()
                        .addQueryParameter("req", "uploadHalChatFile")
                        .addQueryParameter("chatId", String.valueOf(chatId))
                        .build();

                HCFile hcFileProgress = new HCFile("-1", hc.hd.getFileIcon(hc.hd.getFormatType(contentType)), file.getName());

                ProgressRequestBody fileBody = new ProgressRequestBody(file, contentType, percentage -> {
                    if (fileUploadEvent != null) {
                        fileUploadEvent.onProgress(hcFileProgress, uidf, percentage);
                    }
                });

                MultipartBody requestBody = new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("file", file.getName(), fileBody)
                        .build();

                Request request = new Request.Builder()
                        .url(url)
                        .addHeader("Cookie", "uid=" + codeUser)
                        .post(requestBody)
                        .build();

                CompletableFuture<JSONObject> jfut=new CompletableFuture<>();
                hc.hdapi.executeRequest(request,jfut);

                jfut.thenAccept(jsonObject->{
                    try {
                        if (jsonObject.getInt("errorCode") == 0) {
                            JSONObject data = jsonObject.getJSONObject("data");
                            HCFile hcf = new HCFile(
                                    data.getString("id"),
                                    hc.hd.getFileIcon(hc.hd.getFormatType(contentType)),
                                    data.getString("name")
                            );

                            hc.hd.addUploadedFile(data.getString("id"),file);

                            if (fileUploadEvent != null) {
                                fileUploadEvent.onUpload(hcf, uidf);
                            }

                            future.complete(hcf);
                        } else {
                            Log.e(TAG, "API Error: " + jsonObject.getString("error"));
                            HCFile hcf=new HCFile("-1",-1,"");
                            hcf.disabled=true;
                            if (fileUploadEvent != null) {
                                fileUploadEvent.onUpload(hcf, uidf);
                            }
                            future.complete(hcf);
                        }
                    } catch (JSONException e) {
                        HCFile hcf=new HCFile("-1",-1,"");
                        hcf.disabled=true;
                        if (fileUploadEvent != null) {
                            fileUploadEvent.onUpload(hcf, uidf);
                        }
                        future.complete(hcf);
                        Log.e(TAG,"jfut",e);
                    }
                }).exceptionally(error -> {
                    future.completeExceptionally(error);
                    Log.e(TAG, "Unable to upload chat file", error);
                    return null;
                });
            } catch (Exception e) {
                Log.e(TAG, "Failed to fetch HalDrive API", e);
                future.completeExceptionally(e);
            }
            return null;
        });

        return future;
    }

    protected void setOnUploadFile(HCFileUploadEvent fileUploadEvent) {
        this.fileUploadEvent=fileUploadEvent;
    }

    /**
     * Расшифровывает сообщение, зашифрованное паролем чата. v<2 (HalEncryption) перешифровывается в локальный AES-GCM,
     * v>=2 хранится в БД как пришло с сервера и только расшифровывается
     *
     * @param msg Сообщение
     * @param password Пароль чата, может быть null
     * @return Это же сообщение (расшифрованное, если удалось)
     */
    protected HCMessage deencryptMessage(HCMessage msg,String password) {
        if(password==null)return msg;
        if(!msg.isHalEnc){
            return msg;}
        if(msg.v>=HalChatCipher.VER_MSG)return decryptMessage(msg,password);
        if(msg.message.isEmpty()){
            boolean hasPoll=msg.type==4&&msg.data!=null&&msg.data.has("variants");
            if(hasPoll) {
                msg=decryptMessage(msg,password);
                if(msg.decryptedPollVariants==null)return msg;
                try {
                    JSONArray newVariants=new JSONArray();
                    for(String variant:msg.decryptedPollVariants) {
                        newVariants.put(AESGCMHelper.encrypt(variant,msg.chatId));
                    }
                    msg.data.put("variants",newVariants);
                    if(msg.uid!=-1) {
                        db.execSQL(
                                "UPDATE `groupChatsMessages` SET `data`=? WHERE `uid`=?",
                                new String[]{msg.data.toString(),String.valueOf(msg.uid)}
                        );
                    }
                } catch(Exception e) {
                    Log.e(TAG,"Failed to deencrypt poll:",e);
                    return msg;
                }
            }
            msg.isHalEnc=false;
            if(msg.uid!=-1) {
                db.execSQL("UPDATE `groupChatsMessages` SET `isHalEnc`=0 WHERE `uid`=?", new String[]{String.valueOf(msg.uid)});
            }
            return msg;
        }
        if(!msg.isDecrypted) {
            msg=decryptMessage(msg, password);
            if(!msg.isDecrypted)return msg;
        }
        if(msg.type==4&&msg.data!=null&&msg.data.has("variants")&&msg.decryptedPollVariants==null) {
            decryptPollVariants(msg,password,true);
            if(msg.decryptedPollVariants==null)return msg;
        }

        try {
            String newencryptmsg= AESGCMHelper.encrypt(msg.decryptedMessage,msg.chatId);
            msg.message=newencryptmsg;

            if(msg.type==4&&msg.data!=null&&msg.data.has("variants")) {
                try {
                    JSONArray newVariants = new JSONArray();
                    for(String vr:msg.decryptedPollVariants) {
                        newVariants.put(AESGCMHelper.encrypt(vr,msg.chatId));
                    }
                    msg.data.put("variants",newVariants);

                    if(msg.uid!=-1) {
                        db.execSQL("UPDATE `groupChatsMessages` SET `data`=? WHERE `uid`=?", new String[]{msg.data.toString(), String.valueOf(msg.uid)});
                    }
                } catch (JSONException e) {
                    Log.e(TAG,"Failed to deencrypt poll:",e);
                }
            }

            msg.isHalEnc=false;
            if(msg.uid!=-1) {
                db.execSQL("UPDATE `groupChatsMessages` SET `message`=?, `isHalEnc`=0 WHERE `uid`=?", new String[]{newencryptmsg, String.valueOf(msg.uid)});
            }
        } catch (Exception e) {
            Log.e(TAG,"Error in deencryptMessage",e);
        }
        return msg;
    }

    protected void addRequestPassword(long chatId,String password) {
        if(getRequestPassword(chatId)!=null) {
            db.execSQL("UPDATE `requestsPassword` SET `psw`=? WHERE `chatId`=?", new String[]{
                    password,
                    String.valueOf(chatId)
            });
            return;
        }
        db.execSQL("INSERT INTO `requestsPassword` (`chatId`, `psw`) VALUES (?, ?)", new String[]{
                String.valueOf(chatId),
                password
        });
    }

    protected String getRequestPassword(long chatId) {
        String out=null;
        Cursor cursor=db.rawQuery("SELECT * FROM `requestsPassword` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        if (cursor.moveToFirst()) {
            out=cursor.getString(2);
        }
        cursor.close();
        return out;
    }

    protected void removeRequestPassword(long chatId) {
        db.execSQL("DELETE FROM `requestsPassword` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
    }

    /**
     * Удаляет чат из БД вместе с сообщениями и неотправленной очередью, убирает его из списка чатов, из открытого чата и из уведомлений
     *
     * @param chatId UID чата
     * @return void
     */
    protected void deleteChat(long chatId) {
        Cursor chatCur=getChatCursorById(chatId);
        HCChat chat=null;
        if(chatCur!=null) {
            chat=getChatFromCursor(chatCur);
            chatCur.close();
        }
        db.execSQL("DELETE FROM `sendMessages` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        db.execSQL("DELETE FROM `groupChats` WHERE `chatUID`=?", new String[]{String.valueOf(chatId)});
        db.execSQL("DELETE FROM `groupChatsUsers` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        db.execSQL("DELETE FROM `groupChatsMessages` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        db.execSQL("DELETE FROM `groupChatsMessagesReactions` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        db.execSQL("DELETE FROM `groupChatsMessagesSelectedReaction` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        db.execSQL("DELETE FROM `groupChatsPollSelectedVariant` WHERE `chatId`=?",new String[]{String.valueOf(chatId)});
        lastChatIds.remove(chatId);
        if(chat!=null)hc.onDeleteChat(chat);
    }

    /**
     * Выход из чата на сервере и удаление его с устройства
     *
     * @param chatId UID чата
     * @return Future: true - чат удалён с устройства (вышел или чата на сервере уже нет), false - ошибка, чат остался
     */
    protected CompletableFuture<Boolean> exitChat(long chatId) {
        if(!hasChatInDB(chatId)) {
            return CompletableFuture.completedFuture(false);
        }
        try {
            JSONObject postData = new JSONObject();
            postData.put("chatId", chatId);

            return hc.hcapi.apiReq("exitChat",postData).thenCompose(data -> {
                try {
                    int errorCode=data.getInt("errorCode");
                    //3 - чата нет (удалён), пользователь не участник или уже вышел: на сервере выходить уже не из чего, убираем локально
                    if (errorCode != 0 && errorCode != 3) {
                        Log.e(TAG, "exitChat: " + data.getString("error") + ";" + errorCode);
                        return CompletableFuture.completedFuture(false);
                    }
                    deleteChat(chatId);
                    //NAF: deleteMessages
                    return CompletableFuture.completedFuture(true);
                } catch (Exception e) {
                    Log.e(TAG, "exitChat", e);
                }
                return CompletableFuture.completedFuture(false);
            });
        } catch (Exception e) {
            Log.e(TAG,"Error in exitChat",e);
        }
        return CompletableFuture.completedFuture(false);
    }

    //Polls
    protected long getVotesPollVariant(long chatId, long msgId, long variant) {
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsPollVotes` WHERE `chatId`=? AND `msgId`=? AND `variant`=?",new String[]{String.valueOf(chatId),
        String.valueOf(msgId),String.valueOf(variant)});
        long out=0;
        if(cursor.moveToFirst()) {
            out=cursor.getLong(cursor.getColumnIndexOrThrow("votes"));
        }
        cursor.close();
        return out;
    }

    protected void updateVotesPollVariant(long chatId, long msgId, long variant, long votes) {
        Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsPollVotes` WHERE `chatId`=? AND `msgId`=? AND `variant`=?",new String[]{String.valueOf(chatId),String.valueOf(msgId),String.valueOf(variant)});
        if(!cursor.moveToFirst()) {
            cursor.close();
            db.execSQL("INSERT INTO `groupChatsPollVotes` (`chatId`, `msgId`, `variant`, `votes`) VALUES (?, ?, ? ,?)",new String[]{String.valueOf(chatId),String.valueOf(msgId),
            String.valueOf(variant),String.valueOf(votes)});

            return;
        }
        cursor.close();

        db.execSQL("UPDATE `groupChatsPollVotes` SET `votes`=? WHERE `chatId`=? AND `msgId`=? AND `variant`=?",new String[]{String.valueOf(votes),String.valueOf(chatId),
        String.valueOf(msgId),String.valueOf(variant)});
    }

    protected long getSelectedPollVariant(long chatId,long msgId) {
        Cursor cursor=db.rawQuery(
                "SELECT `variant` FROM `groupChatsPollSelectedVariant` WHERE `fromId`=? AND `chatId`=? AND `msgId`=? LIMIT 1",
                new String[]{String.valueOf(userId),String.valueOf(chatId),String.valueOf(msgId)}
        );
        long variant=-1;
        if(cursor.moveToFirst())variant=cursor.getLong(0);
        cursor.close();
        return variant;
    }

    private void updateSelectedPollVariant(long chatId,long msgId,long variant) {
        ContentValues values=new ContentValues();
        values.put("fromId",userId);
        values.put("chatId",chatId);
        values.put("msgId",msgId);
        values.put("variant",variant);
        db.insertWithOnConflict(
                "groupChatsPollSelectedVariant",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
        );
    }

    private void updatePollResult(long chatId,long msgId,JSONObject data) throws JSONException {
        JSONArray result=data.getJSONArray("result");
        for(int i=0;i<result.length();i++) {
            updateVotesPollVariant(chatId,msgId,i,result.getLong(i));
        }
        boolean isVote=data.optBoolean("isVote",false)||data.optInt("isVote",0)==1;
        updateSelectedPollVariant(chatId,msgId,isVote?data.optLong("variant",-1):-1);
    }

    protected CompletableFuture<Boolean> updateAllPollsChat(long chatId) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();
        TaskExecutorManager.getInstance().submitChatSync("getResultPoll:chatId:"+chatId,()->{
            Cursor cursor=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `type`=4 AND `isDelete`=0",new String[]{String.valueOf(chatId)});
            if(cursor.moveToFirst()) {
                do {
                    try {
                        JSONObject postData = new JSONObject();
                        final long msgId=cursor.getLong(cursor.getColumnIndexOrThrow("msgId"));
                        postData.put("chatId", chatId);
                        postData.put("msgId", msgId);
                        JSONObject data=hc.hcapi.apiReq("getResultPoll",postData).get();
                        if(data.getLong("errorCode")==0) {
                            updatePollResult(chatId,msgId,data);
                        } else {
                            Log.e(TAG,"Error api getResultPoll: "+data.getString("errorCode")+";"+data.getLong("errorCode"));
                        }
                    } catch (Exception e) {
                        Log.e(TAG,"Error json:",e);
                    }
                } while (cursor.moveToNext());
            }
            cursor.close();
            future.complete(true);
            return null;
        });

        return future;
    }

    protected CompletableFuture<Boolean> updatePoll(long chatId, long msgId) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();

        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatId);
            postData.put("msgId",msgId);
            hc.hcapi.apiReq("getResultPoll",postData).thenAccept(data->{
                try {
                    if(data.getLong("errorCode")==0) {
                        updatePollResult(chatId,msgId,data);

                        future.complete(true);

                        return;
                    } else {
                        Log.e(TAG,"Error api getResultPoll: "+data.getString("error")+";"+data.getLong("errorCode"));
                    }
                } catch (JSONException e) {
                    Log.e(TAG,"getResultPoll:",e);
                }
                future.complete(false);
            });
        } catch (JSONException e) {
            Log.e(TAG,"updatePoll:",e);
            future.complete(false);
        }

        return future;
    }

    protected CompletableFuture<Boolean> votePollVariant(long chatId, long msgId, long variant) {
        CompletableFuture<Boolean> future=new CompletableFuture<>();

        try {
            JSONObject postData = new JSONObject();
            postData.put("chatId", chatId);
            postData.put("msgId", msgId);
            postData.put("variant", variant);

            hc.hcapi.apiReq("votePoll", postData).thenAccept(data -> {
                try {
                    if (data.getLong("errorCode")==0) {
                        updatePoll(chatId,msgId).thenAccept(b->{
                            future.complete(b);
                        });
                        return;
                    } else if(data.getLong("errorCode")==4) {
                        String err=data.getString("error");
                        new Handler(Looper.getMainLooper()).post(() -> {
                            Toast.makeText(hc.context, err, Toast.LENGTH_SHORT).show();
                        });
                    } else {
                        Log.e(TAG,"Error api votePoll: "+data.getString("error")+";"+data.getLong("errorCode"));
                    }
                } catch (JSONException e) {
                    Log.e(TAG,"votePoll:",e);
                }
                future.complete(false);
            });
        } catch (Exception e) {
            Log.e(TAG,"votePolLVariant:",e);
            future.complete(false);
        }

        return future;
    }

    /**
     * Создаёт пользователя и сохраняет его в базе.
     *
     * @param chatId UID чата
     * @returns список прикреплённых сообщений
     */
    protected List<HCMessage> getPinnedMessages(long chatId) {
        Cursor msgCur=db.rawQuery("SELECT * FROM `groupChatsMessages` WHERE `chatId`=? AND `isPinned`=1 AND `isDelete`=0 ORDER BY `msgId` ASC",new String[]{String.valueOf(chatId)});
        ArrayList<HCMessage> out=new ArrayList<>();
        String password=getPasswordChat(chatId);
        if(msgCur.moveToFirst()) {
            do {
                HCMessage msg=getMessageFromCursor(msgCur,userId);
                if(msg.isHalEnc) {
                    msg=deencryptMessage(msg,password);
                }
                out.add(msg);
            } while (msgCur.moveToNext());
        }
        msgCur.close();
        return out;
    }

    public interface HalChatAddMessage {
        void addMessages(List<HCMessage> messages);
    }

    public interface HCGCSendMessage {
        void onSended(HCMessage msg);
    }

    public interface HalChatLoadChats {
        void onLoadChat(ChatInfoList chatInfoList);
    }

    public static class HCEncryptedMessage {
        public String text;
        public boolean isEncrypted;
        public HCMessage msg;

        public HCEncryptedMessage(String text, boolean isEncrypted,HCMessage msg) {
            this.text=text;
            this.isEncrypted=isEncrypted;
            this.msg=msg;
        }

        public String getMessage(HalChat hc) {
            if(isEncrypted) {
                if(!msg.isDecrypted) {
                    msg=hc.chatGroupChats.decryptMessage(msg, hc.chatGroupChats.getPasswordChat(msg.chatId));
                }
                return msg.decryptedMessage;
            }

            return text;
        }
    }
}
