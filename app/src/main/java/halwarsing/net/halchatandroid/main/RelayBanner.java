package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

import halwarsing.net.halchatandroid.R;

//Плашка «Ограниченный интернет» (hal_relay_banner) и выбор альтернативной работы сети (плашка, профиль)
public final class RelayBanner {
    //Порядок как NetRoute.MODE_AUTO, MODE_RELAY, MODE_DIRECT
    private static final int[] MODE_NAMES={R.string.net_mode_auto,R.string.net_mode_relay,R.string.net_mode_direct};

    private RelayBanner() {}

    /**
     * Находит плашку в разметке экрана и вешает нажатие
     *
     * @param activity Экран с подключённым hal_relay_banner
     * @return Плашка или null, если её нет в разметке
     */
    public static View bind(Activity activity) {
        View banner=activity.findViewById(R.id.relayBanner);
        if(banner!=null)banner.setOnClickListener(v->showModeDialog(activity,null));
        update(banner);
        return banner;
    }

    public static void update(View banner) {
        if(banner!=null)banner.setVisibility(NetRoute.isRelay()?View.VISIBLE:View.GONE);
    }

    /**
     * Окно выбора «Автоматически / Всегда включена / Выключена». Выбор сохраняется и применяется сразу
     *
     * @param activity Экран
     * @param onChanged Вызывается в UI-потоке после выбора, может быть null
     * @return void
     */
    public static void showModeDialog(Activity activity,Runnable onChanged) {
        if(activity.isFinishing())return;
        String[] names=new String[MODE_NAMES.length];
        for(int i=0;i<names.length;i++)names[i]=activity.getString(MODE_NAMES[i]);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.net_mode)
                .setSingleChoiceItems(names,NetRoute.getMode(),(d,which)->{
                    d.dismiss();
                    NetRoute.setMode(activity,which);
                    if(onChanged!=null)onChanged.run();
                })
                .setNegativeButton("Отмена",null)
                .show();
    }

    /**
     * Подпись выбранного режима. В автоматическом видно, работает ли запасной канал прямо сейчас
     *
     * @param context Контекст
     * @return Текст для строки настроек
     */
    public static String getModeText(Context context) {
        int mode=NetRoute.getMode();
        if(mode==NetRoute.MODE_AUTO&&NetRoute.isRelay())return context.getString(R.string.net_mode_auto_active);
        return context.getString(MODE_NAMES[mode]);
    }
}
