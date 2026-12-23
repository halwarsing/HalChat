package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import halwarsing.net.halchatandroid.R;

//«Кто смотрел» сообщение (sheet_message_views, getMessageViews): открывается только у своего сообщения и у админа
public final class MessageViewsSheet {
    private static final String TAG="HCAVIEWS";
    private static final float MAX_HEIGHT_PART=0.72f; //72 % высоты экрана

    private final Activity activity;
    private final HalChat hc;
    private final long chatId,msgId;
    private BottomSheetDialog sheet;
    private TextView countText,shownText;
    private View loading,empty,error;
    private RecyclerView list;

    private MessageViewsSheet(Activity activity,HalChat hc,long chatId,long msgId) {
        this.activity=activity;
        this.hc=hc;
        this.chatId=chatId;
        this.msgId=msgId;
    }

    /**
     * Показывает панель: число из пузыря сразу, список - после ответа сервера
     *
     * @param activity Экран чата
     * @param hc HalChat
     * @param chatId UID чата
     * @param msgId UID сообщения
     * @param count Число просмотров в пузыре
     * @return void
     */
    public static void show(Activity activity,HalChat hc,long chatId,long msgId,int count) {
        new MessageViewsSheet(activity,hc,chatId,msgId).open(count);
    }

    private void open(int count) {
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_message_views);
        BottomSheetBehavior<FrameLayout> behavior=sheet.getBehavior();
        behavior.setMaxHeight((int)(activity.getResources().getDisplayMetrics().heightPixels*MAX_HEIGHT_PART));
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);

        countText=sheet.findViewById(R.id.viewsCount);
        shownText=sheet.findViewById(R.id.viewsShown);
        loading=sheet.findViewById(R.id.viewsLoading);
        empty=sheet.findViewById(R.id.viewsEmpty);
        error=sheet.findViewById(R.id.viewsError);
        list=sheet.findViewById(R.id.viewsList);
        list.setLayoutManager(new LinearLayoutManager(activity));
        sheet.findViewById(R.id.viewsRetry).setOnClickListener((View v)->load());

        setCount(count);
        sheet.show();
        load();
    }

    /**
     * getMessageViews. Ошибка 5 (нет прав) - панель закрывается молча, остальные ошибки и обрыв сети - «Не удалось загрузить»
     *
     * @return void
     */
    private void load() {
        showState(loading);
        hc.chatGroupChats.getMessageViews(chatId,msgId).whenComplete((res,err)->activity.runOnUiThread(()->{
            if(!sheet.isShowing())return;
            int code=res==null?-1:res.optInt("errorCode",-1);
            if(err==null&&code==5) {
                sheet.dismiss();
                return;
            }
            if(err!=null||code!=0) {
                Log.e(TAG,"getMessageViews: "+(err!=null?err:res.optString("error")));
                showState(error);
                return;
            }
            int total=res.optInt("count",0);
            List<JSONObject> users=new ArrayList<>();
            JSONArray jusers=res.optJSONArray("users");
            for(int i=0;jusers!=null&&i<jusers.length();i++) {
                JSONObject u=jusers.optJSONObject(i);
                if(u!=null)users.add(u);
            }
            setCount(total);
            list.setAdapter(new ViewerAdapter(users));
            showState(users.isEmpty()?empty:list);
            if(total>users.size()) {
                shownText.setText(activity.getString(R.string.views_shown,users.size(),HalChatFunctionsLib.formatCount(total)));
                shownText.setVisibility(View.VISIBLE);
            }
        }));
    }

    private void setCount(int count) {
        countText.setText(activity.getResources().getQuantityString(R.plurals.views_count,count,HalChatFunctionsLib.formatCount(count)));
    }

    /**
     * Видно одно из: загрузка, список, «пусто», ошибка
     *
     * @param shown Что показать
     * @return void
     */
    private void showState(View shown) {
        for(View v:new View[]{loading,list,empty,error})v.setVisibility(v==shown?View.VISIBLE:View.GONE);
        shownText.setVisibility(View.GONE);
    }

    /**
     * Время просмотра: сегодня - ЧЧ:ММ, вчера - «вчера, ЧЧ:ММ», раньше - дата и время
     *
     * @param context Контекст (строки)
     * @param t Время в секундах (unix)
     * @return Подпись для строки
     */
    protected static String formatViewTime(Context context,long t) {
        Calendar day=Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY,0);
        day.set(Calendar.MINUTE,0);
        day.set(Calendar.SECOND,0);
        day.set(Calendar.MILLISECOND,0);
        long dayStart=day.getTimeInMillis()/1000;
        Date date=new Date(t*1000);
        String hm=new SimpleDateFormat("HH:mm",Locale.getDefault()).format(date);
        if(t>=dayStart)return hm;
        //86400 - сутки
        if(t>=dayStart-86400)return context.getString(R.string.views_yesterday,hm);
        return new SimpleDateFormat("dd.MM.yyyy, HH:mm",Locale.getDefault()).format(date);
    }

    private class ViewerAdapter extends RecyclerView.Adapter<ViewerAdapter.Holder> {
        private final List<JSONObject> users;

        ViewerAdapter(List<JSONObject> users) {
            this.users=users;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
            return new Holder(LayoutInflater.from(activity).inflate(R.layout.item_message_view,parent,false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder,int position) {
            JSONObject u=users.get(position);
            long userId=u.optLong("id");
            holder.nickname.setText("~"+u.optString("nickname"));
            holder.time.setText(formatViewTime(activity,u.optLong("time")));
            holder.icon.setImageResource(R.drawable.ic_add_people);
            HalChatFunctionsLib.setImageFromHalDrive(activity,hc.hd,u.optString("icon",null),holder.icon);
            holder.itemView.setOnClickListener((View v)->activity.startActivity(new Intent(activity,ChatUserActivity.class).putExtra("uid",userId)));
        }

        @Override
        public int getItemCount() {
            return users.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView nickname,time;

            Holder(@NonNull View itemView) {
                super(itemView);
                icon=itemView.findViewById(R.id.viewIcon);
                nickname=itemView.findViewById(R.id.viewNickname);
                time=itemView.findViewById(R.id.viewTime);
            }
        }
    }
}
