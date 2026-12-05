package halwarsing.net.halchatandroid.main;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.tabs.TabLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMeet;

/* tab - вкладки HalChatMeet
0 - лента
1 - давно не заходили (нет активности 30 дней)
2 - сохранённое
3 - мои публикации
*/

//HalChatMeet: лента открытых чатов и людей, сохранённое и мои публикации. Только онлайн, без кэша
public class MeetActivity extends AppCompatActivity implements MeetAdapter.MeetActionsI {
    private static final String TAG="HCAMEETACT";
    private static final int TAB_FEED=0;
    private static final int TAB_INACTIVE=1;
    private static final int TAB_SAVED=2;
    private static final int TAB_MINE=3;
    private static final int PAGE_PRELOAD=5;
    //300 - пауза после ввода поиска, мс
    private static final long SEARCH_DELAY=300;

    private HalChat hc;
    private HalChatMeet meet;
    private MeetAdapter adapter;
    //Ответ hcmeet.config
    private JSONObject config=null;

    //Filters
    private int tab=TAB_FEED;
    private String search="";
    private String sort="popular";
    private String kind="all";
    private final LinkedHashSet<Long> tags=new LinkedHashSet<>();

    //Paging: ответ устаревшего запроса (сменились фильтры или вкладка) отбрасывается по reqId
    private int reqId=0;
    private int offset=0;
    private boolean hasMore=false;
    private boolean loading=false;

    //Age
    private String ageDate=null;

    //Views
    private TabLayout tabsView;
    private LinearLayout filtersView;
    private EditText searchInput;
    private ChipGroup kindGroup;
    private ChipGroup filterTags;
    private RecyclerView listView;
    private ProgressBar progress;
    private LinearLayout stateView;
    private TextView stateTitle,stateText;
    private Button stateBtn,publishBtn;
    private View ageView;
    private TextView ageText,ageError;
    private Button ageDateBtn,ageConfirmBtn;

    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable=this::applySearch;
    private ActivityResultLauncher<Intent> detailsLauncher;
    private ActivityResultLauncher<Intent> editorLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_meet);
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
        meet=new HalChatMeet(hc);
        restoreState(savedInstanceState);

        detailsLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
            Intent data=r.getData();
            if(r.getResultCode()!=RESULT_OK||data==null)return;
            HCMeet m=adapter.get(data.getLongExtra("uid",-1));
            boolean fav=data.getBooleanExtra("isFavorite",false);
            if(m!=null&&m.isFavorite!=fav) {
                m.setFavorite(fav);
                applyFavorite(m);
            }
        });
        editorLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
            if(r.getResultCode()!=RESULT_OK)return;
            toast("Отправлено на проверку");
            if(tab==TAB_MINE) {
                reload();
            } else {
                selectTab(TAB_MINE);
            }
        });

        initViews();

        if(config!=null) {
            applyConfig();
        } else {
            loadConfig();
        }
    }

    private void restoreState(Bundle state) {
        if(state==null)return;
        try {
            String cfg=state.getString("config");
            if(cfg!=null)config=new JSONObject(cfg);
        } catch (Exception e) {
            Log.e(TAG,"restoreState",e);
        }
        tab=state.getInt("tab",TAB_FEED);
        search=state.getString("search","");
        sort=state.getString("sort","popular");
        kind=state.getString("kind","all");
        ageDate=state.getString("ageDate");
        long[] saved=state.getLongArray("tags");
        if(saved!=null)for(long t:saved)tags.add(t);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if(config!=null)outState.putString("config",config.toString());
        outState.putInt("tab",tab);
        outState.putString("search",search);
        outState.putString("sort",sort);
        outState.putString("kind",kind);
        outState.putString("ageDate",ageDate);
        long[] arr=new long[tags.size()];
        int i=0;
        for(long t:tags)arr[i++]=t;
        outState.putLongArray("tags",arr);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(searchRunnable);
        super.onDestroy();
    }

    private void initViews() {
        tabsView=findViewById(R.id.meetTabs);
        filtersView=findViewById(R.id.meetFilters);
        searchInput=findViewById(R.id.meetSearch);
        kindGroup=findViewById(R.id.meetKind);
        filterTags=findViewById(R.id.meetFilterTags);
        listView=findViewById(R.id.meetList);
        progress=findViewById(R.id.meetProgress);
        stateView=findViewById(R.id.meetState);
        stateTitle=findViewById(R.id.meetStateTitle);
        stateText=findViewById(R.id.meetStateText);
        stateBtn=findViewById(R.id.meetStateBtn);
        publishBtn=findViewById(R.id.meetPublishBtn);
        ageView=findViewById(R.id.meetAge);
        ageText=findViewById(R.id.meetAgeText);
        ageError=findViewById(R.id.meetAgeError);
        ageDateBtn=findViewById(R.id.meetAgeDate);
        ageConfirmBtn=findViewById(R.id.meetAgeConfirm);
        Spinner sortSpinner=findViewById(R.id.meetSort);

        findViewById(R.id.meetBack).setOnClickListener((View v)->finish());
        HalTabs.setup(this,HalTabs.TAB_MEET);
        publishBtn.setOnClickListener((View v)->openEditor(null));

        //Tabs
        int[] tabNames=new int[]{R.string.meet_tab_feed,R.string.meet_tab_inactive,R.string.meet_tab_saved,R.string.meet_tab_mine};
        for(int name:tabNames)tabsView.addTab(tabsView.newTab().setText(name),false);
        TabLayout.Tab current=tabsView.getTabAt(tab);
        if(current!=null)current.select();
        tabsView.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab t) {
                setTab(t.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab t) {}

            @Override
            public void onTabReselected(TabLayout.Tab t) {}
        });

        //List
        LinearLayoutManager lm=new LinearLayoutManager(this);
        listView.setLayoutManager(lm);
        adapter=new MeetAdapter(this,hc,this);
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

        kindGroup.check(kind.equals("chat")?R.id.meetKindChat:(kind.equals("person")?R.id.meetKindPerson:R.id.meetKindAll));
        kindGroup.setOnCheckedStateChangeListener((ChipGroup g,List<Integer> ids)->{
            int id=ids.isEmpty()?R.id.meetKindAll:ids.get(0);
            String k=id==R.id.meetKindChat?"chat":(id==R.id.meetKindPerson?"person":"all");
            if(k.equals(kind))return;
            kind=k;
            reload();
        });

        sortSpinner.setSelection(sort.equals("date")?1:0,false);
        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                String s=position==1?"date":"popular";
                if(s.equals(sort))return;
                sort=s;
                reload();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        //Age
        ageDateBtn.setOnClickListener((View v)->pickAgeDate());
        ageConfirmBtn.setOnClickListener((View v)->confirmAge());
        if(ageDate!=null)ageDateBtn.setText(formatAgeDate(ageDate));
    }

    //Config

    private void loadConfig() {
        hideState();
        progress.setVisibility(View.VISIBLE);
        meet.getConfig().thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            progress.setVisibility(View.GONE);
            if(!HalChatMeet.isOk(res)) {
                showState("Не удалось загрузить",res.optString("error"),getString(R.string.meet_retry),this::loadConfig);
                return;
            }
            config=res;
            applyConfig();
        })).exceptionally(error->{
            Log.e(TAG,"loadConfig",error);
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                progress.setVisibility(View.GONE);
                showState("Нет связи с сервером","Проверьте интернет и попробуйте ещё раз.",getString(R.string.meet_retry),this::loadConfig);
            });
            return null;
        });
    }

    /**
     * Показывает Meet или проверку возраста по config. Взрослому строит теги фильтра и грузит вкладку
     *
     * @return void
     */
    private void applyConfig() {
        String age=config.optString("age");
        boolean adult="adult".equals(age);
        tabsView.setVisibility(adult?View.VISIBLE:View.GONE);
        filtersView.setVisibility(adult&&tab!=TAB_MINE?View.VISIBLE:View.GONE);
        listView.setVisibility(adult?View.VISIBLE:View.GONE);
        publishBtn.setVisibility(adult?View.VISIBLE:View.GONE);
        ageView.setVisibility(adult?View.GONE:View.VISIBLE);
        if(!adult) {
            showAgeGate("child".equals(age));
            return;
        }
        HalChatMeet.fillTagChips(this,filterTags,config.optJSONArray("tags"),tags,this::reload);
        reload();
    }

    //Age

    private void showAgeGate(boolean child) {
        hideState();
        ageError.setVisibility(View.GONE);
        ageText.setText(child?"HalChatMeet доступен только с 18 лет.":getString(R.string.meet_age_text));
        ageDateBtn.setVisibility(child?View.GONE:View.VISIBLE);
        ageConfirmBtn.setVisibility(child?View.GONE:View.VISIBLE);
    }

    private void pickAgeDate() {
        Calendar c=Calendar.getInstance();
        int year=2000,month=0,day=1;
        if(ageDate!=null) {
            String[] p=ageDate.split("-");
            year=Integer.parseInt(p[0]);
            month=Integer.parseInt(p[1])-1;
            day=Integer.parseInt(p[2]);
        }
        DatePickerDialog dialog=new DatePickerDialog(this,(view,y,m,d)->{
            ageDate=String.format(Locale.US,"%04d-%02d-%02d",y,m+1,d);
            ageDateBtn.setText(formatAgeDate(ageDate));
            ageError.setVisibility(View.GONE);
        },year,month,day);
        dialog.getDatePicker().setMaxDate(c.getTimeInMillis());
        dialog.show();
    }

    private static String formatAgeDate(String date) {
        String[] p=date.split("-");
        return p[2]+"."+p[1]+"."+p[0];
    }

    private void confirmAge() {
        if(ageDate==null) {
            showAgeError("Укажите дату рождения");
            return;
        }
        ageConfirmBtn.setEnabled(false);
        meet.confirmAge(ageDate).thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            ageConfirmBtn.setEnabled(true);
            if(!HalChatMeet.isOk(res)) {
                showAgeError(res.optString("error"));
            } else if("adult".equals(res.optString("age"))) {
                loadConfig();
            } else {
                showAgeGate(true);
            }
        })).exceptionally(error->{
            Log.e(TAG,"confirmAge",error);
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                ageConfirmBtn.setEnabled(true);
                showAgeError("Нет связи с сервером, попробуйте ещё раз");
            });
            return null;
        });
    }

    private void showAgeError(String text) {
        ageError.setText(text);
        ageError.setVisibility(View.VISIBLE);
    }

    //Tabs and loading

    private void selectTab(int t) {
        TabLayout.Tab tabView=tabsView.getTabAt(t);
        if(tabView!=null)tabView.select();
    }

    private void setTab(int t) {
        tab=t;
        filtersView.setVisibility(t==TAB_MINE?View.GONE:View.VISIBLE);
        reload();
    }

    private void applySearch() {
        String v=searchInput.getText().toString().trim();
        if(v.equals(search))return;
        search=v;
        reload();
    }

    private void reload() {
        if(config==null)return;
        reqId++;
        loading=false;
        offset=0;
        hasMore=false;
        hideState();
        adapter.reset(tab==TAB_MINE?MeetAdapter.MODE_MINE:MeetAdapter.MODE_FEED);
        if(tab==TAB_MINE) {
            loadMine();
        } else {
            loadPage();
        }
    }

    private void loadPage() {
        if(loading)return;
        loading=true;
        final int id=reqId;
        if(offset==0)progress.setVisibility(View.VISIBLE);
        meet.list(search,sort,kind,new ArrayList<>(tags),offset,tab==TAB_SAVED,tab==TAB_INACTIVE)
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
        if(!HalChatMeet.isOk(res)) {
            hasMore=false;
            String error=res==null?"Проверьте интернет и попробуйте ещё раз.":res.optString("error");
            if(offset>0) {
                toast(error);
            } else {
                showState("Не удалось загрузить",error,getString(R.string.meet_retry),this::reload);
            }
            return;
        }
        List<HCMeet> list=parseMeets(res);
        adapter.addAll(list);
        offset=res.optInt("nextOffset",offset+list.size());
        hasMore=res.optBoolean("hasMore");
        if(adapter.getItemCount()==0&&!hasMore) {
            showEmpty();
        } else {
            //Страница могла не заполнить экран - прокрутки не будет, догружаем сразу
            listView.post(this::checkLoadMore);
        }
    }

    private void checkLoadMore() {
        if(!hasMore||loading||tab==TAB_MINE)return;
        LinearLayoutManager lm=(LinearLayoutManager)listView.getLayoutManager();
        if(lm!=null&&lm.findLastVisibleItemPosition()>=adapter.getItemCount()-PAGE_PRELOAD)loadPage();
    }

    private void loadMine() {
        final int id=reqId;
        progress.setVisibility(View.VISIBLE);
        meet.mine().thenAccept(res->runOnUiThread(()->onMine(id,res))).exceptionally(error->{
            Log.e(TAG,"loadMine",error);
            runOnUiThread(()->onMine(id,null));
            return null;
        });
    }

    private void onMine(int id,JSONObject res) {
        if(id!=reqId||!HalChatFunctionsLib.isAliveContext(this))return;
        progress.setVisibility(View.GONE);
        if(!HalChatMeet.isOk(res)) {
            showState("Не удалось загрузить",res==null?"Проверьте интернет и попробуйте ещё раз.":res.optString("error"),getString(R.string.meet_retry),this::reload);
            return;
        }
        adapter.addAll(parseMeets(res));
        if(adapter.getItemCount()==0)showMineEmpty();
    }

    private static List<HCMeet> parseMeets(JSONObject res) {
        List<HCMeet> list=new ArrayList<>();
        JSONArray arr=res.optJSONArray("meets");
        if(arr==null)return list;
        for(int i=0;i<arr.length();i++) {
            JSONObject o=arr.optJSONObject(i);
            if(o!=null)list.add(new HCMeet(o));
        }
        return list;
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

    private boolean hasFilters() {
        return !search.isEmpty()||!kind.equals("all")||!tags.isEmpty();
    }

    private void showEmpty() {
        if(hasFilters()) {
            showState("Ничего не нашлось","Попробуйте изменить запрос или убрать часть фильтров.","Сбросить фильтры",this::resetFilters);
        } else if(tab==TAB_INACTIVE) {
            showState("Здесь пока пусто","Анкеты попадают сюда, если в них не было активности 30 дней.",null,null);
        } else if(tab==TAB_SAVED) {
            showState("Пока ничего не сохранено","Нажмите ☆ на карточке, чтобы вернуться к ней позже.",null,null);
        } else {
            showState("Здесь пока пусто","Станьте первым: опубликуйте свой чат или профиль.",getString(R.string.meet_publish),()->openEditor(null));
        }
    }

    private void showMineEmpty() {
        showState("У вас пока нет публикаций","Опубликуйте чат или профиль, чтобы вас нашли по интересам.",getString(R.string.meet_publish),()->openEditor(null));
    }

    private void resetFilters() {
        handler.removeCallbacks(searchRunnable);
        search="";
        kind="all";
        tags.clear();
        searchInput.setText("");
        kindGroup.check(R.id.meetKindAll);
        HalChatMeet.fillTagChips(this,filterTags,config.optJSONArray("tags"),tags,this::reload);
        reload();
    }

    //Card actions

    @Override
    public void onOpenMeet(HCMeet m) {
        Intent intent=new Intent(this,MeetDetailsActivity.class);
        intent.putExtra("meet",m.json.toString());
        detailsLauncher.launch(intent);
    }

    @Override
    public void onActionMeet(HCMeet m,Button btn) {
        btn.setEnabled(false);
        meet.join(this,m,()->btn.setEnabled(true));
    }

    @Override
    public void onFavoriteMeet(HCMeet m) {
        boolean value=!m.isFavorite;
        meet.favorite(m.uid,value).thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(!HalChatMeet.isOk(res)) {
                toast(res.optString("error"));
                return;
            }
            m.setFavorite(value);
            toast(value?"Сохранено":"Убрано из сохранённого");
            applyFavorite(m);
        })).exceptionally(error->{
            Log.e(TAG,"favorite",error);
            runOnUiThread(()->toast("Нет связи с сервером"));
            return null;
        });
    }

    /**
     * Обновляет звезду на карточке. Во вкладке «Сохранённое» убранная карточка удаляется
     *
     * @param m Публикация с новым isFavorite
     * @return void
     */
    private void applyFavorite(HCMeet m) {
        if(tab==TAB_SAVED&&!m.isFavorite) {
            adapter.remove(m.uid);
            if(adapter.getItemCount()==0&&!hasMore)showEmpty();
        } else {
            adapter.update(m);
        }
    }

    @Override
    public void onEditMeet(HCMeet m) {
        openEditor(m);
    }

    @Override
    public void onDeleteMeet(HCMeet m) {
        new AlertDialog.Builder(this)
                .setMessage("Удалить публикацию «"+m.name+"»?")
                .setPositiveButton(R.string.meet_delete,(d,w)->meet.delete(m.uid).thenAccept(res->runOnUiThread(()->{
                    if(!HalChatFunctionsLib.isAliveContext(this))return;
                    if(!HalChatMeet.isOk(res)) {
                        toast(res.optString("error"));
                        return;
                    }
                    adapter.remove(m.uid);
                    toast("Публикация удалена");
                    if(tab==TAB_MINE&&adapter.getItemCount()==0)showMineEmpty();
                })).exceptionally(error->{
                    Log.e(TAG,"delete",error);
                    runOnUiThread(()->toast("Нет связи с сервером"));
                    return null;
                }))
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }

    /**
     * Редактор публикации
     *
     * @param m Публикация для правки или null - новая
     * @return void
     */
    private void openEditor(HCMeet m) {
        if(config==null)return;
        Intent intent=new Intent(this,MeetEditorActivity.class);
        intent.putExtra("config",config.toString());
        if(m!=null)intent.putExtra("meet",m.json.toString());
        editorLauncher.launch(intent);
    }

    private void toast(String text) {
        if(HalChatFunctionsLib.isAliveContext(this))Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
    }
}
