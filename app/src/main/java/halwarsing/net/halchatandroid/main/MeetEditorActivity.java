package halwarsing.net.halchatandroid.main;

import android.os.Bundle;
import android.text.Editable;
import android.text.Html;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.chip.ChipGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMeet;

//Новая публикация HalChatMeet (профиль или свой чат) и правка описания и тегов
public class MeetEditorActivity extends AppCompatActivity {
    private static final String TAG="HCAMEETEDIT";

    private HalChat hc;
    private HalChatMeet meet;
    //null - новая публикация
    private HCMeet editing=null;
    private final LinkedHashSet<Long> tags=new LinkedHashSet<>();
    //UID чата по позиции в списке «Что публикуем», -1 - мой профиль
    private final List<Long> sourceIds=new ArrayList<>();

    private Spinner sourceSpinner;
    private EditText descInput;
    private TextView descCount;
    private CheckBox agreeBox;
    private Button submitBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_meet_editor);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());
            v.setPadding(systemBars.left,systemBars.top,systemBars.right,systemBars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        meet=new HalChatMeet(hc);

        JSONObject config;
        try {
            config=new JSONObject(getIntent().getStringExtra("config"));
            String json=getIntent().getStringExtra("meet");
            if(json!=null)editing=new HCMeet(new JSONObject(json));
        } catch (Exception e) {
            Log.e(TAG,"extras",e);
            finish();
            return;
        }
        boolean isEdit=editing!=null;

        sourceSpinner=findViewById(R.id.meetSource);
        descInput=findViewById(R.id.meetDesc);
        descCount=findViewById(R.id.meetDescCount);
        agreeBox=findViewById(R.id.meetAgree);
        submitBtn=findViewById(R.id.meetSubmit);
        TextView agreeText=findViewById(R.id.meetAgreeText);
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());

        ((TextView)findViewById(R.id.meetEditorTitle)).setText(isEdit?R.string.meet_editor_edit:R.string.meet_editor_new);
        findViewById(R.id.meetSourceField).setVisibility(isEdit?View.GONE:View.VISIBLE);
        findViewById(R.id.meetAgreeField).setVisibility(isEdit?View.GONE:View.VISIBLE);
        agreeText.setText(Html.fromHtml(getString(R.string.meet_editor_agree),Html.FROM_HTML_MODE_COMPACT));
        agreeText.setMovementMethod(LinkMovementMethod.getInstance());

        if(savedInstanceState!=null) {
            long[] saved=savedInstanceState.getLongArray("tags");
            if(saved!=null)for(long t:saved)tags.add(t);
        } else if(isEdit) {
            tags.addAll(editing.tagIds);
            descInput.setText(editing.description);
        }

        if(!isEdit)fillSources(config.optJSONArray("chats"));
        ChipGroup tagsGroup=findViewById(R.id.meetTags);
        HalChatMeet.fillTagChips(this,tagsGroup,config.optJSONArray("tags"),tags,null);

        descInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                updateDescCount();
            }
        });
        updateDescCount();

        submitBtn.setOnClickListener((View v)->submit());
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        long[] arr=new long[tags.size()];
        int i=0;
        for(long t:tags)arr[i++]=t;
        outState.putLongArray("tags",arr);
    }

    /**
     * Список «Что публикуем»: мой профиль и мои чаты (без личных) из hcmeet.config
     *
     * @param chats [{uid,name}], может быть null
     * @return void
     */
    private void fillSources(JSONArray chats) {
        List<String> names=new ArrayList<>();
        names.add("Мой профиль");
        sourceIds.add(-1L);
        if(chats!=null) {
            for(int i=0;i<chats.length();i++) {
                JSONObject c=chats.optJSONObject(i);
                if(c==null)continue;
                names.add("Чат: "+c.optString("name"));
                sourceIds.add(c.optLong("uid"));
            }
        }
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sourceSpinner.setAdapter(adapter);
        //Из настроек чата - сразу этот чат
        int at=sourceIds.indexOf(getIntent().getLongExtra("chatId",-1));
        if(at>0)sourceSpinner.setSelection(at);
    }

    private void updateDescCount() {
        descCount.setText(descInput.length()+" / "+HalChatMeet.DESC_MAX);
    }

    private void submit() {
        String desc=descInput.getText().toString().trim();
        if(desc.isEmpty()) {
            toast("Напишите описание к публикации");
            return;
        }
        if(tags.isEmpty()) {
            toast("Выберите хотя бы один тег");
            return;
        }
        if(editing!=null) {
            submitBtn.setEnabled(false);
            onSent(meet.update(editing.uid,desc,tags));
            return;
        }
        if(!agreeBox.isChecked()) {
            toast("Чтобы опубликовать, подтвердите согласие с правилами.");
            return;
        }
        int pos=sourceSpinner.getSelectedItemPosition();
        long chatId=pos>=0&&pos<sourceIds.size()?sourceIds.get(pos):-1;
        submitBtn.setEnabled(false);
        TaskExecutorManager.getInstance().submitAPI("meetCreate",()->{
            //Пароль чата есть только на устройстве, где чат открывали
            String psw=chatId==-1?null:hc.chatGroupChats.getPasswordChat(chatId);
            if(chatId!=-1&&psw==null) {
                runOnUiThread(()->{
                    submitBtn.setEnabled(true);
                    toast("Откройте этот чат на этом устройстве и введите пароль, затем попробуйте снова.");
                });
                return null;
            }
            onSent(meet.create(chatId,psw,desc,tags));
            return null;
        });
    }

    private void onSent(CompletableFuture<JSONObject> future) {
        future.thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            submitBtn.setEnabled(true);
            if(!HalChatMeet.isOk(res)) {
                toast(res.optString("error"));
                return;
            }
            setResult(RESULT_OK);
            finish();
        })).exceptionally(error->{
            Log.e(TAG,"submit",error);
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                submitBtn.setEnabled(true);
                toast("Не удалось связаться с сервером. Проверьте интернет и попробуйте ещё раз.");
            });
            return null;
        });
    }

    private void toast(String text) {
        if(HalChatFunctionsLib.isAliveContext(this))Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
    }
}
