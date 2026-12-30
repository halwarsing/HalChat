package halwarsing.net.halchatandroid.main;

import android.animation.Animator;
import android.animation.AnimatorInflater;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import halwarsing.net.halchatandroid.R;

//Полоса свёрнутого звонка или группового голосового (hal_call_strip) над списком чатов и чатом: таймер, мигающая точка, нажатие - на экран
public class CallStrip {
    private final Activity activity;
    private final View strip;
    private final TextView time,text;
    private final View dot;
    private final Runnable onCallChanged;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable listener=this::update;
    private final Runnable tick=new Runnable() {
        @Override
        public void run() {
            update();
            handler.postDelayed(this,1000);
        }
    };
    private Animator blink;
    private boolean started=false;

    /**
     * Находит полосу в разметке экрана
     *
     * @param activity Экран с подключённым hal_call_strip
     * @param onCallChanged Вызывается при любом изменении звонка (UI-поток), может быть null
     */
    public CallStrip(Activity activity,Runnable onCallChanged) {
        this.activity=activity;
        this.strip=activity.findViewById(R.id.callStrip);
        this.time=strip==null?null:strip.findViewById(R.id.callStripTime);
        this.text=strip==null?null:strip.findViewById(R.id.callStripText);
        this.dot=strip==null?null:strip.findViewById(R.id.callStripDot);
        this.onCallChanged=onCallChanged;
        if(strip!=null)strip.setOnClickListener((View v)->activity.startActivity(new Intent(activity,
                HalVoiceGroup.isActive()?VoiceRoomActivity.class:CallActivity.class)));
    }

    //onStart экрана; повторный вызов ничего не делает (список чатов создаёт полосу и после onStart)
    public void start() {
        if(started)return;
        started=true;
        HalCall.addListener(listener);
        HalVoiceGroup.addListener(listener);
        handler.post(tick);
    }

    //onStop экрана
    public void stop() {
        started=false;
        HalCall.removeListener(listener);
        HalVoiceGroup.removeListener(listener);
        handler.removeCallbacks(tick);
        setBlink(false);
    }

    /**
     * Показывает или прячет полосу: с кем звонок или название голосового, таймер
     *
     * @return void
     */
    private void update() {
        HalCall call=HalCall.getCurrent();
        HalVoiceGroup group=HalVoiceGroup.getCurrent();
        boolean voice=HalVoiceGroup.isActive();
        boolean on=voice||call!=null&&call.state!=HalCall.STATE_INCOMING&&call.state!=HalCall.STATE_END;
        if(onCallChanged!=null)onCallChanged.run();
        if(strip==null)return;
        strip.setVisibility(on?View.VISIBLE:View.GONE);
        if(text!=null&&on)text.setText(voice?activity.getString(R.string.voice_strip,group.title):activity.getString(R.string.call_strip_peer,call.getDisplayName()));
        if(time!=null) {
            if(voice)time.setText(group.startedAtMs>0?HalCall.formatDuration(group.getSeconds()):"");
            else time.setText(on&&call.talkStartMs>0?HalCall.formatDuration(call.getTalkSeconds()):"");
        }
        setBlink(on);
    }

    private void setBlink(boolean on) {
        if(on&&blink==null&&dot!=null&&ValueAnimator.areAnimatorsEnabled()) {
            blink=AnimatorInflater.loadAnimator(strip.getContext(),R.animator.hal_call_blink);
            blink.setTarget(dot);
            blink.start();
        } else if(!on&&blink!=null) {
            blink.cancel();
            blink=null;
        }
    }
}
