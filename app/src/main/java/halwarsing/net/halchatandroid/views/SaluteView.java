package halwarsing.net.halchatandroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

//Салют, как drawFireworks в newyear.js: 7 секунд в полночь или без конца в последней истории итогов. Движется, только пока экран виден
public class SaluteView extends View {
    public static final long PARTY_MS=7000;
    //Последние 1,5 с новых залпов нет, искры догорают
    private static final long BURN_MS=1500;
    private static final long PARTY_STEP_MS=480;
    private static final long LOOP_STEP_MS=800;
    private static final int[] COLORS={0xFFFF2F95,0xFF6DB0FF,0xFF9388FF,0xFFFFCC66,0xFFFFFFFF};

    //Скорость и притяжение в dp в секунду, время в секундах
    private static final int SPARKS=36;
    private static final int POWER=170;
    private static final int GRAVITY=110;
    private static final float DRAG=1.5f;
    private static final float LIFE=1.5f;
    private static final float TAIL=0.06f;
    private static final float MAX_STEP=0.05f;

    //Неподвижный салют при выключенных анимациях: место по ширине и высоте 0-1, радиусы лучей в dp
    private static final float[][] CALM={{0.28f,0.2f},{0.72f,0.15f},{0.52f,0.36f}};
    private static final int[] CALM_COLORS={0xFFFFCC66,0xFFFF2F95,0xFF6DB0FF};
    private static final int CALM_RAYS=14;
    private static final int CALM_START=34;
    private static final int CALM_END=74;

    private static class Spark {
        float x,y,vx,vy;
        float life=1;
        int color;
    }

    private final float density;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random=new Random();
    private final List<Spark> sparks=new ArrayList<>();
    private boolean isStarted=false;
    private boolean isLoop=false;
    private boolean isMoving=false;
    private long startTime,lastTime,nextBurst;

    public SaluteView(Context context,@Nullable AttributeSet attrs) {
        super(context,attrs);
        density=getResources().getDisplayMetrics().density;
        paint.setStrokeWidth(2*density);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    /**
     * Запускает салют сначала
     *
     * @param isLoop true - без конца, false - PARTY_MS
     * @return void
     */
    public void start(boolean isLoop) {
        this.isLoop=isLoop;
        isStarted=true;
        sparks.clear();
        startTime=lastTime=nextBurst=SystemClock.uptimeMillis();
        invalidate();
    }

    public void stop() {
        isStarted=false;
        sparks.clear();
        invalidate();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        isMoving=isVisible&&ValueAnimator.areAnimatorsEnabled();
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if(!isStarted)return;
        if(!ValueAnimator.areAnimatorsEnabled()) {
            drawCalm(canvas);
            return;
        }
        if(!isMoving)return;
        long now=SystemClock.uptimeMillis();
        if(now>=nextBurst&&(isLoop||now-startTime<PARTY_MS-BURN_MS)) {
            addBurst();
            nextBurst=now+(isLoop?LOOP_STEP_MS:PARTY_STEP_MS);
        }
        drawSparks(canvas,Math.min((now-lastTime)/1000f,MAX_STEP));
        lastTime=now;
        if(isLoop||!sparks.isEmpty()||now-startTime<PARTY_MS)postInvalidateOnAnimation();
    }

    private void addBurst() {
        float x=getWidth()*(0.12f+random.nextFloat()*0.76f);
        float y=getHeight()*(0.12f+random.nextFloat()*0.4f);
        int color=COLORS[random.nextInt(COLORS.length)];
        for(int i=0;i<SPARKS;i++) {
            double angle=Math.PI*2*i/SPARKS;
            float speed=POWER*density*(0.35f+random.nextFloat()*0.65f);
            Spark s=new Spark();
            s.x=x;
            s.y=y;
            s.vx=(float)Math.cos(angle)*speed;
            s.vy=(float)Math.sin(angle)*speed;
            s.color=random.nextFloat()<0.2f?0xFFFFFFFF:color;
            sparks.add(s);
        }
    }

    private void drawSparks(Canvas canvas,float dt) {
        float drag=1-DRAG*dt;
        Iterator<Spark> it=sparks.iterator();
        while(it.hasNext()) {
            Spark s=it.next();
            s.life-=dt/LIFE;
            if(s.life<=0) {
                it.remove();
                continue;
            }
            s.vx*=drag;
            s.vy=s.vy*drag+GRAVITY*density*dt;
            s.x+=s.vx*dt;
            s.y+=s.vy*dt;
            paint.setColor(s.color);
            paint.setAlpha(Math.round(s.life*255));
            canvas.drawLine(s.x,s.y,s.x-s.vx*TAIL,s.y-s.vy*TAIL,paint);
        }
    }

    private void drawCalm(Canvas canvas) {
        for(int i=0;i<CALM.length;i++) {
            float x=getWidth()*CALM[i][0],y=getHeight()*CALM[i][1];
            paint.setColor(CALM_COLORS[i]);
            for(int j=0;j<CALM_RAYS;j++) {
                float dx=(float)Math.cos(Math.PI*2*j/CALM_RAYS)*density,dy=(float)Math.sin(Math.PI*2*j/CALM_RAYS)*density;
                canvas.drawLine(x+dx*CALM_START,y+dy*CALM_START,x+dx*CALM_END,y+dy*CALM_END,paint);
            }
        }
    }
}
