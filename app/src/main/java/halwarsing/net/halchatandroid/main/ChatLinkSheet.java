package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.util.Log;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONException;
import org.json.JSONObject;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

//«Ссылка на чат» (sheet_chat_link): с паролем или без, короткая ссылка, «Копировать» и «Поделиться»
public class ChatLinkSheet {
    private static final String TAG="HCALINK";
    private static final String JOIN_URL="https://halchat.halwarsing.net/join/";
    private static final String SHORT_URL="https://halch.at/c/";

    private final Activity activity;
    private final HalChat hc;
    private final HCChat chat;
    private final boolean hasPassword;
    private final BottomSheetDialog sheet;

    //Ссылки. hash считается в фоне (100000 проходов), до этого ссылки с паролем нет
    private String hash;
    private String shortUrl;
    private String url;

    //Views
    private final TextView linkText;
    private final Switch pswSwitch;
    private final View shortRow;

    private ChatLinkSheet(Activity activity,HalChat hc,HCChat chat) {
        this.activity=activity;
        this.hc=hc;
        this.chat=chat;
        hasPassword=hc.chatGroupChats.hasPasswordChat(chat.chatUID);
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_chat_link);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        linkText=sheet.findViewById(R.id.linkText);
        pswSwitch=sheet.findViewById(R.id.linkPswSwitch);
        shortRow=sheet.findViewById(R.id.linkShort);

        pswSwitch.setChecked(hasPassword);
        pswSwitch.setEnabled(hasPassword);
        pswSwitch.setOnCheckedChangeListener((v,checked)->update());
        shortRow.setOnClickListener((View v)->confirmShort());
        sheet.findViewById(R.id.linkQr).setOnClickListener((View v)->{
            if(url!=null)QrCardActivity.showChat(activity,chat.chatUID,url);
        });
        sheet.findViewById(R.id.linkCopy).setOnClickListener((View v)->copy());
        sheet.findViewById(R.id.linkShare).setOnClickListener((View v)->share());
        update();
        if(hasPassword)loadHash();
    }

    /**
     * Показывает ссылку на чат
     *
     * @param activity Экран
     * @param hc HalChat
     * @param chat Чат
     * @return void
     */
    public static void show(Activity activity,HalChat hc,HCChat chat) {
        new ChatLinkSheet(activity,hc,chat).sheet.show();
    }

    /**
     * Ссылка-приглашение в чат
     *
     * @param chat Чат
     * @param hash Str2Hash(пароль,100,10), null - ссылка без пароля
     * @return https://halchat.halwarsing.net/join/...
     */
    protected static String getJoinUrl(HCChat chat,String hash) {
        return JOIN_URL+chat.id+(hash==null?"":"/"+hash+"#"+chat.password);
    }

    private void loadHash() {
        TaskExecutorManager.getInstance().submitDecryptChatActivity("chatLink",()->{
            String h=hc.hh.Str2Hash(chat.password,100,10);
            activity.runOnUiThread(()->{
                hash=h;
                update();
            });
            return null;
        });
    }

    private void update() {
        boolean withPassword=pswSwitch.isChecked();
        if(!withPassword)url=getJoinUrl(chat,null);
        else if(shortUrl!=null)url=shortUrl;
        else url=hash==null?null:getJoinUrl(chat,hash);
        linkText.setText(url==null?"…":url.substring("https://".length()));
        int desc=withPassword?R.string.inv_psw_on:R.string.inv_psw_off;
        ((TextView)sheet.findViewById(R.id.linkPswDesc)).setText(hasPassword?desc:R.string.inv_psw_none);
        shortRow.setVisibility(withPassword&&shortUrl==null?View.VISIBLE:View.GONE);
    }

    private void copy() {
        if(url==null)return;
        HalChatFunctionsLib.setClipboard(activity,"HalChat",url);
        Toast.makeText(activity,R.string.inv_copied,Toast.LENGTH_SHORT).show();
    }

    private void share() {
        if(url==null)return;
        Intent send=new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT,url);
        activity.startActivity(Intent.createChooser(send,activity.getString(R.string.inv_link_title)));
    }

    private void confirmShort() {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.inv_short_confirm_title)
                .setMessage(R.string.inv_short_confirm)
                .setPositiveButton(R.string.inv_short_create,(d,which)->createShort())
                .setNegativeButton("Отмена",null)
                .show();
    }

    /**
     * Создаёт короткую ссылку (пароль чата сохраняется на сервере, пользователь это подтвердил) и копирует её
     *
     * @return void
     */
    private void createShort() {
        JSONObject params=new JSONObject();
        try {
            params.put("chatId",chat.chatUID);
            params.put("psw",chat.password);
        } catch(JSONException e) {
            Log.e(TAG,"createShortLink",e);
            return;
        }
        shortRow.setEnabled(false);
        hc.hcapi.apiReq("createShortLink",params).whenComplete((res,error)->activity.runOnUiThread(()->{
            if(!sheet.isShowing()||!HalChatFunctionsLib.isAliveContext(activity))return;
            shortRow.setEnabled(true);
            String code=res!=null&&res.optInt("errorCode",-1)==0?res.optString("code"):"";
            if(code.isEmpty()) {
                String text=res==null?"":res.optString("error");
                Toast.makeText(activity,text.isEmpty()?activity.getString(R.string.views_error_hint):text,Toast.LENGTH_SHORT).show();
                return;
            }
            shortUrl=SHORT_URL+code;
            update();
            copy();
        }));
    }
}
