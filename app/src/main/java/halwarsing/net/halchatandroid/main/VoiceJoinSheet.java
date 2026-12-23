package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HNUser;

//Нажали на голосовое: сначала панель «Войти» (sheet_voice_join), без пароля чата - «Нет пароля чата» (sheet_voice_password)
public final class VoiceJoinSheet {
    private VoiceJoinSheet() {}

    /**
     * Показывает панель входа. Уже в этом голосовом - сразу экран голосового
     *
     * @param activity Экран чата
     * @param hc HalChat
     * @param chat Чат
     * @param voiceId Текстовый id голосового или «main-voice»
     * @param name Название голосового
     * @return void
     */
    public static void show(Activity activity,HalChat hc,HCChat chat,String voiceId,String name) {
        if(HalVoiceGroup.isIn(chat.chatUID,voiceId)) {
            activity.startActivity(new Intent(activity,VoiceRoomActivity.class));
            return;
        }
        if(!hc.chatGroupChats.hasPasswordChat(chat.chatUID)) {
            showNoPassword(activity,hc,chat);
            return;
        }
        BottomSheetDialog sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_voice_join);
        ((TextView)sheet.findViewById(R.id.voiceJoinTitle)).setText(name);
        sheet.findViewById(R.id.voiceJoinLater).setOnClickListener(v->sheet.dismiss());
        sheet.findViewById(R.id.voiceJoin).setOnClickListener(v->{
            sheet.dismiss();
            if(HalCall.isActive()) {
                Toast.makeText(activity,R.string.voice_busy_call,Toast.LENGTH_SHORT).show();
                return;
            }
            activity.startActivity(VoiceRoomActivity.joinIntent(activity,chat.chatUID,voiceId,name,chat.name));
        });
        bindUsers(activity,hc,sheet,hc.chatSpaces.getVoiceUsers(chat.chatUID,voiceId));
        sheet.show();
        //Кто в голосовом - истина в getTree (вебхуки 15/16 могут потеряться)
        hc.chatSpaces.loadTree(chat.chatUID).thenAccept(ok->activity.runOnUiThread(()->{
            if(ok&&sheet.isShowing())bindUsers(activity,hc,sheet,hc.chatSpaces.getVoiceUsers(chat.chatUID,voiceId));
        }));
    }

    private static void bindUsers(Activity activity,HalChat hc,BottomSheetDialog sheet,List<HNUser> users) {
        int[] ids={R.id.voiceJoinUser1,R.id.voiceJoinUser2,R.id.voiceJoinUser3,R.id.voiceJoinUser4,R.id.voiceJoinUser5};
        TextView sub=sheet.findViewById(R.id.voiceJoinSub);
        TextView names=sheet.findViewById(R.id.voiceJoinNames);
        TextView more=sheet.findViewById(R.id.voiceJoinMore);
        View stack=sheet.findViewById(R.id.voiceJoinStack);
        stack.setVisibility(users.isEmpty()?View.GONE:View.VISIBLE);
        sub.setText(activity.getResources().getQuantityString(R.plurals.voice_members,users.size(),users.size()));
        for(int i=0;i<ids.length;i++) {
            ImageView avatar=sheet.findViewById(ids[i]);
            avatar.setVisibility(i<users.size()?View.VISIBLE:View.GONE);
            if(i<users.size())HalChatFunctionsLib.setImageFromHalDrive(activity,hc.hd,users.get(i).icon,avatar);
        }
        more.setVisibility(users.size()>ids.length?View.VISIBLE:View.GONE);
        more.setText("+"+(users.size()-ids.length));
        if(users.isEmpty()) {
            names.setText(R.string.voice_nobody);
            return;
        }
        StringBuilder nicks=new StringBuilder();
        for(int i=0;i<users.size()&&i<3;i++) {
            if(i>0)nicks.append(", ");
            nicks.append('~').append(users.get(i).nickname);
        }
        names.setText(users.size()>3?activity.getString(R.string.voice_names_more,nicks,users.size()-3):nicks);
    }

    private static void showNoPassword(Activity activity,HalChat hc,HCChat chat) {
        BottomSheetDialog sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_voice_password);
        ((TextView)sheet.findViewById(R.id.voicePasswordText)).setText(activity.getString(R.string.voice_no_password_text,chat.name));
        sheet.findViewById(R.id.voicePasswordOk).setOnClickListener(v->sheet.dismiss());
        sheet.findViewById(R.id.voiceEnterPassword).setOnClickListener(v->{
            sheet.dismiss();
            //Существующий экран пароля чата, как из списка чатов
            Intent intent=new Intent(activity,JoinChatActivity.class);
            intent.putExtra("uid",chat.chatUID);
            intent.putExtra("codeUser",hc.codeUser);
            intent.putExtra("name",chat.name);
            activity.startActivity(intent);
        });
        sheet.show();
    }
}
