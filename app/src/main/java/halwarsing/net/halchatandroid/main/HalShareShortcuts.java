package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

public class HalShareShortcuts {
    private static final String TAG="HalShareShortcuts";
    private static final String CATEGORY_SHARE="halwarsing.net.halchatandroid.category.SHARE_TARGET";
    private static final String PREFIX="chat_";

    /**
     * Публикует или поднимает чат в меню «Поделиться» и отмечает его использование (для порядка в меню).
     * Иконка чата берётся из HalDrive в фоне, без неё - иконка приложения
     *
     * @param hc HalChat
     * @param chat Чат
     * @return void
     */
    protected static void reportChat(HalChat hc,HCChat chat) {
        if(chat==null||chat.name==null)return;
        Context context=hc.context.getApplicationContext();
        if(chat.icon==null||chat.icon.isEmpty()||chat.icon.equals("-1")) {
            push(context,chat,null);
            return;
        }
        hc.hd.getFileById(chat.icon).whenComplete((file,error)->{
            Bitmap icon=file==null?null:BitmapFactory.decodeFile(file.getAbsolutePath());
            push(context,chat,icon);
        });
    }

    /**
     * Убирает чат из меню «Поделиться» (чат удалён или пользователь из него вышел)
     *
     * @param context Контекст
     * @param chatId UID чата
     * @return void
     */
    protected static void removeChat(Context context,long chatId) {
        try {
            ShortcutManagerCompat.removeLongLivedShortcuts(context,Collections.singletonList(PREFIX+chatId));
        } catch(Exception e) {
            Log.e(TAG,"removeChat",e);
        }
    }

    /**
     * Убирает все чаты из меню «Поделиться» (выход из аккаунта)
     *
     * @param context Контекст
     * @return void
     */
    protected static void removeAll(Context context) {
        try {
            //removeAllDynamicShortcuts не убирает ярлыки, которые система уже сохранила как long-lived
            List<String> ids=new ArrayList<>();
            for(ShortcutInfoCompat shortcut:ShortcutManagerCompat.getDynamicShortcuts(context))ids.add(shortcut.getId());
            ShortcutManagerCompat.removeLongLivedShortcuts(context,ids);
            ShortcutManagerCompat.removeAllDynamicShortcuts(context);
        } catch(Exception e) {
            Log.e(TAG,"removeAll",e);
        }
    }

    /**
     * UID чата, выбранного в верхнем ряду меню «Поделиться»
     *
     * @param intent Intent ACTION_SEND
     * @return UID чата или -1, если выбрано само приложение
     */
    protected static long chatIdFromShare(Intent intent) {
        String id=intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID);
        if(id==null||!id.startsWith(PREFIX))return -1;
        try {
            return Long.parseLong(id.substring(PREFIX.length()));
        } catch(NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Публикует ярлык чата (pushDynamicShortcut сам вытесняет самые старые, если ярлыков больше лимита системы)
     *
     * @param context Контекст приложения
     * @param chat Чат
     * @param icon Иконка или null
     * @return void
     */
    private static void push(Context context,HCChat chat,Bitmap icon) {
        try {
            //Intent ярлыка нужен системе, при «Поделиться» открывается ShareReceiverActivity с id ярлыка
            Intent intent=new Intent(context,ChatActivity.class);
            intent.setAction(Intent.ACTION_VIEW);
            intent.putExtra("uid",chat.chatUID);
            ShortcutInfoCompat shortcut=new ShortcutInfoCompat.Builder(context,PREFIX+chat.chatUID)
                    .setShortLabel(chat.name.isEmpty()?"HalChat":chat.name)
                    .setIcon(icon==null?IconCompat.createWithResource(context,R.mipmap.ic_launcher):IconCompat.createWithBitmap(icon))
                    .setIntent(intent)
                    .setLongLived(true)
                    .setCategories(Collections.singleton(CATEGORY_SHARE))
                    .build();
            ShortcutManagerCompat.pushDynamicShortcut(context,shortcut);
        } catch(Exception e) {
            Log.e(TAG,"push",e);
        }
    }
}
