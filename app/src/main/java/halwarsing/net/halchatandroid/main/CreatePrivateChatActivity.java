package halwarsing.net.halchatandroid.main;

import android.content.Intent;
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

import org.json.JSONException;
import org.json.JSONObject;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.encryption.RSAEncryptor;

//Новый личный чат, как createPrivateChat.php на вебе: пароль создаётся сам, свой можно задать отдельно
public class CreatePrivateChatActivity extends AppCompatActivity {
    private final static String TAG="CreatePrivateChatAct";
    private HalChat hc;
    private long toId;
    private Button startBtn,customBtn;
    private boolean isCreating=false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        setContentView(R.layout.activity_create_private_chat);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        toId=getIntent().getLongExtra("toId",-1);

        if(hc.chatGroupChats.hasPrivateChat(toId)) {
            Intent intent=new Intent(CreatePrivateChatActivity.this,ChatActivity.class);
            intent.putExtra("uid",hc.chatGroupChats.getPrivateChat(toId));
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
            finish();
            return;
        }

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        startBtn=findViewById(R.id.privateChatStart);
        customBtn=findViewById(R.id.privateChatCustom);

        //Пока пользователь не загрузился - ID вместо ника
        TextView nickname=findViewById(R.id.privateChatText);
        nickname.setText(getString(R.string.call_user_id,toId));
        hc.hnUsers.getUserByUserId(toId).thenAccept(user->{
            if(user==null)return;
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                nickname.setText("~"+user.nickname);
                HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,user.icon,(ImageView)findViewById(R.id.privateChatAvatar));
            });
        });

        startBtn.setOnClickListener((View v)->startPrivateChat(HalChatFunctionsLib.generateChatPassword()));
        customBtn.setOnClickListener((View v)->HalChatFunctionsLib.showChatPasswordDialog(this,R.string.private_chat_start,this::startPrivateChat));

        //«Написать» в поиске: чат с авто-паролем сразу, без второго нажатия. При ошибке кнопки остаются для повтора
        if(savedInstanceState==null&&getIntent().getBooleanExtra("autoStart",false))startPrivateChat(HalChatFunctionsLib.generateChatPassword());
    }

    /**
     * Создаёт личный чат с паролем и открывает его. Если личный чат уже есть (errorCode 4 с chatUID), открывает его
     *
     * @param passwordText Пароль чата (авто или свой)
     * @return void
     */
    private void startPrivateChat(String passwordText) {
        if(isCreating)return;
        setCreating(true);

        String p=hc.hh.Str2Hash(passwordText,100,10);
        String hashP=hc.hh.Str2Hash(p,100,10);
        String encP=RSAEncryptor.encryptPassword(p);
        Log.d(TAG,"Start create chat");
        TaskExecutorManager.getInstance().submitSend("createPrivateChat:"+toId,()->{
            try {
                JSONObject postData=new JSONObject();
                postData.put("password",encP);
                postData.put("hashPassword",hashP);
                postData.put("userId",toId);
                hc.hcapi.apiReq("createPrivateChat",postData).thenAccept(res->{
                    try {
                        int errorCode=res.getInt("errorCode");
                        if(errorCode==0) {
                            Log.d(TAG,"Successful create private chat");
                            toast("Подождите, идёт загрузка чата...");
                            long chatId=res.getLong("chatUID");
                            hc.chatGroupChats.addChat(chatId,p).thenAccept(n->{
                                hc.chatGroupChats.setPasswordChat(chatId,p);
                                runOnUiThread(()->ChatActivity.openOverChatList(CreatePrivateChatActivity.this,chatId));
                            });
                        } else if(errorCode==4&&res.has("chatUID")) {
                            openExistingChat(res.getLong("chatUID"));
                        } else {
                            Log.e(TAG,"Error create private chat: "+errorCode+";"+res.getString("error"));
                            toast(res.optString("error","Ошибка: чат не создан"));
                            runOnUiThread(()->setCreating(false));
                        }
                    } catch (Exception e) {
                        runOnUiThread(()->setCreating(false));
                        Log.e(TAG,"createPrivateChat",e);
                    }
                }).exceptionally(error->{
                    //Нет сети или сервер не ответил: кнопки возвращаем, чтобы можно было повторить
                    Log.e(TAG,"createPrivateChat",error);
                    toast("Нет связи с сервером, чат не создан");
                    runOnUiThread(()->setCreating(false));
                    return null;
                });
            } catch (JSONException e) {
                Log.e(TAG, "Failed to fetch HalChat API", e);
                runOnUiThread(()->setCreating(false));
            }
            return null;
        });
    }

    /**
     * Личный чат с этим человеком уже есть на сервере: открывает его, если пароль есть на устройстве, иначе список чатов
     *
     * @param chatId UID чата
     * @return void
     */
    private void openExistingChat(long chatId) {
        runOnUiThread(()->{
            if(hc.chatGroupChats.hasPasswordChat(chatId)) {
                ChatActivity.openOverChatList(this,chatId);
            } else {
                Toast.makeText(this,"Личный чат уже есть, он появится в списке чатов",Toast.LENGTH_SHORT).show();
                hc.chatGroupChats.checkChats();
                startActivity(MainActivity.getChatListIntent(this));
                finish();
            }
        });
    }

    private void setCreating(boolean creating) {
        isCreating=creating;
        startBtn.setEnabled(!creating);
        customBtn.setEnabled(!creating);
    }

    private void toast(String text) {
        runOnUiThread(()->Toast.makeText(this,text,Toast.LENGTH_SHORT).show());
    }
}
