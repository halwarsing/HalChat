package halwarsing.net.halchatandroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/* mode - что делает текущее касание
0 - ещё не решено
1 - двигает фото
2 - отдано родителю (листание ViewPager2)
3 - тянет вниз, чтобы закрыть
*/
//Фото, которое двигают пальцем и увеличивают щипком. scaleType в разметке: centerCrop - фото закрывает рамку (обрезка), иначе видно целиком (просмотр)
public class ZoomableImageView extends androidx.appcompat.widget.AppCompatImageView {
    private static final float MAX_ZOOM=5f;
    private static final float DOUBLE_TAP_ZOOM=2.5f;
    private static final int MODE_NONE=0,MODE_PAN=1,MODE_PAGE=2,MODE_PULL=3;

    public interface ZoomListener {
        //Масштаб изменён жестом (setZoom и resetZoom не вызывают)
        void onZoom(float zoom);

        //Тянут вниз при обычном масштабе, dy - сдвиг в px. Без этих методов фото вниз не тянется
        default boolean canPull() {return false;}
        default void onPull(float dy) {}
        default void onPullEnd(float dy) {}
    }

    private final Matrix matrix=new Matrix();
    private final boolean isCover;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;
    private ZoomListener listener;
    private ValueAnimator zoomAnim;
    private float zoom=1f;
    //Точка фото (0..1), которая стоит в центре View: не сбивается при повороте и замене превью на оригинал
    private float centerX=0.5f,centerY=0.5f;
    private int mode=MODE_NONE;
    private float downX,downY,downRawY;

    public ZoomableImageView(Context context) {
        this(context,null);
    }

    public ZoomableImageView(Context context,@Nullable AttributeSet attrs) {
        this(context,attrs,0);
    }

    public ZoomableImageView(Context context,@Nullable AttributeSet attrs,int defStyleAttr) {
        super(context,attrs,defStyleAttr);
        isCover=getScaleType()==ScaleType.CENTER_CROP;
        setScaleType(ScaleType.MATRIX);

        scaleDetector=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                zoomTo(zoom*detector.getScaleFactor(),detector.getFocusX(),detector.getFocusY());
                return true;
            }
        });
        scaleDetector.setQuickScaleEnabled(false);

        tapDetector=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(@NonNull MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                return performClick();
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                animateZoom(zoom>1f?1f:DOUBLE_TAP_ZOOM,e.getX(),e.getY());
                return true;
            }

            @Override
            public boolean onScroll(@Nullable MotionEvent e1,@NonNull MotionEvent e2,float distanceX,float distanceY) {
                if(mode==MODE_NONE)chooseMode(e2.getX()-downX,e2.getY()-downY);
                if(mode==MODE_PAN)pan(distanceX,distanceY);
                return true;
            }
        });
        tapDetector.setIsLongpressEnabled(false);
    }

    public void setZoomListener(ZoomListener listener) {
        this.listener=listener;
    }

    /**
     * Масштаб относительно исходного, без изменения точки в центре
     *
     * @param zoom 1..5
     * @return void
     */
    public void setZoom(float zoom) {
        this.zoom=clamp(zoom,1f,MAX_ZOOM);
        updateMatrix();
    }

    public void resetZoom() {
        if(zoomAnim!=null)zoomAnim.cancel();
        centerX=0.5f;
        centerY=0.5f;
        setZoom(1f);
    }

    /**
     * То, что видно в рамке, квадратом. Фото не должно быть аппаратным Bitmap (Glide disallowHardwareConfig)
     *
     * @param size Сторона, px
     * @return Bitmap или null, если фото нет
     */
    public Bitmap getCropped(int size) {
        if(getDrawable()==null||getWidth()==0)return null;
        Bitmap out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        float scale=(float)size/getWidth();
        canvas.scale(scale,scale);
        canvas.concat(matrix);
        getDrawable().draw(canvas);
        return out;
    }

    @Override
    public void setImageDrawable(@Nullable Drawable drawable) {
        super.setImageDrawable(drawable);
        //null - вызов из конструктора ImageView, поля ещё не созданы
        if(matrix!=null)updateMatrix();
    }

    @Override
    protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        updateMatrix();
    }

    //Масштаб картинки в px экрана, 0 - картинки или размеров ещё нет
    private float getScale() {
        Drawable drawable=getDrawable();
        if(drawable==null||drawable.getIntrinsicWidth()<=0||drawable.getIntrinsicHeight()<=0)return 0;
        float scaleX=(float)getWidth()/drawable.getIntrinsicWidth();
        float scaleY=(float)getHeight()/drawable.getIntrinsicHeight();
        return (isCover?Math.max(scaleX,scaleY):Math.min(scaleX,scaleY))*zoom;
    }

    private void updateMatrix() {
        float scale=getScale();
        if(scale<=0)return;
        float width=getDrawable().getIntrinsicWidth()*scale;
        float height=getDrawable().getIntrinsicHeight()*scale;
        centerX=clampCenter(centerX,getWidth(),width);
        centerY=clampCenter(centerY,getHeight(),height);
        matrix.setScale(scale,scale);
        matrix.postTranslate(getWidth()/2f-centerX*width,getHeight()/2f-centerY*height);
        setImageMatrix(matrix);
    }

    //Фото меньше View стоит по центру, больше - не отрывается от края
    private static float clampCenter(float center,float view,float image) {
        if(image<=view)return 0.5f;
        float half=view/2f/image;
        return clamp(center,half,1f-half);
    }

    private static float clamp(float value,float min,float max) {
        return Math.max(min,Math.min(value,max));
    }

    //Масштаб с сохранением точки фото под пальцами
    private void zoomTo(float newZoom,float focusX,float focusY) {
        float oldScale=getScale();
        if(oldScale<=0)return;
        zoom=clamp(newZoom,1f,MAX_ZOOM);
        float newScale=getScale();
        float diff=1f/oldScale-1f/newScale;
        centerX+=(focusX-getWidth()/2f)*diff/getDrawable().getIntrinsicWidth();
        centerY+=(focusY-getHeight()/2f)*diff/getDrawable().getIntrinsicHeight();
        updateMatrix();
        if(listener!=null)listener.onZoom(zoom);
    }

    private void animateZoom(float target,float focusX,float focusY) {
        zoomAnim=ValueAnimator.ofFloat(zoom,target);
        zoomAnim.setDuration(200);
        zoomAnim.addUpdateListener(a->zoomTo((float)a.getAnimatedValue(),focusX,focusY));
        zoomAnim.start();
    }

    private void pan(float distanceX,float distanceY) {
        float scale=getScale();
        if(scale<=0)return;
        centerX+=distanceX/(getDrawable().getIntrinsicWidth()*scale);
        centerY+=distanceY/(getDrawable().getIntrinsicHeight()*scale);
        updateMatrix();
    }

    private void chooseMode(float dx,float dy) {
        boolean isHorizontal=Math.abs(dx)>Math.abs(dy);
        mode=MODE_PAN;
        if(isCover)return;
        if(isHorizontal&&isAtEdge(dx)) {
            mode=MODE_PAGE;
            getParent().requestDisallowInterceptTouchEvent(false);
        } else if(!isHorizontal&&dy>0&&zoom<=1f&&listener!=null&&listener.canPull()) {
            mode=MODE_PULL;
        }
    }

    //Дальше в эту сторону фото не двигается: свайп листает
    private boolean isAtEdge(float dx) {
        float scale=getScale();
        if(scale<=0)return true;
        float width=getDrawable().getIntrinsicWidth()*scale;
        if(width<=getWidth())return true;
        float left=getWidth()/2f-centerX*width;
        return dx>0?left>=-1f:left+width<=getWidth()+1f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            if(zoomAnim!=null)zoomAnim.cancel();
            mode=MODE_NONE;
            downX=event.getX();
            downY=event.getY();
            downRawY=event.getRawY();
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if(action==MotionEvent.ACTION_POINTER_DOWN&&mode!=MODE_PULL) {
            mode=MODE_PAN;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if(mode!=MODE_PULL)scaleDetector.onTouchEvent(event);
        tapDetector.onTouchEvent(event);

        if(mode==MODE_PULL) {
            //Raw: View сама едет за пальцем, её координаты касания не меняются
            float dy=Math.max(0,event.getRawY()-downRawY);
            if(action==MotionEvent.ACTION_MOVE) {
                listener.onPull(dy);
            } else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL) {
                mode=MODE_NONE;
                listener.onPullEnd(action==MotionEvent.ACTION_UP?dy:0);
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
