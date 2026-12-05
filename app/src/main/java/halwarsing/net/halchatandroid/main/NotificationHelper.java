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
import android.net.Uri;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.graphics.drawable.IconCompat;

import java.util.HashMap;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HNUser;

public class NotificationHelper {

    private static final String CHANNEL_ID = "halchat_messages";
    private static final String OLD_CHANNEL_ID = "halchat_channel";
    private static final String CHANNEL_NAME = "HalChat Уведомления";
    private static final String GROUP_KEY_CHAT = "halchat_group";
    //Тег уведомлений о новом чате: id=chatId не пересекается со сводкой сообщений чата
    private static final String TAG_NEW_CHAT="newChat";
    private static final String TAG="NH";

    private static final HashMap<Long, Integer> unreadMessages = new HashMap<>();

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
     * Картинка из файла
     *
     * @param path Путь к файлу (может быть null)
     * @return Bitmap или null, если файла нет или он не картинка
     */
    private static Bitmap decodeOrNull(String path) {
        return path==null?null:BitmapFactory.decodeFile(path);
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

    /**
     * Уведомление о сообщении от пользователя
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param user Отправитель
     * @param iconChat Путь к иконке чата
     * @param silent true - без звука и вибрации
     * @return void
     */
    public static synchronized void showNotification(Context context, HCMessage msg, String text, HCChat chat, HNUser user, String iconChat, boolean silent) {
        showMessage(context,msg,text,chat,buildSender(user.nickname,decodeOrNull(user.fullPathIcon)),user.nickname,iconChat,silent);
    }

    /**
     * Уведомление о сообщении канала (от имени чата)
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param iconChat Путь к иконке чата
     * @param silent true - без звука и вибрации
     * @return void
     */
    public static synchronized void showChatNotification(Context context, HCMessage msg, String text, HCChat chat, String iconChat, boolean silent) {
        showMessage(context,msg,text,chat,buildSender(chat.name,decodeOrNull(iconChat)),chat.name,iconChat,silent);
    }

    /**
     * Уведомление о сообщении (своё на каждое сообщение, id=msgId) и сводка чата (id=chatId).
     * Если уведомление этого сообщения уже показано (сообщение изменено), оно заменяется, а счётчик чата не растёт
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param sender Отправитель
     * @param title Заголовок уведомления
     * @param iconChat Путь к иконке чата
     * @param silent true - без звука и вибрации
     * @return void
     */
    private static void showMessage(Context context,HCMessage msg,String text,HCChat chat,Person sender,String title,String iconChat,boolean silent) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        createChannel(context,manager);

        int messageCount=unreadMessages.getOrDefault(msg.chatId,0);
        if(findMessageGroup(manager,msg.msgId)==null)messageCount++;
        unreadMessages.put(msg.chatId, messageCount);

        Intent intent = new Intent(context, ChatActivity.class);
        intent.putExtra("uid", msg.chatId);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context, (int) msg.chatId, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String message=text;
        if(msg.type==2) {
            message="Новый участник";
        } else if(msg.type==3) {
            message="Покинул чат";
        }

        NotificationCompat.MessagingStyle messagingStyle=new NotificationCompat.MessagingStyle(sender)
                .setConversationTitle(title)
                .addMessage(message, msg.time, sender);

        NotificationCompat.Builder chatNotification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.zero)
                .setStyle(messagingStyle)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setNumber(messageCount)
                .setGroup(GROUP_KEY_CHAT+msg.chatId)
                .setSilent(silent)
                .setAutoCancel(true);
        asMessage(chatNotification);

        Bitmap bitmapChat=decodeOrNull(iconChat);

        NotificationCompat.Builder groupSummary = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(bitmapChat==null?IconCompat.createWithResource(context,R.drawable.zero):IconCompat.createWithBitmap(bitmapChat))
                .setLargeIcon(bitmapChat)
                .setContentTitle(chat.name)
                .setStyle(new NotificationCompat.InboxStyle()
                        .setSummaryText(chat.name+" (" + messageCount+")"))
                .setGroup(GROUP_KEY_CHAT + msg.chatId)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setSilent(silent)
                .setAutoCancel(true);

        manager.notify((int)msg.msgId,chatNotification.build());
        manager.notify((int)msg.chatId,groupSummary.build());
    }

    /**
     * Убирает уведомления чата и сбрасывает счётчик (при открытии или удалении чата)
     *
     * @param context Контекст приложения
     * @param chatId UID чата
     * @return void
     */
    public static synchronized void clearChatNotifications(Context context, long chatId) {
        unreadMessages.remove(chatId);
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        manager.cancel((int) chatId);
        manager.cancel(TAG_NEW_CHAT,(int)chatId);
    }

    /**
     * Показано ли сейчас уведомление сообщения
     *
     * @param context Контекст приложения
     * @param msgId UID сообщения
     * @return true - уведомление в шторке
     */
    public static synchronized boolean isMessageShown(Context context,long msgId) {
        return findMessageGroup((NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE),msgId)!=null;
    }

    /**
     * Сообщение удалено: убирает его уведомление. Если в чате уведомлений больше нет, убирает и сводку.
     * Число в тексте сводки не пересчитывается (для этого нужны имя и иконка чата), исправится со следующим сообщением
     *
     * @param context Контекст приложения
     * @param msgId UID сообщения
     * @return void
     */
    public static synchronized void removeMessageNotification(Context context,long msgId) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        String group=findMessageGroup(manager,msgId);
        if(group==null)return;
        manager.cancel((int)msgId);
        long chatId=Long.parseLong(group.substring(GROUP_KEY_CHAT.length()));
        int left=0;
        for(StatusBarNotification sbn:manager.getActiveNotifications()) {
            if(sbn.getId()!=(int)msgId&&group.equals(sbn.getNotification().getGroup())&&!isSummary(sbn))left++;
        }
        if(left==0) {
            clearChatNotifications(context,chatId);
        } else {
            unreadMessages.put(chatId,left);
        }
    }

    /**
     * Группа показанного уведомления сообщения. Ищется по шторке, а не по памяти: процесс мог перезапуститься после уведомления
     *
     * @param manager Менеджер уведомлений
     * @param msgId UID сообщения
     * @return GROUP_KEY_CHAT+chatId или null, если уведомления нет
     */
    private static String findMessageGroup(NotificationManager manager,long msgId) {
        for(StatusBarNotification sbn:manager.getActiveNotifications()) {
            String group=sbn.getNotification().getGroup();
            // Сводка чата (id=chatId) и «новый чат» (с тегом) могут совпасть по id с сообщением
            if(sbn.getTag()==null&&sbn.getId()==(int)msgId&&group!=null&&group.startsWith(GROUP_KEY_CHAT)&&!isSummary(sbn))return group;
        }
        return null;
    }

    private static boolean isSummary(StatusBarNotification sbn) {
        return (sbn.getNotification().flags&Notification.FLAG_GROUP_SUMMARY)!=0;
    }
}