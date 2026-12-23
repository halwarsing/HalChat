package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

import halwarsing.net.halchatandroid.R;

//Вход по QR с компьютера, где уже вошли: телефон сканирует код и показывает две цифры, их вводят на компьютере.
//claimKey и uid из ответов - ключи входа, в лог не писать
public class QrLoginActivity extends AppCompatActivity {
    private static final String TAG="HCAQRLOGIN";
    private static final String KEY_HOW_SEEN="isHowSeen";
    private static final int POLL_MS=2000;
    //status в ответе qrAppPoll
    private static final int STATUS_DECLINED=3;
    private static final int STATUS_DONE=4;
    private static final int STATUS_EXPIRED=5;

    private HalChat hc;
    //Меняется при отмене: ответ на прошлый QR уже не нужен
    private volatile String token;
    private String claimKey;
    //elapsedRealtime, когда QR истечёт
    private long deadline;
    private CountDownTimer timer;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable pollTask=this::poll;

    //Views
    private View how,wait,fail,cancel,byPassword;
    private Button scan;
    private TextView code,timerText;
    private ImageButton back;

    private final ActivityResultLauncher<Intent> scanLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),result->{
        String scanned=result.getData()==null?null:result.getData().getStringExtra(ScannerActivity.EXTRA_TOKEN);
        if(result.getResultCode()==RESULT_OK&&scanned!=null)claim(scanned);
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_qr_login);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(hc.isLogIn) {
            finish();
            return;
        }

        how=findViewById(R.id.qrbHow);
        wait=findViewById(R.id.qrbWait);
        fail=findViewById(R.id.qrbFail);
        scan=findViewById(R.id.qrbScan);
        cancel=findViewById(R.id.qrbCancel);
        byPassword=findViewById(R.id.qrbByPassword);
        code=findViewById(R.id.qrbCode);
        timerText=findViewById(R.id.qrbTimer);
        back=findViewById(R.id.qrbBack);
        back.setOnClickListener((View v)->finish());
        scan.setOnClickListener((View v)->openScanner());
        cancel.setOnClickListener((View v)->{
            stop();
            show(how);
        });
        byPassword.setOnClickListener((View v)->{
            startActivity(new Intent(this,AuthActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            finish();
        });
        show(how);
        //Объяснение показываем один раз, дальше сразу сканер
        if(savedInstanceState==null&&getPreferences(MODE_PRIVATE).getBoolean(KEY_HOW_SEEN,false))openScanner();
    }

    @Override
    protected void onDestroy() {
        stop();
        super.onDestroy();
    }

    private void show(View shown) {
        for(View v:new View[]{how,wait,fail})v.setVisibility(v==shown?View.VISIBLE:View.GONE);
        boolean isWait=shown==wait;
        scan.setVisibility(isWait?View.GONE:View.VISIBLE);
        scan.setText(shown==fail?R.string.qrb_again:R.string.qrb_scan);
        cancel.setVisibility(isWait?View.VISIBLE:View.GONE);
        byPassword.setVisibility(isWait?View.GONE:View.VISIBLE);
        back.setImageResource(shown==how?R.drawable.ic_back:R.drawable.ic_close);
    }

    private void showFail(int title,int text) {
        stop();
        HalState.bind(fail,R.drawable.ic_warn,getString(title),text,0,0,null);
        show(fail);
    }

    //Ошибка с текстом сервера
    private void showFail(String text) {
        showFail(R.string.scan_pc_error_title,R.string.views_error_hint);
        if(!text.isEmpty())((TextView)fail.findViewById(R.id.stateText)).setText(text);
    }

    private void openScanner() {
        getPreferences(MODE_PRIVATE).edit().putBoolean(KEY_HOW_SEEN,true).apply();
        scanLauncher.launch(new Intent(this,ScannerActivity.class).putExtra(ScannerActivity.EXTRA_LOGIN,true));
    }

    private void stop() {
        token=null;
        claimKey=null;
        handler.removeCallbacks(pollTask);
        if(timer!=null)timer.cancel();
    }

    /**
     * Закрепляет QR за этим телефоном и показывает цифры
     *
     * @param scanned Токен из QR
     * @return void
     */
    private void claim(String scanned) {
        stop();
        token=scanned;
        code.setText("");
        timerText.setText("");
        ((TextView)findViewById(R.id.qrbWaitText)).setText(getString(R.string.qrb_wait_text,Build.MODEL));
        show(wait);
        JSONObject params=new JSONObject();
        try {
            params.put("token",scanned);
            params.put("device",Build.MODEL);
        } catch(JSONException e) {
            Log.e(TAG,"qrAppScan",e);
        }
        HalNetAPI.apiReqWU("qrAppScan",params).whenComplete((data,error)->runOnUiThread(()->{
            if(!scanned.equals(token)||!HalChatFunctionsLib.isAliveContext(this))return;
            int errorCode=data==null?-1:data.optInt("errorCode",-1);
            if(errorCode!=0) {
                Log.e(TAG,"qrAppScan: "+errorCode,error);
                showFail(data==null||errorCode>=400?getString(R.string.auth_err_net):data.optString("error"));
                return;
            }
            claimKey=data.optString("claimKey");
            code.setText(data.optString("code"));
            startTimer(data.optInt("expiresIn")*1000L);
            handler.postDelayed(pollTask,POLL_MS);
        }));
    }

    private void startTimer(long ms) {
        deadline=SystemClock.elapsedRealtime()+ms;
        timer=new CountDownTimer(ms,1000) {
            @Override
            public void onTick(long left) {
                showTime(left/1000);
            }

            @Override
            public void onFinish() {
                showTime(0);
            }
        }.start();
    }

    private void showTime(long seconds) {
        timerText.setText(getString(R.string.qrb_wait_timer,String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)));
    }

    private void poll() {
        String current=token;
        if(current==null)return;
        JSONObject params=new JSONObject();
        try {
            params.put("token",current);
            params.put("claimKey",claimKey);
        } catch(JSONException e) {
            Log.e(TAG,"qrAppPoll",e);
        }
        HalNetAPI.apiReqWU("qrAppPoll",params).whenComplete((data,error)->{
            if(!current.equals(token))return;
            //Сервер отдаёт uid один раз, вход сохраняем сразу в этом потоке
            if(data!=null&&data.optInt("errorCode",-1)==0&&data.optInt("status")==STATUS_DONE&&!data.isNull("uid")) {
                boolean isEntered=HalLogin.enter(this,hc,data);
                runOnUiThread(()->{
                    //Ник показываем, чтобы человек заметил вход в чужой аккаунт
                    if(isEntered)Toast.makeText(getApplicationContext(),getString(R.string.qrb_done,data.optString("nickname")),Toast.LENGTH_LONG).show();
                    else if(HalChatFunctionsLib.isAliveContext(this))showFail("");
                });
                return;
            }
            runOnUiThread(()->{
                if(current.equals(token)&&HalChatFunctionsLib.isAliveContext(this))onPoll(data);
            });
        });
    }

    private void onPoll(JSONObject data) {
        int errorCode=data==null?-1:data.optInt("errorCode",-1);
        if(data==null||errorCode>=400) {
            //Сеть могла пропасть ненадолго, срок QR проверит сервер
            if(SystemClock.elapsedRealtime()>deadline)showFail(getString(R.string.auth_err_net));
            else handler.postDelayed(pollTask,POLL_MS);
            return;
        }
        if(errorCode!=0) {
            Log.e(TAG,"qrAppPoll: "+errorCode);
            showFail(data.optString("error"));
            return;
        }
        int status=data.optInt("status");
        if(status==STATUS_DECLINED)showFail(R.string.qrb_declined,R.string.qrb_declined_text);
        else if(status==STATUS_DONE)showFail(R.string.qrb_used,R.string.qrb_used_text);
        else if(status==STATUS_EXPIRED)showFail(R.string.qrb_expired,R.string.qrb_expired_text);
        else handler.postDelayed(pollTask,POLL_MS);
    }
}
