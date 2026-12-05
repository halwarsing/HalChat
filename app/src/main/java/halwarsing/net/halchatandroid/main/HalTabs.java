package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import halwarsing.net.halchatandroid.R;

/* tab - нижние вкладки (layout/hal_tabbar)
0 - чаты (MainActivity)
1 - обзор (MeetActivity)
2 - магазин (MarketActivity)
3 - профиль (ProfileActivity)
*/

//Нижние вкладки. Каждая вкладка - отдельная Activity над списком чатов, «назад» с вкладки ведёт на «Чаты»
public class HalTabs {
    protected static final int TAB_CHATS=0;
    protected static final int TAB_MEET=1;
    protected static final int TAB_MARKET=2;
    protected static final int TAB_PROFILE=3;
    private static final int[] TAB_IDS={R.id.tabChats,R.id.tabMeet,R.id.tabMarket,R.id.tabProfile};
    private static final Class<?>[] TAB_CLASSES={MainActivity.class,MeetActivity.class,MarketActivity.class,ProfileActivity.class};

    /**
     * Отмечает текущую вкладку и ставит переходы на остальные
     *
     * @param activity Экран с include layout/hal_tabbar
     * @param current Текущая вкладка (TAB_*)
     * @return void
     */
    protected static void setup(Activity activity,int current) {
        for(int i=0;i<TAB_IDS.length;i++) {
            int tab=i;
            View view=activity.findViewById(TAB_IDS[i]);
            view.setSelected(tab==current);
            view.setOnClickListener((View v)->open(activity,current,tab));
        }
        updateChatsBadge(activity);
    }

    /**
     * Бейдж на вкладке «Чаты»: сумма непрочитанных во всех чатах
     *
     * @param activity Экран с include layout/hal_tabbar
     * @return void
     */
    protected static void updateChatsBadge(Activity activity) {
        HalChat hc=((HalChatApp)activity.getApplicationContext()).getHalChat();
        if(!hc.isLogIn)return;
        int total=hc.chatGroupChats.getUnreadTotal();
        TextView badge=activity.findViewById(R.id.tabChatsBadge);
        badge.setVisibility(total>0?View.VISIBLE:View.GONE);
        badge.setText(ChatListAdapter.formatCounter(total));
    }

    private static void open(Activity activity,int current,int tab) {
        if(tab==current)return;
        activity.startActivity(tab==TAB_CHATS?MainActivity.getChatListIntent(activity):new Intent(activity,TAB_CLASSES[tab]));
        activity.overridePendingTransition(0,0);
        // Над списком чатов держим не больше одной вкладки, чтобы «назад» вёл на «Чаты»
        if(current!=TAB_CHATS) {
            activity.finish();
            activity.overridePendingTransition(0,0);
        }
    }
}
