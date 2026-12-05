package halwarsing.net.halchatandroid.main;

import static halwarsing.net.halchatandroid.main.HalChatFunctionsLib.getTimeFromSeconds;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;

//Список чатов в интерфейсе
public class ChatListAdapter extends RecyclerView.Adapter<ChatListAdapter.ChatListViewHolder> {
    private List<ChatInfoList> chatList;
    private MainActivity mainActivity;
    private HalChat hc;
    private static final String TAG = "CLA";
    protected static final ShapeAppearanceModel ROUND_SHAPE=ShapeAppearanceModel.builder().setAllCornerSizes(new RelativeCornerSize(0.5f)).build();

    public ChatListAdapter(List<ChatInfoList> chatList,MainActivity mainActivity, HalChat hc) {
        this.chatList=chatList;
        this.mainActivity=mainActivity;
        this.hc=hc;
        Collections.sort(chatList, (c1, c2) -> -Long.compare(c2.getSecTime(), c1.getSecTime()));
    }

    @NonNull
    @Override
    public ChatListViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view= LayoutInflater.from(parent.getContext()).inflate(R.layout.item_chat,parent,false);
        return new ChatListViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ChatListViewHolder holder, int position) {

        ChatInfoList chat=chatList.get(position);
        holder.chatName.setText(chat.getName());
        holder.iconChat.setImageResource(R.drawable.ic_add_people);
        holder.iconChat.setShapeAppearanceModel(chat.isPrivate()?ROUND_SHAPE:holder.chatShape);
        HalChatGroupChats.HCEncryptedMessage lmsg=chat.getLastMessage();
        bindMyStatus(holder,lmsg.msg);
        holder.aiTag.setVisibility(chat.isAI()?View.VISIBLE:View.GONE);
        holder.unreadCount.setVisibility(chat.getUnread()>0?View.VISIBLE:View.GONE);
        holder.unreadCount.setText(formatCounter(chat.getUnread()));
        holder.unreadCount.setBackgroundResource(chat.isMuted()?R.drawable.hal_counter_mute:R.drawable.hal_counter);
        holder.muteIcon.setVisibility(chat.isMuted()?View.VISIBLE:View.GONE);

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
            String text=lmsg.getMessage(hc);
            if(lmsg.msg!=null&&lmsg.msg.isFrom)text=mainActivity.getString(R.string.hal_you_prefix,text);
            holder.lastMessage.setText(HalChatFunctionsLib.replaceEmojis(mainActivity.getApplicationContext(),holder.lastMessage,hc,text),TextView.BufferType.SPANNABLE);
        }

        holder.timeChat.setText(chat.getTime());

        hc.hd.getFileById(chat.getIcon()).thenAccept(fileIcon->{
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
    public int getItemCount() {
        return chatList.size();
    }

    private boolean isHolderBoundTo(ChatListViewHolder holder,long chatId) {
        int position=holder.getAdapterPosition();
        return position!=RecyclerView.NO_POSITION
                && position<chatList.size()
                && chatList.get(position).getUid()==chatId;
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
        //Форма аватара группы из разметки, у личных чатов - круг
        ShapeAppearanceModel chatShape;
        TextView status;
        View unreadDot;
        TextView aiTag;
        TextView unreadCount;
        View muteIcon;

        public ChatListViewHolder(@NonNull View itemView) {
            super(itemView);
            chatName=itemView.findViewById(R.id.chatName);
            lastMessage=itemView.findViewById(R.id.chatLastMsg);
            timeChat=itemView.findViewById(R.id.chatLastMsgTime);
            iconChat=itemView.findViewById(R.id.chatIcon);
            chatShape=iconChat.getShapeAppearanceModel();
            status=itemView.findViewById(R.id.chatStatus);
            unreadDot=itemView.findViewById(R.id.chatUnreadDot);
            aiTag=itemView.findViewById(R.id.chatAiTag);
            unreadCount=itemView.findViewById(R.id.chatUnreadCount);
            muteIcon=itemView.findViewById(R.id.chatMuteIcon);
        }

    }

    protected void addChat(ChatInfoList chatInfoList) {
        this.chatList.add(chatInfoList);

        notifyItemInserted(this.chatList.size()-1);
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
        notifyItemInserted(chatList.size()-1);
        // Сортировка по времени (сначала самые новые)
        Collections.sort(chatList, new Comparator<ChatInfoList>() {
            @Override
            public int compare(ChatInfoList c1, ChatInfoList c2) {
                return -Long.compare(c2.getSecTime(), c1.getSecTime());
            }
        });

        notifyDataSetChanged(); // Полное обновление списка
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
        //notifyItemInserted(z);
        // Сортировка по времени (сначала самые новые)
        Collections.sort(chatList, new Comparator<ChatInfoList>() {
            @Override
            public int compare(ChatInfoList c1, ChatInfoList c2) {
                return -Long.compare(c2.getSecTime(), c1.getSecTime());
            }
        });

        mainActivity.runOnUiThread(()->{
            notifyDataSetChanged();
        });
    }

    protected void deleteChat(HCChat chat) {
        for(int i=0;i<chatList.size();i++) {
            ChatInfoList chatInfoList=chatList.get(i);
            if(chatInfoList.getUid()==chat.chatUID) {
                chatList.remove(i);
                notifyItemRemoved(i);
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

                notifyItemChanged(i);

                Collections.sort(chatList, new Comparator<ChatInfoList>() {
                    @Override
                    public int compare(ChatInfoList c1, ChatInfoList c2) {
                        return -Long.compare(c2.getSecTime(), c1.getSecTime());
                    }
                });

                notifyDataSetChanged(); // Полное обновление списка
                break;
            }
        }
    }
}
