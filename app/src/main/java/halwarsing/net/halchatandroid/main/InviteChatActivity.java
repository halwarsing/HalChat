package halwarsing.net.halchatandroid.main;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCUser;
import halwarsing.net.halchatandroid.type.HNUser;

//«Пригласить в чат»: ссылка для всех, приглашение людей по нику - для админов
public class InviteChatActivity extends AppCompatActivity {
    private static final String TAG="HCAINVITE";
    //350 - пауза после ввода перед запросом на сервер, мс
    private static final long SEARCH_DELAY=350;
    //2 и 90 - пределы запроса hcdir.searchPeople
    private static final int MIN_QUERY=2;
    private static final int MAX_QUERY=90;
    //Номер в списке - type в getSubscriptions
    private static final int[] GROUP_LABELS={R.string.inv_group_friends,R.string.inv_group_followers,R.string.inv_group_following};

    private HalChat hc;
    private HCChat chat;
    private long chatId;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable search=this::searchPeople;

    //People. Ответы прошлых запросов отбрасываются по searchSeq
    private String query="";
    private int searchSeq=0;
    private final List<HNUser> people=new ArrayList<>();
    private final List<List<HNUser>> groups=new ArrayList<>();
    //Строки списка: Integer - подпись группы, HNUser - человек
    private final List<Object> rows=new ArrayList<>();
    private final Map<Long,HNUser> selected=new LinkedHashMap<>();
    private final Set<Long> inChat=new HashSet<>();
    private final Set<Long> invited=new HashSet<>();
    private boolean isSending=false;

    //Views
    private LinearLayout chips;
    private View chipsScroll,footer;
    private Button sendBtn;
    private final PeopleAdapter adapter=new PeopleAdapter();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_chat_invite);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        chatId=getIntent().getLongExtra("uid",-1);
        chat=hc.isLogIn?hc.chatGroupChats.getChatInfo(chatId):null;
        if(chat==null||chat.isPrivate()) {
            finish();
            return;
        }

        chips=findViewById(R.id.inviteChips);
        chipsScroll=findViewById(R.id.inviteChipsScroll);
        footer=findViewById(R.id.inviteFooter);
        sendBtn=findViewById(R.id.inviteSend);
        ((TextView)findViewById(R.id.inviteTitle)).setText(getString(R.string.inv_to_chat,chat.name));
        findViewById(R.id.inviteBack).setOnClickListener((View v)->finish());
        findViewById(R.id.inviteLinkTile).setOnClickListener((View v)->ChatLinkSheet.show(this,hc,chat));
        findViewById(R.id.inviteQrTile).setOnClickListener((View v)->QrCardActivity.showChat(this,chatId,null));

        if(!hc.chatGroupChats.isChatAdmin(chatId)) {
            findViewById(R.id.inviteFindBox).setVisibility(View.GONE);
            findViewById(R.id.inviteList).setVisibility(View.GONE);
            View state=findViewById(R.id.inviteAdminOnly);
            HalState.bind(state,R.drawable.ic_chat_people,getString(R.string.inv_admin_only),R.string.inv_admin_only_text,0,0,null);
            state.setVisibility(View.VISIBLE);
            return;
        }

        RecyclerView list=findViewById(R.id.inviteList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        sendBtn.setOnClickListener((View v)->sendInvites());
        ((EditText)findViewById(R.id.inviteFind)).addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                setQuery(HalLinks.parseNick(s.toString()));
            }
        });
        loadChatUsers();
        for(int i=0;i<GROUP_LABELS.length;i++) {
            groups.add(new ArrayList<>());
            loadGroup(i,-1);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(search);
        super.onDestroy();
    }

    //People

    private void loadChatUsers() {
        hc.chatUsers.getChatUsers(chatId).whenComplete((users,error)->runOnUiThread(()->{
            if(users==null||!HalChatFunctionsLib.isAliveContext(this))return;
            for(HCUser user:users) {
                inChat.add(user.toId);
                selected.remove(user.toId);
            }
            showSelected();
        }));
    }

    /**
     * Загружает группу людей постранично до конца
     *
     * @param type Номер в GROUP_LABELS
     * @param lastId -1 - с начала, дальше из ответа
     * @return void
     */
    private void loadGroup(int type,long lastId) {
        hc.hnapi.getSubscriptions(type,lastId).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
                Log.e(TAG,"getSubscriptions: "+type+";"+(res==null?"":res.optString("error")),error);
                return;
            }
            groups.get(type).addAll(HNUser.listFromJson(res.optJSONArray("results"),hc.idUser));
            showPeople();
            long next=res.optLong("lastId",-2);
            if(next>0&&next!=lastId)loadGroup(type,next);
        }));
    }

    /**
     * Собирает строки: свои группы с фильтром по запросу, ниже найденные в HalNet, которых в группах нет
     *
     * @return void
     */
    private void showPeople() {
        rows.clear();
        Set<Long> shown=new HashSet<>();
        String q=query.toLowerCase(Locale.ROOT);
        for(int i=0;i<groups.size();i++) {
            List<HNUser> found=new ArrayList<>();
            for(HNUser user:groups.get(i))if(user.nickname.toLowerCase(Locale.ROOT).contains(q))found.add(user);
            addGroup(GROUP_LABELS[i],found,shown);
        }
        addGroup(R.string.inv_group_all,people,shown);
        adapter.notifyDataSetChanged();
    }

    private void addGroup(int label,List<HNUser> users,Set<Long> shown) {
        int at=rows.size();
        for(HNUser user:users)if(shown.add(user.id))rows.add(user);
        if(rows.size()>at)rows.add(at,label);
    }

    private void setQuery(String q) {
        if(q.equals(query))return;
        query=q;
        searchSeq++;
        handler.removeCallbacks(search);
        people.clear();
        if(q.length()>=MIN_QUERY)handler.postDelayed(search,SEARCH_DELAY);
        showPeople();
    }

    private void searchPeople() {
        int seq=searchSeq;
        hc.hcapi.searchPeople(query.substring(0,Math.min(query.length(),MAX_QUERY))).whenComplete((res,error)->runOnUiThread(()->{
            if(seq!=searchSeq||!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null) {
                Toast.makeText(this,R.string.cl_search_people_offline,Toast.LENGTH_SHORT).show();
                return;
            }
            people.addAll(HNUser.listFromJson(res==null?null:res.optJSONArray("users"),hc.idUser));
            showPeople();
        }));
    }

    private void toggle(HNUser user) {
        if(isSending)return;
        if(selected.remove(user.id)==null)selected.put(user.id,user);
        showSelected();
    }

    private void showSelected() {
        chips.removeAllViews();
        for(HNUser user:selected.values()) {
            View chip=getLayoutInflater().inflate(R.layout.item_invite_chip,chips,false);
            ((TextView)chip.findViewById(R.id.inviteChipName)).setText("~"+user.nickname);
            loadIcon(chip.findViewById(R.id.inviteChipIcon),user.icon);
            chip.setOnClickListener((View v)->toggle(user));
            chips.addView(chip);
        }
        int visibility=selected.isEmpty()?View.GONE:View.VISIBLE;
        chipsScroll.setVisibility(visibility);
        footer.setVisibility(visibility);
        sendBtn.setText(getString(R.string.inv_btn,selected.size()));
        adapter.notifyDataSetChanged();
    }

    private void loadIcon(ImageView view,String icon) {
        Glide.with(this).clear(view);
        view.setImageResource(R.drawable.ic_add_people);
        view.setTag(icon);
        if(icon==null||icon.isEmpty())return;
        hc.hd.getFileForView(icon).thenAccept(file->runOnUiThread(()->{
            if(file==null||!icon.equals(view.getTag())||!HalChatFunctionsLib.isAliveContext(this))return;
            Glide.with(this).load(file).override(150,150).placeholder(R.drawable.ic_add_people).into(view);
        })).exceptionally(error->{
            Log.e(TAG,"Unable to load icon "+icon,error);
            return null;
        });
    }

    //Send

    private void sendInvites() {
        if(isSending||selected.isEmpty())return;
        isSending=true;
        sendBtn.setEnabled(false);
        sendNext(new ArrayList<>(selected.values()),0);
    }

    /**
     * Приглашает выбранных по одному. Ошибка на ком-то останавливает отправку: он и остальные остаются выбранными
     *
     * @param users Кого пригласить
     * @param at Номер текущего в users
     * @return void
     */
    private void sendNext(List<HNUser> users,int at) {
        if(at==users.size()) {
            endSending(getString(R.string.inv_sent));
            return;
        }
        HNUser user=users.get(at);
        sendBtn.setText(getString(R.string.inv_sending,at+1,users.size()));
        JSONObject params=new JSONObject();
        try {
            params.put("chatId",chatId);
            params.put("userId",user.id);
        } catch(JSONException e) {
            Log.e(TAG,"inviteUser",e);
        }
        hc.hcapi.apiReq("inviteUser",params).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
                String text=res==null?"":res.optString("error");
                endSending(getString(R.string.inv_send_error,"~"+user.nickname,text.isEmpty()?getString(R.string.views_error_hint):text));
                return;
            }
            selected.remove(user.id);
            invited.add(user.id);
            sendNext(users,at+1);
        }));
    }

    private void endSending(String text) {
        isSending=false;
        sendBtn.setEnabled(true);
        showSelected();
        Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
    }

    private class PeopleAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position) instanceof Integer?R.layout.item_search_label:R.layout.item_invite_person;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,int layout) {
            return new RecyclerView.ViewHolder(getLayoutInflater().inflate(layout,parent,false)) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,int position) {
            View view=holder.itemView;
            Object row=rows.get(position);
            if(row instanceof Integer) {
                ((TextView)view).setText((Integer)row);
                return;
            }
            HNUser user=(HNUser)row;
            boolean isIn=inChat.contains(user.id);
            boolean isFree=!isIn&&!invited.contains(user.id);
            ((TextView)view.findViewById(R.id.invitePersonName)).setText("~"+user.nickname);
            loadIcon(view.findViewById(R.id.invitePersonIcon),user.icon);
            TextView status=view.findViewById(R.id.invitePersonStatus);
            status.setText(isIn?R.string.inv_status_in:R.string.inv_status_invited);
            status.setVisibility(isFree?View.GONE:View.VISIBLE);
            CheckBox check=view.findViewById(R.id.invitePersonCheck);
            check.setVisibility(isFree?View.VISIBLE:View.GONE);
            check.setChecked(selected.containsKey(user.id));
            view.setAlpha(isFree?1f:0.55f);
            view.setOnClickListener(isFree?(View v)->toggle(user):null);
            view.setClickable(isFree);
        }
    }
}
