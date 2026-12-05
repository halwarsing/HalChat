package halwarsing.net.halchatandroid.main;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMarketItem;

//HalNetMarket: карточка товара (как market/item.php). Покупка за HBN - на сайте
public class MarketItemActivity extends AppCompatActivity {
    private static final String TAG="HCAMARKETITEM";
    private static final int RELATED_MAX=6;

    private HalChat hc;
    private HalChatMarket market;
    private long itemId;
    //true - товар открыт из раздела 18+: «Похожие» берутся оттуда же
    private boolean adult;
    private HCMarketItem item=null;
    //Ушли на сайт за покупкой: после возврата перечитываем товар
    private boolean openedSite=false;
    //Ответ устаревшего запроса (повтор, возврат с сайта) отбрасывается по reqId
    private int reqId=0;

    //Views
    private View content,stateView;
    private ProgressBar progress;
    private ImageView icon;
    private TextView title,category,meta,price,hint,descTitle,desc,specs,relatedTitle,stateTitle,stateText;
    private Button action,demo;
    private LinearLayout related;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_market_item);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left,systemBars.top,systemBars.right,systemBars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        itemId=getIntent().getLongExtra("id",-1);
        adult=getIntent().getBooleanExtra("adult",false);
        if(!hc.isLogIn||itemId<=0) {
            finish();
            return;
        }
        market=new HalChatMarket(hc);
        if(savedInstanceState!=null)openedSite=savedInstanceState.getBoolean("openedSite");

        content=findViewById(R.id.marketItemContent);
        stateView=findViewById(R.id.marketItemState);
        progress=findViewById(R.id.marketItemProgress);
        icon=findViewById(R.id.marketItemIcon);
        title=findViewById(R.id.marketItemTitle);
        category=findViewById(R.id.marketItemCategory);
        meta=findViewById(R.id.marketItemMeta);
        price=findViewById(R.id.marketItemPrice);
        hint=findViewById(R.id.marketItemHint);
        descTitle=findViewById(R.id.marketItemDescTitle);
        desc=findViewById(R.id.marketItemDesc);
        specs=findViewById(R.id.marketItemSpecs);
        relatedTitle=findViewById(R.id.marketItemRelatedTitle);
        related=findViewById(R.id.marketItemRelated);
        stateTitle=findViewById(R.id.marketItemStateTitle);
        stateText=findViewById(R.id.marketItemStateText);
        action=findViewById(R.id.marketItemAction);
        demo=findViewById(R.id.marketItemDemo);

        findViewById(R.id.marketItemBack).setOnClickListener((View v)->finish());
        findViewById(R.id.marketItemRetry).setOnClickListener((View v)->load());
        action.setOnClickListener((View v)->onAction());

        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("openedSite",openedSite);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(openedSite) {
            openedSite=false;
            load();
        }
    }

    private void load() {
        final int id=++reqId;
        stateView.setVisibility(View.GONE);
        if(item==null)progress.setVisibility(View.VISIBLE);
        market.getItem(itemId).thenAccept(res->runOnUiThread(()->onItem(id,res))).exceptionally(error->{
            Log.e(TAG,"load",error);
            runOnUiThread(()->onItem(id,null));
            return null;
        });
    }

    private void onItem(int id,JSONObject res) {
        if(id!=reqId||!HalChatFunctionsLib.isAliveContext(this))return;
        progress.setVisibility(View.GONE);
        JSONObject o=res==null?null:res.optJSONObject("result");
        if(!HalChatMarket.isOk(res)||o==null) {
            //Товар уже показан (перечитывали после сайта) - оставляем как есть
            if(item!=null)return;
            content.setVisibility(View.GONE);
            stateTitle.setText(res==null?"Нет связи с сервером":"Товар не найден");
            stateText.setText(res==null?"Проверьте интернет и попробуйте ещё раз.":res.optString("error"));
            stateView.setVisibility(View.VISIBLE);
            return;
        }
        boolean first=item==null;
        item=new HCMarketItem(o);
        content.setVisibility(View.VISIBLE);
        bindItem();
        if(first)loadRelated();
    }

    private void bindItem() {
        title.setText(item.title.isEmpty()?"Без названия":item.title);
        String ver=HalChatMarket.versionText(item);
        category.setText(HalChatMarket.categoryText(item.category)+(ver.isEmpty()?"":" · "+ver));
        meta.setText("Автор: "+(item.author.isEmpty()?"—":item.author)
                +"\nОбновлено: "+HalChatMarket.formatDate(item.updatedAt)+" · Создано: "+HalChatMarket.formatDate(item.createdAt));
        String priceText=HalChatMarket.priceText(item);
        price.setText(priceText);
        price.setVisibility(priceText.isEmpty()?View.GONE:View.VISIBLE);
        bindAction();
        long demoId=item.isAI()?HalChatMarket.demoOf(item.id):-1;
        demo.setVisibility(demoId>0?View.VISIBLE:View.GONE);
        demo.setOnClickListener((View v)->HalChatMarket.openItem(this,demoId,adult));
        descTitle.setText(item.isAI()?"Об ИИ-персонаже":"Описание");
        desc.setText(HalChatMarket.formatDescription(item.description));
        specs.setText("Категория: "+HalChatMarket.categoryText(item.category)
                +"\nВерсия: "+(item.version.isEmpty()?"—":item.version)
                +"\nВерсия кода: "+item.versionCode
                +"\nАвтор: "+(item.author.isEmpty()?"—":item.author)
                +"\nПокупок: "+item.popularity);
        if(!item.icon.isEmpty())HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,item.icon,icon);
    }

    private void bindAction() {
        String label=HalChatMarket.actionLabel(item);
        action.setVisibility(label==null?View.GONE:View.VISIBLE);
        hint.setVisibility(!item.hasItem&&!item.isFree&&label!=null?View.VISIBLE:View.GONE);
        if(label==null)return;
        action.setText(label);
        action.setEnabled(HalChatMarket.isActionEnabled(item));
    }

    private void onAction() {
        if(item==null)return;
        if(!item.hasItem&&!item.isFree)openedSite=true;
        action.setEnabled(false);
        market.action(this,item,()->{
            if(HalChatFunctionsLib.isAliveContext(this))bindAction();
        });
    }

    //Related

    private void loadRelated() {
        //У ИИ в выдаче могут быть демо и черновик, они отсеиваются - берём с запасом, как сайт (30)
        int limit=item.isAI()?30:RELATED_MAX+2;
        market.search("",adult,Collections.singletonList(item.category),false,"pop",0,limit).thenAccept(res->{
            if(!HalChatMarket.isOk(res))return;
            List<HCMarketItem> list=MarketActivity.parseItems(res);
            runOnUiThread(()->showRelated(list));
        }).exceptionally(error->{
            Log.e(TAG,"loadRelated",error);
            return null;
        });
    }

    private void showRelated(List<HCMarketItem> list) {
        if(!HalChatFunctionsLib.isAliveContext(this))return;
        related.removeAllViews();
        int count=0;
        for(HCMarketItem r:list) {
            if(r.id==item.id||(item.isAI()&&HalChatMarket.isHiddenInRelated(r.id)))continue;
            if(count++>=RELATED_MAX)break;
            String p=HalChatMarket.priceText(r);
            String text=r.author.isEmpty()||p.isEmpty()?r.author+p:r.author+" · "+p;
            HalChatMarket.addRow(this,hc.hd,related,r.icon,r.title,text,()->HalChatMarket.openItem(this,r.id,adult));
        }
        relatedTitle.setText(item.isAI()?"Похожие ИИ-персонажи":"Похожие товары");
        relatedTitle.setVisibility(count>0?View.VISIBLE:View.GONE);
    }
}
