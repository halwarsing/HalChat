package halwarsing.net.halchatandroid.main;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;

import java.util.Objects;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

public class JoinChatByLinkActivity extends AppCompatActivity {

    private ImageView iconChat;
    private TextView nameChat;
    private Button joinChatBtn;
    private TextView descChat;
    private LinearLayout chatInfoLL;
    private HalChat hc;
    private HCChat chat;
    private static final String TAG="JCBLA";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_join_chat_by_link);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        Toolbar toolbar=findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        Objects.requireNonNull(getSupportActionBar()).setDisplayShowTitleEnabled(false);

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        //Variables
        iconChat=findViewById(R.id.iconChat);
        nameChat=findViewById(R.id.nameChat);
        joinChatBtn=findViewById(R.id.joinChatBtn);
        descChat=findViewById(R.id.descChat);
        chatInfoLL=findViewById(R.id.chatInfoLL);

        //Get Info
        String chatId=getIntent().getStringExtra("chatId");
        String psw=getIntent().getStringExtra("psw");

        hc.chatGroupChats.getInfoChatOnline(Long.parseLong(chatId)).thenAccept(c->{
            if(c==null) {
                runOnUiThread(()->Toast.makeText(this,"Не удалось загрузить информацию о чате",Toast.LENGTH_SHORT).show());
                return;
            }
            this.chat=c;

            hc.hd.getFileById(c.icon).thenAccept(fileIcon->{
                new Handler(Looper.getMainLooper()).post(() -> {
                    if(isFinishing()||isDestroyed())return;
                    Glide.with(this)
                            .asDrawable()
                            .load(fileIcon)
                            .override(150, 150)
                            .placeholder(R.drawable.ic_robot)
                            .into(iconChat);
                });
            });

            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                nameChat.setText(c.name);

                if(c.description==null||c.description.isEmpty()) {
                    chatInfoLL.removeView(descChat);
                } else {
                    descChat.setText(c.description);
                }
            });
        });

        //OnClick
        joinChatBtn.setOnClickListener(v->{
            TaskExecutorManager.getInstance().submitDecryptChatActivity("enterChat:"+chatId,()->{
                runOnUiThread(()->joinChatBtn.setEnabled(false));
                hc.chatGroupChats.enterNewChatWithoutThread(Long.parseLong(chatId), psw,hc.hh.Str2Hash(psw,100,10,100000)).thenAccept(a->{
                    if (a) {
                        runOnUiThread(()->ChatActivity.openOverChatList(JoinChatByLinkActivity.this,Long.parseLong(chatId)));
                    } else {
                        runOnUiThread(()->{Toast.makeText(this, "Неправильный пароль", Toast.LENGTH_SHORT).show();joinChatBtn.setEnabled(true);});
                    }
                });
                return null;
            });
        });
    }
}