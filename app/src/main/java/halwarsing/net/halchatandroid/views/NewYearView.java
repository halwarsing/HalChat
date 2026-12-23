package halwarsing.net.halchatandroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.Calendar;
import java.util.Random;

import halwarsing.net.halchatandroid.R;

//Гирлянда и снег под шапкой списка чатов (DESIGN.md «Новогоднее оформление»). Движется, только пока экран виден
public class NewYearView extends View {
    //Размеры в dp. GARLAND_TOP - от верха шапки, остальные высоты гирлянды - от GARLAND_TOP
    private static final int GARLAND_TOP=40;
    private static final int STEP=30;
    private static final int WIRE_TOP=3;
    private static final int WIRE_CONTROL=13;
    private static final float WIRE_WIDTH=1.5f;
    private static final int BULB_X=3;
    private static final int BULB_Y=4;
    private static final int BULB_CENTER=11;
    private static final int GLOW_RADIUS=11;
    private static final int GLOW_CENTER=12;
    private static final int SNOW_HEIGHT=56;
    private static final int SNOW_START=8;
    private static final int SNOW_SWAY=12;

    private static final int FLAKES=8;
    private static final long LIGHT_MS=3600;
    private static final float LIGHT_MIN=0.2f;
    private static final int[] LIGHTS={R.color.halNyPink,R.color.halNyBlue,R.color.halNyViolet};
    private static final int[] GLOWS={R.color.halNyGlowPink,R.color.halNyGlowBlue,R.color.halNyGlowViolet};

    private final float density;
    private final Paint wirePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint offPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint[] lightPaints=new Paint[LIGHTS.length];
    private final Paint[] glowPaints=new Paint[LIGHTS.length];
    private final Path wire=new Path();
    private int bulbs=0;

    //Снежинки: место по ширине 0-1, радиус в px, время падения в мс, начальная доля падения 0-1
    private final float[] flakeX=new float[FLAKES];
    private final float[] flakeRadius=new float[FLAKES];
    private final long[] flakeMs=new long[FLAKES];
    private final float[] flakePhase=new float[FLAKES];

    private boolean isMoving=false;

    public NewYearView(Context context,@Nullable AttributeSet attrs) {
        super(context,attrs);
        density=getResources().getDisplayMetrics().density;
        wirePaint.setColor(ContextCompat.getColor(context,R.color.halNyWire));
        wirePaint.setStyle(Paint.Style.STROKE);
        wirePaint.setStrokeWidth(WIRE_WIDTH*density);
        offPaint.setColor(ContextCompat.getColor(context,R.color.halNyOff));
        snowPaint.setColor(ContextCompat.getColor(context,R.color.halNySnow));
        for(int i=0;i<LIGHTS.length;i++) {
            lightPaints[i]=new Paint(Paint.ANTI_ALIAS_FLAG);
            lightPaints[i].setColor(ContextCompat.getColor(context,LIGHTS[i]));
            int glow=ContextCompat.getColor(context,GLOWS[i]);
            glowPaints[i]=new Paint(Paint.ANTI_ALIAS_FLAG);
            glowPaints[i].setShader(new RadialGradient(0,0,GLOW_RADIUS*density,glow,glow&0x00FFFFFF,Shader.TileMode.CLAMP));
        }

        Random random=new Random();
        for(int i=0;i<FLAKES;i++) {
            flakeX[i]=(i+random.nextFloat())/FLAKES;
            flakeRadius[i]=(2+random.nextFloat()*3)/2*density;
            flakeMs[i]=7000+random.nextInt(6000);
            flakePhase[i]=random.nextFloat();
        }
    }

    /**
     * Новогодние дни по времени телефона: 23 декабря - 10 января включительно
     *
     * @return true, если украшения показываются
     */
    public static boolean isSeason() {
        Calendar now=Calendar.getInstance();
        int month=now.get(Calendar.MONTH),day=now.get(Calendar.DAY_OF_MONTH);
        return month==Calendar.DECEMBER&&day>=23||month==Calendar.JANUARY&&day<=10;
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        isMoving=isVisible&&ValueAnimator.areAnimatorsEnabled();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        float step=STEP*density;
        bulbs=(int)Math.ceil(w/step);
        wire.reset();
        wire.moveTo(0,WIRE_TOP*density);
        for(int i=0;i<bulbs;i++)wire.quadTo((i+0.5f)*step,WIRE_CONTROL*density,(i+1)*step,WIRE_TOP*density);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        long now=isMoving?SystemClock.uptimeMillis():0;
        drawSnow(canvas,now);
        drawGarland(canvas,now);
        if(isMoving)postInvalidateOnAnimation();
    }

    private void drawSnow(Canvas canvas,long now) {
        canvas.save();
        canvas.clipRect(0,0,getWidth(),SNOW_HEIGHT*density);
        for(int i=0;i<FLAKES;i++) {
            float fall=((float)(now%flakeMs[i])/flakeMs[i]+flakePhase[i])%1;
            float x=flakeX[i]*getWidth()+(float)Math.sin(fall*Math.PI)*SNOW_SWAY*density;
            float y=(fall*(SNOW_HEIGHT+2*SNOW_START)-SNOW_START)*density;
            canvas.drawCircle(x,y,flakeRadius[i],snowPaint);
        }
        canvas.restore();
    }

    private void drawGarland(Canvas canvas,long now) {
        for(int i=0;i<LIGHTS.length;i++) {
            //Цвета сдвинуты на треть периода. Без анимации все горят ровно
            double phase=(double)(now%LIGHT_MS)/LIGHT_MS+i*2.0/LIGHTS.length;
            float light=isMoving?LIGHT_MIN+(1-LIGHT_MIN)*(float)(0.5+0.5*Math.cos(phase*2*Math.PI)):1;
            int alpha=Math.round(light*255);
            lightPaints[i].setAlpha(alpha);
            glowPaints[i].setAlpha(alpha);
        }

        float bulbX=BULB_X*density,bulbY=BULB_Y*density;
        canvas.save();
        canvas.translate(0,GARLAND_TOP*density);
        canvas.drawPath(wire,wirePaint);
        //Начало координат - центр свечения: в нём построены градиенты
        canvas.translate(STEP*density/2,GLOW_CENTER*density);
        float bulbCenter=(BULB_CENTER-GLOW_CENTER)*density;
        for(int i=0;i<bulbs;i++) {
            int color=i%LIGHTS.length;
            canvas.drawOval(-bulbX,bulbCenter-bulbY,bulbX,bulbCenter+bulbY,offPaint);
            canvas.drawCircle(0,0,GLOW_RADIUS*density,glowPaints[color]);
            canvas.drawOval(-bulbX,bulbCenter-bulbY,bulbX,bulbCenter+bulbY,lightPaints[color]);
            canvas.translate(STEP*density,0);
        }
        canvas.restore();
    }
}
