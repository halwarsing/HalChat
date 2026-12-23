package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import halwarsing.net.halchatandroid.R;

//Разрешения (DESIGN.md «Разрешения»): состояние и запрос с объяснением. Создавать в поле экрана: здесь регистрируется системное окно
public class HalPermissions {
    private static final String TAG="HCAPERM";
    private static final String PREFS="halPermissions";
    private static final String KEY_ASKED="asked:"; // + разрешение: системное окно уже показывали
    private static final String KEY_BANNER_HIDDEN="bannerHidden";
    private static final String KEY_FULLSCREEN_SHOWN="fullscreenShown";
    private static final long BANNER_HIDE_MS=7*24*60*60*1000L;

    //Был звонок: «Звонки на весь экран» предлагаем после него, на списке или в чате
    private static boolean isAfterCall=false;

    private final AppCompatActivity activity;
    private final ActivityResultLauncher<String> launcher;
    private BottomSheetDialog sheet;
    private String requested;
    private Runnable onGranted,onDenied;

    public HalPermissions(AppCompatActivity activity) {
        this.activity=activity;
        launcher=activity.registerForActivityResult(new ActivityResultContracts.RequestPermission(),isGranted->{
            Runnable next=isGranted?onGranted:onDenied;
            //Отзовут в настройках - системное окно снова можно показать
            if(isGranted&&requested!=null)getPrefs(activity).edit().remove(KEY_ASKED+requested).apply();
            if(next!=null)next.run();
        });
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }

    //State

    /**
     * Есть ли разрешение. Уведомления - включены ли они в системе: до Android 13 отдельного разрешения нет
     *
     * @param context Контекст
     * @param permission Manifest.permission.*
     * @return true - есть
     */
    @SuppressLint("InlinedApi")
    public static boolean isAllowed(Context context,String permission) {
        if(permission.equals(Manifest.permission.POST_NOTIFICATIONS))return NotificationManagerCompat.from(context).areNotificationsEnabled();
        return ContextCompat.checkSelfPermission(context,permission)==PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Покажется ли системное окно. После «Больше не спрашивать» остаются только настройки телефона
     *
     * @param activity Экран
     * @param permission Manifest.permission.*
     * @return true - можно запросить
     */
    @SuppressLint("InlinedApi")
    public static boolean canRequest(Activity activity,String permission) {
        if(permission.equals(Manifest.permission.POST_NOTIFICATIONS)&&Build.VERSION.SDK_INT<Build.VERSION_CODES.TIRAMISU)return false;
        return ActivityCompat.shouldShowRequestPermissionRationale(activity,permission)||!getPrefs(activity).getBoolean(KEY_ASKED+permission,false);
    }

    //Вызывать перед системным окном, если оно открывается не через request
    public static void setAsked(Context context,String permission) {
        getPrefs(context).edit().putBoolean(KEY_ASKED+permission,true).apply();
    }

    public static boolean isFullscreenAllowed(Context context) {
        return Build.VERSION.SDK_INT<Build.VERSION_CODES.UPSIDE_DOWN_CAKE||context.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    public static boolean isBatteryAllowed(Context context) {
        return context.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(context.getPackageName());
    }

    public static boolean isAlarmAllowed(Context context) {
        return Build.VERSION.SDK_INT<Build.VERSION_CODES.S||context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    //Request

    public void ask(String permission,CharSequence text,Runnable onGranted) {
        ask(permission,text,onGranted,onGranted,null);
    }

    /**
     * Просит разрешение: лист с объяснением, потом системное окно, а если его больше не показать - путь в настройки. Есть разрешение - сразу onGranted
     *
     * @param permission Manifest.permission.*
     * @param text Зачем оно нужно
     * @param onGranted Разрешили
     * @param onSettings Вернулись из настроек с разрешением, null - ничего не делать
     * @param onDenied Отказ или «Не сейчас», может быть null
     * @return void
     */
    @SuppressLint("InlinedApi")
    public void ask(String permission,CharSequence text,Runnable onGranted,Runnable onSettings,Runnable onDenied) {
        if(isAllowed(activity,permission)) {
            onGranted.run();
            return;
        }
        if(sheet!=null&&sheet.isShowing())return;

        int icon=R.drawable.ic_call_mic,title=R.string.perm_mic_title,step=R.string.perm_steps_mic;
        if(permission.equals(Manifest.permission.CAMERA)) {
            icon=R.drawable.ic_call_cam;
            title=R.string.perm_cam_title;
            step=R.string.perm_steps_cam;
        } else if(permission.equals(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            icon=R.drawable.ic_perm_download;
            title=R.string.perm_storage_title;
            step=R.string.perm_steps_files;
        }
        String path=activity.getString(R.string.perm_steps_app,activity.getString(R.string.perm_steps_permissions),activity.getString(step));
        Intent settings=getAppSettings(activity);
        if(permission.equals(Manifest.permission.POST_NOTIFICATIONS)) {
            icon=R.drawable.ic_hn_bell;
            title=R.string.perm_notify_title;
            path=activity.getString(R.string.perm_steps_notify);
            settings=getNotifySettings(activity);
        }

        if(canRequest(activity,permission)) {
            sheet=PermissionSheet.show(activity,icon,title,text,()->request(permission,onGranted,onDenied),onDenied);
        } else {
            sheet=PermissionSheet.showSettings(activity,icon,title,text,R.string.perm_steps_open,path,settings,()->isAllowed(activity,permission),onSettings,onDenied);
        }
    }

    /**
     * Сразу системное окно, без объяснения
     *
     * @param permission Manifest.permission.*
     * @param onGranted Разрешили, может быть null
     * @param onDenied Отказ, может быть null
     * @return void
     */
    public void request(String permission,Runnable onGranted,Runnable onDenied) {
        requested=permission;
        this.onGranted=onGranted;
        this.onDenied=onDenied;
        setAsked(activity,permission);
        launcher.launch(permission);
    }

    /**
     * «Включить» на плашке и в профиле: системное окно, а если его не показать - настройки уведомлений
     *
     * @return void
     */
    @SuppressLint("InlinedApi")
    public void requestNotify() {
        if(canRequest(activity,Manifest.permission.POST_NOTIFICATIONS))request(Manifest.permission.POST_NOTIFICATIONS,null,null);
        else openSettings(activity,getNotifySettings(activity));
    }

    //Settings

    public static Intent getAppSettings(Context context) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,getPackageUri(context));
    }

    public static Intent getNotifySettings(Context context) {
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.getPackageName());
    }

    private static Uri getPackageUri(Context context) {
        return Uri.fromParts("package",context.getPackageName(),null);
    }

    public static void openSettings(Context context,Intent intent) {
        try {
            context.startActivity(intent);
        } catch(ActivityNotFoundException e) {
            Log.e(TAG,"openSettings",e);
        }
    }

    //Background

    /**
     * Пункты «Работа без ограничений» и «Будильники» (hal_perm_bg_checks)
     *
     * @param activity Экран
     * @param root Разметка с пунктами
     * @return void
     */
    @SuppressLint({"BatteryLife","InlinedApi"})
    public static void bindBackground(Activity activity,View root) {
        root.findViewById(R.id.permAlarmRow).setVisibility(isAlarmAllowed(activity)?View.GONE:View.VISIBLE);
        root.findViewById(R.id.permBatteryAllow).setOnClickListener((View v)->openSettings(activity,new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,getPackageUri(activity))));
        root.findViewById(R.id.permAlarmAllow).setOnClickListener((View v)->openSettings(activity,new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,getPackageUri(activity))));
        updateBackground(root);
    }

    public static void updateBackground(View root) {
        boolean isBattery=isBatteryAllowed(root.getContext()),isAlarm=isAlarmAllowed(root.getContext());
        root.findViewById(R.id.permBatteryAllow).setVisibility(isBattery?View.GONE:View.VISIBLE);
        root.findViewById(R.id.permBatteryDone).setVisibility(isBattery?View.VISIBLE:View.GONE);
        root.findViewById(R.id.permAlarmAllow).setVisibility(isAlarm?View.GONE:View.VISIBLE);
        root.findViewById(R.id.permAlarmDone).setVisibility(isAlarm?View.VISIBLE:View.GONE);
    }

    //Banner

    @SuppressLint("InlinedApi")
    public static boolean isBannerShown(Context context) {
        return !isAllowed(context,Manifest.permission.POST_NOTIFICATIONS)
                &&System.currentTimeMillis()-getPrefs(context).getLong(KEY_BANNER_HIDDEN,0)>=BANNER_HIDE_MS;
    }

    public static void hideBanner(Context context) {
        getPrefs(context).edit().putLong(KEY_BANNER_HIDDEN,System.currentTimeMillis()).apply();
    }

    //Fullscreen calls

    public static void askFullscreen(AppCompatActivity activity) {
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.UPSIDE_DOWN_CAKE)return;
        PermissionSheet.showSettings(activity,R.drawable.ic_perm_full_call,R.string.perm_fullscreen_title,activity.getString(R.string.perm_fullscreen_text),
                R.string.perm_steps_turn,activity.getString(R.string.perm_steps_fullscreen),
                new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,getPackageUri(activity)),()->isFullscreenAllowed(activity),null,null);
    }

    //Экран звонка показал звонок
    public static void onCallShown() {
        isAfterCall=true;
    }

    /**
     * Один раз после первого звонка предлагает «Звонки на весь экран», когда снова виден список, чат или профиль собеседника
     *
     * @param activity Экран, который открылся
     * @return void
     */
    public static void onScreenResumed(Activity activity) {
        if(!isAfterCall||HalCall.isActive()||activity.isFinishing())return;
        if(!(activity instanceof MainActivity||activity instanceof ChatActivity||activity instanceof ChatUserActivity))return;
        isAfterCall=false;
        if(isFullscreenAllowed(activity)||getPrefs(activity).getBoolean(KEY_FULLSCREEN_SHOWN,false))return;
        getPrefs(activity).edit().putBoolean(KEY_FULLSCREEN_SHOWN,true).apply();
        askFullscreen((AppCompatActivity)activity);
    }
}
