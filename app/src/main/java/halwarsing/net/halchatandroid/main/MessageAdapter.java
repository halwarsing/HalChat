package halwarsing.net.halchatandroid.main;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.text.Spannable;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.text.HtmlCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.flexbox.FlexboxLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.MessageReaction;
import halwarsing.net.halchatandroid.type.Pixel;
import halwarsing.net.halchatandroid.views.RecordedAudioView;
import halwarsing.net.halchatandroid.views.WaveformView;

//Адаптер сообщения в чате
public class MessageAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface PluginContentRenderer {
        View create(String html);
    }

    protected List<HCMessage> messageList;
    private Context context;
    private HalChat hc;
    private String password;
    private ChatActivity chatActivity;
    private boolean active=true;
    protected final MessageAttachments attachments;

    private static final int TYPE_SENT=1;
    private static final int TYPE_RECEIVED=2;
    private static final int TYPE_START_CHAT = 3;
    private static final int TYPE_JOIN=4;
    private static final int TYPE_EXIT=5;
    private static final String TAG="HCMA";
    private static final String PAYLOAD_REACTIONS="reactions";
    private static final String PAYLOAD_POLL="poll";
    private static final String PAYLOAD_READ="read";
    private static final String PAYLOAD_SERIES="series";
    private static final String PAYLOAD_VIEWS="views";
    private static final String PAYLOAD_COMMENTS="comments";
    private static final int VIEWS_TOUCH_DP=48; //Зона нажатия на число просмотров, пузырь не растёт

    //Series: подряд сообщения одного автора, 300 - 5 минут между соседними
    private static final long SERIES_GAP=300;
    private static final int[] NICK_COLORS={R.color.halNick0,R.color.halNick1,R.color.halNick2,R.color.halNick3,
            R.color.halNick4,R.color.halNick5,R.color.halNick6,R.color.halNick7};

    //Sort system
    private final Set<Long> seenIds = new HashSet<>();
    private final Set<Long> pendingReactionLoads=ConcurrentHashMap.newKeySet();
    private final Map<Long,List<String>> pluginContents=new ConcurrentHashMap<>();
    private PluginContentRenderer pluginContentRenderer;

    private static final Comparator<HCMessage> BY_UID=(first,second)->{
        boolean firstPending=isPendingMessage(first);
        boolean secondPending=isPendingMessage(second);
        if(firstPending!=secondPending)return firstPending?1:-1;
        if(firstPending) {
            int timeOrder=Long.compare(first.time,second.time);
            if(timeOrder!=0)return timeOrder;
            // Temporary ids decrease as messages are created: -1, -2, -3...
            return Long.compare(second.msgId,first.msgId);
        }
        return Long.compare(first.getMsgUID(),second.getMsgUID());
    };

    private final HCMessage startMessage;
    //Полоска «Непрочитанные сообщения» над этим сообщением, -1 - нет
    private long unreadDividerMsgId=-1;

    public MessageAdapter(List<HCMessage> messageList,ChatActivity chatActivity,HalChat hc,String password) {
        this.messageList = MessageHistory.sortedUnique(messageList);
        this.context=chatActivity;
        this.chatActivity=chatActivity;
        this.hc=hc;
        this.password=password;
        this.attachments=new MessageAttachments(chatActivity,hc);
        //Маркер «начало чата», не сообщение: chatId, commentMsg и fromSpace - 0
        this.startMessage=new HCMessage(0,0,0,0,chatActivity.chat.created,0,0,0,"",null,null,null,null,null,false,false,true,-1,
                true,false,null,0,0,false,-1,0);
        this.messageList.add(startMessage);
        this.messageList.sort(BY_UID);
        rebuildSeenIds();
        setHasStableIds(true);
    }

    public void addMessageLoaded(HCMessage msg) {
        long uid=msg.getMsgUID();

        if(!seenIds.add(uid)) {
            return;
        }

        int pos = Collections.binarySearch(messageList, msg, BY_UID);
        if (pos < 0) pos = -pos - 1;

        messageList.add(pos, msg);
        notifyItemInserted(pos);
        notifySeries(pos-1);
        notifySeries(pos+1);
    }

    public void addMessagesBatch(List<HCMessage> messages) {
        for(HCMessage message : MessageHistory.sortedUnique(messages)) {
            addMessageLoaded(message);
        }
    }

    HCMessage getOldestMessage() {
        return MessageHistory.oldestRealMessage(messageList);
    }

    HCMessage getNewestMessage() {
        return MessageHistory.newestRealMessage(messageList);
    }

    @Override
    public int getItemViewType(int position) {
        /*if (messageList.get(position).decryptedMessage.equals("[DATE]")) {
            return TYPE_DATE;
        }*/
        HCMessage msg=messageList.get(position);
        if(msg.type==2) {
            return TYPE_JOIN;
        } else if(msg.type==3) {
            return TYPE_EXIT;
        } else if(msg.type==-1) {
            return TYPE_START_CHAT;
        }
        return msg.isFrom&&!msg.getPlugins().has("LocalBotMsg")?TYPE_SENT:TYPE_RECEIVED;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_SENT) {
            View view = LayoutInflater.from(context).inflate(R.layout.message_item_sent, parent, false);
            return new SentMessageViewHolder(view, this);
        } else if (viewType == TYPE_RECEIVED) {
            View view = LayoutInflater.from(context).inflate(R.layout.message_item_received, parent, false);
            return new ReceivedMessageViewHolder(view, this);
        } else if (viewType == TYPE_START_CHAT) {
            View view = LayoutInflater.from(context).inflate(R.layout.start_chat_item, parent, false);
            return new StartChatViewHolder(view);
        } else if(viewType==TYPE_JOIN) {
            View view=LayoutInflater.from(context).inflate(R.layout.join_chat_item, parent, false);
            return new JoinChatViewHolder(view);
        } else if(viewType==TYPE_EXIT) {
            View view=LayoutInflater.from(context).inflate(R.layout.exit_chat_item, parent, false);
            return new ExitChatViewHolder(view);
        }
        throw new IllegalArgumentException("Unknown view type: " + viewType);
    }

    private int pxToDP(int px) {
        return (int)(px / context.getResources().getDisplayMetrics().density);
    }

    /**
     * Очищает список сообщений и заменяет на новые предзагруженные.
     *
     * @param messages список сообщений
     * @returns void
     */
    protected void clearMessages(List<HCMessage> messages) {
        ArrayList<HCMessage> replacement=MessageHistory.sortedUnique(messages);
        for(HCMessage currentMessage:messageList) {
            if(isPendingMessage(currentMessage))replacement.add(currentMessage);
        }
        replacement.add(startMessage);
        replacement.sort(BY_UID);
        this.messageList=replacement;
        rebuildSeenIds();
        notifyDataSetChanged();
    }

    private void rebuildSeenIds() {
        seenIds.clear();
        for (HCMessage message : messageList) {
            seenIds.add(message.getMsgUID());
        }
    }

    @Override
    public long getItemId(int position) {
        return messageList.get(position).getMsgUID();
    }

    @SuppressLint("SetTextI18n")
    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        HCMessage message = messageList.get(position);

        /*if(holder instanceof DateViewHolder) {
            DateViewHolder dateHolder=(DateViewHolder) holder;
            dateHolder.dateText.setText(convertDate(message.time*1000));
            return;
        }*/

        if(holder instanceof JoinChatViewHolder) {
            JoinChatViewHolder msgv=(JoinChatViewHolder) holder;
            msgv.boundMessageId=message.msgId;
            msgv.joinChatMsg.setText("Новый участник");

            boolean showDate;
            long msgDay = message.time / 86400;
            if (position == 0) {
                showDate = true;
            } else {
                long prevDay = messageList.get(position - 1).time / 86400;
                showDate = prevDay != msgDay;
            }

            if (showDate) {
                msgv.dateText.setText(convertDate(message.time*1000));
                msgv.dateBlock.setVisibility(View.VISIBLE);
            } else {
                msgv.dateBlock.setVisibility(View.GONE);
            }

            hc.hnUsers.getUserByUserId(message.fromId).thenAccept(fromUser-> {
                chatActivity.runOnUiThread(() -> {
                    if(fromUser!=null && msgv.boundMessageId==message.msgId) {
                        msgv.joinChatMsg.setText("Новый участник ~" + fromUser.nickname);
                    }
                });
            });
            return;
        } else if(holder instanceof ExitChatViewHolder) {
            ExitChatViewHolder msgv=(ExitChatViewHolder) holder;
            msgv.boundMessageId=message.msgId;
            msgv.exitChatMsg.setText("Ушёл участник");

            boolean showDate;
            long msgDay = message.time / 86400;
            if (position == 0) {
                showDate = true;
            } else {
                long prevDay = messageList.get(position - 1).time / 86400;
                showDate = prevDay != msgDay;
            }

            if (showDate) {
                msgv.dateText.setText(convertDate(message.time*1000));
                msgv.dateBlock.setVisibility(View.VISIBLE);
            } else {
                msgv.dateBlock.setVisibility(View.GONE);
            }

            hc.hnUsers.getUserByUserId(message.fromId).thenAccept(fromUser-> {
                chatActivity.runOnUiThread(() -> {
                    if(fromUser!=null && msgv.boundMessageId==message.msgId) {
                        msgv.exitChatMsg.setText("Ушёл участник ~" + fromUser.nickname);
                    }
                });
            });
            return;
        } else if(holder instanceof StartChatViewHolder) {
            StartChatViewHolder msgv=(StartChatViewHolder) holder;
            msgv.dateText.setText(convertDate(message.time*1000));
            msgv.dateBlock.setVisibility(View.VISIBLE);
            msgv.createdChat.setVisibility(View.VISIBLE);

            return;
        }

        MessageViewHolder msgv=(MessageViewHolder) holder;
        msgv.boundMessageId=message.msgId;
        long bindingVersion=++msgv.bindingVersion;
        msgv.avatar.setImageResource(R.drawable.ic_add_people);
        bindReadStatus(msgv,message);
        bindSeries(msgv,position);

        msgv.pollVariantsDiv.setVisibility(View.GONE);

        msgv.pixelDiv.setVisibility(View.GONE);

        msgv.messageText.setVisibility(View.VISIBLE);
        if(msgv.unreadDivider!=null)msgv.unreadDivider.setVisibility(message.msgId==unreadDividerMsgId?View.VISIBLE:View.GONE);

        boolean showDate;
        long msgDay = message.time / 86400;
        if (position == 0) {
            showDate = true;
        } else {
            long prevDay = messageList.get(position - 1).time / 86400;
            showDate = prevDay != msgDay;
        }

        if (showDate) {
            msgv.dateText.setText(convertDate(message.time*1000));
            msgv.dateBlock.setVisibility(View.VISIBLE);
        } else {
            msgv.dateBlock.setVisibility(View.GONE);
        }

        //Polls
        bindPoll(msgv,message);

        //Не ждут автора: без него (нет сети, ошибка) пост оставался без кнопки комментариев и реакций
        bindReactions(msgv,message,bindingVersion);
        bindComments(msgv,message);

        hc.hnUsers.getUserByUserId(message.fromId).handle((fromUser,error)->{
            if(error!=null) {
                Log.e(TAG, "Unable to bind message author", error);
            }
            return fromUser;
        }).thenAccept(fromUser->
                chatActivity.runOnUiThread(() -> {
            if (!isCurrentBinding(msgv,message,bindingVersion)) {
                return;
            }

            JSONObject localBot=message.getPlugins().optJSONObject("LocalBotMsg");
            String authorName=chatActivity.chat.chatType==2
                    ? chatActivity.chat.name
                    : fromUser==null ? String.valueOf(message.fromId) : fromUser.nickname;
            if(localBot!=null)authorName=localBot.optString("nickname",authorName);
            msgv.nickname.setText(authorName);
            Spannable msgText=HalChatFunctionsLib.replaceEmojis(context,msgv.messageText,hc,message.decryptedMessage);
            //#адрес пространства - ссылка. Остальное движение ставит autoLink (message_item), его не трогаем
            boolean hasLinks=chatActivity.linkSpaces(msgText);
            msgv.messageText.setText(msgText,TextView.BufferType.SPANNABLE);
            if(hasLinks)msgv.messageText.setMovementMethod(LinkMovementMethod.getInstance());
            msgv.messageTime.setText(HalChatGroupChatsMessages.convertTime(message.time));
            msgv.attachments.removeAllViews();
            msgv.answerMsgDiv.removeAllViews();
            msgv.recordMicDiv.removeAllViews();
            msgv.recordMicDiv.setVisibility(View.GONE);
            if(!message.hasReactionData
                    && message.msgId>=0
                    && pendingReactionLoads.add(message.msgId)) {
                hc.chatGroupChats.updateMessage(message.chatId,message.msgId)
                        .whenComplete((updated,error)->
                                pendingReactionLoads.remove(message.msgId)
                        );
            }
        /*ViewGroup.LayoutParams params = msgv.messageLL.getLayoutParams();
        params.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        msgv.messageLL.setLayoutParams(params);*/

            String avatarId=localBot!=null&&localBot.has("icon")
                    ? localBot.optString("icon")
                    : chatActivity.chat.chatType==2
                    ? chatActivity.chat.icon
                    : fromUser==null ? null : fromUser.icon;
            if(avatarId!=null) {
                hc.hd.getFileForView(avatarId).thenAccept(fileIcon->{
                    chatActivity.runOnUiThread(() -> {
                        if(isCurrentBinding(msgv,message,bindingVersion)) {
                            Glide.with(msgv.itemView)
                                    .load(fileIcon)
                                    .override(150, 150)
                                    .placeholder(R.drawable.ic_add_people)
                                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                                    .skipMemoryCache(false)
                                    .into(msgv.avatar);
                        }
                    });
                }).exceptionally(error -> {
                    Log.e(TAG,"Unable to load message avatar "+avatarId,error);
                    return null;
                });
            }



            msgv.messageLL.setOnLongClickListener(v -> {
                chatActivity.showMessageContextMenu(message,v);
                return true;
            });


            if(message.answerMsg!=-1) {
                View answerMsg=LayoutInflater.from(context).inflate(R.layout.answer_msg,msgv.answerMsgDiv,false);
                TextView answerNickname=answerMsg.findViewById(R.id.answerNickname);
                TextView answerText=answerMsg.findViewById(R.id.answerText);

                final long answerMsgId=message.answerMsg;
                final HCMessage[] answerHCM = {hc.chatGroupChats.getMessageById(message.chatId, message.answerMsg)};
                if(answerHCM[0] ==null) {
                    //RETRY
                } else {
                    hc.hnUsers.getUserByUserId(answerHCM[0].fromId).thenAccept(answerUser->{
                        if(answerUser==null) {
                            return;
                        }
                        HCMessage decryptedAnswer=hc.chatGroupChats.decryptMessage(
                                answerHCM[0],
                                hc.chatGroupChats.getPasswordChat(answerHCM[0].chatId)
                        );
                        chatActivity.runOnUiThread(() -> {
                            if(!isCurrentBinding(msgv,message,bindingVersion)) {
                                return;
                            }
                            answerNickname.setText(answerUser.nickname);
                            answerText.setText(
                                    HalChatFunctionsLib.replaceEmojis(
                                            context,
                                            answerText,
                                            hc,
                                            decryptedAnswer.decryptedMessage
                                    ),
                                    TextView.BufferType.SPANNABLE
                            );
                            answerMsg.setOnClickListener(v -> {
                                //Move to msg
                                chatActivity.goToMessage(answerMsgId);
                            });
                            msgv.answerMsgDiv.addView(answerMsg);
                        });
                    });
                }
            }

            if(!message.recordMic.equals("-1")) {
                RecordedAudioView recordMicDiv = (RecordedAudioView) LayoutInflater.from(context).inflate(R.layout.recorded_audio_item,msgv.recordMicDiv,false);
                WaveformView waveformView = recordMicDiv.findViewById(R.id.waves);

                TextView textViewTimespanAudio=recordMicDiv.findViewById(R.id.textViewTimespanAudio);
                ImageButton imageButton=recordMicDiv.findViewById(R.id.playPauseBtn);

                hc.hd.getFileForView(message.recordMic).thenAccept(file->{
                    String filePathAudio=file.getAbsolutePath();
                    chatActivity.runOnUiThread(() -> {
                        if(!isCurrentBinding(msgv,message,bindingVersion)) {
                            return;
                        }
                        recordMicDiv.init(textViewTimespanAudio,waveformView,imageButton);
                        msgv.recordMicDiv.addView(recordMicDiv);
                        msgv.recordMicDiv.setVisibility(View.VISIBLE);

                        // Ширина волны известна только после разметки: сразу после addView она 0, и столбиков не было
                        waveformView.post(()->{
                            int samplesCount=(waveformView.getWidth() - WaveformView.SPACE_BETWEEN) / (WaveformView.RECT_WIDTH + WaveformView.SPACE_BETWEEN);

                            TaskExecutorManager.getInstance().submitAudio("recordMic:"+message.recordMic,()->{
                                recordMicDiv.setAudio(chatActivity,filePathAudio);
                                int[] waveform=waveformView.generateWaveformFromAudioFile(filePathAudio, samplesCount);
                                chatActivity.runOnUiThread(() -> {
                                    if(isCurrentBinding(msgv,message,bindingVersion)) {
                                        waveformView.setWaveformData(waveform);
                                    }
                                });
                                return null;
                            });
                        });
                    });
                }).exceptionally(error -> {
                    Log.e(TAG,"Unable to load recorded message "+message.recordMic,error);
                    return null;
                });
            }

            if(message.attachments.length()>0) {
                attachments.bind(msgv.attachments,message,()->isCurrentBinding(msgv,message,bindingVersion));
            }

            Pixel pixel=message.pixelId>0?hc.EPSystem.getPixelById(message.pixelId):null;
            if(pixel!=null) {
                msgv.messageText.setVisibility(View.GONE);

                hc.hd.getFileForView(pixel.image).thenAccept(file->{
                    chatActivity.runOnUiThread(() -> {
                        if(isCurrentBinding(msgv,message,bindingVersion)) {
                            msgv.pixelDiv.setVisibility(View.VISIBLE);
                            Glide.with(msgv.itemView)
                                    .asDrawable()
                                    .load(file)
                                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                                    .skipMemoryCache(false)
                                    .placeholder(R.drawable.image)
                                    .error(R.drawable.image)
                                    .into(msgv.pixelDiv);
                        }
                    });

                });
            }
        }));

    }

    private void bindPoll(MessageViewHolder holder,HCMessage message) {
        holder.pollVariantsDiv.setVisibility(View.GONE);
        if(message.type!=4)return;

        List<String> variants=message.getPollVariants();
        if(variants==null)return;

        if(message.msgId>=0&&!message.hasPollResult) {
            message.selectedPollVariant=hc.chatGroupChats.getSelectedPollVariant(message.chatId,message.msgId);
            message.hasPollResult=true;
        }
        for(int i=0;i<12;i++) {
            View pollVariant=holder.pollVariantsDiv.getChildAt(i);
            if(pollVariant!=null) {
                pollVariant.setVisibility(View.GONE);
                pollVariant.setBackgroundResource(R.drawable.poll_variant);
            }
        }

        int count=Math.min(variants.size(),12);
        for(int i=0;i<count;i++) {
            LinearLayout pollVarLL=(LinearLayout)holder.pollVariantsDiv.getChildAt(i);
            TextView pollText=(TextView)pollVarLL.getChildAt(0);
            TextView pollCount=(TextView)pollVarLL.getChildAt(1);

            pollText.setText(variants.get(i));
            pollCount.setText(String.valueOf(hc.chatGroupChats.getVotesPollVariant(message.chatId,message.msgId,i)));
            pollVarLL.setBackgroundResource(
                    message.selectedPollVariant==i
                            ? R.drawable.poll_variant_selected
                            : R.drawable.poll_variant
            );
            pollVarLL.setVisibility(View.VISIBLE);
        }
        holder.pollVariantsDiv.setVisibility(View.VISIBLE);
    }

    /**
     * Кнопка «N Комментариев» под постом канала, у остальных сообщений пусто
     *
     * @param holder Сообщение
     * @param message Данные
     * @return void
     */
    private void bindComments(MessageViewHolder holder,HCMessage message) {
        holder.commentsDiv.removeAllViews();
        if(message.type!=1)return;
        TextView commentsText=new TextView(context);
        commentsText.setText(context.getString(R.string.count_comments,hc.chatGroupChats.loadCountComments(message.chatId,message.msgId)));
        holder.commentsDiv.addView(commentsText);
    }

    private void bindReactions(MessageViewHolder holder,HCMessage message,long bindingVersion) {
        holder.messageReactionsDiv.removeAllViews();
        holder.messageReactionsDiv.setVisibility(View.GONE);
        if(message.reactions==null || message.reactions.isEmpty()) {
            return;
        }

        for(MessageReaction reaction : message.reactions) {
            View reactionView=LayoutInflater.from(context).inflate(
                    R.layout.message_reaction_item,
                    holder.messageReactionsDiv,
                    false
            );
            ImageView reactionEmoji=reactionView.findViewById(R.id.reaction_emoji);
            TextView reactionCount=reactionView.findViewById(R.id.reaction_count);
            reactionCount.setText(String.valueOf(reaction.count));
            reactionEmoji.setImageResource(R.drawable.ic_robot);

            if(message.selectedReaction==reaction.emojiId) {
                reactionView.setBackgroundResource(R.drawable.message_reaction_background_selected);
            } else {
                reactionView.setBackgroundResource(R.drawable.message_reaction_background);
            }

            reactionView.setOnClickListener(view->
                    chatActivity.setMessageReaction(message,reaction.emojiId)
            );
            holder.messageReactionsDiv.addView(reactionView);

            hc.EPSystem.getEmojiByIdAsync(reaction.emojiId).thenAccept(emoji->{
                if(emoji==null) {
                    return;
                }
                hc.hd.getFileForView(emoji.image).thenAccept(file->
                    chatActivity.runOnUiThread(()->{
                        if(isCurrentBinding(holder,message,bindingVersion)) {
                            Glide.with(holder.itemView)
                                    .load(file)
                                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                                    .skipMemoryCache(false)
                                    .placeholder(R.drawable.ic_robot)
                                    .into(reactionEmoji);
                        }
                    })
                );
            });
        }
        holder.messageReactionsDiv.setVisibility(View.VISIBLE);
    }

    @Override
    public int getItemCount() {
        return messageList.size();
    }

    private String convertDate(long timestamp) {
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
        return sdf.format(new java.util.Date(timestamp));
    }

    static class MessageViewHolder extends RecyclerView.ViewHolder {
        long boundMessageId = Long.MIN_VALUE;
        long bindingVersion = 0;
        View unreadDot;
        //Только у чужих (message_item_received)
        View unreadDivider;
        //Строка времени и просмотры (глаз с числом)
        LinearLayout metaRow,viewsBox;
        TextView viewsCount;
        TextView pendingStatus;
        ImageView avatar;
        TextView messageText, messageTime,nickname;
        LinearLayout answerMsgDiv;
        FlexboxLayout attachments;
        LinearLayout commentsDiv;
        LinearLayout recordMicDiv;
        LinearLayout messageLL;
        LinearLayout dateBlock;
        LinearLayout pollVariantsDiv;
        FlexboxLayout messageReactionsDiv;
        TextView dateText;
        ImageView pixelDiv;

        public MessageViewHolder(@NonNull View itemView, MessageAdapter adapter) {
            super(itemView);
            messageText = itemView.findViewById(R.id.message_text);
            messageTime = itemView.findViewById(R.id.message_time);
            unreadDot=itemView.findViewById(R.id.message_unread_dot);
            unreadDivider=itemView.findViewById(R.id.unreadDivider);
            metaRow=itemView.findViewById(R.id.message_meta);
            viewsBox=itemView.findViewById(R.id.message_views);
            viewsCount=itemView.findViewById(R.id.message_views_count);
            //setOnClickListener включает clickable, нажимаемость ставит bindViews
            viewsBox.setOnClickListener(v->{
                int pos=getAdapterPosition();
                if(pos!=RecyclerView.NO_POSITION&&v.isClickable())adapter.chatActivity.openMessageViews(adapter.messageList.get(pos));
            });
            pendingStatus=itemView.findViewById(R.id.message_pending_status);
            answerMsgDiv=itemView.findViewById(R.id.answerMsgDiv);
            attachments=itemView.findViewById(R.id.attachments);
            nickname=itemView.findViewById(R.id.nicknameMsg);
            avatar=itemView.findViewById(R.id.icon);
            commentsDiv=itemView.findViewById(R.id.countCommentsDiv);
            recordMicDiv=itemView.findViewById(R.id.recordMicDiv);
            messageLL=itemView.findViewById(R.id.messageLL);
            dateBlock=itemView.findViewById(R.id.dateBlock);
            dateText=itemView.findViewById(R.id.dateText);
            pixelDiv=itemView.findViewById(R.id.pixelDiv);
            pollVariantsDiv=itemView.findViewById(R.id.pollVariantsDiv);
            messageReactionsDiv=itemView.findViewById(R.id.messageReactionsDiv);

            commentsDiv.setOnClickListener(v -> {
                //Open comments
                int pos = getAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    HCMessage msg = adapter.messageList.get(pos);
                    adapter.chatActivity.openComments(msg.msgId);
                }
            });

            for (int i=0;i<12;i++) {
                View pollVarLL = pollVariantsDiv.getChildAt(i);
                if (pollVarLL != null) {
                    pollVarLL.setTag(i);
                    pollVarLL.setOnClickListener(v -> {
                        int pos = getAdapterPosition();
                        if (pos != RecyclerView.NO_POSITION) {
                            HCMessage message = adapter.messageList.get(pos);
                            int variantIndex=(int)v.getTag();
                            long oldVariant=message.selectedPollVariant;
                            message.selectedPollVariant=oldVariant==variantIndex?-1:variantIndex;
                            message.hasPollResult=true;
                            adapter.notifyItemChanged(pos,PAYLOAD_POLL);
                            adapter.hc.chatGroupChats.votePollVariant(message.chatId,message.msgId,variantIndex).whenComplete((b,error)->{
                                adapter.chatActivity.runOnUiThread(()->{
                                    int currentPosition=adapter.getPositionById(message.msgId);
                                    if(currentPosition==-1)return;
                                    HCMessage currentMessage=adapter.messageList.get(currentPosition);
                                    currentMessage.selectedPollVariant=error==null&&Boolean.TRUE.equals(b)
                                            ? adapter.hc.chatGroupChats.getSelectedPollVariant(message.chatId,message.msgId)
                                            : oldVariant;
                                    currentMessage.hasPollResult=true;
                                    adapter.notifyItemChanged(currentPosition,PAYLOAD_POLL);
                                });
                            });
                        }
                    });
                }
            }
        }
    }

    @Override
    public void onBindViewHolder(
            @NonNull RecyclerView.ViewHolder holder,
            int position,
            @NonNull List<Object> payloads
    ) {
        if(payloads.isEmpty()||!(holder instanceof MessageViewHolder)) {
            super.onBindViewHolder(holder,position,payloads);
            return;
        }
        //За один кадр может прийти несколько: getMessages меняет и просмотры, и реакции, и комментарии
        HCMessage message=messageList.get(position);
        MessageViewHolder msgv=(MessageViewHolder)holder;
        msgv.boundMessageId=message.msgId;
        if(payloads.contains(PAYLOAD_REACTIONS))bindReactions(msgv,message,msgv.bindingVersion);
        if(payloads.contains(PAYLOAD_COMMENTS))bindComments(msgv,message);
        if(payloads.contains(PAYLOAD_POLL))bindPoll(msgv,message);
        if(payloads.contains(PAYLOAD_READ)||payloads.contains(PAYLOAD_VIEWS))bindReadStatus(msgv,message);
        if(payloads.contains(PAYLOAD_SERIES))bindSeries(msgv,position);
    }


    static class SentMessageViewHolder extends MessageViewHolder {

        public SentMessageViewHolder(@NonNull View itemView, MessageAdapter adapter) {
            super(itemView, adapter);
        }
    }

    static class ReceivedMessageViewHolder extends MessageViewHolder {
        public ReceivedMessageViewHolder(@NonNull View itemView, MessageAdapter adapter) {
            super(itemView, adapter);
            //Чужое справа: просмотры · время у правого края (блок просмотров в XML ltr)
            metaRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)metaRow.getLayoutParams();
            lp.gravity=Gravity.END;
            metaRow.setLayoutParams(lp);
        }
    }

    static class JoinChatViewHolder extends RecyclerView.ViewHolder {
        long boundMessageId = Long.MIN_VALUE;
        TextView joinChatMsg;
        LinearLayout messageLL;
        LinearLayout dateBlock;
        TextView dateText;

        public JoinChatViewHolder(@NonNull View itemView) {
            super(itemView);
            joinChatMsg=itemView.findViewById(R.id.joinChatMsg);
            messageLL=itemView.findViewById(R.id.messageLL);
            dateBlock=itemView.findViewById(R.id.dateBlock);
            dateText=itemView.findViewById(R.id.dateText);
        }
    }

    static class ExitChatViewHolder extends RecyclerView.ViewHolder {
        long boundMessageId = Long.MIN_VALUE;
        TextView exitChatMsg;
        LinearLayout messageLL;
        LinearLayout dateBlock;
        TextView dateText;

        public ExitChatViewHolder(@NonNull View itemView) {
            super(itemView);
            exitChatMsg=itemView.findViewById(R.id.exitChatMsg);
            messageLL=itemView.findViewById(R.id.messageLL);
            dateBlock=itemView.findViewById(R.id.dateBlock);
            dateText=itemView.findViewById(R.id.dateText);
        }
    }

    static class StartChatViewHolder extends RecyclerView.ViewHolder {
        LinearLayout dateBlock;
        TextView dateText;
        LinearLayout createdChat;

        public StartChatViewHolder(@NonNull View itemView) {
            super(itemView);
            dateBlock=itemView.findViewById(R.id.dateBlock);
            dateText=itemView.findViewById(R.id.dateText);
            createdChat=itemView.findViewById(R.id.createdChat);
        }
    }

    //ACTION MESSAGE
    protected void deleteMessage(long msgId) {
        for(int i=0;i<messageList.size();i++) {
            long mid=messageList.get(i).msgId;
            if(msgId==mid) {
                removeMessageAt(i);
                return;
            }
        }
    }

    protected void editMessage(HCMessage newmsg) {
        long msgId=newmsg.msgId;
        for(int i=0;i<messageList.size();i++) {
            long mid=messageList.get(i).msgId;
            if(msgId==mid) {
                messageList.set(i,newmsg);
                notifyItemChanged(i);
                return;
            }
        }
    }

    protected HCMessage getMessageById(long msgId) {
        for(HCMessage message : messageList) {
            if(message.msgId==msgId)return message;
        }
        return null;
    }

    protected void updateMessageReactions(long msgId) {
        int position=getPositionById(msgId);
        if(position!=-1)notifyItemChanged(position,PAYLOAD_REACTIONS);
    }

    /**
     * Знак у времени. Своё: «…» - отправляется, кружок - никто не смотрел, глаз с числом - просмотры (виден один).
     * Чужое: глаз с числом при views>0
     *
     * @param holder Сообщение
     * @param message Данные
     * @return void
     */
    private void bindReadStatus(MessageViewHolder holder,HCMessage message) {
        holder.pendingStatus.setVisibility(message.isFrom && !message.isSended
                ? View.VISIBLE
                : View.GONE);
        //isReceived без просмотров - прочитано до появления views (старые сообщения), знака нет, как раньше
        holder.unreadDot.setVisibility(message.isFrom && message.isSended && !message.isReceived && message.views==0
                ? View.VISIBLE
                : View.GONE);
        bindViews(holder,message);
    }

    /**
     * Глаз с числом просмотров. Нажимается («Кто смотрел») только у своего и у админа, зона нажатия до 48dp без роста пузыря
     *
     * @param holder Сообщение
     * @param message Данные
     * @return void
     */
    private void bindViews(MessageViewHolder holder,HCMessage message) {
        boolean shown=message.views>0&&message.isSended;
        boolean canOpen=shown&&(message.isFrom||chatActivity.isChatAdmin());
        holder.viewsBox.setVisibility(shown?View.VISIBLE:View.GONE);
        holder.viewsBox.setClickable(canOpen);
        holder.viewsBox.setFocusable(canOpen);
        holder.messageLL.setTouchDelegate(null);
        ViewCompat.replaceAccessibilityAction(holder.viewsBox,AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                canOpen?context.getString(R.string.views_open):null,null);
        if(!shown)return;
        holder.viewsCount.setText(HalChatFunctionsLib.formatViews(message.views));
        holder.viewsBox.setContentDescription(context.getResources().getQuantityString(R.plurals.views_count,message.views,HalChatFunctionsLib.formatCount(message.views)));
        if(canOpen) {
            long msgId=message.msgId;
            holder.viewsBox.post(()->expandViewsTouch(holder,msgId));
        }
    }

    /**
     * TouchDelegate у пузыря: число просмотров нажимается в квадрате 48dp вокруг себя
     *
     * @param holder Сообщение
     * @param msgId Сообщение, для которого ставили (ViewHolder мог переиспользоваться)
     * @return void
     */
    private void expandViewsTouch(MessageViewHolder holder,long msgId) {
        if(holder.boundMessageId!=msgId||!holder.viewsBox.isClickable()||holder.viewsBox.getWidth()==0)return;
        Rect r=new Rect();
        holder.viewsBox.getDrawingRect(r);
        holder.messageLL.offsetDescendantRectToMyCoords(holder.viewsBox,r);
        int min=(int)(VIEWS_TOUCH_DP*context.getResources().getDisplayMetrics().density);
        r.inset(-Math.max(0,(min-r.width())/2),-Math.max(0,(min-r.height())/2));
        holder.messageLL.setTouchDelegate(new TouchDelegate(r,holder.viewsBox));
    }

    /**
     * Серии: фон пузыря с хвостиком и аватар только у последнего сообщения серии, ник только у первого
     *
     * @param holder Сообщение
     * @param position Позиция в списке
     * @return void
     */
    private void bindSeries(MessageViewHolder holder,int position) {
        boolean first=!isSameSeries(position-1,position);
        boolean last=!isSameSeries(position,position+1);
        boolean sent=getItemViewType(position)==TYPE_SENT;
        holder.messageLL.setBackgroundResource(sent
                ? (last?R.drawable.hal_bubble_out:R.drawable.hal_bubble_out_mid)
                : (last?R.drawable.hal_bubble_in:R.drawable.hal_bubble_in_mid));
        holder.avatar.setVisibility(last?View.VISIBLE:View.INVISIBLE);
        holder.nickname.setVisibility(first?View.VISIBLE:View.GONE);
        long fromId=messageList.get(position).fromId;
        holder.nickname.setTextColor(ContextCompat.getColor(context,NICK_COLORS[(int)(Math.abs(fromId)%NICK_COLORS.length)]));
    }

    /**
     * Одна ли серия у двух соседних сообщений: тот же автор и вид, один день, меньше SERIES_GAP между ними
     *
     * @param older Позиция более раннего сообщения
     * @param newer Позиция следующего за ним
     * @return true - одна серия
     */
    private boolean isSameSeries(int older,int newer) {
        if(older<0||newer>=messageList.size())return false;
        int type=getItemViewType(older);
        if((type!=TYPE_SENT&&type!=TYPE_RECEIVED)||type!=getItemViewType(newer))return false;
        HCMessage a=messageList.get(older),b=messageList.get(newer);
        return a.fromId==b.fromId&&Math.abs(b.time-a.time)<SERIES_GAP&&a.time/86400==b.time/86400;
    }

    private void notifySeries(int position) {
        if(position>=0&&position<messageList.size())notifyItemChanged(position,PAYLOAD_SERIES);
    }

    protected void addDeliveredMessage(HCMessage deliveredMessage) {
        int pendingPosition=findPendingMessage(deliveredMessage);
        if(pendingPosition!=-1)removeMessageAt(pendingPosition);
        addMessageLoaded(deliveredMessage);
    }

    protected void replacePendingMessage(long pendingMessageId,HCMessage deliveredMessage) {
        int pendingPosition=getPositionById(pendingMessageId);
        if(pendingPosition==-1)pendingPosition=findPendingMessage(deliveredMessage);
        if(pendingPosition!=-1)removeMessageAt(pendingPosition);
        addMessageLoaded(deliveredMessage);
    }

    private int findPendingMessage(HCMessage deliveredMessage) {
        if(deliveredMessage.encryptId==null || deliveredMessage.encryptId.length==0)return -1;
        for(int i=0;i<messageList.size();i++) {
            HCMessage candidate=messageList.get(i);
            if(isPendingMessage(candidate)
                    && candidate.chatId==deliveredMessage.chatId
                    && Arrays.equals(candidate.encryptId,deliveredMessage.encryptId)) {
                return i;
            }
        }
        return -1;
    }

    private void removeMessageAt(int position) {
        HCMessage removed=messageList.remove(position);
        seenIds.remove(removed.getMsgUID());
        notifyItemRemoved(position);
        notifySeries(position-1);
        notifySeries(position);
    }

    private static boolean isPendingMessage(HCMessage message) {
        return message.msgId<0 && message.isFrom && !message.isSended;
    }

    private boolean isCurrentBinding(MessageViewHolder holder,HCMessage message,long bindingVersion) {
        return active
                && !chatActivity.isFinishing()
                && !chatActivity.isDestroyed()
                && holder.boundMessageId==message.msgId
                && holder.bindingVersion==bindingVersion;
    }

    protected void release() {
        active=false;
        pendingReactionLoads.clear();
    }

    protected void readMessage(long msgId) {
        HCMessage message=getMessageById(msgId);
        if(message==null)return;
        message.isReceived=true;
        int position=getPositionById(msgId);
        if(position!=-1)notifyItemChanged(position,PAYLOAD_READ);
    }

    /**
     * Новые числа просмотров у сообщений в ленте (только растут)
     *
     * @param views msgId => число просмотров
     * @return void
     */
    protected void setMessagesViews(Map<Long,Integer> views) {
        for(int i=0;i<messageList.size();i++) {
            HCMessage message=messageList.get(i);
            Integer n=views.get(message.msgId);
            if(n==null||n<=message.views)continue;
            message.views=n;
            notifyItemChanged(i,PAYLOAD_VIEWS);
        }
    }

    /**
     * Перерисовать нажимаемость просмотров (права админа изменились)
     *
     * @return void
     */
    protected void refreshViews() {
        for(int i=0;i<messageList.size();i++)if(messageList.get(i).views>0)notifyItemChanged(i,PAYLOAD_VIEWS);
    }

    /**
     * Свежие реакции и число комментариев сообщений ленты из getMessages (в БД уже сохранены)
     *
     * @param messages Сообщения с сервера
     * @return void
     */
    protected void setMessagesReactions(List<HCMessage> messages) {
        for(HCMessage m:messages) {
            int i=getPositionById(m.msgId);
            if(i==-1)continue;
            if(m.type==1)notifyItemChanged(i,PAYLOAD_COMMENTS);
            HCMessage message=messageList.get(i);
            if(message.hasSameReactions(m))continue;
            message.setReactions(m.reactions,m.selectedReaction);
            notifyItemChanged(i,PAYLOAD_REACTIONS);
        }
    }

    /**
     * Перечитать из БД число комментариев под постами
     *
     * @return void
     */
    protected void refreshComments() {
        for(int i=0;i<messageList.size();i++)if(messageList.get(i).type==1)notifyItemChanged(i,PAYLOAD_COMMENTS);
    }

    /**
     * Ставит полоску «Непрочитанные сообщения» над сообщением (одна на ленту)
     *
     * @param msgId UID сообщения, -1 - убрать
     * @return void
     */
    protected void setUnreadDivider(long msgId) {
        long old=unreadDividerMsgId;
        unreadDividerMsgId=msgId;
        int oldPosition=old==-1?-1:getPositionById(old);
        if(oldPosition!=-1)notifyItemChanged(oldPosition);
        int position=msgId==-1?-1:getPositionById(msgId);
        if(position!=-1)notifyItemChanged(position);
    }

    /**
     * Перерисовка одного опроса по результатам из БД (действие 23)
     *
     * @param msgId UID опроса
     * @return void
     */
    protected void updatePollResult(long msgId) {
        int i=getPositionById(msgId);
        if(i==-1||messageList.get(i).type!=4)return;
        HCMessage message=messageList.get(i);
        message.selectedPollVariant=hc.chatGroupChats.getSelectedPollVariant(message.chatId,message.msgId);
        message.hasPollResult=true;
        notifyItemChanged(i,PAYLOAD_POLL);
    }

    protected void updatePollResults() {
        for(int i=0;i<messageList.size();i++) {
            HCMessage message=messageList.get(i);
            if(message.type!=4)continue;
            message.selectedPollVariant=hc.chatGroupChats.getSelectedPollVariant(message.chatId,message.msgId);
            message.hasPollResult=true;
            notifyItemChanged(i,PAYLOAD_POLL);
        }
    }

    public int getPositionById(long msgId) {
        for (int i = 0; i < messageList.size(); i++) {
            if (messageList.get(i).msgId==msgId) {
                return i;
            }
        }
        return -1;
    }
}
