package halwarsing.net.halchatandroid.main;

import static androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.text.style.ImageSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityOptionsCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.AILoRA;
import halwarsing.net.halchatandroid.type.AIModel;
import halwarsing.net.halchatandroid.type.ChatPlugin;
import halwarsing.net.halchatandroid.type.Emoji;
import halwarsing.net.halchatandroid.type.HCAction;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCFile;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HCSpace;
import halwarsing.net.halchatandroid.type.HCUser;
import halwarsing.net.halchatandroid.type.HNUser;
import halwarsing.net.halchatandroid.type.HalChatI;
import halwarsing.net.halchatandroid.type.HalChatSpacesI;
import halwarsing.net.halchatandroid.type.MessageReaction;
import halwarsing.net.halchatandroid.type.PersonAI;
import halwarsing.net.halchatandroid.type.Pixel;
import halwarsing.net.halchatandroid.views.AILoading;

//Страница чата
public class ChatActivity extends AppCompatActivity {
    private HalChat hc;
    private RecyclerView messagesRecyclerView;
    private ImageButton scrollToBottomButton;
    private MessageAdapter messageAdapter;
    private List<HCMessage> messageList;
    private EditText messageInput;
    private long chatId;
    private long commentId;
    //Пост, комментарии которого открыли поверх ленты, -1 - нет
    private long openedPostId=-1;
    //Пространство: 0 - основной чат. Комментарии открываются с пространством поста
    private long spaceUid;
    private HCSpace space;
    private boolean spaceRemoved=false,treeChecked=false;
    private View spaceEmpty,spaceRemovedBanner,spaceRemovedFooter,composer;
    private TextView spacesCount;
    //Дерево для шапки и ссылок #адрес (UI-поток)
    private SpaceTree spaceTree=new SpaceTree(new ArrayList<>());
    //Голосовое из ссылки /call/, открывается один раз после загрузки дерева
    private String linkVoiceId;
    private static final java.util.regex.Pattern SPACE_LINK=java.util.regex.Pattern.compile("#([a-zA-Zа-яА-ЯёЁ0-9](?:[a-zA-Zа-яА-ЯёЁ0-9_\\-]*[a-zA-Zа-яА-ЯёЁ0-9])?)");
    private static final java.util.regex.Pattern EMOJI_CODE=java.util.regex.Pattern.compile("\\[emoji-([0-9]{1,18})\\]");
    private final HalChatSpacesI spacesListener=new HalChatSpacesI() {
        @Override
        public void onSpacesChanged(long changedChatId) {
            if(changedChatId==chatId)runOnUiThread(ChatActivity.this::updateSpaceViews);
        }

        @Override
        public void onVoiceChanged(long changedChatId) {}
    };
    private static final String TAG="HCChatA";
    protected HCChat chat;
    private List<HCFile> selectedFiles=new ArrayList<>();
    private LinearLayout attachmentsSend;
    private PopupWindow emojiPopup=null;
    private boolean isEmojiMenuVisible = false;
    private LinearLayout emojiMenu,messageInputDiv;
    private ImageButton sendButton;

    //Record Audio
    private MediaRecorder mediaRecorder;
    private String audioFilePath;
    private boolean isRecording = false;
    private Handler timerHandler = new Handler();
    private long startTime = 0;
    private Runnable timerRunnable;
    private LinearLayout recordingLayout;
    private TextView timerText;
    private ImageButton pauseButton, deleteButton, sendRecordButton;
    private boolean isRecordPaused=false;
    private long pausedElapsed=0; //Сколько записано до паузы, мс
    private final HalPermissions permissions=new HalPermissions(this);

    //Answer / Edit Message
    private LinearLayout answerDiv;
    private TextView answerDivNickname,answerDivText;
    private ImageButton closeAnswerDiv;
    private int answerType=0;
    private HCMessage answerMsg=null;

    //History load
    private boolean isLoadingHistory=false;
    //Догрузка с сервера при открытии приходит параллельно с чтением БД: показывается после первого показа
    private boolean isInitialShown=false;
    private boolean isSyncPending=false;
    private boolean hasMoreOldHistory=true;
    private boolean hasMoreNewHistory=false;
    private boolean isUserHistoryScroll=false;
    private static final int BOTTOM_BUTTON_THRESHOLD=10;
    private static final int VISIBLE_THRESHOLD=50; //За сколько сообщений до конца загружать историю

    //Views: чужие сообщения, побывавшие на экране, уходят в viewMessages не чаще раза в секунду (UI-поток)
    private static final long VIEWS_SEND_DELAY_MS=1000;
    private static final int VIEWS_BATCH=100; //Предел viewMessages
    private static final float VIEWS_SHOWN_PART=0.6f; //Сообщение на экране, если видно 60 % его высоты или 60 % высоты ленты
    private final Set<Long> viewSent=new HashSet<>();
    private final Set<Long> viewRetried=new HashSet<>();
    private final LinkedHashSet<Long> viewQueue=new LinkedHashSet<>();
    private final Handler viewsHandler=new Handler(Looper.getMainLooper());
    private final Runnable viewsSendRunnable=this::sendMessagesViews;
    private boolean isViewsScheduled=false;
    private boolean isChatShown=false;
    //От onStart до onStop: чат виден, уведомление о его сообщении не нужно. Читается из потоков WS и push
    private volatile boolean isChatVisible=false;
    //Позиция прочитанного по увиденному (локально, до ответа сервера)
    private long viewedPosition=0;
    //Позиция прочитанного при открытии: чужие сообщения после неё ниже экрана - счётчик на «вниз» (комментарии - -1, без счётчика)
    private volatile long openReadPosition=-1;
    private TextView scrollToBottomCount;
    //Владелец или permissions≠0: «Кто смотрел» и у чужих сообщений
    private boolean isChatAdmin=false;

    //Emoji / Pixel
    private Button emojisSelectBtn, pixelsSelectBtn;
    private GridView emojiGrid, pixelGrid;
    private final Set<Long> pendingReactionMessages=ConcurrentHashMap.newKeySet();
    private final Set<Long> pendingPinnedMessages=ConcurrentHashMap.newKeySet();

    //Polls
    private LinearLayout pollMenu,pollMenuVariants;
    private Button pollAddBtn,pollRemoveBtn;
    private boolean isPollMenuVisible=false;
    private int pollVariants=2;

    private final ActivityResultLauncher<String> selectMultipleFilesLauncher = registerForActivityResult(
            new ActivityResultContracts.GetMultipleContents(),
            uris -> {
                if (uris != null && !uris.isEmpty()) {
                    for (Uri uri : uris) {
                        processSelectedFile(uri);
                    }
                }
            }
    );

    //Просмотр фото возвращает, что сделать с сообщением
    private final ActivityResultLauncher<Intent> imageViewerLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
        Intent data=r.getData();
        if(r.getResultCode()!=RESULT_OK||data==null||messageAdapter==null)return;
        onImageViewerAction(data.getIntExtra(ImageViewerActivity.EXTRA_ACTION,0),data.getLongExtra(ImageViewerActivity.EXTRA_MSG,-1));
    });

    //Pinned messages
    private ImageButton pinnedMsgBtn;
    private TextView pinnedMsgNickname, pinnedMsgText;
    private LinearLayout pinnedMsgDiv, pinnedMsg;
    private List<HCMessage> pinnedMsgs=new ArrayList<>();
    private int currentPinnedMsg=0;

    private final AtomicLong historyJumpRequestId = new AtomicLong();
    private final AtomicLong pinnedLoadRequestId = new AtomicLong();
    private Future<?> historyJumpFuture;
    private Future<?> historyLoadFuture;
    private Future<?> initialHistoryFuture;
    private Future<?> pinnedLoadFuture;
    private int countUploadFiles=0;
    private final Map<Integer,CompletableFuture<HCFile>> uploads=new HashMap<>(); // номер вложения → загрузка, только UI-поток
    private final HalChatGroupChats.HCFileUploadEvent fileUploadEvent=new HalChatGroupChats.HCFileUploadEvent() {
        @Override
        public void onUpload(HCFile file,int uid) {
            runOnUiThread(()->addFileToSend(file,uid));
        }

        @Override
        public void onProgress(HCFile file,int uid,long loaded,long total) {
            runOnUiThread(()->setProgressFile(uid,loaded,total));
        }
    };

    //Message search
    private static final long MESSAGE_SEARCH_JUMP_DELAY_MS=150;
    private final Handler messageSearchHandler=new Handler(Looper.getMainLooper());
    private final List<Long> messageSearchResults=new ArrayList<>();
    private final Map<Long,String> messageSearchIndex=new LinkedHashMap<>();
    private LinearLayout messageSearchPanel;
    private EditText messageSearchInput;
    private TextView messageSearchCounter;
    private ImageButton messageSearchPrevious,messageSearchNext,messageSearchClose;
    private Runnable pendingMessageSearch;
    private Future<?> messageSearchIndexFuture;
    private String normalizedMessageSearchQuery="";
    private boolean isMessageSearchIndexBuilding=false;
    private boolean isMessageSearchIndexReady=false;
    private int currentMessageSearchResult=-1;
    private final AtomicLong nextPendingMessageId=new AtomicLong(-1);
    private HalChatI chatInterfaceCallback;

    //Private chat user status
    private static final long USER_STATUS_REFRESH_INTERVAL_MS=15_000L;
    private final Handler userStatusHandler=new Handler(Looper.getMainLooper());
    private final Runnable userStatusUpdateRunnable=this::updatePrivateChatUserStatus;
    private TextView userStatusText;
    private volatile long privateChatUserId=-1;
    private volatile boolean userStatusUpdatesActive=false;

    //HCPlugins
    private HalChatPlugins plugins=null;
    private boolean isPluginDisabled=false;
    private String pluginDisabledIcon=null;
    private String pluginSoundMsg=null;
    private volatile String messageInputText="";
    private View ai_loading_view=null;
    private FrameLayout mainFrame=null;
    private AILoading aiLoading=null;

    //Запасной канал
    private View relayBanner;
    private final Runnable relayListener=()->runOnUiThread(this::updateRelayBanner);

    //Звонки
    private CallStrip callStrip;
    private ImageButton buttonCall;

    //Обучение ждёт, пока лента перестанет меняться
    private static final int TRAINING_DELAY=400;
    private boolean isTraining=false;
    private final Runnable trainingStart=this::startTraining;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        TextView nameChatText;
        ImageView iconChatView;
        ImageButton buttonBack,buttonMenu,buttonSearch;
        LinearLayout panelChat;
        ImageButton menuButton;

        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_chat);
        /*ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });*/
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime());

            // Если клавиатура отображается, добавляем её нижний отступ
            int bottomPadding = Math.max(systemBars.bottom, imeInsets.bottom);

            v.setPadding(systemBars.left, systemBars.top, systemBars.right, bottomPadding);
            return insets;
        });

        Toolbar toolbar=findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        Objects.requireNonNull(getSupportActionBar()).setDisplayShowTitleEnabled(false);
        relayBanner=RelayBanner.bind(this);

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        chatId=getIntent().getLongExtra("uid",-1);
        commentId=getIntent().getLongExtra("commentId",-1);
        spaceUid=getIntent().getLongExtra("spaceUid",0);
        if(savedInstanceState==null)linkVoiceId=getIntent().getStringExtra("voiceId");

        //Variables
        chat=hc.chatGroupChats.getChatInfo(chatId);
        if(chat==null) {
            //Чат удалён или пользователь вышел из него (например, открыт из старого уведомления)
            NotificationHelper.clearChatNotifications(this,chatId);
            Toast.makeText(this,"Чат больше недоступен",Toast.LENGTH_SHORT).show();
            HalShareShortcuts.removeChat(this,chatId);
            finish();
            return;
        }
        //Открытый чат поднимается в меню «Поделиться» других приложений
        HalShareShortcuts.reportChat(hc,chat);
        hc.joinChatOnOpen(chatId);
        hc.passwordSync.requestOnOpenChat(chatId);
        nameChatText=findViewById(R.id.toolbar_chat_name);
        userStatusText=findViewById(R.id.toolbar_user_status);
        iconChatView=findViewById(R.id.toolbar_chat_icon);
        buttonBack=findViewById(R.id.toolbar_back);
        buttonMenu=findViewById(R.id.toolbar_menu);
        buttonSearch=findViewById(R.id.toolbar_search);
        buttonCall=findViewById(R.id.toolbar_call);
        buttonCall.setOnClickListener((View v)->startPrivateCall());
        callStrip=new CallStrip(this,this::updateCallButton);
        updateCallButton();
        panelChat=findViewById(R.id.toolbar_panel_chat);
        sendButton=findViewById(R.id.send_button);
        menuButton=findViewById(R.id.menu_button);
        messageInput=findViewById(R.id.message_input);
        attachmentsSend=findViewById(R.id.attachmentsSend);
        recordingLayout = findViewById(R.id.recording_layout);
        timerText = findViewById(R.id.timer_text);
        pauseButton = findViewById(R.id.pause_button);
        deleteButton = findViewById(R.id.delete_button);
        sendRecordButton = findViewById(R.id.send_record_button);
        messageInputDiv=findViewById(R.id.message_input_div);
        mainFrame=findViewById(R.id.mainFrame);

        //Answer / Edit Message
        answerDiv=findViewById(R.id.answerDiv);
        answerDivNickname=findViewById(R.id.answerDivNickname);
        answerDivText=findViewById(R.id.answerDivText);
        closeAnswerDiv=findViewById(R.id.closeAnswerDiv);

        //Emoji / Pixels
        emojiMenu = findViewById(R.id.emoji_menu);
        emojisSelectBtn=findViewById(R.id.emojisSelectBtn);
        pixelsSelectBtn=findViewById(R.id.pixelsSelectBtn);
        emojiGrid=emojiMenu.findViewById(R.id.emoji_grid);
        pixelGrid=emojiMenu.findViewById(R.id.pixel_grid);
        setupEmojiMenu();

        //Polls
        pollMenu=findViewById(R.id.poll_menu);
        pollMenuVariants=findViewById(R.id.poll_menu_variants);
        pollAddBtn=findViewById(R.id.btn_poll_menu_add);
        pollRemoveBtn=findViewById(R.id.btn_poll_menu_remove);

        //Pinned messages
        pinnedMsgBtn=findViewById(R.id.pinnedMsgBtn);
        pinnedMsgNickname=findViewById(R.id.pinnedMsgNickname);
        pinnedMsgText=findViewById(R.id.pinnedMsgText);
        pinnedMsgDiv=findViewById(R.id.pinnedMsgDiv);
        pinnedMsg=findViewById(R.id.pinnedMsg);

        //Message search
        messageSearchPanel=findViewById(R.id.messageSearchPanel);
        messageSearchInput=findViewById(R.id.messageSearchInput);
        messageSearchCounter=findViewById(R.id.messageSearchCounter);
        messageSearchPrevious=findViewById(R.id.messageSearchPrevious);
        messageSearchNext=findViewById(R.id.messageSearchNext);
        messageSearchClose=findViewById(R.id.messageSearchClose);
        setupMessageSearch(buttonSearch);

        //Init
        messagesRecyclerView=findViewById(R.id.messages_recycler_view);
        scrollToBottomButton=findViewById(R.id.scrollToBottomButton);
        scrollToBottomCount=findViewById(R.id.scrollToBottomCount);
        messageInput=findViewById(R.id.message_input);
        isChatAdmin=hc.chatGroupChats.isChatAdmin(chatId);
        messageAdapter=new MessageAdapter(new ArrayList<>(),this,hc,chat.password);

        //reverse messages
        LinearLayoutManager layoutManager=new LinearLayoutManager(this);
        //layoutManager.setReverseLayout(true);
        //layoutManager.setStackFromEnd(true);
        messagesRecyclerView.setLayoutManager(layoutManager);
        messagesRecyclerView.setAdapter(messageAdapter);

        //HCPlugins (плагины работают с основным чатом)
        if(commentId==-1&&spaceUid==0)initPlugins();

        //ChatInterface
        chatInterfaceCallback=new HalChatI() {

            @Override
            public boolean onNewMessage(HCMessage data) {
                if(isOwnPlace(data)) {
                    runOnUiThread(() -> {
                        if(!isFinishing()&&!isDestroyed())ChatActivity.this.onNewMessage(data);
                    });
                    //Свёрнутый чат обновляется, но сообщения в нём не видно - нужно уведомление
                    return isChatVisible;
                }
                if(data.chatId==chatId&&data.commentMsg!=-1) {
                    runOnUiThread(()->{
                        if(!isFinishing()&&!isDestroyed()&&messageAdapter.getMessageById(data.commentMsg)!=null)hc.chatGroupChats.updateMessage(chatId,data.commentMsg);
                    });
                }
                //То же пространство (лента или комментарии рядом) - без уведомления, как раньше в основном чате
                return isChatVisible&&data.chatId==chatId&&data.fromSpace==spaceUid;
            }

            @Override
            public void onLoadMessage(HCMessage message) {
                if(isOwnPlace(message)) {
                    ChatActivity.this.onLoadMessage(message);
                }
            }

            @Override
            public void onDeleteMessage(long id) {
                runOnUiThread(()->ChatActivity.this.deleteMessageById(id));
            }

            @Override
            public void onEditMessage(HCMessage message) {
                if(isOwnPlace(message)) {
                    ChatActivity.this.updateMessage(message);
                }
            }

            @Override
            public void onReadMessage(long actionChatId,long msgId) {
                if(actionChatId==chatId) {
                    runOnUiThread(()->{
                        if(!isFinishing()&&!isDestroyed())messageAdapter.readMessage(msgId);
                    });
                }
            }

            @Override
            public void onPasswordAvailable(long passwordChatId) {
                if(passwordChatId==chatId) {
                    hc.joinChatOnOpen(chatId);
                    runOnUiThread(ChatActivity.this::decryptLoadedMessagesAfterPassword);
                }
            }

            @Override
            public void onDeleteChat(long deletedChatId) {
                if(deletedChatId!=chatId)return;
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    Toast.makeText(ChatActivity.this,"Чат больше недоступен",Toast.LENGTH_SHORT).show();
                    finish();
                });
            }

            @Override
            public void onChatChanged(long changedChatId) {
                if(changedChatId==chatId)runOnUiThread(ChatActivity.this::updateChatHeader);
            }

            @Override
            public void onPollChanged(long pollChatId,long msgId) {
                if(pollChatId!=chatId)return;
                runOnUiThread(()->{
                    if(!isFinishing()&&!isDestroyed())messageAdapter.updatePollResult(msgId);
                });
            }

            @Override
            public void onMessagesViews(long viewsChatId,Map<Long,Integer> views) {
                if(viewsChatId!=chatId)return;
                runOnUiThread(()->{
                    if(!isFinishing()&&!isDestroyed())messageAdapter.setMessagesViews(views);
                });
            }

            @Override
            public void onMessagesReactions(long reactionsChatId,List<HCMessage> messages) {
                if(reactionsChatId!=chatId)return;
                runOnUiThread(()->{
                    if(!isFinishing()&&!isDestroyed())messageAdapter.setMessagesReactions(messages);
                });
            }
        };
        hc.setChatInterface(chatInterfaceCallback);

        //Раньше обучения: у него свой обработчик «назад», и он должен быть главнее
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                goBack();
            }
        });

        //Pinned messages
        pinnedMsgDiv.setVisibility(View.GONE);
        loadPinnedMessages();

        //Set name and icon chat
        nameChatText.setText(chat.name);
        setupPrivateChatUserStatus();
        setupSpaces();
        HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,chat.icon,iconChatView);
        findViewById(R.id.chatE2eePill).setVisibility(isTrainingPlace()?View.VISIBLE:View.GONE);

        //Set clickable buttons and panel
        buttonBack.setOnClickListener((View v)->goBack());
        buttonMenu.setOnClickListener((View v0)->ChatMenu.show(this,hc,chatId,buttonMenu,20,mode->chat.notifyMode=mode,this::checkHistory));

        panelChat.setOnClickListener((View v)->{
            Intent intent=new Intent(ChatActivity.this,UsersChatActivity.class);
            intent.putExtra("uid",chatId);
            startActivity(intent);
            overridePendingTransition(R.anim.slide_in_down,R.anim.stay);
        });

        messageInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {

            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                messageInputText=getInputText();
                if(!isPluginDisabled)updateSendIcon();
            }

            @Override
            public void afterTextChanged(Editable s) {

            }
        });

        //При повороте текст поля восстанавливает Android
        if(savedInstanceState==null)applyDraft();
        //check Share Data
        checkShareData();

        //Pixel / Emoji
        pixelsSelectBtn.setOnClickListener((v)->selectEmojiSection(true));
        emojisSelectBtn.setOnClickListener((v)->selectEmojiSection(false));

        // Добавляем обработчик нажатия на кнопку
        sendButton.setOnClickListener(this::sendMessage);

        menuButton.setOnClickListener(this::showPopupMenu);



        pinnedMsgBtn.setOnClickListener(this::goToPinnedMsg);
        pinnedMsg.setOnClickListener(this::goToPinnedMsg);
        scrollToBottomButton.setOnClickListener(v->goToLatestMessages());

        //Chat Sync: последние 100 с сервера - сразу, параллельно с чтением БД; на экран - после первой отрисовки
        syncPlace().whenComplete((count,error)->runOnUiThread(()->{
            if(!isInitialShown) {
                isSyncPending=true;
                return;
            }
            showSyncedMessages();
        }));
        long initialHistoryRequestId=historyJumpRequestId.get();
        //Сообщение из поиска: переход после первого показа, при повороте экрана не повторяется
        long openMsgId=savedInstanceState==null?getIntent().getLongExtra("msgId",-1):-1;
        initialHistoryFuture=TaskExecutorManager.getInstance().submitDecryptChatActivity("main:chatId:"+chat.chatUID,()->{
            long unreadFrom=getFirstUnreadMessageId();
            List<HCMessage> unreadPage=unreadFrom==-1?null:hc.chatGroupChats.getChatNextMessages(chatId,spaceUid,commentId,100,false,unreadFrom-1);
            HalChatHistory.Gap unreadGap=unreadFrom==-1?null:hc.chatHistory.getGapAbove(chatId,spaceUid,commentId,unreadFrom);
            //100 и больше непрочитанных (или выше них дыра) - с последних, как пользователь и ждёт; меньше - с первого непрочитанного
            long firstUnread=unreadPage!=null&&unreadPage.size()<100&&unreadGap==null?unreadFrom:-1;
            boolean hasMoreNew=false;
            //Только БД, без сети: страницы обрезаются по дырам истории, недостающее докачает прокрутка
            if(firstUnread==-1) {
                messageList=hc.chatGroupChats.getChatLastMessages(chatId,spaceUid,commentId,100,false);
                HalChatHistory.clipOlder(messageList,hc.chatHistory.getGapBelow(chatId,spaceUid,commentId,Long.MAX_VALUE));
            } else {
                //С первого непрочитанного: 50 выше, оно и всё ниже (меньше 100)
                messageList=hc.chatGroupChats.getChatLastMessages(chatId,spaceUid,commentId,50,false,firstUnread);
                HalChatHistory.clipOlder(messageList,hc.chatHistory.getGapBelow(chatId,spaceUid,commentId,firstUnread));
                messageList.addAll(unreadPage);
            }
            List<HCMessage> decryptedMessages=hc.chatGroupChats.decryptMessages(chatId,messageList);
            boolean hasMoreNewFinal=hasMoreNew;

            runOnUiThread(()->{
                if(isFinishing() || isDestroyed())return;
                if(initialHistoryRequestId!=historyJumpRequestId.get()) {
                    //Уже перешли к последним кнопкой «вниз» - показ из БД не нужен, а догруженное показать
                    onInitialShown();
                    return;
                }
                messageAdapter.clearMessages(decryptedMessages);
                refreshPageViews(decryptedMessages);
                hasMoreNewHistory=hasMoreNewFinal;
                messageAdapter.setUnreadDivider(firstUnread);
                updateSpaceEmpty();
                messagesRecyclerView.post(()->{
                    int unreadPosition=firstUnread==-1?-1:messageAdapter.getPositionById(firstUnread);
                    LinearLayoutManager lm=(LinearLayoutManager)messagesRecyclerView.getLayoutManager();
                    if(unreadPosition!=-1&&lm!=null)lm.scrollToPositionWithOffset(unreadPosition,0);
                    else messagesRecyclerView.scrollToPosition(messageAdapter.messageList.size()-1);
                    messagesRecyclerView.post(()->{
                        updateScrollToBottomButton();
                        onInitialShown();
                        if(openMsgId!=-1)goToMessage(openMsgId);
                    });
                });
            });

            return null;
        });

        hc.chatGroupChats.updateAllPollsChat(chatId).thenAccept(updated->
                runOnUiThread(messageAdapter::updatePollResults)
        );


        //History
        messagesRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                super.onScrolled(rv, dx, dy);
                updateScrollToBottomButton();
                if(isUserHistoryScroll) {
                    checkLoadMore(dy);
                }
            }

            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                super.onScrollStateChanged(recyclerView, newState);
                if(newState==RecyclerView.SCROLL_STATE_DRAGGING) {
                    isUserHistoryScroll=true;
                } else if(newState==SCROLL_STATE_IDLE && isUserHistoryScroll) {
                    checkLoadMore(0);
                    isUserHistoryScroll=false;
                }
            }
        });
        //Новое сообщение внизу появляется без прокрутки: просмотры проверяются и после каждой раскладки ленты
        messagesRecyclerView.getViewTreeObserver().addOnGlobalLayoutListener(this::collectMessagesViews);


        //Click Events
        pauseButton.setOnClickListener(v -> pauseRecording());
        deleteButton.setOnClickListener(v -> stopRecording(true));
        sendRecordButton.setOnClickListener(v -> stopRecording(false));

        closeAnswerDiv.setOnClickListener(v->{
            boolean isEdit=answerType==2;
            answerType=0;
            answerMsg=null;
            answerDiv.setVisibility(View.GONE);
            if(!isEdit)return;
            //Текст редактируемого сообщения не должен стать черновиком
            messageInput.setText("");
            applyDraft();
        });
        answerDiv.setOnClickListener(v->{
            if(answerType!=0&&answerMsg!=null) {
                goToMessage(answerMsg.msgId);
            }
        });

        pollRemoveBtn.setOnClickListener(this::removePollMenu);
        pollAddBtn.setOnClickListener(this::addPollMenu);
    }

    private void decryptLoadedMessagesAfterPassword() {
        if(messageAdapter==null||isFinishing()||isDestroyed())return;
        List<HCMessage> loadedMessages=new ArrayList<>(messageAdapter.messageList);
        HistoryAnchor anchor=captureHistoryAnchor();
        TaskExecutorManager.getInstance().submitDecryptChatActivity(
                "password:chatId:"+chatId,
                ()->{
                    List<HCMessage> decryptedMessages=hc.chatGroupChats.decryptMessages(chatId,loadedMessages);
                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        messageAdapter.clearMessages(decryptedMessages);
                        restoreHistoryAnchor(anchor);
                    });
                    return null;
                }
        );
    }

    private void setupMessageSearch(ImageButton buttonSearch) {
        updateMessageSearchControls();

        buttonSearch.setOnClickListener(v->openMessageSearch());
        messageSearchClose.setOnClickListener(v->closeMessageSearch());
        messageSearchPrevious.setOnClickListener(v->showPreviousMessageSearchResult());
        messageSearchNext.setOnClickListener(v->showNextMessageSearchResult());

        messageSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {
            }

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                if(isMessageSearchOpen()) {
                    updateMessageSearchQuery(s.toString());
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private boolean isMessageSearchOpen() {
        return messageSearchPanel.getVisibility()==View.VISIBLE;
    }

    private void openMessageSearch() {
        if(isMessageSearchOpen()) {
            messageSearchInput.requestFocus();
            return;
        }

        messageSearchPanel.setVisibility(View.VISIBLE);
        refreshVisibleMessageSearchIndex();
        startMessageSearchIndexIfNeeded();
        rebuildMessageSearchResults(false,true);
        messageSearchInput.requestFocus();
        messageSearchInput.post(()->{
            InputMethodManager inputMethodManager=
                    (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
            if(inputMethodManager!=null) {
                inputMethodManager.showSoftInput(messageSearchInput,InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void closeMessageSearch() {
        messageSearchHandler.removeCallbacksAndMessages(null);
        pendingMessageSearch=null;

        messageSearchPanel.setVisibility(View.GONE);
        messageSearchInput.setText("");
        normalizedMessageSearchQuery="";
        clearMessageSearchResults();

        InputMethodManager inputMethodManager=
                (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
        if(inputMethodManager!=null) {
            inputMethodManager.hideSoftInputFromWindow(messageSearchInput.getWindowToken(),0);
        }
        messageSearchInput.clearFocus();
    }

    private void updateMessageSearchQuery(String query) {
        messageSearchHandler.removeCallbacksAndMessages(null);
        pendingMessageSearch=null;
        normalizedMessageSearchQuery=MessageSearch.normalizeQuery(query);
        refreshVisibleMessageSearchIndex();
        rebuildMessageSearchResults(false,false);

        if(normalizedMessageSearchQuery.isEmpty() || messageSearchResults.isEmpty()) {
            pendingMessageSearch=null;
            return;
        }

        long selectedMessageId=messageSearchResults.get(currentMessageSearchResult);
        pendingMessageSearch=()->{
            pendingMessageSearch=null;
            if(isMessageSearchOpen()
                    && currentMessageSearchResult>=0
                    && messageSearchResults.contains(selectedMessageId)) {
                goToMessage(selectedMessageId);
            }
        };
        messageSearchHandler.postDelayed(
                pendingMessageSearch,
                MESSAGE_SEARCH_JUMP_DELAY_MS
        );
    }

    private void startMessageSearchIndexIfNeeded() {
        if(isMessageSearchIndexReady || isMessageSearchIndexBuilding) {
            return;
        }

        isMessageSearchIndexBuilding=true;
        updateMessageSearchControls();
        messageSearchIndexFuture=TaskExecutorManager.getInstance().submitDecrypt(
                "message_search_index:"+chatId+":"+commentId,
                ()->{
                    try {
                        hc.chatGroupChats.buildLocalMessageSearchIndex(
                                chatId,
                                spaceUid,
                                commentId,
                                batch->runOnUiThread(
                                        ()->applyMessageSearchIndexBatch(batch)
                                )
                        );
                        runOnUiThread(this::finishBuiltMessageSearchIndex);
                    } catch(Exception error) {
                        Log.e(TAG,"Unable to build message search index",error);
                        runOnUiThread(this::finishFailedMessageSearchIndex);
                    }
                    return null;
                }
        );
    }

    private void applyMessageSearchIndexBatch(Map<Long,String> batch) {
        if(isFinishing() || isDestroyed()) {
            return;
        }

        boolean hadResults=!messageSearchResults.isEmpty();

        messageSearchIndex.putAll(batch);
        refreshVisibleMessageSearchIndex();

        if(isMessageSearchOpen() && !normalizedMessageSearchQuery.isEmpty()) {
            MessageSearch.appendMatchingIds(messageSearchResults, batch, normalizedMessageSearchQuery);
            if(!hadResults && !messageSearchResults.isEmpty()) {
                currentMessageSearchResult=0;
            }
            updateMessageSearchControls();
            if(!hadResults && !messageSearchResults.isEmpty()) {
                goToMessage(messageSearchResults.get(currentMessageSearchResult));
            }
        }
    }

    private void finishBuiltMessageSearchIndex() {
        if(isFinishing() || isDestroyed()) {
            return;
        }
        isMessageSearchIndexBuilding=false;
        isMessageSearchIndexReady=true;
        messageSearchIndexFuture=null;
        updateMessageSearchControls();
    }

    private void finishFailedMessageSearchIndex() {
        if(isFinishing() || isDestroyed()) {
            return;
        }
        isMessageSearchIndexBuilding=false;
        isMessageSearchIndexReady=true;
        messageSearchIndexFuture=null;
        updateMessageSearchControls();
    }

    private void refreshVisibleMessageSearchIndex() {
        if(messageAdapter==null) {
            return;
        }
        for(HCMessage message:messageAdapter.messageList) {
            if(message==null || message.type==-1 || message.isDelete || !message.isDecrypted) {
                continue;
            }
            messageSearchIndex.put(message.msgId, MessageSearch.normalizeText(message.decryptedMessage));
        }
    }

    private void cacheMessageForSearch(HCMessage message) {
        if(message==null || message.type==-1 || message.isDelete || !message.isDecrypted) {
            return;
        }
        messageSearchIndex.put(message.msgId, MessageSearch.normalizeText(message.decryptedMessage));
        if(isMessageSearchOpen() && !normalizedMessageSearchQuery.isEmpty()) {
            rebuildMessageSearchResults(false,true);
        }
    }

    private void removeMessageFromSearchIndex(long msgId) {
        messageSearchIndex.remove(msgId);
        if(isMessageSearchOpen() && !normalizedMessageSearchQuery.isEmpty()) {
            rebuildMessageSearchResults(false,true);
        }
    }

    private void rebuildMessageSearchResults(boolean jumpToResult,boolean keepSelectedResult) {
        long selectedMessageId=keepSelectedResult ? getSelectedMessageSearchResultId() : -1;
        messageSearchResults.clear();

        if(!normalizedMessageSearchQuery.isEmpty()) {
            for(Map.Entry<Long,String> entry:messageSearchIndex.entrySet()) {
                if(MessageSearch.normalizedTextMatches(
                        entry.getValue(),
                        normalizedMessageSearchQuery
                )) {
                    messageSearchResults.add(entry.getKey());
                }
            }
            messageSearchResults.sort(Collections.reverseOrder());
        }

        currentMessageSearchResult=messageSearchResults.isEmpty() ? -1 : 0;
        if(selectedMessageId!=-1) {
            restoreSelectedMessageSearchResult(selectedMessageId);
        }
        updateMessageSearchControls();

        if(jumpToResult && currentMessageSearchResult!=-1) {
            goToMessage(messageSearchResults.get(currentMessageSearchResult));
        }
    }

    private long getSelectedMessageSearchResultId() {
        if(currentMessageSearchResult<0 || currentMessageSearchResult>=messageSearchResults.size()) {
            return -1;
        }
        return messageSearchResults.get(currentMessageSearchResult);
    }

    private void restoreSelectedMessageSearchResult(long msgId) {
        if(msgId==-1) {
            return;
        }
        int position=messageSearchResults.indexOf(msgId);
        if(position>=0) {
            currentMessageSearchResult=position;
        }
    }

    private void showPreviousMessageSearchResult() {
        if(currentMessageSearchResult<0 || currentMessageSearchResult>=messageSearchResults.size()-1) {
            return;
        }
        cancelPendingMessageSearchJump();
        currentMessageSearchResult++;
        updateMessageSearchControls();
        goToMessage(messageSearchResults.get(currentMessageSearchResult));
    }

    private void showNextMessageSearchResult() {
        if(currentMessageSearchResult<=0) {
            return;
        }
        cancelPendingMessageSearchJump();
        currentMessageSearchResult--;
        updateMessageSearchControls();
        goToMessage(messageSearchResults.get(currentMessageSearchResult));
    }

    private void cancelPendingMessageSearchJump() {
        if(pendingMessageSearch!=null) {
            messageSearchHandler.removeCallbacks(pendingMessageSearch);
            pendingMessageSearch=null;
        }
    }

    private void clearMessageSearchResults() {
        messageSearchResults.clear();
        currentMessageSearchResult=-1;
        updateMessageSearchControls();
    }

    private void updateMessageSearchControls() {
        boolean hasPrevious=currentMessageSearchResult>=0
                && currentMessageSearchResult<messageSearchResults.size()-1;
        boolean hasNext=currentMessageSearchResult>0;
        messageSearchPrevious.setEnabled(hasPrevious);
        messageSearchPrevious.setAlpha(hasPrevious?1f:0.35f);
        messageSearchNext.setEnabled(hasNext);
        messageSearchNext.setAlpha(hasNext?1f:0.35f);

        if(normalizedMessageSearchQuery.isEmpty()) {
            messageSearchCounter.setText(R.string.message_search_empty);
        } else if(currentMessageSearchResult==-1 && isMessageSearchIndexBuilding) {
            messageSearchCounter.setText(R.string.message_search_loading);
        } else if(currentMessageSearchResult==-1) {
            messageSearchCounter.setText(R.string.message_search_empty);
        } else {
            messageSearchCounter.setText(getString(
                    R.string.message_search_results,
                    currentMessageSearchResult+1,
                    messageSearchResults.size()
            ));
        }
    }

    private void checkLoadMore(int direction) {
        if (isLoadingHistory) return;

        LinearLayoutManager lm = (LinearLayoutManager) messagesRecyclerView.getLayoutManager();
        if (lm == null) {return;}

        int totalItemCount = lm.getItemCount();
        int firstVisible = lm.findFirstVisibleItemPosition();
        int lastVisible = lm.findLastVisibleItemPosition();
        if (direction<=0 && hasMoreOldHistory && firstVisible <= VISIBLE_THRESHOLD) {
            loadMoreMessages();
        } else if (direction>=0 && hasMoreNewHistory && (totalItemCount - lastVisible) <= VISIBLE_THRESHOLD) {
            loadNewMessages();
        }
    }

    private void loadMoreMessages() {
        Log.e(TAG,"Load more history");
        if(isLoadingHistory||!hasMoreOldHistory)return;
        isUserHistoryScroll=false;
        isLoadingHistory=true;
        long requestId=historyJumpRequestId.get();
        HistoryAnchor anchor=captureHistoryAnchor();
        HCMessage oldestMessage=messageAdapter.getOldestMessage();

        historyLoadFuture=TaskExecutorManager.getInstance().submitDecryptChatActivity("history:chatId:"+chat.chatUID,()-> {
            try {
                //Дыра ниже показанного - сначала докачать её (ждём здесь же, поток не UI)
                HalChatHistory.Gap gap=hc.chatHistory.prepareOlderPage(chat,spaceUid,commentId,oldestMessage==null?Long.MAX_VALUE:oldestMessage.msgId);
                List<HCMessage> messagesL=readOlderPage(oldestMessage);
                boolean hasMore;
                if(gap!=null) {
                    HalChatHistory.clipOlder(messagesL,gap);
                    hasMore=true;
                } else if(messagesL.size()>=100) {
                    hasMore=true;
                } else {
                    //В БД кончилось: старше с сервера
                    int loaded=loadOlderFromServer();
                    if(loaded>0)messagesL=readOlderPage(oldestMessage);
                    //-1 - нет сети: попробовать при следующей прокрутке
                    hasMore=loaded!=0;
                }
                List<HCMessage> decryptedMessages=hc.chatGroupChats.decryptMessages(chatId,messagesL);

                runOnUiThread(()->{
                    if(requestId!=historyJumpRequestId.get()) {
                        return;
                    }
                    hasMoreOldHistory=hasMore;
                    messageAdapter.addMessagesBatch(decryptedMessages);
                    refreshPageViews(decryptedMessages);
                    restoreHistoryAnchor(anchor);
                    updateScrollToBottomButton();
                    finishHistoryLoad(requestId);
                });
            } catch (Exception error) {
                Log.e(TAG,"Unable to load old history",error);
                runOnUiThread(()->finishHistoryLoad(requestId));
            }
            return null;
        });
    }

    //100 сообщений места из БД старше oldest (null - последние)
    private List<HCMessage> readOlderPage(HCMessage oldest) {
        return oldest==null
                ? hc.chatGroupChats.getChatLastMessages(chatId,spaceUid,commentId,100,false)
                : hc.chatGroupChats.getChatLastMessages(chatId,spaceUid,commentId,100,false,oldest.msgId);
    }

    /**
     * Старше первого сохранённого с сервера (в БД кончилось). Ждёт ответ - вызывать не из UI-потока
     *
     * @return Сколько получено (0 - начало истории), -1 - ошибка
     */
    private int loadOlderFromServer() throws Exception {
        if(spaceUid!=0&&commentId==-1)return hc.chatSpaces.loadMessages(chatId,spaceUid,false).get();
        if(commentId==-1&&hc.chatGroupChats.isChatHistoryEnd(chatId))return 0;
        return hc.chatHistory.loadOlder(chat,spaceUid,commentId).get();
    }

    private void loadNewMessages() {
        Log.e(TAG,"Load new history");
        if(isLoadingHistory||!hasMoreNewHistory)return;
        isUserHistoryScroll=false;
        isLoadingHistory=true;
        long requestId=historyJumpRequestId.get();
        HistoryAnchor anchor=captureHistoryAnchor();
        HCMessage newestMessage=messageAdapter.getNewestMessage();

        historyLoadFuture=TaskExecutorManager.getInstance().submitDecryptChatActivity("historyNew:chatId:"+chat.chatUID,()-> {
            try {
                long after=newestMessage==null?0:newestMessage.msgId;
                //Дыра выше показанного - докачать её снизу (ждём здесь же)
                HalChatHistory.Gap gap=hc.chatHistory.prepareNewerPage(chat,spaceUid,commentId,after);
                List<HCMessage> messagesL=hc.chatGroupChats.getChatNextMessages(chatId,spaceUid,commentId,100,false,after);
                boolean hasMore=messagesL.size()>=100||gap!=null;
                HalChatHistory.clipNewer(messagesL,gap);
                List<HCMessage> decryptedMessages=hc.chatGroupChats.decryptMessages(chatId,messagesL);

                runOnUiThread(()->{
                    if(requestId!=historyJumpRequestId.get()) {
                        return;
                    }
                    hasMoreNewHistory=hasMore;
                    messageAdapter.addMessagesBatch(decryptedMessages);
                    refreshPageViews(decryptedMessages);
                    restoreHistoryAnchor(anchor);
                    updateScrollToBottomButton();
                    finishHistoryLoad(requestId);
                });
            } catch (Exception error) {
                Log.e(TAG,"Unable to load new history",error);
                runOnUiThread(()->finishHistoryLoad(requestId));
            }
            return null;
        });
    }

    private HistoryAnchor captureHistoryAnchor() {
        LinearLayoutManager layoutManager=(LinearLayoutManager)messagesRecyclerView.getLayoutManager();
        if(layoutManager==null) {
            return null;
        }
        int position=layoutManager.findFirstVisibleItemPosition();
        if(position<0 || position>=messageAdapter.messageList.size()) {
            return null;
        }
        View view=layoutManager.findViewByPosition(position);
        int offset=view==null?0:view.getTop()-messagesRecyclerView.getPaddingTop();
        return new HistoryAnchor(messageAdapter.messageList.get(position).msgId,offset);
    }

    private void restoreHistoryAnchor(HistoryAnchor anchor) {
        if(anchor==null) {
            return;
        }
        LinearLayoutManager layoutManager=(LinearLayoutManager)messagesRecyclerView.getLayoutManager();
        int position=messageAdapter.getPositionById(anchor.msgId);
        if(layoutManager!=null && position!=-1) {
            layoutManager.scrollToPositionWithOffset(position,anchor.offset);
        }
    }

    private void finishHistoryLoad(long requestId) {
        if(requestId==historyJumpRequestId.get()) {
            isLoadingHistory=false;
            historyLoadFuture=null;
        }
    }

    private void updateScrollToBottomButton() {
        LinearLayoutManager layoutManager=(LinearLayoutManager)messagesRecyclerView.getLayoutManager();
        if(layoutManager==null) {
            scrollToBottomButton.setVisibility(View.GONE);
            scrollToBottomCount.setVisibility(View.GONE);
            return;
        }

        int lastVisible=layoutManager.findLastVisibleItemPosition();
        int messagesBelow=lastVisible==RecyclerView.NO_POSITION
                ? 0
                : messageAdapter.getItemCount()-1-lastVisible;
        boolean shouldShow=hasMoreNewHistory || messagesBelow>BOTTOM_BUTTON_THRESHOLD;
        scrollToBottomButton.setVisibility(shouldShow?View.VISIBLE:View.GONE);
        collectMessagesViews();
        updateScrollToBottomCount(shouldShow?lastVisible:RecyclerView.NO_POSITION);
        // Только своя прокрутка: переход к закреплённому внизу чата не должен сразу сбрасывать переключение
        if(lastVisible!=RecyclerView.NO_POSITION&&messagesBelow==0&&isUserHistoryScroll)resetPinnedMsg();
    }

    /**
     * Счётчик на «вниз»: чужие непрочитанные (после позиции при открытии, ещё не увиденные) ниже экрана.
     * Только с кнопкой, 0 - скрыт, больше 99 - «99+», чат без звука - серый
     *
     * @param lastVisible Последняя видимая позиция, NO_POSITION - кнопка скрыта
     * @return void
     */
    private void updateScrollToBottomCount(int lastVisible) {
        int count=0;
        if(lastVisible!=RecyclerView.NO_POSITION&&openReadPosition>=0) {
            for(int i=lastVisible+1;i<messageAdapter.messageList.size();i++) {
                HCMessage msg=messageAdapter.messageList.get(i);
                if(msg.msgId>openReadPosition&&msg.msgId>viewedPosition&&isViewable(msg)&&!viewSent.contains(msg.msgId))count++;
            }
        }
        scrollToBottomCount.setVisibility(count>0?View.VISIBLE:View.GONE);
        scrollToBottomButton.setContentDescription(count>0?getString(R.string.views_to_bottom,count):getString(R.string.down));
        if(count==0)return;
        scrollToBottomCount.setText(count>99?"99+":String.valueOf(count));
        scrollToBottomCount.setBackgroundResource(chat.notifyMode>0?R.drawable.hal_counter_mute:R.drawable.hal_counter);
    }

    /**
     * Свежие числа просмотров для показанной из БД страницы: по запросу на каждые 100 сообщений (страницы до 150 - не больше двух)
     *
     * @param page Сообщения страницы
     * @return void
     */
    private void refreshPageViews(List<HCMessage> page) {
        List<Long> ids=new ArrayList<>();
        for(HCMessage m:page)if(m.msgId>0)ids.add(m.msgId);
        ids.sort(Collections.reverseOrder());
        for(int i=0;i<ids.size();i+=100)hc.chatGroupChats.refreshPageViews(chatId,spaceUid,commentId,ids.get(i));
    }

    /**
     * Нажали на число просмотров: «Кто смотрел» (только своё сообщение или я админ, остальное отсечёт сервер ошибкой 5)
     *
     * @param msg Сообщение
     * @return void
     */
    protected void openMessageViews(HCMessage msg) {
        if(msg.views<=0||!(msg.isFrom||isChatAdmin))return;
        MessageViewsSheet.show(this,hc,chatId,msg.msgId,msg.views);
    }

    protected boolean isChatAdmin() {
        return isChatAdmin;
    }

    /**
     * Строка закреплённого снова показывает самое новое («1 из N»), а не то, к которому переходили нажатиями.
     * Вызывается, когда сам долистал до низа или нажал кнопку «вниз»
     *
     * @return void
     */
    private void resetPinnedMsg() {
        if(currentPinnedMsg==0)return;
        currentPinnedMsg=0;
        displayPinnedMsg();
    }

    //Views

    /**
     * Первое непрочитанное этой ленты в БД. Комментарии и ещё ни разу не читанное (позиция 0) открываются снизу, как на вебе.
     * Запоминает позицию при открытии для счётчика на «вниз». Не UI-поток
     *
     * @return UID сообщения, -1 - открыть снизу
     */
    private long getFirstUnreadMessageId() {
        if(commentId!=-1)return -1;
        long position;
        if(spaceUid==0) {
            HCChat c=hc.chatGroupChats.getChatInfo(chatId);
            position=c==null?0:c.lastSeen;
        } else {
            HCSpace s=hc.chatSpaces.getSpace(chatId,spaceUid);
            position=s==null?0:s.lastReaded;
        }
        openReadPosition=position;
        if(position<=0)return -1;
        return hc.chatGroupChats.getFirstUnreadMessageId(chatId,spaceUid,position);
    }

    /**
     * Чужие сообщения, которые сейчас на экране, ставит в очередь viewMessages. Пока чат не показан (свёрнут, экран выключен) - не считает
     *
     * @return void
     */
    private void collectMessagesViews() {
        if(!isChatShown)return;
        LinearLayoutManager lm=(LinearLayoutManager)messagesRecyclerView.getLayoutManager();
        if(lm==null)return;
        int first=lm.findFirstVisibleItemPosition();
        int last=lm.findLastVisibleItemPosition();
        if(first==RecyclerView.NO_POSITION)return;
        int top=messagesRecyclerView.getPaddingTop();
        int bottom=messagesRecyclerView.getHeight()-messagesRecyclerView.getPaddingBottom();
        for(int i=first;i<=last&&i<messageAdapter.messageList.size();i++) {
            HCMessage msg=messageAdapter.messageList.get(i);
            if(!isViewable(msg)||viewSent.contains(msg.msgId))continue;
            View item=lm.findViewByPosition(i);
            if(item==null||item.getHeight()==0)continue;
            int visible=Math.min(item.getBottom(),bottom)-Math.max(item.getTop(),top);
            //Длинное сообщение выше экрана не наберёт 60 % своей высоты, поэтому считаем и по занятой высоте ленты
            if(visible<item.getHeight()*VIEWS_SHOWN_PART&&visible<(bottom-top)*VIEWS_SHOWN_PART)continue;
            viewSent.add(msg.msgId);
            viewQueue.add(msg.msgId);
            if(msg.commentMsg==-1)viewedPosition=Math.max(viewedPosition,msg.msgId);
        }
        scheduleViewsSend();
    }

    /**
     * Сообщение засчитывается в просмотры: с сервера, чужое, не пост, к которому открыты комментарии
     *
     * @param msg Сообщение в ленте
     * @return true - можно отправлять в viewMessages
     */
    private boolean isViewable(HCMessage msg) {
        return msg.msgId>0&&msg.type!=-1&&msg.fromId!=hc.idUser&&msg.msgId!=commentId;
    }

    private void scheduleViewsSend() {
        if(isViewsScheduled||viewQueue.isEmpty()||!isChatShown)return;
        isViewsScheduled=true;
        viewsHandler.postDelayed(viewsSendRunnable,VIEWS_SEND_DELAY_MS);
    }

    /**
     * Отправляет до 100 увиденных сообщений и сразу поднимает локальную позицию прочитанного (счётчик в списке чатов без сети).
     * При обрыве сети каждое сообщение один раз возвращается в очередь
     *
     * @return void
     */
    private void sendMessagesViews() {
        isViewsScheduled=false;
        if(viewedPosition>0) {
            if(spaceUid==0)hc.chatGroupChats.setLastSeen(chatId,viewedPosition);
            else hc.chatSpaces.setLastReaded(chatId,spaceUid,viewedPosition);
        }
        if(viewQueue.isEmpty())return;
        List<Long> ids=new ArrayList<>();
        Iterator<Long> it=viewQueue.iterator();
        while(it.hasNext()&&ids.size()<VIEWS_BATCH) {
            ids.add(it.next());
            it.remove();
        }
        hc.chatGroupChats.viewMessages(chatId,ids).exceptionally(error->{
            Log.e(TAG,"viewMessages",error);
            runOnUiThread(()->{
                for(long id:ids)if(viewRetried.add(id))viewQueue.add(id);
                scheduleViewsSend();
            });
            return false;
        });
        scheduleViewsSend();
    }

    /**
     * Чат скрыт: уже увиденное уходит сразу, не дожидаясь таймера
     *
     * @return void
     */
    private void flushMessagesViews() {
        viewsHandler.removeCallbacks(viewsSendRunnable);
        isViewsScheduled=false;
        do {
            sendMessagesViews();
        } while(!viewQueue.isEmpty());
    }

    private void goToLatestMessages() {
        isUserHistoryScroll=false;
        scrollToBottomButton.setVisibility(View.GONE);
        scrollToBottomCount.setVisibility(View.GONE);
        resetPinnedMsg();

        if(!hasMoreNewHistory) {
            int lastPosition=messageAdapter.getItemCount()-1;
            if(lastPosition>=0) {
                messagesRecyclerView.scrollToPosition(lastPosition);
                messagesRecyclerView.post(this::updateScrollToBottomButton);
            }
            return;
        }

        long requestId=historyJumpRequestId.incrementAndGet();
        if(historyJumpFuture!=null)historyJumpFuture.cancel(true);
        if(historyLoadFuture!=null)historyLoadFuture.cancel(true);
        if(initialHistoryFuture!=null)initialHistoryFuture.cancel(true);
        isLoadingHistory=true;

        historyJumpFuture=TaskExecutorManager.getInstance().submitDecryptChatActivity(
                "history_latest:"+chatId+":"+commentId,
                ()->{
                    try {
                        List<HCMessage> latest=hc.chatGroupChats.getChatLastMessages(
                                chatId,spaceUid,commentId,100,false
                        );
                        HalChatHistory.Gap gap=hc.chatHistory.getGapBelow(chatId,spaceUid,commentId,Long.MAX_VALUE);
                        HalChatHistory.clipOlder(latest,gap);
                        List<HCMessage> decrypted=hc.chatGroupChats.decryptMessages(chatId,latest);
                        //Пространство и комментарии: старше догружает loadMoreMessages с сервера
                        boolean hasMoreOld=latest.size()>=100
                                || gap!=null
                                || spaceUid!=0
                                || commentId!=-1
                                || !hc.chatGroupChats.isChatHistoryEnd(chatId);

                        runOnUiThread(()->{
                            if(requestId!=historyJumpRequestId.get()) {
                                return;
                            }
                            messageAdapter.clearMessages(decrypted);
                            refreshPageViews(decrypted);
                            hasMoreOldHistory=hasMoreOld;
                            hasMoreNewHistory=false;
                            messagesRecyclerView.post(()->{
                                if(requestId!=historyJumpRequestId.get()) {
                                    return;
                                }
                                messagesRecyclerView.scrollToPosition(messageAdapter.getItemCount()-1);
                                isLoadingHistory=false;
                                historyJumpFuture=null;
                                messagesRecyclerView.post(this::updateScrollToBottomButton);
                            });
                        });
                    } catch(Exception error) {
                        Log.e(TAG,"Unable to return to latest messages",error);
                        runOnUiThread(()->{
                            if(requestId==historyJumpRequestId.get()) {
                                isLoadingHistory=false;
                                historyJumpFuture=null;
                                updateScrollToBottomButton();
                            }
                        });
                    }
                    return null;
                }
        );
    }

    private static class HistoryAnchor {
        final long msgId;
        final int offset;

        HistoryAnchor(long msgId,int offset) {
            this.msgId=msgId;
            this.offset=offset;
        }
    }

    private String getInputText() {
        Spannable spannable = messageInput.getText();

        SpannableStringBuilder result = new SpannableStringBuilder(spannable);
        ImageSpan[] spans = spannable.getSpans(0, spannable.length(), ImageSpan.class);

        for (ImageSpan span : spans) {
            int start = spannable.getSpanStart(span);
            int end = spannable.getSpanEnd(span);

            String emojiTag = spannable.subSequence(start, end).toString();
            result.replace(start, end, emojiTag);
        }

        return result.toString();
    }

    //HCPlugins
    private void initPlugins() {
        boolean isStartChat=!hc.chatGroupChats.hasMessagesChat(chatId);

        Log.e(TAG,"IS START CHAT: "+isStartChat);
        plugins=HalChatPlugins.open(chatId, new HalChatPlugins.HalChatPluginsInterface() {
            @Override
            public void showMessage(String text) {
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    new AlertDialog.Builder(ChatActivity.this)
                            .setMessage(text)
                            .setPositiveButton(R.string.hdw_yes,null)
                            .show();
                });
            }

            @Override
            public void setPluginDisabledIcon(String iconUrl) {
                runOnUiThread(()->{
                    pluginDisabledIcon=iconUrl;
                    if(isPluginDisabled)updateSendIcon();
                });
            }

            @Override
            public void disableUserSend() {
                runOnUiThread(()->{
                    isPluginDisabled=true;
                    updateSendIcon();
                });
            }

            @Override
            public void enableUserSend() {
                runOnUiThread(()->{
                    isPluginDisabled=false;
                    updateSendIcon();
                });
            }

            @Override
            public void setMessageInput(String text) {
                runOnUiThread(()->ChatActivity.this.setMessageInput(text));
            }

            @Override
            public String getMessageInput() {
                return messageInputText;
            }

            @Override
            public void sendMessagePlugin(String text, List<String> attachments, String pluginData, String soundMsg) {
                runOnUiThread(()->ChatActivity.this.sendMessagePlugin(text,attachments,pluginData,soundMsg));
            }

            @Override
            public void editMessagePlugin(long msgId, String text) {
                ChatActivity.this.editMessagePlugin(msgId,text);
            }

            @Override
            public void editLocalMessagePlugin(long msgId, String text) {
                runOnUiThread(()->{
                    HCMessage message=messageAdapter.getMessageById(msgId);
                    if(message==null)return;
                    message.setDecryptedMessage(text);
                    messageAdapter.editMessage(message);
                });
            }

            @Override
            public void onGenerateDone() {
                runOnUiThread(()->{
                    if(!isFinishing()&&!isDestroyed())playPluginSound();
                });
            }

            @Override
            public void stopLoadScreen() {
                runOnUiThread(()->{
                    if(aiLoading!=null) {
                        aiLoading.stop();
                    }
                });
            }

            @Override
            public void createLoadScreen(JSONObject options) {
                runOnUiThread(()->{
                    if(aiLoading!=null) {
                        aiLoading.create(options);
                    }
                });
            }

            @Override
            public void updateLoadScreen(JSONObject progress) {
                runOnUiThread(()->{
                    if(aiLoading!=null) {
                        aiLoading.update(progress);
                    }
                });
            }

            @Override
            public void askInviteUser(String nickname, Runnable onAllow) {
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    new AlertDialog.Builder(ChatActivity.this)
                            .setTitle("HalChatPlugins")
                            .setMessage("Плагин хочет пригласить пользователя ~"+nickname+" в чат, вы разрешаете?")
                            .setPositiveButton(R.string.hdw_yes,(dialog,which)->onAllow.run())
                            .setNegativeButton(R.string.hdw_no,null)
                            .show();
                });
            }
        },getApplicationContext(),chat.description,isStartChat);

        hc.chatGroupChats.getPluginsChat(chatId).thenAccept(pluginsList->{
            boolean isLoadAI=false;
            for(ChatPlugin chatPlugin:pluginsList) {
                if(chatPlugin.dataType==1)isLoadAI=true;
            }

            if(isLoadAI) {
                runOnUiThread(()->{
                    ai_loading_view=getLayoutInflater().inflate(
                            R.layout.ai_loading_view,
                            mainFrame,
                            false
                    );

                    ai_loading_view.setClickable(true);

                    mainFrame.addView(ai_loading_view,new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                    ));

                    aiLoading=new AILoading(ai_loading_view);
                });
            }

            List<CompletableFuture<Void>> loads=new ArrayList<>();

            for(int i=0;i<pluginsList.size();i++) {
                ChatPlugin chatPlugin=pluginsList.get(i);
                switch (chatPlugin.dataType) {
                    case 1:
                        try {
                            JSONObject dataPlugin = new JSONObject();

                            PersonAI personAI = (PersonAI) chatPlugin.data;
                            dataPlugin.put("uid", personAI.personId);
                            dataPlugin.put("name",personAI.name);
                            dataPlugin.put("description",personAI.description);
                            dataPlugin.put("version",personAI.version);
                            dataPlugin.put("ai_model",personAI.ai_model);
                            dataPlugin.put("ai_loras",personAI.ai_loras);
                            dataPlugin.put("deviceConfig",personAI.deviceConfig);
                            dataPlugin.put("aiConfig",personAI.aiConfig);
                            dataPlugin.put("personConfig",personAI.personConfig);

                            AIModel aiModel=hc.chatGroupChats.getAIModel(personAI.ai_model);
                            if(aiModel==null) {
                                dataPlugin.put("ai_model_files",new ArrayList[]{});
                            } else {
                                dataPlugin.put("ai_model_files", aiModel.files);
                            }

                            JSONArray loras_files=new JSONArray();

                            for(int j=0;j<personAI.ai_loras.length();j++) {
                                JSONArray ai_lora=personAI.ai_loras.getJSONArray(j);
                                AILoRA loRA=hc.chatGroupChats.getAILoRA(ai_lora.getLong(0));
                                if(loRA==null)continue;
                                loras_files.put(loRA.file);
                            }

                            dataPlugin.put("ai_loras_files",loras_files);

                            loads.add(HalChatPlugins.loadPlugin(chatPlugin, dataPlugin));
                        } catch (JSONException e) {
                            Log.e(TAG,"JSON Error in plugins chat: ",e);
                        }
                        break;
                    default:
                        loads.add(HalChatPlugins.loadPlugin(chatPlugin));
                        break;
                }
            }

            CompletableFuture.allOf(loads.toArray(new CompletableFuture[0])).thenRun(()->
                    HalChatPlugins.runEvent("onStart",new ArrayList<>(),new HashMap<>())
            );
        });
    }

    private void setSendIcon(int res) {
        if(isPluginDisabled)return;
        sendButton.setImageResource(res);
    }

    private void updateSendIcon() {
        if(isPluginDisabled) {
            if(pluginDisabledIcon==null) {
                sendButton.setImageResource(R.drawable.ic_stop);
            } else {
                Glide.with(this).load(NetRoute.rewrite(pluginDisabledIcon)).placeholder(R.drawable.ic_stop).into(sendButton);
            }
            return;
        }

        Glide.with(this).clear(sendButton);
        boolean isSend=!messageInput.getText().toString().trim().isEmpty()||(hasAttachments()&&countUploadFiles==0);
        sendButton.setImageResource(isSend?R.drawable.ic_send:R.drawable.ic_microphone);
    }

    //Убранные вложения остаются в selectedFiles с disabled
    private boolean hasAttachments() {
        for(HCFile f:selectedFiles)if(!f.disabled)return true;
        return false;
    }

    private static List<String> attachmentsToList(JSONArray attachments) {
        List<String> out=new ArrayList<>();
        if(attachments==null)return out;
        for(int i=0;i<attachments.length();i++) {
            out.add(attachments.optString(i,""));
        }
        return out;
    }

    private void sendMessagePlugin(String text, List<String> attachments, String pluginData, String soundMsg) {
        if(isFinishing()||isDestroyed())return;
        if(!canSendToChat())return;
        long t=System.currentTimeMillis();

        String dataBot="";
        if(pluginData!=null&&!pluginData.equals("-1")) {
            try {
                dataBot=new JSONObject().put("plugins",new JSONObject(pluginData)).toString();
            } catch (JSONException e) {
                Log.e(TAG,"Error pluginData in sendMessagePlugin: ",e);
            }
        }

        HCMessage message=new HCMessage(-1,nextPendingMessageId.getAndDecrement(),chatId,hc.idUser,t/1000L,-1,commentId,spaceUid,text,new JSONArray(attachments==null?new ArrayList<>():attachments),"-1",dataBot,"-1",new byte[0],false,false,false,0,true,false,null,0,0,false,1,0);
        message.setDecryptedMessage(text);

        long pendingMessageId=message.msgId;
        messageAdapter.addMessageLoaded(message);
        messagesRecyclerView.scrollToPosition(messageAdapter.getItemCount()-1);

        if(soundMsg!=null&&soundMsg.length()==100)pluginSoundMsg=soundMsg;

        hc.chatGroupChats.sendMessage(message,new ArrayList<>()).thenAccept(res->{
            if(res==null)return;
            try {
                if(res.getInt("errorCode")==0) {
                    HCMessage nmsg=hc.chatGroupChats.jsonMsgToHCMSG(res.getJSONObject("message"));
                    nmsg=hc.chatGroupChats.deencryptMessage(nmsg,hc.chatGroupChats.getPasswordChat(nmsg.chatId));
                    hc.chatGroupChats.addMessageToChat(nmsg,true);
                    HCMessage finalNmsg=nmsg;

                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        messageAdapter.replacePendingMessage(pendingMessageId,finalNmsg);
                        messagesRecyclerView.scrollToPosition(messageAdapter.getItemCount()-1);
                    });

                    HalChatPlugins.runEvent("onLocalBotSendedMessage",Collections.singletonList(nmsg.msgId),new HashMap<>());
                } else {
                    Log.e(TAG,"Error to sendMessagePlugin: "+res);
                    runOnUiThread(()->messageAdapter.deleteMessage(pendingMessageId));
                }
            } catch (Exception e) {
                Log.e(TAG,"sendMessagePlugin",e);
            }
        });
    }

    private void playPluginSound() {
        if(pluginSoundMsg==null) {
            hc.playSound("resources/audio/receive_message.wav");
            return;
        }

        hc.hd.getFileById(pluginSoundMsg).thenAccept(file->{
            MediaPlayer player=MediaPlayer.create(this,Uri.fromFile(file));
            if(player==null)return;
            player.setOnCompletionListener(MediaPlayer::release);
            player.start();
        });
    }

    private void editMessagePlugin(long msgId, String text) {
        if(!canSendToChat())return;
        HCMessage message=hc.chatGroupChats.getMessageById(chatId,msgId);
        if(message==null)return;

        message=hc.chatGroupChats.decryptMessage(message,hc.chatGroupChats.getPasswordChat(chatId));
        message.setDecryptedMessage(text);
        HCMessage finalMessage=message;

        hc.chatGroupChats.sendEditMessage(message).thenAccept(res->{
            if(!res)return;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                HCMessage old=messageAdapter.getMessageById(msgId);
                if(old!=null)finalMessage.setFromIcon(old.icon);
                messageAdapter.editMessage(finalMessage);
            });
        });
    }

    private void runUserSendMessageEvent(HCMessage message, String text) {
        if(plugins==null)return;
        hc.hnUsers.getUserByUserId(message.fromId).thenAccept(fromUser->
                HalChatPlugins.runEvent("onUserSendMessage",Arrays.asList(message.msgId,message.type,message.time,text,
                        fromUser==null?"":fromUser.nickname,message.fromId,fromUser==null?"":fromUser.icon,chatId,attachmentsToList(message.attachments)),new HashMap<>())
        );
    }

    private void runUserAddMessageEvent(HCMessage message) {
        if(plugins==null||message.type==2||message.type==3)return;

        JSONObject pluginData=message.getPlugins();
        Map<String,Object> pluginTag=new HashMap<>();
        for(Iterator<String> it=pluginData.keys();it.hasNext();) {
            String key=it.next();
            pluginTag.put(key,pluginData.opt(key));
        }

        HCMessage answer=message.answerMsg==-1?null:hc.chatGroupChats.getMessageById(chatId,message.answerMsg);
        CompletableFuture<HNUser> answerUserFuture=answer==null?CompletableFuture.completedFuture(null):hc.hnUsers.getUserByUserId(answer.fromId);

        hc.hnUsers.getUserByUserId(message.fromId).thenCombine(answerUserFuture,(fromUser,answerUser)->{
            String nickname=fromUser==null?"":fromUser.nickname;
            String icon=fromUser==null?"":fromUser.icon;

            JSONObject localBot=pluginData.optJSONObject("LocalBotMsg");
            if(localBot!=null) {
                nickname=localBot.optString("nickname",nickname);
                icon=localBot.optString("icon",icon);
            }

            Object answerMsgNickname=false,answerMsgText=false;
            if(answer!=null) {
                answerMsgNickname=answerUser==null?"":answerUser.nickname;
                answerMsgText=hc.chatGroupChats.decryptMessage(answer,hc.chatGroupChats.getPasswordChat(chatId)).decryptedMessage;
            }

            HalChatPlugins.runEvent("onUserAddMessage",Arrays.asList(message.msgId,message.type,message.time,message.decryptedMessage,nickname,message.fromId,icon,chatId,
                    attachmentsToList(message.attachments),message.answerMsg==-1?false:message.answerMsg,answerMsgNickname,answerMsgText),pluginTag);
            return null;
        });
    }

    /**
     * Проверяет, что пароль чата известен: без него сообщение не зашифровать
     *
     * @return true, если отправлять можно, иначе показывает сообщение пользователю
     */
    private boolean canSendToChat() {
        if(hc.chatGroupChats.hasPasswordChat(chatId))return true;
        runOnUiThread(()->Toast.makeText(this,"Нет пароля чата, отправка невозможна",Toast.LENGTH_SHORT).show());
        return false;
    }

    private void sendMessageS(String recordMic) {
        if(!canSendToChat())return;
        long t=System.currentTimeMillis();
        long amsg=-1;

        if(answerType==1&&answerMsg!=null) {
            amsg=answerMsg.msgId;
        }

        HCMessage message=new HCMessage(-1,nextPendingMessageId.getAndDecrement(),chatId,hc.idUser,t/1000L,amsg,commentId,spaceUid,getInputText() ,new JSONArray(),"-1","-1",recordMic,new byte[0],false,false,false,0,true,false,null,0,0,false,1,0);

        JSONArray attachments=new JSONArray();

        for(HCFile hcf: selectedFiles) {
            if(!hcf.disabled&&!hcf.id.equals("-1")) {
                attachments.put(hcf.id);
            }
        }

        message.attachments=attachments;
        message.setDecryptedMessage(message.message);
        cancelUploads();
        selectedFiles.clear();
        attachmentsSend.removeAllViews();

        messageInput.setText("");
        answerDiv.setVisibility(View.GONE);

        if(answerType==2&&answerMsg!=null) {
            message.msgId=answerMsg.msgId;
            //message собран как новое (type 0, без реакций и просмотров): в ленту - только версия с сервера, иначе у поста пропадают комментарии
            hc.chatGroupChats.sendEditMessage(message).thenAccept(res->{
                if(res)hc.chatGroupChats.updateMessage(message.chatId,message.msgId);
            });
            answerType=0;
            answerMsg=null;
            applyDraft();
            return;
        }

        answerType=0;
        answerMsg=null;
        saveDraft();

        //Polls
        List<String> variants=new ArrayList<>();
        JSONArray variantsJSON=new JSONArray();
        if(isPollMenuVisible) {
            for (int i = 0; i < pollVariants; i++) {
                EditText editText = (EditText) pollMenuVariants.getChildAt(i);
                String text = editText.getText().toString();
                if (text.isEmpty()) {
                    //Вариант пустой, прерываем
                    Toast.makeText(this, "Удалите незаполненные варианты", Toast.LENGTH_SHORT).show();
                    return;
                }
                variants.add(text);
                variantsJSON.put(text);
            }

            message.type = 4;
            message.setPollVariants(variants);

            togglePollMenu();
        }

        long pendingMessageId=message.msgId;
        String text=message.decryptedMessage;
        messageAdapter.addMessageLoaded(message);
        updateSpaceEmpty();
        messagesRecyclerView.scrollToPosition(messageAdapter.getItemCount()-1);

        hc.chatGroupChats.sendMessage(message,variants).thenAccept(res->{
            if(res==null){
                return;
            }

            //Sound
            hc.playSound("resources/audio/send_message.wav");
            try {
                if (res.getInt("errorCode") == 0) {
                    Log.e(TAG, "Successful send message");
                    HCMessage nmsg=hc.chatGroupChats.jsonMsgToHCMSG(res.getJSONObject("message"));

                    nmsg=hc.chatGroupChats.deencryptMessage(nmsg,hc.chatGroupChats.getPasswordChat(nmsg.chatId));
                    if(nmsg.type==4)nmsg.setPollVariants(variants);
                    hc.chatGroupChats.addMessageToChat(nmsg,true);
                    HCMessage finalNmsg = nmsg;

                    if(nmsg.type==4&&nmsg.data!=null&&nmsg.data.has("variants")) {
                        nmsg.data.put("variants", variantsJSON);
                    }

                    runOnUiThread(() -> {
                        if(isFinishing()||isDestroyed())return;
                        messageAdapter.replacePendingMessage(pendingMessageId,finalNmsg);
                        messagesRecyclerView.scrollToPosition(messageAdapter.getItemCount()-1);
                    });
                    runUserSendMessageEvent(finalNmsg,text);
                    //addMessage.addMessage(msg);
                } else if(isSpaceRejected(res)) {
                    //Пространство удалили или оно стало голосовым: не отправлено, повтора нет
                    runOnUiThread(this::onSpaceRejected);
                } else {
                    Log.e(TAG,"Error to sendMessage: "+ res);
                }
            } catch (Exception e) {
                Log.e(TAG,"sendMessage",e);
            }
        }).exceptionally(thr->{
            Log.e(TAG,"sendMessageS Expect: ",thr);

            //Скорее всего не доступен сервер, значит запоминаем отправленное сообщение
            hc.chatGroupChats.addToSendMessage(message);
            return null;
        });
        /*hc.hd.getFileById(hc.hnUsers.getIconFromCursor(hc.hnUsers.getUserCursorByUserId(message.fromId))).thenAccept(file -> {
            message.setFromIcon(BitmapFactory.decodeFile(file.getAbsolutePath()));
        });*/

        //messageAdapter.addNewMessage(message);
    }

    private void sendMessage(View v) {
        if(isPluginDisabled) {
            HalChatPlugins.runEvent("onClickBtnPluginDisabled",new ArrayList<>(),new HashMap<>());
            return;
        }
        if(countUploadFiles>0) {
            Toast.makeText(this,R.string.file_upload_wait,Toast.LENGTH_SHORT).show();
            return;
        }

        emojiMenu.animate()
                .translationY(emojiMenu.getHeight())
                .alpha(0f)
                .setDuration(300)
                .withEndAction(() -> emojiMenu.setVisibility(View.GONE));
        isEmojiMenuVisible=false;
        if (!messageInput.getText().toString().trim().isEmpty()||hasAttachments()) {
            sendMessageS("-1");
        } else {
            if(!isRecording) {
                //После настроек запись сама не начинается: человек нажмёт ещё раз
                permissions.ask(Manifest.permission.RECORD_AUDIO,getString(R.string.perm_mic_voice_text),this::startRecording,null,null);
            }
        }
    }

    private void showPopupMenu(View anchorView) {
        View popupView = LayoutInflater.from(this).inflate(R.layout.menu_send_message, null);

        PopupWindow popupWindow = new PopupWindow(popupView,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                true);

        ImageButton btnAttachFile = popupView.findViewById(R.id.btn_attach_file);
        ImageButton btnSelectEmoji = popupView.findViewById(R.id.btn_select_emoji);
        ImageButton btnPoll=popupView.findViewById(R.id.btn_poll);

        btnAttachFile.setOnClickListener(v -> {
            selectFile();
            popupWindow.dismiss();
        });

        btnSelectEmoji.setOnClickListener(v -> {
            toggleEmojiMenu();
            popupWindow.dismiss();
        });

        btnPoll.setOnClickListener(v->{
            togglePollMenu();
            popupWindow.dismiss();
        });

        popupWindow.setElevation(10);
        popupWindow.showAsDropDown(anchorView, 0, -anchorView.getHeight() - 520);
    }

    protected void openComments(long msgId) {
        openedPostId=msgId;
        Intent intent=new Intent(ChatActivity.this,ChatActivity.class);
        intent.putExtra("uid",chatId);
        intent.putExtra("commentId",msgId);
        intent.putExtra("spaceUid",spaceUid);
        startActivity(intent);
        overridePendingTransition(R.anim.slide_in_down,R.anim.stay);
    }

    private void selectFile() {
        selectMultipleFilesLauncher.launch("*/*");
    }

    protected void addFileToSend(HCFile file,int uid) {
        //-1 - голосовое, отправляется сразу
        boolean isVoice=uid==-1;
        if(!isVoice&&uploads.remove(uid)==null)return; // вложение уже убрали

        if(file.disabled) {
            String error=file.error!=null?file.error:getString(file.isTooLarge?R.string.file_too_large:R.string.file_upload_failed);
            Toast.makeText(this,error,Toast.LENGTH_LONG).show();
            if(!isVoice)removeUploadFile(file,uid);
            return;
        }
        if(isVoice) {
            sendMessageS(file.id);
            return;
        }

        Log.e(TAG,"Add file to send");
        selectedFiles.set(uid,file);

        countUploadFiles--;

        if(countUploadFiles==0) {
            setSendIcon(R.drawable.ic_send);
        }

        View fileView=LayoutInflater.from(this).inflate(R.layout.file_item,attachmentsSend,false);
        TextView nameFile=fileView.findViewById(R.id.filename);
        nameFile.setText(file.name);
        ImageView iconFile=fileView.findViewById(R.id.fileicon);
        iconFile.setImageDrawable(AppCompatResources.getDrawable(this,file.icon));
        attachmentsSend.removeViewAt(uid);
        attachmentsSend.addView(fileView,uid);

        fileView.setOnClickListener(v->removeUploadFile(file,uid));
    }

    private void setMessageInput(String text) {
        if(text.isEmpty()) {
            messageInput.setText("");
            setSendIcon(R.drawable.ic_microphone);
            return;
        }
        messageInput.setText(text);
        setSendIcon(R.drawable.ic_send);
    }

    protected int addTempFile(HCFile file,long size) {
        selectedFiles.add(file);

        setSendIcon(R.drawable.ic_microphone);

        countUploadFiles++;
        View fileView=LayoutInflater.from(this).inflate(R.layout.file_item,attachmentsSend,false);
        TextView nameFile=fileView.findViewById(R.id.filename);
        nameFile.setText(file.name);
        //Касание отменяет загрузку
        ((ImageView)fileView.findViewById(R.id.fileActionIcon)).setImageResource(R.drawable.ic_close);
        fileView.findViewById(R.id.fileAction).setVisibility(View.VISIBLE);
        showUploadWait(fileView,size>0?Formatter.formatShortFileSize(this,size):"");
        attachmentsSend.addView(fileView);

        int uid=selectedFiles.size()-1;

        fileView.setOnClickListener(v->removeUploadFile(file,uid));
        return uid;
    }

    /**
     * Прерывает незаконченные загрузки: экран закрыт или список вложений очищается
     *
     * @return void
     */
    private void cancelUploads() {
        for(HCFile f:selectedFiles)if(f.id.equals("-1"))f.disabled=true;
        for(CompletableFuture<HCFile> upload:uploads.values())upload.cancel(false);
        uploads.clear();
        countUploadFiles=0;
    }

    private void removeUploadFile(HCFile file, int uid) {
        CompletableFuture<HCFile> upload=uploads.remove(uid);
        if(upload!=null)upload.cancel(false);
        attachmentsSend.getChildAt(uid).setVisibility(View.GONE);
        selectedFiles.get(uid).disabled=true;

        if(selectedFiles.get(uid).id.equals("-1")) {
            countUploadFiles--;
        }

        updateSendIcon();
    }

    protected void setProgressFile(int uid,long loaded,long total) {
        if(!uploads.containsKey(uid))return;
        View fileView=attachmentsSend.getChildAt(uid);
        if(loaded>=total) {
            showUploadWait(fileView,getString(R.string.file_checking));
            return;
        }
        CircularProgressIndicator progress=fileView.findViewById(R.id.fileProgress);
        MessageAttachments.showRing(progress,false);
        progress.setProgressCompat((int)(loaded*100/total),true);
        setUploadStatus(fileView,getString(R.string.file_progress,Formatter.formatShortFileSize(this,loaded),Formatter.formatShortFileSize(this,total)));
    }

    //Кольцо без процента: файл копируется, ждёт ссылку или проверяется сервером
    private void showUploadWait(View fileView,String status) {
        MessageAttachments.showRing(fileView.findViewById(R.id.fileProgress),true);
        setUploadStatus(fileView,status);
    }

    private void setUploadStatus(View fileView,String text) {
        TextView status=fileView.findViewById(R.id.fileStatus);
        status.setText(text);
        status.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
    }

    protected void showMessageContextMenu(HCMessage message,View anchorView) {
        LayoutInflater inflater = (LayoutInflater) getSystemService(LAYOUT_INFLATER_SERVICE);
        View menuView = inflater.inflate(R.layout.context_menu_message, null);

        PopupWindow popupWindow = new PopupWindow(menuView,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                true);

        TextView editMessage = menuView.findViewById(R.id.edit_message);
        TextView deleteMessage = menuView.findViewById(R.id.delete_message);
        TextView answerMessage=menuView.findViewById(R.id.answer_message);
        TextView copyMessage=menuView.findViewById(R.id.copy_message);
        TextView pinMessage=menuView.findViewById(R.id.pin_message);
        GridView reactionEmojiGrid=menuView.findViewById(R.id.reaction_emoji_grid);
        final String messageText=message.decryptedMessage==null?message.message:message.decryptedMessage;

        ReactionEmojiAdapter reactionEmojiAdapter=new ReactionEmojiAdapter(
                this,
                hc.EPSystem.getListEmoji(),
                emoji->{
                    popupWindow.dismiss();
                    setMessageReaction(message,emoji.emojiId);
                },
                hc
        );
        reactionEmojiGrid.setAdapter(reactionEmojiAdapter);

        editMessage.setOnClickListener(v -> {
            popupWindow.dismiss();
            editMessage(message);
        });

        deleteMessage.setOnClickListener(v -> {
            popupWindow.dismiss();
            deleteMessage(message);
        });

        answerMessage.setOnClickListener(v->{
            popupWindow.dismiss();
            answerMessage(message);
        });

        if(messageText==null||messageText.isEmpty()) {
            copyMessage.setVisibility(View.GONE);
        } else {
            copyMessage.setOnClickListener(v->{
                popupWindow.dismiss();
                HalChatFunctionsLib.setClipboard(this,"HalChat",messageText);
                Toast.makeText(this,R.string.message_copied,Toast.LENGTH_SHORT).show();
            });
        }

        TextView saveFiles=menuView.findViewById(R.id.save_files_message);
        if(message.attachments!=null&&message.attachments.length()>0) {
            saveFiles.setVisibility(View.VISIBLE);
            saveFiles.setOnClickListener(v->{
                popupWindow.dismiss();
                saveMessageFiles(message);
            });
        }

        pinMessage.setText(message.isPinned?R.string.unpin_message:R.string.pin_message);
        pinMessage.setOnClickListener(v->{
            popupWindow.dismiss();
            setMessagePinned(message);
        });

        Rect visibleFrame=new Rect();
        View decorView=getWindow().getDecorView();
        decorView.getWindowVisibleDisplayFrame(visibleFrame);
        menuView.measure(
                View.MeasureSpec.makeMeasureSpec(visibleFrame.width(),View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(visibleFrame.height(),View.MeasureSpec.AT_MOST)
        );

        int popupWidth=menuView.getMeasuredWidth();
        int popupHeight=menuView.getMeasuredHeight();
        int popupMargin=(int) (8*getResources().getDisplayMetrics().density);
        int[] anchorLocation=new int[2];
        anchorView.getLocationOnScreen(anchorLocation);

        int popupX=anchorLocation[0]+(anchorView.getWidth()-popupWidth)/2;
        popupX=Math.max(
                visibleFrame.left+popupMargin,
                Math.min(popupX,visibleFrame.right-popupWidth-popupMargin)
        );

        int popupY=anchorLocation[1]+anchorView.getHeight();
        if(popupY+popupHeight>visibleFrame.bottom-popupMargin) {
            popupY=anchorLocation[1]-popupHeight;
        }
        popupY=Math.max(
                visibleFrame.top+popupMargin,
                Math.min(popupY,visibleFrame.bottom-popupHeight-popupMargin)
        );

        popupWindow.setWidth(popupWidth);
        popupWindow.setHeight(popupHeight);
        popupWindow.showAtLocation(decorView,Gravity.TOP|Gravity.START,popupX,popupY);
    }

    protected void setMessageReaction(HCMessage message,long emojiId) {
        if(message==null || message.msgId<0 || !pendingReactionMessages.add(message.msgId)) {
            return;
        }

        HCMessage currentMessage=messageAdapter.getMessageById(message.msgId);
        if(currentMessage==null)currentMessage=message;
        final HCMessage reactionMessage=currentMessage;
        final List<MessageReaction> oldReactions=reactionMessage.reactions;
        final long oldSelectedReaction=reactionMessage.selectedReaction;

        reactionMessage.applyReaction(emojiId);
        messageAdapter.updateMessageReactions(reactionMessage.msgId);

        hc.chatGroupChats.setReaction(reactionMessage.chatId,reactionMessage.msgId,emojiId)
                .whenComplete((success,error)->{
                    pendingReactionMessages.remove(reactionMessage.msgId);
                    if(error!=null) {
                        Log.e(TAG,"Unable to set reaction",error);
                    }
                    if(error!=null || !Boolean.TRUE.equals(success)) {
                        runOnUiThread(()->{
                            if(messageAdapter.getMessageById(reactionMessage.msgId)==reactionMessage) {
                                reactionMessage.setReactions(oldReactions,oldSelectedReaction);
                                messageAdapter.updateMessageReactions(reactionMessage.msgId);
                            }
                            Toast.makeText(
                                    this,
                                    "Не удалось изменить реакцию",
                                    Toast.LENGTH_SHORT
                            ).show();
                        });
                    }
                });
    }

    private void setMessagePinned(HCMessage message) {
        if(message==null||message.msgId<0||!pendingPinnedMessages.add(message.msgId))return;

        HCMessage currentMessage=messageAdapter.getMessageById(message.msgId);
        if(currentMessage==null)currentMessage=message;
        final HCMessage pinnedMessage=currentMessage;
        final boolean oldPinned=pinnedMessage.isPinned;
        final boolean newPinned=!oldPinned;

        updatePinnedMessageLocal(pinnedMessage,newPinned);
        hc.chatGroupChats.pinMessage(pinnedMessage.chatId,pinnedMessage.msgId)
                .whenComplete((isPinned,error)->{
                    pendingPinnedMessages.remove(pinnedMessage.msgId);
                    runOnUiThread(()->{
                        if(error!=null) {
                            Log.e(TAG,"Unable to pin message",error);
                            if(messageAdapter.getMessageById(pinnedMessage.msgId)==pinnedMessage) {
                                updatePinnedMessageLocal(pinnedMessage,oldPinned);
                            } else {
                                loadPinnedMessages();
                            }
                            Toast.makeText(this,R.string.pin_message_failed,Toast.LENGTH_SHORT).show();
                        } else if(isPinned!=newPinned) {
                            updatePinnedMessageLocal(pinnedMessage,isPinned);
                        }
                    });
                });
    }

    private void updatePinnedMessageLocal(HCMessage message,boolean isPinned) {
        pinnedLoadRequestId.incrementAndGet();
        if(pinnedLoadFuture!=null) {
            pinnedLoadFuture.cancel(true);
            pinnedLoadFuture=null;
        }

        message.isPinned=isPinned;
        for(int i=pinnedMsgs.size()-1;i>=0;i--) {
            if(pinnedMsgs.get(i).msgId==message.msgId)pinnedMsgs.remove(i);
        }
        if(isPinned) {
            pinnedMsgs.add(message);
            pinnedMsgs.sort((first,second)->Long.compare(first.msgId,second.msgId));
        }

        currentPinnedMsg=0;
        if(pinnedMsgs.isEmpty()) {
            pinnedMsgDiv.setVisibility(View.GONE);
        } else {
            pinnedMsgDiv.setVisibility(View.VISIBLE);
            displayPinnedMsg();
        }
    }

    private void updateMessage(HCMessage message) {
        loadPinnedMessages();
        hc.hnUsers.getUserByUserId(message.fromId).thenAccept(hnUser -> {
            runOnUiThread(()-> {
                message.setFromIcon(iconOf(hnUser));
                messageAdapter.editMessage(message);
                cacheMessageForSearch(message);
            });
        });
    }

    /**
     * Аватарка пользователя. Пользователь может быть null: не загрузился (нет сети или сервер не ответил)
     *
     * @param user Пользователь или null
     * @return ID файла аватарки или null (MessageAdapter тогда показывает заглушку)
     */
    private static String iconOf(HNUser user) {
        return user==null?null:user.icon;
    }

    /**
     * Показывает панель ответа или редактирования над полем ввода. Автор загружается в фоне, поэтому панель
     * заполняется в UI-потоке. Без загруженного автора вместо ника показывается его ID
     *
     * @param message Сообщение, на которое отвечаем или которое редактируем
     * @param type 1 - ответ, 2 - редактирование
     * @return void
     */
    private void showAnswerDiv(HCMessage message,int type) {
        hc.hnUsers.getUserByUserId(message.fromId).thenAccept(user->runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            //Редактирование занимает поле ввода, недописанное вернёт applyDraft
            if(type==2)saveDraft();
            answerType=type;
            answerMsg=message;

            if(type==2)setMessageInput(message.decryptedMessage);

            answerDivNickname.setText(user==null?String.valueOf(message.fromId):user.nickname);
            answerDivText.setText(message.decryptedMessage);
            answerDiv.setVisibility(View.VISIBLE);
        }));
    }

    private void editMessage(HCMessage message) {
        showAnswerDiv(message,2);
    }

    private void deleteMessage(HCMessage message) {
        hc.chatGroupChats.sendDeleteMessage(message).thenAccept(f->{
            if(f) {
                runOnUiThread(()->{
                    messageAdapter.deleteMessage(message.msgId);
                    removeMessageFromSearchIndex(message.msgId);
                });
            }
        });
    }

    private void deleteMessageById(long id) {
        messageAdapter.deleteMessage(id);
        removeMessageFromSearchIndex(id);
    }


    private void answerMessage(HCMessage message) {
        showAnswerDiv(message,1);
    }

    /**
     * Открывает просмотр фото: экран вырастает из фото в пузыре
     *
     * @param message Сообщение с фото
     * @param fileId ID файла фото
     * @param from Фото в пузыре
     * @return void
     */
    protected void openImageViewer(HCMessage message,String fileId,View from) {
        Intent intent=new Intent(this,ImageViewerActivity.class);
        intent.putExtra(ImageViewerActivity.EXTRA_CHAT,chatId);
        intent.putExtra(ImageViewerActivity.EXTRA_SPACE,spaceUid);
        intent.putExtra(ImageViewerActivity.EXTRA_COMMENT,commentId);
        intent.putExtra(ImageViewerActivity.EXTRA_MSG,message.msgId);
        intent.putExtra(ImageViewerActivity.EXTRA_FILE,fileId);
        imageViewerLauncher.launch(intent,ActivityOptionsCompat.makeScaleUpAnimation(from,0,0,from.getWidth(),from.getHeight()));
    }

    //Фото могли долистать до сообщения, которого нет среди загруженных в ленту
    private void onImageViewerAction(int action,long msgId) {
        if(action==ImageViewerActivity.ACTION_GOTO) {
            goToMessage(msgId);
            return;
        }
        HCMessage shown=messageAdapter.getMessageById(msgId);
        if(shown!=null) {
            onImageViewerAction(action,shown);
            return;
        }
        TaskExecutorManager.getInstance().submitDecryptChatActivity("imageViewerAction:msgId:"+msgId,()->{
            HCMessage message=hc.chatGroupChats.getMessageById(chatId,msgId);
            if(message==null)return null;
            HCMessage decrypted=hc.chatGroupChats.decryptMessages(chatId,Collections.singletonList(message)).get(0);
            runOnUiThread(()->onImageViewerAction(action,decrypted));
            return null;
        });
    }

    private void onImageViewerAction(int action,HCMessage message) {
        if(action==ImageViewerActivity.ACTION_REPLY)answerMessage(message);
        else if(action==ImageViewerActivity.ACTION_DELETE)deleteMessage(message);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
    }

    /**
     * Открывает чат поверх списка чатов: экраны создания чата и ввода пароля над списком закрываются,
     * поэтому «Назад» из чата ведёт в список. Вызывать из UI-потока
     *
     * @param activity Экран, из которого открывается чат
     * @param chatId UID чата
     * @return void
     */
    protected static void openOverChatList(Activity activity,long chatId) {
        openOverChatList(activity,chatId,null);
    }

    /**
     * То же, и в чате сразу панель «Войти» в голосовое (ссылка /call/)
     *
     * @param activity Экран, из которого открывается чат
     * @param chatId UID чата
     * @param voiceId Текстовый id голосового, null - только чат
     * @return void
     */
    protected static void openOverChatList(Activity activity,long chatId,String voiceId) {
        Intent chatIntent=new Intent(activity,ChatActivity.class);
        chatIntent.putExtra("uid",chatId);
        chatIntent.putExtra("voiceId",voiceId);
        activity.startActivities(new Intent[]{MainActivity.getChatListIntent(activity),chatIntent});
    }

    /**
     * Плашка «Ограниченный интернет», пока работает запасной канал (NetRoute, режим RELAY). Вызывать из UI-потока
     *
     * @return void
     */
    private void updateRelayBanner() {
        RelayBanner.update(relayBanner);
    }

    /**
     * Через запасной канал файлы больше NetRoute.RELAY_MAX_UPLOAD не уходят: такой файл не загружаем и объясняем почему.
     * Вызывать из UI-потока
     *
     * @param file Файл для загрузки
     * @return true - загрузка запрещена, сообщение показано
     */
    private boolean isRelayUploadBlocked(File file) {
        if(!NetRoute.isUploadBlocked(file.length()))return false;
        Toast.makeText(this,R.string.relay_upload_blocked,Toast.LENGTH_LONG).show();
        return true;
    }

    /**
     * Копирует выбранный файл к себе в фоне и загружает его. Вызывать из UI-потока
     *
     * @param fileUri Файл из системного выбора или «Поделиться»
     * @return void
     */
    private void processSelectedFile(Uri fileUri) {
        String fileName=HalChatFunctionsLib.getFileNameFromUri(getContentResolver(),fileUri);
        if(fileName==null)fileName=fileUri.getPath(); // Резервное имя, если имя файла не удалось получить
        //Своя папка: два файла с одинаковым именем не затирают друг друга
        File dir=new File(hc.hd.directory,"upload"+System.nanoTime());
        File tempFile=new File(dir,new File(fileName).getName());
        HCFile tempHCFile=new HCFile("-1",R.drawable.unknown_file,tempFile.getName());
        int uidf=addTempFile(tempHCFile,HalChatFunctionsLib.getFileSizeFromUri(getContentResolver(),fileUri));

        TaskExecutorManager.getInstance().submitUpload("copyFile:"+dir.getName(),()->{
            boolean isCopied=false;
            dir.mkdirs();
            try(InputStream in=getContentResolver().openInputStream(fileUri);OutputStream out=new FileOutputStream(tempFile)) {
                byte[] buffer=new byte[65536];
                int bytesRead;
                while(!tempHCFile.disabled&&(bytesRead=in.read(buffer))!=-1)out.write(buffer,0,bytesRead);
                isCopied=true;
            } catch(Exception e) {
                Log.e(TAG,"processSelectedFile",e);
            }
            boolean isReady=isCopied;
            runOnUiThread(()->onFileCopied(tempFile,tempHCFile,uidf,isReady));
            return null;
        });
    }

    private void onFileCopied(File tempFile,HCFile tempHCFile,int uidf,boolean isReady) {
        //disabled - вложение убрали или экран закрыт, пока файл копировался
        if(tempHCFile.disabled||!isReady||isRelayUploadBlocked(tempFile)) {
            deleteTempFile(tempFile);
            if(tempHCFile.disabled)return;
            if(!isReady)Toast.makeText(this,R.string.file_upload_failed,Toast.LENGTH_SHORT).show();
            removeUploadFile(tempHCFile,uidf);
            return;
        }
        //Не все приложения сообщают размер до копирования
        setUploadStatus(attachmentsSend.getChildAt(uidf),Formatter.formatShortFileSize(this,tempFile.length()));
        startUpload(tempFile,uidf).whenComplete((file,error)->deleteTempFile(tempFile));
    }

    private void deleteTempFile(File tempFile) {
        tempFile.delete();
        tempFile.getParentFile().delete();
    }

    private CompletableFuture<HCFile> startUpload(File file,int uidf) {
        CompletableFuture<HCFile> upload=hc.chatGroupChats.uploadChatFile(file,HalChatFunctionsLib.getContentType(file),chatId,uidf,fileUploadEvent);
        uploads.put(uidf,upload);
        return upload;
    }

    private void showEmojiMenu() {
        View emojiView = emojiMenu;

        EmojiAdapter emojiAdapter = new EmojiAdapter(this, hc.EPSystem.getListEmoji(), this::addEmojiToInput,hc);
        emojiGrid.setAdapter(emojiAdapter);

        //Pixels

        PixelAdapter pixelAdapter=new PixelAdapter(this, hc.EPSystem.getListPixel(), this::sendPixel, hc);
        pixelGrid.setAdapter(pixelAdapter);
    }

    /**
     * Раздел панели «Эмодзи / Пиксели»: открытый раздел отмечен setSelected
     *
     * @param pixels true - пиксели, false - эмодзи
     * @return void
     */
    private void selectEmojiSection(boolean pixels) {
        emojiGrid.setVisibility(pixels?View.GONE:View.VISIBLE);
        pixelGrid.setVisibility(pixels?View.VISIBLE:View.GONE);
        emojisSelectBtn.setSelected(!pixels);
        pixelsSelectBtn.setSelected(pixels);
    }

    // Показ / Скрытие меню эмодзи
    private void toggleEmojiMenu() {
        if (isEmojiMenuVisible) {
            emojiMenu.animate()
                    .translationY(emojiMenu.getHeight())
                    .alpha(0f)
                    .setDuration(300)
                    .withEndAction(() -> emojiMenu.setVisibility(View.GONE));
        } else {
            selectEmojiSection(false);

            emojiMenu.setVisibility(View.VISIBLE);
            emojiMenu.setAlpha(0f);
            emojiMenu.animate()
                    .translationY(0)
                    .alpha(1f)
                    .setDuration(300);
        }
        isEmojiMenuVisible = !isEmojiMenuVisible;
    }

    // Настройка эмодзи в меню
    private void setupEmojiMenu() {
        /*GridView emojiGrid = findViewById(R.id.emoji_grid);

        List<Integer> emojiList = List.of(
                R.drawable.smile, R.drawable.grinning,
                R.drawable.rolling_on_the_floor_laughing, R.drawable.cringe);

        EmojiAdapter emojiAdapter = new EmojiAdapter(this, emojiList, this::addEmojiToInput);
        emojiGrid.setAdapter(emojiAdapter);*/
        showEmojiMenu();
    }

    private void sendPixel(Pixel pixel) {
        Log.e(TAG,"SEND PIXEL");
        emojiMenu.animate()
                .translationY(emojiMenu.getHeight())
                .alpha(0f)
                .setDuration(300)
                .withEndAction(() -> emojiMenu.setVisibility(View.GONE));

        long t=System.currentTimeMillis();

        HCMessage message=new HCMessage(-1,-1,chatId,hc.idUser,t/1000L,-1,commentId,spaceUid,"" ,new JSONArray(),"-1","-1","",new byte[0],false,false,false,0,true,false,null,0,pixel.pixelId,false,1,0);
        message.setDecryptedMessage("");

        hc.playSound("resources/audio/send_message.wav");

        hc.chatGroupChats.sendPixel(pixel,chatId,spaceUid,commentId).thenAccept(res->{
            if(res==null)return;
            try {
                if (res.getInt("errorCode") == 0) {
                    Log.e(TAG, "Successful send message");
                    JSONObject msg=res.getJSONObject("message");
                    message.msgId = msg.getLong("uid");
                    message.time = msg.getLong("time");
                    //Комментарий сервер кладёт в пространство поста
                    message.fromSpace=msg.optLong("fromSpace",spaceUid);
                    //1 - пост канала
                    message.type=msg.optInt("type",message.type);
                    message.isSended=true;
                    hc.chatGroupChats.addMessageToChat(message,true);
                    runOnUiThread(() -> {
                        messageAdapter.addMessageLoaded(message);
                        //messageAdapter.addNewMessage(message);
                        messagesRecyclerView.scrollToPosition(messageAdapter.messageList.size()-1);
                    });
                    //addMessage.addMessage(msg);
                } else if(isSpaceRejected(res)) {
                    runOnUiThread(this::onSpaceRejected);
                } else {
                    Log.e(TAG,"Error to sendMessage: "+ res);
                }
            } catch (Exception e) {
                Log.e(TAG,"sendMessage",e);
            }
        });
    }

    private void addEmojiToInput(Emoji emoji) {
        int size = (int) ((int) messageInput.getTextSize() * 1.5);  // Размер эмодзи пропорционально тексту

        Drawable placeholderDrawable = new ColorDrawable(Color.TRANSPARENT);
        placeholderDrawable.setBounds(0, 0, size, size);

        final ImageSpan placeholderSpan = new ImageSpan(placeholderDrawable, ImageSpan.ALIGN_BOTTOM);

        SpannableString spannableString = new SpannableString("[emoji-" + emoji.emojiId + "]");
        spannableString.setSpan(placeholderSpan, 0, spannableString.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

        int cursorPosition = Math.max(messageInput.getSelectionStart(), 0);
        messageInput.getText().insert(cursorPosition, spannableString);

        hc.hd.getFileForView(emoji.image).thenAccept(fileIcon->{
            new Handler(Looper.getMainLooper()).post(() -> {
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                Glide.with(this)
                        .asDrawable()
                        .load(fileIcon)
                        .override(size, size)
                        .into(new CustomTarget<Drawable>() {
                            @Override
                            public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                                resource.setBounds(0, 0, size, size);
                                ImageSpan readyImageSpan = new ImageSpan(resource, ImageSpan.ALIGN_BOTTOM);

                                Editable editable = messageInput.getText();
                                int start = editable.getSpanStart(placeholderSpan);
                                int end = editable.getSpanEnd(placeholderSpan);

                                if (start != -1 && end != -1) {
                                    editable.removeSpan(placeholderSpan);
                                    editable.setSpan(readyImageSpan, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                                }
                            }

                            @Override
                            public void onLoadCleared(@Nullable Drawable placeholder) {

                            }

                            @Override
                            public void onLoadFailed(@Nullable Drawable errorDrawable) {

                            }
                        });
            });
        });
    }


    //CHAT INTERFACE
    public void onNewAction(HCAction action) {
        try {
            long cid=action.fromChat;
            int type=action.type;
            if(cid!=chatId)return;
            if(type==0) {
                runOnUiThread(()->{
                    messageAdapter.deleteMessage(action.fromMsg);
                    removeMessageFromSearchIndex(action.fromMsg);
                });
            } else if(type==1||type==17) {
                HCMessage message=action.newmsg;
                if(message==null)return;

                hc.hnUsers.getUserByUserId(message.fromId).thenAccept(hnUser -> {
                    runOnUiThread(()->{
                        message.setFromIcon(iconOf(hnUser));
                        messageAdapter.editMessage(message);
                        cacheMessageForSearch(message);
                    });
                });



            }
        } catch (Exception e) {
            Log.e(TAG,"onNewAction",e);
        }
    }

    public void onNewMessage(HCMessage message) {
        if(isFinishing()||isDestroyed())return;
        //Прочитанным станет, только когда окажется на экране (updateScrollToBottomButton → viewMessages)
        LinearLayoutManager layoutManager = (LinearLayoutManager) messagesRecyclerView.getLayoutManager();
        boolean isAtBottom = layoutManager == null||layoutManager.findLastVisibleItemPosition() > messageAdapter.getItemCount()-12;

        hc.hnUsers.getUserByUserId(message.fromId).thenAccept(hnUser -> {
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    message.setFromIcon(iconOf(hnUser));
                    messageAdapter.addDeliveredMessage(message);
                    cacheMessageForSearch(message);
                    updateSpaceEmpty();
                    if (isAtBottom) {
                        messagesRecyclerView.scrollToPosition(messageAdapter.getItemCount()-1);
                    }
                    updateScrollToBottomButton();

                    if(message.isPinned) {
                        loadPinnedMessages();
                    }

                    //У свёрнутого чата звук даёт уведомление
                    if(message.fromId!=hc.idUser&&isChatVisible) {
                        hc.playSound("resources/audio/receive_message.wav");
                    }
                });
            }
        );

        runUserAddMessageEvent(message);
    }

    public void onLoadMessage(HCMessage message) {
        try {
            hc.hnUsers.getUserByUserId(message.fromId,true).thenAccept(hnUser->{
                message.setFromIcon(iconOf(hnUser));
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    messageAdapter.addDeliveredMessage(message);
                    cacheMessageForSearch(message);
                    if(message.isPinned) {
                        loadPinnedMessages();
                    }
                });
            });
        } catch (Exception e) {
            Log.e(TAG,"onLoadMessage",e);
        }

        runUserAddMessageEvent(message);
    }

    //Record Audio
    private void startRecording() {
        try {
            File audioFile = new File(hc.hd.directory, "recording_" + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date()) + ".wav");
            audioFilePath = audioFile.getAbsolutePath();

            mediaRecorder = new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setAudioEncodingBitRate(128000);
            mediaRecorder.setAudioSamplingRate(44100);
            mediaRecorder.setOutputFile(audioFilePath);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);

            mediaRecorder.prepare();
            mediaRecorder.start();
            isRecording = true;
            isRecordPaused=false;

            AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            audioManager.setParameters("noise_suppression=off");
            audioManager.setParameters("voice_volume_boost=on");

            messageInputDiv.setVisibility(View.GONE);
            recordingLayout.setVisibility(View.VISIBLE);

            startTime = SystemClock.elapsedRealtime();
            timerRunnable = new Runnable() {
                @Override
                public void run() {
                    long elapsedMillis = SystemClock.elapsedRealtime() - startTime;
                    int minutes = (int) (elapsedMillis / 60000);
                    int seconds = (int) (elapsedMillis / 1000) % 60;
                    timerText.setText(String.format("%02d:%02d", minutes, seconds));
                    timerHandler.postDelayed(this, 1000);
                }
            };
            timerHandler.post(timerRunnable);

        } catch (IOException e) {
            Toast.makeText(this, "Ошибка при записи", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Пауза и продолжение записи голосового одной кнопкой: таймер стоит на паузе, значок меняется на «продолжить»
     *
     * @return void
     */
    private void pauseRecording() {
        if(mediaRecorder==null)return;
        try {
            if(isRecordPaused) {
                mediaRecorder.resume();
                //Таймер продолжает с того же места
                startTime=SystemClock.elapsedRealtime()-pausedElapsed;
                timerHandler.post(timerRunnable);
            } else {
                mediaRecorder.pause();
                pausedElapsed=SystemClock.elapsedRealtime()-startTime;
                timerHandler.removeCallbacks(timerRunnable);
            }
            isRecordPaused=!isRecordPaused;
            pauseButton.setImageResource(isRecordPaused?R.drawable.ic_play:R.drawable.ic_pause);
            pauseButton.setContentDescription(getString(isRecordPaused?R.string.hal_record_resume:R.string.hal_record_pause));
        } catch (Exception e) {
            Log.e(TAG,"pauseRecording",e);
            Toast.makeText(this, "Ошибка при паузе", Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecording(boolean deleteFile) {
        if (mediaRecorder != null) {
            try {
                mediaRecorder.stop();
                mediaRecorder.release();
                mediaRecorder = null;
                isRecording = false;
                isRecordPaused=false;
                pauseButton.setImageResource(R.drawable.ic_pause);
                pauseButton.setContentDescription(getString(R.string.hal_record_pause));

                messageInputDiv.setVisibility(View.VISIBLE);
                recordingLayout.setVisibility(View.GONE);
                timerHandler.removeCallbacks(timerRunnable);

                if (!deleteFile) {
                    uploadAudioFile(audioFilePath);
                } else {
                    File file = new File(audioFilePath);
                    if (file.exists()) file.delete();
                }

            } catch (Exception e) {
                Toast.makeText(this, "Ошибка при завершении записи", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void uploadAudioFile(String filePath) {
        try {
            File audioFile = new File(filePath);
            if(isRelayUploadBlocked(audioFile))return;
            //int uidf=addTempFile(new HCFile("-1",R.drawable.unknown_file,audioFile.getName()));
            int uidf=-1;
            hc.chatGroupChats.uploadChatFile(audioFile,HalChatFunctionsLib.getContentType(audioFile),chatId,uidf,fileUploadEvent);

        } catch (Exception e) {
            Toast.makeText(this, "Ошибка при отправке", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Сохраняет вложения сообщения в Загрузки/HalChat, до Android 10 сначала запрашивает разрешение
     *
     * @param message Сообщение с вложениями
     * @return void
     */
    private void saveMessageFiles(HCMessage message) {
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q)messageAdapter.attachments.saveFiles(message);
        else permissions.ask(Manifest.permission.WRITE_EXTERNAL_STORAGE,getString(R.string.perm_storage_text),()->messageAdapter.attachments.saveFiles(message));
    }

    private void setupPrivateChatUserStatus() {
        if(isPrivateChat()) {
            userStatusText.setText(R.string.user_status_loading);
            userStatusText.setVisibility(View.VISIBLE);
        } else {
            userStatusText.setVisibility(View.GONE);
        }
    }

    private boolean isPrivateChat() {
        return chat!=null&&(chat.chatType==1||chat.chatType==3);
    }

    //Трубка в шапке только в личном чате и не во время своего звонка
    private void updateCallButton() {
        if(buttonCall!=null)buttonCall.setVisibility(isPrivateChat()&&!HalCall.isActive()?View.VISIBLE:View.GONE);
    }

    private void startPrivateCall() {
        long peerId=privateChatUserId>0?privateChatUserId:hc.chatUsers.getOtherChatUserId(chatId,hc.idUser);
        if(peerId<=0) {
            Toast.makeText(this,"Собеседник ещё не загрузился, попробуйте через секунду",Toast.LENGTH_SHORT).show();
            return;
        }
        CallActivity.startCall(this,peerId,chat.name);
    }

    private void updatePrivateChatUserStatus() {
        if(!userStatusUpdatesActive||!isPrivateChat())return;

        if(privateChatUserId<=0) {
            resolvePrivateChatUserAndUpdate();
            return;
        }

        try {
            JSONObject params=new JSONObject();
            params.put("userId",privateChatUserId);
            hc.hnapi.apiReq("getLastOnline",params).whenComplete((data,error)->{
                if(error!=null) {
                    Log.e(TAG,"Unable to update private chat user status",error);
                } else if(data!=null&&data.optInt("errorCode",-1)==0) {
                    long lastOnline=data.optLong("lastOnline",-1);
                    if(lastOnline>=0) {
                        runOnUiThread(()->{
                            if(userStatusUpdatesActive&&!isFinishing()&&!isDestroyed()) {
                                userStatusText.setText(HalOnline.getText(this,lastOnline));
                            }
                        });
                    }
                }
                scheduleNextUserStatusUpdate();
            });
        } catch(JSONException error) {
            Log.e(TAG,"Unable to prepare private chat user status request",error);
            scheduleNextUserStatusUpdate();
        }
    }

    private void resolvePrivateChatUserAndUpdate() {
        long cachedUserId=hc.chatUsers.getOtherChatUserId(chatId,hc.idUser);
        if(cachedUserId>0) {
            privateChatUserId=cachedUserId;
            userStatusHandler.post(userStatusUpdateRunnable);
            return;
        }

        hc.chatUsers.getChatUsers(chatId).whenComplete((users,error)->{
            long resolvedUserId=-1;
            if(error!=null) {
                Log.e(TAG,"Unable to resolve private chat user",error);
            } else if(users!=null) {
                for(HCUser user:users) {
                    if(user.toId!=hc.idUser) {
                        resolvedUserId=user.toId;
                        break;
                    }
                }
            }

            long result=resolvedUserId;
            userStatusHandler.post(()->{
                if(!userStatusUpdatesActive)return;
                if(result>0) {
                    privateChatUserId=result;
                    updatePrivateChatUserStatus();
                } else {
                    scheduleNextUserStatusUpdate();
                }
            });
        });
    }

    private void scheduleNextUserStatusUpdate() {
        userStatusHandler.removeCallbacks(userStatusUpdateRunnable);
        if(userStatusUpdatesActive) {
            userStatusHandler.postDelayed(userStatusUpdateRunnable,USER_STATUS_REFRESH_INTERVAL_MS);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        isChatVisible=true;
        //Только это место: пропущенное в пространствах чата остаётся в шторке, пока его не откроют
        NotificationHelper.clearPlaceNotification(this,chatId,spaceUid,commentId);
        if(chatInterfaceCallback!=null&&hc.chatInterface!=chatInterfaceCallback) {
            //Поверх открывали другой чат или комментарии, и новые сообщения сюда не приходили
            hc.setChatInterface(chatInterfaceCallback);
            messageAdapter.refreshComments();
            if(openedPostId!=-1)hc.chatGroupChats.updateMessage(chatId,openedPostId);
            openedPostId=-1;
            if(isInitialShown)showSyncedMessages();
        }
        NetRoute.addListener(relayListener);
        updateRelayBanner();
        if(callStrip!=null)callStrip.start();
        if(isPrivateChat()) {
            userStatusUpdatesActive=true;
            userStatusHandler.removeCallbacks(userStatusUpdateRunnable);
            userStatusHandler.post(userStatusUpdateRunnable);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        HalChatPoll.setUiState(HalChatPoll.UI_CHAT);
        isChatShown=true;
        if(messageAdapter!=null) {
            //Права могли смениться (действие 19), пока экран был скрыт
            boolean admin=hc.chatGroupChats.isChatAdmin(chatId);
            if(admin!=isChatAdmin) {
                isChatAdmin=admin;
                messageAdapter.refreshViews();
            }
            //Вернулись в чат: то, что сейчас на экране, засчитывается в просмотры
            updateScrollToBottomButton();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if(hasFocus)scheduleTraining();
    }

    @Override
    protected void onPause() {
        HalChatPoll.setUiState(HalChatPoll.UI_APP);
        isChatShown=false;
        if(messageAdapter!=null)flushMessagesViews();
        saveDraft();
        super.onPause();
    }

    @Override
    protected void onStop() {
        isChatVisible=false;
        NetRoute.removeListener(relayListener);
        if(callStrip!=null)callStrip.stop();
        userStatusUpdatesActive=false;
        userStatusHandler.removeCallbacks(userStatusUpdateRunnable);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        cancelUploads();
        if(messageAdapter!=null)messageAdapter.release();
        if(hc!=null && chatInterfaceCallback!=null) {
            hc.clearChatInterface(chatInterfaceCallback);
        }
        historyJumpRequestId.incrementAndGet();
        pinnedLoadRequestId.incrementAndGet();
        messageSearchHandler.removeCallbacksAndMessages(null);
        userStatusHandler.removeCallbacksAndMessages(null);
        viewsHandler.removeCallbacksAndMessages(null);
        if(historyJumpFuture!=null)historyJumpFuture.cancel(true);
        if(historyLoadFuture!=null)historyLoadFuture.cancel(true);
        if(initialHistoryFuture!=null)initialHistoryFuture.cancel(true);
        if(pinnedLoadFuture!=null)pinnedLoadFuture.cancel(true);
        if(messageSearchIndexFuture!=null)messageSearchIndexFuture.cancel(true);
        TaskExecutorManager.getInstance().cancelTasks("chat"+chatId);
        if(plugins!=null)HalChatPlugins.close(plugins);
        if(hc!=null)hc.chatSpaces.removeListener(spacesListener);
        super.onDestroy();
    }

    //Стрелка и системное «назад»: сначала закрывается поиск, из пространства - в основной чат
    private void goBack() {
        if(isMessageSearchOpen())closeMessageSearch();
        else if(!backToMainChat())finish();
    }

    /**
     * Имя и аватар в шапке после изменения настроек чата (действие 18). Вызывать из UI-потока
     *
     * @return void
     */
    private void updateChatHeader() {
        if(isFinishing()||isDestroyed())return;
        HCChat fresh=hc.chatGroupChats.getChatInfo(chatId);
        if(fresh==null)return;
        chat=fresh;
        if(isPrivateChat())return;
        if(spaceUid==0)((TextView)findViewById(R.id.toolbar_chat_name)).setText(chat.name);
        else updateSpaceViews();
        HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,chat.icon,findViewById(R.id.toolbar_chat_icon));
    }

    //Spaces

    /**
     * Шапка и состояние пространства: кнопка пространств (группы и каналы), название и путь, подсказка поля ввода.
     * Дерево перезапрашивается при открытии чата, дальше - по действию 22 (HalChatActions)
     *
     * @return void
     */
    private void setupSpaces() {
        spacesCount=findViewById(R.id.toolbar_spaces_count);
        spaceEmpty=findViewById(R.id.spaceEmpty);
        spaceRemovedBanner=findViewById(R.id.spaceRemovedBanner);
        spaceRemovedFooter=findViewById(R.id.spaceRemovedFooter);
        composer=findViewById(R.id.composer);
        findViewById(R.id.spaceToMain).setOnClickListener(v->switchSpace(0));
        if(isPrivateChat())return;
        if(commentId==-1) {
            findViewById(R.id.toolbar_spaces_box).setVisibility(View.VISIBLE);
            findViewById(R.id.toolbar_spaces).setOnClickListener(v->openSpacesSheet());
        }
        hc.chatSpaces.addListener(spacesListener);
        updateSpaceViews();
        hc.chatSpaces.loadTree(chatId).thenAccept(ok->runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            if(ok)treeChecked=true;
            updateSpaceViews();
            openLinkVoice(ok);
        }));
    }

    /**
     * Панель «Войти» в голосовое из ссылки /call/. Название и сам голосовой - из дерева
     *
     * @param isLoaded Дерево свежее: голосового в нём нет - значит, удалён или недоступен
     * @return void
     */
    private void openLinkVoice(boolean isLoaded) {
        if(linkVoiceId==null)return;
        String id=linkVoiceId;
        linkVoiceId=null;
        if(HCSpace.MAIN_VOICE_ID.equals(id)) {
            VoiceJoinSheet.show(this,hc,chat,id,getString(R.string.space_main_voice));
            return;
        }
        for(HCSpace s:spaceTree.spaces) {
            if(!s.isVoice()||!s.id.equals(id))continue;
            VoiceJoinSheet.show(this,hc,chat,id,s.name);
            return;
        }
        Toast.makeText(this,isLoaded?R.string.voice_link_not_found:R.string.call_failed_network,Toast.LENGTH_SHORT).show();
    }

    /**
     * Перерисовка шапки по дереву из БД: счётчик пространств, название и путь. Вызывать из UI-потока
     *
     * @return void
     */
    private void updateSpaceViews() {
        if(isFinishing()||isDestroyed()||spacesCount==null)return;
        SpaceTree oldTree=spaceTree;
        spaceTree=new SpaceTree(hc.chatSpaces.getSpaces(chatId));
        //Ссылки #адрес зависят от дерева
        if(oldTree.spaces.size()!=spaceTree.spaces.size())messageAdapter.notifyDataSetChanged();
        int unread=hc.chatSpaces.getUnreadTotal(chatId);
        spacesCount.setVisibility(unread>0?View.VISIBLE:View.GONE);
        spacesCount.setText(String.valueOf(unread));
        spacesCount.setBackgroundResource(chat.notifyMode!=0?R.drawable.hal_counter_mute:R.drawable.hal_counter);
        findViewById(R.id.toolbar_spaces).setContentDescription(unread>0?getString(R.string.spaces_unread,unread):getString(R.string.spaces_open));
        if(spaceUid==0)return;
        HCSpace fresh=spaceTree.get(spaceUid);
        if(fresh!=null)space=fresh;
        //Пространства нет в свежем дереве - удалили (до первого getTree кэш мог устареть)
        else if(treeChecked&&!spaceRemoved)setSpaceRemoved();
        TextView name=findViewById(R.id.toolbar_chat_name);
        name.setText(space==null?chat.name:space.name);
        userStatusText.setVisibility(View.VISIBLE);
        userStatusText.setEllipsize(android.text.TextUtils.TruncateAt.START);
        userStatusText.setText(spaceTree.pathText(chat.name,spaceUid,getString(R.string.space_path_sep)));
        if(space!=null&&commentId==-1)messageInput.setHint(getString(R.string.space_composer_hint,space.name));
        updateSpaceEmpty();
    }

    /**
     * «В «Название» пока тихо» поверх пустого списка (только лента пространства)
     *
     * @return void
     */
    private void updateSpaceEmpty() {
        if(spaceEmpty==null)return;
        boolean show=spaceUid!=0&&commentId==-1&&space!=null&&!spaceRemoved&&messageAdapter.getItemCount()==0;
        spaceEmpty.setVisibility(show?View.VISIBLE:View.GONE);
        if(show)((TextView)findViewById(R.id.spaceEmptyTitle)).setText(getString(R.string.space_empty_title,space.name));
    }

    private void openSpacesSheet() {
        createSpacesSheet().show();
    }

    private SpacesSheet createSpacesSheet() {
        return new SpacesSheet(this,hc,chat,spaceUid,new SpacesSheet.Callback() {
            @Override
            public void onOpenSpace(long uid) {
                switchSpace(uid);
            }

            @Override
            public void onOpenVoice(String voiceId,String name) {
                VoiceJoinSheet.show(ChatActivity.this,hc,chat,voiceId,name);
            }
        });
    }

    /**
     * Другое пространство этого чата на месте текущего экрана: экраны не копятся
     *
     * @param uid uid пространства, 0 - основной чат
     * @return void
     */
    private void switchSpace(long uid) {
        if(uid==spaceUid&&commentId==-1&&!spaceRemoved)return;
        Intent intent=new Intent(this,ChatActivity.class);
        intent.putExtra("uid",chatId);
        if(uid!=0)intent.putExtra("spaceUid",uid);
        startActivity(intent);
        overridePendingTransition(0,0);
        super.finish();
        overridePendingTransition(0,0);
    }

    /**
     * «Назад» из ленты пространства - всегда в основной чат
     *
     * @return true - ушли в основной чат
     */
    private boolean backToMainChat() {
        if(spaceUid==0||commentId!=-1)return false;
        switchSpace(0);
        return true;
    }

    /**
     * Последние сообщения места с сервера при открытии: основной чат - checkChat, пространство и комментарии - последние 100.
     * Дыры после этого докачиваются в фоне (комментарии - только когда открыты, отсюда)
     *
     * @return Future с количеством новых сообщений, -1 - ошибка
     */
    private CompletableFuture<Integer> syncPlace() {
        if(spaceUid==0&&commentId==-1)return hc.chatGroupChats.checkChat(chatId);
        return hc.chatHistory.syncHead(chat,spaceUid,commentId,false).thenApply(count->{
            hc.chatHistory.fillGaps(chat,spaceUid,commentId);
            return count;
        });
    }

    /**
     * Отладка (пункт меню в debug-сборке): сверка истории этого места с сервером, отчёт в окне и в лог HCAHISTORY
     *
     * @return void
     */
    private void checkHistory() {
        Toast.makeText(this,"Сверяю историю с сервером…",Toast.LENGTH_SHORT).show();
        TaskExecutorManager.getInstance().submitChatSync("verifyHistory:"+chatId+":"+spaceUid+":"+commentId,()->{
            String report=hc.chatHistory.verifyPlace(chat,spaceUid,commentId);
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.debug_check_history)
                        .setMessage(report)
                        .setPositiveButton("Скопировать",(d,w)->HalChatFunctionsLib.setClipboard(this,"history",report))
                        .setNegativeButton("Закрыть",null)
                        .show();
            });
            return null;
        });
    }

    /**
     * Первый показ чата из БД закончен: если догрузка с сервера уже пришла, показать её сейчас
     *
     * @return void
     */
    private void onInitialShown() {
        isInitialShown=true;
        scheduleTraining();
        if(!isSyncPending)return;
        isSyncPending=false;
        showSyncedMessages();
    }

    //Training

    private boolean isTrainingPlace() {
        return spaceUid==0&&commentId==-1&&HalTraining.isPending(this,HalTraining.KEY_CHAT);
    }

    private void scheduleTraining() {
        if(!isInitialShown||isTraining||!isTrainingPlace())return;
        messagesRecyclerView.removeCallbacks(trainingStart);
        messagesRecyclerView.postDelayed(trainingStart,TRAINING_DELAY);
    }

    /**
     * Обучение в первом открытом чате. Шаги без элемента на экране пропускаются
     *
     * @return void
     */
    private void startTraining() {
        if(isTraining||!HalChatFunctionsLib.isAliveContext(this)||!hasWindowFocus()||!isTrainingPlace())return;
        if(HalTraining.isChecking) {
            scheduleTraining();
            return;
        }
        isTraining=true;
        List<TourOverlayView.Step> steps=new ArrayList<>();
        steps.add(new TourOverlayView.Step(this::findLastBubble,R.string.tour_hold,R.string.tour_hold_desc).shape(0,18));
        //2 - канал: пишут только админы
        if(chat.chatType!=2||isChatAdmin) {
            //Файлов из HalDrive в меню «+» ещё нет, поэтому пункта tour_plus_drive тоже
            steps.add(new TourOverlayView.Step(()->findViewById(R.id.menu_button),R.string.tour_plus,0).shape(4,16).points(
                    new int[]{R.drawable.ic_smile,R.string.tour_plus_emoji},
                    new int[]{R.drawable.ic_clip,R.string.tour_plus_files}));
            steps.add(new TourOverlayView.Step(()->sendButton,R.string.tour_send,0).shape(4,16).points(
                    new int[]{R.drawable.ic_microphone,R.string.tour_send_voice},
                    new int[]{R.drawable.ic_send,R.string.tour_send_send}));
        }
        //Нажатие на имя и в личном чате открывает участников, а не профиль, поэтому текст один
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.toolbar_panel_chat),R.string.tour_header,0).to(findViewById(R.id.toolbar_menu)).points(
                new int[]{R.drawable.ic_chat_people,R.string.tour_header_group},
                new int[]{R.drawable.ic_menu,R.string.tour_header_menu}));
        boolean isSpaces=!isPrivateChat();
        if(isSpaces)steps.add(new TourOverlayView.Step(()->findViewById(R.id.toolbar_spaces),R.string.tour_spaces,R.string.tour_spaces_desc).next(R.string.tour_open));
        else steps.add(new TourOverlayView.Step(()->buttonCall,R.string.tour_call,R.string.tour_call_desc));
        TourOverlayView.show(findViewById(android.R.id.content),getOnBackPressedDispatcher(),steps,0,isSpaces?1:0,HalTraining.chatStep,new TourOverlayView.Listener() {
            @Override
            public void onStep(int index) {
                HalTraining.chatStep=index;
            }

            @Override
            public void onEnd(boolean isSkipped) {
                if(isSkipped||!isSpaces)finishTraining(isSkipped);
                else createSpacesSheet().showTraining(steps.size(),()->finishTraining(false));
            }
        });
    }

    private void finishTraining(boolean isSkipped) {
        isTraining=false;
        HalTraining.finishPart(hc,HalTraining.KEY_CHAT,isSkipped);
    }

    //Нижний пузырь на экране, null - сообщений нет
    private View findLastBubble() {
        for(int i=messagesRecyclerView.getChildCount()-1;i>=0;i--) {
            View item=messagesRecyclerView.getChildAt(i);
            //messageLL есть и у «Присоединился», messageDiv - только у сообщений
            if(item.findViewById(R.id.messageDiv)!=null)return item.findViewById(R.id.messageLL);
        }
        return null;
    }

    /**
     * Сверка экрана с БД после догрузки с сервера (неважно, кто загрузил - этот экран или фон): если в БД есть новее показанного,
     * внизу или пустой ленте - сразу последние, иначе кнопка «вниз»
     *
     * @return void
     */
    private void showSyncedMessages() {
        if(isFinishing()||isDestroyed())return;
        HCMessage newest=messageAdapter.getNewestMessage();
        //Всё новое уже на экране (пришло по WS или показано из БД)
        if(newest!=null&&hc.chatHistory.getNewestStored(chatId,spaceUid,commentId)<=newest.msgId)return;
        hasMoreNewHistory=true;
        LinearLayoutManager lm=(LinearLayoutManager)messagesRecyclerView.getLayoutManager();
        boolean atBottom=newest==null||lm==null||lm.findLastVisibleItemPosition()>=messageAdapter.getItemCount()-2;
        if(atBottom)goToLatestMessages();
        else updateScrollToBottomButton();
    }

    /**
     * Сервер отклонил отправку, потому что открытого пространства больше нет или оно стало голосовым
     *
     * @param res Ответ сервера (может быть null)
     * @return true - показать, что пространство удалено
     */
    private boolean isSpaceRejected(JSONObject res) {
        return spaceUid!=0&&commentId==-1&&HalChatGroupChats.isSpaceError(res);
    }

    private void onSpaceRejected() {
        if(isFinishing()||isDestroyed())return;
        setSpaceRemoved();
        hc.chatSpaces.loadTree(chatId);
    }

    /**
     * Пространство удалили: плашка под шапкой, вместо поля ввода - «В основной чат»
     *
     * @return void
     */
    private void setSpaceRemoved() {
        spaceRemoved=true;
        spaceRemovedBanner.setVisibility(View.VISIBLE);
        spaceRemovedFooter.setVisibility(View.VISIBLE);
        composer.setVisibility(View.GONE);
        updateSpaceEmpty();
    }

    /**
     * Ссылки на пространства: #адрес из дерева этого чата (и #main-voice) - цвет halLink, нажатие открывает
     *
     * @param text Текст сообщения (меняется на месте)
     * @return true - добавлена хоть одна ссылка
     */
    protected boolean linkSpaces(Spannable text) {
        if(text==null||isPrivateChat()||text.toString().indexOf('#')<0)return false;
        boolean found=false;
        java.util.regex.Matcher m=SPACE_LINK.matcher(text);
        while(m.find()) {
            String id=m.group(1);
            HCSpace target=null;
            for(HCSpace s:spaceTree.spaces)if(s.id.equals(id))target=s;
            if(target==null&&!HCSpace.MAIN_VOICE_ID.equals(id))continue;
            HCSpace link=target;
            text.setSpan(new android.text.style.ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    if(link==null)VoiceJoinSheet.show(ChatActivity.this,hc,chat,HCSpace.MAIN_VOICE_ID,getString(R.string.space_main_voice));
                    else if(link.isVoice())VoiceJoinSheet.show(ChatActivity.this,hc,chat,link.id,link.name);
                    else switchSpace(link.uid);
                }

                @Override
                public void updateDrawState(@NonNull android.text.TextPaint ds) {
                    ds.setColor(ContextCompat.getColor(ChatActivity.this,R.color.halLink));
                    ds.setUnderlineText(false);
                }
            },m.start(),m.end(),Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            found=true;
        }
        return found;
    }

    /**
     * Сообщение этого экрана: лента пространства (или основного чата) либо комментарии поста
     *
     * @param msg Сообщение
     * @return true - показать здесь
     */
    private boolean isOwnPlace(HCMessage msg) {
        if(msg.chatId!=chatId)return false;
        if(commentId!=-1)return msg.commentMsg==commentId;
        return msg.commentMsg==-1&&msg.fromSpace==spaceUid;
    }

    //Drafts

    /**
     * Сохраняет недописанный текст этого места (HalChatDrafts), пустое поле удаляет черновик. Текст редактируемого сообщения - не черновик
     *
     * @return void
     */
    private void saveDraft() {
        //null - чат оказался удалён, экран закрылся в onCreate
        if(messageInput==null||answerType==2)return;
        hc.chatDrafts.save(chatId,spaceUid,commentId,getInputText(),answerType==1&&answerMsg!=null?answerMsg.msgId:-1);
    }

    /**
     * Возвращает черновик в пустое поле ввода, вместе с ответом на сообщение
     *
     * @return void
     */
    private void applyDraft() {
        HalChatDrafts.Draft draft=hc.chatDrafts.get(chatId,spaceUid,commentId);
        if(draft==null)return;
        appendInputText(draft.text);
        if(draft.answerMsg==-1)return;
        TaskExecutorManager.getInstance().submitDecryptChatActivity("draftAnswer:"+chatId,()->{
            HCMessage saved=hc.chatGroupChats.getMessageById(chatId,draft.answerMsg);
            if(saved==null||saved.isDelete)return null;
            HCMessage message=hc.chatGroupChats.decryptMessage(saved,hc.chatGroupChats.getPasswordChat(chatId));
            runOnUiThread(()->{
                //Пока загружалось, могли выбрать другое сообщение или уже отправить
                if(answerType==0&&messageInput.length()>0)showAnswerDiv(message,1);
            });
            return null;
        });
    }

    //Текст с кодами [emoji-N] в конец поля ввода: коды снова становятся картинками
    private void appendInputText(String text) {
        java.util.regex.Matcher m=EMOJI_CODE.matcher(text);
        int from=0;
        while(m.find()) {
            Emoji emoji=hc.EPSystem.getEmojiById(Long.parseLong(m.group(1)));
            if(emoji==null)continue;
            messageInput.append(text.substring(from,m.start()));
            //addEmojiToInput вставляет на место курсора
            messageInput.setSelection(messageInput.length());
            addEmojiToInput(emoji);
            from=m.end();
        }
        messageInput.append(text.substring(from));
        messageInput.setSelection(messageInput.length());
    }

    //Share Data

    private void checkShareData() {
        Intent intent=getIntent();
        if(intent.hasExtra("shareDataText")) {
            //messageInput.setText(intent.getStringExtra("shareDataText"));
            String text=Objects.requireNonNull(intent.getStringExtra("shareDataText"));
            //Присланное дописывается к черновику, а не заменяет его
            if(messageInput.length()==0)setMessageInput(text);
            else messageInput.append("\n"+text);
        }
        if(intent.hasExtra("shareDataFiles")) {
            ArrayList<Uri> files=intent.getParcelableArrayListExtra("shareDataFiles");
            intent.removeExtra("shareDataFiles"); // при повороте экрана отправленное не прикрепляется снова
            if(files!=null)for(Uri file:files)processSelectedFile(file);
        }
    }

    protected void goToMessage(long msgId) {
        long requestId = historyJumpRequestId.incrementAndGet();

        if (historyJumpFuture != null) {
            historyJumpFuture.cancel(true);
            historyJumpFuture = null;
        }
        if(historyLoadFuture!=null) {
            historyLoadFuture.cancel(true);
            historyLoadFuture=null;
        }
        if(initialHistoryFuture!=null) {
            initialHistoryFuture.cancel(true);
            initialHistoryFuture=null;
        }

        int position = messageAdapter.getPositionById(msgId);
        if (position != -1) {
            isLoadingHistory = false;
            jumpToMessageInstantly(msgId);
            return;
        }

        isUserHistoryScroll=false;
        isLoadingHistory = true;

        String taskTag = "history_jump:" + chatId + ":" + commentId;

        historyJumpFuture = TaskExecutorManager.getInstance()
                .submitDecryptChatActivity(taskTag, () -> {
                    try {
                        List<HCMessage> contextMessages = new ArrayList<>();

                        List<HCMessage> previous =
                                hc.chatGroupChats.getChatLastMessages(
                                        chatId, spaceUid, commentId, 50, false, msgId
                                );

                        HalChatHistory.Gap gapBelow=hc.chatHistory.getGapBelow(chatId,spaceUid,commentId,msgId);
                        if (previous != null) {
                            contextMessages.addAll(HalChatHistory.clipOlder(previous,gapBelow));
                        }

                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }

                        HCMessage target=hc.chatGroupChats.getLocalMessage(chatId,spaceUid,commentId,msgId);
                        if(target==null) {
                            hc.chatGroupChats.loadMessage(chatId,msgId);
                            runOnUiThread(()->{
                                if(requestId==historyJumpRequestId.get()) {
                                    isLoadingHistory=false;
                                    historyJumpFuture=null;
                                }
                            });
                            return null;
                        }
                        contextMessages.add(target);

                        List<HCMessage> next =
                                hc.chatGroupChats.getChatNextMessages(
                                        chatId, spaceUid, commentId, 50, false, msgId
                                );

                        HalChatHistory.Gap gapAbove=hc.chatHistory.getGapAbove(chatId,spaceUid,commentId,msgId);
                        if (next != null) {
                            contextMessages.addAll(HalChatHistory.clipNewer(next,gapAbove));
                        }

                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }

                        List<HCMessage> messages=hc.chatGroupChats.decryptMessages(chatId,contextMessages);
                        boolean hasMoreOld=(previous!=null && previous.size()>=50)
                                || gapBelow!=null
                                || commentId!=-1
                                || !hc.chatGroupChats.isChatHistoryEnd(chatId);
                        boolean hasMoreNew=(next!=null && next.size()>=50)||gapAbove!=null;
                        runOnUiThread(() -> {
                                    // Старый callback не должен перетирать новый переход.
                                    if (requestId != historyJumpRequestId.get()) {
                                        return;
                                    }

                                    messageAdapter.clearMessages(messages);
                                    refreshPageViews(messages);
                                    hasMoreOldHistory=hasMoreOld;
                                    hasMoreNewHistory=hasMoreNew;

                                    messagesRecyclerView.post(() -> {
                                        if (requestId != historyJumpRequestId.get()) {
                                            return;
                                        }

                                        try {
                                            int pos =
                                                    messageAdapter.getPositionById(msgId);

                                            if (pos != -1) {
                                                jumpToMessageInstantly(msgId);
                                            }
                                        } finally {
                                            isLoadingHistory = false;
                                            historyJumpFuture = null;
                                        }
                                    });
                                });
                    } catch (Exception e) {
                        runOnUiThread(() -> {
                            if (requestId == historyJumpRequestId.get()) {
                                isLoadingHistory = false;
                                historyJumpFuture = null;
                            }
                        });

                        Log.e(TAG, "Unable to load message " + msgId, e);
                    }

                    return null;
                });
    }

    private void jumpToMessageInstantly(long msgId) {
        isUserHistoryScroll=false;
        messagesRecyclerView.stopScroll();
        positionMessageInViewport(msgId);
        messagesRecyclerView.post(()->{
            positionMessageInViewport(msgId);
            messagesRecyclerView.postOnAnimation(()->{
                positionMessageInViewport(msgId);
                flashFoundMessage(msgId);
            });
        });
    }

    private void positionMessageInViewport(long msgId) {
        int position=messageAdapter.getPositionById(msgId);
        if(position==-1) {
            return;
        }
        LinearLayoutManager lm = (LinearLayoutManager) messagesRecyclerView.getLayoutManager();
        if (lm != null) {
            int offset = messagesRecyclerView.getHeight() / 3;
            lm.scrollToPositionWithOffset(position, offset);
            messagesRecyclerView.post(this::updateScrollToBottomButton);
        }
    }

    private void flashFoundMessage(long msgId) {
        int position=messageAdapter.getPositionById(msgId);
        if(position==-1) {
            return;
        }
        RecyclerView.ViewHolder holder=messagesRecyclerView.findViewHolderForAdapterPosition(position);
        if(holder==null) {
            return;
        }
        holder.itemView.animate().cancel();
        holder.itemView.setAlpha(0.55f);
        holder.itemView.animate().alpha(1f).setDuration(300).start();
    }


    //Polls
    private void togglePollMenu() {
        if (isPollMenuVisible) {
            pollMenu.animate()
                    .translationY(pollMenu.getHeight())
                    .alpha(0f)
                    .setDuration(300)
                    .withEndAction(() -> pollMenu.setVisibility(View.GONE));
        } else {
            for(int i=2;i<pollVariants;i++) {
                pollMenuVariants.getChildAt(i).setVisibility(View.GONE);
            }
            for(int i=0;i<12;i++) {
                ((EditText)pollMenuVariants.getChildAt(i)).setText("");
            }
            pollVariants=2;

            pollMenu.setVisibility(View.VISIBLE);
            pollMenu.setAlpha(0f);
            pollMenu.animate()
                    .translationY(0)
                    .alpha(1f)
                    .setDuration(300);
        }
        isPollMenuVisible = !isPollMenuVisible;
    }

    private void removePollMenu(View v) {
        if(pollVariants<=2) {
            Toast.makeText(this,"Меньше 2-х вариантов не может быть",Toast.LENGTH_SHORT).show();
            return;
        }

        pollVariants--;
        pollMenuVariants.getChildAt(pollVariants).setVisibility(View.GONE);
    }

    private void addPollMenu(View v) {
        if(pollVariants>=12) {
            Toast.makeText(this,"Нельзя добавлять более 12 вариантов",Toast.LENGTH_SHORT).show();
            return;
        }
        pollMenuVariants.getChildAt(pollVariants).setVisibility(View.VISIBLE);
        pollVariants++;
    }

    //Pinned messages
    private void loadPinnedMessages() {
        long requestId=pinnedLoadRequestId.incrementAndGet();
        if(pinnedLoadFuture!=null) {
            pinnedLoadFuture.cancel(true);
        }

        pinnedLoadFuture=TaskExecutorManager.getInstance().submitDecryptChatActivity("pinned:chatId:"+chatId,()->{
            List<HCMessage> messages=hc.chatGroupChats.getPinnedMessages(chatId,spaceUid);
            List<HCMessage> decryptedMessages=hc.chatGroupChats.decryptMessages(chatId,messages);

            runOnUiThread(()->{
                if(requestId!=pinnedLoadRequestId.get() || isFinishing() || isDestroyed()) {
                    return;
                }
                pinnedMsgs=decryptedMessages;
                pinnedLoadFuture=null;
                if(pinnedMsgs.isEmpty()) {
                    currentPinnedMsg=0;
                    pinnedMsgDiv.setVisibility(View.GONE);
                    return;
                }
                currentPinnedMsg=Math.min(currentPinnedMsg,pinnedMsgs.size()-1);
                pinnedMsgDiv.setVisibility(View.VISIBLE);
                displayPinnedMsg();
            });
            return null;
        });
    }

    /**
     * Ведёт к показанному закреплённому и переключает строку на следующее, более старое (после самого старого - снова новое)
     *
     * @param v Нажатая строка или значок закреплённого
     * @return void
     */
    private void goToPinnedMsg(View v) {
        if(pinnedMsgs==null || currentPinnedMsg>=pinnedMsgs.size())return;
        HCMessage msg=pinnedMsgs.get(pinnedMsgs.size()-1-currentPinnedMsg);
        goToMessage(msg.msgId);
        currentPinnedMsg=(currentPinnedMsg+1)%pinnedMsgs.size();
        displayPinnedMsg();
    }

    /**
     * Строка закреплённого: «Закреплено · N из M» и текст сообщения. N=1 - самое новое
     *
     * @return void
     */
    private void displayPinnedMsg() {
        if(pinnedMsgs==null || currentPinnedMsg>=pinnedMsgs.size())return;
        HCMessage msg=pinnedMsgs.get(pinnedMsgs.size()-1-currentPinnedMsg);
        pinnedMsgNickname.setText(getString(R.string.hal_pinned_count,currentPinnedMsg+1,pinnedMsgs.size()));
        pinnedMsgText.setText(msg.decryptedMessage==null?msg.message:msg.decryptedMessage);
    }
}
