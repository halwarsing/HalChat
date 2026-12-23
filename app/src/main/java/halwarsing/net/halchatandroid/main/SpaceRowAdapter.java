package halwarsing.net.halchatandroid.main;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Space;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCSpace;
import halwarsing.net.halchatandroid.type.HNUser;

/* kind - строка дерева
0 - пространство (item_space)
1 - кто в голосовом (item_space_users)
*/

//Строки дерева пространств: панель пространств, перенос, «Где» и порядок (item_space, item_space_users)
public class SpaceRowAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public static final int KIND_SPACE=0;
    public static final int KIND_USERS=1;
    //uid строк встроенных пространств
    public static final long UID_MAIN=0;
    public static final long UID_MAIN_VOICE=-1;

    //Строка дерева: что показать, решает панель
    public static class Row {
        public int kind=KIND_SPACE;
        public long uid;
        public HCSpace space; //null - встроенное («Основной чат», «Голосовой канал»)
        public CharSequence name;
        public int icon;
        public int level;
        public boolean hasKids,folded,selected,checked,tag,drag;
        public boolean enabled=true;
        public boolean faded; //родитель найденного в поиске
        public int unread,sum,voice;
        public boolean muted;
        public List<HNUser> users=new ArrayList<>();
    }

    public interface Listener {
        void onClick(Row row);
        default boolean onLongClick(Row row,View anchor){return false;}
        default void onFold(Row row){}
        default void onStartDrag(RecyclerView.ViewHolder holder){}
    }

    private final Activity context;
    private final HalChat hc;
    private final Listener listener;
    private final List<Row> rows=new ArrayList<>();
    private final int indent;

    public SpaceRowAdapter(Activity context,HalChat hc,Listener listener) {
        this.context=context;
        this.hc=hc;
        this.listener=listener;
        indent=context.getResources().getDimensionPixelSize(R.dimen.halSpaceIndent);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setRows(List<Row> newRows) {
        rows.clear();
        rows.addAll(newRows);
        notifyDataSetChanged();
    }

    public List<Row> getRows() {
        return rows;
    }

    /**
     * Перестановка строк при перетаскивании (данные - у вызывающего)
     *
     * @param from Откуда
     * @param to Куда
     * @return void
     */
    public void moveRow(int from,int to) {
        rows.add(to,rows.remove(from));
        notifyItemMoved(from,to);
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).kind;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
        LayoutInflater inf=LayoutInflater.from(context);
        if(viewType==KIND_USERS)return new UsersHolder(inf.inflate(R.layout.item_space_users,parent,false));
        return new SpaceHolder(inf.inflate(R.layout.item_space,parent,false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,int position) {
        Row row=rows.get(position);
        if(holder instanceof UsersHolder)((UsersHolder)holder).bind(row);
        else ((SpaceHolder)holder).bind(row);
    }

    class SpaceHolder extends RecyclerView.ViewHolder {
        final Space indentView;
        final ImageView chevron,icon,check,drag;
        final TextView name,voice,count,sum,tag;

        SpaceHolder(View v) {
            super(v);
            indentView=v.findViewById(R.id.spaceIndent);
            chevron=v.findViewById(R.id.spaceChevron);
            icon=v.findViewById(R.id.spaceIcon);
            name=v.findViewById(R.id.spaceName);
            voice=v.findViewById(R.id.spaceVoice);
            count=v.findViewById(R.id.spaceCount);
            sum=v.findViewById(R.id.spaceSum);
            tag=v.findViewById(R.id.spaceTag);
            check=v.findViewById(R.id.spaceCheck);
            drag=v.findViewById(R.id.spaceDrag);
        }

        @SuppressLint("ClickableViewAccessibility")
        void bind(Row row) {
            ViewGroup.LayoutParams lp=indentView.getLayoutParams();
            lp.width=Math.max(0,row.level-1)*indent;
            indentView.setLayoutParams(lp);

            if(row.hasKids) {
                chevron.setImageResource(R.drawable.ic_space_chevron);
                chevron.setRotation(row.folded?-90:0);
                chevron.setContentDescription(context.getString(row.folded?R.string.space_expand:R.string.space_collapse));
                chevron.setClickable(true);
                chevron.setOnClickListener(v->listener.onFold(row));
            } else {
                chevron.setImageDrawable(null);
                chevron.setContentDescription(null);
                chevron.setOnClickListener(null);
                chevron.setClickable(false);
            }

            boolean bold=row.unread>0||row.selected;
            icon.setImageResource(row.icon);
            ImageViewCompat.setImageTintList(icon,ColorStateList.valueOf(ContextCompat.getColor(context,row.unread>0?R.color.accientBackground:R.color.halMuted)));
            icon.setAlpha(row.faded?0.6f:1f);
            name.setText(row.name);
            name.setTypeface(ResourcesCompat.getFont(context,bold?R.font.manrope_extrabold:R.font.manrope_semibold));
            name.setTextColor(ContextCompat.getColor(context,row.faded?R.color.halMuted:bold?R.color.halText:R.color.halText2));

            voice.setVisibility(row.voice>0?View.VISIBLE:View.GONE);
            voice.setText(String.valueOf(row.voice));
            voice.setContentDescription(context.getString(R.string.space_voice_count,row.voice));
            count.setVisibility(row.unread>0?View.VISIBLE:View.GONE);
            count.setText(String.valueOf(row.unread));
            count.setBackgroundResource(row.muted?R.drawable.hal_counter_mute:R.drawable.hal_counter);
            sum.setVisibility(row.folded&&row.sum>0?View.VISIBLE:View.GONE);
            sum.setText(String.valueOf(row.sum));
            sum.setBackgroundResource(row.muted?R.drawable.hal_counter_outline_mute:R.drawable.hal_counter_outline);
            tag.setVisibility(row.tag?View.VISIBLE:View.GONE);
            check.setVisibility(row.checked?View.VISIBLE:View.GONE);
            drag.setVisibility(row.drag&&row.enabled?View.VISIBLE:View.GONE);

            itemView.setSelected(row.selected||row.checked);
            itemView.setAlpha(row.enabled?1f:0.4f);
            itemView.setEnabled(row.enabled);
            itemView.setOnClickListener(row.enabled?v->listener.onClick(row):null);
            itemView.setOnLongClickListener(row.enabled?v->listener.onLongClick(row,v):null);
            drag.setOnTouchListener(row.drag?(v,e)->{
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN)listener.onStartDrag(this);
                return false;
            }:null);
        }
    }

    class UsersHolder extends RecyclerView.ViewHolder {
        final ImageView[] avatars=new ImageView[3];
        final TextView more,names;

        UsersHolder(View v) {
            super(v);
            avatars[0]=v.findViewById(R.id.spaceUser1);
            avatars[1]=v.findViewById(R.id.spaceUser2);
            avatars[2]=v.findViewById(R.id.spaceUser3);
            more=v.findViewById(R.id.spaceUsersMore);
            names=v.findViewById(R.id.spaceUsersNames);
        }

        void bind(Row row) {
            //76 - под названием строки пространства
            float d=context.getResources().getDisplayMetrics().density;
            itemView.setPaddingRelative(Math.max(0,row.level-1)*indent+(int)(76*d),itemView.getPaddingTop(),itemView.getPaddingEnd(),itemView.getPaddingBottom());
            StringBuilder nicks=new StringBuilder();
            for(int i=0;i<avatars.length;i++) {
                if(i<row.users.size()) {
                    HNUser u=row.users.get(i);
                    avatars[i].setVisibility(View.VISIBLE);
                    HalChatFunctionsLib.setImageFromHalDrive(context,hc.hd,u.icon,avatars[i]);
                    if(nicks.length()>0)nicks.append(", ");
                    nicks.append('~').append(u.nickname);
                } else {
                    avatars[i].setVisibility(View.GONE);
                }
            }
            int rest=row.users.size()-avatars.length;
            more.setVisibility(rest>0?View.VISIBLE:View.GONE);
            more.setText("+"+rest);
            names.setText(rest>0?context.getString(R.string.voice_names_more,nicks,rest):nicks);
        }
    }
}
