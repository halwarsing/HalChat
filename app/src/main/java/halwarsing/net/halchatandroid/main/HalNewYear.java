package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;

//Когда показывать поздравление, салют и итоги года, как newyear.js на вебе. Всё по времени телефона
public class HalNewYear {
    //За какой год есть итоги (YearActivity)
    public static final int RESULTS_YEAR=2026;
    private static final String PREFS="halNewYear";
    private static final String KEY_CLOSED="greetClosed";
    private static final String KEY_PARTY="partyYear";
    private static final String GREET_EVE="eve";
    private static final String GREET_NEW="new";

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }

    /**
     * Год, который наступил или наступает: в декабре - следующий
     *
     * @return Год
     */
    public static int getYear() {
        Calendar now=Calendar.getInstance();
        return now.get(Calendar.YEAR)+(now.get(Calendar.MONTH)==Calendar.DECEMBER?1:0);
    }

    /**
     * Какое поздравление показать над списком чатов. Закрытое 31 декабря 1 января появляется снова: ключ другой
     *
     * @param context Контекст
     * @return «eve2027» - 31 декабря, «new2027» - 1-5 января, null - не показывать или закрыто
     */
    public static String getGreet(Context context) {
        Calendar now=Calendar.getInstance();
        int month=now.get(Calendar.MONTH),day=now.get(Calendar.DAY_OF_MONTH);
        boolean isEve=month==Calendar.DECEMBER&&day==31;
        if(!isEve&&!(month==Calendar.JANUARY&&day<=5))return null;
        String key=(isEve?GREET_EVE:GREET_NEW)+getYear();
        return key.equals(getPrefs(context).getString(KEY_CLOSED,null))?null:key;
    }

    public static boolean isEve(String greet) {
        return greet.startsWith(GREET_EVE);
    }

    public static void closeGreet(Context context,String greet) {
        getPrefs(context).edit().putString(KEY_CLOSED,greet).apply();
    }

    /**
     * Нужен ли сейчас салют: 1 января, один раз за год
     *
     * @param context Контекст
     * @return true - показать и вызвать setPartyShown
     */
    public static boolean isPartyTime(Context context) {
        Calendar now=Calendar.getInstance();
        return now.get(Calendar.MONTH)==Calendar.JANUARY&&now.get(Calendar.DAY_OF_MONTH)==1
                &&getPrefs(context).getInt(KEY_PARTY,0)!=now.get(Calendar.YEAR);
    }

    public static void setPartyShown(Context context) {
        getPrefs(context).edit().putInt(KEY_PARTY,getYear()).apply();
    }

    /**
     * Забывает показы, до которых ещё не дошла дата: часы телефона переводили вперёд и вернули
     *
     * @param context Контекст
     * @return void
     */
    public static void resetFuture(Context context) {
        SharedPreferences prefs=getPrefs(context);
        Calendar now=Calendar.getInstance();
        if(prefs.getInt(KEY_PARTY,0)>now.get(Calendar.YEAR))prefs.edit().remove(KEY_PARTY).apply();
        String closed=prefs.getString(KEY_CLOSED,null);
        if(closed==null)return;
        boolean isEve=isEve(closed);
        int year=Integer.parseInt(closed.substring((isEve?GREET_EVE:GREET_NEW).length()));
        Calendar start=Calendar.getInstance();
        start.clear();
        start.set(isEve?year-1:year,isEve?Calendar.DECEMBER:Calendar.JANUARY,isEve?31:1);
        if(now.before(start))prefs.edit().remove(KEY_CLOSED).apply();
    }

    /**
     * Строка «Итоги 2026 года» в профиле: 23.12.2026-10.01.2027 включительно
     *
     * @return true - показывать
     */
    public static boolean isResultsShown() {
        Calendar now=Calendar.getInstance(),from=Calendar.getInstance(),to=Calendar.getInstance();
        from.clear();
        from.set(RESULTS_YEAR,Calendar.DECEMBER,23);
        to.clear();
        to.set(RESULTS_YEAR+1,Calendar.JANUARY,11);
        return !now.before(from)&&now.before(to);
    }

    /**
     * Сколько осталось до полуночи по времени телефона
     *
     * @return Миллисекунды
     */
    public static long getMsToMidnight() {
        Calendar midnight=Calendar.getInstance();
        long now=midnight.getTimeInMillis();
        midnight.set(Calendar.HOUR_OF_DAY,0);
        midnight.set(Calendar.MINUTE,0);
        midnight.set(Calendar.SECOND,0);
        midnight.set(Calendar.MILLISECOND,0);
        midnight.add(Calendar.DAY_OF_MONTH,1);
        return midnight.getTimeInMillis()-now;
    }
}
