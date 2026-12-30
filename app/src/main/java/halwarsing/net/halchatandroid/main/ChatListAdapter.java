package halwarsing.net.halchatandroid.main;

import static halwarsing.net.halchatandroid.main.HalChatFunctionsLib.getTimeFromSeconds;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;

/* filter - чипы над списком
0 - все
1 - личные (без ИИ)
2 - группы и каналы
3 - ИИ
*/

//Список чатов в интерфейсе
public class ChatListAdapter extends RecyclerView.Adapter<ChatListAdapter.ChatListViewHolder> {
    protected static final int FILTER_ALL=0;
    protected static final int FILTER_DM=1;
    protected static final int FILTER_GROUPS=2;
    protected static final int FILTER_AI=3;
    private static final int TYPE_CHAT=0;
    private static final int TYPE_SUPPORT=1;
    private static final int TYPE_BANNER=2;
    private static final int TYPE_GREET=3;
    private static final Object PAYLOAD_ONLINE=new Object();

    private List<ChatInfoList> chatList;
    //Часть chatList, которая проходит фильтр
    private final List<ChatInfoList> shownList=new ArrayList<>();
    //Строка «Техподдержка» после всех чатов, пока такого чата нет
    private boolean hasSupportRow;
    //«Уведомления выключены» над чатами
    private boolean hasBanner=false;
    //Новогоднее поздравление выше всех (ключ из HalNewYear.getGreet), null - нет
    private String greet=null;
    private int filter;
    private MainActivity mainActivity;
    private HalChat hc;
    private static final String TAG = "CLA";
    //Круглый аватар - только у людей, у чатов скруглённый квадрат из разметки
    protected static final ShapeAppearanceModel ROUND_SHAPE=ShapeAppearanceModel.builder().setAllCornerSizes(new RelativeCornerSize(0.5f)).build();
    //chatId => непрочитанные в пространствах (HalChatSpaces.getUnreadTotals)
    private Map<Long,Integer> spacesUnread=new HashMap<>();

    public ChatListAdapter(List<ChatInfoList> chatList,int filter,MainActivity mainActivity, HalChat hc) {
        this.chatList=chatList;
        this.filter=filter;
        this.mainActivity=mainActivity;
        this.hc=hc;
        refresh();
    }

    /**
     * Меняет фильтр списка. Вызывать из UI-потока
     *
     * @param filter FILTER_*
     * @return void
     */
    protected void setFilter(int filter) {
        if(this.filter==filter)return;
        this.filter=filter;
        refresh();
    }

    /**
     * Сколько чатов всего, без учёта фильтра
     *
     * @return Количество
     */
    protected int getTotalCount() {
        return chatList.size();
    }

    private boolean isShown(ChatInfoList chat) {
        if(filter==FILTER_DM)return chat.isPrivate()&&!chat.isAI();
        if(filter==FILTER_GROUPS)return !chat.isPrivate();
        if(filter==FILTER_AI)return chat.isAI();
        return true;
    }

    /**
     * Сортирует чаты (новые сверху), применяет фильтр и обновляет список. Вызывать из UI-потока после любого изменения chatList
     *
     * @return void
     */
    @SuppressLint("NotifyDataSetChanged")
    private void refresh() {
        chatList.sort((c1,c2)->Long.compare(c1.getSecTime(),c2.getSecTime()));
        shownList.clear();
        for(ChatInfoList chat:chatList)if(isShown(chat))shownList.add(chat);
        //Сервер не отмечает чат поддержки, веб тоже узнаёт его по названию
        String support=mainActivity.getString(R.string.cl_support);
        hasSupportRow=filter==FILTER_ALL&&chatList.stream().noneMatch(chat->support.equals(chat.getName()));
        notifyDataSetChanged();
    }

    /**
     * Показывает или убирает плашку «Уведомления выключены» над чатами. Вызывать из UI-потока
     *
     * @param hasBanner Показать
     * @return void
     */
    @SuppressLint("NotifyDataSetChanged")
    protected void setBanner(boolean hasBanner) {
        if(this.hasBanner==hasBanner)return;
        this.hasBanner=hasBanner;
        notifyDataSetChanged();
    }

    /**
     * Показывает, меняет или убирает новогоднее поздравление над чатами. Вызывать из UI-потока
     *
     * @param greet Ключ из HalNewYear.getGreet, null - убрать
     * @return void
     */
    @SuppressLint("NotifyDataSetChanged")
    protected void setGreet(String greet) {
        if(Objects.equals(this.greet,greet))return;
        this.greet=greet;
        notifyDataSetChanged();
    }

    //Сколько строк над чатами: поздравление и плашка
    private int getHeaderCount() {
        return (greet!=null?1:0)+(hasBanner?1:0);
    }

    //Номер чата в shownList по месту в списке: над чатами могут быть поздравление и плашка
    private int chatIndex(int position) {
        return position-getHeaderCount();
    }

    @Override
    public int getItemViewType(int position) {
        if(greet!=null&&position==0)return TYPE_GREET;
        int index=chatIndex(position);
        return index<0?TYPE_BANNER:index<shownList.size()?TYPE_CHAT:TYPE_SUPPORT;
    }

    @NonNull
    @Override
    public ChatListViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout=viewType==TYPE_GREET?R.layout.hal_ny_greet:viewType==TYPE_BANNER?R.layout.hal_notify_banner:R.layout.item_chat;
        View view=LayoutInflater.from(parent.getContext()).inflate(layout,parent,false);
        return new ChatListViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ChatListViewHolder holder, int position) {
        if(getItemViewType(position)==TYPE_SUPPORT) {
            mainActivity.setupSupportRow(holder.itemView);
            return;
        }
        if(getItemViewType(position)==TYPE_BANNER) {
            mainActivity.setupNotifyBanner(holder.itemView);
            return;
        }
        if(getItemViewType(position)==TYPE_GREET) {
            mainActivity.setupGreet(holder.itemView,greet);
            return;
        }

        ChatInfoList chat=shownList.get(chatIndex(position));
        bindOnline(holder,chat);
        holder.chatName.setText(chat.getName());
        holder.iconChat.setImageResource(R.drawable.ic_add_people);
        HalChatGroupChats.HCEncryptedMessage lmsg=chat.getLastMessage();
        bindMyStatus(holder,lmsg.msg);
        holder.aiTag.setVisibility(chat.isAI()?View.VISIBLE:View.GONE);
        holder.unreadCount.setVisibility(chat.getUnread()>0?View.VISIBLE:View.GONE);
        holder.unreadCount.setText(formatCounter(chat.getUnread()));
        holder.unreadCount.setBackgroundResource(chat.isMuted()?R.drawable.hal_counter_mute:R.drawable.hal_counter);
        holder.muteIcon.setVisibility(chat.isMuted()?View.VISIBLE:View.GONE);
        //Метка пространств - только когда в основном чате непрочитанных нет
        Integer spaces=spacesUnread.get(chat.getUid());
        boolean showSpaces=chat.getUnread()==0&&spaces!=null&&spaces>0;
        holder.spacesUnread.setVisibility(showSpaces?View.VISIBLE:View.GONE);
        if(showSpaces) {
            int color=ContextCompat.getColor(mainActivity,chat.isMuted()?R.color.halMuted:R.color.halText);
            holder.spacesUnread.setText(formatCounter(spaces));
            holder.spacesUnread.setTextColor(color);
            holder.spacesUnread.setCompoundDrawableTintList(ColorStateList.valueOf(color));
            holder.spacesUnread.setBackgroundResource(chat.isMuted()?R.drawable.hal_counter_outline_mute:R.drawable.hal_counter_outline);
            holder.spacesUnread.setContentDescription(mainActivity.getString(R.string.spaces_unread,spaces));
        }

        if(lmsg.msg!=null&&lmsg.msg.type==2) {
            hc.hnUsers.getUserByUserId(lmsg.msg.fromId).thenAccept(fromUser-> {
                mainActivity.runOnUiThread(() -> {
                    if(fromUser!=null && isHolderBoundTo(holder,chat.getUid())) {
                        holder.lastMessage.setText("Присоединился ~"+fromUser.nickname);
                    }
                });
            });

        } else if(lmsg.msg!=null&&lmsg.msg.type==3) {
            hc.hnUsers.getUserByUserId(lmsg.msg.fromId).thenAccept(fromUser-> {
                mainActivity.runOnUiThread(() -> {
                    if(fromUser!=null && isHolderBoundTo(holder,chat.getUid())) {
                        holder.lastMessage.setText("Вышел ~"+fromUser.nickname);
                    }
                });
            });
        } else {
            String text=HalChatFunctionsLib.getMessagePreview(mainActivity,lmsg.msg,lmsg.getMessage(hc));
            if(lmsg.msg!=null&&lmsg.msg.isFrom)text=mainActivity.getString(R.string.hal_you_prefix,text);
            holder.lastMessage.setText(HalChatFunctionsLib.replaceEmojis(mainActivity.getApplicationContext(),holder.lastMessage,hc,text),TextView.BufferType.SPANNABLE);
        }

        holder.timeChat.setText(chat.getTime());

        hc.hd.getFileForView(chat.getIcon()).thenAccept(fileIcon->{
            new Handler(Looper.getMainLooper()).post(() -> {
                if(isHolderBoundTo(holder,chat.getUid())&&HalChatFunctionsLib.isAliveContext(mainActivity)) {
                    Glide.with(mainActivity)
                            .load(fileIcon)
                            .override(150, 150)
                            .placeholder(R.drawable.ic_add_people)
                            .into(holder.iconChat);
                }
            });
        }).exceptionally(error -> {
            Log.e(TAG,"Unable to load chat icon "+chat.getIcon(),error);
            return null;
        });

        holder.itemView.setOnClickListener(v->{
            mainActivity.openChat(chat.getUid(),chat.getName());
        });
    }

    @Override
    public void onBindViewHolder(@NonNull ChatListViewHolder holder,int position,@NonNull List<Object> payloads) {
        if(payloads.isEmpty()) {
            onBindViewHolder(holder,position);
        } else if(getItemViewType(position)==TYPE_CHAT) {
            bindOnline(holder,shownList.get(chatIndex(position)));
        }
    }

    private void bindOnline(ChatListViewHolder holder,ChatInfoList chat) {
        boolean isOnline=chat.isPrivate()&&!chat.isAI()&&hc.chatGroupChats.isChatOnline(chat.getUid());
        holder.onlineDot.setVisibility(isOnline?View.VISIBLE:View.GONE);
    }

    /**
     * Обновляет только точки «в сети», остальное в строках не перерисовывается. Вызывать из UI-потока
     *
     * @return void
     */
    protected void updateOnline() {
        notifyItemRangeChanged(getHeaderCount(),shownList.size(),PAYLOAD_ONLINE);
    }

    /**
     * Строки без поздравления и плашки: чаты, прошедшие фильтр, и «Техподдержка»
     *
     * @return Количество
     */
    protected int getRowCount() {
        return shownList.size()+(hasSupportRow?1:0);
    }

    @Override
    public int getItemCount() {
        return getRowCount()+getHeaderCount();
    }

    /**
     * Непрочитанные в пространствах по чатам. Вызывать из UI-потока
     *
     * @param counts chatId => количество
     * @return void
     */
    @SuppressLint("NotifyDataSetChanged")
    protected void setSpacesUnread(Map<Long,Integer> counts) {
        if(counts.equals(spacesUnread))return;
        spacesUnread=counts;
        notifyDataSetChanged();
    }

    private boolean isHolderBoundTo(ChatListViewHolder holder,long chatId) {
        int position=holder.getAdapterPosition();
        int index=chatIndex(position);
        return position!=RecyclerView.NO_POSITION
                && index>=0
                && index<shownList.size()
                && shownList.get(index).getUid()==chatId;
    }

    /**
     * Статус моего последнего сообщения, как в чате: «…» - отправляется, кружок - не прочитано, ничего - прочитано
     *
     * @param holder Строка чата
     * @param msg Последнее сообщение (может быть null)
     * @return void
     */
    private void bindMyStatus(ChatListViewHolder holder,HCMessage msg) {
        boolean mine=msg!=null&&msg.isFrom&&msg.type!=2&&msg.type!=3;
        holder.status.setVisibility(mine&&!msg.isSended?View.VISIBLE:View.GONE);
        holder.unreadDot.setVisibility(mine&&msg.isSended&&!msg.isReceived?View.VISIBLE:View.GONE);
    }

    /**
     * Текст счётчика непрочитанных: больше 99 - «99+»
     *
     * @param count Количество
     * @return Текст для счётчика
     */
    protected static String formatCounter(int count) {
        return count>99?"99+":String.valueOf(count);
    }

    /**
     * Строка списка. Без пароля чата последнее сообщение не передаётся (null): вместо него текст «Введите пароль»
     *
     * @param chat Чат
     * @param lastMsg Последнее сообщение или null
     * @param time Сколько секунд назад
     * @return Строка для chatList
     */
    private ChatInfoList newChatInfo(HCChat chat,HCMessage lastMsg,int time) {
        String msg="Новый чат";
        if(!hc.chatGroupChats.hasPasswordChat(chat.chatUID)) {
            msg="Введите пароль";
            lastMsg=null;
        } else if(lastMsg!=null) {
            msg=lastMsg.decryptedMessage;
        }
        return new ChatInfoList(chat.chatUID,chat.name,new HalChatGroupChats.HCEncryptedMessage(msg,false,lastMsg),chat.icon,getTimeFromSeconds(time),time,
                chat.chatType,chat.isAI,hc.chatGroupChats.getUnreadCount(chat.chatUID),chat.notifyMode);
    }

    public static class ChatListViewHolder extends RecyclerView.ViewHolder {
        TextView chatName;
        TextView lastMessage;
        TextView timeChat;
        ShapeableImageView iconChat;
        TextView status;
        View unreadDot;
        TextView aiTag;
        TextView unreadCount;
        TextView spacesUnread;
        View muteIcon;
        View onlineDot;

        public ChatListViewHolder(@NonNull View itemView) {
            super(itemView);
            chatName=itemView.findViewById(R.id.chatName);
            lastMessage=itemView.findViewById(R.id.chatLastMsg);
            timeChat=itemView.findViewById(R.id.chatLastMsgTime);
            iconChat=itemView.findViewById(R.id.chatIcon);
            status=itemView.findViewById(R.id.chatStatus);
            unreadDot=itemView.findViewById(R.id.chatUnreadDot);
            aiTag=itemView.findViewById(R.id.chatAiTag);
            unreadCount=itemView.findViewById(R.id.chatUnreadCount);
            spacesUnread=itemView.findViewById(R.id.chatSpacesUnread);
            muteIcon=itemView.findViewById(R.id.chatMuteIcon);
            onlineDot=itemView.findViewById(R.id.chatOnlineDot);
        }

    }

    protected void addChat(ChatInfoList chatInfoList) {
        this.chatList.add(chatInfoList);
        refresh();
    }

    protected void addNewChat(HCChat chat, HCMessage lastMsg) {
        for (int i=0;i<chatList.size();i++) {
            ChatInfoList il=chatList.get(i);
            if(il.getUid()==chat.chatUID) {
                return;
            }
        }

        long time=lastMsg==null?chat.created:lastMsg.time;
        time=System.currentTimeMillis()-time*1000;
        time/=1000;

        chatList.add(newChatInfo(chat,lastMsg,(int)time));
        refresh();
    }

    protected void updateChat(HCChat chat,HCMessage lastMsg) {
        int z=-1;

        for (int i=0;i<chatList.size();i++) {
            ChatInfoList il=chatList.get(i);
            if(il.getUid()==chat.chatUID) {
                z=i;
                break;
            }
        }
        if(z==-1)return;
        long time=lastMsg==null?chat.created:lastMsg.time;
        time=System.currentTimeMillis()-time*1000;
        time/=1000;

        chatList.set(z,newChatInfo(chat,lastMsg,(int)time));
        refresh();
    }

    protected void deleteChat(HCChat chat) {
        for(int i=0;i<chatList.size();i++) {
            ChatInfoList chatInfoList=chatList.get(i);
            if(chatInfoList.getUid()==chat.chatUID) {
                chatList.remove(i);
                refresh();
                return;
            }
        }
    }

    protected void onNewMessage(HCChat chat,HCMessage message) {
        for(int i=0;i<chatList.size();i++) {
            ChatInfoList chatInfoList=chatList.get(i);
            if(chatInfoList.getUid()==chat.chatUID) {
                int time=Math.max((int)((System.currentTimeMillis()-message.time*1000)/1000),0);
                chatList.set(i,newChatInfo(chat,message,time));
                refresh();
                break;
            }
        }
    }
}
