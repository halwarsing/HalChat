package halwarsing.net.halchatandroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import java.util.Locale;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCYear;

/* story - истории итогов года, номера как в прототипе year.html
1 - начало
2 - сообщения
3 - дни на связи
4 - ваше время
5 - месяцы
6 - с кем на связи
7 - самый живой чат
8 - титул года
9 - все вместе
10 - с Новым годом (картинка - SaluteView)
*/

//Картинка истории итогов года: игрушки, снег, часы, подарок. Движется, только пока история текущая и экран виден
public class YearArtView extends View {
    //Размеры в dp. Отступы сверху - от строки состояния
    private static final float ART_PART=0.62f;
    private static final int ART_GAP=8;
    private static final int BALL_UNITS=100;
    private static final int DAYS=365;
    private static final int DAYS_IN_ROW=25;
    private static final int DAYS_ROWS=15;
    private static final int GIFT_SIZE=240;

    //Время в мс
    private static final long SWING_MS=4000;
    private static final long FLY_MS=6000;
    private static final long ONCE_MS=2500; // к этому времени разовые анимации закончены
    private static final Interpolator EASE=new PathInterpolator(0.2f,0.8f,0.2f,1);
    private static final Interpolator BOUNCE=new PathInterpolator(0.3f,1.5f,0.5f,1);

    //Подарок: наклон и сжатие по пятым долям, звёзды {x, y, радиус, талия}
    private static final float[] GIFT_ROTATE={0,-5,5,-4,0,0};
    private static final float[] GIFT_SQUASH={0,0,0,0,1,0};
    private static final int[][] STARS={{-98,-22,14,2},{-74,-72,18,3},{-32,-118,12,2},{-36,-30,12,2},{104,-98,14,2}};
    private static final int[] STAR_COLORS={0xFFF0127E,0xFFFFFFFF,0xFF4A63E8,0xFF12A57C,0xFFFFFFFF};
    private static final int[][] GIFT_DOTS={{64,164},{84,190},{62,212},{176,164},{156,190},{178,212}};

    private final float density;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    //Блик и тень шара в BALL_UNITS
    private final Paint glarePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path path=new Path();
    private final float[] corners=new float[8];
    private final String[] months;

    private int story=0;
    private HCYear year;
    private boolean isLand=false;
    private boolean hasIcon=false;
    private int textTop=0,topInset=0;
    private boolean isActive=false;
    private boolean isMoving=false;
    private long startTime=0;

    public YearArtView(Context context,@Nullable AttributeSet attrs) {
        super(context,attrs);
        density=getResources().getDisplayMetrics().density;
        months=getResources().getStringArray(R.array.year_months_short);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(ResourcesCompat.getFont(context,R.font.manrope_extrabold));
        glarePaint.setShader(new RadialGradient(32,26,26,new int[]{0xB3FFFFFF,0xB3FFFFFF,0x00FFFFFF},new float[]{0,0.19f,1},Shader.TileMode.CLAMP));
        shadePaint.setShader(new RadialGradient(38,34,88,new int[]{0,0,0x47000000},new float[]{0,0.55f,1},Shader.TileMode.CLAMP));
    }

    /**
     * Что рисовать
     *
     * @param story Номер истории 1-10
     * @param year Итоги, null - ещё загружаются
     * @param isLand Телефон на боку: картинка в левой половине
     * @return void
     */
    public void setStory(int story,HCYear year,boolean isLand) {
        if(this.story!=story)setIcon(null);
        this.story=story;
        this.year=year;
        this.isLand=isLand;
        invalidate();
    }

    /**
     * Аватар друга или иконка чата в игрушке
     *
     * @param icon Квадратная картинка, null - первая буква
     * @return void
     */
    public void setIcon(Bitmap icon) {
        hasIcon=icon!=null;
        if(hasIcon) {
            BitmapShader shader=new BitmapShader(icon,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            Matrix matrix=new Matrix();
            matrix.setScale((float)BALL_UNITS/icon.getWidth(),(float)BALL_UNITS/icon.getHeight());
            shader.setLocalMatrix(matrix);
            iconPaint.setShader(shader);
        } else iconPaint.setShader(null);
        invalidate();
    }

    /**
     * Где начинается текст: картинка уступает ему место
     *
     * @param textTop Верх текста, px
     * @param topInset Высота строки состояния, px
     * @return void
     */
    public void setBounds(int textTop,int topInset) {
        if(this.textTop==textTop&&this.topInset==topInset)return;
        this.textTop=textTop;
        this.topInset=topInset;
        invalidate();
    }

    public void setActive(boolean isActive) {
        this.isActive=isActive;
        startTime=SystemClock.uptimeMillis();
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
        boolean isCalm=!ValueAnimator.areAnimatorsEnabled();
        //Без анимаций всё сразу на своих местах
        long t=!isActive?0:isCalm?ONCE_MS:SystemClock.uptimeMillis()-startTime;
        boolean isEndless=true;
        if(story==1) {
            drawSnow(canvas,t,isCalm);
            drawBall(canvas,0.5f,190,110,R.color.halYearToyPink,"2026",isCalm?-1:t,false,false);
        } else if(story==2) {
            drawMessages(canvas,t,isCalm);
        } else if(story==6&&year!=null&&year.friend!=null) {
            drawBall(canvas,0.32f,130,120,R.color.halYearToyBlue,getResources().getString(R.string.year_you),isCalm?-1:t,false,false);
            drawBall(canvas,0.68f,130,150,R.color.halYearToyOrange,getLetter(year.friend.name),isCalm?-1:t,true,false);
        } else if(story==7&&year!=null&&year.chat!=null) {
            drawBall(canvas,0.5f,170,130,R.color.halYearToyGreen,getLetter(year.chat.name),isCalm?-1:t,false,true);
        } else if(story==9) {
            drawBall(canvas,0.18f,64,90,R.color.halYearToyPink,null,isCalm?-1:t,false,false);
            drawBall(canvas,0.48f,84,130,R.color.halYearToySky,null,isCalm?-1:t,true,false);
            drawBall(canvas,0.74f,70,80,R.color.halYearToyOrange,null,isCalm?-1:t,false,false);
        } else {
            isEndless=false;
            if(story==3&&year!=null)drawDays(canvas,t);
            else if(story==4&&year!=null)drawClock(canvas,t);
            else if(story==5&&year!=null)drawMonths(canvas,t);
            else if(story==8)drawGift(canvas,t);
        }
        if(isActive&&isMoving&&(isEndless||t<ONCE_MS))postInvalidateOnAnimation();
    }

    //Геометрия

    private float dp(float value) {
        return value*density;
    }

    private float getArtWidth() {
        return isLand?getWidth()/2f:getWidth();
    }

    private float getArtBottom() {
        return isLand?getHeight():Math.min(getHeight()*ART_PART,textTop-dp(ART_GAP));
    }

    private static float getPart(long t,long delay,long duration) {
        return Math.max(0,Math.min((t-delay)/(float)duration,1));
    }

    //Значение между точками keys, расставленными поровну
    private static float getKey(float[] keys,float part) {
        float at=part*(keys.length-1);
        int i=Math.min((int)at,keys.length-2);
        return keys[i]+(keys[i+1]-keys[i])*(at-i);
    }

    private static String getLetter(String name) {
        return name.isEmpty()?"":new String(Character.toChars(name.codePointAt(0))).toUpperCase(new Locale("ru"));
    }

    private int color(int id) {
        return ContextCompat.getColor(getContext(),id);
    }

    //Рисунки

    /**
     * Ёлочная игрушка на нитке от верха экрана
     *
     * @param canvas Холст
     * @param x Центр, доля ширины картинки
     * @param size Размер, dp
     * @param length Длина нитки, dp
     * @param colorId Цвет, если нет иконки
     * @param text Надпись, может быть null
     * @param t Время от начала истории, -1 - висит ровно
     * @param isBack Качается навстречу
     * @param isSquare Скруглённый квадрат - для иконки чата, шар - для людей
     * @return void
     */
    private void drawBall(Canvas canvas,float x,int size,int length,int colorId,String text,long t,boolean isBack,boolean isSquare) {
        float center=getArtWidth()*x;
        float fit=Math.min(1,getArtBottom()/dp(length+size));
        if(fit<=0)return;
        float angle=t<0?0:-4*(float)Math.cos(Math.PI*t/SWING_MS);
        canvas.save();
        canvas.translate(center,0);
        canvas.rotate(isBack?-angle:angle);
        canvas.scale(fit*density,fit*density);
        paint.setColor(color(R.color.halYearThread));
        canvas.drawRect(-1,0,1,length,paint);

        canvas.save();
        canvas.translate(-size/2f,length);
        canvas.scale((float)size/BALL_UNITS,(float)size/BALL_UNITS);
        //Картинка загружается только для друга и чата, «Вы» - всегда буквы
        boolean isIcon=hasIcon&&(isBack||isSquare);
        paint.setColor(color(colorId));
        drawToy(canvas,isIcon?iconPaint:paint,isSquare);
        if(!isIcon&&text!=null) {
            textPaint.setTextSize(27);
            canvas.drawText(text,BALL_UNITS/2f,BALL_UNITS/2f-(textPaint.ascent()+textPaint.descent())/2,textPaint);
        }
        drawToy(canvas,shadePaint,isSquare);
        drawToy(canvas,glarePaint,isSquare);
        canvas.restore();

        paint.setColor(color(R.color.halYearCap));
        canvas.drawRoundRect(-13,length-9,13,length+4,4,4,paint);
        canvas.restore();
    }

    private void drawToy(Canvas canvas,Paint p,boolean isSquare) {
        if(isSquare)canvas.drawRoundRect(0,0,BALL_UNITS,BALL_UNITS,27,27,p);
        else canvas.drawCircle(BALL_UNITS/2f,BALL_UNITS/2f,BALL_UNITS/2f,p);
    }

    private void drawSnow(Canvas canvas,long t,boolean isCalm) {
        paint.setColor(0xBFFFFFFF);
        for(int i=0;i<18;i++) {
            float fall=isCalm?i*0.06f:(t/1000f+i*0.7f)/(7+i%5)%1;
            float x=getWidth()*(i*37%100)/100f+dp(24)*fall;
            canvas.drawCircle(x+dp(3),(getHeight()+dp(20))*fall-dp(10),dp(3),paint);
        }
    }

    private void drawMessages(Canvas canvas,long t,boolean isCalm) {
        float height=dp(38),from=getHeight()*1.2f-height,to=-dp(60);
        for(int i=0;i<10;i++) {
            float fly=(t+i*600)%FLY_MS/(float)FLY_MS;
            float left=getWidth()*(i*29%70)/100f;
            float top=isCalm?getHeight()*i*0.09f:from+(to-from)*fly;
            boolean isMine=i%2==1;
            for(int j=0;j<corners.length;j++)corners[j]=dp(19);
            //Хвостик: у своих справа внизу, у чужих слева
            int tail=isMine?4:6;
            corners[tail]=corners[tail+1]=dp(5);
            path.rewind();
            path.addRoundRect(left,top,left+dp(80+i*31%90),top+height,corners,Path.Direction.CW);
            paint.setColor(color(isMine?R.color.halYearMsg2:R.color.halYearMsg1));
            canvas.drawPath(path,paint);
        }
    }

    private void drawDays(Canvas canvas,long t) {
        float top=topInset+dp(isLand?32:76),gap=dp(3);
        float bottom=isLand?getArtBottom()-dp(24):getArtBottom();
        float cell=Math.min((getArtWidth()-dp(48)-gap*(DAYS_IN_ROW-1))/DAYS_IN_ROW,(bottom-top-gap*(DAYS_ROWS-1))/DAYS_ROWS);
        if(cell<=0)return;
        float left=(getArtWidth()-(cell+gap)*DAYS_IN_ROW+gap)/2;
        int day=color(R.color.halYearDay),lit=color(R.color.halYearDayLit);
        for(int i=0;i<DAYS;i++) {
            float x=left+(cell+gap)*(i%DAYS_IN_ROW),y=top+(cell+gap)*(i/DAYS_IN_ROW);
            paint.setColor(day);
            canvas.drawRoundRect(x,y,x+cell,y+cell,gap,gap,paint);
            float part=year.litDays[i+1]?getPart(t,i*4L,400):0;
            if(part==0)continue;
            paint.setColor(lit);
            paint.setAlpha(Math.round(part*255));
            canvas.drawRoundRect(x,y,x+cell,y+cell,gap,gap,paint);
        }
    }

    private void drawClock(Canvas canvas,long t) {
        float top=topInset+dp(isLand?24:46);
        float height=isLand?getArtBottom()-top-dp(24):Math.min(getHeight()*0.5f,getArtBottom()-top);
        float size=Math.min(Math.min(getArtWidth()*0.7f,dp(260)),height);
        if(size<=0)return;
        canvas.save();
        canvas.translate((getArtWidth()-size)/2,top+(height-size)/2);
        canvas.scale(size/200,size/200);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(100,100,94,paint);
        linePaint.setColor(color(R.color.halYear4));
        linePaint.setStrokeWidth(6);
        canvas.drawLine(100,14,100,28,linePaint);
        canvas.drawLine(100,172,100,186,linePaint);
        canvas.drawLine(14,100,28,100,linePaint);
        canvas.drawLine(172,100,186,100,linePaint);

        //720 - два оборота
        float angle=(720+HCYear.getMaxIndex(year.hours)%12*30)*EASE.getInterpolation(getPart(t,0,2000));
        canvas.save();
        canvas.rotate(angle,100,100);
        linePaint.setColor(color(R.color.halYearToyPink));
        linePaint.setStrokeWidth(10);
        canvas.drawLine(100,100,100,46,linePaint);
        canvas.restore();
        paint.setColor(color(R.color.halYear3));
        canvas.drawCircle(100,100,9,paint);
        canvas.restore();
    }

    private void drawMonths(Canvas canvas,long t) {
        float top=topInset+dp(isLand?48:72);
        float height=isLand?getArtBottom()-top-dp(16):Math.min(getHeight()*0.56f,getArtBottom()-top);
        //48 - место под шар и подпись
        float max=Math.min(height*0.68f,height-dp(48));
        if(max<=0)return;
        int best=HCYear.getMaxIndex(year.months);
        float step=(getArtWidth()-dp(28))/months.length;
        float grow=EASE.getInterpolation(getPart(t,0,1100));
        textPaint.setTextSize(dp(12));
        for(int i=0;i<months.length;i++) {
            float x=dp(14)+step*(i+0.5f);
            //6-68 % высоты: чем больше сообщений, тем ниже шар
            float part=year.months[best]==0?0:(float)year.months[i]/year.months[best];
            float length=max*(6+62*part)/68*grow;
            float radius=dp(i==best?14:10);
            paint.setColor(color(R.color.halYearThread));
            canvas.drawRect(x-dp(1),top,x+dp(1),top+length,paint);
            paint.setColor(color(i==best?R.color.halYearMonthTop:R.color.halYearMonth));
            canvas.drawCircle(x,top+length+radius,radius,paint);
            canvas.drawText(months[i],x,top+length+radius*2+dp(6)-textPaint.ascent(),textPaint);
        }
    }

    private void drawGift(Canvas canvas,long t) {
        float top=topInset+dp(isLand?48:64);
        float height=isLand?getArtBottom()-top-dp(38):Math.min(getHeight()*0.44f,getArtBottom())-top;
        height=Math.min(height,dp(260));
        if(height<=0)return;
        float scale=Math.min(height,getArtWidth())/GIFT_SIZE;
        float shake=getPart(t,100,700),squash=getKey(GIFT_SQUASH,shake);
        canvas.save();
        canvas.translate((getArtWidth()-GIFT_SIZE*scale)/2,top);
        canvas.scale(scale,scale);
        canvas.rotate(getKey(GIFT_ROTATE,shake),120,240);
        canvas.scale(1+0.06f*squash,1-0.08f*squash,120,240);

        float fly=EASE.getInterpolation(getPart(t,1000,800)),alpha=getPart(t,1000,300);
        for(int i=0;i<STARS.length&&alpha>0;i++) {
            int[] s=STARS[i];
            canvas.save();
            canvas.translate(120+s[0]*fly,116+s[1]*fly);
            canvas.scale(0.2f+0.8f*fly,0.2f+0.8f*fly);
            path.rewind();
            path.moveTo(0,-s[2]);
            path.quadTo(s[3],-s[3],s[2],0);
            path.quadTo(s[3],s[3],0,s[2]);
            path.quadTo(-s[3],s[3],-s[2],0);
            path.quadTo(-s[3],-s[3],0,-s[2]);
            paint.setColor(STAR_COLORS[i]);
            paint.setAlpha(Math.round(alpha*255));
            canvas.drawPath(path,paint);
            canvas.restore();
        }

        drawLid(canvas,BOUNCE.getInterpolation(getPart(t,800,700)));

        for(int i=0;i<corners.length;i++)corners[i]=i<4?0:10;
        path.rewind();
        path.addRoundRect(40,132,200,232,corners,Path.Direction.CW);
        paint.setColor(0xFF6A24D9);
        canvas.drawPath(path,paint);
        paint.setColor(0xFF9248FF);
        for(int[] dot:GIFT_DOTS)canvas.drawCircle(dot[0],dot[1],6,paint);
        paint.setColor(0xFFFF4FA3);
        canvas.drawRect(106,132,134,232,paint);
        paint.setColor(0x382B1600);
        canvas.drawRect(40,132,200,142,paint);
        canvas.restore();
    }

    private void drawLid(Canvas canvas,float open) {
        canvas.save();
        canvas.translate(8*open,-20*open);
        canvas.rotate(20*open,212,134);
        path.rewind();
        path.moveTo(120,98);
        path.cubicTo(92,100,54,88,56,64);
        path.cubicTo(58,40,102,50,120,98);
        path.cubicTo(148,100,186,88,184,64);
        path.cubicTo(182,40,138,50,120,98);
        paint.setColor(0xFFFF4FA3);
        canvas.drawPath(path,paint);
        path.rewind();
        path.moveTo(112,91);
        path.cubicTo(96,90,72,82,73,68);
        path.cubicTo(75,56,100,64,112,91);
        path.moveTo(128,91);
        path.cubicTo(144,90,168,82,167,68);
        path.cubicTo(165,56,140,64,128,91);
        paint.setColor(0xFFC4006F);
        canvas.drawPath(path,paint);
        paint.setColor(0xFF9248FF);
        canvas.drawRoundRect(28,98,212,134,8,8,paint);
        paint.setColor(0xFFFF4FA3);
        canvas.drawRect(104,98,136,134,paint);
        paint.setColor(0xFFFF86C1);
        canvas.drawRoundRect(107,82,133,104,8,8,paint);
        canvas.restore();
    }
}
