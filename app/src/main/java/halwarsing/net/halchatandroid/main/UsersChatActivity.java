package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCUser;

//Участники чата: админы, участники, приглашённые. Нажатие - панель участника
public class UsersChatActivity extends AppCompatActivity {
    private static final String TAG="UCA";
    private static final long REFRESH_INTERVAL=60_000L;

    private HalChat hc;
    private HCChat chat;
    private long chatId;
    private List<HCUser> users=new ArrayList<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=this::loadUsers;
    private boolean isVisible=false;

    private UserChatAdapter adapter;
    private View searchBox;
    private EditText searchInput;
    private OnBackPressedCallback closeSearch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_users_chat);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        chatId=getIntent().getLongExtra("uid",-1);
        chat=hc.isLogIn?hc.chatGroupChats.getChatInfo(chatId):null;
        if(chat==null) {
            finish();
            return;
        }

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        //Меню как в чате: настройки, уведомления, выйти
        View menuBtn=findViewById(R.id.toolbar_menu);
        menuBtn.setVisibility(hc.chatGroupChats.isChatAdmin(chatId)?View.VISIBLE:View.GONE);
        menuBtn.setOnClickListener((View v)->ChatMenu.show(this,hc,chatId,menuBtn,0,null,null));

        View invitePanel=findViewById(R.id.invite_panel);
        invitePanel.setVisibility(chat.isPrivate()?View.GONE:View.VISIBLE);
        invitePanel.setOnClickListener((View v)->open(new Intent(this,InviteChatActivity.class).putExtra("uid",chatId)));

        RecyclerView list=findViewById(R.id.users_recycler_view);
        adapter=new UserChatAdapter(this,hc);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        //Search
        searchBox=findViewById(R.id.usersSearchBox);
        searchInput=findViewById(R.id.usersSearchInput);
        closeSearch=new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                showSearch(false);
            }
        };
        getOnBackPressedDispatcher().addCallback(this,closeSearch);
        findViewById(R.id.usersSearch).setOnClickListener((View v)->showSearch(true));
        findViewById(R.id.usersSearchClose).setOnClickListener((View v)->showSearch(false));
        HalLogin.onText(searchInput,this::showUsers);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if(searchInput!=null&&searchInput.length()>0)showSearch(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        isVisible=true;
        if(!isFinishing())loadUsers();
    }

    @Override
    protected void onPause() {
        isVisible=false;
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    //Пока экран открыт, повторяется раз в REFRESH_INTERVAL: «В сети» устаревает
    private void loadUsers() {
        handler.removeCallbacks(refresh);
        if(isVisible)handler.postDelayed(refresh,REFRESH_INTERVAL);
        hc.chatUsers.getChatUsers(chatId).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(res==null) {
                Log.e(TAG,"Unable to load chat users",error);
                if(users.isEmpty())Toast.makeText(this,R.string.views_error_hint,Toast.LENGTH_SHORT).show();
                return;
            }
            users=res;
            showUsers();
        }));
    }

    /**
     * Раскладывает участников по группам. При поиске - только подходящие по нику
     *
     * @return void
     */
    private void showUsers() {
        String query=HalLinks.parseNick(searchInput.getText().toString()).toLowerCase(Locale.ROOT);
        List<Object> admins=new ArrayList<>(),members=new ArrayList<>(),invited=new ArrayList<>();
        int count=0;
        for(HCUser user:users) {
            if(user.isJoin)count++;
            if(!user.user.nickname.toLowerCase(Locale.ROOT).contains(query))continue;
            (!user.isJoin?invited:isAdmin(user)?admins:members).add(user);
        }
        List<Object> rows=new ArrayList<>();
        addGroup(rows,R.string.uc_admins,admins);
        addGroup(rows,R.string.uc_members,members);
        addGroup(rows,R.string.uc_invited,invited);
        adapter.setRows(rows);
        if(count>0)((TextView)findViewById(R.id.usersTitle)).setText(getString(R.string.uc_title,count));
    }

    private static void addGroup(List<Object> rows,int label,List<Object> group) {
        if(group.isEmpty())return;
        rows.add(label);
        rows.addAll(group);
    }

    private void showSearch(boolean isShow) {
        searchBox.setVisibility(isShow?View.VISIBLE:View.GONE);
        closeSearch.setEnabled(isShow);
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(isShow) {
            searchInput.requestFocus();
            imm.showSoftInput(searchInput,InputMethodManager.SHOW_IMPLICIT);
        } else {
            searchInput.setText("");
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(),0);
        }
    }

    //Member

    protected static String getNick(HCUser user) {
        return "~"+user.user.nickname;
    }

    protected boolean isOwner(HCUser user) {
        return user.isOwner||chat.fromMe&&user.toId==hc.idUser;
    }

    protected boolean isAdmin(HCUser user) {
        return user.permissions!=0||isOwner(user);
    }

    /**
     * Панель участника: роль, «Написать», «Профиль». Владельцу - ещё права и исключение, админу - исключение обычных участников
     *
     * @param user Участник
     * @return void
     */
    protected void showMember(HCUser user) {
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        sheet.setContentView(R.layout.sheet_chat_member);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        ((TextView)sheet.findViewById(R.id.memberName)).setText(getNick(user));
        String role=getString(!user.isJoin?R.string.uc_waiting:isOwner(user)?R.string.uc_role_owner:isAdmin(user)?R.string.uc_role_admin:R.string.uc_role_member);
        ((TextView)sheet.findViewById(R.id.memberMeta)).setText(user.isJoin&&user.joined>0?getString(R.string.uc_member_since,role,DateFormat.format("dd.MM.yyyy",user.joined*1000L)):role);
        HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,user.user.icon,sheet.findViewById(R.id.memberAvatar));
        //Приглашённому, который ещё не вошёл, сервер права не меняет и не исключает
        boolean canManage=hc.chatGroupChats.canManageChat(chat)&&user.isJoin&&!isOwner(user)&&(chat.fromMe||!isAdmin(user));
        sheet.findViewById(R.id.memberAdminActions).setVisibility(canManage?View.VISIBLE:View.GONE);
        sheet.findViewById(R.id.memberMakeAdmin).setVisibility(chat.fromMe?View.VISIBLE:View.GONE);
        int permissions=isAdmin(user)?0:1;
        ((TextView)sheet.findViewById(R.id.memberMakeAdminText)).setText(permissions==1?R.string.uc_make_admin:R.string.uc_remove_admin);
        ((TextView)sheet.findViewById(R.id.memberMakeAdminDesc)).setText(permissions==1?R.string.uc_make_admin_desc:R.string.uc_remove_admin_desc);
        sheet.findViewById(R.id.memberMakeAdmin).setOnClickListener((View v)->{
            sheet.dismiss();
            manage(hc.chatUsers.changeUserPermissions(chatId,user.toId,permissions),()->hc.chatGroupChats.setUserPermissions(chatId,user.toId,permissions));
        });
        sheet.findViewById(R.id.memberKick).setOnClickListener((View v)->{
            sheet.dismiss();
            askKick(user);
        });

        View writeBtn=sheet.findViewById(R.id.memberWrite);
        writeBtn.setVisibility(user.toId==hc.idUser?View.GONE:View.VISIBLE);
        //Личный чат уже есть - CreatePrivateChatActivity сразу откроет его
        writeBtn.setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,CreatePrivateChatActivity.class).putExtra("toId",user.toId));
        });
        sheet.findViewById(R.id.memberProfile).setOnClickListener((View v)->{
            sheet.dismiss();
            open(new Intent(this,ChatUserActivity.class).putExtra("uid",user.toId));
        });
        sheet.show();
    }

    private void askKick(HCUser user) {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.uc_kick_q,getNick(user)))
                .setMessage(R.string.uc_kick_text)
                .setPositiveButton(R.string.uc_kick_btn,(d,w)->manage(hc.chatUsers.deleteUser(chatId,user.toId),()->{
                    hc.chatGroupChats.deleteChatUser(chatId,user.toId);
                    Toast.makeText(this,getString(R.string.uc_kicked,getNick(user)),Toast.LENGTH_SHORT).show();
                }))
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }

    /**
     * Ждёт ответа на действие с участником и обновляет список
     *
     * @param future Запрос
     * @param onOk Что сделать при успехе, в UI-потоке
     * @return void
     */
    private void manage(CompletableFuture<JSONObject> future,Runnable onOk) {
        future.whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
                Log.e(TAG,"manage: "+res,error);
                String text=res==null?"":res.optString("error");
                Toast.makeText(this,text.isEmpty()?getString(R.string.views_error_hint):text,Toast.LENGTH_SHORT).show();
                return;
            }
            onOk.run();
            loadUsers();
        }));
    }

    private void open(Intent intent) {
        startActivity(intent);
        overridePendingTransition(R.anim.slide_in_down,R.anim.stay);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
    }
}
