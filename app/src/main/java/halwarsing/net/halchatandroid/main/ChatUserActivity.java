package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HNUser;

//Профиль человека: ник, ID, «Написать» и «Позвонить». Из участников чата, «Кто смотрел», голосового
public class ChatUserActivity extends AppCompatActivity {
    private long userId;
    private HalChat hc;
    private HNUser user;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_chat_user);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        userId=getIntent().getLongExtra("uid",-1);
        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }

        ImageView icon=findViewById(R.id.chat_user_icon);
        TextView nickname=findViewById(R.id.chat_user_nickname);
        hc.hnUsers.getUserByUserId(userId).thenAccept(hnuser->runOnUiThread(()->{
            if(hnuser==null||!HalChatFunctionsLib.isAliveContext(this))return;
            user=hnuser;
            nickname.setText("~"+user.nickname);
            HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,user.icon,icon);
        }));

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());

        TextView chatUserId=findViewById(R.id.chatUserId);
        chatUserId.setText(getString(R.string.call_user_id,userId));
        chatUserId.setVisibility(View.VISIBLE);

        //Звонок идёт без личного чата; в своём профиле кнопок нет
        boolean isMe=userId==hc.idUser;
        Button writeBtn=findViewById(R.id.buttonCreateChatUser);
        writeBtn.setVisibility(isMe?View.GONE:View.VISIBLE);
        writeBtn.setOnClickListener((View v)->startActivity(new Intent(this,CreatePrivateChatActivity.class).putExtra("toId",userId)));
        Button callBtn=findViewById(R.id.buttonCallUser);
        callBtn.setVisibility(isMe?View.GONE:View.VISIBLE);
        callBtn.setOnClickListener((View v)->CallActivity.startCall(this,userId,user==null?null:user.nickname));
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
    }
}
