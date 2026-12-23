package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMeet;

//Карточки HalChatMeet: лента / сохранённое (MODE_FEED) и мои публикации (MODE_MINE)
public class MeetAdapter extends RecyclerView.Adapter<MeetAdapter.MeetViewHolder> {
    private static final String TAG="HCAMEETA";
    public static final int MODE_FEED=0;
    public static final int MODE_MINE=1;
    private static final String[] STATUS_TEXT=new String[]{"На проверке","Опубликовано","Отклонено"};

    //Действия с карточкой, их выполняет экран
    public interface MeetActionsI {
        void onOpenMeet(HCMeet m);
        void onActionMeet(HCMeet m,Button btn);
        void onFavoriteMeet(HCMeet m);
        void onEditMeet(HCMeet m);
        void onDeleteMeet(HCMeet m);
    }

    private final List<HCMeet> meets=new ArrayList<>();
    private final Activity activity;
    private final HalChat hc;
    private final MeetActionsI actions;
    private int mode=MODE_FEED;

    public MeetAdapter(Activity activity,HalChat hc,MeetActionsI actions) {
        this.activity=activity;
        this.hc=hc;
        this.actions=actions;
    }

    @NonNull
    @Override
    public MeetViewHolder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
        return new MeetViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_meet,parent,false));
    }

    @Override
    public void onBindViewHolder(@NonNull MeetViewHolder holder,int position) {
        HCMeet m=meets.get(position);
        holder.boundUid=m.uid;
        holder.name.setText(m.name);
        holder.kind.setText(HalChatMeet.kindText(m));
        holder.desc.setText(m.description);
        String tags=HalChatMeet.tagsText(m);
        holder.tags.setText(tags);
        holder.tags.setVisibility(tags.isEmpty()?View.GONE:View.VISIBLE);
        bindIcon(holder,m);

        holder.itemView.setOnClickListener((View v)->actions.onOpenMeet(m));
        if(mode==MODE_MINE) {
            bindMine(holder,m);
        } else {
            bindFeed(holder,m);
        }
    }

    private void bindFeed(MeetViewHolder holder,HCMeet m) {
        holder.status.setVisibility(View.GONE);
        holder.reason.setVisibility(View.GONE);
        holder.delete.setVisibility(View.GONE);
        holder.stats.setVisibility(View.VISIBLE);
        holder.stats.setText(HalChatMeet.statsText(m));
        holder.meta.setVisibility(View.VISIBLE);
        holder.meta.setText((m.isChat()?HalChatMeet.activityText(m)+" · ":"")+HalChatMeet.formatDate(m.time)+" · "+HalChatMeet.viewsText(m.views));

        holder.action.setVisibility(View.VISIBLE);
        holder.action.setEnabled(true);
        holder.action.setText(HalChatMeet.actionLabel(m));
        holder.action.setOnClickListener((View v)->actions.onActionMeet(m,holder.action));

        holder.star.setVisibility(View.VISIBLE);
        holder.star.setText(m.isFavorite?"★":"☆");
        holder.star.setContentDescription(m.isFavorite?"Убрать из сохранённого":"Сохранить");
        holder.star.setOnClickListener((View v)->actions.onFavoriteMeet(m));
    }

    private void bindMine(MeetViewHolder holder,HCMeet m) {
        holder.status.setVisibility(View.VISIBLE);
        holder.status.setText(m.status>=0&&m.status<STATUS_TEXT.length?STATUS_TEXT[m.status]:"");
        boolean hasReason=m.status==2&&m.rejectReason!=null&&!m.rejectReason.isEmpty();
        holder.reason.setVisibility(hasReason?View.VISIBLE:View.GONE);
        if(hasReason)holder.reason.setText("Причина: "+m.rejectReason);
        holder.stats.setVisibility(View.GONE);
        holder.meta.setVisibility(m.status==1?View.VISIBLE:View.GONE);
        holder.meta.setText(HalChatMeet.viewsText(m.views));
        holder.star.setVisibility(View.GONE);

        //Чат или профиль удалён - править нечего, только удалить
        holder.action.setVisibility(m.isGone?View.GONE:View.VISIBLE);
        holder.action.setEnabled(true);
        holder.action.setText(m.status==2?"Исправить":"Изменить");
        holder.action.setOnClickListener((View v)->actions.onEditMeet(m));
        holder.delete.setVisibility(View.VISIBLE);
        holder.delete.setOnClickListener((View v)->actions.onDeleteMeet(m));
    }

    private void bindIcon(MeetViewHolder holder,HCMeet m) {
        if(HalChatFunctionsLib.isAliveContext(activity))Glide.with(activity).clear(holder.icon);
        holder.icon.setImageResource(R.drawable.ic_robot);
        if(m.icon==null||m.icon.isEmpty())return;
        hc.hd.getFileForView(m.icon).thenAccept(file->new Handler(Looper.getMainLooper()).post(()->{
            if(file==null||holder.boundUid!=m.uid||!HalChatFunctionsLib.isAliveContext(activity))return;
            Glide.with(activity)
                    .load(file)
                    .override(150,150)
                    .placeholder(R.drawable.ic_robot)
                    .into(holder.icon);
        })).exceptionally(error->{
            Log.e(TAG,"Не удалось загрузить аватар "+m.icon,error);
            return null;
        });
    }

    @Override
    public int getItemCount() {
        return meets.size();
    }

    /**
     * Очищает список и переключает вид карточек
     *
     * @param mode MODE_FEED или MODE_MINE
     * @return void
     */
    public void reset(int mode) {
        this.mode=mode;
        meets.clear();
        notifyDataSetChanged();
    }

    public void addAll(List<HCMeet> list) {
        int start=meets.size();
        meets.addAll(list);
        notifyItemRangeInserted(start,list.size());
    }

    public void remove(long uid) {
        int i=indexOf(uid);
        if(i<0)return;
        meets.remove(i);
        notifyItemRemoved(i);
    }

    public void update(HCMeet m) {
        int i=indexOf(m.uid);
        if(i>=0)notifyItemChanged(i);
    }

    /**
     * Карточка по UID (окно деталей поменяло «Сохранено»)
     *
     * @param uid UID публикации
     * @return Публикация или null
     */
    public HCMeet get(long uid) {
        int i=indexOf(uid);
        return i<0?null:meets.get(i);
    }

    private int indexOf(long uid) {
        for(int i=0;i<meets.size();i++) {
            if(meets.get(i).uid==uid)return i;
        }
        return -1;
    }

    public static class MeetViewHolder extends RecyclerView.ViewHolder {
        long boundUid=-1;
        ImageView icon;
        TextView name,kind,status,reason,desc,tags,stats,meta,star;
        Button action,delete;

        public MeetViewHolder(@NonNull View itemView) {
            super(itemView);
            icon=itemView.findViewById(R.id.meetIcon);
            name=itemView.findViewById(R.id.meetName);
            kind=itemView.findViewById(R.id.meetKind);
            status=itemView.findViewById(R.id.meetStatus);
            reason=itemView.findViewById(R.id.meetReason);
            desc=itemView.findViewById(R.id.meetDesc);
            tags=itemView.findViewById(R.id.meetTags);
            stats=itemView.findViewById(R.id.meetStats);
            meta=itemView.findViewById(R.id.meetMeta);
            star=itemView.findViewById(R.id.meetStar);
            action=itemView.findViewById(R.id.meetAction);
            delete=itemView.findViewById(R.id.meetDelete);
        }
    }
}
