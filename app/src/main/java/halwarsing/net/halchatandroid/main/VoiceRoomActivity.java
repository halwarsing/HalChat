package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.slider.Slider;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HNUser;

//Групповой голосовой (activity_voice_room): сетка участников, «крупно», меню участника (громкость и «слушать только» - только у себя).
//Всегда тёмный, как звонок. «Назад» и стрелка сворачивают, выходит только «Выйти»
public class VoiceRoomActivity extends AppCompatActivity {
    private static final String EXTRA_CHAT="chatId";
    private static final String EXTRA_VOICE="voiceId";
    private static final String EXTRA_NAME="name";
    private static final String EXTRA_CHAT_NAME="chatName";
    //Ключ «я» в списках экрана (в HalVoiceGroup - null)
    private static final String SELF="";
    //Перерисовка плитки на месте (тот же ViewHolder и рендер видео)
    private static final Object PAYLOAD_STATE=new Object();
    //Как в CallActivity: панели видео прячутся через 4 с, увеличение до 4x, двойное касание - 2.5x
    private static final long HIDE_BARS_MS=4000;
    private static final float ZOOM_MAX=4f;
    private static final float ZOOM_DOUBLE_TAP=2.5f;

    private HalChat hc;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable listener=this::render;
    private final Runnable tick=new Runnable() {
        @Override
        public void run() {
            renderTime();
            handler.postDelayed(this,1000);
        }
    };
    private TextView title,sub,time,soloText,e2eeText;
    private View reconnect,solo,e2eeLock,e2eeWait,e2ee,mic,camera,flip,speaker,focus;
    private ImageView speakerIcon,focusAvatar;
    private TextView focusName;
    private FrameLayout focusVideo;
    private RecyclerView grid,miniList;
    private TileAdapter gridAdapter,miniAdapter;
    private String focusKey=null;
    //Видео крупно: панели, увеличение (сбрасывается при смене участника или экран ↔ камера)
    private View header,controls,focusClose;
    private boolean videoMode=false,barsVisible=true,zoomScreen=false;
    private float zoom=1f;
    private String zoomKey=null;
    private final Runnable hideBars=()->setBarsVisible(false);
    private final HalPermissions permissions=new HalPermissions(this);
    private boolean pendingJoin=false;

    public static Intent joinIntent(Context context,long chatId,String voiceId,String name,String chatName) {
        return new Intent(context,VoiceRoomActivity.class).putExtra(EXTRA_CHAT,chatId).putExtra(EXTRA_VOICE,voiceId)
                .putExtra(EXTRA_NAME,name).putExtra(EXTRA_CHAT_NAME,chatName);
    }

    public static PendingIntent pendingOpen(Context context) {
        Intent intent=new Intent(context,VoiceRoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context,3,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    //Не в onCreate: там при светлой теме телефона экран сразу пересоздаётся и теряет лист «Нужен микрофон»
    @Override
    protected void attachBaseContext(Context newBase) {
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
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_voice_room);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        bindViews();
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if(focusKey!=null)setFocus(null);
                else finish();
            }
        });
        if(savedInstanceState!=null)focusKey=savedInstanceState.getString("focus");
        //Повернули, пока спрашивали микрофон - спрашиваем снова
        if(savedInstanceState==null?getIntent().hasExtra(EXTRA_VOICE):savedInstanceState.getBoolean("pendingJoin"))requestJoin();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("focus",focusKey);
        outState.putBoolean("pendingJoin",pendingJoin);
    }

    @Override
    protected void onStart() {
        super.onStart();
        HalVoiceGroup.addListener(listener);
        handler.post(tick);
        render();
    }

    @Override
    protected void onStop() {
        HalVoiceGroup group=HalVoiceGroup.getCurrent();
        HalVoiceGroup.removeListener(listener);
        handler.removeCallbacks(tick);
        //Свёрнутый экран видео не рисует
        if(group!=null)group.unbindAllVideo();
        super.onStop();
    }

    private void bindViews() {
        title=findViewById(R.id.voiceTitle);
        sub=findViewById(R.id.voiceSub);
        time=findViewById(R.id.voiceTime);
        reconnect=findViewById(R.id.voiceReconnect);
        solo=findViewById(R.id.voiceSolo);
        soloText=findViewById(R.id.voiceSoloText);
        e2ee=findViewById(R.id.voiceE2ee);
        e2eeLock=findViewById(R.id.voiceE2eeLock);
        e2eeWait=findViewById(R.id.voiceE2eeWait);
        e2eeText=findViewById(R.id.voiceE2eeText);
        mic=findViewById(R.id.voiceMic);
        camera=findViewById(R.id.voiceCamera);
        flip=findViewById(R.id.voiceFlip);
        speaker=findViewById(R.id.voiceSpeaker);
        speakerIcon=findViewById(R.id.voiceSpeakerIcon);
        focus=findViewById(R.id.voiceFocus);
        focusVideo=findViewById(R.id.voiceFocusVideo);
        focusAvatar=findViewById(R.id.voiceFocusAvatar);
        focusName=findViewById(R.id.voiceFocusName);
        grid=findViewById(R.id.voiceGrid);
        miniList=findViewById(R.id.voiceMiniList);
        controls=findViewById(R.id.voiceControls);
        focusClose=findViewById(R.id.voiceFocusClose);
        header=(View)findViewById(R.id.voiceMinimize).getParent();
        bindVideoGestures();

        gridAdapter=new TileAdapter(false);
        miniAdapter=new TileAdapter(true);
        grid.setLayoutManager(new GridLayoutManager(this,2));
        grid.setAdapter(gridAdapter);
        miniList.setAdapter(miniAdapter);
        //Без перекрёстного затухания при изменении плитки: видео не перекрывается копией
        ((SimpleItemAnimator)grid.getItemAnimator()).setSupportsChangeAnimations(false);
        ((SimpleItemAnimator)miniList.getItemAnimator()).setSupportsChangeAnimations(false);

        findViewById(R.id.voiceMinimize).setOnClickListener(v->finish());
        findViewById(R.id.voiceFocusClose).setOnClickListener(v->setFocus(null));
        focus.setOnLongClickListener(v->{
            if(focusKey!=null&&!focusKey.isEmpty())showMember(focusKey);
            return true;
        });
        findViewById(R.id.voiceSoloReset).setOnClickListener(v->{
            HalVoiceGroup g=HalVoiceGroup.getCurrent();
            if(g!=null)g.setSolo(null);
        });
        findViewById(R.id.voiceLeave).setOnClickListener(v->{
            HalVoiceGroup g=HalVoiceGroup.getCurrent();
            if(g!=null)g.leave();
            HalVoiceGroup.clear();
            finish();
        });
        mic.setOnClickListener(v->{
            HalVoiceGroup g=HalVoiceGroup.getCurrent();
            if(g!=null)g.setMicMuted(!g.micMuted);
        });
        camera.setOnClickListener(v->toggleCamera());
        flip.setOnClickListener(v->{
            HalVoiceGroup g=HalVoiceGroup.getCurrent();
            if(g!=null)g.flipCamera();
        });
        speaker.setOnClickListener(v->onSpeakerClick());
    }

    //Join

    private void requestJoin() {
        pendingJoin=true;
        permissions.ask(Manifest.permission.RECORD_AUDIO,getString(R.string.perm_mic_room_text,getIntent().getStringExtra(EXTRA_NAME)),this::join,this::join,()->{
            //Без микрофона в голосовой не входим
            pendingJoin=false;
            if(!HalVoiceGroup.isActive())finish();
        });
    }

    private void join() {
        Intent i=getIntent();
        pendingJoin=false;
        HalVoiceGroup.clear();
        HalVoiceGroup g=HalVoiceGroup.join(this,i.getLongExtra(EXTRA_CHAT,0),i.getStringExtra(EXTRA_VOICE),i.getStringExtra(EXTRA_NAME),i.getStringExtra(EXTRA_CHAT_NAME));
        if(g==null) {
            Toast.makeText(this,HalCall.isActive()?R.string.voice_busy_call:R.string.voice_no_password,Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        render();
    }

    private void toggleCamera() {
        HalVoiceGroup g=HalVoiceGroup.getCurrent();
        if(g==null||g.state!=HalVoiceGroup.STATE_LIVE)return;
        if(g.cameraOn)g.setCameraEnabled(false);
        else permissions.ask(Manifest.permission.CAMERA,getString(R.string.perm_cam_video_text),()->{
            HalVoiceGroup current=HalVoiceGroup.getCurrent();
            if(current!=null&&current.state==HalVoiceGroup.STATE_LIVE)current.setCameraEnabled(true);
        });
    }

    //Render

    private void render() {
        HalVoiceGroup g=HalVoiceGroup.getCurrent();
        if(isFinishing()||isDestroyed())return;
        if(g==null) {
            if(!pendingJoin)finish();
            return;
        }
        if(g.state==HalVoiceGroup.STATE_END) {
            if(g.endReason!=HalVoiceGroup.END_LEAVE) {
                String text=g.endReason==HalVoiceGroup.END_SERVER?(g.errorText==null||g.errorText.isEmpty()?getString(R.string.voice_no_access):g.errorText)
                        :getString(g.endReason==HalVoiceGroup.END_NETWORK?R.string.voice_no_network:R.string.voice_lost);
                Toast.makeText(this,text,Toast.LENGTH_LONG).show();
            }
            HalVoiceGroup.clear();
            finish();
            return;
        }
        boolean live=g.state==HalVoiceGroup.STATE_LIVE;
        List<String> people=keys(g);
        title.setText(g.title);
        sub.setText(getString(R.string.voice_sub,g.chatName,getResources().getQuantityString(R.plurals.voice_members,people.size(),people.size())));
        renderTime();
        reconnect.setVisibility(g.reconnecting?View.VISIBLE:View.GONE);
        //До подключения кадры ещё не шифруются: «Ждём шифрование», микрофон недоступен
        e2ee.setBackgroundResource(live?R.drawable.hal_voice_e2ee:R.drawable.hal_call_code);
        e2eeLock.setVisibility(live?View.VISIBLE:View.GONE);
        e2eeWait.setVisibility(live?View.GONE:View.VISIBLE);
        e2eeText.setText(live?R.string.voice_e2ee:R.string.call_key_wait);
        e2eeText.setTextColor(ContextCompat.getColor(this,live?R.color.halOnline:R.color.halMuted));
        mic.setEnabled(live);
        mic.setSelected(g.micMuted);
        camera.setEnabled(live);
        camera.setSelected(g.cameraOn);
        flip.setVisibility(live&&g.cameraOn?View.VISIBLE:View.GONE);
        renderSpeaker();
        if(g.soloIdentity!=null) {
            HNUser u=g.getUser(g.soloIdentity);
            solo.setVisibility(barsVisible?View.VISIBLE:View.GONE);
            soloText.setText(getString(R.string.voice_solo,nick(u,g.soloIdentity)));
        } else {
            solo.setVisibility(View.GONE);
        }
        if(focusKey!=null&&!people.contains(focusKey))focusKey=null;
        GridLayoutManager lm=(GridLayoutManager)grid.getLayoutManager();
        if(lm!=null)lm.setSpanCount(people.size()<=4?2:3);
        gridAdapter.setKeys(people);
        miniAdapter.setKeys(people);
        renderFocus(g);
    }

    private void renderTime() {
        HalVoiceGroup g=HalVoiceGroup.getCurrent();
        time.setText(g==null||g.startedAtMs==0?"":HalCall.formatDuration(g.getSeconds()));
    }

    private static List<String> keys(HalVoiceGroup g) {
        List<String> out=new ArrayList<>();
        for(String id:g.participants())out.add(id==null?SELF:id);
        return out;
    }

    private static String id(String key) {
        return SELF.equals(key)?null:key;
    }

    private String nick(HNUser user,String key) {
        if(SELF.equals(key))return getString(R.string.voice_you);
        return "~"+(user==null?key:user.nickname);
    }

    private void setFocus(String key) {
        focusKey=key;
        render();
    }

    private void renderFocus(HalVoiceGroup g) {
        boolean on=focusKey!=null;
        grid.setVisibility(on?View.GONE:View.VISIBLE);
        miniList.setVisibility(on&&barsVisible?View.VISIBLE:View.GONE);
        focus.setVisibility(on?View.VISIBLE:View.GONE);
        if(!on) {
            g.unbindVideo(focusVideo);
            setVideoMode(false);
            return;
        }
        HNUser u=g.getUser(id(focusKey));
        boolean video=g.bindVideo(id(focusKey),focusVideo,true);
        //Другой участник или экран ↔ камера - другой кадр, старое увеличение к нему не подходит
        boolean screen=video&&g.isScreenShare(id(focusKey));
        if(!focusKey.equals(zoomKey)||screen!=zoomScreen) {
            zoomKey=focusKey;
            zoomScreen=screen;
            applyZoom(1f,0,0);
        }
        setVideoMode(video);
        focusVideo.setVisibility(video?View.VISIBLE:View.GONE);
        focusAvatar.setVisibility(video?View.GONE:View.VISIBLE);
        if(!video&&u!=null)HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,u.icon,focusAvatar);
        focusName.setText(nick(u,focusKey));
        focus.setSelected(g.isSpeaking(id(focusKey)));
    }

    //Video: как в личном звонке (CallActivity) - панели прячутся, щипок, двойное касание, перетаскивание

    /**
     * Режим видео «крупно»: панели прячутся через 4 с, касание - показать/спрятать. Без видео панели всегда видны
     *
     * @param on true - крупно показывается видео
     * @return void
     */
    private void setVideoMode(boolean on) {
        if(on==videoMode)return;
        videoMode=on;
        if(on) {
            //Повёрнут - видео сразу на весь экран, касание вернёт панели
            boolean land=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            handler.removeCallbacks(hideBars);
            if(land)setBarsVisible(false);
            else handler.postDelayed(hideBars,HIDE_BARS_MS);
        } else {
            applyZoom(1f,0,0);
            setBarsVisible(true);
        }
    }

    //GONE, а не INVISIBLE: освободившееся место забирает видео (на повороте - почти весь экран)
    private void setBarsVisible(boolean on) {
        int v=on?View.VISIBLE:View.GONE;
        handler.removeCallbacks(hideBars);
        barsVisible=on;
        header.setVisibility(v);
        controls.setVisibility(v);
        e2ee.setVisibility(v);
        focusClose.setVisibility(v);
        focusName.setVisibility(v);
        miniList.setVisibility(on&&focusKey!=null?View.VISIBLE:View.GONE);
        HalVoiceGroup g=HalVoiceGroup.getCurrent();
        solo.setVisibility(on&&g!=null&&g.soloIdentity!=null?View.VISIBLE:View.GONE);
    }

    private void toggleBars() {
        if(barsVisible) {
            setBarsVisible(false);
        } else {
            setBarsVisible(true);
            handler.postDelayed(hideBars,HIDE_BARS_MS);
        }
    }

    /**
     * Жесты по большому видео: касание - панели, щипок - увеличение до 4x, двойное касание - 2.5x в точке / сброс,
     * перетаскивание увеличенного, долгое нажатие - меню участника. Масштабируется контейнер voiceFocusVideo
     *
     * @return void
     */
    @SuppressLint("ClickableViewAccessibility")
    private void bindVideoGestures() {
        ScaleGestureDetector scale=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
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
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener() {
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
                if(zoom>1f)applyZoom(zoom,focusVideo.getTranslationX()-dx,focusVideo.getTranslationY()-dy);
                return true;
            }

            @Override
            public void onLongPress(@NonNull MotionEvent e) {
                if(focusKey!=null&&!SELF.equals(focusKey))showMember(focusKey);
            }
        });
        focus.setOnTouchListener((v,e)->{
            if(!videoMode)return false;
            scale.onTouchEvent(e);
            if(!scale.isInProgress())tap.onTouchEvent(e);
            return true;
        });
    }

    //Новое увеличение так, чтобы точка под пальцами осталась на месте
    private void zoomAround(float newZoom,float fx,float fy) {
        float z=Math.max(1f,Math.min(ZOOM_MAX,newZoom));
        float s=z/zoom;
        float cx=focusVideo.getWidth()/2f;
        float cy=focusVideo.getHeight()/2f;
        applyZoom(z,(fx-cx)*(1-s)+focusVideo.getTranslationX()*s,(fy-cy)*(1-s)+focusVideo.getTranslationY()*s);
    }

    //Увеличение и сдвиг; картинка не уезжает за края
    private void applyZoom(float z,float tx,float ty) {
        float maxX=(z-1f)*focusVideo.getWidth()/2f;
        float maxY=(z-1f)*focusVideo.getHeight()/2f;
        zoom=z;
        focusVideo.setScaleX(z);
        focusVideo.setScaleY(z);
        focusVideo.setTranslationX(Math.max(-maxX,Math.min(maxX,tx)));
        focusVideo.setTranslationY(Math.max(-maxY,Math.min(maxY,ty)));
    }

    //Speaker

    private void renderSpeaker() {
        AudioDeviceInfo headset=CallAudio.findHeadset(this);
        int route=CallAudio.getRoute(this);
        speaker.setSelected(route==CallAudio.ROUTE_SPEAKER);
        if(headset!=null&&route==CallAudio.ROUTE_HEADSET)speakerIcon.setImageResource(CallAudio.isBluetooth(headset)?R.drawable.ic_call_bt:R.drawable.ic_call_earpiece);
        else speakerIcon.setImageResource(route==CallAudio.ROUTE_SPEAKER?R.drawable.ic_call_speaker:R.drawable.ic_call_earpiece);
    }

    private void onSpeakerClick() {
        if(CallAudio.findHeadset(this)==null) {
            CallAudio.setRoute(this,CallAudio.getRoute(this)==CallAudio.ROUTE_SPEAKER?CallAudio.ROUTE_EARPIECE:CallAudio.ROUTE_SPEAKER);
            renderSpeaker();
            return;
        }
        //Как в звонке: трубка, динамик, гарнитура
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
            row.setOnClickListener(v->{
                CallAudio.setRoute(this,r);
                sheet.dismiss();
                renderSpeaker();
            });
        }
        TextView name=sheet.findViewById(R.id.callRouteHeadsetName);
        CharSequence product=headset==null?null:headset.getProductName();
        if(name!=null&&product!=null&&product.length()>0)name.setText(product);
        sheet.show();
    }

    //Member

    /**
     * Меню участника: «крупно», «слушать только его», громкость 0–200 %, профиль. Всё только у себя
     *
     * @param key identity участника (не я)
     * @return void
     */
    private void showMember(String key) {
        HalVoiceGroup g=HalVoiceGroup.getCurrent();
        if(g==null||SELF.equals(key))return;
        HNUser u=g.getUser(key);
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        sheet.setContentView(R.layout.sheet_voice_member);
        ImageView avatar=sheet.findViewById(R.id.voiceMemberAvatar);
        if(u!=null)HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,u.icon,avatar);
        ((TextView)sheet.findViewById(R.id.voiceMemberName)).setText(nick(u,key));
        boolean isSolo=key.equals(g.soloIdentity);
        ((TextView)sheet.findViewById(R.id.voiceMemberSoloTitle)).setText(isSolo?R.string.voice_solo_reset:R.string.voice_member_solo);
        sheet.findViewById(R.id.voiceMemberSoloDesc).setVisibility(isSolo?View.GONE:View.VISIBLE);
        sheet.findViewById(R.id.voiceMemberFocus).setOnClickListener(v->{
            sheet.dismiss();
            setFocus(key);
        });
        sheet.findViewById(R.id.voiceMemberSolo).setOnClickListener(v->{
            sheet.dismiss();
            g.setSolo(isSolo?null:key);
        });
        Slider volume=sheet.findViewById(R.id.voiceMemberVolume);
        TextView value=sheet.findViewById(R.id.voiceMemberVolumeValue);
        volume.setValue(Math.max(0,Math.min(200,Math.round(g.getVolume(key)/10f)*10)));
        value.setText(getString(R.string.voice_member_volume_value,(int)volume.getValue()));
        volume.addOnChangeListener((s,v,fromUser)->{
            value.setText(getString(R.string.voice_member_volume_value,(int)v));
            if(fromUser)g.setVolume(key,(int)v);
        });
        sheet.findViewById(R.id.voiceMemberProfile).setOnClickListener(v->{
            sheet.dismiss();
            try {
                startActivity(new Intent(this,ChatUserActivity.class).putExtra("uid",Long.parseLong(key)));
            } catch(NumberFormatException e) {
                Toast.makeText(this,R.string.voice_no_access,Toast.LENGTH_SHORT).show();
            }
        });
        sheet.show();
    }

    //Плитки сетки (item_voice_tile) и ленты «крупно» (item_voice_mini)
    private class TileAdapter extends RecyclerView.Adapter<TileAdapter.Holder> {
        private final boolean mini;
        private final List<String> keys=new ArrayList<>();

        TileAdapter(boolean mini) {
            this.mini=mini;
            //Плитка участника остаётся той же при перерисовке: рендер видео не пересоздаётся (иначе видео моргает)
            setHasStableIds(true);
        }

        @SuppressLint("NotifyDataSetChanged")
        void setKeys(List<String> newKeys) {
            if(keys.equals(newKeys)) {
                //Те же участники (говорит, микрофон, видео) - перерисовка на месте, без смены плиток
                notifyItemRangeChanged(0,keys.size(),PAYLOAD_STATE);
                return;
            }
            keys.clear();
            keys.addAll(newKeys);
            notifyDataSetChanged();
        }

        @Override
        public long getItemId(int position) {
            String key=keys.get(position);
            if(SELF.equals(key))return -1;
            try {
                return Long.parseLong(key);
            } catch(NumberFormatException e) {
                return key.hashCode();
            }
        }

        @Override
        public int getItemCount() {
            return keys.size();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(mini?R.layout.item_voice_mini:R.layout.item_voice_tile,parent,false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h,int position) {
            HalVoiceGroup g=HalVoiceGroup.getCurrent();
            String key=keys.get(position);
            if(g==null)return;
            HNUser u=g.getUser(id(key));
            boolean small=!mini&&keys.size()>4;
            if(!mini) {
                //Размеры - только при смене (каждый relayout плитки с видео лишний)
                ViewGroup.LayoutParams lp=h.itemView.getLayoutParams();
                int height=getResources().getDimensionPixelSize(small?R.dimen.halVoiceTileSmall:R.dimen.halVoiceTile);
                if(lp.height!=height) {
                    lp.height=height;
                    h.itemView.setLayoutParams(lp);
                }
                ViewGroup.LayoutParams alp=h.avatar.getLayoutParams();
                int size=Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,small?48:64,getResources().getDisplayMetrics()));
                if(alp.width!=size) {
                    alp.width=alp.height=size;
                    h.avatar.setLayoutParams(alp);
                }
                h.name.setTextSize(TypedValue.COMPLEX_UNIT_SP,small?12:14);
                h.muted.setVisibility(g.isMicOn(id(key))?View.GONE:View.VISIBLE);
            }
            //Видео в сетке и ленте, кроме того, кто сейчас крупно (один рендер на дорожку)
            boolean video=!(mini&&key.equals(focusKey))&&g.bindVideo(id(key),h.video,false);
            h.video.setVisibility(video?View.VISIBLE:View.GONE);
            h.avatar.setVisibility(video?View.GONE:View.VISIBLE);
            if(!video&&u!=null)HalChatFunctionsLib.setImageFromHalDrive(VoiceRoomActivity.this,hc.hd,u.icon,h.avatar);
            h.name.setText(nick(u,key));
            h.itemView.setSelected(g.isSpeaking(id(key)));
            h.itemView.setAlpha(mini&&g.soloIdentity!=null&&!g.soloIdentity.equals(key)?0.4f:1f);
            h.itemView.setOnClickListener(v->setFocus(key));
            h.itemView.setOnLongClickListener(v->{
                if(SELF.equals(key))return false;
                showMember(key);
                return true;
            });
        }

        @Override
        public void onViewRecycled(@NonNull Holder h) {
            HalVoiceGroup g=HalVoiceGroup.getCurrent();
            if(g!=null)g.unbindVideo(h.video);
            super.onViewRecycled(h);
        }

        class Holder extends RecyclerView.ViewHolder {
            final FrameLayout video;
            final ImageView avatar;
            final TextView name;
            final View muted;

            Holder(View v) {
                super(v);
                video=v.findViewById(mini?R.id.voiceMiniVideo:R.id.voiceTileVideo);
                avatar=v.findViewById(mini?R.id.voiceMiniAvatar:R.id.voiceTileAvatar);
                name=v.findViewById(mini?R.id.voiceMiniName:R.id.voiceTileName);
                muted=mini?null:v.findViewById(R.id.voiceTileMuted);
            }
        }
    }
}
