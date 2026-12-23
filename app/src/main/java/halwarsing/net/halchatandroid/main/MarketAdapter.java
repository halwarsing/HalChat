package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMarketItem;

//Карточки каталога HalNetMarket
public class MarketAdapter extends RecyclerView.Adapter<MarketAdapter.MarketViewHolder> {
    private static final String TAG="HCAMARKETA";

    //Действия с карточкой, их выполняет экран
    public interface MarketActionsI {
        void onOpenItem(HCMarketItem item);
        void onActionItem(HCMarketItem item,Button btn);
    }

    private final List<HCMarketItem> items=new ArrayList<>();
    private final Activity activity;
    private final HalChat hc;
    private final MarketActionsI actions;

    public MarketAdapter(Activity activity,HalChat hc,MarketActionsI actions) {
        this.activity=activity;
        this.hc=hc;
        this.actions=actions;
    }

    @NonNull
    @Override
    public MarketViewHolder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
        return new MarketViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_market,parent,false));
    }

    @Override
    public void onBindViewHolder(@NonNull MarketViewHolder holder,int position) {
        HCMarketItem item=items.get(position);
        holder.boundId=item.id;
        holder.title.setText(item.title);
        String ver=HalChatMarket.versionText(item);
        holder.version.setText(ver);
        holder.version.setVisibility(ver.isEmpty()?View.GONE:View.VISIBLE);
        holder.category.setText(HalChatMarket.categoryText(item.category)+(item.author.isEmpty()?"":" · "+item.author));
        holder.desc.setText(item.description);
        holder.desc.setVisibility(item.description.isEmpty()?View.GONE:View.VISIBLE);
        holder.meta.setText("Обновлено: "+HalChatMarket.formatDate(item.updatedAt.isEmpty()?item.createdAt:item.updatedAt));
        holder.price.setText(HalChatMarket.priceText(item));
        bindAction(holder,item);
        bindIcon(holder,item);
        holder.itemView.setOnClickListener((View v)->actions.onOpenItem(item));
    }

    private void bindAction(MarketViewHolder holder,HCMarketItem item) {
        String label=HalChatMarket.actionLabel(item);
        holder.action.setVisibility(label==null?View.GONE:View.VISIBLE);
        if(label==null)return;
        holder.action.setText(label);
        holder.action.setEnabled(HalChatMarket.isActionEnabled(item));
        holder.action.setOnClickListener((View v)->actions.onActionItem(item,holder.action));
    }

    private void bindIcon(MarketViewHolder holder,HCMarketItem item) {
        if(HalChatFunctionsLib.isAliveContext(activity))Glide.with(activity).clear(holder.icon);
        holder.icon.setImageResource(R.drawable.ic_market);
        if(item.icon.isEmpty())return;
        hc.hd.getFileForView(item.icon).thenAccept(file->new Handler(Looper.getMainLooper()).post(()->{
            if(file==null||holder.boundId!=item.id||!HalChatFunctionsLib.isAliveContext(activity))return;
            Glide.with(activity)
                    .load(file)
                    .override(150,150)
                    .placeholder(R.drawable.ic_market)
                    .into(holder.icon);
        })).exceptionally(error->{
            Log.e(TAG,"Не удалось загрузить иконку "+item.icon,error);
            return null;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public void clear() {
        items.clear();
        notifyDataSetChanged();
    }

    /**
     * Добавляет страницу без дублей (каталог мог сдвинуться между запросами)
     *
     * @param list Товары страницы
     * @return void
     */
    public void addAll(List<HCMarketItem> list) {
        int start=items.size();
        for(HCMarketItem item:list) {
            if(indexOf(item.id)<0)items.add(item);
        }
        notifyItemRangeInserted(start,items.size()-start);
    }

    /**
     * Заменяет карточку товара новыми данными (после получения или покупки на сайте)
     *
     * @param item Товар
     * @return void
     */
    public void update(HCMarketItem item) {
        int i=indexOf(item.id);
        if(i<0)return;
        items.set(i,item);
        notifyItemChanged(i);
    }

    private int indexOf(long id) {
        for(int i=0;i<items.size();i++) {
            if(items.get(i).id==id)return i;
        }
        return -1;
    }

    public static class MarketViewHolder extends RecyclerView.ViewHolder {
        long boundId=-1;
        ImageView icon;
        TextView title,version,category,desc,meta,price;
        Button action;

        public MarketViewHolder(@NonNull View itemView) {
            super(itemView);
            icon=itemView.findViewById(R.id.marketIcon);
            title=itemView.findViewById(R.id.marketTitle);
            version=itemView.findViewById(R.id.marketVersion);
            category=itemView.findViewById(R.id.marketCategory);
            desc=itemView.findViewById(R.id.marketDesc);
            meta=itemView.findViewById(R.id.marketMeta);
            price=itemView.findViewById(R.id.marketPrice);
            action=itemView.findViewById(R.id.marketAction);
        }
    }
}
