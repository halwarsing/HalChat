package halwarsing.net.halchatandroid.main;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.Log;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

//QR-коды (ZXing): распознать и нарисовать
public final class HalQr {
    private static final String TAG="HCAQR";
    //Сторона картинки QR, px, как size в drawQrCard на вебе
    private static final int SIZE=660;
    private static final Map<DecodeHintType,Object> HINTS=Collections.singletonMap(DecodeHintType.TRY_HARDER,true);

    private HalQr() {
    }

    /**
     * Ищет QR-код, в том числе светлый на тёмном. Вызывать не из главного потока
     *
     * @param source Яркость картинки
     * @return Текст кода или null
     */
    public static String decode(LuminanceSource source) {
        String text=read(source);
        return text==null?read(source.invert()):text;
    }

    /**
     * Ищет QR-код на картинке. Вызывать не из главного потока
     *
     * @param bitmap Картинка (не HARDWARE)
     * @return Текст кода или null
     */
    public static String decode(Bitmap bitmap) {
        int width=bitmap.getWidth(),height=bitmap.getHeight();
        int[] pixels=new int[width*height];
        bitmap.getPixels(pixels,0,width,0,0,width,height);
        return decode(new RGBLuminanceSource(width,height,pixels));
    }

    private static String read(LuminanceSource source) {
        try {
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)),HINTS).getText();
        } catch(ReaderException e) {
            //Кода в кадре нет - обычное дело, в лог не пишем
            return null;
        }
    }

    /**
     * Рисует QR-код градиентом темы на прозрачном фоне. Уровень H: в центре поверх кода стоит логотип
     *
     * @param text Ссылка (ASCII)
     * @param start Цвет левого верхнего угла
     * @param end Цвет правого нижнего угла
     * @return Картинка или null, если текст не помещается в код
     */
    public static Bitmap encode(String text,int start,int end) {
        Map<EncodeHintType,Object> hints=new HashMap<>();
        hints.put(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.H);
        hints.put(EncodeHintType.MARGIN,0);
        BitMatrix matrix;
        try {
            matrix=new QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,0,0,hints);
        } catch(WriterException e) {
            Log.e(TAG,"encode",e);
            return null;
        }
        //Целое число пикселей на клетку: иначе между клетками видны щели
        int count=matrix.getWidth(),cell=Math.max(1,SIZE/count),size=count*cell;
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        Paint paint=new Paint();
        paint.setShader(new LinearGradient(0,0,size,size,start,end,Shader.TileMode.CLAMP));
        for(int y=0;y<count;y++) {
            for(int x=0;x<count;x++)if(matrix.get(x,y))canvas.drawRect(x*cell,y*cell,(x+1)*cell,(y+1)*cell,paint);
        }
        return bitmap;
    }
}
