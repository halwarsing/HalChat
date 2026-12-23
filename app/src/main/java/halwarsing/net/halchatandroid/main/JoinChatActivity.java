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
import android.widget.Toast;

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
        HalLogin.onText(inputPass,()->showError(0));
        enterButton.setOnClickListener(v->{
            String password=inputPass.getText().toString();
            if(password.isEmpty())return;
            enterButton.setEnabled(false);
            //Проверка подходит ли пароль, если правильный, то входит в чат
            TaskExecutorManager.getInstance().submitChatSync("enterChat:"+chatUid,()->{
                String origPassword=hc.hh.Str2Hash(password,100,10,100000);
                hc.chatGroupChats.enterChatWithoutThread(chatUid, origPassword,hc.hh.Str2Hash(origPassword,100,10,100000)).whenComplete((isOk,error)->runOnUiThread(()->{
                    if(!HalChatFunctionsLib.isAliveContext(this))return;
                    enterButton.setEnabled(true);
                    if(error!=null) {
                        Log.e(TAG,"enterChat",error);
                        showError(R.string.views_error_hint);
                    } else if(isOk) {
                        ChatActivity.openOverChatList(this,chatUid);
                    } else {
                        showError(R.string.join_psw_wrong);
                    }
                }));
                return null;
            });
        });

        exitChatButton.setOnClickListener((View v)->new AlertDialog.Builder(this)
                .setTitle(R.string.jc_exit_q)
                .setMessage(R.string.jc_exit_text)
                .setPositiveButton(R.string.exit_chat_menu,(d,w)->exitChat())
                .setNegativeButton(R.string.hdw_no,null)
                .show());
    }

    /**
     * Ошибка под полем пароля
     *
     * @param text Строка, 0 - убрать ошибку
     * @return void
     */
    private void showError(int text) {
        TextView error=findViewById(R.id.joinChatError);
        findViewById(R.id.editTextPassword).setBackgroundResource(text==0?R.drawable.hal_input:R.drawable.hal_input_error);
        error.setVisibility(text==0?View.GONE:View.VISIBLE);
        if(text!=0)error.setText(text);
    }

    private void exitChat() {
        hc.chatGroupChats.exitChat(chatUid).whenComplete((isOk,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error==null&&isOk) {
                startActivity(MainActivity.getChatListIntent(this));
                finish();
            } else {
                Toast.makeText(this,"Не получилось выйти из чата",Toast.LENGTH_SHORT).show();
            }
        }));
    }
}
