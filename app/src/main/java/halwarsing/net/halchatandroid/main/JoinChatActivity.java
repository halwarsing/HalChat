package halwarsing.net.halchatandroid.main;

import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;

import java.util.Objects;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

//Страница для входа в существующий чат
public class JoinChatActivity extends AppCompatActivity {
    private final static String TAG="HCAJoinChat";
    private long chatUid;
    private HalChat hc;
    private HCChat chat;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        setContentView(R.layout.activity_join_chat);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
        Toolbar toolbar=findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        Objects.requireNonNull(getSupportActionBar()).setDisplayShowTitleEnabled(false);

        TextView titleMenu=findViewById(R.id.toolbar_title);
        titleMenu.setText(getIntent().getStringExtra("name"));
        findViewById(R.id.toolbar_scan).setVisibility(View.GONE);
        findViewById(R.id.toolbar_notification).setVisibility(View.GONE);

        chatUid=getIntent().getLongExtra("uid",-1);
        if (chatUid==-1) {
            Log.e(TAG,"No uid chat");
            finishAndRemoveTask();
            return;
        }

        chat=hc.chatGroupChats.getChatInfo(chatUid);

        if(chat==null) {
            Log.e(TAG,"No uid chat");
            finishAndRemoveTask();
            return;
        }

        //Variables
        Button enterButton=findViewById(R.id.buttonEnter);
        Button exitChatButton=findViewById(R.id.buttonExitChat);
        EditText inputPass=findViewById(R.id.editTextPassword);
        TextView nameChat=findViewById(R.id.nameChat);
        TextView descChat=findViewById(R.id.descChat);
        ImageView iconChat=findViewById(R.id.iconChat);
        LinearLayout chatInfoLL=findViewById(R.id.chatInfoLL);

        //Set Info Chat
        nameChat.setText(chat.name);
        if(chat.description==null||chat.description.isEmpty()) {
            chatInfoLL.removeView(descChat);
        } else {
            descChat.setText(chat.description);
        }
        hc.hd.getFileForView(chat.icon).thenAccept(file->runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            Glide.with(this)
                    .load(file)
                    .override(150, 150)
                    .placeholder(R.drawable.ic_add_people)
                    .into(iconChat);
        }));

        //Events
        HalLogin.onText(inputPass,()->showError(null));
        enterButton.setOnClickListener(v->{
            String password=inputPass.getText().toString();
            if(password.isEmpty())return;
            enterButton.setEnabled(false);
            //Проверка подходит ли пароль, если правильный, то входит в чат
            TaskExecutorManager.getInstance().submitChatSync("enterChat:"+chatUid,()->{
                String origPassword=hc.hh.Str2Hash(password,100,10,100000);
                hc.chatGroupChats.enterChatWithoutThread(chatUid, origPassword,hc.hh.Str2Hash(origPassword,100,10,100000)).whenComplete((result,error)->runOnUiThread(()->{
                    if(!HalChatFunctionsLib.isAliveContext(this))return;
                    enterButton.setEnabled(true);
                    if(error!=null) {
                        Log.e(TAG,"enterChat",error);
                        showError(getString(R.string.views_error_hint));
                    } else if(result.isOk()) {
                        ChatActivity.openOverChatList(this,chatUid);
                    } else {
                        showError(result.getError(this));
                    }
                }));
                return null;
            });
        });

        exitChatButton.setOnClickListener((View v)->askExit());
    }

    private void askExit() {
        //Для личного чата exitChat спрашивает сам, вернуться в него по ссылке нельзя
        if(chat.isPrivate()) {
            ChatMenu.exitChat(this,hc,chatUid);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.jc_exit_q)
                .setMessage(R.string.jc_exit_text)
                .setPositiveButton(R.string.exit_chat_menu,(d,w)->ChatMenu.exitChat(this,hc,chatUid))
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }

    /**
     * Ошибка под полем пароля
     *
     * @param text Текст, null - убрать ошибку
     * @return void
     */
    private void showError(String text) {
        TextView error=findViewById(R.id.joinChatError);
        findViewById(R.id.editTextPassword).setBackgroundResource(text==null?R.drawable.hal_input:R.drawable.hal_input_error);
        error.setVisibility(text==null?View.GONE:View.VISIBLE);
        error.setText(text);
    }
}
