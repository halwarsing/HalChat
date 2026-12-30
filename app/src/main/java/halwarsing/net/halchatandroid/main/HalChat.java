package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.SystemClock;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.CookieSyncManager;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.HttpsURLConnection;

import halwarsing.net.halchatandroid.encryption.HalChatCipher;
import halwarsing.net.halchatandroid.type.ChatListI;
import halwarsing.net.halchatandroid.type.HCAction;
import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCSpace;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HalChatI;
import halwarsing.net.halchatandroid.type.HNUser;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;

//Main class for communicate with online and offline functions in automatic mode.
//Главный класс для взаимодействия между онлайн и оффлайн функциями в автоматическом режиме. То есть это отдельный как бы процесс,
//а все остальные с ним взаимодействуют для обновления или получения информации
public class HalChat {
    private static final String TAG="HCAHC";
    protected HalHash hh;
    protected HalEncryption he;
    protected SQLiteDatabase db;
    protected HalDrive hd;
    protected HalNetUsers hnUsers;
    protected HalChatUsers chatUsers;
    protected HalChatGroupChats chatGroupChats;
    protected HalChatGroupChatsMessages chatGroupChatsMessages;
    protected HalChatSpaces chatSpaces;
    protected HalChatHistory chatHistory;
    protected HalChatDrafts chatDrafts;
    protected long idUser;
    protected String nickname;
    protected String icon;
    protected String codeUser;
    protected Context context;
    protected boolean isLogIn=false;
    protected volatile HalChatI chatInterface=null;
    protected volatile HalChatWS chatWS=null;
    protected ChatListI chatListI=null;
    protected PasswordSync passwordSync=null;
    protected HalChatSettingsApp chatSettingsApp=null;
    protected HalChatUIDSystem uidSystem;
    protected HalChatActions hcActions;
    protected final HalPresence presence=new HalPresence(this);
    public EmojiPixelSystem EPSystem;

    private final Map<String, List<WeakReference<HalChatEvent>>> events;
    private final Set<Long> joinedChats=ConcurrentHashMap.newKeySet();

    private final HalChatEvent onReceivePasswordEvent=this::onReceivePassword;
    private final HalChatEvent onCheckPasswordEvent=this::onCheckPassword;
    private final HalChatEvent onAuthEvent=this::onAuth;
    private final HalChatEvent onNewActionEvent=this::onNewAction;
    private final HalChatEvent onNewMessageEvent=this::onNewMessage;

    //Push
    private static final long PUSH_LOAD_TIMEOUT_S=15;
    //Идущая догрузка пропущенных сообщений (одна на пачку push)
    private CompletableFuture<Void> missedSync;
    //Догрузку попросили ещё раз, пока шла предыдущая
    private boolean isMissedAgain=false;
    //30 с: короткий уход (выбор фото, шторка) догрузку не запускает
    private static final long HIDDEN_SYNC_MS=30_000;

    //REST API
    private final OkHttpClient sharedClient;
    protected HalChatAPI hcapi;
    protected HalNetAPI hnapi;
    protected HalDriveAPI hdapi;

    //Sound
    //Play and load
    private SoundPool soundPool;
    //Map loaded sounds
    private HashMap<String, SoundID> soundMap=new HashMap<>();
    //List of sounds
    private String[] soundFiles={"resources/audio/receive_message.wav","resources/audio/send_message.wav"};

    //Class for sound
    private static class SoundID {
        protected Integer id;
        protected CompletableFuture<Void> future;

        public SoundID(Integer id) {
            this.id=id;
            this.future=new CompletableFuture<>();
        }
    }

    //Documents
    protected static final String ID_PRIVACY_DOC="5nX0HYaxaXSsACFgokRWDj9b0RQmf07e2mMbb7O47BU2EJwpFE4kny76YASxh5uOEIevUe7d87yfETKOR8bBIvH8ob4vYvrY5aIX";
    protected static final String ID_USER_AGREEMENT_DOC="x4Rm7pIV4JddZ13mDgYh1GmWPkVsrk0KHVCdQ6iCrklLX3eq3BZV5oP23Dz0hr6awQeJQDvnt7IfL9pXWfmhsKx1L0vkAodUQTkC";


    protected HalChat() {
        hh=new HalHash();
        he=new HalEncryption();

        Dispatcher dispatcher=new Dispatcher();
        dispatcher.setMaxRequestsPerHost(16);
        sharedClient=new OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .retryOnConnectionFailure(true)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30,TimeUnit.SECONDS)
                .addInterceptor(HalDevice::addUserAgent)
                .addInterceptor(new RelayInterceptor())
                .build();

        this.events=new HashMap<>();
        this.events.put("onAuth",new CopyOnWriteArrayList<>());
        this.events.put("onNewAction",new CopyOnWriteArrayList<>());
        this.events.put("onNewMessage",new CopyOnWriteArrayList<>());
        this.events.put("onNewVoiceAction",new CopyOnWriteArrayList<>());
        this.events.put("onClose",new CopyOnWriteArrayList<>());
        this.events.put("onReceivePassword",new CopyOnWriteArrayList<>());
        this.events.put("onCheckPassword",new CopyOnWriteArrayList<>());
        this.events.put("onNewChat",new CopyOnWriteArrayList<>());
        this.events.put("onChatsChecked",new CopyOnWriteArrayList<>());

        addEventListener("onNewAction",onNewActionEvent);
        addEventListener("onNewMessage",onNewMessageEvent);
    }

    /**
     * Подписывает на событие (по WeakReference). Повторная подписка того же слушателя ничего не добавляет
     *
     * @param name Название события
     * @param event Слушатель
     * @return void
     */
    protected void addEventListener(String name, HalChatEvent event) {
        List<WeakReference<HalChatEvent>> listEv=events.get(name);
        if(listEv==null)return;
        synchronized(listEv) {
            for(WeakReference<HalChatEvent> ref:listEv) {
                if(ref.get()==event)return;
            }
            listEv.add(new WeakReference<>(event));
        }

        if(name.equals("onAuth")&&chatWS!=null&&chatWS.isAuth) {
            event.onEvent(new JSONObject());
        }
    }

    public void removeEventListener(String name, HalChatEvent event) {
        List<WeakReference<HalChatEvent>> listEv=events.get(name);
        if(listEv==null)return;
        listEv.removeIf(ref->ref.get()==null||ref.get()==event);
    }

    protected void runEvent(String name,Object... args) {
        List<WeakReference<HalChatEvent>> listEv=events.get(name);
        if(listEv==null)return;
        for(WeakReference<HalChatEvent> ref:listEv) {
            HalChatEvent ev=ref.get();
            if(ev!=null) {
                ev.onEvent(args);
            } else {
                listEv.remove(ref);
            }
        }
    }

    //Авторизация и инициализация баз данных и всех классов для взаимодействия с данными
    boolean init(Context context) {
        this.context=context;
        HalChatDatabaseHelper dbHelper=new HalChatDatabaseHelper(context);
        db=dbHelper.getWritableDatabase();
        Cursor sessionCur=db.rawQuery("SELECT * FROM sessions WHERE selected=1",new String[0]);
        if (sessionCur.moveToFirst()) {
            Log.d(TAG, "Successful find session");
            Cursor userCur=db.rawQuery("SELECT * FROM users WHERE id=?",new String[]{String.valueOf(sessionCur.getInt(2))});
            if (userCur.moveToFirst()) {
                Log.d(TAG, "Successful find user");
                idUser=userCur.getLong(1);
                nickname=userCur.getString(2);
                icon=userCur.getString(3);
                codeUser=sessionCur.getString(1);
                hd=new HalDrive(context,db,codeUser);
                hnUsers=new HalNetUsers(this,db,hd);
                chatUsers=new HalChatUsers(db,this);
                chatGroupChats=new HalChatGroupChats(db,codeUser,idUser,this);
                chatGroupChatsMessages=new HalChatGroupChatsMessages(db);
                chatSpaces=new HalChatSpaces(db,this);
                chatHistory=new HalChatHistory(db,this);
                chatDrafts=new HalChatDrafts(db,this);
                passwordSync=new PasswordSync(this);
                chatSettingsApp=new HalChatSettingsApp(this);
                uidSystem=new HalChatUIDSystem(db);
                hcActions=new HalChatActions(db,codeUser,idUser,this);
                EPSystem=new EmojiPixelSystem(db,this);

                //API
                hcapi=new HalChatAPI(sharedClient,codeUser);
                hnapi=new HalNetAPI(sharedClient,codeUser);
                hdapi=new HalDriveAPI(sharedClient,codeUser);

                this.isLogIn=true;

                //Internet connect status
                ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
                    private Network lastNetwork;

                    @Override
                    public void onAvailable(@NonNull Network network) {
                        super.onAvailable(network);
                        if(lastNetwork!=null&&!lastNetwork.equals(network))sharedClient.dispatcher().cancelAll();
                        lastNetwork=network;
                        sharedClient.connectionPool().evictAll();
                        hd.onNetworkAvailable();
                        chatGroupChats.onNetworkAvailable();
                        chatGroupChats.checkChats();
                        hcActions.syncActions();
                    }

                    @Override
                    public void onLost(@NonNull Network network) {
                        super.onLost(network);
                        NetworkSyncJob.scheduleOnNetwork(context);
                    }
                };

                ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                connectivityManager.registerDefaultNetworkCallback(networkCallback);


                //check downloaded documents
                if(!hd.isFileExists(ID_USER_AGREEMENT_DOC)) {
                    hd.addHalDriveFile(ID_USER_AGREEMENT_DOC);
                }

                if(!hd.isFileExists(ID_PRIVACY_DOC)) {
                    hd.addHalDriveFile(ID_PRIVACY_DOC);
                }

                //Events
                addEventListener("onReceivePassword", onReceivePasswordEvent);
                addEventListener("onCheckPassword", onCheckPasswordEvent);


                addEventListener("onAuth", onAuthEvent);

                //Sound
                soundPool=new SoundPool.Builder()
                        .setMaxStreams(5)
                        .setAudioAttributes(
                                new AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_MEDIA)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                        .build()
                        ).build();
                preloadSounds();

                checkAllDatas();
                hd.checkUsersIconsIsDownloaded();
                sessionCur.close();
                userCur.close();

                HalPush.syncToken(this);
                NetworkSyncJob.schedule(context);

                return true;
            } else {
                Log.d(TAG,"Error find user");
                sessionCur.close();
                userCur.close();
            }
        } else {
            Log.d(TAG,"No sessions");
            sessionCur.close();
        }
        this.isLogIn=false;
        return false;
    }

    private void onAuth(Object... data) {
        //TODO FIX FRIZES
        chatGroupChats.onNetworkAvailable();
        chatGroupChats.checkChats();
        hcActions.syncActions();

        passwordSync.runAll();
    }

    private void onReceivePassword(Object... data) {
        passwordSync.onReceivePassword((JSONObject) data[0]);
    }

    private void onCheckPassword(Object... data) {
        passwordSync.onCheckPassword((JSONObject) data[0]);
    }

    //Sound

    /**
     * Загружает звуки чата в SoundPool. Звук можно играть после его загрузки (SoundID.future)
     *
     * @return void
     */
    private void preloadSounds() {
        AssetManager assetManager= context.getAssets();

        //Слушатель ставится до load: событие о загрузке, пришедшее раньше слушателя, SoundPool не сохраняет
        //init бывает и в фоновом потоке (вход), а слушатель - в главном: ждёт, пока soundMap заполнится
        soundPool.setOnLoadCompleteListener((pool,sampleId,status)->{
            if(status!=0)Log.e(TAG,"Звук "+sampleId+" не загрузился, status="+status);
            synchronized(soundMap) {
                Collection<SoundID> soundIDS=soundMap.values();
                for(SoundID soundID:soundIDS) {
                    if(soundID.id==sampleId&&status==0) {
                        soundID.future.complete(null);
                    }
                }
            }
        });

        synchronized(soundMap) {
            for(String filename:soundFiles) {
                try {
                    AssetFileDescriptor fd=assetManager.openFd(filename);
                    int soundId=soundPool.load(fd,1);
                    soundMap.put(filename, new SoundID(soundId));
                } catch (IOException e) {
                    Log.e(TAG,"Error in preloadSounds",e);
                }
            }
        }
    }

    /**
     * Играет звук чата, как только он загрузится
     *
     * @param filename Путь звука в assets (из soundFiles)
     * @return void
     */
    public void playSound(String filename) {
        SoundID soundID;
        synchronized(soundMap) {
            soundID=soundMap.get(filename);
        }
        if(soundID!=null) {
            soundID.future.thenAccept(v->{
                soundPool.play(soundID.id,1f,1f,1,0,1f);
            });
        }
    }

    //Data

    private void checkAllDatas() {
        //Проверка на новые данные онлайн
        /*Intent serviceIntent=new Intent(context, HalChatOnlineSync.class);
        Log.e(TAG,"start foreground service");
        context.startForegroundService(serviceIntent);*/
        EPSystem.sync();
        hd.downloadFiles();
        //chatGroupChats.checkChats();
        //chatGroupChats.loadMessages();
    }

    private void exitAccountLocal() {
        //NAF: add delete all data and show login
        db.execSQL("DELETE FROM `sessions` WHERE `fromId`=?",new String[]{String.valueOf(idUser)});
        db.execSQL("DELETE FROM `groupChats`");
        db.execSQL("DELETE FROM `drafts`");
        NetworkSyncJob.cancel(context);
        HalChatCipher.clearChatKeys();
        System.exit(0);
    }

    protected void exitAccount(Activity activity,Context c) {
        TaskExecutorManager.getInstance().submitSend("exit",()->{
            HalPush.unregister(this);
            HalShareShortcuts.removeAll(context);
            try {
                HttpsURLConnection connection = HalChatFunctionsLib.getHTTPSRequest("https://halwarsing.net/api/api?req=exit", codeUser);
                connection.connect();
                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                    Log.e(TAG, "Server returned HTTP " + connection.getResponseCode() + " " + connection.getResponseMessage());
                    return null;
                }
                Log.e(TAG,"Successful exit account");
            } catch (Exception e) {
                Log.e(TAG,"Error in exitAccount",e);
            }

            activity.runOnUiThread(() -> {
                CookieSyncManager.createInstance(c);
                CookieManager cookieManager = CookieManager.getInstance();
                cookieManager.removeAllCookies(value -> exitAccountLocal());
            });
            return null;
        });
    }

    /**
     * Вступает в чат (joinChat), когда пользователь сам его открыл. Сообщение «Присоединился новый участник» сервер шлёт только при первом входе (isJoin=0),
     * повторные вызовы ничего не рассылают. Без пароля чата не вызывается: повторить после его получения
     *
     * @param chatId UID чата
     * @return void
     */
    protected void joinChatOnOpen(long chatId) {
        String password=chatId<=0?null:chatGroupChats.getPasswordChat(chatId);
        if(password==null||!joinedChats.add(chatId))return;
        TaskExecutorManager.getInstance().submitSend("joinChat:"+chatId,()->{
            try {
                JSONObject pdata=new JSONObject();
                pdata.put("chatId",chatId);
                pdata.put("password",hh.Str2Hash(password,100,10));
                hcapi.apiReq("joinChat",pdata).whenComplete((d,error)->{
                    if(error!=null) {
                        joinedChats.remove(chatId);
                        Log.e(TAG,"joinChatOnOpen",error);
                    } else if(d.optInt("errorCode",-1)!=0) {
                        joinedChats.remove(chatId);
                        Log.e(TAG,"joinChat: "+d.optString("error")+";"+d.optInt("errorCode",-1));
                    } else {
                        chatGroupChats.checkChat(chatId);
                    }
                });
            } catch (Exception e) {
                joinedChats.remove(chatId);
                Log.e(TAG,"joinChatOnOpen",e);
            }
            return null;
        });
    }

    //CHAT INTERFACE
    protected void setChatInterface(HalChatI chatInterface) {
        this.chatInterface=chatInterface;
    }

    protected void clearChatInterface(HalChatI expectedInterface) {
        if(this.chatInterface==expectedInterface)this.chatInterface=null;
    }

    protected void onNewAction(Object... args) {
        HCAction action=(HCAction)args[1];
        try {
            int type=action.type;
            if(type==0)  {
                chatGroupChats.deleteMessageById(action.fromMsg);
            } else if((type==1||type==17)&&action.jdata.has("newmsg")) {
                action.newmsg=chatGroupChats.editMessage(chatGroupChats.keepSelectedReaction(chatGroupChats.jsonMsgToHCMSG(action.jdata.getJSONObject("newmsg"))));
            } else if(type==3) {
                if(chatGroupChats.hasChatInDB(action.fromChat)) {
                    passwordSync.requestMissingPassword(action.fromChat);
                    runEvent("onNewChat",chatGroupChats.getChatInfo(action.fromChat));
                } else {
                    chatGroupChats.addNewChat(action.fromChat).thenAccept(v->{
                        passwordSync.requestMissingPassword(action.fromChat);
                        runEvent("onNewChat",chatGroupChats.getChatInfo(action.fromChat));
                        if(action.toId==idUser)notifNewChat(action.fromChat,action.fromId);
                    });
                }

            }
            hcActions.processAction(action,false,false);
            //if(chatInterface==null)return;
            //chatInterface.onNewAction(action);
        } catch (Exception e) {
            Log.e(TAG,"onNewAction",e);
        }
    }

    protected void onNewMessage(Object... args) {
        handleIncomingMessage((HCMessage)args[1]);
    }

    /**
     * Новое сообщение из WS или push. Сохраняется и показывается один раз: если оно уже пришло другим путём,
     * addMessageToChatIfAbsent вернёт false и второго уведомления не будет
     *
     * @param msg Сообщение от сервера
     * @return void
     */
    private void handleIncomingMessage(HCMessage msg) {
        try {
            // Чата нет в БД: он удалён (последним после выхода приходит «Участник ушёл из чата») или ещё не загружен.
            // Не сохраняем: новый чат придёт через приглашение или checkChats вместе с историей
            if(!chatGroupChats.hasChatInDB(msg.chatId))return;
            if(!chatGroupChats.addMessageToChatIfAbsent(msg)) {
                return;
            }
            dispatchNewMessage(msg,false,false);
        } catch (Exception e) {
            Log.e(TAG,"onNewMessage",e);
        }
    }

    /**
     * Догрузка пропущенных сообщений во всех чатах. Пачка push (после офлайна) не запускает её много раз:
     * пока догрузка идёт, возвращается она же, а после неё пройдёт ещё одна (общая на все вызовы): в уже
     * загруженных чатах могли появиться новые сообщения
     *
     * @return Future догрузки
     */
    protected synchronized CompletableFuture<Void> syncMissedMessages() {
        if(missedSync!=null&&!missedSync.isDone()) {
            isMissedAgain=true;
            return missedSync;
        }
        missedSync=chatGroupChats.syncMissedMessages();
        missedSync.whenComplete((v,error)->finishMissedSync());
        return missedSync;
    }

    private synchronized void finishMissedSync() {
        if(!isMissedAgain)return;
        isMissedAgain=false;
        syncMissedMessages();
    }

    /**
     * Приложение снова на экране. В фоне система останавливает сервис WebSocket, поэтому он запускается заново
     * (пропущенное догрузит onAuth). Если соединение числится живым, но приложение долго было в фоне, оно могло
     * оборваться незаметно: догрузка сразу
     *
     * @param hiddenMs Сколько приложения не было на экране, мс
     * @return void
     */
    protected void onAppVisible(long hiddenMs) {
        if(!isLogIn)return;
        WebSocketService.start(context);
        HalChatWS ws=chatWS;
        if(ws==null||!ws.isReady()||hiddenMs<HIDDEN_SYNC_MS)return;
        TaskExecutorManager.getInstance().submitAPI("appVisible",()->{
            chatGroupChats.checkChats();
            hcActions.syncActions();
            return null;
        });
    }

    /**
     * Полная синхронизация по push без конкретного сообщения (t=act, или FCM удалил накопленные push): список чатов,
     * действия (приглашения, удаления) и пропущенные сообщения. Ждёт догрузку сообщений не дольше PUSH_LOAD_TIMEOUT_S
     *
     * @return void
     */
    protected void onPushSync() {
        chatGroupChats.checkChats();
        hcActions.syncActions();
        awaitPushWork(syncMissedMessages(),TimeUnit.SECONDS.toMillis(PUSH_LOAD_TIMEOUT_S),"onPushSync");
    }

    /**
     * Push о новом сообщении: запускает догрузку пропущенного во всех чатах и параллельно загружает само сообщение
     * по HTTP (getMessage), чтобы уведомление пришло сразу, даже если догрузка долгая. Блокирует поток
     * (вызывается из HalPushService, не из UI), не дольше PUSH_LOAD_TIMEOUT_S
     *
     * @param chatId UID чата
     * @param msgId ID сообщения
     * @return void
     */
    protected void onPushMessage(long chatId,long msgId) {
        if(!chatGroupChats.hasChatInDB(chatId))return;
        long deadline=SystemClock.elapsedRealtime()+TimeUnit.SECONDS.toMillis(PUSH_LOAD_TIMEOUT_S);
        //Догрузка запоминает последнее сохранённое сообщение каждого чата при запуске, поэтому push-сообщение, сохранённое раньше неё, не скроет пропущенные до него
        CompletableFuture<Void> sync=syncMissedMessages();
        if(!chatGroupChats.hasStoredMessageById(msgId)) {
            try {
                JSONObject postData=new JSONObject();
                postData.put("chatId",chatId);
                postData.put("msgId",msgId);
                CompletableFuture<Void> load=hcapi.apiReq("getMessage",postData).thenAccept(res->{
                    if(res.optInt("errorCode",-1)!=0) {
                        Log.e(TAG,"onPushMessage getMessage: "+res.optString("error"));
                        return;
                    }
                    try {
                        handleIncomingMessage(chatGroupChats.jsonMsgToHCMSG(res.getJSONObject("msg")));
                    } catch (Exception e) {
                        Log.e(TAG,"onPushMessage msg",e);
                    }
                });
                awaitPushWork(load,deadline-SystemClock.elapsedRealtime(),"onPushMessage getMessage");
            } catch (Exception e) {
                Log.e(TAG,"onPushMessage",e);
            }
        }
        awaitPushWork(sync,deadline-SystemClock.elapsedRealtime(),"onPushMessage sync");
    }

    /**
     * Ждёт работу по push не дольше timeoutMs. Не успела - не ошибка: работа продолжается в фоне,
     * пока процесс жив, а не догруженное подхватит следующий push или открытие приложения
     *
     * @param work Работа
     * @param timeoutMs Сколько ждать, мс (0 и меньше - не ждать)
     * @param label Метка для лога
     * @return void
     */
    private void awaitPushWork(CompletableFuture<?> work,long timeoutMs,String label) {
        if(work.isDone())return;
        if(timeoutMs<=0) {
            Log.w(TAG,label+": нет времени, продолжается в фоне");
            return;
        }
        try {
            work.get(timeoutMs,TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            Log.w(TAG,label+": не успела за "+timeoutMs+" мс, продолжается в фоне");
        } catch (Exception e) {
            Log.e(TAG,label,e);
        }
    }

    /**
     * Передаёт новое сообщение списку чатов, открытому чату, а если чат не открыт — в уведомления.
     * Уведомление только если сообщение удалось расшифровать (пароль чата известен).
     * Если чата нет в БД (удалён во время загрузки), ничего не делает.
     * Список чатов получает только основной чат (fromSpace=0). Открытый чат сам решает, его ли это место (пространство, комментарии).
     * Новое сообщение пространства всегда увеличивает его непрочитанные: если оно на экране, экран сразу поднимет позицию (setLastReaded)
     *
     * @param msg Сообщение, уже сохранённое в БД
     * @param silent true - уведомление без звука
     * @param isMissed true - из догрузки: непрочитанные пространства пересчитает она сама (HalChatSpaces.onMissedMessages)
     * @return void
     */
    protected void dispatchNewMessage(HCMessage msg,boolean silent,boolean isMissed) {
        HCChat chat=chatGroupChats.getChatInfo(msg.chatId);
        // Чат не загружаем заново: getChat отдаёт и удалённые чаты, и удалённый чат вернулся бы в список
        if(chat==null)return;
        msg=chatGroupChats.decryptMessage(msg,chatGroupChats.getPasswordChat(msg.chatId));
        if(msg.fromSpace==0) {
            if(chatListI!=null)chatListI.onNewMessage(chat,msg);
        } else if(!isMissed) {
            chatSpaces.onNewMessage(msg);
        }
        //true - открыт этот чат в том же пространстве, уведомление не нужно
        HalChatI ci=chatInterface;
        if(ci!=null&&ci.onNewMessage(msg))return;
        // Без пароля (или с неверным) текст не расшифрован — уведомление с шифротекстом не показываем
        if(msg.fromId!=idUser&&msg.isDecrypted)notifNewMessage(msg,silent);
    }

    /**
     * Путь к файлу HalDrive. Ошибка скачивания не пробрасывается: из-за иконки уведомление не должно теряться
     *
     * @param fileId ID файла (может быть null)
     * @return Future с путём к файлу или null, если файла нет и скачать не вышло
     */
    private CompletableFuture<String> iconPathOrNull(String fileId) {
        if(fileId==null)return CompletableFuture.completedFuture(null);
        return hd.getFileById(fileId).handle((file,error)->file==null?null:file.getAbsolutePath());
    }

    /**
     * Показывает уведомление о новом сообщении (или заменяет уже показанное), если уведомления не выключены
     * во всём приложении или в этом чате (notifyMode 2) и сообщение ещё не прочитано. В чате без звука (notifyMode 1) - тихое
     *
     * @param msg Расшифрованное сообщение
     * @param silent true - без звука
     * @return void
     */
    protected void notifNewMessage(HCMessage msg,boolean silent) {
        //if(msg.fromId==idUser)return;
        if(chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS))return;
        Log.e(TAG,"NotifNewMsg");
        try {
            HCChat chat=chatGroupChats.getChatInfo(msg.chatId);
            if(chat==null||chat.notifyMode==2)return;
            boolean isSilent=silent||chat.notifyMode==1;
            String text=HalChatFunctionsLib.getMessagePreview(context,msg,EPSystem.replaceEmojisToText(msg.decryptedMessage));
            HCSpace space=msg.fromSpace==0?null:chatSpaces.getSpace(msg.chatId,msg.fromSpace);
            //Пропущенное уже прочитали на другом устройстве
            long position=msg.fromSpace==0?chat.lastSeen:space==null?0:space.lastReaded;
            if(msg.commentMsg==-1&&msg.msgId<=position)return;
            //Пространство: заголовок «Чат · Название» (дерево ещё не загружалось - просто чат)
            String title=space==null?chat.name:context.getString(R.string.space_notify_title,chat.name,space.name);
            //В канале пишут только админы (комментарии - все). Плагину ИИ сообщение передаёт только открытый чат
            boolean canReply=!chat.isAI&&(chat.chatType!=2||msg.commentMsg!=-1||chatGroupChats.isChatAdmin(chat.chatUID));
            if(chat.chatType==2) {
                iconPathOrNull(chat.icon).thenAccept(chatIcon->
                        NotificationHelper.showChatNotification(context,msg,text,chat,chatIcon,title,canReply,isSilent));
            } else {
                hnUsers.getUserByUserId(msg.fromId,true).thenAccept(fromUser->{
                    HNUser user=fromUser!=null?fromUser:new HNUser(-1,msg.fromId,String.valueOf(msg.fromId),null,false,null);
                    iconPathOrNull(user.icon).thenCompose(userIcon->{
                        if(userIcon!=null)user.loadIcon(BitmapFactory.decodeFile(userIcon));
                        return iconPathOrNull(chat.icon);
                    }).thenAccept(chatIcon->
                            NotificationHelper.showNotification(context,msg,text,chat,user,chatIcon,title,canReply,isSilent));
                });
            }
        } catch (Exception e) {
            Log.e(TAG,"notifNewMessage",e);
        }
    }

    /**
     * Сообщение изменено: если его уведомление сейчас в шторке, оно тихо заменяется новым текстом
     *
     * @param msg Изменённое сообщение
     * @return void
     */
    protected void updateMessageNotification(HCMessage msg) {
        if(msg.fromId!=idUser&&msg.isDecrypted&&NotificationHelper.isMessageShown(context,msg.msgId))notifNewMessage(msg,true);
    }

    /**
     * Ответ из уведомления: через очередь отправки (sendMessages), поэтому не теряется без сети и при закрытии приложения.
     * После ответа сервера сообщение само попадает в БД и в открытый чат
     *
     * @param chatId UID чата
     * @param spaceUid uid пространства, 0 - основной чат
     * @param commentId id поста для комментария, -1 - лента
     * @param text Текст
     * @return void
     */
    protected void sendReply(long chatId,long spaceUid,long commentId,String text) {
        HCMessage msg=new HCMessage(-1,-1,chatId,idUser,System.currentTimeMillis()/1000L,-1,commentId,spaceUid,text,new JSONArray(),"-1","-1","-1",new byte[0],
                false,false,false,0,true,false,null,0,0,false,1,0);
        msg.setDecryptedMessage(text);
        chatGroupChats.addToSendMessage(msg);
    }

    /**
     * Показывает уведомление о приглашении в чат или о новом личном чате, если уведомления не выключены
     *
     * @param chatId UID чата, уже добавленного в БД
     * @param fromId Кто пригласил или написал
     * @return void
     */
    protected void notifNewChat(long chatId,long fromId) {
        if(fromId==idUser||chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS))return;
        HCChat chat=chatGroupChats.getChatInfo(chatId);
        if(chat==null)return;
        try {
            hnUsers.getUserByUserId(fromId,true).thenAccept(fromUser->{
                if(fromUser==null)return;
                boolean isPrivate=chat.chatType==1||chat.chatType==3;
                String title=isPrivate?fromUser.nickname:chat.name;
                String text=isPrivate?"Новый личный чат":"Вас пригласил ~"+fromUser.nickname;
                hd.getFileById(isPrivate?fromUser.icon:chat.icon).whenComplete((file,error)->{
                    NotificationHelper.showNewChatNotification(context,chat,title,text,file==null?null:file.getAbsolutePath());
                });
            });
        } catch (Exception e) {
            Log.e(TAG,"notifNewChat",e);
        }
    }

    //CHAT LIST INTERFACE
    protected void setChatListInterface(ChatListI chatListI) {
        this.chatListI=chatListI;
    }

    protected void onNewChat(HCChat chat) {
        try {
            if (chatListI == null) {return;}
            chatListI.onNewChat(chat);
        } catch (Exception e) {
            Log.e(TAG,"onNewChat",e);
        }
    }

    /**
     * Чат удалён из БД: убирает его уведомления, закрывает, если он открыт, и убирает из списка чатов
     *
     * @param chat Удалённый чат
     * @return void
     */
    protected void onDeleteChat(HCChat chat) {
        //Пригласят снова - joinChatOnOpen должен отправить joinChat ещё раз
        joinedChats.remove(chat.chatUID);
        try {
            NotificationHelper.clearChatNotifications(context,chat.chatUID);
            HalChatI ci=chatInterface;
            if(ci!=null)ci.onDeleteChat(chat.chatUID);
            if (chatListI == null) {return;}
            chatListI.onDeleteChat(chat);
        } catch (Exception e) {
            Log.e(TAG,"onDeleteChat",e);
        }
    }

    protected void destroy() {
        soundPool.release();
        soundPool=null;
    }

    @FunctionalInterface
    public interface HalChatEvent {
        void onEvent(Object... args);
    }
}
