package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.function.IntConsumer;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

//Меню чата «⋮» (chat_menu): участники, настройки, уведомления, выйти. Одно на экраны чата и участников
public class ChatMenu {
    /**
     * Показывает меню под кнопкой. Пункт экрана, на котором уже находимся, скрыт
     *
     * @param activity Экран (ChatActivity или UsersChatActivity)
     * @param hc HalChat
     * @param chatId UID чата
     * @param anchor Кнопка меню
     * @param yOffset Сдвиг вниз от кнопки, px
     * @param onNotifyMode Получает новый режим уведомлений (экран обновляет свою копию чата), может быть null
     * @param onCheckHistory Сверка истории с сервером, только в debug-сборке; null - пункта нет
     * @return void
     */
    public static void show(Activity activity,HalChat hc,long chatId,View anchor,int yOffset,IntConsumer onNotifyMode,Runnable onCheckHistory) {
        View popupView=LayoutInflater.from(activity).inflate(R.layout.chat_menu,null);
        PopupWindow popup=new PopupWindow(popupView,LinearLayout.LayoutParams.WRAP_CONTENT,LinearLayout.LayoutParams.WRAP_CONTENT,true);

        //debuggable - сборка из Android Studio (BuildConfig в проекте не создаётся)
        boolean isDebug=(activity.getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0;
        View check=popupView.findViewById(R.id.menuCheckHistory);
        check.setVisibility(isDebug&&onCheckHistory!=null?View.VISIBLE:View.GONE);
        check.setOnClickListener((View v)->{
            popup.dismiss();
            onCheckHistory.run();
        });

        View users=popupView.findViewById(R.id.menuChatUsers);
        users.setVisibility(activity instanceof UsersChatActivity?View.GONE:View.VISIBLE);
        users.setOnClickListener((View v)->{
            popup.dismiss();
            open(activity,UsersChatActivity.class,chatId);
        });
        View settings=popupView.findViewById(R.id.menuChatSettings);
        settings.setVisibility(HalChatGroupChats.canManageChat(hc.chatGroupChats.getChatInfo(chatId))?View.VISIBLE:View.GONE);
        settings.setOnClickListener((View v)->{
            popup.dismiss();
            open(activity,SettingsChatActivity.class,chatId);
        });
        popupView.findViewById(R.id.menuChatNotify).setOnClickListener((View v)->{
            popup.dismiss();
            showNotifyModeDialog(activity,hc,chatId,onNotifyMode);
        });
        popupView.findViewById(R.id.menuExitChat).setOnClickListener((View v)->{
            popup.dismiss();
            hc.chatGroupChats.exitChat(chatId).thenAccept(d->activity.runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(activity))return;
                if(d) {
                    activity.startActivity(MainActivity.getChatListIntent(activity));
                    activity.finish();
                } else {
                    Toast.makeText(activity,"Не получилось выйти из чата",Toast.LENGTH_SHORT).show();
                }
            }));
        });

        popup.showAsDropDown(anchor,-anchor.getWidth(),yOffset,Gravity.END);
    }

    /**
     * Выбор уведомлений чата: включены, без звука (тихо, в шторке), выключены (не показываются совсем)
     *
     * @param activity Экран
     * @param hc HalChat
     * @param chatId UID чата
     * @param onNotifyMode Получает выбранный режим, может быть null
     * @return void
     */
    public static void showNotifyModeDialog(Activity activity,HalChat hc,long chatId,IntConsumer onNotifyMode) {
        HCChat chat=hc.chatGroupChats.getChatInfo(chatId);
        if(chat==null)return;
        String[] modes={activity.getString(R.string.hal_notify_on),activity.getString(R.string.hal_notify_silent),activity.getString(R.string.hal_notify_off)};
        new AlertDialog.Builder(activity)
                .setTitle(R.string.hal_notify_chat_title)
                .setSingleChoiceItems(modes,chat.notifyMode,(d,which)->{
                    d.dismiss();
                    hc.chatGroupChats.setNotifyMode(chatId,which);
                    if(onNotifyMode!=null)onNotifyMode.accept(which);
                })
                .setNegativeButton("Отмена",null)
                .show();
    }

    private static void open(Activity activity,Class<?> screen,long chatId) {
        Intent intent=new Intent(activity,screen);
        intent.putExtra("uid",chatId);
        activity.startActivity(intent);
        activity.overridePendingTransition(R.anim.slide_in_down,R.anim.stay);
    }
}
