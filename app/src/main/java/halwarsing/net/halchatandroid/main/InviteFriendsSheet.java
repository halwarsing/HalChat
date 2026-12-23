package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import halwarsing.net.halchatandroid.R;

//«Пригласить друзей» (sheet_invite_friends): личная ссылка, «Копировать» и системное «Поделиться»
public final class InviteFriendsSheet {
    private InviteFriendsSheet() {
    }

    /**
     * Показывает панель с личной ссылкой
     *
     * @param activity Экран
     * @param hc HalChat
     * @return void
     */
    public static void show(Activity activity,HalChat hc) {
        create(activity,hc).show();
    }

    /**
     * Та же панель после первого входа, если чатов нет
     *
     * @param activity Экран
     * @param hc HalChat
     * @param onClosed Панель закрыли
     * @return void
     */
    public static void showWelcome(Activity activity,HalChat hc,Runnable onClosed) {
        BottomSheetDialog sheet=create(activity,hc);
        ((ImageView)sheet.findViewById(R.id.invHero)).setImageResource(R.drawable.ic_sparkle);
        ((TextView)sheet.findViewById(R.id.invTitle)).setText(R.string.inv_first_title);
        ((TextView)sheet.findViewById(R.id.invText)).setText(R.string.inv_first_text);
        ((TextView)sheet.findViewById(R.id.invDone)).setText(R.string.inv_later);
        sheet.setOnDismissListener(d->onClosed.run());
        sheet.show();
    }

    private static BottomSheetDialog create(Activity activity,HalChat hc) {
        String url=HalLinks.getNickUrl(hc.nickname);
        BottomSheetDialog sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_invite_friends);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);

        ((TextView)sheet.findViewById(R.id.linkText)).setText(HalLinks.getNickText(hc.nickname));
        sheet.findViewById(R.id.linkCopy).setOnClickListener((View v)->{
            HalChatFunctionsLib.setClipboard(activity,"HalChat",url);
            Toast.makeText(activity,R.string.inv_copied,Toast.LENGTH_SHORT).show();
        });
        sheet.findViewById(R.id.invShare).setOnClickListener((View v)->{
            Intent send=new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT,activity.getString(R.string.inv_share_text,url));
            activity.startActivity(Intent.createChooser(send,activity.getString(R.string.inv_title)));
        });
        sheet.findViewById(R.id.invMyQr).setOnClickListener((View v)->QrCardActivity.showMine(activity));
        sheet.findViewById(R.id.invDone).setOnClickListener((View v)->sheet.dismiss());
        return sheet;
    }
}
