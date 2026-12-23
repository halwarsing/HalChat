package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.Objects;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HNUser;

public class UserActivity extends AppCompatActivity {
    private long userId;
    private HalChat hc;
    private HNUser user;
    private static final String TAG="USERAct";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ImageButton buttonBack;
        Button createChatUser;
        ImageView chatUserIcon;
        TextView chatUserNickname;

        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_chat_user);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        Toolbar toolbar=findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        Objects.requireNonNull(getSupportActionBar()).setDisplayShowTitleEnabled(false);

        userId=getIntent().getLongExtra("uid",-1);
        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        /*Cursor userCursor=hc.chatUsers.getCursorByUserId(userId);
        user=hc.chatUsers.getChatUserFromCursor(userCursor);
        userCursor.close();*/
        buttonBack=findViewById(R.id.toolbar_back);
        createChatUser=findViewById(R.id.buttonCreateChatUser);
        chatUserIcon=findViewById(R.id.chat_user_icon);
        chatUserNickname=findViewById(R.id.chat_user_nickname);

        hc.hnUsers.getUserByUserId(userId).thenAccept(hnuser-> runOnUiThread(() -> {
            if(hnuser==null||isFinishing()||isDestroyed())return;
            user=hnuser;
            chatUserNickname.setText(user.nickname);
            HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,user.icon,chatUserIcon);
        }));




        buttonBack.setOnClickListener((View v)->{
            if(!isTaskRoot()) {
                finish();
            } else {
                Intent intent=new Intent(UserActivity.this,MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                finish();
            }
            overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
        });

        createChatUser.setOnClickListener((View v)->{
            Intent intent=new Intent(UserActivity.this,CreatePrivateChatActivity.class);
            intent.putExtra("toId",userId);
            startActivity(intent);
        });

        //Звонок идёт без личного чата; в своём профиле кнопки нет
        TextView chatUserId=findViewById(R.id.chatUserId);
        chatUserId.setText(getString(R.string.call_user_id,userId));
        chatUserId.setVisibility(View.VISIBLE);
        if(userId!=hc.idUser) {
            Button callUser=findViewById(R.id.buttonCallUser);
            callUser.setVisibility(View.VISIBLE);
            callUser.setOnClickListener((View v)->CallActivity.startCall(this,userId,user==null?null:user.nickname));
        }
    }
}