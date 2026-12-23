package halwarsing.net.halchatandroid.main;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCUser;

//Список участников чата с подписями групп
public class UserChatAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private final UsersChatActivity activity;
    private final HalChat hc;
    //Integer - подпись группы, HCUser - участник
    private List<Object> rows=new ArrayList<>();

    public UserChatAdapter(UsersChatActivity activity,HalChat hc) {
        this.activity=activity;
        this.hc=hc;
    }

    public void setRows(List<Object> rows) {
        this.rows=rows;
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int getItemViewType(int position) {
        Object row=rows.get(position);
        if(row instanceof Integer)return R.layout.item_search_label;
        return activity.isAdmin((HCUser)row)?R.layout.chat_user_item_admin:R.layout.chat_user_item_common;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,int layout) {
        return new RecyclerView.ViewHolder(activity.getLayoutInflater().inflate(layout,parent,false)) {};
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,int position) {
        View view=holder.itemView;
        Object row=rows.get(position);
        if(row instanceof Integer) {
            ((TextView)view).setText((Integer)row);
            return;
        }
        HCUser user=(HCUser)row;
        ((TextView)view.findViewById(R.id.chat_user_nickname)).setText(UsersChatActivity.getNick(user));
        TextView role=view.findViewById(R.id.chat_user_role);
        if(role!=null)role.setText(activity.isOwner(user)?R.string.uc_owner:R.string.admin_chat);
        boolean isMe=user.toId==hc.idUser;
        TextView sub=view.findViewById(R.id.chat_user_sub);
        //У ботов активности нет
        boolean hasOnline=!isMe&&user.isJoin&&!user.user.isBot&&user.lastOnline>0;
        sub.setText(isMe?activity.getString(R.string.uc_you):hasOnline?HalOnline.getText(activity,user.lastOnline):activity.getString(R.string.uc_waiting));
        sub.setTextColor(ContextCompat.getColor(activity,hasOnline&&HalOnline.isOnline(user.lastOnline)?R.color.halOnline:R.color.halMuted));
        sub.setVisibility(isMe||hasOnline||!user.isJoin?View.VISIBLE:View.GONE);
        view.setAlpha(user.isJoin?1f:0.6f);
        view.setOnClickListener((View v)->activity.showMember(user));
        loadIcon(view.findViewById(R.id.chat_user_icon),user.user.icon);
    }

    private void loadIcon(ImageView view,String icon) {
        //При обновлении статусов та же картинка не мигает
        if(icon!=null&&icon.equals(view.getTag()))return;
        Glide.with(activity).clear(view);
        view.setImageResource(R.drawable.ic_add_people);
        view.setTag(icon);
        if(icon==null||icon.isEmpty())return;
        hc.hd.getFileForView(icon).thenAccept(file->activity.runOnUiThread(()->{
            if(file==null||!icon.equals(view.getTag())||!HalChatFunctionsLib.isAliveContext(activity))return;
            Glide.with(activity).load(file).override(150,150).placeholder(R.drawable.ic_add_people).into(view);
        }));
    }
}
