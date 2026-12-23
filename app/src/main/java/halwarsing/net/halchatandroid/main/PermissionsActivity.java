package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.TextViewCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.Locale;

import halwarsing.net.halchatandroid.R;

//Профиль → «Разрешения»: что разрешено и зачем нужно. Отозвать отсюда нельзя, поэтому не переключатели, а состояние и переход
@SuppressLint("InlinedApi")
public class PermissionsActivity extends AppCompatActivity {
    private final HalPermissions permissions=new HalPermissions(this);
    private BottomSheetDialog bgSheet;
    private View bgView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_permissions);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());

        findViewById(R.id.permFullscreenRow).setVisibility(Build.VERSION.SDK_INT>=Build.VERSION_CODES.UPSIDE_DOWN_CAKE?View.VISIBLE:View.GONE);
        findViewById(R.id.permBgRow).setVisibility(HalPush.isAvailable(this)?View.GONE:View.VISIBLE);
        findViewById(R.id.permStorageRow).setVisibility(Build.VERSION.SDK_INT<Build.VERSION_CODES.Q?View.VISIBLE:View.GONE);

        bindRow(R.id.permNotifyRow,Manifest.permission.POST_NOTIFICATIONS,R.string.perm_notify_text,HalPermissions.getNotifySettings(this));
        bindRow(R.id.permMicRow,Manifest.permission.RECORD_AUDIO,R.string.perm_mic_voice_text,HalPermissions.getAppSettings(this));
        bindRow(R.id.permCamRow,Manifest.permission.CAMERA,R.string.perm_cam_scan_text,HalPermissions.getAppSettings(this));
        bindRow(R.id.permStorageRow,Manifest.permission.WRITE_EXTERNAL_STORAGE,R.string.perm_storage_text,HalPermissions.getAppSettings(this));
        findViewById(R.id.permFullscreenRow).setOnClickListener((View v)->{
            if(HalPermissions.isFullscreenAllowed(this))HalPermissions.openSettings(this,HalPermissions.getAppSettings(this));
            else HalPermissions.askFullscreen(this);
        });
        findViewById(R.id.permBgRow).setOnClickListener((View v)->{
            if(HalPermissions.isBatteryAllowed(this)&&HalPermissions.isAlarmAllowed(this))HalPermissions.openSettings(this,HalPermissions.getAppSettings(this));
            else showBackground();
        });
    }

    private void bindRow(int row,String permission,int text,Intent settings) {
        findViewById(row).setOnClickListener((View v)->{
            if(HalPermissions.isAllowed(this,permission))HalPermissions.openSettings(this,settings);
            else permissions.ask(permission,getString(text),this::update);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        update();
    }

    private void update() {
        boolean isNotify=HalPermissions.isAllowed(this,Manifest.permission.POST_NOTIFICATIONS);
        setStatus(R.id.permNotifyStatus,isNotify,getString(isNotify?R.string.perm_yes:R.string.perm_off),R.color.halWarn,R.string.perm_row_notify,R.string.perm_row_notify_desc);
        setStatus(R.id.permFullscreenStatus,HalPermissions.isFullscreenAllowed(this),R.string.perm_row_fullscreen,R.string.perm_row_fullscreen_desc);
        setStatus(R.id.permMicStatus,HalPermissions.isAllowed(this,Manifest.permission.RECORD_AUDIO),R.string.perm_row_mic,R.string.perm_row_mic_desc);
        setStatus(R.id.permCamStatus,HalPermissions.isAllowed(this,Manifest.permission.CAMERA),R.string.perm_row_cam,R.string.perm_row_cam_desc);
        setStatus(R.id.permStorageStatus,HalPermissions.isAllowed(this,Manifest.permission.WRITE_EXTERNAL_STORAGE),R.string.perm_row_storage,R.string.perm_row_storage_desc);

        //Точные будильники есть с Android 12, до него в фоне один пункт
        boolean isBattery=HalPermissions.isBatteryAllowed(this),isAlarm=HalPermissions.isAlarmAllowed(this);
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.S||isBattery&&isAlarm) {
            setStatus(R.id.permBgStatus,isBattery,R.string.perm_row_bg,R.string.perm_row_bg_desc);
        } else {
            setStatus(R.id.permBgStatus,false,getString(R.string.perm_bg_count,(isBattery?1:0)+(isAlarm?1:0),2),R.color.halMuted,R.string.perm_row_bg,R.string.perm_row_bg_desc);
        }
        if(bgSheet!=null&&bgSheet.isShowing())HalPermissions.updateBackground(bgView);
    }

    private void setStatus(int id,boolean isOn,int title,int desc) {
        setStatus(id,isOn,getString(isOn?R.string.perm_yes:R.string.perm_no),R.color.halMuted,title,desc);
    }

    private void setStatus(int id,boolean isOn,String text,int offColor,int title,int desc) {
        TextView status=findViewById(id);
        int color=ContextCompat.getColor(this,isOn?R.color.halOnline:offColor);
        status.setText(text);
        status.setTextColor(color);
        TextViewCompat.setCompoundDrawableTintList(status,ColorStateList.valueOf(color));
        ((View)status.getParent()).setContentDescription(getString(title)+", "+text.toLowerCase(Locale.getDefault())+". "+getString(desc));
    }

    private void showBackground() {
        if(bgSheet!=null&&bgSheet.isShowing())return;
        bgView=getLayoutInflater().inflate(R.layout.sheet_perm_background,null);
        HalPermissions.bindBackground(this,bgView);
        bgSheet=new BottomSheetDialog(this);
        bgSheet.setContentView(bgView);
        bgView.findViewById(R.id.permBgDone).setOnClickListener((View v)->bgSheet.dismiss());
        bgSheet.show();
    }
}
