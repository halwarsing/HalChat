package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorInflater;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import halwarsing.net.halchatandroid.R;

/* pendingAction - что сделать, когда будет разрешение на микрофон
0 - ничего
1 - позвонить (pendingPeer, pendingNick)
2 - принять входящий
*/

//Экран звонка HalVoice: исходящий, входящий, разговор, конец (activity_call, состояния - HANDOFF 2026-12-19 (5)). Сам звонок - HalCall
public class CallActivity extends AppCompatActivity {
    private static final String TAG="HCACALL";
    private static final String EXTRA_PEER="peerId";
    private static final String EXTRA_NICK="nickname";
    private static final String EXTRA_ACCEPT="accept";
    private static final int REQ_MIC=1;
    private static final int PENDING_NONE=0;
    private static final int PENDING_START=1;
    private static final int PENDING_ACCEPT=2;
    //1100 - сдвиг второго кольца, 2500 - «Звонок завершён» закрывается сам, 4000 - панели видео прячутся без касаний,
    //92 - отступ своего видео под шапкой, 200 - превью доезжает до угла
    private static final long RING_DELAY_MS=1100;
    private static final long END_CLOSE_MS=2500;
    private static final long HIDE_BARS_MS=4000;
    private static final int SELF_TOP_DP=92;
    private static final long SELF_SNAP_MS=200;
    //Увеличение видео собеседника: до 4x щипком, двойное касание - 2.5x
    private static final float ZOOM_MAX=4f;
    private static final float ZOOM_DOUBLE_TAP=2.5f;

    private HalChat hc;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable listener=this::render;
    private final Runnable tick=new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this,1000);
        }
    };

    //Views
    private View callMinimize,callE2ee,callReconnect,callDecryptError,callAvatarBox,callRing1,callRing2,callFailIcon;
    private View callCode,callCodeWait,callControlRow,callHangup,callIncoming,callEndActions,callMic,callSpeaker,callCamera,callAccept;
    private ImageView callAvatar,callSpeakerIcon;
    private TextView callE2eeText,callName,callStatus,callEndTitle,callEndText,callCodeText,callSpeakerLabel;
    private LinearProgressIndicator callEndProgress;
    private Button callRedial,callWrite;

    //Video
    private FrameLayout callRemoteVideo,callSelfVideo;
    private View callVideoShade,callCenter,callVideoInfo,callFlip,callVideoCode,callControls,callHangupSmall,callSelfFrame,callHeader;
    private TextView callVideoName,callVideoTime,callVideoCodeText;
    private boolean videoMode=false;
    private final Runnable hideBars=()->setBarsVisible(false);
    private float dragX,dragY;
    private ScaleGestureDetector scaleDetector;
    private GestureDetector tapDetector;
    private float zoom=1f;
    private boolean peerScreen=false;

    private Animator ring1Anim,ring2Anim,wiggleAnim;
    private ValueAnimator endAnim;
    private String shownIcon;
    private int pendingAction=PENDING_NONE;
    private long pendingPeer;
    private String pendingNick;
    private boolean micDeniedForever=false;
    private BottomSheetDialog micSheet;
    private final HalPermissions permissions=new HalPermissions(this);

    /**
     * Открыть экран и позвонить (из шапки личного чата и профиля собеседника)
     *
     * @param context Экран, с которого звонят
     * @param peerId Кому
     * @param nickname Ник для экрана до ответа сервера, может быть null
     * @return void
     */
    public static void startCall(Context context,long peerId,String nickname) {
        context.startActivity(new Intent(context,CallActivity.class).putExtra(EXTRA_PEER,peerId).putExtra(EXTRA_NICK,nickname));
    }

    public static Intent openIntent(Context context,boolean accept) {
        return new Intent(context,CallActivity.class).putExtra(EXTRA_ACCEPT,accept).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    public static PendingIntent pendingOpen(Context context,boolean accept) {
        return PendingIntent.getActivity(context,accept?2:1,openIntent(context,accept),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        // Экран звонка всегда тёмный, его нижние панели тоже (решение владельца).
        // Не в onCreate: там при светлой теме телефона экран сразу пересоздаётся и теряет панель микрофона
        getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.attachBaseContext(newBase);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        // Поверх блокировки и с включением экрана - showWhenLocked/turnScreenOn в манифесте, они есть только с Android 8.1
        if(Build.VERSION.SDK_INT<27)getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_call);
        bindViews();
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                HalCall call=HalCall.getCurrent();
                // Во время звонка «назад» = свернуть, звонок идёт дальше
                if(call!=null&&call.state==HalCall.STATE_END)close();
                else finish();
            }
        });
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)callSelfFrame.getLayoutParams();
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            lp.topMargin=dp(SELF_TOP_DP)+bars.top;
            callSelfFrame.setLayoutParams(lp);
            return insets;
        });

        if(savedInstanceState!=null) {
            pendingAction=savedInstanceState.getInt("pendingAction",PENDING_NONE);
            pendingPeer=savedInstanceState.getLong("pendingPeer");
            pendingNick=savedInstanceState.getString("pendingNick");
        } else {
            handleIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        render();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("pendingAction",pendingAction);
        outState.putLong("pendingPeer",pendingPeer);
        outState.putString("pendingNick",pendingNick);
    }

    @Override
    protected void onStart() {
        super.onStart();
        HalCall.addListener(listener);
        handler.post(tick);
        // Вернулись из настроек приложения с разрешением или экран повернули при открытой панели микрофона
        if(pendingAction!=PENDING_NONE)withMic();
    }

    @Override
    protected void onStop() {
        HalCall call=HalCall.getCurrent();
        HalCall.removeListener(listener);
        handler.removeCallbacks(tick);
        handler.removeCallbacks(hideBars);
        // Свёрнутый экран видео не рисует; камера продолжает работать (сервис с типом camera)
        if(call!=null) {
            call.unbindVideo(callRemoteVideo);
            call.unbindVideo(callSelfVideo);
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if(micSheet!=null)micSheet.dismiss();
        // Без слушателя: отмена при повороте не должна закрывать итог звонка
        if(endAnim!=null) {
            endAnim.removeAllListeners();
            endAnim.cancel();
        }
        stopAnim(ring1Anim);
        stopAnim(ring2Anim);
        stopAnim(wiggleAnim);
        super.onDestroy();
    }

    private void bindViews() {
        callMinimize=findViewById(R.id.callMinimize);
        callE2ee=findViewById(R.id.callE2ee);
        callE2eeText=findViewById(R.id.callE2eeText);
        callReconnect=findViewById(R.id.callReconnect);
        callDecryptError=findViewById(R.id.callDecryptError);
        callAvatarBox=findViewById(R.id.callAvatarBox);
        callRing1=findViewById(R.id.callRing1);
        callRing2=findViewById(R.id.callRing2);
        callAvatar=findViewById(R.id.callAvatar);
        callFailIcon=findViewById(R.id.callFailIcon);
        callName=findViewById(R.id.callName);
        callStatus=findViewById(R.id.callStatus);
        callEndTitle=findViewById(R.id.callEndTitle);
        callEndText=findViewById(R.id.callEndText);
        callCode=findViewById(R.id.callCode);
        callCodeText=findViewById(R.id.callCodeText);
        callCodeWait=findViewById(R.id.callCodeWait);
        callEndProgress=findViewById(R.id.callEndProgress);
        callControlRow=findViewById(R.id.callControlRow);
        callMic=findViewById(R.id.callMic);
        callSpeaker=findViewById(R.id.callSpeaker);
        callSpeakerIcon=findViewById(R.id.callSpeakerIcon);
        callSpeakerLabel=findViewById(R.id.callSpeakerLabel);
        callCamera=findViewById(R.id.callCamera);
        callHangup=findViewById(R.id.callHangup);
        callIncoming=findViewById(R.id.callIncoming);
        callAccept=findViewById(R.id.callAccept);
        callEndActions=findViewById(R.id.callEndActions);
        callRedial=findViewById(R.id.callRedial);
        callWrite=findViewById(R.id.callWrite);
        callRemoteVideo=findViewById(R.id.callRemoteVideo);
        callSelfVideo=findViewById(R.id.callSelfVideo);
        callVideoShade=findViewById(R.id.callVideoShade);
        callCenter=findViewById(R.id.callCenter);
        callVideoInfo=findViewById(R.id.callVideoInfo);
        callVideoName=findViewById(R.id.callVideoName);
        callVideoTime=findViewById(R.id.callVideoTime);
        callFlip=findViewById(R.id.callFlip);
        callVideoCode=findViewById(R.id.callVideoCode);
        callVideoCodeText=findViewById(R.id.callVideoCodeText);
        callControls=findViewById(R.id.callControls);
        callHangupSmall=findViewById(R.id.callHangupSmall);
        callSelfFrame=findViewById(R.id.callSelfFrame);
        callHeader=(View)callMinimize.getParent();

        callMinimize.setOnClickListener((View v)->finish());
        callHangup.setOnClickListener((View v)->hangup());
        callHangupSmall.setOnClickListener((View v)->hangup());
        callCamera.setOnClickListener((View v)->toggleCamera());
        callFlip.setOnClickListener((View v)->{
            HalCall call=HalCall.getCurrent();
            if(call!=null)call.flipCamera();
        });
        callVideoCode.setOnClickListener((View v)->showCodeSheet());
        bindVideoGestures();
        callSelfFrame.setOnTouchListener(this::onSelfTouch);
        findViewById(R.id.callDecline).setOnClickListener((View v)->{
            HalCall call=HalCall.getCurrent();
            if(call!=null)call.decline();
        });
        callAccept.setOnClickListener((View v)->{
            pendingAction=PENDING_ACCEPT;
            withMic();
        });
        callMic.setOnClickListener((View v)->{
            HalCall call=HalCall.getCurrent();
            if(call!=null)call.setMicMuted(!call.micMuted);
        });
        callSpeaker.setOnClickListener((View v)->onSpeakerClick());
        callCode.setOnClickListener((View v)->showCodeSheet());
        callRedial.setOnClickListener((View v)->redial());
        callWrite.setOnClickListener((View v)->{
            HalCall call=HalCall.getCurrent();
            if(call!=null)startActivity(new Intent(this,CreatePrivateChatActivity.class).putExtra("toId",call.peerId));
            close();
        });
        findViewById(R.id.callClose).setOnClickListener((View v)->close());
    }

    /**
     * Начинает звонок или принимает входящий, если это просит Intent
     *
     * @param intent Intent из startCall или openIntent
     * @return void
     */
    private void handleIntent(Intent intent) {
        long peer=intent.getLongExtra(EXTRA_PEER,-1);
        HalCall call=HalCall.getCurrent();
        if((intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0)return;
        if(peer>0) {
            // Звонок уже идёт - просто показываем его
            if(HalCall.isActive())return;
            pendingAction=PENDING_START;
            pendingPeer=peer;
            pendingNick=intent.getStringExtra(EXTRA_NICK);
            withMic();
        } else if(intent.getBooleanExtra(EXTRA_ACCEPT,false)&&call!=null&&call.state==HalCall.STATE_INCOMING) {
            pendingAction=PENDING_ACCEPT;
            withMic();
        }
    }

    private boolean hasMic() {
        return ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }

    //Позвонить или принять, когда есть микрофон; иначе панель «Нужен микрофон»
    private void withMic() {
        if(hasMic())runPending();
        else showMicSheet();
    }

    private void runPending() {
        HalCall call=HalCall.getCurrent();
        int action=pendingAction;
        pendingAction=PENDING_NONE;
        if(micSheet!=null)micSheet.dismiss();
        if(action==PENDING_START) {
            HalCall.clear();
            HalCall.startOutgoing(this,pendingPeer,pendingNick);
        } else if(action==PENDING_ACCEPT&&call!=null) {
            call.accept();
        }
        render();
    }

    private void showMicSheet() {
        Button allow;
        if(micSheet!=null&&micSheet.isShowing())return;
        micDeniedForever=!HalPermissions.canRequest(this,Manifest.permission.RECORD_AUDIO);
        micSheet=new BottomSheetDialog(this);
        micSheet.setContentView(R.layout.sheet_call_mic);
        allow=micSheet.findViewById(R.id.callMicAllow);
        if(allow!=null) {
            if(micDeniedForever)allow.setText(R.string.call_mic_settings);
            allow.setOnClickListener((View v)->{
                if(micDeniedForever) {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));
                } else {
                    HalPermissions.setAsked(this,Manifest.permission.RECORD_AUDIO);
                    ActivityCompat.requestPermissions(this,new String[]{Manifest.permission.RECORD_AUDIO},REQ_MIC);
                }
            });
        }
        View later=micSheet.findViewById(R.id.callMicLater);
        if(later!=null)later.setOnClickListener((View v)->micSheet.cancel());
        micSheet.setOnCancelListener(d->{
            // Без микрофона не звоним; входящий продолжает звонить, его можно отклонить
            if(pendingAction==PENDING_START&&HalCall.getCurrent()==null)finish();
            pendingAction=PENDING_NONE;
        });
        micSheet.show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,@NonNull String[] permissions,@NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode!=REQ_MIC)return;
        if(grantResults.length>0&&grantResults[0]==PackageManager.PERMISSION_GRANTED) {
            runPending();
        } else if(!ActivityCompat.shouldShowRequestPermissionRationale(this,Manifest.permission.RECORD_AUDIO)) {
            // Система больше не спрашивает: только через настройки
            micDeniedForever=true;
            Button allow=micSheet==null?null:micSheet.findViewById(R.id.callMicAllow);
            if(allow!=null)allow.setText(R.string.call_mic_settings);
        }
    }

    private void hangup() {
        HalCall call=HalCall.getCurrent();
        if(call!=null)call.hangup();
    }

    private void redial() {
        HalCall call=HalCall.getCurrent();
        if(call==null)return;
        pendingAction=PENDING_START;
        pendingPeer=call.peerId;
        pendingNick=call.nickname;
        withMic();
    }

    private void close() {
        HalCall.clear();
        finish();
    }

    private static void show(View v,boolean on) {
        v.setVisibility(on?View.VISIBLE:View.GONE);
    }

    /**
     * Показывает текущее состояние HalCall (вызывается на каждое изменение и раз в секунду для таймера)
     *
     * @return void
     */
    private void render() {
        HalCall call=HalCall.getCurrent();
        boolean incoming,end,ringing,talk,failed;
        if(isFinishing())return;
        if(call==null) {
            // Ждём разрешения на микрофон перед звонком
            if(pendingAction==PENDING_START) {
                callName.setText(pendingNick==null?"":"~"+pendingNick);
                callStatus.setText(R.string.call_connecting);
                callMic.setEnabled(false);
                return;
            }
            finish();
            return;
        }
        if(call.state==HalCall.STATE_END&&call.endReason==HalCall.END_INCOMING_GONE) {
            close();
            return;
        }
        HalPermissions.onCallShown();
        incoming=call.state==HalCall.STATE_INCOMING;
        end=call.state==HalCall.STATE_END;
        ringing=incoming||call.state==HalCall.STATE_OUTGOING;
        talk=call.state==HalCall.STATE_TALK;
        failed=end&&(call.endReason==HalCall.END_FAILED_SERVER||call.endReason==HalCall.END_FAILED_NETWORK);

        callName.setText(call.getDisplayName());
        if(call.icon!=null&&!call.icon.isEmpty()&&!call.icon.equals(shownIcon)) {
            shownIcon=call.icon;
            HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,call.icon,callAvatar);
        }
        callMinimize.setVisibility(incoming||end?View.INVISIBLE:View.VISIBLE);
        callE2eeText.setText(incoming?R.string.call_e2ee_incoming:R.string.call_e2ee);
        show(callAvatarBox,!failed);
        show(callFailIcon,failed);
        show(callName,!failed);
        callAvatar.setAlpha(end&&!failed||talk&&call.decryptError?0.55f:1f);
        setRings(ringing);

        show(callStatus,!end);
        if(incoming)callStatus.setText(R.string.call_incoming);
        else if(call.state==HalCall.STATE_OUTGOING)callStatus.setText(call.connected?R.string.call_ringing:R.string.call_connecting);
        else if(call.state==HalCall.STATE_WAIT_KEY)callStatus.setText(R.string.call_answered);
        else if(talk)callStatus.setText(HalCall.formatDuration(call.getTalkSeconds()));
        show(callCodeWait,call.state==HalCall.STATE_WAIT_KEY);
        show(callCode,talk&&!call.decryptError);
        if(talk&&call.code!=null) {
            callCodeText.setText(call.code);
            callCode.setContentDescription(getString(R.string.call_code_desc,call.code));
        }
        show(callReconnect,!end&&call.reconnecting);
        show(callDecryptError,talk&&call.decryptError);

        show(callControlRow,!incoming&&!end);
        show(callIncoming,incoming);
        setWiggle(incoming);
        callMic.setEnabled(talk);
        callMic.setSelected(call.micMuted);
        setState(callMic,!call.micMuted);
        callCamera.setEnabled(talk);
        callCamera.setSelected(call.cameraOn);
        setState(callCamera,call.cameraOn);
        renderSpeaker();
        renderVideo(call,talk,!incoming&&!end);
        renderEnd(call,end,failed);
    }

    /**
     * Видео: собеседник с камерой - на весь экран, панели на «стекле» и прячутся; своя камера - превью в углу.
     * Только своя камера - экран остаётся как при аудио, с превью
     *
     * @param call Звонок
     * @param talk Идёт разговор
     * @param inCall Не входящий и не конец (видна «Положить»)
     * @return void
     */
    private void renderVideo(HalCall call,boolean talk,boolean inCall) {
        boolean peerVideo=talk&&call.bindPeerVideo(callRemoteVideo);
        boolean selfVideo=talk&&call.bindSelfVideo(callSelfVideo);
        show(callRemoteVideo,peerVideo);
        show(callVideoShade,peerVideo);
        show(callCenter,!peerVideo);
        show(callE2ee,!peerVideo);
        show(callVideoInfo,peerVideo);
        show(callVideoCode,peerVideo&&call.code!=null&&!call.decryptError);
        show(callHangup,inCall&&!peerVideo);
        show(callHangupSmall,inCall&&peerVideo);
        show(callSelfFrame,selfVideo);
        callFlip.setVisibility(selfVideo?View.VISIBLE:View.INVISIBLE);
        callControls.setBackgroundResource(peerVideo?R.drawable.hal_call_glass:0);
        if(peerVideo) {
            callVideoName.setText(call.getDisplayName());
            callVideoTime.setText(HalCall.formatDuration(call.getTalkSeconds()));
            if(call.code!=null)callVideoCodeText.setText(call.code);
        }
        // Экран ↔ камера - другой кадр, старое увеличение к нему не подходит
        if(peerVideo&&peerScreen!=call.isPeerScreenShare()) {
            peerScreen=!peerScreen;
            applyZoom(1f,0,0);
        }
        if(peerVideo&&!videoMode) {
            videoMode=true;
            handler.postDelayed(hideBars,HIDE_BARS_MS);
        } else if(!peerVideo&&videoMode) {
            videoMode=false;
            applyZoom(1f,0,0);
            setBarsVisible(true);
        }
    }

    private void setBarsVisible(boolean on) {
        int v=on?View.VISIBLE:View.INVISIBLE;
        handler.removeCallbacks(hideBars);
        callHeader.setVisibility(v);
        callControls.setVisibility(v);
    }

    //Касание по видео: показать панели (и спрятать снова через 4 с) или спрятать сразу
    private void toggleBars() {
        if(callControls.getVisibility()==View.VISIBLE) {
            setBarsVisible(false);
        } else {
            setBarsVisible(true);
            handler.postDelayed(hideBars,HIDE_BARS_MS);
        }
    }

    /**
     * Жесты по видео собеседника: касание - панели, щипок - увеличение, двойное касание - увеличить в точке / сбросить,
     * перетаскивание увеличенной картинки. Масштабируется контейнер callRemoteVideo (внутри TextureView)
     *
     * @return void
     */
    private void bindVideoGestures() {
        scaleDetector=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(@NonNull ScaleGestureDetector d) {
                setBarsVisible(false);
                return true;
            }

            @Override
            public boolean onScale(@NonNull ScaleGestureDetector d) {
                zoomAround(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY());
                return true;
            }
        });
        tapDetector=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(@NonNull MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                toggleBars();
                return true;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if(zoom>1f)applyZoom(1f,0,0);
                else zoomAround(ZOOM_DOUBLE_TAP,e.getX(),e.getY());
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1,@NonNull MotionEvent e2,float dx,float dy) {
                if(zoom>1f)applyZoom(zoom,callRemoteVideo.getTranslationX()-dx,callRemoteVideo.getTranslationY()-dy);
                return true;
            }
        });
        findViewById(R.id.callRoot).setOnTouchListener((View v,MotionEvent e)->{
            if(!videoMode)return false;
            scaleDetector.onTouchEvent(e);
            if(!scaleDetector.isInProgress())tapDetector.onTouchEvent(e);
            return true;
        });
    }

    //Новое увеличение так, чтобы точка под пальцами осталась на месте (центр масштаба - центр видео)
    private void zoomAround(float newZoom,float fx,float fy) {
        float z=Math.max(1f,Math.min(ZOOM_MAX,newZoom));
        float s=z/zoom;
        float cx=callRemoteVideo.getWidth()/2f;
        float cy=callRemoteVideo.getHeight()/2f;
        applyZoom(z,(fx-cx)*(1-s)+callRemoteVideo.getTranslationX()*s,(fy-cy)*(1-s)+callRemoteVideo.getTranslationY()*s);
    }

    //Увеличение и сдвиг; картинка не уезжает за края экрана
    private void applyZoom(float z,float tx,float ty) {
        float maxX=(z-1f)*callRemoteVideo.getWidth()/2f;
        float maxY=(z-1f)*callRemoteVideo.getHeight()/2f;
        zoom=z;
        callRemoteVideo.setScaleX(z);
        callRemoteVideo.setScaleY(z);
        callRemoteVideo.setTranslationX(Math.max(-maxX,Math.min(maxX,tx)));
        callRemoteVideo.setTranslationY(Math.max(-maxY,Math.min(maxY,ty)));
    }

    private void toggleCamera() {
        HalCall call=HalCall.getCurrent();
        if(call==null)return;
        if(call.cameraOn) {
            call.setCameraEnabled(false);
        } else {
            //Пока отвечали на запрос, звонок мог закончиться
            permissions.ask(Manifest.permission.CAMERA,getString(R.string.perm_cam_video_text),()->{
                HalCall current=HalCall.getCurrent();
                if(current!=null&&current.state==HalCall.STATE_TALK)current.setCameraEnabled(true);
            });
        }
    }

    //Своё видео перетаскивается пальцем и доезжает до ближайшего угла (не заходя на шапку и панель кнопок)
    private boolean onSelfTouch(View v,MotionEvent e) {
        int margin,left,right,top,bottom;
        float x,y;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN) {
            dragX=v.getTranslationX()-e.getRawX();
            dragY=v.getTranslationY()-e.getRawY();
            return true;
        }
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE) {
            v.setTranslationX(e.getRawX()+dragX);
            v.setTranslationY(e.getRawY()+dragY);
            return true;
        }
        if(e.getActionMasked()!=MotionEvent.ACTION_UP&&e.getActionMasked()!=MotionEvent.ACTION_CANCEL)return false;
        margin=getResources().getDimensionPixelSize(R.dimen.halEdgeWide);
        left=margin-v.getLeft();
        right=((View)v.getParent()).getWidth()-margin-v.getWidth()-v.getLeft();
        top=0;
        bottom=callControls.getTop()-margin-v.getHeight()-v.getTop();
        x=v.getLeft()+v.getTranslationX()+v.getWidth()/2f<((View)v.getParent()).getWidth()/2f?left:right;
        y=v.getTop()+v.getTranslationY()+v.getHeight()/2f<(v.getTop()+callControls.getTop()-margin)/2f?top:Math.max(top,bottom);
        if(ValueAnimator.areAnimatorsEnabled())v.animate().translationX(x).translationY(y).setDuration(SELF_SNAP_MS).start();
        else {
            v.setTranslationX(x);
            v.setTranslationY(y);
        }
        return true;
    }

    private int dp(int value) {
        return Math.round(value*getResources().getDisplayMetrics().density);
    }

    private void setState(View v,boolean on) {
        ViewCompat.setStateDescription(v,getString(on?R.string.call_state_on:R.string.call_state_off));
    }

    private void renderSpeaker() {
        AudioDeviceInfo headset=CallAudio.findHeadset(this);
        int route=CallAudio.getRoute(this);
        callSpeaker.setSelected(route==CallAudio.ROUTE_SPEAKER);
        setState(callSpeaker,route==CallAudio.ROUTE_SPEAKER);
        if(headset==null) {
            callSpeakerIcon.setImageResource(R.drawable.ic_call_speaker);
            callSpeakerLabel.setText(R.string.call_speaker);
        } else if(route==CallAudio.ROUTE_HEADSET) {
            callSpeakerIcon.setImageResource(CallAudio.isBluetooth(headset)?R.drawable.ic_call_bt:R.drawable.ic_call_earpiece);
            callSpeakerLabel.setText(getHeadsetName(headset));
        } else {
            callSpeakerIcon.setImageResource(route==CallAudio.ROUTE_SPEAKER?R.drawable.ic_call_speaker:R.drawable.ic_call_earpiece);
            callSpeakerLabel.setText(route==CallAudio.ROUTE_SPEAKER?R.string.call_speaker:R.string.call_audio_earpiece);
        }
    }

    private String getHeadsetName(AudioDeviceInfo headset) {
        CharSequence name=headset.getProductName();
        return name==null||name.length()==0?getString(R.string.call_audio_headset):name.toString();
    }

    private void renderEnd(HalCall call,boolean end,boolean failed) {
        boolean withActions=end&&(failed||call.endReason==HalCall.END_NO_ANSWER||call.endReason==HalCall.END_DECLINED);
        show(callEndTitle,end);
        show(callEndActions,withActions);
        if(!end) {
            show(callEndText,false);
            show(callEndProgress,false);
            return;
        }
        show(callEndText,true);
        if(failed) {
            callEndTitle.setText(R.string.call_failed);
            callEndText.setText(call.endReason==HalCall.END_FAILED_NETWORK?R.string.call_failed_network
                    :NetRoute.isRelay()?R.string.call_failed_relay:R.string.call_failed_server);
        } else if(call.endReason==HalCall.END_NO_ANSWER) {
            callEndTitle.setText(R.string.call_no_answer);
            callEndText.setText(R.string.call_no_answer_text);
        } else if(call.endReason==HalCall.END_DECLINED) {
            callEndTitle.setText(R.string.call_declined);
            callEndText.setText(R.string.call_declined_text);
        } else {
            callEndTitle.setText(call.endReason==HalCall.END_PEER?R.string.call_ended_peer:R.string.call_ended);
            callEndText.setText(HalCall.formatDuration(call.getTalkSeconds()));
            show(callEndText,call.talkStartMs>0);
            startEndClose();
        }
        callRedial.setText(failed?R.string.call_retry:R.string.call_redial);
        if(callRedial instanceof MaterialButton&&failed)((MaterialButton)callRedial).setIcon(null);
        show(callWrite,!failed);
    }

    //«Звонок завершён»: полоска убывает 2,5 с, потом экран закрывается сам
    private void startEndClose() {
        if(endAnim!=null)return;
        show(callEndProgress,true);
        endAnim=ValueAnimator.ofInt(100,0);
        endAnim.setDuration(END_CLOSE_MS);
        endAnim.addUpdateListener(a->callEndProgress.setProgressCompat((int)a.getAnimatedValue(),false));
        endAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                close();
            }
        });
        // Системные анимации выключены - аниматор сразу в конце, закрытие по таймеру
        if(ValueAnimator.areAnimatorsEnabled())endAnim.start();
        else handler.postDelayed(this::close,END_CLOSE_MS);
    }

    private void setRings(boolean on) {
        show(callRing1,on);
        show(callRing2,on);
        if(on&&ring1Anim==null&&ValueAnimator.areAnimatorsEnabled()) {
            ring1Anim=AnimatorInflater.loadAnimator(this,R.animator.hal_call_ring);
            ring1Anim.setTarget(callRing1);
            ring1Anim.start();
            ring2Anim=AnimatorInflater.loadAnimator(this,R.animator.hal_call_ring);
            ring2Anim.setTarget(callRing2);
            ring2Anim.setStartDelay(RING_DELAY_MS);
            ring2Anim.start();
        } else if(!on) {
            stopAnim(ring1Anim);
            stopAnim(ring2Anim);
            ring1Anim=null;
            ring2Anim=null;
        }
    }

    private void setWiggle(boolean on) {
        if(on&&wiggleAnim==null&&ValueAnimator.areAnimatorsEnabled()) {
            wiggleAnim=AnimatorInflater.loadAnimator(this,R.animator.hal_call_wiggle);
            wiggleAnim.setTarget(callAccept);
            wiggleAnim.start();
        } else if(!on&&wiggleAnim!=null) {
            stopAnim(wiggleAnim);
            wiggleAnim=null;
            callAccept.setRotation(0);
        }
    }

    private static void stopAnim(Animator a) {
        if(a!=null)a.cancel();
    }

    private void onSpeakerClick() {
        if(CallAudio.findHeadset(this)!=null) {
            showAudioSheet();
            return;
        }
        CallAudio.setRoute(this,CallAudio.getRoute(this)==CallAudio.ROUTE_SPEAKER?CallAudio.ROUTE_EARPIECE:CallAudio.ROUTE_SPEAKER);
        renderSpeaker();
    }

    private void showAudioSheet() {
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        AudioDeviceInfo headset=CallAudio.findHeadset(this);
        int route=CallAudio.getRoute(this);
        int[] ids={R.id.callRouteEarpiece,R.id.callRouteSpeaker,R.id.callRouteHeadset};
        sheet.setContentView(R.layout.sheet_call_audio);
        for(int i=0;i<ids.length;i++) {
            View row=sheet.findViewById(ids[i]);
            int r=i;
            if(row==null)continue;
            row.setSelected(route==r);
            row.setOnClickListener((View v)->{
                CallAudio.setRoute(this,r);
                sheet.dismiss();
                renderSpeaker();
            });
        }
        TextView name=sheet.findViewById(R.id.callRouteHeadsetName);
        ImageView icon=sheet.findViewById(R.id.callRouteHeadsetIcon);
        if(headset!=null&&name!=null)name.setText(getHeadsetName(headset));
        if(headset!=null&&icon!=null)icon.setImageResource(CallAudio.isBluetooth(headset)?R.drawable.ic_call_bt:R.drawable.ic_call_earpiece);
        sheet.show();
    }

    private void showCodeSheet() {
        HalCall call=HalCall.getCurrent();
        BottomSheetDialog sheet;
        String[] parts;
        int[] ids={R.id.callCodeD1,R.id.callCodeD2,R.id.callCodeD3};
        if(call==null||call.code==null)return;
        sheet=new BottomSheetDialog(this);
        sheet.setContentView(R.layout.sheet_call_code);
        TextView text=sheet.findViewById(R.id.callCodeSheetText);
        if(text!=null)text.setText(getString(R.string.call_code_text,call.getDisplayName()));
        parts=call.code.split(" ");
        for(int i=0;i<ids.length&&i<parts.length;i++) {
            TextView d=sheet.findViewById(ids[i]);
            if(d!=null)d.setText(parts[i]);
        }
        View digits=sheet.findViewById(R.id.callCodeDigits);
        if(digits!=null)digits.setContentDescription(call.code);
        View done=sheet.findViewById(R.id.callCodeDone);
        if(done!=null)done.setOnClickListener((View v)->sheet.dismiss());
        View mismatch=sheet.findViewById(R.id.callCodeMismatch);
        if(mismatch!=null)mismatch.setOnClickListener((View v)->{
            sheet.dismiss();
            hangup();
        });
        sheet.show();
    }
}
