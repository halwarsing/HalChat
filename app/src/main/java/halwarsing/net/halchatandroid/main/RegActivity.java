package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.util.Patterns;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Objects;

import halwarsing.net.halchatandroid.R;

//Регистрация: почта, ник, пароль и согласия. Дальше - код из письма (ConfirmRegActivity)
public class RegActivity extends AppCompatActivity {
    private static final String TAG="HCAREG";
    private static final String NICK_FORMAT="[A-Za-z0-9_]{3,50}";
    private static final int MIN_PASSWORD=8;
    private static final int NICK_CHECK_DELAY=500;

    /* nickState
    0 - не проверен
    1 - свободен
    2 - занят
    */
    private static final int NICK_UNKNOWN=0;
    private static final int NICK_FREE=1;
    private static final int NICK_TAKEN=2;

    /* errorCode - register
    4 - занят ник или почта (field) или недопустимый ник
    6 - код уже отправлен или слишком много писем
    */
    private static final int ERROR_TAKEN=4;
    private static final int ERROR_SENT=6;

    private HalChat hc;
    private EditText emailInput,nickInput,passwordInput;
    private TextView emailError,nickFree,nickRule;
    private CheckBox confirmCheck,notifsCheck;
    private View confirmError,nickOk;
    private Button regButton;
    private boolean isSending=false;
    private String lastNick="";
    private int nickState=NICK_UNKNOWN;
    private final Runnable nickCheck=this::checkNick;
    //Последняя заявка: если форма та же, код из письма ещё подходит к этому id
    private String sentId;
    private int sentForm;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_reg);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        emailInput=findViewById(R.id.editTextEmail);
        nickInput=findViewById(R.id.editTextNickname);
        passwordInput=findViewById(R.id.editTextPassword);
        emailError=findViewById(R.id.regEmailError);
        nickFree=findViewById(R.id.regNickFree);
        nickOk=findViewById(R.id.regNickOk);
        nickRule=findViewById(R.id.regNickFormat);
        confirmCheck=findViewById(R.id.checkBoxConfirm);
        notifsCheck=findViewById(R.id.checkBoxConfirmNotifs);
        confirmError=findViewById(R.id.regConfirmError);
        regButton=findViewById(R.id.regButton);

        TextView confirmText=findViewById(R.id.textViewConfirm);
        confirmText.setText(Html.fromHtml(getString(R.string.reg_confirm),Html.FROM_HTML_MODE_LEGACY));
        confirmText.setMovementMethod(LinkMovementMethod.getInstance());
        //Нажатая ссылка остаётся выделенной: тогда открывается документ, а галочка не меняется
        confirmText.setOnClickListener((View v)->{
            if(confirmText.getSelectionStart()==-1)confirmCheck.toggle();
        });
        findViewById(R.id.textViewConfirmNotifs).setOnClickListener((View v)->notifsCheck.toggle());
        confirmCheck.setOnCheckedChangeListener((v,isChecked)->showConfirmError(false));

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        findViewById(R.id.regAuthButton).setOnClickListener((View v)->startActivity(new Intent(this,AuthActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        regButton.setOnClickListener((View v)->register());
        HalLogin.onText(emailInput,()->{
            showEmailError(null);
            updateForm();
        });
        HalLogin.onText(nickInput,this::onNickChanged);
        HalLogin.onText(passwordInput,this::updateForm);
        if(savedInstanceState!=null) {
            sentId=savedInstanceState.getString("sentId");
            sentForm=savedInstanceState.getInt("sentForm");
        }
        updateForm();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("sentId",sentId);
        outState.putInt("sentForm",sentForm);
    }

    @Override
    protected void onDestroy() {
        nickInput.removeCallbacks(nickCheck);
        super.onDestroy();
    }

    private String getEmail() {
        return emailInput.getText().toString().trim();
    }

    private String getNick() {
        return HalLinks.parseNick(nickInput.getText().toString());
    }

    private void onNickChanged() {
        String nick=getNick();
        if(!nick.equals(lastNick)) {
            lastNick=nick;
            nickState=NICK_UNKNOWN;
            nickInput.removeCallbacks(nickCheck);
            if(nick.matches(NICK_FORMAT))nickInput.postDelayed(nickCheck,NICK_CHECK_DELAY);
        }
        updateForm();
    }

    //При любой ошибке ничего не показываем: занятый ник сообщит и register
    private void checkNick() {
        String nick=lastNick;
        JSONObject params=new JSONObject();
        try {
            params.put("nickname",nick);
        } catch(JSONException e) {
            Log.e(TAG,"checkNickname",e);
        }
        HalNetAPI.apiReqWU("checkNickname",params).whenComplete((data,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this)||!nick.equals(lastNick))return;
            if(data==null||data.optInt("errorCode",-1)!=0||!data.has("isFree"))return;
            nickState=data.optInt("isFree")==1?NICK_FREE:NICK_TAKEN;
            updateForm();
        }));
    }

    private void updateForm() {
        boolean isNick=getNick().matches(NICK_FORMAT);
        int color=ContextCompat.getColor(this,isNick?R.color.halOnline:R.color.halMuted);
        nickRule.setTextColor(color);
        nickRule.setCompoundDrawableTintList(ColorStateList.valueOf(color));
        updateNickState();
        regButton.setText(isSending?R.string.reg_wait:R.string.auth_create);
        regButton.setEnabled(!isSending&&isNick&&nickState!=NICK_TAKEN&&Patterns.EMAIL_ADDRESS.matcher(getEmail()).matches()&&passwordInput.length()>=MIN_PASSWORD);
    }

    private void updateNickState() {
        boolean isFree=nickState==NICK_FREE;
        int color=ContextCompat.getColor(this,isFree?R.color.halOnline:R.color.halDanger);
        nickOk.setVisibility(isFree?View.VISIBLE:View.GONE);
        nickFree.setVisibility(nickState==NICK_UNKNOWN?View.GONE:View.VISIBLE);
        nickFree.setText(isFree?R.string.reg_nick_free:R.string.reg_nick_taken);
        nickFree.setTextColor(color);
        nickFree.setCompoundDrawablesRelativeWithIntrinsicBounds(isFree?R.drawable.ic_hn_done:0,0,0,0);
        nickFree.setCompoundDrawableTintList(ColorStateList.valueOf(color));
        nickInput.setBackgroundResource(nickState==NICK_TAKEN?R.drawable.hal_input_error:R.drawable.hal_input);
    }

    /**
     * Ошибка под почтой
     *
     * @param text Текст или null, чтобы убрать
     * @return void
     */
    private void showEmailError(String text) {
        emailError.setText(text);
        emailError.setVisibility(text==null?View.GONE:View.VISIBLE);
        emailInput.setBackgroundResource(text==null?R.drawable.hal_input:R.drawable.hal_input_error);
    }

    /**
     * Прокручивает форму к строке с ошибкой
     *
     * @param row Строка формы
     * @return void
     */
    private void scrollToRow(View row) {
        ScrollView scroll=findViewById(R.id.regScroll);
        scroll.post(()->scroll.smoothScrollTo(0,row.getTop()));
    }

    private void showConfirmError(boolean isShown) {
        confirmCheck.setActivated(isShown);
        confirmError.setVisibility(isShown?View.VISIBLE:View.GONE);
        if(isShown)scrollToRow(findViewById(R.id.regConfirmRow));
    }

    private void openConfirm(String email) {
        startActivity(new Intent(this,ConfirmRegActivity.class).putExtra("id",sentId).putExtra("email",email));
    }

    private void register() {
        if(isSending)return;
        if(!confirmCheck.isChecked()) {
            showConfirmError(true);
            return;
        }
        String email=getEmail(),nick=getNick(),password=passwordInput.getText().toString();
        int form=Objects.hash(email,nick,password);
        JSONObject params=new JSONObject();
        try {
            params.put("email",email);
            params.put("nickname",nick);
            params.put("confirm","1");
            params.put("confirmNotifs",notifsCheck.isChecked()?"1":"0");
        } catch(JSONException e) {
            Log.e(TAG,"register",e);
        }
        isSending=true;
        updateForm();
        HalLogin.request(hc,"register",params,password).whenComplete((data,error)->runOnUiThread(()->{
            if(isFinishing())return;
            isSending=false;
            updateForm();
            int code=data==null?-1:data.optInt("errorCode",-1);
            if(code==0) {
                sentId=data.optString("id");
                sentForm=form;
                openConfirm(email);
                return;
            }
            Log.e(TAG,"register: "+code,error);
            if(code==ERROR_SENT&&sentId!=null&&sentForm==form) {
                openConfirm(email);
                return;
            }
            String text=code<0||code>=400?"":data.optString("error");
            String field=code==ERROR_TAKEN?data.optString("field"):"";
            if(field.equals("nickname")&&nick.equals(lastNick)) {
                nickState=NICK_TAKEN;
                updateForm();
                scrollToRow((View)nickInput.getParent());
                return;
            }
            if(field.equals("email")&&email.equals(getEmail())) {
                showEmailError(text);
                scrollToRow(emailInput);
                return;
            }
            Toast.makeText(this,text.isEmpty()?getString(R.string.auth_err_net):text,Toast.LENGTH_LONG).show();
        }));
    }
}
