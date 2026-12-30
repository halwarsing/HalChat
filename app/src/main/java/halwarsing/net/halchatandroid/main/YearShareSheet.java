package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.app.Activity;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCYear;

//«Поделиться» титулом года (sheet_year_share): картинка, как drawShare на вебе. Чужих имён, иконок и чатов на ней нет: их владельцы не соглашались
public class YearShareSheet {
    private static final String TAG="HCAYEARSHARE";
    private static final String IMAGE_NAME="HalChat-2026";
    private static final String SITE="halchat.halwarsing.net";

    //Картинка, px
    private static final int WIDTH=1080;
    private static final int HEIGHT=1920;
    private static final int LEFT=80;
    private static final int TEXT_WIDTH=920;
    private static final int NUMBER_WIDTH=440;
    private static final int LINE_HEIGHT=150;

    private final Activity activity;
    private final HalPermissions permissions;
    private final HCYear year;
    private final BottomSheetDialog sheet;
    private final Switch nums;
    private final ImageView image;
    private final Typeface regular,bold,extraBold;
    private Bitmap bitmap;

    private YearShareSheet(Activity activity,HalPermissions permissions,HCYear year) {
        this.activity=activity;
        this.permissions=permissions;
        this.year=year;
        regular=ResourcesCompat.getFont(activity,R.font.manrope_regular);
        bold=ResourcesCompat.getFont(activity,R.font.manrope_bold);
        extraBold=ResourcesCompat.getFont(activity,R.font.manrope_extrabold);
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_year_share);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        image=sheet.findViewById(R.id.yearShareImage);
        nums=sheet.findViewById(R.id.yearShareNums);
        if(year.messages==0) {
            nums.setChecked(false);
            sheet.findViewById(R.id.yearShareNumsRow).setVisibility(View.GONE);
        }
        nums.setOnCheckedChangeListener((v,isChecked)->update());
        sheet.findViewById(R.id.yearShareSend).setOnClickListener((View v)->send());
        sheet.findViewById(R.id.yearShareSave).setOnClickListener((View v)->askSave());
        update();
    }

    /**
     * Показывает картинку с титулом года
     *
     * @param activity Экран
     * @param permissions Разрешения экрана: до Android 10 для галереи нужна память
     * @param year Итоги, titles не пустой
     * @return Открытая панель
     */
    public static BottomSheetDialog show(Activity activity,HalPermissions permissions,HCYear year) {
        BottomSheetDialog sheet=new YearShareSheet(activity,permissions,year).sheet;
        sheet.show();
        return sheet;
    }

    private void update() {
        bitmap=draw(nums.isChecked());
        image.setImageBitmap(bitmap);
        image.setContentDescription(activity.getString(R.string.year_share_desc,year.titles.get(0)));
    }

    //Image

    private Bitmap draw(boolean isNums) {
        Bitmap out=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawColor(ContextCompat.getColor(activity,R.color.halYear8));
        drawBall(canvas,paint,190,400,120,R.color.halYearToyBlue);
        drawBall(canvas,paint,890,330,140,R.color.halYearToyGreen);
        drawBall(canvas,paint,540,560,230,R.color.halYearToyPink);
        paint.setColor(ContextCompat.getColor(activity,R.color.white));
        paint.setTextAlign(Paint.Align.CENTER);
        drawText(canvas,paint,String.valueOf(HalNewYear.RESULTS_YEAR),540,606,extraBold,130,TEXT_WIDTH);

        paint.setColor(ContextCompat.getColor(activity,R.color.halYearDark));
        paint.setTextAlign(Paint.Align.LEFT);
        List<String> lines=getLines(paint,year.titles.get(0));
        int top=(isNums?1390:1620)-(lines.size()-1)*LINE_HEIGHT;
        for(int i=0;i<lines.size();i++)drawText(canvas,paint,lines.get(i),LEFT,top+i*LINE_HEIGHT,extraBold,140,TEXT_WIDTH);
        drawText(canvas,paint,activity.getString(R.string.year_share_role),LEFT,top-160,regular,56,TEXT_WIDTH);
        if(isNums) {
            Resources res=activity.getResources();
            drawNumber(canvas,paint,LEFT,year.messages,res.getQuantityString(R.plurals.year_share_messages,year.messages));
            drawNumber(canvas,paint,600,year.days,res.getQuantityString(R.plurals.year_share_days,year.days));
        }
        drawText(canvas,paint,SITE,LEFT,1810,bold,46,TEXT_WIDTH);
        return out;
    }

    private void drawBall(Canvas canvas,Paint paint,int x,int y,int r,int colorId) {
        paint.setColor(ContextCompat.getColor(activity,R.color.halYearDark));
        canvas.drawRect(x-2,0,x+2,y-r,paint);
        paint.setColor(0xFFC9122F);
        canvas.drawRect(x-r*0.16f,y-r*1.12f,x+r*0.16f,y-r*0.92f,paint);
        paint.setColor(ContextCompat.getColor(activity,colorId));
        canvas.drawCircle(x,y,r,paint);
        paint.setColor(0x73FFFFFF);
        canvas.drawCircle(x-r*0.38f,y-r*0.42f,r*0.13f,paint);
    }

    private void drawNumber(Canvas canvas,Paint paint,int x,int value,String label) {
        drawText(canvas,paint,HalChatFunctionsLib.formatCount(value),x,1560,extraBold,100,NUMBER_WIDTH);
        drawText(canvas,paint,label,x,1626,regular,46,NUMBER_WIDTH);
    }

    /**
     * Строка текста, слишком широкая сжимается, как fillText с maxWidth на вебе
     *
     * @param canvas Холст
     * @param paint Кисть с цветом и выравниванием
     * @param text Текст
     * @param x Место по горизонтали
     * @param y Базовая линия
     * @param font Шрифт
     * @param size Размер, px
     * @param maxWidth Наибольшая ширина, px
     * @return void
     */
    private void drawText(Canvas canvas,Paint paint,String text,int x,int y,Typeface font,int size,int maxWidth) {
        paint.setTypeface(font);
        paint.setTextSize(size);
        paint.setTextScaleX(1);
        float width=paint.measureText(text);
        if(width>maxWidth)paint.setTextScaleX(maxWidth/width);
        canvas.drawText(text,x,y,paint);
    }

    private List<String> getLines(Paint paint,String text) {
        paint.setTypeface(extraBold);
        paint.setTextSize(140);
        paint.setTextScaleX(1);
        List<String> lines=new ArrayList<>();
        String line="";
        for(String word:text.split(" ")) {
            String next=line.isEmpty()?word:line+" "+word;
            if(!line.isEmpty()&&paint.measureText(next)>TEXT_WIDTH) {
                lines.add(line);
                line=word;
            } else line=next;
        }
        lines.add(line);
        return lines;
    }

    //Actions

    private void send() {
        Bitmap shown=bitmap;
        CompletableFuture.supplyAsync(()->QrCardActivity.getShareUri(activity,shown,IMAGE_NAME)).thenAccept(uri->activity.runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(activity))return;
            if(uri==null)toast(R.string.year_share_error);
            else QrCardActivity.openShare(activity,uri,R.string.inv_share);
        }));
    }

    //До Android 10 для галереи нужно разрешение на память
    private void askSave() {
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q)save();
        else permissions.ask(Manifest.permission.WRITE_EXTERNAL_STORAGE,activity.getString(R.string.inv_qr_storage_text),this::save);
    }

    private void save() {
        Bitmap shown=bitmap;
        CompletableFuture.supplyAsync(()->{
            try {
                QrCardActivity.saveImage(activity,shown,IMAGE_NAME);
                return true;
            } catch(IOException e) {
                Log.e(TAG,"save",e);
                return false;
            }
        }).thenAccept(isSaved->activity.runOnUiThread(()->toast(isSaved?R.string.inv_qr_saved:R.string.inv_qr_error)));
    }

    private void toast(int text) {
        Toast.makeText(activity.getApplicationContext(),text,Toast.LENGTH_SHORT).show();
    }
}
