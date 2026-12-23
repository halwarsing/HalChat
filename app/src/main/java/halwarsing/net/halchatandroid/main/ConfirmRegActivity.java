package halwarsing.net.halchatandroid.main;

import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

import halwarsing.net.halchatandroid.R;

//Код из письма после регистрации. Под этим экраном - RegActivity с заполненными полями
public class ConfirmRegActivity extends AppCompatActivity {
    private static final String TAG="HCACREG";
    private static final int CODE_LENGTH=6;
    private static final int RESEND_WAIT=60;

    /* errorCode - resendReg
    3 - заявки нет или прошёл час
    4 - отправлено уже 5 писем
    6 - рано, wait - сколько секунд ждать
    7 - письмо не ушло, следующая попытка через минуту
    */
    private static final int ERROR_EXPIRED=3;
    private static final int ERROR_LIMIT=4;
    private static final int ERROR_WAIT=6;
    private static final int ERROR_RETRY=7;

    private HalChat hc;
    private EditText codeInput;
    private TextView errorText;
    private Button confirmButton,resendButton;
    private boolean isSending=false,isResending=false;
    private long resendAt;
    private final Runnable resendTick=this::updateResend;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_confirm_reg);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        codeInput=findViewById(R.id.editTextCode);
        errorText=findViewById(R.id.cregError);
        confirmButton=findViewById(R.id.confirmButton);
        ((TextView)findViewById(R.id.cregText)).setText(getString(R.string.creg_text,maskEmail(getIntent().getStringExtra("email"))));
        resendButton=findViewById(R.id.cregResend);
        resendButton.setOnClickListener((View v)->resend());
        setResendWait(RESEND_WAIT);
        //Не больше RESEND_WAIT: после перезагрузки телефона отсчёт elapsedRealtime начинается заново
        if(savedInstanceState!=null)resendAt=Math.min(resendAt,savedInstanceState.getLong("resendAt"));

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        findViewById(R.id.cregChangeEmail).setOnClickListener((View v)->finish());
        confirmButton.setOnClickListener((View v)->confirm());
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        //После восстановления поля: иначе поворот отправил бы тот же код ещё раз
        HalLogin.onText(codeInput,()->{
            showError(null);
            updateButton();
            if(codeInput.length()==CODE_LENGTH)confirm();
        });
        updateButton();
    }

    @Override
    protected void onStart() {
        super.onStart();
        updateResend();
    }

    @Override
    protected void onStop() {
        resendButton.removeCallbacks(resendTick);
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong("resendAt",resendAt);
    }

    private void setResendWait(int seconds) {
        resendAt=SystemClock.elapsedRealtime()+seconds*1000L;
    }

    private void updateResend() {
        resendButton.removeCallbacks(resendTick);
        long left=(resendAt-SystemClock.elapsedRealtime()+999)/1000;
        resendButton.setEnabled(left<=0&&!isResending);
        if(left<=0) {
            resendButton.setText(R.string.creg_resend);
            return;
        }
        resendButton.setText(getString(R.string.creg_resend_in,String.format(Locale.ROOT,"%d:%02d",left/60,left%60)));
        resendButton.postDelayed(resendTick,1000);
    }

    private void resend() {
        if(isResending)return;
        JSONObject params=new JSONObject();
        try {
            params.put("id",getIntent().getStringExtra("id"));
        } catch(JSONException e) {
            Log.e(TAG,"resendReg",e);
        }
        isResending=true;
        updateResend();
        HalNetAPI.apiReqWU("resendReg",params).whenComplete((data,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            isResending=false;
            int code=data==null?-1:data.optInt("errorCode",-1);
            if(code==0||code==ERROR_WAIT||code==ERROR_RETRY)setResendWait(data.optInt("wait",RESEND_WAIT));
            updateResend();
            if(code==0)return;
            Log.e(TAG,"resendReg: "+code,error);
            String text=code<0||code>=400?"":data.optString("error");
            if(code==ERROR_EXPIRED||code==ERROR_LIMIT)resendButton.setVisibility(View.GONE);
            if(code==ERROR_EXPIRED)showError(text);
            else Toast.makeText(this,text.isEmpty()?getString(R.string.auth_err_net):text,Toast.LENGTH_LONG).show();
        }));
    }

    private static String maskEmail(String email) {
        int at=email==null?-1:email.indexOf('@');
        return at<1?"":email.charAt(0)+"***"+email.substring(at);
    }

    private void updateButton() {
        confirmButton.setEnabled(!isSending&&codeInput.length()==CODE_LENGTH);
    }

    private void showError(String text) {
        errorText.setText(text);
        errorText.setVisibility(text==null?View.GONE:View.VISIBLE);
        codeInput.setBackgroundResource(text==null?R.drawable.hal_input:R.drawable.hal_input_error);
    }

    private void confirm() {
        if(isSending)return;
        JSONObject params=new JSONObject();
        try {
            params.put("id",getIntent().getStringExtra("id"));
            params.put("codeReg",codeInput.getText().toString());
        } catch(JSONException e) {
            Log.e(TAG,"confirmReg",e);
        }
        isSending=true;
        updateButton();
        HalNetAPI.apiReqWU("confirmReg",params).whenComplete((data,error)->{
            int code=data==null?-1:data.optInt("errorCode",-1);
            if(code==0&&HalLogin.enter(this,hc,data))return;
            Log.e(TAG,"confirmReg: "+code,error);
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                isSending=false;
                updateButton();
                if(code<=0||code>=400) {
                    //Нет ответа, HTTP-ошибка или не удалось сохранить вход
                    Toast.makeText(this,code==0?R.string.views_error_hint:R.string.auth_err_net,Toast.LENGTH_SHORT).show();
                    return;
                }
                String text=data.optString("error");
                showError(text.isEmpty()?getString(R.string.creg_wrong):text);
            });
        });
    }
}
