package halwarsing.net.halchatandroid.main;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.slider.Slider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.views.ZoomableImageView;

//Обрезка и смена аватара профиля HalNet (без uid чата) или иконки чата
public class ChangeAvatarActivity extends AppCompatActivity {
    private static final String TAG="CAA";
    private static final String KEY_PICKED="picked";
    //512 - как фото нового чата
    private static final int ICON_SIZE=512;
    private static final int MAX_PHOTO_SIDE=2048;
    private static final int CHAT_RADIUS_DP=66;

    private HCChat chat;
    private boolean isProfile;
    private HalChat hc;
    private Button saveBtn,selectBtn;
    private Slider sliderZoom;
    private ZoomableImageView icon;
    private Uri pickedUri;
    private boolean isSaving=false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_change_avatar);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left,systemBars.top,systemBars.right,systemBars.bottom);
            return insets;
        });

        hc=((HalChatApp)getApplicationContext()).getHalChat();
        long chatId=getIntent().getLongExtra("uid",-1);
        isProfile=chatId==-1;
        chat=isProfile?null:hc.chatGroupChats.getChatInfo(chatId);
        if(!isProfile&&chat==null) {
            finish();
            return;
        }

        saveBtn=findViewById(R.id.buttonSaveAvatar);
        selectBtn=findViewById(R.id.buttonSelectImage);
        sliderZoom=findViewById(R.id.sliderZoomAvatar);
        icon=findViewById(R.id.icon);
        if(!isProfile) {
            ((TextView)findViewById(R.id.avTitle)).setText(R.string.av_title_chat);
            ((MaterialCardView)findViewById(R.id.iconDiv)).setRadius(CHAT_RADIUS_DP*getResources().getDisplayMetrics().density);
        }
        saveBtn.setEnabled(false);

        //Photo Picker, без разрешений на память
        ActivityResultLauncher<PickVisualMediaRequest> photoPickerLauncher=registerForActivityResult(new ActivityResultContracts.PickVisualMedia(),uri->{
            if(uri==null)return;
            pickedUri=uri;
            showPhoto(uri);
        });
        selectBtn.setOnClickListener((View v)->photoPickerLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->{
            finish();
            overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
        });
        saveBtn.setOnClickListener((View v)->save());

        //Масштаб: ползунок и щипок двигают друг друга
        sliderZoom.addOnChangeListener((slider,value,fromUser)->{
            if(fromUser)icon.setZoom(value);
        });
        //Шаг ползунка 0.1, другое значение он не принимает
        icon.setZoomListener(zoom->sliderZoom.setValue(Math.round(zoom*10)/10f));

        String picked=savedInstanceState==null?null:savedInstanceState.getString(KEY_PICKED);
        if(picked!=null) {
            pickedUri=Uri.parse(picked);
            showPhoto(pickedUri);
            return;
        }
        String iconId=isProfile?hc.icon:chat.icon;
        if(iconId==null)return;
        hc.hd.getFileForView(iconId).thenAccept(file->runOnUiThread(()->{
            if(pickedUri==null&&HalChatFunctionsLib.isAliveContext(this))showPhoto(file);
        }));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if(pickedUri!=null)outState.putString(KEY_PICKED,pickedUri.toString());
    }

    /**
     * Показывает фото в рамке. Glide уменьшает большое фото при чтении и поворачивает его по EXIF
     *
     * @param photo Uri выбранного фото или File текущей иконки
     * @return void
     */
    private void showPhoto(Object photo) {
        saveBtn.setEnabled(false);
        icon.resetZoom();
        sliderZoom.setValue(1f);
        Glide.with(this)
                .asBitmap()
                .load(photo)
                .downsample(DownsampleStrategy.CENTER_INSIDE)
                .override(MAX_PHOTO_SIDE)
                //Аппаратный Bitmap нельзя нарисовать в файл
                .disallowHardwareConfig()
                .listener(new RequestListener<Bitmap>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e,@Nullable Object model,@NonNull Target<Bitmap> target,boolean isFirstResource) {
                        Log.e(TAG,"Unable to open photo",e);
                        toast("Не удалось открыть фото");
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(@NonNull Bitmap resource,@NonNull Object model,Target<Bitmap> target,@NonNull DataSource dataSource,boolean isFirstResource) {
                        saveBtn.setEnabled(!isSaving);
                        return false;
                    }
                })
                .into(icon);
    }

    private void save() {
        Bitmap bitmap=icon.getCropped(ICON_SIZE);
        if(isSaving||bitmap==null)return;
        setSaving(true);
        TaskExecutorManager.getInstance().submitUpload(isProfile?"changeIcon:user":"changeIcon:chatId:"+chat.chatUID,()->{
            String error;
            try {
                error=upload(bitmap);
            } catch (Exception e) {
                Log.e(TAG,"changeIcon",e);
                error="Нет связи с сервером, аватар не обновлён";
            }
            String result=error;
            toast(result==null?"Аватар обновлён":result);
            runOnUiThread(()->{
                if(result==null)finish();
                else setSaving(false);
            });
            return null;
        });
    }

    /**
     * Загружает картинку в HalDrive и ставит её аватаром профиля или чата (changeIcon). Вызывать не из главного потока
     *
     * @param bitmap Квадрат ICON_SIZE
     * @return null - готово, иначе текст ошибки
     * @throws Exception Ошибка записи файла или сети
     */
    private String upload(Bitmap bitmap) throws Exception {
        File file=new File(hc.hd.directory,isProfile?"userIcon.png":"chatIcon"+chat.chatUID+".png");
        try(FileOutputStream out=new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
        }
        //publicType 3 - аватар профиля, как в changeIcon.js на HalNet
        String id=hc.hd.uploadHDFileWithoutThread("system",isProfile?3:1,1,file,"image/png",true);
        if(id==null)return NetRoute.isUploadBlocked(file.length())?getString(R.string.relay_upload_blocked):"Не удалось загрузить фото, попробуйте ещё раз";

        JSONObject params=new JSONObject();
        params.put("id",id);
        if(!isProfile)params.put("chatId",chat.chatUID);
        JSONObject res=(isProfile?hc.hnapi.apiGet("changeIcon",params):hc.hcapi.apiGet("changeIcon",params)).get();
        if(res.optInt("errorCode",-1)!=0) {
            Log.e(TAG,"changeIcon: "+res.optString("error"));
            return res.optString("error","Не удалось сменить аватар");
        }
        if(isProfile) {
            hc.icon=id;
            hc.hnUsers.updateIcon(hc.idUser,id);
        } else {
            hc.chatGroupChats.updateIcon(id,chat.uid);
        }
        return null;
    }

    private void setSaving(boolean saving) {
        isSaving=saving;
        saveBtn.setEnabled(!saving);
        selectBtn.setEnabled(!saving);
        saveBtn.setText(saving?R.string.av_saving:R.string.settings_save);
    }

    private void toast(String text) {
        runOnUiThread(()->Toast.makeText(getApplicationContext(),text,Toast.LENGTH_SHORT).show());
    }
}
