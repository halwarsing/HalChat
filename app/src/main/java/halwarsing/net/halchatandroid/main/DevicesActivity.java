package halwarsing.net.halchatandroid.main;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import halwarsing.net.halchatandroid.R;

//«Устройства»: где выполнен вход в аккаунт, завершение чужих сеансов
public class DevicesActivity extends AppCompatActivity {
    private static final String TAG="HCADEVICES";

    private HalChat hc;
    //Сеансы, кроме этого, новые сверху
    private final List<JSONObject> others=new ArrayList<>();

    //Views
    private View content,loading,error,thisGroup,logoutAllGroup;
    private ViewGroup othersGroup;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_devices);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }

        content=findViewById(R.id.devContent);
        loading=findViewById(R.id.devLoading);
        error=findViewById(R.id.devError);
        thisGroup=findViewById(R.id.devThisGroup);
        othersGroup=findViewById(R.id.devOthersGroup);
        logoutAllGroup=findViewById(R.id.devLogoutAllGroup);
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        findViewById(R.id.devLogoutAll).setOnClickListener((View v)->askLogoutAll());
        HalState.bind(error,R.drawable.ic_call_no_net,getString(R.string.dev_error),R.string.views_error_hint,R.string.views_retry,R.drawable.ic_space_retry,this::load);
        load();
    }

    private void show(View shown) {
        for(View v:new View[]{content,loading,error})v.setVisibility(v==shown?View.VISIBLE:View.GONE);
    }

    private void load() {
        show(loading);
        hc.hnapi.apiReq("getSessions",null).whenComplete((res,e)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            JSONArray sessions=res==null||res.optInt("errorCode",-1)!=0?null:res.optJSONArray("sessions");
            if(sessions==null) {
                Log.e(TAG,"getSessions: "+(res==null?-1:res.optInt("errorCode",-1)),e);
                show(error);
                return;
            }
            others.clear();
            thisGroup.setVisibility(View.GONE);
            for(int i=0;i<sessions.length();i++) {
                JSONObject session=sessions.optJSONObject(i);
                if(session==null)continue;
                if(session.optInt("isCurrent")==1)showCurrent(session);
                else others.add(session);
            }
            showOthers();
            show(content);
        }));
    }

    private void showCurrent(JSONObject session) {
        thisGroup.setVisibility(View.VISIBLE);
        View row=findViewById(R.id.devThis);
        bindRow(row,session);
        //Своё имя известно точно, а User-Agent сервер помнит со входа
        ((TextView)row.findViewById(R.id.devName)).setText(Build.MODEL);
        row.findViewById(R.id.devNow).setVisibility(View.VISIBLE);
        row.findViewById(R.id.devChevron).setVisibility(View.GONE);
        ImageView icon=row.findViewById(R.id.devIcon);
        icon.setImageResource(R.drawable.ic_mobile);
        icon.setBackgroundResource(R.drawable.hal_ntf_tile_grad);
        icon.setImageTintList(ColorStateList.valueOf(Color.WHITE));
    }

    private void showOthers() {
        boolean isEmpty=others.isEmpty();
        TextView label=findViewById(R.id.devOthersLabel);
        label.setText(getString(R.string.dev_others,others.size()));
        label.setVisibility(isEmpty?View.GONE:View.VISIBLE);
        othersGroup.setVisibility(isEmpty?View.GONE:View.VISIBLE);
        logoutAllGroup.setVisibility(isEmpty?View.GONE:View.VISIBLE);
        findViewById(R.id.devOnlyThis).setVisibility(isEmpty?View.VISIBLE:View.GONE);
        othersGroup.removeAllViews();
        for(JSONObject session:others) {
            View row=getLayoutInflater().inflate(R.layout.item_device,othersGroup,false);
            bindRow(row,session);
            row.setOnClickListener((View v)->showSession(session));
            othersGroup.addView(row);
        }
    }

    private void bindRow(View row,JSONObject session) {
        HalDevice device=new HalDevice(this,session.optString("useragent"));
        String ip=session.optString("ip");
        ((ImageView)row.findViewById(R.id.devIcon)).setImageResource(device.isMobile?R.drawable.ic_mobile:R.drawable.ic_pc);
        ((TextView)row.findViewById(R.id.devName)).setText(device.name);
        ((TextView)row.findViewById(R.id.devSub)).setText(getString(R.string.dev_sub,device.app,
                ip.isEmpty()?getString(R.string.dev_ip)+" "+getString(R.string.dev_ip_unknown):ip,getDate(session,"dd.MM.yyyy")));
    }

    private static String getDate(JSONObject session,String format) {
        return new SimpleDateFormat(format,Locale.getDefault()).format(new Date(session.optLong("created")*1000));
    }

    private void showSession(JSONObject session) {
        HalDevice device=new HalDevice(this,session.optString("useragent"));
        String ip=session.optString("ip");
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        sheet.setContentView(R.layout.sheet_device);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        ((ImageView)sheet.findViewById(R.id.devSheetIcon)).setImageResource(device.isMobile?R.drawable.ic_mobile:R.drawable.ic_pc);
        ((TextView)sheet.findViewById(R.id.devSheetName)).setText(device.name);
        ((TextView)sheet.findViewById(R.id.devSheetApp)).setText(device.app);
        ((TextView)sheet.findViewById(R.id.devSheetIp)).setText(ip.isEmpty()?getString(R.string.dev_ip_unknown):ip);
        ((TextView)sheet.findViewById(R.id.devSheetLogin)).setText(getDate(session,"dd.MM.yyyy HH:mm"));
        sheet.findViewById(R.id.devSheetClose).setOnClickListener((View v)->sheet.dismiss());
        sheet.findViewById(R.id.devSheetEnd).setOnClickListener((View v)->{
            v.setEnabled(false);
            endSession(sheet,v,session);
        });
        sheet.show();
    }

    private void endSession(BottomSheetDialog sheet,View button,JSONObject session) {
        JSONObject params=new JSONObject();
        try {
            params.put("id",session.optLong("id"));
        } catch(JSONException e) {
            Log.e(TAG,"removeSession",e);
        }
        hc.hnapi.apiReq("removeSession",params).whenComplete((res,e)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(!checkResult("removeSession",res,e)) {
                button.setEnabled(true);
                return;
            }
            sheet.dismiss();
            others.remove(session);
            showOthers();
            Toast.makeText(this,R.string.dev_ended,Toast.LENGTH_SHORT).show();
        }));
    }

    private void askLogoutAll() {
        new AlertDialog.Builder(this)
                .setTitle(getResources().getQuantityString(R.plurals.dev_logout_all_q,others.size(),others.size()))
                .setMessage(R.string.dev_logout_all_text)
                .setPositiveButton(R.string.dev_logout_all_btn,(d,which)->logoutAll())
                .setNegativeButton(android.R.string.cancel,null)
                .show();
    }

    private void logoutAll() {
        View button=findViewById(R.id.devLogoutAll);
        button.setEnabled(false);
        hc.hnapi.apiReq("removeOtherSessions",null).whenComplete((res,e)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            button.setEnabled(true);
            if(checkResult("removeOtherSessions",res,e))load();
        }));
    }

    /**
     * Успешен ли ответ. Ошибку показывает тостом
     *
     * @param req Запрос, для лога
     * @param res Ответ или null
     * @param e Ошибка сети или null
     * @return true, если errorCode 0
     */
    private boolean checkResult(String req,JSONObject res,Throwable e) {
        int code=res==null?-1:res.optInt("errorCode",-1);
        if(code==0)return true;
        Log.e(TAG,req+": "+code,e);
        String text=res==null?"":res.optString("error");
        Toast.makeText(this,text.isEmpty()?getString(R.string.call_failed_network):text,Toast.LENGTH_SHORT).show();
        return false;
    }
}
