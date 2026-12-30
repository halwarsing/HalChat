package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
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
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;

import halwarsing.net.halchatandroid.R;

//Вкладка «Профиль»: аккаунт, оформление, настройки приложения, документы, выход
@SuppressLint("InlinedApi")
public class ProfileActivity extends AppCompatActivity {
    private static final String TAG="HCAPROFILE";
    //Порядок как THEME_SYSTEM, THEME_DARK, THEME_LIGHT в HalChatApp
    private static final int[] THEME_NAMES={R.string.hal_theme_system,R.string.hal_theme_dark,R.string.hal_theme_light};
    private HalChat hc;
    private TextView themeValue;
    private TextView netModeValue;
    private ImageView avatar;
    private final HalPermissions permissions=new HalPermissions(this);
    //«сейчас включена» в строке сети меняется вместе с режимом
    private final Runnable relayListener=()->runOnUiThread(this::updateNetMode);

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

        findViewById(R.id.profileMyQr).setOnClickListener((View v)->QrCardActivity.showMine(this));
        findViewById(R.id.profileScan).setOnClickListener((View v)->startActivity(new Intent(this,ScannerActivity.class)));

        findViewById(R.id.profileDevices).setOnClickListener((View v)->startActivity(new Intent(this,DevicesActivity.class)));

        findViewById(R.id.profileYear).setOnClickListener((View v)->startActivity(new Intent(this,YearActivity.class)));
        findViewById(R.id.profileSearch).setOnClickListener((View v)->startActivity(new Intent(this,SearchActivity.class)));

        //Theme
        themeValue=findViewById(R.id.profileThemeValue);
        themeValue.setText(THEME_NAMES[HalChatApp.getThemeMode(this)]);
        findViewById(R.id.profileTheme).setOnClickListener((View v)->showThemeDialog());

        //Network
        netModeValue=findViewById(R.id.profileNetModeValue);
        findViewById(R.id.profileNetMode).setOnClickListener((View v)->RelayBanner.showModeDialog(this,this::updateNetMode));

        //Switches
        Switch notifySwitch=findViewById(R.id.profileNotifySwitch);
        Switch autoPswSwitch=findViewById(R.id.profileAutoPswSwitch);
        notifySwitch.setChecked(!hc.chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS));
        autoPswSwitch.setChecked(hc.chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_TRANSFER_PASSWORDS));
        notifySwitch.setOnCheckedChangeListener((CompoundButton b,boolean isChecked)->hc.chatSettingsApp.setParameter(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS,!isChecked));
        //Уведомления выключены в системе: нажатие включает их и здесь, и там
        notifySwitch.setOnClickListener((View v)->{
            if(HalPermissions.isAllowed(this,Manifest.permission.POST_NOTIFICATIONS))return;
            notifySwitch.setChecked(true);
            permissions.requestNotify();
        });
        findViewById(R.id.profilePermissions).setOnClickListener((View v)->startActivity(new Intent(this,PermissionsActivity.class)));
        autoPswSwitch.setOnCheckedChangeListener((CompoundButton b,boolean isChecked)->hc.chatSettingsApp.setParameter(HalChatSettingsApp.KEY_TRANSFER_PASSWORDS,isChecked));

        //Documents
        findViewById(R.id.profileAgreement).setOnClickListener((View v)->HalChatFunctionsLib.openPdfFromHalDrive(this,hc.hd,HalChat.ID_USER_AGREEMENT_DOC,getString(R.string.settings_app_user_agreement)));
        findViewById(R.id.profilePrivacy).setOnClickListener((View v)->HalChatFunctionsLib.openPdfFromHalDrive(this,hc.hd,HalChat.ID_PRIVACY_DOC,getString(R.string.settings_app_privacy)));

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
        if(avatar!=null) {
            HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,hc.icon,avatar);
            loadDevicesCount();
            updatePermissions();
            findViewById(R.id.profileYear).setVisibility(HalNewYear.isResultsShown()?View.VISIBLE:View.GONE);
        }
        NetRoute.addListener(relayListener);
        updateNetMode();
    }

    /**
     * Подпись строки «Разрешения» - самое важное, чего нет. Микрофон и камера не проблема: их спросим, когда понадобятся
     *
     * @return void
     */
    private void updatePermissions() {
        boolean isNotify=HalPermissions.isAllowed(this,Manifest.permission.POST_NOTIFICATIONS);
        boolean isBg=HalPush.isAvailable(this)||HalPermissions.isBatteryAllowed(this)&&HalPermissions.isAlarmAllowed(this);
        boolean isMedia=HalPermissions.isAllowed(this,Manifest.permission.RECORD_AUDIO)&&HalPermissions.isAllowed(this,Manifest.permission.CAMERA);
        boolean isWarn=!isNotify||!isBg;
        TextView value=findViewById(R.id.profilePermissionsValue);
        value.setText(!isNotify?R.string.perm_profile_notify_off:!isBg?R.string.perm_profile_bg_off
                :!HalPermissions.isFullscreenAllowed(this)?R.string.perm_profile_fullscreen_off
                :isMedia?R.string.perm_profile_all:R.string.perm_profile_on_demand);
        value.setTextColor(ContextCompat.getColor(this,isWarn?R.color.halWarn:R.color.halMuted));
        value.setTypeface(ResourcesCompat.getFont(this,isWarn?R.font.manrope_bold:R.font.manrope));
        findViewById(R.id.profileNotifyState).setVisibility(isNotify?View.GONE:View.VISIBLE);
    }

    //Без сети остаётся прошлая подпись
    private void loadDevicesCount() {
        hc.hnapi.apiReq("getSessions",null).thenAccept(res->runOnUiThread(()->{
            JSONArray sessions=res.optJSONArray("sessions");
            if(sessions==null||sessions.length()==0||!HalChatFunctionsLib.isAliveContext(this))return;
            ((TextView)findViewById(R.id.profileDevicesValue)).setText(getResources().getQuantityString(R.plurals.dev_summary,sessions.length(),sessions.length()));
        }));
    }

    @Override
    protected void onPause() {
        super.onPause();
        NetRoute.removeListener(relayListener);
    }

    private void updateNetMode() {
        if(netModeValue!=null)netModeValue.setText(RelayBanner.getModeText(this));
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
}
