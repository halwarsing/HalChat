package halwarsing.net.halchatandroid.main;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMarketItem;

//Чат с ИИ: рекомендуемые и приобретённые ИИ (getAIList, как createAIChat.php)
public class AIListActivity extends AppCompatActivity {
    private static final String TAG="HCAAILIST";
    private static final String CREATE_PERSON_URL="https://halchat.halwarsing.net/market/create_person_ai";
    //1000 - как maxlength описания персонажа на сайте
    private static final int PROMPT_MAX=1000;

    private HalChat hc;
    private HalChatMarket market;
    //Ответ устаревшего запроса отбрасывается по reqId
    private int reqId=0;
    //Пока создаётся чат, нажатия на другие ИИ игнорируются
    private boolean creating=false;

    //Views
    private View content,stateView;
    private ProgressBar progress;
    private TextView recommendedTitle,stateTitle,stateText;
    private LinearLayout recommendedList,mineList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_ailist);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left,systemBars.top,systemBars.right,systemBars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        market=new HalChatMarket(hc);

        content=findViewById(R.id.aiListContent);
        stateView=findViewById(R.id.aiListState);
        progress=findViewById(R.id.aiListProgress);
        recommendedTitle=findViewById(R.id.aiListRecommendedTitle);
        recommendedList=findViewById(R.id.aiListRecommended);
        mineList=findViewById(R.id.aiListMine);
        stateTitle=findViewById(R.id.aiListStateTitle);
        stateText=findViewById(R.id.aiListStateText);

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        findViewById(R.id.aiListRetry).setOnClickListener((View v)->load());
        findViewById(R.id.aiListMarket).setOnClickListener((View v)->{
            Intent intent=new Intent(this,MarketActivity.class);
            intent.putExtra("categories",new String[]{HCMarketItem.CAT_AI,HCMarketItem.CAT_AI_PERSON});
            startActivity(intent);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        //Список перечитывается при каждом возврате: ИИ могли получить в маркете или купить на сайте
        load();
    }

    private void load() {
        final int id=++reqId;
        stateView.setVisibility(View.GONE);
        if(content.getVisibility()!=View.VISIBLE)progress.setVisibility(View.VISIBLE);
        market.getAIList().thenAccept(res->runOnUiThread(()->onList(id,res))).exceptionally(error->{
            Log.e(TAG,"load",error);
            runOnUiThread(()->onList(id,null));
            return null;
        });
    }

    private void onList(int id,JSONObject res) {
        if(id!=reqId||!HalChatFunctionsLib.isAliveContext(this))return;
        progress.setVisibility(View.GONE);
        if(!HalChatMarket.isOk(res)) {
            //Список уже показан - оставляем как есть
            if(content.getVisibility()==View.VISIBLE)return;
            stateTitle.setText(res==null?"Нет связи с сервером":"Не удалось загрузить");
            stateText.setText(res==null?"Проверьте интернет и попробуйте ещё раз.":res.optString("error"));
            stateView.setVisibility(View.VISIBLE);
            return;
        }
        content.setVisibility(View.VISIBLE);
        int recommended=fillList(recommendedList,res.optJSONArray("recommended"));
        recommendedTitle.setVisibility(recommended>0?View.VISIBLE:View.GONE);
        fillList(mineList,res.optJSONArray("mine"));
        HalChatMarket.addRow(this,hc.hd,mineList,"","Создать персонажа","Свой ИИ с характером и аватаркой — на сайте",
                ()->HalChatMarket.openSite(this,CREATE_PERSON_URL));
    }

    /**
     * Заполняет раздел карточками ИИ. ИИ 18+ отсеивает сервер (в «Ваших ИИ» они только у подтвердивших возраст)
     *
     * @param list Раздел
     * @param cards Карточки из getAIList, может быть null
     * @return Сколько карточек показано
     */
    private int fillList(LinearLayout list,JSONArray cards) {
        list.removeAllViews();
        if(cards==null)return 0;
        int count=0;
        for(int i=0;i<cards.length();i++) {
            JSONObject c=cards.optJSONObject(i);
            if(c==null)continue;
            String text=c.optBoolean("locked")?"Нужно приобрести в HalNetMarket":c.optString("desc");
            HalChatMarket.addRow(this,hc.hd,list,c.optString("icon"),c.optString("name"),text,()->onSelect(c));
            count++;
        }
        return count;
    }

    private void onSelect(JSONObject c) {
        if(creating)return;
        long marketId=c.optLong("marketId");
        String name=c.optString("name");
        if(c.optBoolean("locked")) {
            if(marketId>0) {
                HalChatMarket.openItem(this,marketId,c.optBoolean("adult"));
            } else {
                Toast.makeText(this,"Этот ИИ нужно сначала приобрести в магазине",Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if(c.optBoolean("prompt")) {
            askPrompt(c);
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("Начать чат с «"+name+"»?")
                .setPositiveButton("Начать чат",(d,w)->create(c,""))
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }

    /**
     * ИИ из конструктора: перед созданием чата нужно описание персонажа
     *
     * @param c Карточка ИИ
     * @return void
     */
    private void askPrompt(JSONObject c) {
        EditText input=new EditText(this);
        input.setHint("Например: девушка Алина, 20 лет, добрая, любит аниме и котов");
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PROMPT_MAX)});
        FrameLayout box=new FrameLayout(this);
        int pad=(int)(20*getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad/2,pad,0);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("Опишите персонажа")
                .setView(box)
                .setPositiveButton("Начать чат",(d,w)->{
                    String desc=input.getText().toString().trim();
                    if(desc.isEmpty()) {
                        Toast.makeText(this,"Опишите персонажа",Toast.LENGTH_SHORT).show();
                        return;
                    }
                    create(c,desc);
                })
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }

    private void create(JSONObject c,String description) {
        creating=true;
        market.createAIChat(this,c.optLong("marketId"),c.optLong("pluginAI"),c.optString("name"),c.optBoolean("public"),description,()->creating=false);
    }
}
