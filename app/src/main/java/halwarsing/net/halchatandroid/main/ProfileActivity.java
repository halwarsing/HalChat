package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;

import halwarsing.net.halchatandroid.R;

//Вкладка «Профиль»: аккаунт, оформление, настройки приложения, документы, выход
public class ProfileActivity extends AppCompatActivity {
    private static final String TAG="HCAPROFILE";
    //Порядок как THEME_SYSTEM, THEME_DARK, THEME_LIGHT в HalChatApp
    private static final int[] THEME_NAMES={R.string.hal_theme_system,R.string.hal_theme_dark,R.string.hal_theme_light};
    private HalChat hc;
    private TextView themeValue;
    private ImageView avatar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_profile);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left,systemBars.top,systemBars.right,systemBars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        HalTabs.setup(this,HalTabs.TAB_PROFILE);

        //Account
        ((TextView)findViewById(R.id.profileNickname)).setText("~"+hc.nickname);
        ((TextView)findViewById(R.id.profileId)).setText(getString(R.string.hal_profile_id,hc.idUser));
        avatar=findViewById(R.id.profileAvatar);
        avatar.setOnClickListener((View v)->startActivity(new Intent(this,ChangeAvatarActivity.class)));

        findViewById(R.id.profileSearch).setOnClickListener((View v)->startActivity(new Intent(this,SearchPeopleActivity.class)));

        //Theme
        themeValue=findViewById(R.id.profileThemeValue);
        themeValue.setText(THEME_NAMES[HalChatApp.getThemeMode(this)]);
        findViewById(R.id.profileTheme).setOnClickListener((View v)->showThemeDialog());

        //Switches
        Switch notifySwitch=findViewById(R.id.profileNotifySwitch);
        Switch autoPswSwitch=findViewById(R.id.profileAutoPswSwitch);
        notifySwitch.setChecked(!hc.chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS));
        autoPswSwitch.setChecked(hc.chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_TRANSFER_PASSWORDS));
        notifySwitch.setOnCheckedChangeListener((CompoundButton b,boolean isChecked)->hc.chatSettingsApp.setParameter(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS,!isChecked));
        autoPswSwitch.setOnCheckedChangeListener((CompoundButton b,boolean isChecked)->hc.chatSettingsApp.setParameter(HalChatSettingsApp.KEY_TRANSFER_PASSWORDS,isChecked));

        //Documents
        findViewById(R.id.profileAgreement).setOnClickListener((View v)->openPdf(HalChat.ID_USER_AGREEMENT_DOC));
        findViewById(R.id.profilePrivacy).setOnClickListener((View v)->openPdf(HalChat.ID_PRIVACY_DOC));

        findViewById(R.id.profileExit).setOnClickListener((View v)->{
            hc.exitAccount(this,this);
            Log.d(TAG,"Successfull exit account");
            Toast.makeText(this,"Успешно",Toast.LENGTH_SHORT).show();
            Intent intent=new Intent(this,MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            finish();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        //После ChangeAvatarActivity аватар мог смениться
        if(avatar!=null)HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,hc.icon,avatar);
    }

    /**
     * Выбор оформления «Как в системе / Тёмная / Светлая». После выбора экраны пересоздаются в новой теме
     *
     * @return void
     */
    private void showThemeDialog() {
        String[] names=new String[THEME_NAMES.length];
        for(int i=0;i<names.length;i++)names[i]=getString(THEME_NAMES[i]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.hal_theme)
                .setSingleChoiceItems(names,HalChatApp.getThemeMode(this),(d,which)->{
                    d.dismiss();
                    themeValue.setText(THEME_NAMES[which]);
                    HalChatApp.setThemeMode(this,which);
                })
                .setNegativeButton("Отмена",null)
                .show();
    }

    /**
     * Скачивает документ из HalDrive в «Загрузки» и открывает его как PDF
     *
     * @param fileId ID файла в HalDrive
     * @return void
     */
    private void openPdf(String fileId) {
        Toast.makeText(this,"Подождите, идёт загрузка...",Toast.LENGTH_SHORT).show();
        hc.hd.getFileById(fileId).thenAccept(file->{
            if(file==null)return;
            File pdfFile=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),file.getName().split("\\.")[0]+".pdf");
            try {
                if(!pdfFile.exists())pdfFile.createNewFile();
                HalChatFunctionsLib.copyFile(file,pdfFile);
                Uri contentUri=FileProvider.getUriForFile(this,getPackageName()+".provider",pdfFile);
                runOnUiThread(()->{
                    if(!HalChatFunctionsLib.isAliveContext(this))return;
                    Intent open=new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(contentUri,"application/pdf");
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(open,"Открыть PDF"));
                });
            } catch (Exception e) {
                Log.e(TAG,"Failed to copy file",e);
            }
        });
    }
}
