package halwarsing.net.halchatandroid.main;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HNNotification;
import halwarsing.net.halchatandroid.type.HNUser;

public class NotificationHelper {

    private static final String CHANNEL_ID = "halchat_messages";
    private static final String OLD_CHANNEL_ID = "halchat_channel";
    private static final String CHANNEL_NAME = "HalChat Уведомления";
    //Тег уведомлений о новом чате, id=chatId
    private static final String TAG_NEW_CHAT="newChat";
    private static final String TAG="NH";

    //Calls
    private static final String CALL_CHANNEL_ID="halchat_calls";
    private static final String CALL_ONGOING_CHANNEL_ID="halchat_call_ongoing";
    private static final String TAG_CALL="call";
    private static final int CALL_INCOMING_ID=1;

    //HalNet: тег и группа общие, id=uid уведомления
    private static final String HALNET_CHANNEL_ID="halnet";
    private static final String HALNET_NAME="HalNet";
    private static final String TAG_HALNET="halnet";
    private static final int HALNET_SUMMARY_ID=0;
    private static final int HALNET_GENERIC_ID=-1;
    private static final int HALNET_MAX_BUTTONS=3;

    //Сообщения: одно уведомление на место, тег placeTag, id общий
    private static final String TAG_CHAT="chat:";
    private static final int CHAT_NOTIFY_ID=0;
    private static final String EXTRA_PLACE="halchat.place";
    private static final int MAX_LINES=10; //Больше в развёрнутом уведомлении не видно
    private static final int ICON_PX=192; //48dp при xxxhdpi
    private static final long POST_DELAY_MS=250;
    private static final long SHADE_SYNC_MS=2000;
    private static final Map<String,Place> places=new HashMap<>();
    private static final Handler postHandler=new Handler(Looper.getMainLooper());
    private static long shadeSyncedAt=0;

    /**
     * Создаёт канал уведомлений HalChat со своим звуком (повторное создание ничего не меняет) и удаляет старый канал без звука
     *
     * @param context Контекст приложения
     * @param manager Менеджер уведомлений
     * @return void
     */
    private static void createChannel(Context context,NotificationManager manager) {
        if(manager.getNotificationChannel(CHANNEL_ID)!=null)return;
        manager.deleteNotificationChannel(OLD_CHANNEL_ID);
        NotificationChannel channel=new NotificationChannel(CHANNEL_ID,CHANNEL_NAME,NotificationManager.IMPORTANCE_HIGH);

        Uri soundUri=Uri.parse("android.resource://"+context.getPackageName()+"/raw/new_notification");

        AudioAttributes audioAttributes=new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        channel.setSound(soundUri,audioAttributes);
        channel.enableVibration(true);
        channel.setLockscreenVisibility(android.app.Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(channel);
    }

    /**
     * Картинка из файла, уменьшенная до размера значка (от ICON_PX): в уведомлении чата аватарка есть у каждого сообщения
     *
     * @param path Путь к файлу (может быть null)
     * @return Bitmap или null, если файла нет или он не картинка
     */
    private static Bitmap decodeOrNull(String path) {
        if(path==null)return null;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,options);
        options.inSampleSize=Math.max(1,Math.min(options.outWidth,options.outHeight)/ICON_PX);
        options.inJustDecodeBounds=false;
        return BitmapFactory.decodeFile(path,options);
    }

    /**
     * Отправитель для MessagingStyle. IconCompat.createWithBitmap(null) бросает исключение, поэтому без картинки - без иконки
     *
     * @param name Имя
     * @param avatar Аватарка или null
     * @return Person
     */
    private static Person buildSender(String name,Bitmap avatar) {
        Person.Builder builder=new Person.Builder().setName(name);
        if(avatar!=null)builder.setIcon(IconCompat.createWithBitmap(avatar));
        return builder.build();
    }

    /**
     * Помечает уведомление как сообщение мессенджера: высокий приоритет (Android до 8 и прошивки, которые на него смотрят),
     * категория «сообщение» (режим «Не беспокоить», экран блокировки), на экране блокировки - без текста, если так в настройках телефона
     *
     * @param builder Уведомление
     * @return void
     */
    private static void asMessage(NotificationCompat.Builder builder) {
        builder.setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE);
    }

    /**
     * Уведомление о приглашении в чат или о новом личном чате. По нажатию открывается список чатов
     *
     * @param context Контекст приложения
     * @param chat Новый чат
     * @param title Заголовок
     * @param text Текст
     * @param icon Путь к аватарке (пригласившего или чата), может не существовать
     * @return void
     */
    public static void showNewChatNotification(Context context,HCChat chat,String title,String text,String icon) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        createChannel(context,manager);

        //Пароля чата может ещё не быть, поэтому открываем список: там чат откроется как обычно (чат или ввод пароля)
        Intent intent=new Intent(context,MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent=PendingIntent.getActivity(
                context,(int)chat.chatUID,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder=new NotificationCompat.Builder(context,CHANNEL_ID)
                .setSmallIcon(R.drawable.zero)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pendingIntent)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true);

        Bitmap bitmap=decodeOrNull(icon);
        if(bitmap!=null)builder.setLargeIcon(bitmap);

        manager.notify(TAG_NEW_CHAT,(int)chat.chatUID,builder.build());
    }

    //Chat messages

    //Строка уведомления: сообщение чата или мой ответ из шторки (sender null, msgId - как у сообщения перед ним)
    private static class Line {
        final long msgId;
        final CharSequence text;
        final long timeMs;
        final Person sender;

        Line(long msgId,CharSequence text,long timeMs,Person sender) {
            this.msgId=msgId;
            this.text=text;
            this.timeMs=timeMs;
            this.sender=sender;
        }
    }

    //Уведомление одного места: чат, пространство (spaceUid) или комментарии поста (commentId)
    private static class Place {
        final long chatId,spaceUid,commentId;
        final List<Line> lines=new ArrayList<>();
        String title,iconPath;
        boolean isGroup,canReply;
        int count=0;
        //Звук следующего показа, показ уже запланирован
        boolean isAlert=false,isPosting=false;
        long changedAt=0;

        Place(long chatId,long spaceUid,long commentId) {
            this.chatId=chatId;
            this.spaceUid=spaceUid;
            this.commentId=commentId;
        }

        String tag() {
            return placeTag(chatId,spaceUid,commentId);
        }

        int indexOf(long msgId) {
            for(int i=0;i<lines.size();i++)if(lines.get(i).sender!=null&&lines.get(i).msgId==msgId)return i;
            return -1;
        }

        long newestId() {
            return lines.isEmpty()?0:lines.get(lines.size()-1).msgId;
        }
    }

    private static String placeTag(long chatId,long spaceUid,long commentId) {
        return TAG_CHAT+chatId+":"+spaceUid+":"+commentId;
    }

    private static NotificationManager getManager(Context context) {
        return (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /**
     * Сообщение пользователя в уведомлении его чата
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param user Отправитель
     * @param iconChat Путь к иконке чата
     * @param title Название чата или «Чат · Пространство» (в личном чате не показывается)
     * @param canReply Показать кнопку «Ответить»
     * @param silent true - без звука и вибрации
     * @return void
     */
    public static synchronized void showNotification(Context context,HCMessage msg,String text,HCChat chat,HNUser user,String iconChat,String title,boolean canReply,boolean silent) {
        showMessage(context,msg,text,chat,buildSender(user.nickname,decodeOrNull(user.fullPathIcon)),iconChat,title,canReply,silent);
    }

    /**
     * Сообщение канала (от имени чата) в его уведомлении
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param iconChat Путь к иконке чата
     * @param title Название чата или «Чат · Пространство»
     * @param canReply Показать кнопку «Ответить»
     * @param silent true - без звука и вибрации
     * @return void
     */
    public static synchronized void showChatNotification(Context context,HCMessage msg,String text,HCChat chat,String iconChat,String title,boolean canReply,boolean silent) {
        showMessage(context,msg,text,chat,buildSender(chat.name,decodeOrNull(iconChat)),iconChat,title,canReply,silent);
    }

    /**
     * Добавляет сообщение в уведомление места (или меняет текст уже показанного) и планирует показ
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param sender Отправитель
     * @param iconChat Путь к иконке чата
     * @param title Название чата или «Чат · Пространство»
     * @param canReply Показать кнопку «Ответить»
     * @param silent true - без звука и вибрации
     * @return void
     */
    private static void showMessage(Context context,HCMessage msg,String text,HCChat chat,Person sender,String iconChat,String title,boolean canReply,boolean silent) {
        NotificationManager manager=getManager(context);
        createChannel(context,manager);
        syncPlaces(manager);

        Place place=places.computeIfAbsent(placeTag(msg.chatId,msg.fromSpace,msg.commentMsg),k->new Place(msg.chatId,msg.fromSpace,msg.commentMsg));
        place.title=title;
        place.iconPath=iconChat;
        place.isGroup=!chat.isPrivate();
        place.canReply=canReply;
        if(!silent)place.isAlert=true;

        String message=msg.type==2?"Новый участник":msg.type==3?"Покинул чат":text;
        Line line=new Line(msg.msgId,message,msg.time*1000,sender);
        int index=place.indexOf(msg.msgId);
        if(index!=-1) {
            place.lines.set(index,line);
        } else {
            //Догрузка и push приходят в любом порядке, в уведомлении - по порядку чата
            int at=place.lines.size();
            while(at>0&&place.lines.get(at-1).msgId>msg.msgId)at--;
            place.lines.add(at,line);
            place.count++;
            if(place.lines.size()>MAX_LINES)place.lines.remove(0);
        }
        schedulePost(context,place);
    }

    /**
     * Мой ответ из шторки: строка «Вы» в том же уведомлении. Обновить уведомление нужно обязательно, иначе в поле ответа
     * остаётся крутиться значок отправки
     *
     * @param context Контекст приложения
     * @param chatId UID чата
     * @param spaceUid uid пространства, 0 - основной чат
     * @param commentId id поста, -1 - лента
     * @param text Текст ответа, пустой - только обновить уведомление
     * @return void
     */
    public static synchronized void addReply(Context context,long chatId,long spaceUid,long commentId,String text) {
        syncPlaces(getManager(context));
        Place place=places.get(placeTag(chatId,spaceUid,commentId));
        if(place==null)return;
        if(!text.isEmpty()) {
            place.lines.add(new Line(place.newestId(),text,System.currentTimeMillis(),null));
            if(place.lines.size()>MAX_LINES)place.lines.remove(0);
            place.count=0;
        }
        schedulePost(context,place);
    }

    /**
     * Показ через POST_DELAY_MS, один на все изменения за это время: Android отбрасывает обновления чаще примерно 5 в секунду,
     * и последнее сообщение догрузки могло бы не показаться
     *
     * @param context Контекст приложения
     * @param place Место
     * @return void
     */
    private static void schedulePost(Context context,Place place) {
        place.changedAt=SystemClock.elapsedRealtime();
        if(place.isPosting)return;
        place.isPosting=true;
        postHandler.postDelayed(()->TaskExecutorManager.getInstance().submitAPI("notify:"+place.tag(),()->{
            postPlace(context,place);
            return null;
        }),POST_DELAY_MS);
    }

    /**
     * Показывает уведомление места: последние сообщения и кнопки «Ответить» и «Прочитано»
     *
     * @param context Контекст приложения
     * @param place Место
     * @return void
     */
    private static synchronized void postPlace(Context context,Place place) {
        place.isPosting=false;
        //Пока ждали, чат открыли или уведомление убрали
        if(places.get(place.tag())!=place||place.lines.isEmpty())return;

        NotificationCompat.MessagingStyle style=new NotificationCompat.MessagingStyle(buildSender(context.getString(R.string.notify_you),null));
        style.setGroupConversation(place.isGroup);
        if(place.isGroup)style.setConversationTitle(place.title);
        long[] ids=new long[place.lines.size()];
        for(int i=0;i<ids.length;i++) {
            Line line=place.lines.get(i);
            style.addMessage(line.text,line.timeMs,line.sender);
            ids[i]=line.msgId;
        }

        Intent intent=new Intent(context,ChatActivity.class).putExtra("uid",place.chatId);
        if(place.spaceUid!=0)intent.putExtra("spaceUid",place.spaceUid);
        if(place.commentId!=-1)intent.putExtra("commentId",place.commentId);
        //Код запроса по месту: extras у мест разные, иначе FLAG_UPDATE_CURRENT перепишет соседнее уведомление
        PendingIntent open=PendingIntent.getActivity(context,place.tag().hashCode(),intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder=new NotificationCompat.Builder(context,CHANNEL_ID)
                .setSmallIcon(R.drawable.zero)
                .setStyle(style)
                .setContentIntent(open)
                .setNumber(place.count)
                .setWhen(place.lines.get(ids.length-1).timeMs)
                .setShowWhen(true)
                //Без своей группы setSilent перекладывал бы уведомление в общую группу «silent» и обратно
                .setGroup(place.tag())
                .setSilent(!place.isAlert)
                .setAutoCancel(true)
                .addExtras(placeExtras(place,ids));
        if(place.isGroup)builder.setLargeIcon(decodeOrNull(place.iconPath));
        if(place.canReply)builder.addAction(replyAction(context,place));
        builder.addAction(new NotificationCompat.Action.Builder(0,context.getString(R.string.notify_read),placeIntent(context,place,NotifyActionReceiver.ACTION_READ))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build());
        asMessage(builder);

        getManager(context).notify(place.tag(),CHAT_NOTIFY_ID,builder.build());
        place.isAlert=false;
        place.changedAt=SystemClock.elapsedRealtime();
    }

    private static NotificationCompat.Action replyAction(Context context,Place place) {
        return new NotificationCompat.Action.Builder(0,context.getString(R.string.notify_reply),placeIntent(context,place,NotifyActionReceiver.ACTION_REPLY))
                .addRemoteInput(new RemoteInput.Builder(NotifyActionReceiver.KEY_TEXT).setLabel(context.getString(R.string.notify_reply_hint)).build())
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .build();
    }

    private static PendingIntent placeIntent(Context context,Place place,String action) {
        Intent intent=new Intent(context,NotifyActionReceiver.class).setAction(action)
                .putExtra(NotifyActionReceiver.EXTRA_CHAT,place.chatId)
                .putExtra(NotifyActionReceiver.EXTRA_SPACE,place.spaceUid)
                .putExtra(NotifyActionReceiver.EXTRA_COMMENT,place.commentId)
                .putExtra(NotifyActionReceiver.EXTRA_MSG,place.newestId());
        //Текст ответа в Intent вписывает система, поэтому он изменяемый (до Android 12 - по умолчанию)
        int mutability=!NotifyActionReceiver.ACTION_REPLY.equals(action)?PendingIntent.FLAG_IMMUTABLE
                :Build.VERSION.SDK_INT>=Build.VERSION_CODES.S?PendingIntent.FLAG_MUTABLE:0;
        return PendingIntent.getBroadcast(context,place.tag().hashCode(),intent,PendingIntent.FLAG_UPDATE_CURRENT|mutability);
    }

    //То, чего нет в самом уведомлении: по этим данным restorePlace продолжает его после перезапуска процесса
    private static Bundle placeExtras(Place place,long[] ids) {
        Bundle data=new Bundle();
        data.putLongArray("ids",ids);
        data.putString("title",place.title);
        data.putString("icon",place.iconPath);
        data.putBoolean("isGroup",place.isGroup);
        data.putBoolean("canReply",place.canReply);
        data.putInt("count",place.count);
        Bundle out=new Bundle();
        out.putBundle(EXTRA_PLACE,data);
        return out;
    }

    /**
     * Сверяет места в памяти со шторкой: смахнутые забываются, показанные до перезапуска процесса восстанавливаются.
     * Не чаще раза в SHADE_SYNC_MS: шторка отдаёт только что показанное и убранное с задержкой
     *
     * @param manager Менеджер уведомлений
     * @return void
     */
    private static void syncPlaces(NotificationManager manager) {
        long now=SystemClock.elapsedRealtime();
        if(shadeSyncedAt!=0&&now-shadeSyncedAt<SHADE_SYNC_MS)return;
        shadeSyncedAt=now;
        Set<String> shown=new HashSet<>();
        for(StatusBarNotification sbn:manager.getActiveNotifications()) {
            String tag=sbn.getTag();
            if(tag==null||!tag.startsWith(TAG_CHAT))continue;
            shown.add(tag);
            if(!places.containsKey(tag))restorePlace(tag,sbn.getNotification());
        }
        places.entrySet().removeIf(e->!shown.contains(e.getKey())&&now-e.getValue().changedAt>SHADE_SYNC_MS);
    }

    private static void restorePlace(String tag,Notification notification) {
        Bundle data=notification.extras.getBundle(EXTRA_PLACE);
        NotificationCompat.MessagingStyle style=NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification);
        long[] ids=data==null?null:data.getLongArray("ids");
        if(ids==null||style==null||style.getMessages().size()!=ids.length)return;
        //chat:chatId:spaceUid:commentId
        String[] parts=tag.split(":");
        Place place=new Place(Long.parseLong(parts[1]),Long.parseLong(parts[2]),Long.parseLong(parts[3]));
        for(int i=0;i<ids.length;i++) {
            NotificationCompat.MessagingStyle.Message m=style.getMessages().get(i);
            place.lines.add(new Line(ids[i],m.getText(),m.getTimestamp(),m.getPerson()));
        }
        place.title=data.getString("title");
        place.iconPath=data.getString("icon");
        place.isGroup=data.getBoolean("isGroup");
        place.canReply=data.getBoolean("canReply");
        place.count=data.getInt("count");
        places.put(tag,place);
    }

    /**
     * Убирает уведомление одного места (открыто на экране или нажато «Прочитано»). С основным чатом убирается и «новый чат»
     *
     * @param context Контекст приложения
     * @param chatId UID чата
     * @param spaceUid uid пространства, 0 - основной чат
     * @param commentId id поста, -1 - лента
     * @return void
     */
    public static synchronized void clearPlaceNotification(Context context,long chatId,long spaceUid,long commentId) {
        NotificationManager manager=getManager(context);
        syncPlaces(manager);
        cancelPlace(manager,placeTag(chatId,spaceUid,commentId));
        if(spaceUid==0&&commentId==-1)manager.cancel(TAG_NEW_CHAT,(int)chatId);
    }

    /**
     * Убирает все уведомления чата вместе с пространствами и комментариями (чат удалён)
     *
     * @param context Контекст приложения
     * @param chatId UID чата
     * @return void
     */
    public static synchronized void clearChatNotifications(Context context,long chatId) {
        NotificationManager manager=getManager(context);
        syncPlaces(manager);
        String prefix=TAG_CHAT+chatId+":";
        Set<String> tags=new HashSet<>(places.keySet());
        for(StatusBarNotification sbn:manager.getActiveNotifications())if(sbn.getTag()!=null)tags.add(sbn.getTag());
        for(String tag:tags)if(tag.startsWith(prefix))cancelPlace(manager,tag);
        manager.cancel(TAG_NEW_CHAT,(int)chatId);
    }

    private static void cancelPlace(NotificationManager manager,String tag) {
        places.remove(tag);
        manager.cancel(tag,CHAT_NOTIFY_ID);
        //Шторка ещё какое-то время отдаёт убранное, иначе restorePlace вернул бы его
        shadeSyncedAt=SystemClock.elapsedRealtime();
    }

    private static Place findPlace(Context context,long msgId) {
        syncPlaces(getManager(context));
        for(Place place:places.values())if(place.indexOf(msgId)!=-1)return place;
        return null;
    }

    /**
     * Показано ли сообщение сейчас в уведомлении
     *
     * @param context Контекст приложения
     * @param msgId UID сообщения
     * @return true - есть в шторке
     */
    public static synchronized boolean isMessageShown(Context context,long msgId) {
        return findPlace(context,msgId)!=null;
    }

    /**
     * Сообщение удалено: убирает его из уведомления чата. Чужих сообщений не осталось - убирает уведомление
     *
     * @param context Контекст приложения
     * @param msgId UID сообщения
     * @return void
     */
    public static synchronized void removeMessageNotification(Context context,long msgId) {
        Place place=findPlace(context,msgId);
        if(place==null)return;
        place.lines.remove(place.indexOf(msgId));
        place.count=Math.max(0,place.count-1);
        for(Line line:place.lines) {
            if(line.sender==null)continue;
            schedulePost(context,place);
            return;
        }
        cancelPlace(getManager(context),place.tag());
    }

    private static boolean isSummary(StatusBarNotification sbn) {
        return (sbn.getNotification().flags&Notification.FLAG_GROUP_SUMMARY)!=0;
    }

    /**
     * Уведомление HalNet: ник, текст, аватар и те же кнопки, что в приложении. Несколько штук собираются в группу
     *
     * @param context Контекст приложения
     * @param n Уведомление, null - общее «Новые уведомления» (самого уведомления среди последних нет)
     * @param avatar Круглый аватар отправителя или null
     * @return void
     */
    public static synchronized void showHalNet(Context context,HNNotification n,Bitmap avatar) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(manager.getNotificationChannel(HALNET_CHANNEL_ID)==null) {
            NotificationChannel channel=new NotificationChannel(HALNET_CHANNEL_ID,context.getString(R.string.hn_channel_name),NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(context.getString(R.string.hn_channel_desc));
            manager.createNotificationChannel(channel);
        }

        String text=n==null?context.getString(R.string.hn_push_generic):n.text;
        NotificationCompat.Builder builder=buildHalNet(context)
                .setSubText(HALNET_NAME)
                .setContentTitle(n==null||n.fromNick==null?HALNET_NAME:"~"+n.fromNick)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setLargeIcon(avatar)
                .setContentIntent(halNetIntent(context,n,NotificationsActivity.BUTTON_NONE));
        if(n!=null&&n.time>0)builder.setWhen(n.time*1000).setShowWhen(true);
        for(int i=0;n!=null&&i<Math.min(HALNET_MAX_BUTTONS,n.buttons.size());i++)builder.addAction(0,n.buttons.get(i).text,halNetIntent(context,n,i));

        int id=n==null?HALNET_GENERIC_ID:(int)n.uid;
        int count=1;
        for(StatusBarNotification sbn:manager.getActiveNotifications()) {
            if(TAG_HALNET.equals(sbn.getTag())&&sbn.getId()!=id&&!isSummary(sbn))count++;
        }
        manager.notify(TAG_HALNET,id,builder.build());
        String summary=context.getResources().getQuantityString(R.plurals.hn_push_summary,count,count);
        manager.notify(TAG_HALNET,HALNET_SUMMARY_ID,buildHalNet(context)
                .setContentTitle(summary)
                .setStyle(new NotificationCompat.InboxStyle().setSummaryText(summary))
                .setGroupSummary(true)
                .setContentIntent(halNetIntent(context,null,NotificationsActivity.BUTTON_NONE))
                .build());
    }

    private static NotificationCompat.Builder buildHalNet(Context context) {
        return new NotificationCompat.Builder(context,HALNET_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context,R.color.accent2))
                .setGroup(TAG_HALNET)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true);
    }

    private static PendingIntent halNetIntent(Context context,HNNotification n,int button) {
        return PendingIntent.getActivity(context,0,NotificationsActivity.pushIntent(context,n,button),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * Убирает из шторки все уведомления HalNet
     *
     * @param context Контекст
     * @return void
     */
    public static synchronized void clearHalNet(Context context) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        for(StatusBarNotification sbn:manager.getActiveNotifications()) {
            if(TAG_HALNET.equals(sbn.getTag()))manager.cancel(TAG_HALNET,sbn.getId());
        }
    }

    /**
     * Каналы звонков: входящий (системная мелодия звонка) и идущий (без звука)
     *
     * @param manager Менеджер уведомлений
     * @return void
     */
    private static void createCallChannels(NotificationManager manager) {
        if(manager.getNotificationChannel(CALL_CHANNEL_ID)==null) {
            NotificationChannel ring=new NotificationChannel(CALL_CHANNEL_ID,"Входящие звонки",NotificationManager.IMPORTANCE_HIGH);
            ring.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            ring.enableVibration(true);
            ring.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            manager.createNotificationChannel(ring);
        }
        if(manager.getNotificationChannel(CALL_ONGOING_CHANNEL_ID)==null) {
            manager.createNotificationChannel(new NotificationChannel(CALL_ONGOING_CHANNEL_ID,"Идущий звонок",NotificationManager.IMPORTANCE_LOW));
        }
    }

    private static PendingIntent callAction(Context context,String action) {
        Intent intent=new Intent(context,CallActionReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(context,action.hashCode(),intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * Входящий звонок: CallStyle «Отклонить / Ответить» и full-screen intent на экран звонка. Мелодия повторяется (FLAG_INSISTENT),
     * пока уведомление не убрано или не истекло время звонка
     *
     * @param context Контекст приложения
     * @param nickname Кто звонит
     * @param avatar Аватар звонящего или null
     * @param timeoutMs Сколько ещё звонить (по expiresIn сервера)
     * @return void
     */
    public static void showIncomingCall(Context context,String nickname,Bitmap avatar,long timeoutMs) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        PendingIntent open=CallActivity.pendingOpen(context,false);
        Notification notification;
        createCallChannels(manager);
        notification=new NotificationCompat.Builder(context,CALL_CHANNEL_ID)
                .setLargeIcon(avatar)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context,R.color.accent2))
                .setContentTitle(nickname)
                .setContentText(context.getString(R.string.call_incoming_notify))
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setTimeoutAfter(timeoutMs)
                .setContentIntent(open)
                .setFullScreenIntent(open,true)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(buildSender(nickname,avatar),callAction(context,CallActionReceiver.ACTION_DECLINE),CallActivity.pendingOpen(context,true)))
                .build();
        notification.flags|=Notification.FLAG_INSISTENT;
        manager.notify(TAG_CALL,CALL_INCOMING_ID,notification);
    }

    public static void cancelIncomingCall(Context context) {
        ((NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(TAG_CALL,CALL_INCOMING_ID);
    }

    /**
     * Уведомление идущего звонка для CallService: CallStyle с «Положить», таймер с входа собеседника
     *
     * @param context Контекст
     * @param call Звонок, может быть null (сервис запустился, а звонок уже закончился)
     * @return Уведомление
     */
    public static Notification buildOngoingCall(Context context,HalCall call) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        String name=call==null?context.getString(R.string.call_ended):call.getDisplayName();
        int text=call==null?R.string.call_ended
                :call.state==HalCall.STATE_TALK?R.string.call_ongoing_notify
                :call.state==HalCall.STATE_WAIT_KEY?R.string.call_key_wait
                :call.connected?R.string.call_ringing:R.string.call_connecting;
        NotificationCompat.Builder builder;
        createCallChannels(manager);
        builder=new NotificationCompat.Builder(context,CALL_ONGOING_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context,R.color.accent2))
                .setContentText(context.getString(text))
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(CallActivity.pendingOpen(context,false))
                .setLargeIcon(call==null?null:call.avatar)
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(buildSender(name,call==null?null:call.avatar),callAction(context,CallActionReceiver.ACTION_HANGUP)));
        if(call!=null&&call.talkStartMs>0)builder.setWhen(call.talkStartMs).setShowWhen(true).setUsesChronometer(true);
        return builder.build();
    }

    /**
     * Уведомление группового голосового для CallService: CallStyle с «Выйти», время с начала комнаты
     *
     * @param context Контекст
     * @param group Голосовой
     * @return Уведомление
     */
    public static Notification buildOngoingVoice(Context context,HalVoiceGroup group) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        String name=group.title==null?context.getString(R.string.space_main_voice):group.title;
        NotificationCompat.Builder builder;
        createCallChannels(manager);
        builder=new NotificationCompat.Builder(context,CALL_ONGOING_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context,R.color.accent2))
                .setContentText(group.chatName)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(VoiceRoomActivity.pendingOpen(context))
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(buildSender(name,null),callAction(context,CallActionReceiver.ACTION_VOICE_LEAVE)));
        if(group.startedAtMs>0)builder.setWhen(group.startedAtMs).setShowWhen(true).setUsesChronometer(true);
        return builder.build();
    }
}