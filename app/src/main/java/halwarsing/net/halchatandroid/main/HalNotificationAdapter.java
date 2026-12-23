package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HNNotification;

//Строки уведомлений HalNet в нижней панели и на экране «Уведомления»: HNNotification, Integer - подпись группы, MORE - подгрузка
class HalNotificationAdapter extends RecyclerView.Adapter<HalNotificationAdapter.Holder> {
    static final Object MORE=new Object();
    private static final int TYPE_ITEM=0;
    private static final int TYPE_LABEL=1;
    private static final int TYPE_MORE=2;

    private final Activity activity;
    private final HalChat hc;
    private final int maxLines;
    private final Runnable onAction;
    private List<Object> rows=new ArrayList<>();
    //Уведомление, к которому пришли из шторки: ненадолго подсвечено
    private long highlightUid=-1;

    /**
     * @param activity Экран
     * @param hc HalChat
     * @param maxLines Сколько строк текста показывать
     * @param onAction После нажатия на ссылку или кнопку, может быть null
     */
    HalNotificationAdapter(Activity activity,HalChat hc,int maxLines,Runnable onAction) {
        this.activity=activity;
        this.hc=hc;
        this.maxLines=maxLines;
        this.onAction=onAction;
    }

    void setRows(List<Object> rows) {
        this.rows=rows;
        notifyDataSetChanged();
    }

    void setHighlight(long uid) {
        highlightUid=uid;
        notifyDataSetChanged();
    }

    boolean isItem(int position) {
        return position>=0&&position<rows.size()&&rows.get(position) instanceof HNNotification;
    }

    boolean isUid(int position,long uid) {
        return isItem(position)&&((HNNotification)rows.get(position)).uid==uid;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int getItemViewType(int position) {
        Object row=rows.get(position);
        return row==MORE?TYPE_MORE:row instanceof Integer?TYPE_LABEL:TYPE_ITEM;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
        int layout=viewType==TYPE_ITEM?R.layout.item_hn_notification:viewType==TYPE_LABEL?R.layout.item_hn_notification_label:R.layout.item_hn_notification_more;
        return new Holder(LayoutInflater.from(activity).inflate(layout,parent,false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder,int position) {
        Object row=rows.get(position);
        if(row instanceof Integer)((TextView)holder.itemView).setText((Integer)row);
        else if(row instanceof HNNotification)holder.bind((HNNotification)row);
    }

    private void act(Runnable action) {
        action.run();
        if(onAction!=null)onAction.run();
    }

    class Holder extends RecyclerView.ViewHolder {
        private final ImageView icon,tile,badge;
        private final TextView text,time,done;
        private final ViewGroup buttons;
        private final View go,dot;

        Holder(@NonNull View v) {
            super(v);
            icon=v.findViewById(R.id.ntfIcon);
            tile=v.findViewById(R.id.ntfTile);
            badge=v.findViewById(R.id.ntfBadge);
            text=v.findViewById(R.id.ntfText);
            time=v.findViewById(R.id.ntfTime);
            done=v.findViewById(R.id.ntfDone);
            buttons=v.findViewById(R.id.ntfButtons);
            go=v.findViewById(R.id.ntfGo);
            dot=v.findViewById(R.id.ntfDot);
        }

        private void bind(HNNotification n) {
            boolean isUrl=n.url!=null;
            itemView.setActivated(n.isNew||n.uid==highlightUid);
            dot.setVisibility(n.isNew?View.VISIBLE:View.GONE);
            go.setVisibility(isUrl?View.VISIBLE:View.GONE);
            itemView.setOnClickListener(isUrl?(View v)->act(()->HalNotifications.openUrl(activity,n.url)):null);
            itemView.setClickable(isUrl);
            itemView.setFocusable(isUrl);
            if(isUrl)ViewCompat.replaceAccessibilityAction(itemView,AccessibilityActionCompat.ACTION_CLICK,activity.getString(R.string.hn_ntf_open),null);
            else ViewCompat.removeAccessibilityAction(itemView,AccessibilityActionCompat.ACTION_CLICK.getId());

            text.setMaxLines(maxLines);
            text.setText(styleNick(n));
            text.setContentDescription(n.isNew?activity.getString(R.string.hn_ntf_new_mark)+". "+n.text:null);
            time.setVisibility(n.time>0?View.VISIBLE:View.GONE);
            if(n.time>0)time.setText(MessageViewsSheet.formatViewTime(activity,n.time));
            bindIcon(n);
            bindButtons(n);
        }

        //Ник отправителя в тексте выделен
        private CharSequence styleNick(HNNotification n) {
            String nick=n.fromNick==null||n.fromNick.isEmpty()?null:"~"+n.fromNick;
            int start=nick==null?-1:n.text.indexOf(nick);
            if(start<0)return n.text;
            SpannableString styled=new SpannableString(n.text);
            styled.setSpan(new StyleSpan(Typeface.BOLD),start,start+nick.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(ContextCompat.getColor(activity,R.color.halText)),start,start+nick.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return styled;
        }

        private void bindIcon(HNNotification n) {
            boolean isUser=n.fromNick!=null;
            icon.setVisibility(isUser?View.VISIBLE:View.GONE);
            tile.setVisibility(isUser?View.GONE:View.VISIBLE);
            badge.setVisibility(View.GONE);
            if(isUser) {
                icon.setImageResource(R.drawable.ic_add_people);
                HalChatFunctionsLib.setImageFromHalDrive(activity,hc.hd,n.fromIcon,icon);
                if(n.isMissedCall())setBadge(R.drawable.hal_ntf_badge_call,R.drawable.ic_call);
                else if(n.isInvite())setBadge(R.drawable.hal_ntf_badge_chat,R.drawable.ic_hn_chat);
                else if(n.service==0&&n.typeReq==0)setBadge(R.drawable.hal_ntf_badge_friend,R.drawable.ic_hn_friend_add);
                else if(n.service==0&&n.typeReq==1)setBadge(R.drawable.hal_ntf_badge_ok,R.drawable.ic_hn_friend_ok);
                return;
            }
            if(n.url!=null&&n.url.startsWith(HalChatMeet.MEET_URL))setTile(false,R.drawable.ic_hn_meet);
            else if(n.service==0)setTile(true,R.drawable.ic_hn_hal);
            else if(n.service==-1&&n.url!=null)setTile(false,R.drawable.ic_link);
            else setTile(n.service==-1&&!n.buttons.isEmpty(),R.drawable.ic_hn_bell);
        }

        private void setBadge(int background,int image) {
            badge.setBackgroundResource(background);
            badge.setImageResource(image);
            badge.setVisibility(View.VISIBLE);
        }

        private void setTile(boolean isGradient,int image) {
            tile.setBackgroundResource(isGradient?R.drawable.hal_ntf_tile_grad:R.drawable.hal_tile_small);
            tile.setImageResource(image);
            tile.setImageTintList(isGradient?ColorStateList.valueOf(Color.WHITE):null);
        }

        private void bindButtons(HNNotification n) {
            boolean isAccepted=HalNotifications.isAccepted(activity,hc,n);
            done.setVisibility(isAccepted?View.VISIBLE:View.GONE);
            if(isAccepted)done.setText(R.string.hn_ntf_joined);
            buttons.removeAllViews();
            buttons.setVisibility(isAccepted||n.buttons.isEmpty()?View.GONE:View.VISIBLE);
            if(isAccepted)return;
            for(int i=0;i<n.buttons.size();i++) {
                int index=i;
                MaterialButton button=(MaterialButton)LayoutInflater.from(activity).inflate(
                        i==0?R.layout.item_hn_notification_button:R.layout.item_hn_notification_button_ghost,buttons,false);
                button.setText(n.buttons.get(i).text);
                if(i==0&&n.isMissedCall())button.setIconResource(R.drawable.ic_call);
                button.setOnClickListener((View v)->act(()->HalNotifications.onButton(activity,hc,n,index)));
                buttons.addView(button);
            }
        }
    }
}
