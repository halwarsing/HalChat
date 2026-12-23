package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;

import org.bouncycastle.jce.provider.BouncyCastleProvider;

import java.security.Security;

/* theme - оформление (SharedPreferences, до входа в аккаунт)
0 - как в системе
1 - тёмная
2 - светлая
*/

//Процесс с главным классом
public class HalChatApp extends Application {
    //Theme
    protected static final String PREFS_APP="HalChatApp";
    private static final String KEY_THEME="theme";
    protected static final int THEME_SYSTEM=0;
    protected static final int THEME_DARK=1;
    protected static final int THEME_LIGHT=2;

    //Видимые экраны: частота опроса в режиме релея (HalChatPoll)
    private int startedActivities=0;

    private HalChat hc;
    @Override
    public void onCreate() {
        super.onCreate();
        applyThemeMode(getThemeMode(this));
        Security.addProvider(new BouncyCastleProvider());
        NetRoute.init(this);
        hc=new HalChat();
        hc.init(this.getApplicationContext());
        registerActivityLifecycleCallbacks(new PollStateCallbacks());
    }

    //По всем экранам, а не onStart/onStop одного: при переходе список → чат onStop списка приходит после onResume чата
    private class PollStateCallbacks implements ActivityLifecycleCallbacks {
        @Override
        public void onActivityStarted(@NonNull Activity activity) {
            if(startedActivities++==0)HalChatPoll.setUiState(HalChatPoll.UI_APP);
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            if(--startedActivities==0)HalChatPoll.setUiState(HalChatPoll.UI_BACKGROUND);
        }

        @Override public void onActivityCreated(@NonNull Activity activity,Bundle savedInstanceState) {}
        @Override public void onActivityResumed(@NonNull Activity activity) {
            HalPermissions.onScreenResumed(activity);
            //Свёрнутому приложению Android останавливает сервис примерно через минуту, а экран при возврате заново не создаётся
            if(hc.isLogIn)WebSocketService.start(activity);
        }
        @Override public void onActivityPaused(@NonNull Activity activity) {}
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity,@NonNull Bundle outState) {}
        @Override public void onActivityDestroyed(@NonNull Activity activity) {}
    }

    public HalChat getHalChat() {
        return hc;
    }

    /**
     * Виден ли хоть один экран приложения (входящий звонок открывается сразу полноэкранным)
     *
     * @return true, если приложение на экране
     */
    protected boolean isAppVisible() {
        return startedActivities>0;
    }

    /**
     * Выбранное оформление
     *
     * @param context Контекст
     * @return THEME_SYSTEM, THEME_DARK или THEME_LIGHT
     */
    protected static int getThemeMode(Context context) {
        return context.getSharedPreferences(PREFS_APP,MODE_PRIVATE).getInt(KEY_THEME,THEME_SYSTEM);
    }

    /**
     * Сохраняет и применяет оформление. Открытые экраны пересоздаются сами (AppCompatDelegate)
     *
     * @param context Контекст
     * @param theme THEME_SYSTEM, THEME_DARK или THEME_LIGHT
     * @return void
     */
    protected static void setThemeMode(Context context,int theme) {
        context.getSharedPreferences(PREFS_APP,MODE_PRIVATE).edit().putInt(KEY_THEME,theme).apply();
        applyThemeMode(theme);
    }

    private static void applyThemeMode(int theme) {
        AppCompatDelegate.setDefaultNightMode(theme==THEME_DARK?AppCompatDelegate.MODE_NIGHT_YES
                :theme==THEME_LIGHT?AppCompatDelegate.MODE_NIGHT_NO
                :AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }
}
