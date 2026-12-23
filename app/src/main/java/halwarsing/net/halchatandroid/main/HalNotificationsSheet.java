package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HNNotification;

//Нижняя панель по колокольчику: последние 5 уведомлений HalNet
final class HalNotificationsSheet {
    private static final String TAG="HCANTF";
    private static final float MAX_HEIGHT_PART=0.8f; //80 % высоты экрана
    private static final int MAX_LINES=3;

    private final Activity activity;
    private final HalChat hc;
    private final BottomSheetDialog sheet;
    private final View loading,empty,error,footer;
    private final RecyclerView list;
    private final HalNotificationAdapter adapter;
    //Новые остаются подсвеченными, пока панель открыта, хотя на сервере уже прочитаны
    private final Set<Long> newUids=new HashSet<>();
    private long shownUid=-1;
    private final Runnable listener=this::onChanged;

    private HalNotificationsSheet(Activity activity,HalChat hc) {
        this.activity=activity;
        this.hc=hc;
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_hn_notifications);
        BottomSheetBehavior<FrameLayout> behavior=sheet.getBehavior();
        behavior.setMaxHeight((int)(activity.getResources().getDisplayMetrics().heightPixels*MAX_HEIGHT_PART));
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);

        loading=sheet.findViewById(R.id.ntfLoading);
        empty=sheet.findViewById(R.id.ntfEmpty);
        error=sheet.findViewById(R.id.ntfError);
        footer=sheet.findViewById(R.id.ntfFooter);
        list=sheet.findViewById(R.id.ntfList);
        adapter=new HalNotificationAdapter(activity,hc,MAX_LINES,sheet::dismiss);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(adapter);
        sheet.findViewById(R.id.ntfRetry).setOnClickListener((View v)->load());
        sheet.findViewById(R.id.ntfAll).setOnClickListener((View v)->{
            sheet.dismiss();
            activity.startActivity(new Intent(activity,NotificationsActivity.class));
        });
        sheet.setOnDismissListener(d->HalNotifications.removeListener(listener));
    }

    /**
     * Открывает панель и отмечает уведомления прочитанными, когда они показаны
     *
     * @param activity Экран
     * @param hc HalChat
     * @return void
     */
    static void show(Activity activity,HalChat hc) {
        HalNotificationsSheet s=new HalNotificationsSheet(activity,hc);
        s.sheet.show();
        s.load();
    }

    private void load() {
        showState(loading);
        HalNotifications.load(hc,false).whenComplete((items,e)->activity.runOnUiThread(()->{
            if(!sheet.isShowing()||!HalChatFunctionsLib.isAliveContext(activity))return;
            if(e!=null) {
                Log.e(TAG,"getNotifications",e);
                showState(error);
                return;
            }
            showItems(items);
            HalNotifications.addListener(listener);
        }));
    }

    //Пока панель открыта, пришло новое
    private void onChanged() {
        //При повороте экран уничтожается без onDismiss
        if(!HalChatFunctionsLib.isAliveContext(activity)) {
            HalNotifications.removeListener(listener);
            return;
        }
        List<HNNotification> items=HalNotifications.getLast();
        if(!items.isEmpty()&&items.get(0).uid>shownUid)showItems(items);
    }

    private void showItems(List<HNNotification> items) {
        for(HNNotification n:items) {
            if(n.isNew)newUids.add(n.uid);
            else n.isNew=newUids.contains(n.uid);
        }
        shownUid=items.isEmpty()?0:items.get(0).uid;
        int count=Math.max(HalNotifications.getCount(),newUids.size());
        TextView newCount=sheet.findViewById(R.id.ntfNewCount);
        newCount.setText(activity.getResources().getQuantityString(R.plurals.hn_ntf_new,count,count));
        newCount.setVisibility(count>0?View.VISIBLE:View.GONE);
        adapter.setRows(new ArrayList<>(items));
        showState(items.isEmpty()?empty:list);
        HalNotifications.check(hc);
    }

    private void showState(View shown) {
        for(View v:new View[]{loading,list,empty,error})v.setVisibility(v==shown?View.VISIBLE:View.GONE);
        footer.setVisibility(shown==list?View.VISIBLE:View.GONE);
    }
}
