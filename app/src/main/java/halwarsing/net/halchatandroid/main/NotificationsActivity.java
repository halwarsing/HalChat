package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HNNotification;

//Экран «Уведомления»: все уведомления HalNet по группам. Сюда же ведут push, их ссылка или кнопка выполняется сразу
public class NotificationsActivity extends AppCompatActivity {
    private static final String TAG="HCANTF";
    private static final String EXTRA_NTF="ntf";
    private static final String EXTRA_BUTTON="button";
    private static final String EXTRA_CREATED="created";
    //Нажали на само уведомление, а не на кнопку
    static final int BUTTON_NONE=-1;
    private static final int PAGE=30;
    //За сколько строк до конца загружать дальше
    private static final int LOAD_BEFORE_END=5;
    private static final long HIGHLIGHT_MS=1500;

    private HalChat hc;
    private final List<HNNotification> items=new ArrayList<>();
    private boolean hasMore=false,isLoading=false;
    private long targetUid=-1;
    private final Runnable listener=this::onChanged;

    //Views
    private View loading,empty,error;
    private RecyclerView list;
    private LinearLayoutManager layoutManager;
    private HalNotificationAdapter adapter;

    /**
     * Intent из шторки
     *
     * @param context Контекст
     * @param n Уведомление, null - просто открыть экран
     * @param button Номер кнопки или BUTTON_NONE
     * @return Intent
     */
    static Intent pushIntent(Context context,HNNotification n,int button) {
        Intent intent=new Intent(context,NotificationsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if(n==null)return intent;
        //Без разных data у всех push был бы один PendingIntent
        return intent.setData(Uri.parse("halnet:"+n.uid+"/"+button)).putExtra(EXTRA_NTF,n.json.toString()).putExtra(EXTRA_BUTTON,button)
                .putExtra(EXTRA_CREATED,System.currentTimeMillis());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_hn_notifications);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }

        loading=findViewById(R.id.ntfLoading);
        empty=findViewById(R.id.ntfEmpty);
        error=findViewById(R.id.ntfError);
        list=findViewById(R.id.ntfList);
        layoutManager=new LinearLayoutManager(this);
        adapter=new HalNotificationAdapter(this,hc,Integer.MAX_VALUE,null);
        list.setLayoutManager(layoutManager);
        list.setAdapter(adapter);
        list.addItemDecoration(new GroupDecoration());
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv,int dx,int dy) {
                if(hasMore&&!isLoading&&dy>0&&layoutManager.findLastVisibleItemPosition()>=adapter.getItemCount()-1-LOAD_BEFORE_END)loadPage();
            }
        });
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        findViewById(R.id.ntfRetry).setOnClickListener((View v)->loadFirst());

        if(savedInstanceState==null)handlePush(getIntent());
        loadFirst();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if(!hc.isLogIn)return;
        handlePush(intent);
        loadFirst();
    }

    @Override
    protected void onStart() {
        super.onStart();
        HalNotifications.addListener(listener);
    }

    @Override
    protected void onResume() {
        super.onResume();
        //Вернулись из чата: приглашение могло стать принятым
        if(adapter!=null)adapter.notifyDataSetChanged();
    }

    @Override
    protected void onStop() {
        HalNotifications.removeListener(listener);
        super.onStop();
    }

    //Открыли из шторки при закрытом приложении: дальше - список чатов
    @Override
    public void finish() {
        if(isTaskRoot()&&hc!=null&&hc.isLogIn)startActivity(MainActivity.getChatListIntent(this));
        super.finish();
    }

    /**
     * Выполняет ссылку или кнопку уведомления, нажатого в шторке
     *
     * @param intent Intent из pushIntent
     * @return void
     */
    private void handlePush(Intent intent) {
        String json=intent.getStringExtra(EXTRA_NTF);
        if(json==null)return;
        // Повтор старого Intent: «Перезвонить» звонило бы само
        if(!HalNotifications.takePush(this,intent.getLongExtra(EXTRA_CREATED,0))) {
            Log.w(TAG,"Повтор нажатия в шторке, не выполняем: "+intent.getData()+" flags="+Integer.toHexString(intent.getFlags()));
            return;
        }
        HNNotification n;
        try {
            n=new HNNotification(new JSONObject(json));
        } catch(JSONException e) {
            Log.e(TAG,"handlePush",e);
            return;
        }
        //Нажатие на кнопку само уведомление из шторки не убирает
        NotificationHelper.clearHalNet(this);
        int button=intent.getIntExtra(EXTRA_BUTTON,BUTTON_NONE);
        if(button!=BUTTON_NONE)HalNotifications.onButton(this,hc,n,button);
        else if(n.url!=null)HalNotifications.openUrl(this,n.url);
        else targetUid=n.uid;
    }

    //Load

    private void loadFirst() {
        if(isLoading)return;
        items.clear();
        hasMore=false;
        showState(loading);
        loadPage();
    }

    private void loadPage() {
        isLoading=true;
        long before=items.isEmpty()?0:items.get(items.size()-1).uid;
        HalNotifications.loadAll(hc,before,PAGE).whenComplete((res,e)->runOnUiThread(()->{
            isLoading=false;
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(e!=null) {
                Log.e(TAG,"getAllNotifications",e);
                //Следующая прокрутка вниз попробует снова
                if(items.isEmpty())showState(error);
                return;
            }
            items.addAll(HNNotification.listFromJson(res.optJSONArray("notifications")));
            hasMore=res.optBoolean("hasMore");
            showItems();
            if(before==0) {
                HalNotifications.check(hc);
                showTarget();
            }
        }));
    }

    //Экран открыт, пришло новое: оно уже среди последних 5
    private void onChanged() {
        if(isLoading||items.isEmpty())return;
        long top=items.get(0).uid;
        int added=0;
        for(HNNotification n:HalNotifications.getLast()) {
            if(n.uid<=top)break;
            items.add(added++,n);
        }
        if(added==0)return;
        showItems();
        HalNotifications.check(hc);
    }

    private void showItems() {
        List<Object> rows=new ArrayList<>();
        int group=0;
        for(HNNotification n:items) {
            int label=getGroup(n);
            if(label!=group&&label!=0)rows.add(label);
            group=label;
            rows.add(n);
        }
        if(hasMore)rows.add(HalNotificationAdapter.MORE);
        adapter.setRows(rows);
        showState(items.isEmpty()?empty:list);
    }

    //0 - сервер не прислал время, групп нет
    private static int getGroup(HNNotification n) {
        if(n.time<=0)return 0;
        if(n.isNew)return R.string.hn_ntf_new_group;
        Calendar day=Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY,0);
        day.set(Calendar.MINUTE,0);
        day.set(Calendar.SECOND,0);
        day.set(Calendar.MILLISECOND,0);
        if(n.time*1000>=day.getTimeInMillis())return R.string.hn_ntf_today;
        day.add(Calendar.DAY_OF_YEAR,-1);
        return n.time*1000>=day.getTimeInMillis()?R.string.hn_ntf_yesterday:R.string.hn_ntf_earlier;
    }

    private void showTarget() {
        long uid=targetUid;
        targetUid=-1;
        for(int i=0;uid!=-1&&i<adapter.getItemCount();i++) {
            if(!adapter.isUid(i,uid))continue;
            layoutManager.scrollToPositionWithOffset(i,0);
            adapter.setHighlight(uid);
            list.postDelayed(()->adapter.setHighlight(-1),HIGHLIGHT_MS);
            return;
        }
    }

    private void showState(View shown) {
        for(View v:new View[]{loading,list,empty,error})v.setVisibility(v==shown?View.VISIBLE:View.GONE);
    }

    //Общая карточка под строками одной группы, на 4 dp шире строк
    private class GroupDecoration extends RecyclerView.ItemDecoration {
        private final Drawable card=ContextCompat.getDrawable(NotificationsActivity.this,R.drawable.hal_group_bg);
        private final int pad=dp(4);
        //Группа продолжается за краем списка: скругление остаётся за экраном
        private final int hidden=dp(40);

        private int dp(int value) {
            return Math.round(value*getResources().getDisplayMetrics().density);
        }

        @Override
        public void getItemOffsets(@NonNull Rect out,@NonNull View view,@NonNull RecyclerView parent,@NonNull RecyclerView.State state) {
            int position=parent.getChildAdapterPosition(view);
            if(!adapter.isItem(position))return;
            if(!adapter.isItem(position-1))out.top=pad;
            if(!adapter.isItem(position+1))out.bottom=pad;
        }

        @Override
        public void onDraw(@NonNull Canvas c,@NonNull RecyclerView parent,@NonNull RecyclerView.State state) {
            int top=0;
            boolean isOpen=false;
            for(int i=0;i<parent.getChildCount();i++) {
                View child=parent.getChildAt(i);
                int position=parent.getChildAdapterPosition(child);
                if(!adapter.isItem(position))continue;
                if(!isOpen) {
                    top=child.getTop()-(adapter.isItem(position-1)?hidden:pad);
                    isOpen=true;
                }
                boolean isLast=!adapter.isItem(position+1);
                if(!isLast&&i<parent.getChildCount()-1)continue;
                card.setBounds(child.getLeft()-pad,top,child.getRight()+pad,child.getBottom()+(isLast?pad:hidden));
                card.draw(c);
                isOpen=false;
            }
        }
    }
}
