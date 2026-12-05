package halwarsing.net.halchatandroid.main;

import android.app.Application;
import android.content.Context;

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
    private static final String PREFS_APP="HalChatApp";
    private static final String KEY_THEME="theme";
    protected static final int THEME_SYSTEM=0;
    protected static final int THEME_DARK=1;
    protected static final int THEME_LIGHT=2;

    private HalChat hc;
    @Override
    public void onCreate() {
        super.onCreate();
        applyThemeMode(getThemeMode(this));
        Security.addProvider(new BouncyCastleProvider());
        hc=new HalChat();
        hc.init(this.getApplicationContext());
    }

    public HalChat getHalChat() {
        return hc;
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
