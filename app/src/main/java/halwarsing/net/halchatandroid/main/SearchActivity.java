package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.imageview.ShapeableImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMeet;
import halwarsing.net.halchatandroid.type.HNUser;

/* kind - строки поиска
0 - подпись раздела
1 - мой чат
2 - человек
3 - открытая группа
4 - сообщение
5 - «Ищем людей…» или «Людей ищем, когда есть связь»
6 - «Не нашли друга?»
*/

/* peopleState - поиск людей
0 - не искали или закончили
1 - ждём ответ
2 - нет связи
*/

//Поиск из списка чатов: мои чаты и сообщения на устройстве, люди HalNet и открытые группы HalChatMeet
public class SearchActivity extends AppCompatActivity {
    private static final String TAG="HCASEARCH";
    private static final int KIND_LABEL=0;
    private static final int KIND_CHAT=1;
    private static final int KIND_PERSON=2;
    private static final int KIND_GROUP=3;
    private static final int KIND_MESSAGE=4;
    private static final int KIND_LOADING=5;
    private static final int KIND_INVITE=6;
    private static final int PEOPLE_IDLE=0;
    private static final int PEOPLE_LOADING=1;
    private static final int PEOPLE_OFFLINE=2;
    //300 - пауза после ввода перед запросом на сервер, мс
    private static final long SEARCH_DELAY=300;
    private static final int MIN_QUERY=2;
    private static final int MAX_GROUPS=10;
    private static final int MAX_MESSAGES=50;
    //90 - предел запроса hcdir.searchPeople и hcmeet.list
    private static final int MAX_QUERY=90;
    //Сколько символов показать до совпадения в длинном сообщении
    private static final int SNIPPET_BEFORE=30;

    private HalChat hc;
    private HalChatMeet meet;
    private boolean pickChat;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable onlineSearch=this::searchOnline;

    //Results. Ответы прошлых запросов отбрасываются по searchSeq
    private String query="";
    private int searchSeq=0;
    private int peopleState=PEOPLE_IDLE;
    private final Map<Long,ChatInfoList> chats=new LinkedHashMap<>();
    private final List<HNUser> people=new ArrayList<>();
    private final List<HCMeet> groups=new ArrayList<>();
    private final List<HalChatGroupChats.LocalMessageText> messages=new ArrayList<>();
    private final List<Row> rows=new ArrayList<>();

    //Messages. messageTexts - расшифрованные сообщения, читаются из БД один раз за экран; scanned - сколько из них уже проверено
    private final List<HalChatGroupChats.LocalMessageText> messageTexts=new ArrayList<>();
    private Future<?> readFuture;
    private boolean isReadEnd=false;
    private boolean isScanning=false;
    private int scanned=0;

    //Views
    private RecyclerView list;
    private View hint,nothing,clearBtn;
    private final SearchAdapter adapter=new SearchAdapter();

    private static class Row {
        final int kind;
        final Object data;

        Row(int kind,Object data) {
            this.kind=kind;
            this.data=data;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_search);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.searchRoot),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        meet=new HalChatMeet(hc);
        pickChat=getIntent().getBooleanExtra("pickChat",false);

        list=findViewById(R.id.searchList);
        hint=findViewById(R.id.searchHint);
        nothing=findViewById(R.id.searchNothing);
        clearBtn=findViewById(R.id.searchClear);
        EditText input=findViewById(R.id.searchInput);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setItemAnimator(null);
        list.setAdapter(adapter);
        bindInvite(findViewById(R.id.searchHintInvite));

        findViewById(R.id.searchBack).setOnClickListener((View v)->finish());
        clearBtn.setOnClickListener((View v)->input.setText(""));
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                clearBtn.setVisibility(s.length()>0?View.VISIBLE:View.GONE);
                setQuery(HalLinks.parseNick(s.toString()));
            }
        });
        input.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(hc.isLogIn)loadChats();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(onlineSearch);
        if(readFuture!=null)readFuture.cancel(true);
        super.onDestroy();
    }

    //Search

    private void setQuery(String q) {
        if(q.equals(query))return;
        query=q;
        searchSeq++;
        handler.removeCallbacks(onlineSearch);
        people.clear();
        groups.clear();
        messages.clear();
        scanned=0;
        isScanning=false;
        peopleState=PEOPLE_IDLE;
        if(q.length()>=MIN_QUERY) {
            peopleState=PEOPLE_LOADING;
            handler.postDelayed(onlineSearch,SEARCH_DELAY);
            readMessages();
            scanMessages();
        }
        render();
        list.scrollToPosition(0);
    }

    private void loadChats() {
        TaskExecutorManager.getInstance().submitDecryptChatActivity("searchChats",()->{
            List<ChatInfoList> loaded=hc.chatGroupChats.getChatInfoList();
            loaded.sort((c1,c2)->Long.compare(c1.getSecTime(),c2.getSecTime()));
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                chats.clear();
                for(ChatInfoList chat:loaded)chats.put(chat.getUid(),chat);
                render();
            });
            return null;
        });
    }

    /**
     * Люди и открытые группы с сервера по текущему запросу
     *
     * @return void
     */
    private void searchOnline() {
        int seq=searchSeq;
        String q=query.substring(0,Math.min(query.length(),MAX_QUERY));
        hc.hcapi.searchPeople(q).whenComplete((res,error)->runOnUiThread(()->{
            if(seq!=searchSeq||!HalChatFunctionsLib.isAliveContext(this))return;
            peopleState=error==null?PEOPLE_IDLE:PEOPLE_OFFLINE;
            people.addAll(HNUser.listFromJson(res==null?null:res.optJSONArray("users"),hc.idUser));
            render();
        }));

        //Без подтверждённого возраста Meet отвечает ошибкой - раздела групп просто нет
        meet.list(q,"popular","chat",new ArrayList<>(),0,false,false).whenComplete((res,error)->runOnUiThread(()->{
            if(seq!=searchSeq||!HalChatFunctionsLib.isAliveContext(this)||!HalChatMeet.isOk(res))return;
            JSONArray meets=res.optJSONArray("meets");
            for(int i=0;meets!=null&&i<meets.length()&&groups.size()<MAX_GROUPS;i++) {
                JSONObject o=meets.optJSONObject(i);
                if(o==null)continue;
                HCMeet m=new HCMeet(o);
                if(m.isChat()&&!m.isGone)groups.add(m);
            }
            render();
        }));
    }

    /**
     * Читает и расшифровывает сообщения из БД в фоне, один раз за экран. Каждая пачка сразу проверяется по запросу
     *
     * @return void
     */
    private void readMessages() {
        if(readFuture!=null)return;
        readFuture=TaskExecutorManager.getInstance().submitDecryptChatActivity("searchMessages",()->{
            try {
                hc.chatGroupChats.readMessageTexts(batch->runOnUiThread(()->{
                    messageTexts.addAll(batch);
                    scanMessages();
                }));
            } catch(Exception e) {
                Log.e(TAG,"readMessages",e);
            }
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                isReadEnd=true;
                render();
            });
            return null;
        });
    }

    /**
     * Ищет запрос в ещё не проверенных messageTexts (в фоне), пока не наберётся MAX_MESSAGES. Вызывать из UI-потока
     *
     * @return void
     */
    private void scanMessages() {
        if(isScanning||query.length()<MIN_QUERY||messages.size()>=MAX_MESSAGES||scanned>=messageTexts.size())return;
        isScanning=true;
        int seq=searchSeq;
        int limit=MAX_MESSAGES-messages.size();
        String q=MessageSearch.normalizeQuery(query);
        List<HalChatGroupChats.LocalMessageText> part=new ArrayList<>(messageTexts.subList(scanned,messageTexts.size()));
        TaskExecutorManager.getInstance().submitDecryptChatActivity("searchScan",()->{
            List<HalChatGroupChats.LocalMessageText> found=new ArrayList<>();
            for(HalChatGroupChats.LocalMessageText m:part) {
                if(found.size()>=limit)break;
                if(MessageSearch.matchesNormalizedQuery(m.text,q))found.add(m);
            }
            runOnUiThread(()->{
                if(seq!=searchSeq||!HalChatFunctionsLib.isAliveContext(this))return;
                isScanning=false;
                scanned+=part.size();
                messages.addAll(found);
                if(!found.isEmpty()||isSearchEnd())render();
                scanMessages();
            });
            return null;
        });
    }

    private boolean isSearchEnd() {
        if(peopleState==PEOPLE_LOADING||query.length()<MIN_QUERY)return false;
        return messages.size()>=MAX_MESSAGES||(isReadEnd&&scanned>=messageTexts.size());
    }

    //Show

    /**
     * Собирает строки по разделам. Ничего не нашлось - блок searchNothing, пустой запрос - подсказка
     *
     * @return void
     */
    private void render() {
        rows.clear();
        String q=MessageSearch.normalizeQuery(query);
        if(!q.isEmpty()) {
            List<ChatInfoList> foundChats=new ArrayList<>();
            for(ChatInfoList chat:chats.values())if(MessageSearch.matchesNormalizedQuery(chat.getName(),q))foundChats.add(chat);
            addSection(R.string.cl_search_my_chats,KIND_CHAT,foundChats);
            if(peopleState==PEOPLE_IDLE) {
                addSection(R.string.cl_search_people,KIND_PERSON,people);
            } else {
                rows.add(new Row(KIND_LABEL,R.string.cl_search_people));
                rows.add(new Row(KIND_LOADING,null));
            }
            addSection(R.string.cl_search_groups,KIND_GROUP,groups);
            List<HalChatGroupChats.LocalMessageText> foundMessages=new ArrayList<>();
            for(HalChatGroupChats.LocalMessageText m:messages)if(chats.containsKey(m.chatId))foundMessages.add(m);
            addSection(R.string.cl_search_messages,KIND_MESSAGE,foundMessages);
        }
        boolean isNothing=!q.isEmpty()&&rows.isEmpty()&&isSearchEnd();
        if(!q.isEmpty())rows.add(new Row(KIND_INVITE,null));
        if(isNothing) {
            HalState.bind(nothing,R.drawable.ic_search,getString(R.string.cl_search_nothing,query),R.string.cl_search_nothing_hint,R.string.cl_search_invite_btn,R.drawable.ic_user_plus,
                    ()->InviteFriendsSheet.show(this,hc));
        }
        hint.setVisibility(q.isEmpty()?View.VISIBLE:View.GONE);
        nothing.setVisibility(isNothing?View.VISIBLE:View.GONE);
        list.setVisibility(q.isEmpty()||isNothing?View.GONE:View.VISIBLE);
        adapter.notifyDataSetChanged();
    }

    private void addSection(int label,int kind,List<?> items) {
        if(items.isEmpty())return;
        rows.add(new Row(KIND_LABEL,label));
        for(Object item:items)rows.add(new Row(kind,item));
    }

    private CharSequence mark(String text) {
        SpannableStringBuilder out=new SpannableStringBuilder(text);
        String q=MessageSearch.normalizeQuery(query);
        int at=text.toLowerCase(Locale.ROOT).indexOf(q);
        if(at>=0&&at+q.length()<=text.length()) {
            out.setSpan(new BackgroundColorSpan(ContextCompat.getColor(this,R.color.halSpaceMark)),at,at+q.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }

    /**
     * Текст сообщения в одну строку, начиная незадолго до совпадения: в строке поиска видно только две строки
     *
     * @param text Полный текст
     * @return Текст для строки
     */
    private String getSnippet(String text) {
        String line=text.replace('\n',' ');
        int start=line.toLowerCase(Locale.ROOT).indexOf(MessageSearch.normalizeQuery(query))-SNIPPET_BEFORE;
        return start<=0||start>=line.length()?line:"…"+line.substring(start);
    }

    private String formatDate(long time) {
        long ms=time*1000;
        if(DateUtils.isToday(ms))return DateUtils.formatDateTime(this,ms,DateUtils.FORMAT_SHOW_TIME);
        return DateUtils.getRelativeTimeSpanString(ms,System.currentTimeMillis(),DateUtils.DAY_IN_MILLIS,DateUtils.FORMAT_ABBREV_ALL).toString();
    }

    private void bindInvite(TextView view) {
        SpannableStringBuilder text=new SpannableStringBuilder(getString(R.string.cl_search_invite));
        int start=text.length();
        text.append(getString(R.string.cl_search_invite_link));
        text.setSpan(new ForegroundColorSpan(ContextCompat.getColor(this,R.color.halAccentText)),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new StyleSpan(Typeface.BOLD),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
        view.setOnClickListener((View v)->InviteFriendsSheet.show(this,hc));
    }

    private void loadIcon(ShapeableImageView view,String icon) {
        Glide.with(this).clear(view);
        view.setImageResource(R.drawable.ic_add_people);
        view.setTag(R.id.searchRowIcon,icon);
        if(icon==null||icon.isEmpty())return;
        hc.hd.getFileForView(icon).thenAccept(file->runOnUiThread(()->{
            if(file==null||!icon.equals(view.getTag(R.id.searchRowIcon))||!HalChatFunctionsLib.isAliveContext(this))return;
            Glide.with(this).load(file).override(150,150).placeholder(R.drawable.ic_add_people).into(view);
        })).exceptionally(error->{
            Log.e(TAG,"Unable to load icon "+icon,error);
            return null;
        });
    }

    //Open

    private void openChat(ChatInfoList chat) {
        if(pickChat) {
            setResult(RESULT_OK,new Intent().putExtra("uid",chat.getUid()).putExtra("name",chat.getName()));
            finish();
            return;
        }
        startActivity(MainActivity.getChatIntent(this,hc,chat.getUid(),chat.getName()));
    }

    private void openPerson(HNUser user) {
        startActivity(new Intent(this,CreatePrivateChatActivity.class).putExtra("toId",user.id).putExtra("autoStart",true));
    }

    private void openGroup(HCMeet m) {
        startActivity(new Intent(this,MeetDetailsActivity.class).putExtra("meet",m.json.toString()));
    }

    private void openMessage(HalChatGroupChats.LocalMessageText m) {
        Intent intent=new Intent(this,ChatActivity.class);
        intent.putExtra("uid",m.chatId);
        intent.putExtra("spaceUid",m.fromSpace);
        intent.putExtra("commentId",m.commentMsg);
        intent.putExtra("msgId",m.msgId);
        startActivity(intent);
    }

    private class SearchAdapter extends RecyclerView.Adapter<SearchAdapter.Holder> {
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
        public Holder onCreateViewHolder(@NonNull ViewGroup parent,int kind) {
            int layout=R.layout.item_search_row;
            if(kind==KIND_LABEL)layout=R.layout.item_search_label;
            else if(kind==KIND_MESSAGE)layout=R.layout.item_search_message;
            else if(kind==KIND_LOADING)layout=R.layout.item_search_loading;
            else if(kind==KIND_INVITE)layout=R.layout.item_search_invite;
            View view=getLayoutInflater().inflate(layout,parent,false);
            if(kind==KIND_PERSON) {
                ((ShapeableImageView)view.findViewById(R.id.searchRowIcon)).setShapeAppearanceModel(ChatListAdapter.ROUND_SHAPE);
            } else if(kind==KIND_GROUP) {
                Button open=view.findViewById(R.id.searchRowAction);
                open.setBackgroundResource(R.drawable.hal_btn_ghost);
                open.setTextColor(ContextCompat.getColor(SearchActivity.this,R.color.halText));
                open.setText(R.string.cl_search_open);
            }
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder,int position) {
            Row row=rows.get(position);
            if(row.kind==KIND_LABEL) {
                ((TextView)holder.itemView).setText((Integer)row.data);
            } else if(row.kind==KIND_CHAT) {
                ChatInfoList chat=(ChatInfoList)row.data;
                HalChatGroupChats.HCEncryptedMessage last=chat.getLastMessage();
                bindRow(holder,chat.getIcon(),chat.getName(),HalChatFunctionsLib.getMessagePreview(SearchActivity.this,last.msg,last.getMessage(hc)),false,()->openChat(chat));
            } else if(row.kind==KIND_PERSON) {
                HNUser user=(HNUser)row.data;
                bindRow(holder,user.icon,user.nickname,user.isBot?getString(R.string.cl_search_bot):"~"+user.nickname,true,()->openPerson(user));
            } else if(row.kind==KIND_GROUP) {
                HCMeet m=(HCMeet)row.data;
                bindRow(holder,m.icon,m.name,HalChatMeet.count(m.members,"участник","участника","участников"),true,()->openGroup(m));
            } else if(row.kind==KIND_MESSAGE) {
                bindMessage(holder,(HalChatGroupChats.LocalMessageText)row.data);
            } else if(row.kind==KIND_LOADING) {
                boolean offline=peopleState==PEOPLE_OFFLINE;
                holder.itemView.findViewById(R.id.searchLoadingSpin).setVisibility(offline?View.GONE:View.VISIBLE);
                ((TextView)holder.itemView.findViewById(R.id.searchLoadingText)).setText(offline?R.string.cl_search_people_offline:R.string.cl_search_people_loading);
            } else {
                bindInvite((TextView)holder.itemView);
            }
        }

        private void bindRow(Holder holder,String icon,String name,String sub,boolean hasAction,Runnable onOpen) {
            loadIcon(holder.itemView.findViewById(R.id.searchRowIcon),icon);
            ((TextView)holder.itemView.findViewById(R.id.searchRowName)).setText(mark(name));
            TextView subView=holder.itemView.findViewById(R.id.searchRowSub);
            subView.setText(sub);
            subView.setVisibility(sub==null||sub.isEmpty()?View.GONE:View.VISIBLE);
            View action=holder.itemView.findViewById(R.id.searchRowAction);
            action.setVisibility(hasAction?View.VISIBLE:View.GONE);
            action.setOnClickListener((View v)->onOpen.run());
            holder.itemView.setOnClickListener((View v)->onOpen.run());
        }

        private void bindMessage(Holder holder,HalChatGroupChats.LocalMessageText m) {
            ChatInfoList chat=chats.get(m.chatId);
            if(chat==null)return;
            loadIcon(holder.itemView.findViewById(R.id.searchMsgIcon),chat.getIcon());
            ((TextView)holder.itemView.findViewById(R.id.searchMsgChat)).setText(chat.getName());
            ((TextView)holder.itemView.findViewById(R.id.searchMsgDate)).setText(formatDate(m.time));
            holder.itemView.setOnClickListener((View v)->openMessage(m));
            TextView textView=holder.itemView.findViewById(R.id.searchMsgText);
            CharSequence text=mark(getSnippet(m.text));
            holder.message=m;
            textView.setText(text);
            if(chat.isPrivate())return;
            if(m.fromId==hc.idUser) {
                textView.setText(withNickname(hc.nickname,text));
                return;
            }
            CompletableFuture<HNUser> author=hc.hnUsers.getUserByUserId(m.fromId);
            if(author!=null)author.thenAccept(user->runOnUiThread(()->{
                if(user!=null&&holder.message==m)textView.setText(withNickname(user.nickname,text));
            }));
        }

        private CharSequence withNickname(String nickname,CharSequence text) {
            SpannableStringBuilder out=new SpannableStringBuilder("~"+nickname+": ");
            out.setSpan(new StyleSpan(Typeface.BOLD),0,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return out.append(text);
        }

        class Holder extends RecyclerView.ViewHolder {
            //Сообщение, которое сейчас в строке: ник автора может прийти, когда строка уже занята другим
            HalChatGroupChats.LocalMessageText message;

            Holder(@NonNull View itemView) {
                super(itemView);
            }
        }
    }
}
