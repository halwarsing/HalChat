package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.TimeZone;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCYear;

//Итоги 2026 года: истории на весь экран, как happynewyear2026 на вебе
public class YearActivity extends AppCompatActivity {
    private static final String TAG="HCAYEAR";
    private static final String STATE_RESULTS="results";
    private static final int BAR_GAP=4;

    private HalChat hc;
    //Ответ сервера: при повороте второй раз не запрашивается
    private String results=null;
    private HCYear year=null;
    private final HalPermissions permissions=new HalPermissions(this);
    private BottomSheetDialog shareSheet=null;

    //Views
    private YearStoryAdapter adapter;
    private ViewPager2 pager;
    private LinearLayout bars;
    private ImageButton closeBtn;
    private View root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this,SystemBarStyle.dark(Color.TRANSPARENT),SystemBarStyle.dark(Color.TRANSPARENT));
        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        setContentView(R.layout.activity_year);
        root=findViewById(R.id.main);
        pager=findViewById(R.id.yearPager);
        bars=findViewById(R.id.yearBars);
        closeBtn=findViewById(R.id.yearClose);
        closeBtn.setOnClickListener((View v)->openChats());

        adapter=new YearStoryAdapter(this,hc);
        View top=findViewById(R.id.yearTop);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            top.setPadding(systemBars.left,systemBars.top,systemBars.right,0);
            adapter.setInsets(systemBars);
            return insets;
        });

        if(savedInstanceState!=null)showResults(savedInstanceState.getString(STATE_RESULTS));
        pager.setAdapter(adapter);
        pager.getChildAt(0).setOverScrollMode(View.OVER_SCROLL_NEVER);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                adapter.setCurrent(position);
                updateBars();
            }
        });
        updateBars();
        if(year==null)load();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if(results!=null)outState.putString(STATE_RESULTS,results);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if(adapter!=null)adapter.setPaused(false);
    }

    @Override
    protected void onStop() {
        if(adapter!=null)adapter.setPaused(true);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if(shareSheet!=null)shareSheet.dismiss();
        super.onDestroy();
    }

    //Data

    protected void load() {
        adapter.setState(YearStoryAdapter.STATE_LOADING);
        JSONObject params=new JSONObject();
        try {
            params.put("year",HalNewYear.RESULTS_YEAR);
            params.put("offset",TimeZone.getDefault().getOffset(System.currentTimeMillis())/60000);
        } catch(JSONException e) {
            Log.e(TAG,"load",e);
        }
        hc.hcapi.apiReq("getYearResults",params).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null||res.optInt("errorCode",-1)!=0) {
                Log.e(TAG,"getYearResults: "+(res==null?"":res.optInt("errorCode",-1)+";"+res.optString("error")),error);
                adapter.setState(YearStoryAdapter.STATE_ERROR);
                return;
            }
            if(showResults(res.toString()))updateBars();
            else adapter.setState(YearStoryAdapter.STATE_ERROR);
        }));
    }

    /**
     * Разбирает ответ сервера и добавляет истории
     *
     * @param data Ответ getYearResults, может быть null
     * @return true - итоги показаны
     */
    private boolean showResults(String data) {
        if(data==null)return false;
        try {
            year=HCYear.fromJson(new JSONObject(data));
        } catch(JSONException e) {
            Log.e(TAG,"showResults",e);
            return false;
        }
        results=data;
        adapter.setYear(year);
        return true;
    }

    //View

    //Полоски по числу историй и цвета панелей под текущую
    private void updateBars() {
        int count=adapter.getItemCount(),position=Math.min(pager.getCurrentItem(),count-1);
        float density=getResources().getDisplayMetrics().density;
        if(bars.getChildCount()!=count) {
            bars.removeAllViews();
            for(int i=0;i<count;i++) {
                View bar=new View(this);
                bar.setBackgroundResource(R.drawable.hal_year_bar);
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1);
                if(i>0)params.setMarginStart(Math.round(BAR_GAP*density));
                bars.addView(bar,params);
            }
        }
        boolean isDark=adapter.isDarkText(position);
        int done=ContextCompat.getColor(this,isDark?R.color.halYearDark:R.color.white);
        int next=ContextCompat.getColor(this,isDark?R.color.halYearBarDark:R.color.halYearBar);
        for(int i=0;i<count;i++)bars.getChildAt(i).setBackgroundTintList(ColorStateList.valueOf(i<=position?done:next));
        closeBtn.setImageTintList(ColorStateList.valueOf(done));
        root.setBackgroundColor(adapter.getBackground(position));
        WindowInsetsControllerCompat controller=WindowCompat.getInsetsController(getWindow(),root);
        controller.setAppearanceLightStatusBars(isDark);
        controller.setAppearanceLightNavigationBars(isDark);
    }

    /**
     * Экранный диктор читает «История 3 из 10» и текст истории
     *
     * @param position Место истории в списке
     * @param text Текст истории
     * @return void
     */
    protected void announce(int position,String text) {
        int count=adapter.getItemCount();
        bars.setContentDescription(position<0||count==1?text:getString(R.string.year_page,position+1,count)+". "+text);
    }

    protected void showFirst() {
        pager.setCurrentItem(0);
    }

    protected void openChats() {
        startActivity(MainActivity.getChatListIntent(this));
        finish();
    }

    //Личный чат есть на телефоне - экран сразу откроет его. chatId друга из ответа не подходит: это id из ссылки, а не uid
    protected void openFriend() {
        startActivity(new Intent(this,CreatePrivateChatActivity.class).putExtra("toId",year.friend.id));
    }

    protected void share() {
        if(shareSheet!=null&&shareSheet.isShowing())return;
        shareSheet=YearShareSheet.show(this,permissions,year);
    }
}
