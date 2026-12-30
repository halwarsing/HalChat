package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.bumptech.glide.Glide;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HNNotification;

//Уведомления HalNet: загрузка, счётчик колокольчика, ссылки и кнопки, push t=ntf
public final class HalNotifications {
    private static final String TAG="HCANTF";
    private static final String PREFS="halNotifications";
    private static final String KEY_ACCEPTED="accepted";
    private static final String KEY_PUSH_DONE="pushDone";
    private static final Pattern PROFILE_PATH=Pattern.compile("/id(\\d+)/?");
    private static final Pattern MEET_PATH=Pattern.compile("/meet/id(\\d+)/?");
    private static final long PUSH_TIMEOUT_S=15;
    private static final long AVATAR_TIMEOUT_S=2;
    private static final int AVATAR_SIZE=128;

    //Состояние меняется только в UI-потоке
    private static final Handler handler=new Handler(Looper.getMainLooper());
    private static final List<Runnable> listeners=new CopyOnWriteArrayList<>();
    private static int count=0;
    private static List<HNNotification> last=new ArrayList<>();

    private HalNotifications() {}

    /**
     * Подписка на счётчик и новые уведомления
     *
     * @param listener Вызывается в UI-потоке
     * @return void
     */
    static void addListener(Runnable listener) {
        if(!listeners.contains(listener))listeners.add(listener);
    }

    static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    static int getCount() {
        return count;
    }

    /** @return Последние 5 уведомлений из прошлой загрузки, новые сверху */
    static List<HNNotification> getLast() {
        return last;
    }

    private static void set(int newCount,List<HNNotification> list) {
        count=newCount;
        if(list!=null)last=list;
        for(Runnable r:listeners)r.run();
    }

    /**
     * Последние 5 уведомлений и счётчик
     *
     * @param hc HalChat
     * @param isBackground true - загрузка без участия человека: вкладка HalNet на сайте всё равно сыграет звук нового
     * @return Future с уведомлениями, при отказе сервера - ошибка
     */
    static CompletableFuture<List<HNNotification>> load(HalChat hc,boolean isBackground) {
        JSONObject params=new JSONObject();
        try {
            if(isBackground)params.put("noMark",1);
        } catch(JSONException e) {
            Log.e(TAG,"load",e);
        }
        return hc.hnapi.apiReq("getNotifications",params).thenApply(res->{
            checkResult(res);
            List<HNNotification> list=HNNotification.listFromJson(res.optJSONArray("notifications"));
            int newCount=res.optInt("count");
            handler.post(()->set(newCount,list));
            return list;
        });
    }

    /**
     * Страница всех уведомлений. Сервер отмечает её прочитанной, isNew - значение до отметки
     *
     * @param hc HalChat
     * @param before UID последнего показанного, 0 - с начала
     * @param limit Сколько, до 50
     * @return Future с ответом: notifications, hasMore
     */
    static CompletableFuture<JSONObject> loadAll(HalChat hc,long before,int limit) {
        JSONObject params=new JSONObject();
        try {
            params.put("check",1).put("limit",limit);
            if(before>0)params.put("before",before);
        } catch(JSONException e) {
            Log.e(TAG,"loadAll",e);
        }
        return hc.hnapi.apiReq("getAllNotifications",params).thenApply(res->{
            checkResult(res);
            return res;
        });
    }

    private static void checkResult(JSONObject res) {
        int code=res.optInt("errorCode",-1);
        if(code!=0)throw new CompletionException(new IOException("HalNet error "+code+": "+res.optString("error")));
    }

    /**
     * Уведомления показаны: отмечает их прочитанными, обнуляет счётчик и убирает push. Вызывать из UI-потока
     *
     * @param hc HalChat
     * @return void
     */
    static void check(HalChat hc) {
        NotificationHelper.clearHalNet(hc.context);
        set(0,null);
        hc.hnapi.apiReq("checkNotifications",null).exceptionally(error->{
            Log.e(TAG,"checkNotifications",error);
            return null;
        });
    }

    //Actions

    /**
     * Открывает ссылку уведомления: профиль, приглашение и HalChatMeet - в приложении, остальное - в браузере
     *
     * @param activity Экран
     * @param url Ссылка
     * @return void
     */
    static void openUrl(Activity activity,String url) {
        Uri link=Uri.parse(url);
        String host=link.getHost(),path=link.getPath()==null?"":link.getPath();
        if(!"https".equalsIgnoreCase(link.getScheme())&&!"http".equalsIgnoreCase(link.getScheme()))return;
        if("halwarsing.net".equalsIgnoreCase(host)) {
            Matcher profile=PROFILE_PATH.matcher(path);
            if(profile.matches()) {
                activity.startActivity(new Intent(activity,ChatUserActivity.class).putExtra("uid",Long.parseLong(profile.group(1))));
                return;
            }
        } else if("halchat.halwarsing.net".equalsIgnoreCase(host)) {
            Matcher meet=MEET_PATH.matcher(path);
            String chatLinkId=path.equals("/joinChat")?link.getQueryParameter("id"):null;
            if(chatLinkId!=null) {
                activity.startActivity(new Intent(activity,JoinChatByLinkActivity.class).putExtra("linkId",chatLinkId));
                return;
            }
            if(meet.matches()) {
                //Остальное экран загрузит сам
                activity.startActivity(new Intent(activity,MeetDetailsActivity.class).putExtra("meet","{\"uid\":"+meet.group(1)+"}"));
                return;
            }
        }
        Uri hal=HalLinks.parseHal(url);
        if(hal!=null&&!HalLinks.isShort(hal)) {
            activity.startActivity(MainActivity.getChatListIntent(activity).setAction(Intent.ACTION_VIEW).setData(hal));
            return;
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW,link));
        } catch(ActivityNotFoundException e) {
            Log.e(TAG,"No browser",e);
        }
    }

    /**
     * Нажата кнопка уведомления: «Перезвонить» и «Принять» выполняет приложение, остальные открывают свою ссылку
     *
     * @param activity Экран
     * @param hc HalChat
     * @param n Уведомление
     * @param index Номер кнопки
     * @return void
     */
    static void onButton(Activity activity,HalChat hc,HNNotification n,int index) {
        if(index<0||index>=n.buttons.size())return;
        if(n.isMissedCall()&&n.fromId>0)CallActivity.startCall(activity,n.fromId,n.fromNick);
        else if(n.isInvite()&&n.chatId>0)acceptInvite(activity,hc,n);
        else openUrl(activity,n.buttons.get(index).url);
    }

    //Вступает сам чат при открытии (joinChatOnOpen). Пароль ещё не пришёл - экран ввода пароля
    private static void acceptInvite(Activity activity,HalChat hc,HNNotification n) {
        getPrefs(activity).edit().putBoolean(KEY_ACCEPTED+n.uid,true).apply();
        HCChat chat=hc.chatGroupChats.getChatInfo(n.chatId);
        activity.startActivity(chat==null?new Intent(activity,JoinChatByLinkActivity.class).putExtra("chatId",String.valueOf(n.chatId))
                :MainActivity.getChatIntent(activity,hc,n.chatId,chat.name));
    }

    /**
     * Принято ли приглашение: сервер этого не хранит, поэтому помним нажатие и смотрим, открылся ли чат
     *
     * @param context Контекст
     * @param hc HalChat
     * @param n Уведомление
     * @return true - вместо кнопки «Вы вступили в чат»
     */
    static boolean isAccepted(Context context,HalChat hc,HNNotification n) {
        return n.isInvite()&&getPrefs(context).getBoolean(KEY_ACCEPTED+n.uid,false)&&hc.chatGroupChats.hasPasswordChat(n.chatId);
    }

    /**
     * Отмечает нажатие в шторке выполненным. Android может повторить старый Intent при открытии приложения,
     * поэтому отметка хранится на диске
     *
     * @param context Контекст
     * @param created Время создания Intent, 0 - Intent прошлой версии приложения
     * @return true - выполняется впервые, false - это повтор
     */
    static boolean takePush(Context context,long created) {
        if(created==0||getPrefs(context).getBoolean(KEY_PUSH_DONE+created,false))return false;
        getPrefs(context).edit().putBoolean(KEY_PUSH_DONE+created,true).apply();
        return true;
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }

    //Push

    /**
     * Push t=ntf. Текста в нём нет: уведомление берётся с сервера. На экране приложения обновляется только счётчик.
     * Приглашение в чат не дублируем: о нём уже говорит уведомление о новом чате (HalChat.notifNewChat).
     * Вызывать не из UI-потока
     *
     * @param context Контекст приложения
     * @param hc HalChat
     * @param uid UID уведомления
     * @return void
     */
    static void onPush(Context context,HalChat hc,long uid) {
        List<HNNotification> list;
        try {
            list=load(hc,true).get(PUSH_TIMEOUT_S,TimeUnit.SECONDS);
        } catch(Exception e) {
            Log.e(TAG,"onPush",e);
            return;
        }
        if(((HalChatApp)context.getApplicationContext()).isAppVisible()||hc.chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_MUTE_NOTIFICATIONS))return;
        for(HNNotification n:list) {
            if(n.uid!=uid)continue;
            if(!n.isInvite())NotificationHelper.showHalNet(context,n,loadAvatar(context,hc,n.fromIcon));
            return;
        }
        NotificationHelper.showHalNet(context,null,null);
    }

    private static Bitmap loadAvatar(Context context,HalChat hc,String icon) {
        if(icon==null)return null;
        try {
            File file=hc.hd.getFileById(icon).get(AVATAR_TIMEOUT_S,TimeUnit.SECONDS);
            return file==null?null:Glide.with(context).asBitmap().load(file).circleCrop().submit(AVATAR_SIZE,AVATAR_SIZE).get(AVATAR_TIMEOUT_S,TimeUnit.SECONDS);
        } catch(Exception e) {
            Log.w(TAG,"Без аватара: "+e);
            return null;
        }
    }
}
