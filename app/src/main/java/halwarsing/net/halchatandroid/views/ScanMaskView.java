package halwarsing.net.halchatandroid.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import halwarsing.net.halchatandroid.R;

//Затемнение сканера с вырезом по рамке scanFrame. Рамка - сосед в той же разметке
public class ScanMaskView extends View {
    //dp: радиус выреза и отступ линии уголков от края hal_scan_frame
    private static final int RADIUS=24;
    private static final int INSET=2;

    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final float density;
    private View frame;

    public ScanMaskView(Context context,@Nullable AttributeSet attrs) {
        super(context,attrs);
        density=getResources().getDisplayMetrics().density;
        paint.setColor(ContextCompat.getColor(context,R.color.halScanMask));
    }

    /**
     * Рамка, по которой делается вырез
     *
     * @param frame View рамки
     * @return void
     */
    public void setFrame(View frame) {
        this.frame=frame;
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->invalidate());
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(0,0,getWidth(),getHeight(),Path.Direction.CW);
        if(frame!=null) {
            float inset=INSET*density,radius=RADIUS*density;
            path.addRoundRect(frame.getLeft()-getLeft()+inset,frame.getTop()-getTop()+inset,
                    frame.getRight()-getLeft()-inset,frame.getBottom()-getTop()-inset,radius,radius,Path.Direction.CW);
        }
        canvas.drawPath(path,paint);
    }
}
