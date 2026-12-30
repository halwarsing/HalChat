package halwarsing.net.halchatandroid.main;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.ChatListI;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HNUser;
import halwarsing.net.halchatandroid.type.HalChatSpacesI;
import halwarsing.net.halchatandroid.type.ShareData;
import halwarsing.net.halchatandroid.type.ShareDataFiles;
import halwarsing.net.halchatandroid.type.ShareDataText;
import halwarsing.net.halchatandroid.views.NewYearView;
import halwarsing.net.halchatandroid.views.SaluteView;

//Главная страница со списком всех чатов
public class MainActivity extends AppCompatActivity {
    private static final String TAG="HCAMAIN";

    //Обучение ждёт, пока список перестанет меняться
    private static final int TRAINING_DELAY=400;
    private boolean isTraining=false;
    private final Runnable trainingStart=this::startTraining;

    protected HalChat hc=null;
    private RecyclerView chatRecyclerView;
    private ChatListI chatListI;
    private ChatListAdapter chatListAdapter=null;
    private ShareData shareData=null;
    private final HalChat.HalChatEvent onNewChatEvent=this::onNewChat;

    //Приглашение, открытое до входа: после входа MainActivity создаётся заново и открывает его
    private static Uri pendingLink;

    //Фильтры и состояния списка. filter - FILTER_* из ChatListAdapter, запоминается до перезапуска приложения
    private static final int[] FILTER_IDS={R.id.filterAll,R.id.filterDm,R.id.filterGroups,R.id.filterAi};
    private static int filter=ChatListAdapter.FILTER_ALL;
    private View chatEmpty,chatFilterEmpty,chatLoading,chatError;
    private final HalChat.HalChatEvent onChatsCheckedEvent=args->runOnUiThread(()->{
        updateListState();
        updateOnline();
    });
    //Точки «в сети» обновляются, пока список на экране, мс
    private static final long ONLINE_INTERVAL=60_000L;
    private final Handler onlineHandler=new Handler(Looper.getMainLooper());
    private final Runnable onlineRefresh=this::refreshOnline;
    //Поиск, открытый с присланным из «Поделиться»: выбранный чат возвращается сюда, чтобы присланное ушло в него
    private final ActivityResultLauncher<Intent> pickChatLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
        Intent data=r.getData();
        if(r.getResultCode()==RESULT_OK&&data!=null&&hc!=null&&hc.isLogIn)openChat(data.getLongExtra("uid",-1),data.getStringExtra("name"));
    });

    private final HalPermissions permissions=new HalPermissions(this);

    //Запасной канал
    private View relayBanner;
    private final Runnable relayListener=()->runOnUiThread(this::updateRelayBanner);

    //«Нет связи» - через 3 с без связи, чтобы не мигала при смене сети. Проверяется раз в секунду, пока список на экране
    private static final long OFFLINE_DELAY=3000;
    private static final long OFFLINE_INTERVAL=1000;
    private long offlineSince=0;
    private final Handler offlineHandler=new Handler(Looper.getMainLooper());
    private final Runnable offlineTick=this::checkOffline;

    //Колокольчик
    private final Runnable bellListener=this::updateBell;

    //Звонки
    private CallStrip callStrip;

    //Поздравление и салют: дата проверяется раз в минуту и ровно в полночь, только в новогодние дни и пока список на экране
    private static final long NEW_YEAR_INTERVAL=60_000L;
    private static final long PARTY_FADE_MS=500;
    private final Handler newYearHandler=new Handler(Looper.getMainLooper());
    private final Runnable newYearTick=this::checkNewYear;
    private final Runnable partyEnd=this::hideParty;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        //startActivity(new Intent(MainActivity.this, OprosActivity.class));
        //return;

        //Toast.makeText(this, "Отключите оптимизацию батареи для стабильной работы HalChat!", Toast.LENGTH_LONG).show();

        //Intent dintent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        //dintent.setData(Uri.parse("package:" + getPackageName()));
        //startActivity(dintent);

        /*int i;
        long startTime=System.nanoTime();
        BigInteger num0=new BigInteger("14588");
        BigInteger num1=new BigInteger("532452334534512");
        BigInteger result=num0;
        for(i=0;i<10000;i++) {
            result = result.divide(num1);
        }
        //String resultStr=result.toString();
        long endTime=System.nanoTime();
        String resultStr="-1";
        Log.e(TAG,"BigInteger: "+resultStr+";"+((endTime-startTime))+"ns");

        HalHash hh=new HalHash();
        BigInteger[] test=hh.getHalfInt(new BigInteger("14588"));
        Log.e(TAG,test[0].toString()+":"+test[1].toString());*/

        /*if (Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this,Manifest.permission.READ_EXTERNAL_STORAGE)
                    !=PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,new String[]{
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                },REQUEST_CODE_PERMISSIONS_NEW);
            } else {
                start();
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        REQUEST_CODE_PERMISSIONS);
            } else {
                start();
            }
        }*/


        start();
    }

    @SuppressLint("ScheduleExactAlarm")
    private void start() {
        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        if(!hc.isLogIn||HalTraining.isPending(this,HalTraining.KEY_WELCOME)) {
            if(Intent.ACTION_VIEW.equals(getIntent().getAction()))pendingLink=getIntent().getData();
            startActivity(new Intent(this,hc.isLogIn?OnboardingActivity.class:StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            return;
        }

        hc.chatGroupChats.checkSendMessages();
        hc.chatGroupChats.checkChats();
        HalTraining.sendComplete(hc);
        HalTraining.checkServer(hc);

        //Разрешения при старте не спрашиваем: уведомления и фон - во вводной, файлы - через системный выбор
        WebSocketService.start(this);

        //Intent serviceIntent=new Intent(this,HalLPService.class);
        //startService(serviceIntent);

        hc.setChatListInterface(new ChatListI() {

            @Override
            public void onNewChat(HCChat chat) {
                if(chatListAdapter!=null) {
                    //HCChat chat=hc.chatGroupChats.getChatInfo(data.getLong("fromChat"));
                    if(chat==null)return;
                    runOnUiThread(() -> {
                        try {
                            chatListAdapter.addNewChat(chat,hc.chatGroupChats.getLastMessage(chat));
                        } catch (JSONException e) {
                            Log.e(TAG,"onNewChat",e);
                        }
                    });

                }
            }

            @Override
            public void onNewMessage(HCChat chat, HCMessage message) {
                if(chatListAdapter!=null&&message!=null&&message.commentMsg==-1) {
                    runOnUiThread(() -> chatListAdapter.onNewMessage(chat,message));
                }
            }

            @Override
            public void onDeleteChat(HCChat chat) {
                if(chatListAdapter!=null) {
                    runOnUiThread(() -> chatListAdapter.deleteChat(chat));
                }
            }

            @Override
            public void onEnterChat(HCChat chat) {
                updateChatListItem(chat);
            }

            @Override
            public void onChatUpdated(HCChat chat) {
                updateChatListItem(chat);
            }
        });

        /*Intent intent = new Intent();
        String packageName = getPackageName();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            intent.setAction(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + packageName));
            startActivity(intent);
        }*/

        startMainView();
        //context.startActivity(new Intent(MainActivity.this, LogInActivity.class));
    }

    private void updateChatListItem(HCChat chat) {
        if(chatListAdapter==null || chat==null) {
            return;
        }

        TaskExecutorManager.getInstance().submitDecryptChatActivity(
                "updateChatList:chatId:" + chat.chatUID,
                () -> {
                    try {
                        HCMessage lastMsg=hc.chatGroupChats.getLastMessage(chat);
                        if(lastMsg!=null && !lastMsg.isDecrypted) {
                            lastMsg=hc.chatGroupChats.deencryptMessage(
                                    lastMsg,
                                    hc.chatGroupChats.getPasswordChat(chat.chatUID)
                            );
                        }

                        HCMessage finalLastMsg = lastMsg;
                        runOnUiThread(() -> {
                            if(chatListAdapter!=null) {
                                chatListAdapter.updateChat(chat, finalLastMsg);
                            }
                        });
                    } catch (JSONException e) {
                        Log.e(TAG,"updateChatListItem",e);
                    }
                    return null;
                }
        );
    }

    /**
     * Intent списка чатов: уже открытый список поднимается, а экраны над ним закрываются (второй список не создаётся)
     *
     * @param context Откуда открывается список
     * @return Intent на MainActivity
     */
    protected static Intent getChatListIntent(Context context) {
        Intent intent=new Intent(context,MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    /**
     * Intent чата из списка или поиска: сам чат, а без пароля на устройстве - экран ввода пароля
     *
     * @param context Откуда открывается чат
     * @param hc HalChat
     * @param uid UID чата
     * @param name Название чата
     * @return Intent на ChatActivity или JoinChatActivity
     */
    protected static Intent getChatIntent(Context context,HalChat hc,long uid,String name) {
        if(hc.chatGroupChats.hasPasswordChat(uid))return new Intent(context,ChatActivity.class).putExtra("uid",uid);
        Intent intent=new Intent(context,JoinChatActivity.class);
        intent.putExtra("uid",uid);
        intent.putExtra("codeUser",hc.codeUser);
        intent.putExtra("name",name);
        return intent;
    }

    protected void openChat(long uid,String name) {
        Intent intent=getChatIntent(this,hc,uid,name);
        if (hc.chatGroupChats.hasPasswordChat(uid)) {
            //ShareData
            if(shareData!=null) {
                if(shareData instanceof ShareDataText) {
                    intent.putExtra("shareDataText",((ShareDataText) shareData).getData());
                } else if(shareData instanceof ShareDataFiles) {
                    //Чат копирует файлы сам, поэтому право на чтение передаётся ему
                    ArrayList<Uri> files=((ShareDataFiles) shareData).getFiles();
                    ClipData clip=ClipData.newRawUri(null,files.get(0));
                    for(int i=1;i<files.size();i++)clip.addItem(new ClipData.Item(files.get(i)));
                    intent.putParcelableArrayListExtra("shareDataFiles",files);
                    intent.setClipData(clip);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
                shareData=null;
            }

            startActivity(intent);
            return;
        }

        startActivity(intent);
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    private void startMainView() {
        handleSharedData(getIntent());

        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(),systemBars.top,v.getPaddingRight(),systemBars.bottom);
            return insets;
        });

        //Shortcut
        getSystemService(ShortcutManager.class).removeDynamicShortcuts(Collections.singletonList("share_to_halchat"));

        //Initialize variables
        Toolbar toolbar=findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayShowTitleEnabled(false);

        //Set event on click buttons
        findViewById(R.id.addChatImgBtn).setOnClickListener((View v)->showNewChatSheet());
        HalTabs.setup(this,HalTabs.TAB_CHATS);
        relayBanner=RelayBanner.bind(this);
        callStrip=new CallStrip(this,null);
        callStrip.start();

        chatRecyclerView=findViewById(R.id.chatRecyclerView);
        chatRecyclerView.setLayoutManager(new LinearLayoutManager(this));

        chatListAdapter=new ChatListAdapter(hc.chatGroupChats.getChatInfoList(),filter,this,hc);
        chatRecyclerView.setAdapter(chatListAdapter);
        setupListStates();
        chatListAdapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                HalTabs.updateChatsBadge(MainActivity.this);
                updateListState();
            }

            @Override
            public void onItemRangeChanged(int positionStart,int itemCount) {
                onChanged();
            }

            @Override
            public void onItemRangeInserted(int positionStart,int itemCount) {
                onChanged();
            }

            @Override
            public void onItemRangeRemoved(int positionStart,int itemCount) {
                onChanged();
            }
        });
    }

    /**
     * Поиск, чипы фильтров и блоки вместо списка (пусто, фильтр пуст, загрузка, ошибка)
     *
     * @return void
     */
    private void setupListStates() {
        findViewById(R.id.toolbar_scan).setOnClickListener((View v)->startActivity(new Intent(this,ScannerActivity.class)));
        findViewById(R.id.toolbar_notification).setOnClickListener((View v)->HalNotificationsSheet.show(this,hc));
        setupSupportRow(findViewById(R.id.emptySupport));

        findViewById(R.id.chatSearch).setOnClickListener((View v)->openSearch());
        for(int i=0;i<FILTER_IDS.length;i++) {
            int f=i;
            View chip=findViewById(FILTER_IDS[i]);
            chip.setSelected(f==filter);
            chip.setOnClickListener((View v)->selectFilter(f));
        }

        chatEmpty=findViewById(R.id.chatEmpty);
        chatFilterEmpty=findViewById(R.id.chatFilterEmpty);
        chatLoading=findViewById(R.id.chatLoading);
        chatError=findViewById(R.id.chatError);
        findViewById(R.id.emptyFriend).setOnClickListener((View v)->openSearch());
        findViewById(R.id.emptyInvite).setOnClickListener((View v)->InviteFriendsSheet.show(this,hc));
        findViewById(R.id.emptyGroup).setOnClickListener((View v)->startActivity(new Intent(this,AddChatActivity.class)));
        findViewById(R.id.emptyAi).setOnClickListener((View v)->startActivity(new Intent(this,AIListActivity.class)));
        HalState.bind(chatError,R.drawable.ic_call_no_net,getString(R.string.cl_error),0,R.string.views_retry,R.drawable.ic_space_retry,()->{
            hc.chatGroupChats.serverChatCount=HalChatGroupChats.SERVER_CHATS_UNKNOWN;
            updateListState();
            hc.chatGroupChats.checkChats();
        });
        updateListState();
    }

    /**
     * Строка «Техподдержка» в пустом списке и в конце обычного: чат создаётся по нажатию
     *
     * @param row Разметка item_chat
     * @return void
     */
    protected void setupSupportRow(View row) {
        int[] unused={R.id.chatMuteIcon,R.id.chatLastMsgTime,R.id.chatStatus,R.id.chatUnreadDot,R.id.chatUnreadCount,R.id.chatSpacesUnread};
        for(int id:unused)row.findViewById(id).setVisibility(View.GONE);
        ((TextView)row.findViewById(R.id.chatName)).setText(R.string.cl_support);
        ((TextView)row.findViewById(R.id.chatLastMsg)).setText(R.string.cl_support_text);
        ((ImageView)row.findViewById(R.id.chatIcon)).setImageResource(R.drawable.ic_add_people);
        TextView tag=row.findViewById(R.id.chatAiTag);
        tag.setText(R.string.cl_support_tag);
        tag.setVisibility(View.VISIBLE);
        row.setOnClickListener((View v)->SupportChat.create(this,hc));
    }

    /**
     * Плашка «Уведомления выключены» над чатами: нажатие - включить, ✕ - скрыть на 7 дней
     *
     * @param banner Разметка hal_notify_banner
     * @return void
     */
    protected void setupNotifyBanner(View banner) {
        banner.setOnClickListener((View v)->permissions.requestNotify());
        banner.findViewById(R.id.notifyBannerHide).setOnClickListener((View v)->{
            HalPermissions.hideBanner(this);
            chatListAdapter.setBanner(false);
        });
    }

    /**
     * Новогоднее поздравление над чатами: 31 декабря и 1-5 января тексты разные, ✕ скрывает до следующего поздравления
     *
     * @param view Разметка hal_ny_greet
     * @param greet Ключ из HalNewYear.getGreet
     * @return void
     */
    protected void setupGreet(View view,String greet) {
        boolean isEve=HalNewYear.isEve(greet);
        int year=HalNewYear.getYear();
        ((TextView)view.findViewById(R.id.greetTitle)).setText(isEve?getString(R.string.ny_eve_title):getString(R.string.ny_new_title,year));
        ((TextView)view.findViewById(R.id.greetText)).setText(isEve?R.string.ny_eve_text:R.string.ny_new_text);
        View results=view.findViewById(R.id.greetResults);
        results.setVisibility(year-1==HalNewYear.RESULTS_YEAR?View.VISIBLE:View.GONE);
        results.setOnClickListener((View v)->startActivity(new Intent(this,YearActivity.class)));
        view.findViewById(R.id.greetClose).setOnClickListener((View v)->{
            HalNewYear.closeGreet(this,greet);
            chatListAdapter.setGreet(null);
        });
    }

    private void checkNewYear() {
        newYearHandler.removeCallbacks(newYearTick);
        if(chatListAdapter==null)return;
        HalNewYear.resetFuture(this);
        chatListAdapter.setGreet(HalNewYear.getGreet(this));
        if(!NewYearView.isSeason())return;
        //Во время обучения салют закрыт подсказками: покажем после него
        if(!isTraining&&HalNewYear.isPartyTime(this))showParty();
        newYearHandler.postDelayed(newYearTick,Math.min(HalNewYear.getMsToMidnight(),NEW_YEAR_INTERVAL));
    }

    /**
     * Салют с поздравлением поверх списка на 7 секунд, один раз за год
     *
     * @return void
     */
    private void showParty() {
        HalNewYear.setPartyShown(this);
        View party=findViewById(R.id.newYearParty);
        String title=getString(R.string.ny_new_title,HalNewYear.getYear());
        party.setVisibility(View.VISIBLE);
        ((TextView)findViewById(R.id.newYearPartyTitle)).setText(title);
        findViewById(R.id.newYearPartyText).setContentDescription(title+" "+getString(R.string.ny_new_text));
        ((SaluteView)findViewById(R.id.newYearSalute)).start(false);
        party.animate().alpha(1).setDuration(PARTY_FADE_MS).start();
        newYearHandler.postDelayed(partyEnd,SaluteView.PARTY_MS);
    }

    private void hideParty() {
        View party=findViewById(R.id.newYearParty);
        party.animate().alpha(0).setDuration(PARTY_FADE_MS).withEndAction(()->{
            ((SaluteView)findViewById(R.id.newYearSalute)).stop();
            party.setVisibility(View.GONE);
        }).start();
    }

    private void selectFilter(int f) {
        filter=f;
        for(int i=0;i<FILTER_IDS.length;i++)findViewById(FILTER_IDS[i]).setSelected(i==f);
        chatListAdapter.setFilter(f);
        chatRecyclerView.scrollToPosition(0);
    }

    /**
     * Что показать вместо пустого списка: загрузку, ошибку, «С чего начнём?» или «Здесь пока пусто» у фильтра. Вызывать из UI-потока
     *
     * @return void
     */
    private void updateListState() {
        if(chatListAdapter==null||chatEmpty==null)return;
        View shown=null;
        if(chatListAdapter.getTotalCount()==0) {
            int count=hc.chatGroupChats.serverChatCount;
            if(count==HalChatGroupChats.SERVER_CHATS_ERROR)shown=chatError;
            //Больше 0 - чаты на сервере есть и сейчас добавляются в БД
            else if(count!=0)shown=chatLoading;
            else if(filter==ChatListAdapter.FILTER_ALL)shown=chatEmpty;
        }
        if(shown==null&&chatListAdapter.getRowCount()==0) {
            bindFilterEmpty();
            shown=chatFilterEmpty;
        }
        for(View v:new View[]{chatEmpty,chatFilterEmpty,chatLoading,chatError})v.setVisibility(v==shown?View.VISIBLE:View.GONE);
        chatRecyclerView.setVisibility(shown==null?View.VISIBLE:View.GONE);
        if(!isTraining&&shown!=chatLoading&&shown!=chatError&&HalTraining.isPending(this,HalTraining.KEY_MAIN)) {
            View root=findViewById(R.id.main);
            root.removeCallbacks(trainingStart);
            root.postDelayed(trainingStart,TRAINING_DELAY);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        //Закрыли панель, которая не дала начать обучение
        if(hasFocus)updateListState();
    }

    /**
     * Обучение на главном экране, один раз после первого входа. Чатов нет - сначала лист «Позовите друзей»
     *
     * @return void
     */
    private void startTraining() {
        //Без фокуса поверх открыт другой экран или панель: начнём, когда вернутся
        if(isTraining||!HalChatFunctionsLib.isAliveContext(this)||!hasWindowFocus()||shareData!=null)return;
        if(HalTraining.isChecking) {
            updateListState();
            return;
        }
        if(!HalTraining.isPending(this,HalTraining.KEY_MAIN))return;
        isTraining=true;
        if(chatListAdapter.getTotalCount()==0&&HalTraining.isPending(this,HalTraining.KEY_INVITE)) {
            HalTraining.setShown(this,HalTraining.KEY_INVITE);
            InviteFriendsSheet.showWelcome(this,hc,this::showTraining);
            return;
        }
        showTraining();
    }

    private void showTraining() {
        if(!HalChatFunctionsLib.isAliveContext(this))return;
        List<TourOverlayView.Step> steps=new ArrayList<>();
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.chatSearch),R.string.tour_search,R.string.tour_search_desc).shape(4,16));
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.addChatImgBtn),R.string.tour_new,R.string.tour_new_desc).shape(4,20));
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.toolbar_scan),R.string.tour_scan,R.string.tour_scan_desc));
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.toolbar_notification),R.string.tour_bell,R.string.tour_bell_desc));
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.tabMeet),R.string.tour_explore,R.string.tour_explore_desc));
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.tabMarket),R.string.tour_shop,R.string.tour_shop_desc));
        steps.add(new TourOverlayView.Step(()->findViewById(R.id.tabProfile),R.string.tour_profile,R.string.tour_profile_desc));
        TourOverlayView.show(findViewById(android.R.id.content),getOnBackPressedDispatcher(),steps,0,0,HalTraining.mainStep,new TourOverlayView.Listener() {
            @Override
            public void onStep(int index) {
                HalTraining.mainStep=index;
            }

            @Override
            public void onEnd(boolean isSkipped) {
                isTraining=false;
                HalTraining.finishPart(hc,HalTraining.KEY_MAIN,isSkipped);
            }
        });
    }

    private void bindFilterEmpty() {
        String title=getString(R.string.cl_filter_empty);
        if(filter==ChatListAdapter.FILTER_AI) {
            HalState.bind(chatFilterEmpty,R.drawable.ic_robot,title,R.string.cl_filter_empty_ai,R.string.cl_filter_action_ai,R.drawable.ic_robot,()->startActivity(new Intent(this,AIListActivity.class)));
        } else if(filter==ChatListAdapter.FILTER_GROUPS) {
            HalState.bind(chatFilterEmpty,R.drawable.ic_chat_people,title,R.string.cl_filter_empty_groups,R.string.cl_filter_action_groups,R.drawable.ic_pluschat,()->startActivity(new Intent(this,AddChatActivity.class)));
        } else {
            HalState.bind(chatFilterEmpty,R.drawable.ic_search,title,R.string.cl_filter_empty_dm,R.string.cl_filter_action_dm,R.drawable.ic_search,this::openSearch);
        }
    }

    private void openSearch() {
        Intent intent=new Intent(this,SearchActivity.class);
        if(shareData!=null)pickChatLauncher.launch(intent.putExtra("pickChat",true));
        else startActivity(intent);
    }

    /**
     * Нижняя панель «Новое» по кнопке «+»: написать другу, группа, чат с ИИ, приглашение
     *
     * @return void
     */
    private void showNewChatSheet() {
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        sheet.setContentView(R.layout.sheet_new_chat);
        sheet.findViewById(R.id.newChatFriend).setOnClickListener((View v)->{
            sheet.dismiss();
            openSearch();
        });
        sheet.findViewById(R.id.newChatGroup).setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,AddChatActivity.class));
        });
        sheet.findViewById(R.id.newChatAI).setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,AIListActivity.class));
        });
        sheet.findViewById(R.id.newChatInvite).setOnClickListener((View v)->{
            sheet.dismiss();
            InviteFriendsSheet.show(this,hc);
        });
        sheet.show();
    }

    @Override
    protected void onResume() {
        super.onResume();

        hc.addEventListener("onNewChat",onNewChatEvent);
        hc.addEventListener("onChatsChecked",onChatsCheckedEvent);
        if(chatListAdapter!=null) {
            chatListAdapter.setBanner(HalPermissions.isBannerShown(this));
            findViewById(R.id.newYearDecor).setVisibility(NewYearView.isSeason()?View.VISIBLE:View.GONE);
        }
        checkNewYear();
        updateListState();
        //События звонков WS HalChat не получает: входящий проверяется при открытии приложения
        HalCall.checkIncoming(this);
    }

    @Override
    protected void onPause() {
        newYearHandler.removeCallbacks(newYearTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        newYearHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        NetRoute.addListener(relayListener);
        updateRelayBanner();
        if(callStrip!=null)callStrip.start();
        if(hc!=null&&hc.chatSpaces!=null) {
            hc.chatSpaces.addListener(spacesListener);
            updateSpacesUnread();
        }
        if(chatListAdapter!=null) {
            HalNotifications.addListener(bellListener);
            updateBell();
            refreshOnline();
            offlineSince=0;
            checkOffline();
        }
    }

    private void checkOffline() {
        offlineHandler.removeCallbacks(offlineTick);
        offlineHandler.postDelayed(offlineTick,OFFLINE_INTERVAL);
        HalChatWS ws=hc.chatWS;
        if(!NetRoute.isOffline(ws!=null&&ws.isReady()))offlineSince=0;
        else if(offlineSince==0)offlineSince=SystemClock.elapsedRealtime();
        updateOfflineBanner();
    }

    private void updateOfflineBanner() {
        View banner=findViewById(R.id.offlineBanner);
        if(banner==null||chatListAdapter==null)return;
        boolean isShown=offlineSince!=0&&SystemClock.elapsedRealtime()-offlineSince>=OFFLINE_DELAY
                &&!NetRoute.isRelay()&&chatListAdapter.getTotalCount()>0;
        banner.setVisibility(isShown?View.VISIBLE:View.GONE);
    }

    private void refreshOnline() {
        onlineHandler.removeCallbacks(onlineRefresh);
        onlineHandler.postDelayed(onlineRefresh,ONLINE_INTERVAL);
        hc.chatGroupChats.refreshLastOnlines().thenRun(()->runOnUiThread(this::updateOnline));
        //Без Google-сервисов push нет, поэтому счётчик колокольчика обновляется и здесь
        HalNotifications.load(hc,true).exceptionally(error->{
            Log.e(TAG,"getNotifications",error);
            return null;
        });
    }

    private void updateBell() {
        int count=HalNotifications.getCount();
        TextView counter=findViewById(R.id.toolbar_notification_count);
        counter.setText(count>9?getString(R.string.hn_ntf_counter_max):String.valueOf(count));
        counter.setVisibility(count>0?View.VISIBLE:View.GONE);
        findViewById(R.id.toolbar_notification).setContentDescription(count>0?getResources().getQuantityString(R.plurals.hn_ntf_desc,count,count):getString(R.string.hn_ntf_title));
    }

    private void updateOnline() {
        if(chatListAdapter!=null&&HalChatFunctionsLib.isAliveContext(this))chatListAdapter.updateOnline();
    }

    @Override
    protected void onStop() {
        onlineHandler.removeCallbacks(onlineRefresh);
        offlineHandler.removeCallbacks(offlineTick);
        HalNotifications.removeListener(bellListener);
        NetRoute.removeListener(relayListener);
        if(callStrip!=null)callStrip.stop();
        if(hc!=null&&hc.chatSpaces!=null)hc.chatSpaces.removeListener(spacesListener);
        super.onStop();
    }

    private final HalChatSpacesI spacesListener=new HalChatSpacesI() {
        @Override
        public void onSpacesChanged(long chatId) {
            updateSpacesUnread();
        }

        @Override
        public void onVoiceChanged(long chatId) {}
    };

    /**
     * Метки непрочитанного в пространствах (item_chat chatSpacesUnread): счёт в фоне, показ в UI-потоке
     *
     * @return void
     */
    private void updateSpacesUnread() {
        CompletableFuture.supplyAsync(hc.chatSpaces::getUnreadTotals).thenAccept(counts->runOnUiThread(()->{
            if(chatListAdapter!=null&&!isFinishing())chatListAdapter.setSpacesUnread(counts);
        }));
    }

    /**
     * Плашка «Ограниченный интернет», пока работает запасной канал (NetRoute, режим RELAY). Вызывать из UI-потока
     *
     * @return void
     */
    private void updateRelayBanner() {
        RelayBanner.update(relayBanner);
        updateOfflineBanner();
    }

    private void onNewChat(Object... args) {
        try {
            if(chatListAdapter!=null) {
                //HCChat chat=hc.chatGroupChats.getChatInfo(data.getLong("fromChat"));
                HCChat chat=(HCChat) args[0];
                if(chat==null)return;
                runOnUiThread(() -> {
                    try {
                        chatListAdapter.addNewChat(chat,hc.chatGroupChats.getLastMessage(chat));
                    } catch (JSONException e) {
                        Log.e(TAG,"onNewChat",e);
                    }
                });

            }
        } catch (Exception e) {
            Log.e(TAG,"onNewChat",e);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        return true;
    }

    //Share data

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleSharedData(intent);
    }

    //NAF SHARE CHAT

    /**
     * Открывает приглашение: hc://join/<uid>/<пароль> или https://halchat.halwarsing.net/join/<id>/<хэш>#<пароль>, приглашение в голосовое /call/...
     * либо личную ссылку halch.at/~ник (/@ник). Без пароля в ссылке его вводит человек. Не вошёл - ссылка ждёт входа
     *
     * @param link Ссылка
     * @return void
     */
    private void openLink(Uri link) {
        if(!hc.isLogIn) {
            pendingLink=link;
            return;
        }
        List<String> segments=link.getPathSegments();
        Intent intent=new Intent(this,JoinChatByLinkActivity.class);
        if("join".equals(link.getHost())&&!segments.isEmpty()) {
            intent.putExtra("chatId",segments.get(0));
            if(segments.size()>1)intent.putExtra("psw",segments.get(1));
        } else if(segments.size()>1&&("join".equals(segments.get(0))||"call".equals(segments.get(0)))) {
            //Приглашение в голосовое: /call/<id>/<пространство>[/<хэш>]#<пароль>
            if("call".equals(segments.get(0))&&segments.size()>2)intent.putExtra("voiceId",segments.get(2));
            intent.putExtra("linkId",segments.get(1));
            intent.putExtra("psw",link.getFragment());
        } else if(!segments.isEmpty()&&(segments.get(0).startsWith("~")||segments.get(0).startsWith("@"))) {
            openNick(HalLinks.parseNick(segments.get(0)));
            return;
        } else {
            return;
        }
        startActivity(intent);
    }

    /**
     * Открывает личку с человеком из ссылки halch.at/~ник. Своя ссылка - остаётся список чатов
     *
     * @param nickname Ник без «~»
     * @return void
     */
    private void openNick(String nickname) {
        if(nickname.equalsIgnoreCase(hc.nickname))return;
        hc.hcapi.searchPeople(nickname).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null||res==null) {
                Toast.makeText(this,R.string.call_failed_network,Toast.LENGTH_SHORT).show();
                return;
            }
            for(HNUser user:HNUser.listFromJson(res.optJSONArray("users"),hc.idUser)) {
                if(!user.nickname.equalsIgnoreCase(nickname))continue;
                //Без autoStart: ссылку мог открыть чужой сайт, новый чат создаём только по нажатию
                startActivity(new Intent(this,CreatePrivateChatActivity.class).putExtra("toId",user.id));
                return;
            }
            Toast.makeText(this,getString(R.string.link_nick_not_found,nickname),Toast.LENGTH_SHORT).show();
        }));
    }

    private void handleSharedData(Intent intent) {
        if(hc==null)return;

        String action=intent.getAction();
        Uri data=intent.getData();

        if(Intent.ACTION_VIEW.equals(action) && data!=null) {
            openLink(data);
        } else if(hc.isLogIn&&pendingLink!=null) {
            Uri link=pendingLink;
            pendingLink=null;
            openLink(link);
        } else if (intent.hasExtra("shared_text")) {
            String text = intent.getStringExtra("shared_text");
            // Отправь в чат
            if(text!=null)shareData=new ShareDataText(text);
        } else if (intent.hasExtra("shared_uri")) {
            Uri uri = Uri.parse(intent.getStringExtra("shared_uri"));
            // Загрузка файла или предпросмотр

            if(uri!=null) {
                ArrayList<Uri> uris=new ArrayList<>();
                uris.add(uri);
                setShareFiles(uris);
            }
        } else if (intent.hasExtra("shared_uris")) {
            setShareFiles(intent.getParcelableArrayListExtra("shared_uris"));
        }
        openSharedChat(intent.getLongExtra("shared_chat",-1));
    }

    /**
     * Запоминает присланные файлы для отправки, копирует и загружает их выбранный чат
     *
     * @param uris Файлы (может быть null)
     * @return void
     */
    private void setShareFiles(ArrayList<Uri> uris) {
        if(uris==null)return;
        ArrayList<Uri> files=new ArrayList<>();
        for(Uri uri:uris)if(uri!=null)files.add(uri);
        if(!files.isEmpty())shareData=new ShareDataFiles(files);
    }

    /**
     * Чат выбран прямо в меню «Поделиться» (HalShareShortcuts): сразу открывает его с присланным.
     * Чата нет (удалён) - остаётся список чатов, присланное отправится в выбранный там чат
     *
     * @param chatId UID чата или -1
     * @return void
     */
    private void openSharedChat(long chatId) {
        if(chatId<0||shareData==null)return;
        HCChat chat=hc.chatGroupChats.getChatInfo(chatId);
        if(chat==null) {
            HalShareShortcuts.removeChat(this,chatId);
            return;
        }
        openChat(chatId,chat.name);
    }
}
