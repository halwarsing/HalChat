package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;

//«Настройки чата» для тех, кому их разрешает менять сервер (canManageChat). Всё, кроме иконки, сохраняется одной кнопкой
public class SettingsChatActivity extends AppCompatActivity {
    private static final String TAG="HCASETCHAT";

    private HalChat hc;
    private HCChat chat;
    private long chatId;
    private int members=0;
    private boolean isSaving=false;
    //Выбранные карточки, до «Сохранить» могут отличаться от chat
    private boolean isPublic,isChannel;

    //Описание в поле, как сохранено на сервере. Поле обрезает его до 400, а у чатов с ИИ оно бывает длиннее
    private String savedDesc;

    private EditText nameInput,idInput,descInput;
    private TextView idHint,idError,descCount;
    private Button saveBtn;
    private View meetRow;
    private ActivityResultLauncher<Intent> meetLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_chat_settings);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        chatId=getIntent().getLongExtra("uid",-1);
        chat=hc.isLogIn?hc.chatGroupChats.getChatInfo(chatId):null;
        if(chat==null||!hc.chatGroupChats.canManageChat(chat)) {
            finish();
            return;
        }

        nameInput=findViewById(R.id.csName);
        idInput=findViewById(R.id.csId);
        idHint=findViewById(R.id.csIdHint);
        idError=findViewById(R.id.csIdError);
        descInput=findViewById(R.id.csDesc);
        descCount=findViewById(R.id.csDescCount);
        saveBtn=findViewById(R.id.csSave);
        meetRow=findViewById(R.id.csMeet);

        isPublic=chat.publicType==1;
        isChannel=chat.chatType==2;
        if(savedInstanceState!=null) {
            isPublic=savedInstanceState.getBoolean("isPublic",isPublic);
            isChannel=savedInstanceState.getBoolean("isChannel",isChannel);
        }
        nameInput.setText(chat.name);
        idInput.setText(chat.id);
        descInput.setText(chat.description);
        savedDesc=getDesc();
        HalLogin.onText(nameInput,this::update);
        HalLogin.onText(descInput,this::update);
        HalLogin.onText(idInput,()->{
            showIdError(null);
            update();
        });

        findViewById(R.id.csDeleteGroup).setVisibility(chat.fromMe?View.VISIBLE:View.GONE);
        findViewById(R.id.csDelete).setOnClickListener((View v)->askDelete());

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->close());
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                close();
            }
        });
        findViewById(R.id.csAvatar).setOnClickListener((View v)->{
            startActivity(new Intent(this,ChangeAvatarActivity.class).putExtra("uid",chatId));
            overridePendingTransition(R.anim.slide_in_down,R.anim.stay);
        });
        findViewById(R.id.csPublic).setOnClickListener((View v)->setPublic(true));
        findViewById(R.id.csPrivate).setOnClickListener((View v)->setPublic(false));
        findViewById(R.id.csTypeGroup).setOnClickListener((View v)->setChannel(false));
        findViewById(R.id.csTypeChannel).setOnClickListener((View v)->setChannel(true));
        saveBtn.setOnClickListener((View v)->save(false));

        meetLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
            if(r.getResultCode()==RESULT_OK)toast("Отправлено на проверку");
        });
        meetRow.setOnClickListener((View v)->openMeet());

        members=hc.chatUsers.getCountUsers(chatId);
        showPlugins();
        update();
    }

    @Override
    protected void onResume() {
        super.onResume();
        //Иконку меняет другой экран, а чат за это время могли удалить или снять с меня права
        HCChat fresh=isFinishing()?null:hc.chatGroupChats.getChatInfo(chatId);
        if(fresh==null||!hc.chatGroupChats.canManageChat(fresh)) {
            finish();
            return;
        }
        chat.icon=fresh.icon;
        HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,chat.icon,findViewById(R.id.csAvatarImg));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("isPublic",isPublic);
        outState.putBoolean("isChannel",isChannel);
    }

    //Fields

    private String getDesc() {
        return descInput.getText().toString().trim();
    }

    /**
     * Обновляет подсказки, карточки и кнопку по введённому
     *
     * @return void
     */
    private void update() {
        idHint.setText(getString(R.string.cs_id_hint,idInput.getText().toString().trim()));
        descCount.setText(getString(R.string.cs_desc_count,descInput.length()));
        findViewById(R.id.csPublic).setSelected(isPublic);
        findViewById(R.id.csPrivate).setSelected(!isPublic);
        findViewById(R.id.csTypeGroup).setSelected(!isChannel);
        findViewById(R.id.csTypeChannel).setSelected(isChannel);
        saveBtn.setText(isSaving?R.string.cs_saving:R.string.cs_save);
        saveBtn.setEnabled(!isSaving&&!getChanges().isEmpty());
    }

    private void showIdError(String text) {
        idInput.setBackgroundResource(text==null?R.drawable.hal_input:R.drawable.hal_input_error);
        idHint.setVisibility(text==null?View.VISIBLE:View.GONE);
        idError.setVisibility(text==null?View.GONE:View.VISIBLE);
        idError.setText(text);
    }

    private void setPublic(boolean value) {
        choose(value==isPublic,value==(chat.publicType==1),getString(value?R.string.cs_access_public_q:R.string.cs_access_private_q),
                getString(value?R.string.cs_access_public_text:R.string.cs_access_private_text),
                value?R.string.cs_access_public_btn:R.string.cs_access_private_btn,()->isPublic=value);
    }

    private void setChannel(boolean value) {
        choose(value==isChannel,value==(chat.chatType==2),getString(value?R.string.cs_type_channel_q:R.string.cs_type_group_q,chat.name),
                getString(value?R.string.cs_type_channel_text:R.string.cs_type_group_text,members),
                value?R.string.cs_type_channel_btn:R.string.cs_type_group_btn,()->isChannel=value);
    }

    /**
     * Выбор карточки: новое значение - после диалога с последствиями, возврат к сохранённому - сразу
     *
     * @param isSelected Карточка уже выбрана
     * @param isCurrent Так сейчас на сервере
     * @param title Заголовок диалога
     * @param text Что изменится
     * @param button Подпись кнопки
     * @param onChoose Меняет выбор
     * @return void
     */
    private void choose(boolean isSelected,boolean isCurrent,String title,String text,int button,Runnable onChoose) {
        if(isSelected||isSaving)return;
        if(isCurrent) {
            onChoose.run();
            update();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton(button,(d,w)->{
                    onChoose.run();
                    update();
                })
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }

    //Save

    /**
     * Чем введённое отличается от сохранённого. Пустые название и адрес не считаются, описание можно стереть
     *
     * @return Список изменений
     */
    private List<UpdateChatSetting> getChanges() {
        List<UpdateChatSetting> out=new ArrayList<>();
        String name=nameInput.getText().toString().trim();
        String id=idInput.getText().toString().trim();
        if(!name.isEmpty()&&!name.equals(chat.name))addChange(out,"name").setValue(name);
        if(!id.isEmpty()&&!id.equals(chat.id))addChange(out,"id").setValue(id);
        if(!getDesc().equals(savedDesc))addChange(out,"description").setValue(getDesc());
        if(isPublic!=(chat.publicType==1))addChange(out,"public").setValue(isPublic?1:0);
        if(isChannel!=(chat.chatType==2))addChange(out,"type").setValue(isChannel?2:0);
        return out;
    }

    private static UpdateChatSetting addChange(List<UpdateChatSetting> list,String name) {
        UpdateChatSetting setting=new UpdateChatSetting(name);
        list.add(setting);
        return setting;
    }

    /**
     * Сохраняет изменения
     *
     * @param isClose Закрыть экран, если сохранилось всё
     * @return void
     */
    private void save(boolean isClose) {
        List<UpdateChatSetting> changes=getChanges();
        if(isSaving||changes.isEmpty())return;
        String id=idInput.getText().toString().trim();
        if(!id.isEmpty()&&!id.equals(chat.id)&&!id.matches("[A-Za-z0-9]+")) {
            showIdError(getString(R.string.cs_id_bad));
            return;
        }
        isSaving=true;
        update();
        hc.chatGroupChats.updateChatSettings(chat,changes,nc->{
            runOnUiThread(()->onSaved(changes,isClose));
            return null;
        });
    }

    /**
     * Показывает итог сохранения: ошибка адреса - под его полем, остальные - диалогом
     *
     * @param changes Что сохраняли
     * @param isClose Закрыть экран, если сохранилось всё
     * @return void
     */
    private void onSaved(List<UpdateChatSetting> changes,boolean isClose) {
        if(!HalChatFunctionsLib.isAliveContext(this))return;
        for(UpdateChatSetting change:changes) {
            if(change.isSaved&&change.name.equals("description"))savedDesc=change.valueStr;
        }
        isSaving=false;
        update();
        boolean isAll=true;
        String error=null;
        for(UpdateChatSetting change:changes) {
            if(change.isSaved)continue;
            isAll=false;
            if(change.name.equals("id")&&change.errorCode==4) {
                showIdError(getString(R.string.cs_id_taken));
            } else if(change.name.equals("id")&&change.errorCode==3) {
                showIdError(change.error.isEmpty()?getString(R.string.cs_id_bad):change.error);
            } else if(error==null) {
                error=change.error==null||change.error.isEmpty()?getString(R.string.views_error_hint):change.error;
            }
        }
        //Правила для названия длинные, в тост не помещаются
        if(error!=null)new AlertDialog.Builder(this).setMessage(error).setPositiveButton(android.R.string.ok,null).show();
        if(!isAll)return;
        toast(getString(R.string.cs_saved));
        if(isClose)finish();
    }

    private void close() {
        if(isSaving||getChanges().isEmpty()) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.cs_unsaved_q)
                .setPositiveButton(R.string.cs_unsaved_save,(d,w)->save(true))
                .setNegativeButton(R.string.cs_unsaved_discard,(d,w)->finish())
                .show();
    }

    //Delete

    private void askDelete() {
        AlertDialog dialog=new AlertDialog.Builder(this)
                .setTitle(getString(R.string.cs_delete_q,chat.name))
                .setMessage(getString(R.string.cs_delete_text,members))
                .setPositiveButton(R.string.cs_delete_btn,(d,w)->deleteChat())
                .setNegativeButton(R.string.hdw_no,null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ContextCompat.getColor(this,R.color.halDanger));
    }

    /**
     * Удаляет чат у всех и открывает список чатов
     *
     * @return void
     */
    private void deleteChat() {
        View row=findViewById(R.id.csDelete);
        row.setEnabled(false);
        hc.chatGroupChats.deleteChatOnline(chatId).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            //Ответ мог потеряться, а чат уже убрало действие 11
            if(!hc.chatGroupChats.hasChatInDB(chatId)) {
                startActivity(MainActivity.getChatListIntent(this));
                finish();
                return;
            }
            Log.e(TAG,"deleteChat: "+res,error);
            row.setEnabled(true);
            String text=res==null?"":res.optString("error");
            toast(text.isEmpty()?getString(R.string.views_error_hint):text);
        }));
    }

    //Meet, plugins

    /**
     * Публикация чата в Meet. Возраст не подтверждён - открывает сам Meet, там его спросят
     *
     * @return void
     */
    private void openMeet() {
        meetRow.setEnabled(false);
        new HalChatMeet(hc).getConfig().whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            meetRow.setEnabled(true);
            if(error!=null||!HalChatMeet.isOk(res)) {
                Log.e(TAG,"getConfig",error);
                toast(res==null?getString(R.string.views_error_hint):res.optString("error"));
            } else if(!"adult".equals(res.optString("age"))) {
                startActivity(new Intent(this,MeetActivity.class));
            } else if(!hasChat(res.optJSONArray("chats"))) {
                toast(getString(R.string.cs_meet_no));
            } else {
                meetLauncher.launch(new Intent(this,MeetEditorActivity.class).putExtra("config",res.toString()).putExtra("chatId",chatId));
            }
        }));
    }

    private boolean hasChat(JSONArray chats) {
        for(int i=0;chats!=null&&i<chats.length();i++) {
            JSONObject c=chats.optJSONObject(i);
            if(c!=null&&c.optLong("uid")==chatId)return true;
        }
        return false;
    }

    private void showPlugins() {
        //Списка плагинов пока нет, строка только показывает количество
        ViewGroup row=findViewById(R.id.csPlugins);
        row.setClickable(false);
        row.setFocusable(false);
        row.getChildAt(row.getChildCount()-1).setVisibility(View.GONE);
        TextView value=findViewById(R.id.csPluginsValue);
        hc.chatGroupChats.getPluginsChat(chatId).thenAccept(plugins->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            int count=plugins.size();
            value.setText(count==0?getString(R.string.cs_plugins_none):getResources().getQuantityString(R.plurals.cs_plugins_count,count,count));
        }));
    }

    private void toast(String text) {
        Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.stay,R.anim.slide_out_up);
    }
}
