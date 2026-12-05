package halwarsing.net.halchatandroid.main;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMarketItem;

//HalNetMarket: каталог с поиском, сортировкой и фильтрами. Только онлайн, без кэша, без раздела 18+
public class MarketActivity extends AppCompatActivity implements MarketAdapter.MarketActionsI {
    private static final String TAG="HCAMARKETACT";
    private static final String[] SORTS=new String[]{"pop","new","az","za","priceAsc","priceDesc"};
    private static final int PAGE_PRELOAD=5;
    //300 - пауза после ввода поиска, мс
    private static final long SEARCH_DELAY=300;

    private HalChat hc;
    private HalChatMarket market;
    private MarketAdapter adapter;

    //Filters
    private String search="";
    private int sort=0;
    private boolean freeOnly=false;
    private final LinkedHashSet<String> categories=new LinkedHashSet<>();
    //true - раздел 18+
    private boolean adult=false;

    //Age: adult, child, unknown или null - ещё не загружен
    private String age=null;
    private String ageDate=null;
    private AlertDialog ageDialog=null;

    //Paging: ответ устаревшего запроса (сменились фильтры) отбрасывается по reqId
    private int reqId=0;
    private int offset=0;
    private boolean hasMore=false;
    private boolean loading=false;
    //Товар, открытый в карточке или на сайте: после возврата перечитывается (могли получить или купить)
    private long refreshId=-1;

    //Views
    private EditText searchInput;
    private Spinner sortSpinner;
    private Chip freeChip,adultChip;
    private final Chip[] categoryChips=new Chip[5];
    private TextView foundView;
    private RecyclerView listView;
    private ProgressBar progress;
    private LinearLayout stateView;
    private TextView stateTitle,stateText;
    private Button stateBtn;

    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable=this::applySearch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_market);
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
        if(savedInstanceState!=null) {
            restoreState(savedInstanceState);
        } else {
            //Открыли с категорией (например, «Больше ИИ» из списка ИИ)
            String[] cats=getIntent().getStringArrayExtra("categories");
            if(cats!=null)categories.addAll(Arrays.asList(cats));
        }

        initViews();
        reload();
        if(age==null) {
            loadAge();
        } else if(savedInstanceState.getBoolean("ageDialog")) {
            showAgeDialog();
        }
    }

    private void restoreState(Bundle state) {
        search=state.getString("search","");
        sort=state.getInt("sort",0);
        freeOnly=state.getBoolean("freeOnly");
        adult=state.getBoolean("adult");
        age=state.getString("age");
        ageDate=state.getString("ageDate");
        refreshId=state.getLong("refreshId",-1);
        String[] cats=state.getStringArray("categories");
        if(cats!=null)categories.addAll(Arrays.asList(cats));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("search",search);
        outState.putInt("sort",sort);
        outState.putBoolean("freeOnly",freeOnly);
        outState.putBoolean("adult",adult);
        outState.putString("age",age);
        outState.putString("ageDate",ageDate);
        outState.putBoolean("ageDialog",ageDialog!=null&&ageDialog.isShowing());
        outState.putLong("refreshId",refreshId);
        outState.putStringArray("categories",categories.toArray(new String[0]));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(refreshId>0) {
            refreshItem(refreshId);
            refreshId=-1;
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(searchRunnable);
        if(ageDialog!=null)ageDialog.dismiss();
        super.onDestroy();
    }

    private void initViews() {
        searchInput=findViewById(R.id.marketSearch);
        sortSpinner=findViewById(R.id.marketSort);
        freeChip=findViewById(R.id.marketFreeOnly);
        foundView=findViewById(R.id.marketFound);
        listView=findViewById(R.id.marketList);
        progress=findViewById(R.id.marketProgress);
        stateView=findViewById(R.id.marketState);
        stateTitle=findViewById(R.id.marketStateTitle);
        stateText=findViewById(R.id.marketStateText);
        stateBtn=findViewById(R.id.marketStateBtn);

        findViewById(R.id.marketBack).setOnClickListener((View v)->finish());
        HalTabs.setup(this,HalTabs.TAB_MARKET);
        findViewById(R.id.marketDashboard).setOnClickListener((View v)->HalChatMarket.openSite(this,HalChatMarket.DASHBOARD_URL));

        //List
        listView.setLayoutManager(new LinearLayoutManager(this));
        adapter=new MarketAdapter(this,hc,this);
        listView.setAdapter(adapter);
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv,int dx,int dy) {
                checkLoadMore();
            }
        });

        //Filters
        searchInput.setText(search);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                handler.removeCallbacks(searchRunnable);
                handler.postDelayed(searchRunnable,SEARCH_DELAY);
            }
        });

        sortSpinner.setSelection(sort,false);
        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                if(position==sort)return;
                sort=position;
                reload();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        freeChip.setChecked(freeOnly);
        freeChip.setOnCheckedChangeListener((CompoundButton b,boolean checked)->{
            if(checked==freeOnly)return;
            freeOnly=checked;
            reload();
        });

        adultChip=findViewById(R.id.marketAdult);
        adultChip.setChecked(adult);
        applyAge();
        adultChip.setOnCheckedChangeListener((CompoundButton b,boolean checked)->{
            if(checked==adult)return;
            if(checked&&!"adult".equals(age)) {
                b.setChecked(false);
                showAgeDialog();
                return;
            }
            adult=checked;
            reload();
        });

        int[] ids=new int[]{R.id.marketCatPlugins,R.id.marketCatEmoji,R.id.marketCatPixels,R.id.marketCatAI,R.id.marketCatAIPerson};
        String[] codes=new String[]{HCMarketItem.CAT_PLUGINS,HCMarketItem.CAT_EMOJI,HCMarketItem.CAT_PIXELS,HCMarketItem.CAT_AI,HCMarketItem.CAT_AI_PERSON};
        for(int i=0;i<ids.length;i++) {
            String code=codes[i];
            Chip chip=findViewById(ids[i]);
            categoryChips[i]=chip;
            chip.setChecked(categories.contains(code));
            chip.setOnCheckedChangeListener((CompoundButton b,boolean checked)->{
                if(checked?categories.add(code):categories.remove(code))reload();
            });
        }
    }

    private void applySearch() {
        String v=searchInput.getText().toString().trim();
        if(v.equals(search))return;
        search=v;
        reload();
    }

    //Age

    private void loadAge() {
        market.getAge().thenAccept(res->runOnUiThread(()->{
            if(!HalChatMarket.isOk(res)||!HalChatFunctionsLib.isAliveContext(this))return;
            age=res.optString("age");
            applyAge();
        })).exceptionally(error->{
            //Без сети чип 18+ просто не появится, каталог работает
            Log.e(TAG,"loadAge",error);
            return null;
        });
    }

    /**
     * Чип 18+ виден, если возраст известен и не младше 18 (как renderCatChips на сайте). Младшему раздел выключается
     *
     * @return void
     */
    private void applyAge() {
        boolean child="child".equals(age);
        adultChip.setVisibility(age==null||child?View.GONE:View.VISIBLE);
        if(child&&adult) {
            adult=false;
            adultChip.setChecked(false);
            reload();
        }
    }

    private void showAgeDialog() {
        View view=getLayoutInflater().inflate(R.layout.dialog_market_age,null);
        Button dateBtn=view.findViewById(R.id.marketAgeDate);
        TextView error=view.findViewById(R.id.marketAgeError);
        if(ageDate!=null)dateBtn.setText(formatAgeDate(ageDate));
        dateBtn.setOnClickListener((View v)->pickAgeDate(dateBtn,error));
        ageDialog=new AlertDialog.Builder(this)
                .setTitle(R.string.market_age_title)
                .setView(view)
                .setPositiveButton(R.string.meet_age_confirm,null)
                .setNegativeButton(R.string.market_age_cancel,null)
                .create();
        //Кнопка ставится после show: без этого диалог закрывается при любой ошибке
        ageDialog.setOnShowListener(d->{
            Button confirm=ageDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            confirm.setOnClickListener((View v)->confirmAge(confirm,error));
        });
        ageDialog.show();
    }

    private void pickAgeDate(Button dateBtn,TextView error) {
        int year=2000,month=0,day=1;
        if(ageDate!=null) {
            String[] p=ageDate.split("-");
            year=Integer.parseInt(p[0]);
            month=Integer.parseInt(p[1])-1;
            day=Integer.parseInt(p[2]);
        }
        DatePickerDialog dialog=new DatePickerDialog(this,(view,y,m,d)->{
            ageDate=String.format(Locale.US,"%04d-%02d-%02d",y,m+1,d);
            dateBtn.setText(formatAgeDate(ageDate));
            error.setVisibility(View.GONE);
        },year,month,day);
        dialog.getDatePicker().setMaxDate(Calendar.getInstance().getTimeInMillis());
        dialog.show();
    }

    private static String formatAgeDate(String date) {
        String[] p=date.split("-");
        return p[2]+"."+p[1]+"."+p[0];
    }

    private void confirmAge(Button confirm,TextView error) {
        if(ageDate==null) {
            showAgeError(error,"Укажите дату рождения");
            return;
        }
        confirm.setEnabled(false);
        market.confirmAge(ageDate).thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(!HalChatMarket.isOk(res)) {
                confirm.setEnabled(true);
                showAgeError(error,res.optString("error"));
                return;
            }
            age=res.optString("age");
            if("adult".equals(age)) {
                ageDialog.dismiss();
                adult=true;
                adultChip.setChecked(true);
                reload();
            } else {
                //Повторно дату не указать - кнопка остаётся выключенной
                showAgeError(error,"Этот раздел доступен только с 18 лет");
                applyAge();
            }
        })).exceptionally(e->{
            Log.e(TAG,"confirmAge",e);
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                confirm.setEnabled(true);
                showAgeError(error,"Нет связи с сервером, попробуйте ещё раз");
            });
            return null;
        });
    }

    private static void showAgeError(TextView error,String text) {
        error.setText(text);
        error.setVisibility(View.VISIBLE);
    }

    //Loading

    private void reload() {
        reqId++;
        loading=false;
        offset=0;
        hasMore=false;
        hideState();
        foundView.setText("");
        adapter.clear();
        loadPage();
    }

    private void loadPage() {
        if(loading)return;
        loading=true;
        final int id=reqId;
        if(offset==0)progress.setVisibility(View.VISIBLE);
        market.search(search,adult,new ArrayList<>(categories),freeOnly,SORTS[sort],offset,HalChatMarket.PAGE_LIMIT)
                .thenAccept(res->runOnUiThread(()->onPage(id,res)))
                .exceptionally(error->{
                    Log.e(TAG,"loadPage",error);
                    runOnUiThread(()->onPage(id,null));
                    return null;
                });
    }

    private void onPage(int id,JSONObject res) {
        if(id!=reqId||!HalChatFunctionsLib.isAliveContext(this))return;
        loading=false;
        progress.setVisibility(View.GONE);
        if(!HalChatMarket.isOk(res)) {
            hasMore=false;
            String error=res==null?"Проверьте интернет и попробуйте ещё раз.":res.optString("error");
            if(offset>0) {
                toast(error);
            } else {
                showState(res==null?"Нет связи с сервером":"Не удалось загрузить",error,getString(R.string.meet_retry),this::reload);
            }
            return;
        }
        if(offset==0&&res.has("total"))foundView.setText("Найдено: "+res.optInt("total"));
        List<HCMarketItem> list=parseItems(res);
        adapter.addAll(list);
        hasMore=res.optBoolean("hasMore")&&res.optInt("nextOffset",-1)>=0;
        if(hasMore)offset=res.optInt("nextOffset");
        if(adapter.getItemCount()==0&&!hasMore) {
            showEmpty();
        } else {
            //Страница могла не заполнить экран - прокрутки не будет, догружаем сразу
            listView.post(this::checkLoadMore);
        }
    }

    private void checkLoadMore() {
        if(!hasMore||loading)return;
        LinearLayoutManager lm=(LinearLayoutManager)listView.getLayoutManager();
        if(lm!=null&&lm.findLastVisibleItemPosition()>=adapter.getItemCount()-PAGE_PRELOAD)loadPage();
    }

    static List<HCMarketItem> parseItems(JSONObject res) {
        List<HCMarketItem> list=new ArrayList<>();
        JSONArray arr=res.optJSONArray("results");
        if(arr==null)return list;
        for(int i=0;i<arr.length();i++) {
            JSONObject o=arr.optJSONObject(i);
            if(o!=null)list.add(new HCMarketItem(o));
        }
        return list;
    }

    /**
     * Перечитывает один товар и обновляет его карточку (после возврата из карточки или с сайта)
     *
     * @param id UID товара
     * @return void
     */
    private void refreshItem(long id) {
        market.getItem(id).thenAccept(res->{
            JSONObject o=res.optJSONObject("result");
            if(!HalChatMarket.isOk(res)||o==null)return;
            runOnUiThread(()->{
                if(HalChatFunctionsLib.isAliveContext(this))adapter.update(new HCMarketItem(o));
            });
        }).exceptionally(error->{
            Log.e(TAG,"refreshItem",error);
            return null;
        });
    }

    //States

    private void showState(String title,String text,String btnText,Runnable onClick) {
        stateTitle.setText(title);
        stateText.setText(text);
        stateText.setVisibility(text==null||text.isEmpty()?View.GONE:View.VISIBLE);
        stateBtn.setVisibility(btnText==null?View.GONE:View.VISIBLE);
        if(btnText!=null) {
            stateBtn.setText(btnText);
            stateBtn.setOnClickListener((View v)->onClick.run());
        }
        stateView.setVisibility(View.VISIBLE);
    }

    private void hideState() {
        stateView.setVisibility(View.GONE);
    }

    private void showEmpty() {
        boolean filters=!search.isEmpty()||freeOnly||!categories.isEmpty();
        showState("Ничего не найдено","Измените запрос или снимите часть фильтров",filters?"Сбросить фильтры":null,this::resetFilters);
    }

    private void resetFilters() {
        //Фильтры очищаются до снятия чипов: их слушатели видят, что менять нечего, и список грузится один раз
        search="";
        freeOnly=false;
        categories.clear();
        searchInput.setText("");
        handler.removeCallbacks(searchRunnable);
        freeChip.setChecked(false);
        for(Chip chip:categoryChips)chip.setChecked(false);
        reload();
    }

    //Card actions

    @Override
    public void onOpenItem(HCMarketItem item) {
        refreshId=item.id;
        HalChatMarket.openItem(this,item.id,adult);
    }

    @Override
    public void onActionItem(HCMarketItem item,Button btn) {
        //Платный открывается на сайте: после возврата узнаём, купили ли
        if(!item.hasItem&&!item.isFree)refreshId=item.id;
        btn.setEnabled(false);
        market.action(this,item,()->adapter.update(item));
    }

    private void toast(String text) {
        if(HalChatFunctionsLib.isAliveContext(this))Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
    }
}
