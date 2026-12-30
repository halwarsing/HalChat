package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.RelativeCornerSize;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

//QR-карточка чата или своя («Мой QR-код»): показать, отправить картинкой, сохранить
public class QrCardActivity extends AppCompatActivity {
    private static final String TAG="HCAQRCARD";
    private static final String PREFS="halQr";
    private static final String KEY_THEME="hcQrTheme";
    private static final int[] THEME_IDS={R.id.qrTheme0,R.id.qrTheme1,R.id.qrTheme2,R.id.qrTheme3,R.id.qrTheme4};
    private static final int[] THEME_STARTS={R.color.qrTheme0Start,R.color.qrTheme1Start,R.color.qrTheme2Start,R.color.qrTheme3Start,R.color.qrTheme4Start};
    private static final int[] THEME_ENDS={R.color.qrTheme0End,R.color.qrTheme1End,R.color.qrTheme2End,R.color.qrTheme3End,R.color.qrTheme4End};
    private static final int CARD_RADIUS=26;
    //Ширина картинки, px, как qrCanvas на вебе
    private static final int IMAGE_WIDTH=1080;
    private static final String IMAGE_NAME="HalChat-QR";
    private static final String SAVE_DIR="HalChat";

    private HalChat hc;
    //Ссылка в коде. С паролем чата, в лог не писать. null - ещё считается
    private String url;
    private int theme;
    private View card;
    private final HalPermissions permissions=new HalPermissions(this);

    /**
     * «Мой QR-код»: личная ссылка halch.at/~ник
     *
     * @param activity Экран
     * @return void
     */
    public static void showMine(Activity activity) {
        activity.startActivity(new Intent(activity,QrCardActivity.class));
    }

    /**
     * QR-код чата
     *
     * @param activity Экран
     * @param chatId UID чата
     * @param url Ссылка на чат, null - обычная, с паролем, если он есть на устройстве
     * @return void
     */
    public static void showChat(Activity activity,long chatId,String url) {
        activity.startActivity(new Intent(activity,QrCardActivity.class).putExtra("uid",chatId).putExtra("url",url));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_qr_card);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        hc=((HalChatApp)getApplicationContext()).getHalChat();
        long chatId=getIntent().getLongExtra("uid",-1);
        HCChat chat=hc.isLogIn&&chatId!=-1?hc.chatGroupChats.getChatInfo(chatId):null;
        if(!hc.isLogIn||chatId!=-1&&chat==null) {
            finish();
            return;
        }

        card=findViewById(R.id.qrCard);
        theme=Math.max(0,Math.min(getSharedPreferences(PREFS,MODE_PRIVATE).getInt(KEY_THEME,0),THEME_IDS.length-1));
        findViewById(R.id.qrClose).setOnClickListener((View v)->finish());
        findViewById(R.id.qrShare).setOnClickListener((View v)->share());
        findViewById(R.id.qrSave).setOnClickListener((View v)->askSave());
        for(int i=0;i<THEME_IDS.length;i++) {
            int t=i;
            View dot=findViewById(THEME_IDS[i]);
            GradientDrawable circle=createGradient(i);
            circle.setShape(GradientDrawable.OVAL);
            dot.setBackground(circle);
            dot.setOnClickListener((View v)->{
                theme=t;
                SharedPreferences prefs=getSharedPreferences(PREFS,MODE_PRIVATE);
                prefs.edit().putInt(KEY_THEME,t).apply();
                showTheme();
            });
        }

        if(chat==null)bindMine();
        else bindChat(chat);
        showTheme();
    }

    private void bindMine() {
        ShapeableImageView icon=findViewById(R.id.qrCardIcon);
        icon.setShapeAppearanceModel(icon.getShapeAppearanceModel().withCornerSize(new RelativeCornerSize(0.5f)));
        bindCard(hc.icon,"~"+hc.nickname,getString(R.string.myqr_caption));
        ((TextView)findViewById(R.id.qrTitle)).setText(R.string.myqr_title);
        url=HalLinks.getNickUrl(Uri.encode(hc.nickname));
        View scan=findViewById(R.id.qrScan);
        scan.setVisibility(View.VISIBLE);
        scan.setOnClickListener((View v)->{
            startActivity(new Intent(this,ScannerActivity.class));
            finish();
        });
    }

    private void bindChat(HCChat chat) {
        boolean hasDesc=chat.description!=null&&!chat.description.trim().isEmpty();
        bindCard(chat.icon,chat.name,hasDesc?chat.description:getString(R.string.inv_qr_no_desc));
        url=getIntent().getStringExtra("url");
        if(url!=null) {
            showWarn(!url.equals(ChatLinkSheet.getJoinUrl(chat,null)));
        } else if(!hc.chatGroupChats.hasPasswordChat(chat.chatUID)) {
            url=ChatLinkSheet.getJoinUrl(chat,null);
        } else {
            showWarn(true);
            TaskExecutorManager.getInstance().submitDecryptChatActivity("chatQr",()->{
                String hash=hc.hh.Str2Hash(chat.password,100,10);
                runOnUiThread(()->{
                    url=ChatLinkSheet.getJoinUrl(chat,hash);
                    showTheme();
                });
                return null;
            });
        }
    }

    private void bindCard(String iconId,String name,String desc) {
        ImageView icon=findViewById(R.id.qrCardIcon);
        icon.setImageResource(R.drawable.ic_add_people);
        HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,iconId,icon);
        ((TextView)findViewById(R.id.qrCardName)).setText(name);
        ((TextView)findViewById(R.id.qrCardDesc)).setText(desc);
    }

    private void showWarn(boolean isShown) {
        findViewById(R.id.qrWarn).setVisibility(isShown?View.VISIBLE:View.GONE);
    }

    //Theme

    private GradientDrawable createGradient(int t) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{ContextCompat.getColor(this,THEME_STARTS[t]),ContextCompat.getColor(this,THEME_ENDS[t])});
    }

    private void showTheme() {
        for(int i=0;i<THEME_IDS.length;i++)findViewById(THEME_IDS[i]).setSelected(i==theme);
        GradientDrawable bg=createGradient(theme);
        bg.setCornerRadius(CARD_RADIUS*getResources().getDisplayMetrics().density);
        card.setBackground(bg);
        findViewById(R.id.qrShare).setEnabled(url!=null);
        findViewById(R.id.qrSave).setEnabled(url!=null);
        if(url==null)return;
        Bitmap code=HalQr.encode(url,ContextCompat.getColor(this,THEME_STARTS[theme]),ContextCompat.getColor(this,THEME_ENDS[theme]));
        ((ImageView)findViewById(R.id.qrCardCode)).setImageBitmap(code);
    }

    //Image

    /**
     * Карточка картинкой. Углы закрашены: прозрачные в других мессенджерах становятся чёрными
     *
     * @return Картинка шириной IMAGE_WIDTH
     */
    private Bitmap drawCard() {
        float scale=(float)IMAGE_WIDTH/card.getWidth();
        Bitmap bitmap=Bitmap.createBitmap(IMAGE_WIDTH,Math.round(card.getHeight()*scale),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        GradientDrawable bg=createGradient(theme);
        bg.setBounds(0,0,bitmap.getWidth(),bitmap.getHeight());
        bg.draw(canvas);
        canvas.scale(scale,scale);
        card.draw(canvas);
        return bitmap;
    }

    private void share() {
        if(card.getWidth()==0)return;
        Bitmap bitmap=drawCard();
        CompletableFuture.supplyAsync(()->getShareUri(this,bitmap,IMAGE_NAME)).thenAccept(uri->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(uri==null)toast(R.string.inv_qr_error);
            else openShare(this,uri,R.string.inv_qr_share);
        }));
    }

    /**
     * Готовит картинку для системного «Поделиться». Вызывать не из главного потока
     *
     * @param context Контекст
     * @param bitmap Картинка
     * @param imageName Имя файла без расширения
     * @return Адрес в FileProvider, null - не удалось записать
     */
    protected static Uri getShareUri(Context context,Bitmap bitmap,String imageName) {
        //Внешний кэш: file_paths.xml отдаёт через FileProvider только внешнюю память
        File file=new File(context.getExternalCacheDir(),imageName+".png");
        try(OutputStream out=new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
            return FileProvider.getUriForFile(context,context.getPackageName()+".provider",file);
        } catch(IOException|IllegalArgumentException e) {
            Log.e(TAG,"getShareUri",e);
            return null;
        }
    }

    /**
     * Системное «Поделиться» с картинкой
     *
     * @param activity Экран
     * @param uri Адрес из getShareUri
     * @param title Заголовок, R.string.*
     * @return void
     */
    protected static void openShare(Activity activity,Uri uri,int title) {
        Intent send=new Intent(Intent.ACTION_SEND);
        send.setType("image/png");
        send.putExtra(Intent.EXTRA_STREAM,uri);
        send.setClipData(ClipData.newRawUri(null,uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(Intent.createChooser(send,activity.getString(title)));
    }

    //До Android 10 для галереи нужно разрешение на память
    private void askSave() {
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q)save();
        else permissions.ask(Manifest.permission.WRITE_EXTERNAL_STORAGE,getString(R.string.inv_qr_storage_text),this::save);
    }

    private void save() {
        if(card.getWidth()==0)return;
        Bitmap bitmap=drawCard();
        CompletableFuture.supplyAsync(()->{
            try {
                saveImage(this,bitmap,IMAGE_NAME);
                return true;
            } catch(IOException e) {
                Log.e(TAG,"save",e);
                return false;
            }
        }).thenAccept(isSaved->runOnUiThread(()->toast(isSaved?R.string.inv_qr_saved:R.string.inv_qr_error)));
    }

    /**
     * Сохраняет картинку в Pictures/HalChat. Вызывать не из главного потока
     *
     * @param context Контекст
     * @param bitmap Картинка
     * @param imageName Начало имени файла, дальше - время
     * @return void
     * @throws IOException Не удалось записать
     */
    protected static void saveImage(Context context,Bitmap bitmap,String imageName) throws IOException {
        String name=imageName+"-"+System.currentTimeMillis()+".png";
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.Q) {
            File dir=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),SAVE_DIR);
            if(!dir.exists()&&!dir.mkdirs())throw new IOException("Failed mkdirs "+dir);
            File file=new File(dir,name);
            try(OutputStream out=new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
            }
            MediaScannerConnection.scanFile(context.getApplicationContext(),new String[]{file.getAbsolutePath()},new String[]{"image/png"},null);
            return;
        }
        ContentResolver resolver=context.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME,name);
        values.put(MediaStore.Images.Media.MIME_TYPE,"image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/"+SAVE_DIR);
        values.put(MediaStore.Images.Media.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new IOException("MediaStore insert failed");
        try(OutputStream out=resolver.openOutputStream(uri)) {
            if(out==null)throw new IOException("MediaStore open failed");
            bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
        } catch(IOException e) {
            resolver.delete(uri,null,null);
            throw e;
        }
        values.clear();
        values.put(MediaStore.Images.Media.IS_PENDING,0);
        resolver.update(uri,values,null,null);
    }

    private void toast(int text) {
        Toast.makeText(getApplicationContext(),text,Toast.LENGTH_SHORT).show();
    }
}
