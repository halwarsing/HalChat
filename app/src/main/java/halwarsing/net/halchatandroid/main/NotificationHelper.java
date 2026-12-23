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
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;

import java.util.HashMap;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HNNotification;
import halwarsing.net.halchatandroid.type.HNUser;

public class NotificationHelper {

    private static final String CHANNEL_ID = "halchat_messages";
    private static final String OLD_CHANNEL_ID = "halchat_channel";
    private static final String CHANNEL_NAME = "HalChat Уведомления";
    private static final String GROUP_KEY_CHAT = "halchat_group";
    //Тег уведомлений о новом чате: id=chatId не пересекается со сводкой сообщений чата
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
     * @param spaceTitle «Чат · Пространство» или null - основной чат
     * @param silent true - без звука и вибрации
     * @return void
     */
    public static synchronized void showNotification(Context context, HCMessage msg, String text, HCChat chat, HNUser user, String iconChat, String spaceTitle, boolean silent) {
        showMessage(context,msg,text,chat,buildSender(user.nickname,decodeOrNull(user.fullPathIcon)),spaceTitle==null?user.nickname:spaceTitle,iconChat,silent);
    }

    /**
     * Уведомление о сообщении канала (от имени чата)
     *
     * @param context Контекст приложения
     * @param msg Сообщение
     * @param text Текст для уведомления (эмодзи уже заменены)
     * @param chat Чат сообщения
     * @param iconChat Путь к иконке чата
     * @param spaceTitle «Чат · Пространство» или null - основной чат
     * @param silent true - без звука и вибрации
     * @return void
     */
    public static synchronized void showChatNotification(Context context, HCMessage msg, String text, HCChat chat, String iconChat, String spaceTitle, boolean silent) {
        showMessage(context,msg,text,chat,buildSender(chat.name,decodeOrNull(iconChat)),spaceTitle==null?chat.name:spaceTitle,iconChat,silent);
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
        //Сообщение пространства открывает пространство
        if(msg.fromSpace!=0)intent.putExtra("spaceUid",msg.fromSpace);
        //Код запроса по месту: у пространств чата разные extras, иначе FLAG_UPDATE_CURRENT перепишет соседнее уведомление
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context, (int)(msg.chatId*31+msg.fromSpace), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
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