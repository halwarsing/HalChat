package halwarsing.net.halchatandroid.main;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONObject;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMeet;

//Публикация HalChatMeet целиком: статистика, вступление, сохранение, ссылка и жалоба
public class MeetDetailsActivity extends AppCompatActivity {
    private static final String TAG="HCAMEETDET";

    private HalChat hc;
    private HalChatMeet meet;
    private HCMeet m=null;
    //hcmeet.open уже ответил (при повороте повторно не запрашиваем)
    private boolean isLoaded=false;

    private TextView stateView;
    private View contentView;
    private ImageView iconView;
    private TextView nameView,kindView,descView,tagsView,statsView;
    private Button actionBtn,favoriteBtn,shareBtn,reportBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_meet_details);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(systemBars.left,systemBars.top,systemBars.right,systemBars.bottom);
            return insets;
        });

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();
        meet=new HalChatMeet(hc);

        stateView=findViewById(R.id.meetState);
        contentView=findViewById(R.id.meetContent);
        iconView=findViewById(R.id.meetIcon);
        nameView=findViewById(R.id.meetName);
        kindView=findViewById(R.id.meetKind);
        descView=findViewById(R.id.meetDesc);
        tagsView=findViewById(R.id.meetTags);
        statsView=findViewById(R.id.meetStats);
        actionBtn=findViewById(R.id.meetAction);
        favoriteBtn=findViewById(R.id.meetFavorite);
        shareBtn=findViewById(R.id.meetShare);
        reportBtn=findViewById(R.id.meetReport);
        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());

        String json=savedInstanceState!=null?savedInstanceState.getString("meet"):getIntent().getStringExtra("meet");
        isLoaded=savedInstanceState!=null&&savedInstanceState.getBoolean("isLoaded");
        try {
            if(json!=null)m=new HCMeet(new JSONObject(json));
        } catch (Exception e) {
            Log.e(TAG,"meet",e);
        }
        if(m==null) {
            finish();
            return;
        }

        //Пока идёт hcmeet.open, показываем карточку из списка
        render();
        if(!isLoaded)load();

        actionBtn.setOnClickListener((View v)->{
            actionBtn.setEnabled(false);
            meet.join(this,m,()->actionBtn.setEnabled(true));
        });
        favoriteBtn.setOnClickListener((View v)->toggleFavorite());
        shareBtn.setOnClickListener((View v)->share());
        reportBtn.setOnClickListener((View v)->report());
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if(m!=null)outState.putString("meet",m.json.toString());
        outState.putBoolean("isLoaded",isLoaded);
    }

    private void load() {
        meet.open(m.uid).thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            JSONObject o=res.optJSONObject("meet");
            if(!HalChatMeet.isOk(res)||o==null) {
                Toast.makeText(this,res.optString("error","Публикация не найдена"),Toast.LENGTH_SHORT).show();
                return;
            }
            m=new HCMeet(o);
            isLoaded=true;
            render();
        })).exceptionally(error->{
            Log.e(TAG,"load",error);
            runOnUiThread(()->{
                if(HalChatFunctionsLib.isAliveContext(this))Toast.makeText(this,"Нет связи с сервером",Toast.LENGTH_SHORT).show();
            });
            return null;
        });
    }

    private void render() {
        stateView.setVisibility(View.GONE);
        contentView.setVisibility(View.VISIBLE);
        nameView.setText(m.name);
        kindView.setText(HalChatMeet.kindText(m));
        descView.setText(m.description);
        String tags=HalChatMeet.tagsText(m);
        tagsView.setText(tags);
        tagsView.setVisibility(tags.isEmpty()?View.GONE:View.VISIBLE);
        statsView.setText(statsText());
        if(m.icon!=null&&!m.icon.isEmpty())HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,m.icon,iconView);

        boolean published=m.status==1;
        actionBtn.setVisibility(!m.isMine&&!m.isGone&&published?View.VISIBLE:View.GONE);
        actionBtn.setText(HalChatMeet.actionLabel(m));
        favoriteBtn.setVisibility(published?View.VISIBLE:View.GONE);
        favoriteBtn.setText(m.isFavorite?R.string.meet_saved:R.string.meet_save);
        shareBtn.setVisibility(published?View.VISIBLE:View.GONE);
        reportBtn.setVisibility(published&&!m.isMine?View.VISIBLE:View.GONE);
        setFavoriteResult();
    }

    /**
     * Результат для списка: он обновит звезду на своей карточке. Ставится при каждом показе,
     * потому что после поворота результат прошлого экрана теряется
     *
     * @return void
     */
    private void setFavoriteResult() {
        Intent data=new Intent();
        data.putExtra("uid",m.uid);
        data.putExtra("isFavorite",m.isFavorite);
        setResult(RESULT_OK,data);
    }

    private String statsText() {
        StringBuilder sb=new StringBuilder();
        if(m.isChat()) {
            sb.append("Участники: ").append(m.members)
                    .append("\nОнлайн: ").append(m.online)
                    .append("\nВ голосовом: ").append(m.voice)
                    .append("\nАктивность: ").append(HalChatMeet.ago(m.lastActivity)).append('\n');
        } else if(!m.isGone) {
            sb.append("Статус: ").append(HalChatMeet.activityText(m)).append('\n');
        }
        sb.append("Опубликовано: ").append(HalChatMeet.formatDate(m.time))
                .append("\nПросмотры: ").append(m.views);
        return sb.toString();
    }

    private void toggleFavorite() {
        boolean value=!m.isFavorite;
        favoriteBtn.setEnabled(false);
        meet.favorite(m.uid,value).thenAccept(res->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            favoriteBtn.setEnabled(true);
            if(!HalChatMeet.isOk(res)) {
                Toast.makeText(this,res.optString("error"),Toast.LENGTH_SHORT).show();
                return;
            }
            m.setFavorite(value);
            favoriteBtn.setText(value?R.string.meet_saved:R.string.meet_save);
            Toast.makeText(this,value?"Сохранено":"Убрано из сохранённого",Toast.LENGTH_SHORT).show();
            setFavoriteResult();
        })).exceptionally(error->{
            Log.e(TAG,"favorite",error);
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                favoriteBtn.setEnabled(true);
                Toast.makeText(this,"Нет связи с сервером",Toast.LENGTH_SHORT).show();
            });
            return null;
        });
    }

    private void share() {
        Intent intent=new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT,HalChatMeet.MEET_URL+m.uid);
        startActivity(Intent.createChooser(intent,getString(R.string.meet_share)));
    }

    private void report() {
        EditText input=new EditText(this);
        input.setHint("Причина (от 3 до 300 символов)");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
        new AlertDialog.Builder(this)
                .setTitle("Что не так с этой публикацией?")
                .setView(input)
                .setPositiveButton("Отправить",(d,w)->{
                    String reason=input.getText().toString().trim();
                    if(reason.length()<3) {
                        Toast.makeText(this,"Опишите причину жалобы (от 3 до 300 символов)",Toast.LENGTH_SHORT).show();
                        return;
                    }
                    meet.report(m.uid,reason).thenAccept(res->runOnUiThread(()->{
                        if(!HalChatFunctionsLib.isAliveContext(this))return;
                        Toast.makeText(this,HalChatMeet.isOk(res)?"Жалоба отправлена. Спасибо!":res.optString("error"),Toast.LENGTH_SHORT).show();
                    })).exceptionally(error->{
                        Log.e(TAG,"report",error);
                        runOnUiThread(()->{
                            if(HalChatFunctionsLib.isAliveContext(this))Toast.makeText(this,"Нет связи с сервером",Toast.LENGTH_SHORT).show();
                        });
                        return null;
                    });
                })
                .setNegativeButton(R.string.hdw_no,null)
                .show();
    }
}
