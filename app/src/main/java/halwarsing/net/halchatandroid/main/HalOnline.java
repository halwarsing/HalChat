package halwarsing.net.halchatandroid.main;

import android.content.Context;

import halwarsing.net.halchatandroid.R;

//Текст «В сети» / «Был(-а) ...» по lastOnline сервера
public class HalOnline {
    //90 с - 3 пропущенных сигнала HalPresence. Тот же порог в chat3.js и HalChatAPI.php (Meet)
    private static final long ONLINE_MS=90_000L;
    private static final long RECENTLY_MS=600_000L;

    private static long getElapsed(long lastOnline) {
        return Math.max(0,System.currentTimeMillis()-lastOnline*1000L);
    }

    public static boolean isOnline(long lastOnline) {
        return getElapsed(lastOnline)<ONLINE_MS;
    }

    /**
     * Когда человек был в сети
     *
     * @param context Контекст
     * @param lastOnline Время последней активности, секунды
     * @return «В сети», «Был(-а) недавно» или «Был(-а) 5 минут назад»
     */
    public static String getText(Context context,long lastOnline) {
        long elapsed=getElapsed(lastOnline);
        if(elapsed<ONLINE_MS)return context.getString(R.string.user_status_online);
        if(elapsed<=RECENTLY_MS)return context.getString(R.string.user_status_recently);

        long value;
        int forms;
        if(elapsed<3_600_000L) {
            value=elapsed/60_000L;
            forms=R.array.user_status_minutes;
        } else if(elapsed<86_400_000L) {
            value=elapsed/3_600_000L;
            forms=R.array.user_status_hours;
        } else {
            value=elapsed/86_400_000L;
            forms=R.array.user_status_days;
        }
        return context.getString(R.string.user_status_last_seen,value,context.getResources().getStringArray(forms)[getPluralIndex(value)]);
    }

    private static int getPluralIndex(long value) {
        long mod100=value%100;
        if(mod100>=11&&mod100<=19)return 2;
        long mod10=value%10;
        if(mod10==1)return 0;
        return mod10>=2&&mod10<=4?1:2;
    }
}
