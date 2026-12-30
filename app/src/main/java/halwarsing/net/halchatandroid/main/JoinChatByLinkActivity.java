package halwarsing.net.halchatandroid.main;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.textfield.TextInputEditText;

import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

//Открыли приглашение: превью чата и вход по паролю из ссылки или введённому вручную
public class JoinChatByLinkActivity extends AppCompatActivity {
    private static final String TAG="JCBLA";

    private HalChat hc;
    //-1 - ещё не известен: в ссылке /join/ только linkId, uid приходит с getChat
    private long chatId;
    private String linkId;
    //Голосовое из ссылки /call/, null - приглашение только в чат
    private String voiceId;
    //Пароль из ссылки (уже хэш), null - вводит человек
    private String psw;

    //Views
    private Button joinBtn;
    private View chatInfo,pswBlock,e2ee,state;
    private TextView pswError;
    private TextInputEditText pswInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_join_chat_by_link);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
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

        joinBtn=findViewById(R.id.joinChatBtn);
        chatInfo=findViewById(R.id.chatInfoLL);
        pswBlock=findViewById(R.id.joinPswBlock);
        pswError=findViewById(R.id.joinPswError);
        pswInput=findViewById(R.id.joinPsw);
        e2ee=findViewById(R.id.joinE2ee);
        state=findViewById(R.id.joinState);
        findViewById(R.id.joinClose).setOnClickListener((View v)->finish());
        findViewById(R.id.joinLater).setOnClickListener((View v)->finish());

        psw=getIntent().getStringExtra("psw");
        if(psw!=null&&psw.isEmpty())psw=null;
        chatId=parseChatId(getIntent().getStringExtra("chatId"));
        linkId=getIntent().getStringExtra("linkId");
        voiceId=getIntent().getStringExtra("voiceId");
        if(chatId==-1&&linkId==null) {
            showNotFound();
            return;
        }
        if(!openIfJoined())loadChat();
    }

    private boolean openIfJoined() {
        if(chatId==-1||!hc.chatGroupChats.hasPasswordChat(chatId))return false;
        ChatActivity.openOverChatList(this,chatId,voiceId);
        finish();
        return true;
    }

    private static long parseChatId(String id) {
        try {
            return id==null?-1:Long.parseLong(id);
        } catch(NumberFormatException e) {
            return -1;
        }
    }

    private void loadChat() {
        chatInfo.setVisibility(View.INVISIBLE);
        state.setVisibility(View.GONE);
        joinBtn.setEnabled(false);
        CompletableFuture<HCChat> request=chatId==-1?hc.chatGroupChats.getInfoChatByLinkId(linkId):hc.chatGroupChats.getInfoChatOnline(chatId);
        request.whenComplete((chat,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null) {
                Log.e(TAG,"getChat",error);
                showState();
                HalState.bind(state,R.drawable.ic_call_no_net,getString(R.string.views_error),R.string.views_error_hint,R.string.views_retry,R.drawable.ic_space_retry,this::loadChat);
            } else if(chat==null) {
                showNotFound();
            } else {
                chatId=chat.chatUID;
                if(!openIfJoined())showChat(chat);
            }
        }));
    }

    private void showChat(HCChat chat) {
        chatInfo.setVisibility(View.VISIBLE);
        ((TextView)findViewById(R.id.nameChat)).setText(chat.name);
        ((TextView)findViewById(R.id.joinMeta)).setText(chat.chatType==2?R.string.join_type_channel:R.string.join_type_group);
        TextView desc=findViewById(R.id.descChat);
        desc.setText(chat.description);
        desc.setVisibility(chat.description==null||chat.description.isEmpty()?View.GONE:View.VISIBLE);
        pswBlock.setVisibility(psw==null?View.VISIBLE:View.GONE);
        e2ee.setVisibility(psw==null?View.GONE:View.VISIBLE);
        joinBtn.setText(voiceId==null?R.string.join_by_link_btn:R.string.join_voice_btn);
        joinBtn.setEnabled(true);
        joinBtn.setOnClickListener((View v)->join());

        ImageView icon=findViewById(R.id.iconChat);
        if(chat.icon==null||chat.icon.isEmpty())return;
        hc.hd.getFileForView(chat.icon).thenAccept(file->runOnUiThread(()->{
            if(file==null||!HalChatFunctionsLib.isAliveContext(this))return;
            Glide.with(this).load(file).override(240,240).placeholder(R.drawable.ic_add_people).into(icon);
        }));
    }

    private void showState() {
        chatInfo.setVisibility(View.GONE);
        pswBlock.setVisibility(View.GONE);
        e2ee.setVisibility(View.GONE);
        state.setVisibility(View.VISIBLE);
        findViewById(R.id.joinLater).setVisibility(View.GONE);
        joinBtn.setEnabled(true);
        joinBtn.setText(R.string.join_home);
        joinBtn.setOnClickListener((View v)->finish());
    }

    private void showNotFound() {
        showState();
        HalState.bind(state,R.drawable.ic_link,getString(R.string.join_not_found),R.string.join_not_found_text,0,0,null);
    }

    private void showNotInvited() {
        showState();
        HalState.bind(state,R.drawable.ic_lock,getString(R.string.join_not_invited),R.string.join_not_invited_text,0,0,null);
    }

    /**
     * Вступает в чат. Пароль сохраняется на устройстве, если сервер его принял
     *
     * @return void
     */
    private void join() {
        String typed=pswInput.getText()==null?"":pswInput.getText().toString();
        if(psw==null&&typed.isEmpty()) {
            pswInput.requestFocus();
            return;
        }
        joinBtn.setEnabled(false);
        pswError.setVisibility(View.GONE);
        TaskExecutorManager.getInstance().submitDecryptChatActivity("enterChat:"+chatId,()->{
            String password=psw==null?hc.hh.Str2Hash(typed,100,10):psw;
            hc.chatGroupChats.enterNewChatWithoutThread(chatId,password,hc.hh.Str2Hash(password,100,10)).thenAccept(result->runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                if(result.isOk()) {
                    ChatActivity.openOverChatList(this,chatId,voiceId);
                    return;
                }
                if(result.errorCode==5) {
                    showNotInvited();
                    return;
                }
                joinBtn.setEnabled(true);
                if(result.errorCode==3) {
                    //Пароль из ссылки не подошёл: дальше человек вводит его сам
                    psw=null;
                    e2ee.setVisibility(View.GONE);
                    pswBlock.setVisibility(View.VISIBLE);
                }
                String error=result.getError(this);
                //Пароль из ссылки ещё может подойти, поля для ошибки на экране нет
                if(psw!=null) {
                    Toast.makeText(this,error,Toast.LENGTH_LONG).show();
                    return;
                }
                pswError.setText(error);
                pswError.setVisibility(View.VISIBLE);
            }));
            return null;
        });
    }
}
