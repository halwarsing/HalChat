package halwarsing.net.halchatandroid.main;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.OnBackPressedDispatcher;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.List;
import java.util.function.Supplier;

import halwarsing.net.halchatandroid.R;

//Обучение поверх окна: затемнение с вырезом по элементу и карточка view_tour_tip со стрелкой к нему
@SuppressLint("ViewConstructor")
public class TourOverlayView extends FrameLayout {
    private static final int FADE_MS=150;
    private static final int MOVE_MS=200;
    //dp: край экрана до карточки, вырез до карточки, стрелка, наименьшая высота выреза
    private static final int EDGE=16;
    private static final int GAP=16;
    private static final int ARROW=9;
    private static final int MIN_HOLE=48;

    public static class Step {
        private final Supplier<View> target;
        private final int title,text;
        private View end;
        private int padding=0,radius=14,next=R.string.tour_next;
        private int[][] points={};

        /**
         * @param target Элемент под вырезом, спрашивается на каждом кадре. null или скрытый - шага нет
         * @param title Заголовок
         * @param text Текст, 0 - вместо него пункты
         */
        public Step(Supplier<View> target,int title,int text) {
            this.target=target;
            this.title=title;
            this.text=text;
        }

        /**
         * @param padding Отступ выреза от элемента, dp
         * @param radius Радиус выреза, dp
         * @return Этот же шаг
         */
        public Step shape(int padding,int radius) {
            this.padding=padding;
            this.radius=radius;
            return this;
        }

        /**
         * @param end Последний элемент, если вырез охватывает несколько
         * @return Этот же шаг
         */
        public Step to(View end) {
            this.end=end;
            return this;
        }

        /**
         * @param points Пункты вместо текста: [иконка, строка]
         * @return Этот же шаг
         */
        public Step points(int[]... points) {
            this.points=points;
            return this;
        }

        /**
         * @param next Текст кнопки вместо «Далее»
         * @return Этот же шаг
         */
        public Step next(int next) {
            this.next=next;
            return this;
        }
    }

    public interface Listener {
        /**
         * @param index Номер показанного шага с 0
         */
        void onStep(int index);

        /**
         * @param isSkipped true - «Пропустить» или «назад», false - пройдены все шаги
         */
        void onEnd(boolean isSkipped);
    }

    private final List<Step> steps;
    private final int before,after;
    private final Listener listener;
    private final View tip;
    private final float density;
    private final Paint scrimPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowLinePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final ViewTreeObserver.OnPreDrawListener preDraw=this::onPreDraw;
    private OnBackPressedCallback backCallback;

    private int index=0;
    private boolean isEnded=false,isTipBelow=true;
    //from - вырез прошлого шага, target - текущего, hole - нарисованный
    private final RectF from=new RectF(),target=new RectF(),hole=new RectF();
    private float fromRadius,radius,moved=1;
    private ValueAnimator animator;

    private TourOverlayView(Context context,List<Step> steps,int before,int after,Listener listener) {
        super(context);
        this.steps=steps;
        this.before=before;
        this.after=after;
        this.listener=listener;
        density=getResources().getDisplayMetrics().density;

        scrimPaint.setColor(ContextCompat.getColor(context,R.color.halTourScrim));
        linePaint.setColor(ContextCompat.getColor(context,R.color.halTourLine));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2));
        arrowPaint.setColor(ContextCompat.getColor(context,R.color.halPanelSolid));
        arrowLinePaint.setColor(ContextCompat.getColor(context,R.color.halStroke2));
        arrowLinePaint.setStyle(Paint.Style.STROKE);
        arrowLinePaint.setStrokeWidth(dp(1));

        tip=LayoutInflater.from(context).inflate(R.layout.view_tour_tip,this,false);
        LayoutParams lp=(LayoutParams)tip.getLayoutParams();
        lp.leftMargin=lp.rightMargin=(int)dp(EDGE);
        addView(tip,lp);
        tip.findViewById(R.id.tourSkip).setOnClickListener((View v)->end(true));
        tip.findViewById(R.id.tourNext).setOnClickListener((View v)->next());
    }

    /**
     * Показывает обучение. Шаги со скрытыми элементами убираются, счёт «N из M» - по оставшимся
     *
     * @param root Содержимое окна (android.R.id.content)
     * @param back «Назад» = «Пропустить», null - «назад» обрабатывает само окно
     * @param steps Шаги (изменяемый список)
     * @param before Сколько шагов уже показано в другом окне
     * @param after Сколько шагов будет после этих в другом окне
     * @param start С какого шага начать
     * @param listener Ход и конец обучения
     * @return void
     */
    public static void show(ViewGroup root,OnBackPressedDispatcher back,List<Step> steps,int before,int after,int start,Listener listener) {
        TourOverlayView overlay=new TourOverlayView(root.getContext(),steps,before,after,listener);
        steps.removeIf(step->!overlay.findRect(step,overlay.target));
        if(steps.isEmpty()) {
            listener.onEnd(false);
            return;
        }
        if(back!=null) {
            overlay.backCallback=new OnBackPressedCallback(true) {
                @Override
                public void handleOnBackPressed() {
                    overlay.end(!overlay.isLast());
                }
            };
            back.addCallback(overlay.backCallback);
        }
        root.addView(overlay,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setAlpha(0);
        overlay.animate().alpha(1).setDuration(FADE_MS);
        overlay.showStep(Math.min(start,steps.size()-1));
    }

    private float dp(float value) {
        return value*density;
    }

    private boolean isLast() {
        return index==steps.size()-1&&after==0;
    }

    private void next() {
        showStep(index+1);
    }

    private void showStep(int i) {
        if(isEnded)return;
        index=i;
        //Элемент мог пропасть, пока шли прошлые шаги
        while(index<steps.size()&&!findRect(steps.get(index),target))steps.remove(index);
        if(index>=steps.size()) {
            end(false);
            return;
        }
        bindTip(steps.get(index));

        from.set(hole);
        fromRadius=radius;
        radius=dp(steps.get(index).radius);
        if(animator!=null)animator.cancel();
        moved=1;
        if(!hole.isEmpty()&&ValueAnimator.areAnimatorsEnabled()) {
            moved=0;
            animator=ValueAnimator.ofFloat(0,1).setDuration(MOVE_MS);
            animator.addUpdateListener(a->{
                moved=(float)a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }
        invalidate();
        listener.onStep(index);
    }

    private void bindTip(Step step) {
        TextView text=tip.findViewById(R.id.tourText);
        ViewGroup list=tip.findViewById(R.id.tourList);
        ((TextView)tip.findViewById(R.id.tourStep)).setText(getContext().getString(R.string.tour_step,before+index+1,before+steps.size()+after));
        ((TextView)tip.findViewById(R.id.tourTitle)).setText(step.title);
        text.setVisibility(step.text==0?GONE:VISIBLE);
        if(step.text!=0)text.setText(step.text);
        list.setVisibility(step.points.length==0?GONE:VISIBLE);
        list.removeAllViews();
        for(int[] point:step.points) {
            View row=LayoutInflater.from(getContext()).inflate(R.layout.item_tour_point,list,false);
            ((ImageView)row.findViewById(R.id.tourPointIcon)).setImageResource(point[0]);
            ((TextView)row.findViewById(R.id.tourPointText)).setText(point[1]);
            list.addView(row);
        }
        tip.findViewById(R.id.tourSkip).setVisibility(isLast()?INVISIBLE:VISIBLE);
        ((Button)tip.findViewById(R.id.tourNext)).setText(isLast()?R.string.tour_done:step.next);
        //TalkBack читает заголовок нового шага
        ViewCompat.setAccessibilityPaneTitle(this,getContext().getString(step.title));
    }

    private void end(boolean isSkipped) {
        if(isEnded)return;
        isEnded=true;
        if(backCallback!=null)backCallback.remove();
        animate().alpha(0).setDuration(FADE_MS).withEndAction(()->{
            if(getParent()!=null)((ViewGroup)getParent()).removeView(this);
        });
        listener.onEnd(isSkipped);
    }

    //Position

    private static boolean findVisible(View view,RectF out) {
        Rect rect=new Rect();
        if(view==null||!view.isShown()||!view.getGlobalVisibleRect(rect))return false;
        out.set(rect);
        return true;
    }

    /**
     * Вырез шага: видимая часть элемента с отступом
     *
     * @param step Шаг
     * @param out Куда записать, в координатах этого View
     * @return true, если элемент виден
     */
    private boolean findRect(Step step,RectF out) {
        RectF rect=new RectF(),end=new RectF();
        if(!findVisible(step.target.get(),rect))return false;
        if(findVisible(step.end,end))rect.union(end);
        int[] at=new int[2];
        getLocationInWindow(at);
        rect.offset(-at[0],-at[1]);
        rect.inset(-dp(step.padding),-dp(step.padding));
        out.set(rect);
        return true;
    }

    //Каждый кадр: элемент может сдвинуться (список обновился, панель ещё выезжает)
    private boolean onPreDraw() {
        if(isEnded||getHeight()==0||index>=steps.size())return true;
        findRect(steps.get(index),target);
        float tipY=placeTip();
        RectF rect=new RectF(
                from.left+(target.left-from.left)*moved,
                from.top+(target.top-from.top)*moved,
                from.right+(target.right-from.right)*moved,
                from.bottom+(target.bottom-from.bottom)*moved);
        if(!rect.equals(hole)||tipY!=tip.getTranslationY()) {
            hole.set(rect);
            tip.setTranslationY(tipY);
            invalidate();
        }
        return true;
    }

    /**
     * Место карточки под вырезом или над ним. Не помещается ни там, ни там (высокий элемент) - вырез становится ниже
     *
     * @return Верх карточки
     */
    private float placeTip() {
        WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(this);
        Insets bars=insets==null?Insets.NONE:insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());
        float top=bars.top+dp(EDGE),bottom=getHeight()-bars.bottom-dp(EDGE);
        float need=tip.getHeight()+dp(GAP);
        isTipBelow=target.bottom+need<=bottom;
        if(!isTipBelow&&target.top-need<top) {
            isTipBelow=target.top-top<bottom-target.bottom;
            if(isTipBelow)target.bottom=Math.max(bottom-need,target.top+dp(MIN_HOLE));
            else target.top=Math.min(top+need,target.bottom-dp(MIN_HOLE));
        }
        float y=isTipBelow?target.bottom+dp(GAP):target.top-need;
        return Math.max(top,Math.min(y,bottom-tip.getHeight()));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(preDraw);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(preDraw);
        if(animator!=null)animator.cancel();
        super.onDetachedFromWindow();
    }

    //Drawing

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        float r=fromRadius+(radius-fromRadius)*moved;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(0,0,getWidth(),getHeight(),Path.Direction.CW);
        path.addRoundRect(hole,r,r,Path.Direction.CW);
        canvas.drawPath(path,scrimPaint);
        canvas.drawRoundRect(hole,r,r,linePaint);
        super.dispatchDraw(canvas);
        drawArrow(canvas);
    }

    //Поверх карточки: основание закрывает её обводку
    private void drawArrow(Canvas canvas) {
        float size=dp(ARROW),side=dp(18)+size;
        float x=Math.max(tip.getLeft()+side,Math.min(hole.centerX(),tip.getRight()-side));
        float base=isTipBelow?tip.getY()+dp(1):tip.getY()+tip.getHeight()-dp(1);
        path.reset();
        path.moveTo(x-size,base);
        path.lineTo(x,isTipBelow?base-size:base+size);
        path.lineTo(x+size,base);
        canvas.drawPath(path,arrowPaint);
        canvas.drawPath(path,arrowLinePaint);
    }

    //Нажатие по вырезу - «Далее», сам элемент не срабатывает. Мимо - ничего
    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if(event.getAction()==MotionEvent.ACTION_UP&&hole.contains(event.getX(),event.getY()))next();
        return true;
    }
}
