package halwarsing.net.halchatandroid.main;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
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

//Вход по почте и паролю
public class AuthActivity extends AppCompatActivity {
    private static final String TAG="HCAAUTH";
    private static final String RECOVERY_URL="https://halwarsing.net/recoveryPassword";
    //5 - у аккаунта уже 10 сессий
    private static final int ERROR_SESSIONS=5;
    //6 - слишком много попыток, пароль мог быть верным
    private static final int ERROR_LIMIT=6;

    private HalChat hc;
    private EditText emailInput,passwordInput;
    private TextView errorText,resetNote;
    private Button authButton;
    private boolean isSending=false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_auth);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        emailInput=findViewById(R.id.editTextEmail);
        passwordInput=findViewById(R.id.editTextPassword);
        errorText=findViewById(R.id.authError);
        authButton=findViewById(R.id.authButton);
        resetNote=findViewById(R.id.authReset);
        resetNote.setOnClickListener((View v)->openRecovery());

        findViewById(R.id.authQr).setOnClickListener((View v)->startActivity(new Intent(this,QrLoginActivity.class)));
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        findViewById(R.id.authForgot).setOnClickListener((View v)->openRecovery());
        //Открытая раньше регистрация поднимается с заполненными полями
        findViewById(R.id.authToReg).setOnClickListener((View v)->startActivity(new Intent(this,RegActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        authButton.setOnClickListener((View v)->logIn());
        HalLogin.onText(emailInput,this::onFieldChanged);
        HalLogin.onText(passwordInput,this::onFieldChanged);
        updateButton();
    }

    private void onFieldChanged() {
        showError(null);
        resetNote.setVisibility(View.GONE);
        updateButton();
    }

    private void updateButton() {
        authButton.setText(isSending?R.string.auth_wait:R.string.auth_btn);
        authButton.setEnabled(!isSending&&!emailInput.getText().toString().trim().isEmpty()&&passwordInput.length()>0);
    }

    /**
     * Ошибка под паролем
     *
     * @param text Текст или null, чтобы убрать
     * @return void
     */
    private void showError(String text) {
        errorText.setText(text);
        errorText.setVisibility(text==null?View.GONE:View.VISIBLE);
        passwordInput.setBackgroundResource(text==null?R.drawable.hal_input:R.drawable.hal_input_error);
    }

    private void openRecovery() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(RECOVERY_URL)));
        } catch(ActivityNotFoundException e) {
            Log.e(TAG,"openRecovery",e);
        }
    }

    private void logIn() {
        if(isSending)return;
        JSONObject params=new JSONObject();
        try {
            params.put("email",emailInput.getText().toString().trim());
        } catch(JSONException e) {
            Log.e(TAG,"auth",e);
        }
        isSending=true;
        onFieldChanged();
        HalLogin.request(hc,"auth",params,passwordInput.getText().toString()).whenComplete((data,error)->{
            int code=data==null?-1:data.optInt("errorCode",-1);
            //Без uid сервер не создал сессию: их уже 10
            boolean isSessions=code==ERROR_SESSIONS||code==0&&data.isNull("uid");
            if(code==0&&!isSessions&&HalLogin.enter(this,hc,data))return;
            Log.e(TAG,"auth: "+code,error);
            boolean isReset=data!=null&&data.optInt("isReset")==1;
            runOnUiThread(()->onLogInError(code,isSessions,isReset,data==null?"":data.optString("error")));
        });
    }

    private void onLogInError(int code,boolean isSessions,boolean isReset,String text) {
        if(!HalChatFunctionsLib.isAliveContext(this))return;
        isSending=false;
        updateButton();
        if(isSessions) {
            showError(getString(R.string.auth_err_sessions));
        } else if(code<=0||code>=400) {
            //Нет ответа, HTTP-ошибка или не удалось сохранить вход
            Toast.makeText(this,code==0?R.string.views_error_hint:R.string.auth_err_net,Toast.LENGTH_SHORT).show();
        } else if(isReset) {
            passwordInput.setText("");
            resetNote.setVisibility(View.VISIBLE);
            //Плашка вверху формы, при открытой клавиатуре её может быть не видно
            resetNote.post(()->resetNote.requestRectangleOnScreen(new Rect(0,0,resetNote.getWidth(),resetNote.getHeight())));
        } else {
            if(code!=ERROR_LIMIT)passwordInput.setText("");
            showError(text.isEmpty()?getString(R.string.auth_err_wrong):text);
        }
    }
}
