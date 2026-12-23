package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewFlipper;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.Insets;
import androidx.core.text.HtmlCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.slider.Slider;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.R;

//«Свой ИИ»: персонаж в три шага, как market/create_person_ai на вебе (createPersonAI), затем сразу чат с ним
public class AiCreateActivity extends AppCompatActivity {
    private static final String TAG="HCAAICREATE";
    private static final int STEPS=3;
    private static final int LORA_MAX=4;
    private static final int AVATAR_SIZE=512;
    private static final int NAME_MIN=2;
    private static final int TEXT_MIN=10; // описание и промпт
    private static final long SOUND_MAX_MS=3001;
    private static final String DEFAULT_SOUND="fMIiqL6tesOhQLDRZ0PM95q3zM5a9kn4LiOBoV1HFgeij8VwFMuqt92GeFEJGINAC7hksbjYX601dZrhDskpx7BAHks4FL7BLGvm";

    //Разрешённые символы, как nameAllowedPattern и textAllowedPattern на вебе. Extended_Pictographic есть только с Android 10, поэтому Emoji
    private static final Pattern NAME_PATTERN=Pattern.compile("^[\\p{L}\\p{M}\\p{N} .,'’_\\-]+$");
    private static final Pattern TEXT_PATTERN=Pattern.compile("^[\\p{L}\\p{M}\\p{N}\\p{Zs}\\p{Emoji}\\r\\n\\t.,!?…:;'\"«»„“”()—–\\-_\\\\/№@\\#\\$%\\&+=*€₽\\uFE0F\\u200D]+$");

    //Модели и LoRA - те же, что на вебе: сервер списка пока не отдаёт и принимает только эти id
    private static class Option {
        private final int id,desc;
        private final String name;
        private final boolean isLight;

        private Option(int id,String name,int desc,boolean isLight) {
            this.id=id;
            this.name=name;
            this.desc=desc;
            this.isLight=isLight;
        }
    }
    private static final List<Option> MODELS=Arrays.asList(new Option(1,"Bonsai-27b",R.string.ai_model_main_desc,false));
    private static final List<Option> MOBILE_MODELS=Arrays.asList(new Option(2,"Bonsai-8b",R.string.ai_model_light_desc,true));
    private static final List<Option> LORAS=Arrays.asList(new Option(1,"Bonsai-27B-HalChatRP",0,false),new Option(2,"Bonsai-27B-Heretic",0,false));
    private static final List<Option> MOBILE_LORAS=Arrays.asList(new Option(5,"Bonsai-8B-HalChatRP",0,false),new Option(6,"Bonsai-8B-Heretic",0,false));

    private HalChat hc;
    private int step=0;

    //Views
    private ViewFlipper steps;
    private ImageButton back;
    private Button next,gen;
    private TextView genStatus;
    private EditText name,nick,desc,greeting,prompt;
    private TextView nameError,descError,greetingError,promptError,soundError,agreeError,soundName,model,mobileModelView;
    private ShapeableImageView avatar,previewAvatar;
    private View ctxLast,ctxSum,mobileBlock,soundFileRow,soundPlay,agreeRow;
    private Switch mobile,sound,publish;
    private CheckBox agree;
    private Param temp,rep,topK,topP;
    private LoraList loras,mobileLoras;

    private static final int PROMPT_MAX=4000;
    private List<PromptGenerator.Template> promptTemplates;

    //Выбранное. 0 в mobileModel - основная модель
    private int modelId=1,mobileModel=0;
    private Uri avatarUri;
    private File soundFile;
    private String soundTitle;
    private MediaPlayer player;

    //Создание. Готовое при повторе после ошибки не загружается и не создаётся снова
    private boolean isCreating=false;
    private volatile boolean isAborted=false;
    private String avatarId,soundId;
    private long marketId=0;

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatar=registerForActivityResult(new ActivityResultContracts.PickVisualMedia(),uri->{
        if(uri!=null)setAvatar(uri);
    });
    private final ActivityResultLauncher<String[]> pickSound=registerForActivityResult(new ActivityResultContracts.OpenDocument(),uri->{
        if(uri!=null)checkSound(uri);
    });

    /** Параметр генерации: ползунок и поле числа меняют друг друга */
    private class Param {
        private final Slider slider;
        private final EditText field;
        private final int digits;
        private final float max;
        private double value;
        private boolean isUpdating=false;

        private Param(int id,int title,int text,float max,double value,int digits) {
            View row=findViewById(id);
            this.digits=digits;
            this.max=max;
            slider=row.findViewById(R.id.aiParamSlider);
            field=row.findViewById(R.id.aiParamValue);
            //id одинаковые у всех параметров: система восстановила бы всем значение последнего
            slider.setSaveEnabled(false);
            field.setSaveEnabled(false);
            ((TextView)row.findViewById(R.id.aiParamTitle)).setText(title);
            ((TextView)row.findViewById(R.id.aiParamDesc)).setText(text);
            ((TextView)row.findViewById(R.id.aiParamMin)).setText("0");
            ((TextView)row.findViewById(R.id.aiParamMax)).setText(String.valueOf((int)max));
            slider.setContentDescription(getString(title));
            field.setContentDescription(getString(title));
            slider.setValueTo(max);
            set(value);

            slider.addOnChangeListener((s,v,fromUser)->{
                if(fromUser)set(v);
            });
            HalLogin.onText(field,()->{
                if(isUpdating)return;
                try {
                    this.value=clamp(Double.parseDouble(field.getText().toString().replace(',','.')));
                    slider.setValue((float)this.value);
                } catch(NumberFormatException e) {
                    //Поле пустое или число не дописано: остаётся прошлое значение
                }
            });
            field.setOnFocusChangeListener((v,hasFocus)->{
                if(!hasFocus)set(this.value);
            });
        }

        private double clamp(double v) {
            double k=Math.pow(10,digits);
            return Math.round(Math.min(max,Math.max(0,v))*k)/k;
        }

        private void set(double v) {
            value=clamp(v);
            isUpdating=true;
            field.setText(String.format(Locale.US,"%."+digits+"f",value));
            slider.setValue((float)value);
            isUpdating=false;
        }
    }

    /** До четырёх LoRA с силой: для основной модели или для телефонов */
    private class LoraList {
        private final LinearLayout list;
        private final View add;
        private final List<Option> options;
        private final List<Lora> items=new ArrayList<>();
        private boolean isEnabled=true;

        private class Lora {
            private final View row;
            private int id;
            private double scale;

            private Lora(int id,double scale) {
                this.id=id;
                this.scale=scale;
                row=LayoutInflater.from(AiCreateActivity.this).inflate(R.layout.item_ai_lora,list,false);
                Slider slider=row.findViewById(R.id.aiLoraSlider);
                slider.setSaveEnabled(false);
                slider.setTickVisible(false);
                slider.setValue((float)scale);
                slider.addOnChangeListener((s,v,fromUser)->{
                    this.scale=Math.round(v*100)/100.0;
                    update();
                });
                row.findViewById(R.id.aiLoraName).setOnClickListener((View v)->pick(this));
                row.findViewById(R.id.aiLoraRemove).setOnClickListener((View v)->{
                    items.remove(this);
                    list.removeView(row);
                    update();
                });
            }
        }

        private LoraList(int listId,int addId,List<Option> options) {
            this.options=options;
            list=findViewById(listId);
            add=findViewById(addId);
            add.setOnClickListener((View v)->pick(null));
        }

        private void pick(Lora lora) {
            pickOption(R.string.ai_lora_title,options,R.string.ai_lora_none,lora==null?0:lora.id,id->{
                if(lora!=null) {
                    lora.id=id;
                    update();
                } else if(id!=0) {
                    add(id,1);
                }
            });
        }

        private void add(int id,double scale) {
            if(items.size()>=LORA_MAX)return;
            Lora lora=new Lora(id,scale);
            items.add(lora);
            list.addView(lora.row);
            update();
        }

        private void setEnabled(boolean isEnabled) {
            this.isEnabled=isEnabled;
            update();
        }

        private void update() {
            for(Lora lora:items) {
                TextView title=lora.row.findViewById(R.id.aiLoraName);
                title.setText(nameOf(options,lora.id,R.string.ai_lora_none));
                title.setEnabled(isEnabled);
                ((TextView)lora.row.findViewById(R.id.aiLoraValue)).setText(String.format(Locale.getDefault(),"%.2f",lora.scale));
                lora.row.findViewById(R.id.aiLoraSlider).setEnabled(isEnabled&&lora.id!=0);
                lora.row.findViewById(R.id.aiLoraRemove).setEnabled(isEnabled);
            }
            add.setEnabled(isEnabled);
            add.setVisibility(items.size()>=LORA_MAX?View.GONE:View.VISIBLE);
            if(this==loras)((TextView)findViewById(R.id.aiLoraLabel)).setText(getString(R.string.ai_lora,items.size()));
        }

        private JSONArray toJson() throws JSONException {
            JSONArray out=new JSONArray();
            for(Lora lora:items)if(lora.id!=0)out.put(new JSONArray().put(lora.id).put(lora.scale));
            return out;
        }

        private void restore(JSONArray saved) {
            for(int i=0;saved!=null&&i<saved.length();i++)add(saved.optJSONArray(i).optInt(0),saved.optJSONArray(i).optDouble(1));
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        setContentView(R.layout.activity_ai_create);
        initViews();
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            return insets;
        });
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                back();
            }
        });
        if(savedInstanceState!=null)restore(savedInstanceState);
        else setModelDefaults();
        updateMobile();
        updateSound();
        updateTexts();
        showStep(step);
    }

    private void initViews() {
        steps=findViewById(R.id.aiSteps);
        back=findViewById(R.id.aiBack);
        next=findViewById(R.id.aiNext);
        back.setOnClickListener((View v)->back());
        next.setOnClickListener((View v)->next());

        //Шаг 1
        avatar=findViewById(R.id.aiAvatarImg);
        previewAvatar=findViewById(R.id.aiPreviewAvatar);
        name=findViewById(R.id.aiName);
        nick=findViewById(R.id.aiNick);
        desc=findViewById(R.id.aiDesc);
        greeting=findViewById(R.id.aiGreeting);
        nameError=findViewById(R.id.aiNameError);
        descError=findViewById(R.id.aiDescError);
        greetingError=findViewById(R.id.aiGreetingError);
        findViewById(R.id.aiAvatar).setOnClickListener((View v)->pickAvatar.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        //Пока человек пишет, показываем только недопустимые символы: «слишком коротко» - по «Далее»
        HalLogin.onText(name,()->onInput(name,nameError,NAME_PATTERN,R.string.ai_name_error));
        HalLogin.onText(nick,this::updateTexts);
        HalLogin.onText(desc,()->onInput(desc,descError,TEXT_PATTERN,R.string.ai_desc_error));
        HalLogin.onText(greeting,()->onInput(greeting,greetingError,TEXT_PATTERN,R.string.ai_greeting_error));

        //Шаг 2
        prompt=findViewById(R.id.aiPrompt);
        promptError=findViewById(R.id.aiPromptError);
        HalLogin.onText(prompt,()->{
            setError(promptError,0);
            updateTexts();
        });
        gen=findViewById(R.id.aiGen);
        genStatus=findViewById(R.id.aiGenStatus);
        gen.setOnClickListener((View v)->generatePrompt());
        ctxLast=findViewById(R.id.aiCtxLast);
        ctxSum=findViewById(R.id.aiCtxSum);
        ctxLast.setOnClickListener((View v)->setCompress(false));
        ctxSum.setOnClickListener((View v)->setCompress(true));
        setCompress(false);

        //Шаг 3
        model=findViewById(R.id.aiModel);
        model.setText(nameOf(MODELS,modelId,0));
        model.setOnClickListener((View v)->pickOption(R.string.ai_model_sheet,MODELS,0,modelId,id->{
            modelId=id;
            model.setText(nameOf(MODELS,id,0));
        }));
        findViewById(R.id.aiModelFind).setOnClickListener((View v)->openMarket());

        View advanced=findViewById(R.id.aiAdvanced),arrow=findViewById(R.id.aiAdvancedArrow);
        findViewById(R.id.aiAdvancedToggle).setOnClickListener((View v)->{
            boolean isOpen=advanced.getVisibility()!=View.VISIBLE;
            advanced.setVisibility(isOpen?View.VISIBLE:View.GONE);
            arrow.animate().rotation(isOpen?180:0);
        });
        loras=new LoraList(R.id.aiLoraList,R.id.aiLoraAdd,LORAS);
        loras.update();
        mobileLoras=new LoraList(R.id.aiMobileLoraList,R.id.aiMobileLoraAdd,MOBILE_LORAS);
        mobile=findViewById(R.id.aiMobile);
        mobileBlock=findViewById(R.id.aiMobileBlock);
        mobileModelView=findViewById(R.id.aiMobileModel);
        findViewById(R.id.aiMobileRow).setOnClickListener((View v)->mobile.toggle());
        mobile.setOnCheckedChangeListener((v,isChecked)->updateMobile());
        mobileModelView.setOnClickListener((View v)->pickOption(R.string.ai_model_sheet,MOBILE_MODELS,R.string.ai_mobile_model_same,mobileModel,id->{
            mobileModel=id;
            updateMobile();
        }));
        temp=new Param(R.id.aiTemp,R.string.ai_temp,R.string.ai_temp_desc,2,0.3,2);
        rep=new Param(R.id.aiRep,R.string.ai_rep,R.string.ai_rep_desc,2,1.1,2);
        topK=new Param(R.id.aiTopK,R.string.ai_topk,R.string.ai_topk_desc,200,40,0);
        topP=new Param(R.id.aiTopP,R.string.ai_topp,R.string.ai_topp_desc,1,0.95,2);

        sound=findViewById(R.id.aiSound);
        soundFileRow=findViewById(R.id.aiSoundFile);
        soundName=findViewById(R.id.aiSoundName);
        soundPlay=findViewById(R.id.aiSoundPlay);
        soundError=findViewById(R.id.aiSoundError);
        findViewById(R.id.aiSoundRow).setOnClickListener((View v)->sound.toggle());
        sound.setOnCheckedChangeListener((v,isChecked)->{
            setError(soundError,0);
            updateSound();
        });
        //WebM со звуком многие файловые менеджеры считают видео
        soundFileRow.setOnClickListener((View v)->pickSound.launch(new String[]{"audio/*","video/webm"}));
        soundPlay.setOnClickListener((View v)->playSound());

        publish=findViewById(R.id.aiPublish);
        agreeRow=findViewById(R.id.aiAgreeRow);
        agree=findViewById(R.id.aiAgree);
        agreeError=findViewById(R.id.aiAgreeError);
        findViewById(R.id.aiPublishRow).setOnClickListener((View v)->publish.toggle());
        publish.setOnCheckedChangeListener((v,isChecked)->{
            agreeRow.setVisibility(isChecked?View.VISIBLE:View.GONE);
            if(!isChecked)agree.setChecked(false);
            setError(agreeError,0);
        });
        agree.setOnCheckedChangeListener((v,isChecked)->setError(agreeError,0));
        TextView agreeText=findViewById(R.id.aiAgreeText);
        agreeText.setText(HtmlCompat.fromHtml(getString(R.string.ai_publish_agree),HtmlCompat.FROM_HTML_MODE_LEGACY));
        agreeText.setMovementMethod(LinkMovementMethod.getInstance());
    }

    //LoRA HalChatRP и Bonsai-8b для телефонов включены сразу: сам человек их не добавит, а без них персонаж работает плохо
    private void setModelDefaults() {
        loras.add(LORAS.get(0).id,1);
        mobileModel=MOBILE_MODELS.get(0).id;
        mobileLoras.add(MOBILE_LORAS.get(0).id,1);
        mobile.setChecked(true);
    }

    //State

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if(steps==null)return;
        try {
            outState.putString("data",collect().toString());
        } catch(JSONException e) {
            Log.e(TAG,"onSaveInstanceState",e);
        }
        outState.putInt("step",step);
        outState.putInt("mobileModel",mobileModel);
        outState.putString("mobileLoras",mobileLorasJson());
        outState.putLong("marketId",marketId);
        if(avatarUri!=null)outState.putString("avatar",avatarUri.toString());
        if(soundFile!=null) {
            outState.putString("sound",soundFile.getPath());
            outState.putString("soundTitle",soundTitle);
        }
    }

    private String mobileLorasJson() {
        try {
            return mobileLoras.toJson().toString();
        } catch(JSONException e) {
            return "[]";
        }
    }

    //Поля с текстом и переключатели восстанавливает система
    private void restore(Bundle state) {
        try {
            JSONObject data=new JSONObject(state.getString("data","{}"));
            JSONObject config=data.getJSONObject("aiConfig");
            temp.set(config.getDouble("temperature"));
            rep.set(config.getDouble("repetition_penalty"));
            topK.set(config.getDouble("top_k"));
            topP.set(config.getDouble("top_p"));
            setCompress(config.getInt("compress_context")==1);
            loras.restore(data.getJSONArray("ai_loras"));
            mobileLoras.restore(new JSONArray(state.getString("mobileLoras","[]")));
        } catch(JSONException e) {
            Log.e(TAG,"restore",e);
        }
        step=state.getInt("step");
        mobileModel=state.getInt("mobileModel");
        marketId=state.getLong("marketId");
        if(state.getString("avatar")!=null)setAvatar(Uri.parse(state.getString("avatar")));
        String path=state.getString("sound");
        if(path!=null&&new File(path).exists()) {
            soundFile=new File(path);
            soundTitle=state.getString("soundTitle");
        }
    }

    //Steps

    private void showStep(int step) {
        this.step=step;
        steps.setDisplayedChild(step);
        back.setImageResource(step==0?R.drawable.ic_close:R.drawable.ic_back);
        back.setContentDescription(getString(step==0?R.string.scan_close:R.string.hal_back));
        ((TextView)findViewById(R.id.aiStepLabel)).setText(getString(R.string.ai_step,step+1,STEPS));
        int[] bars={R.id.aiStepBar1,R.id.aiStepBar2,R.id.aiStepBar3};
        for(int i=0;i<bars.length;i++)findViewById(bars[i]).setSelected(i<=step);
        next.setText(step==STEPS-1?R.string.ai_create:R.string.ai_next);
        WindowCompat.getInsetsController(getWindow(),steps).hide(WindowInsetsCompat.Type.ime());
    }

    private void back() {
        if(isCreating) {
            confirm(R.string.ai_abort_q,()->{
                isAborted=true;
                finish();
            });
        } else if(step>0) {
            showStep(step-1);
        } else if(avatarUri!=null||name.length()+nick.length()+desc.length()+greeting.length()+prompt.length()>0) {
            confirm(R.string.ai_exit_q,this::finish);
        } else {
            finish();
        }
    }

    private void confirm(int text,Runnable onYes) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton(R.string.hdw_yes,(d,w)->onYes.run()).setNegativeButton(R.string.hdw_no,null).show();
    }

    private void next() {
        if(isCreating)return;
        if(step<STEPS-1) {
            if(checkStep(step))showStep(step+1);
            return;
        }
        for(int i=0;i<STEPS;i++) {
            if(checkStep(i))continue;
            if(i!=step)showStep(i);
            Toast.makeText(this,R.string.ai_check_fields,Toast.LENGTH_SHORT).show();
            return;
        }
        create();
    }

    /**
     * Проверяет поля шага и показывает ошибки под ними
     *
     * @param step Номер шага с 0
     * @return true - ошибок нет
     */
    private boolean checkStep(int step) {
        if(step==0) {
            boolean isName=check(name,nameError,NAME_MIN,R.string.ai_name_short,NAME_PATTERN,R.string.ai_name_error);
            boolean isDesc=check(desc,descError,TEXT_MIN,R.string.ai_desc_short,TEXT_PATTERN,R.string.ai_desc_error);
            boolean isGreeting=check(greeting,greetingError,1,R.string.ai_greeting_empty,TEXT_PATTERN,R.string.ai_greeting_error);
            if(!isName)name.requestFocus();
            else if(!isDesc)desc.requestFocus();
            else if(!isGreeting)greeting.requestFocus();
            return isName&&isDesc&&isGreeting;
        }
        if(step==1) {
            boolean isPrompt=text(prompt).length()>=TEXT_MIN;
            setError(promptError,isPrompt?0:R.string.ai_prompt_short);
            if(!isPrompt)prompt.requestFocus();
            return isPrompt;
        }
        boolean isSound=!sound.isChecked()||soundFile!=null;
        boolean isAgree=!publish.isChecked()||agree.isChecked();
        setError(soundError,isSound?0:R.string.ai_sound_error_pick);
        setError(agreeError,isAgree?0:R.string.ai_publish_agree_error);
        return isSound&&isAgree;
    }

    private boolean check(EditText field,TextView error,int min,int shortText,Pattern pattern,int patternText) {
        String value=text(field);
        int res=value.length()<min?shortText:pattern.matcher(value).matches()?0:patternText;
        setError(error,res);
        return res==0;
    }

    private void onInput(EditText field,TextView error,Pattern pattern,int patternText) {
        String value=text(field);
        setError(error,value.isEmpty()||pattern.matcher(value).matches()?0:patternText);
        updateTexts();
    }

    private void setError(TextView view,int text) {
        if(text!=0)view.setText(text);
        view.setVisibility(text==0?View.GONE:View.VISIBLE);
    }

    private static String text(EditText field) {
        return field.getText().toString().trim();
    }

    //Fields

    //Счётчики и превью
    private void updateTexts() {
        ((TextView)findViewById(R.id.aiDescCount)).setText(getString(R.string.ai_count,desc.length(),4000));
        ((TextView)findViewById(R.id.aiGreetingCount)).setText(getString(R.string.ai_count,greeting.length(),200));
        ((TextView)findViewById(R.id.aiPromptCount)).setText(getString(R.string.ai_count,prompt.length(),4000));
        String title=shownName(),hello=text(greeting);
        ((TextView)findViewById(R.id.aiPreviewName)).setText(title.isEmpty()?getString(R.string.ai_preview_name):title);
        ((TextView)findViewById(R.id.aiPreviewText)).setText(hello.isEmpty()?getString(R.string.ai_preview_text):hello);
    }

    //Ник, а без него - имя
    private String shownName() {
        String value=text(nick);
        return value.isEmpty()?text(name):value;
    }

    private void setAvatar(Uri uri) {
        avatarUri=uri;
        avatarId=null;
        for(ShapeableImageView view:new ShapeableImageView[]{avatar,previewAvatar}) {
            view.setContentPadding(0,0,0,0);
            view.setPadding(0,0,0,0);
            Glide.with(this).load(uri).centerCrop().into(view);
        }
    }

    private void setCompress(boolean isCompress) {
        ctxLast.setSelected(!isCompress);
        ctxSum.setSelected(isCompress);
    }

    private void updateMobile() {
        boolean isOn=mobile.isChecked();
        mobileBlock.setAlpha(isOn?1:0.5f);
        mobileModelView.setEnabled(isOn);
        mobileModelView.setText(nameOf(MOBILE_MODELS,mobileModel,R.string.ai_mobile_model_same));
        mobileLoras.setEnabled(isOn);
    }

    private String nameOf(List<Option> options,int id,int none) {
        for(Option option:options)if(option.id==id)return option.name;
        return getString(none);
    }

    /**
     * Лист выбора модели или LoRA
     *
     * @param title Заголовок
     * @param options Варианты
     * @param none Подпись варианта без выбора (id 0), 0 - такого варианта нет
     * @param selected Выбранный id
     * @param onPick Выбор
     * @return void
     */
    private void pickOption(int title,List<Option> options,int none,int selected,IntConsumer onPick) {
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        View view=getLayoutInflater().inflate(R.layout.sheet_ai_model,null);
        ((TextView)view.findViewById(R.id.aiModelTitle)).setText(title);
        LinearLayout list=view.findViewById(R.id.aiModelList);
        List<Option> rows=new ArrayList<>();
        if(none!=0)rows.add(new Option(0,getString(none),0,false));
        rows.addAll(options);
        for(Option option:rows) {
            View row=getLayoutInflater().inflate(R.layout.item_ai_model,list,false);
            ((TextView)row.findViewById(R.id.aiModelName)).setText(option.name);
            row.findViewById(R.id.aiModelLight).setVisibility(option.isLight?View.VISIBLE:View.GONE);
            TextView text=row.findViewById(R.id.aiModelDesc);
            if(option.desc!=0)text.setText(option.desc);
            else text.setVisibility(View.GONE);
            row.setSelected(option.id==selected);
            row.setOnClickListener((View v)->{
                sheet.dismiss();
                onPick.accept(option.id);
            });
            list.addView(row);
        }
        view.findViewById(R.id.aiModelSheetFind).setOnClickListener((View v)->{
            sheet.dismiss();
            openMarket();
        });
        sheet.setContentView(view);
        sheet.show();
    }

    private void openMarket() {
        startActivity(new Intent(this,MarketActivity.class));
    }

    //Prompt

    /**
     * Заменяет краткое описание в поле промпта полным промптом HalChat-RP. База шаблонов загружается при первом нажатии
     *
     * @return void
     */
    private void generatePrompt() {
        String text=text(prompt),title=text(name);
        if(text.isEmpty()||text.length()>PromptGenerator.DESC_MAX) {
            genStatus.setText(text.isEmpty()?R.string.ai_prompt_gen_empty:R.string.ai_prompt_gen_long);
            prompt.requestFocus();
            return;
        }
        setGenerating(true);
        CompletableFuture<List<PromptGenerator.Template>> templates=promptTemplates!=null?CompletableFuture.completedFuture(promptTemplates):hc.hcapi.getPromptTemplates();
        templates.thenApplyAsync(list->{
            String out=PromptGenerator.generate(list,text,title);
            runOnUiThread(()->promptTemplates=list);
            return out.substring(0,Math.min(PROMPT_MAX,out.length()));
        }).whenComplete((out,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            setGenerating(false);
            if(error!=null) {
                Log.e(TAG,"generatePrompt",error);
                genStatus.setText(R.string.ai_prompt_gen_error);
                return;
            }
            prompt.setText(out);
            Toast.makeText(this,R.string.ai_prompt_ready,Toast.LENGTH_SHORT).show();
        }));
    }

    private void setGenerating(boolean isGenerating) {
        gen.setEnabled(!isGenerating);
        gen.setText(isGenerating?R.string.ai_prompt_gen_wait:R.string.ai_prompt_gen);
        prompt.setEnabled(!isGenerating);
        prompt.setAlpha(isGenerating?0.6f:1);
        next.setEnabled(!isGenerating);
        genStatus.setText(R.string.ai_prompt_gen_hint);
    }

    //Sound

    private void updateSound() {
        soundFileRow.setVisibility(sound.isChecked()?View.VISIBLE:View.GONE);
        soundPlay.setVisibility(soundFile==null?View.INVISIBLE:View.VISIBLE);
        soundName.setText(soundFile==null?getString(R.string.ai_sound_pick):soundTitle);
    }

    /**
     * Проверяет выбранный звук (тип по расширению, до 3 секунд) и копирует его к себе. Ошибка - под строкой файла, прежний звук остаётся
     *
     * @param uri Файл из системного выбора
     * @return void
     */
    private void checkSound(Uri uri) {
        setError(soundError,0);
        String title=HalChatFunctionsLib.getFileNameFromUri(getContentResolver(),uri);
        String ext=title==null?"":title.substring(title.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        if(!Arrays.asList("mp3","wav","webm").contains(ext)) {
            setError(soundError,R.string.ai_sound_error_type);
            return;
        }
        TaskExecutorManager.getInstance().submitAPI("aiSound",()->{
            long duration=readDuration(uri);
            File file=null;
            if(duration>0&&duration<=SOUND_MAX_MS) {
                file=new File(getCacheDir(),"aiSound"+System.currentTimeMillis()+"."+ext);
                try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(file)) {
                    byte[] buffer=new byte[8192];
                    int read;
                    while((read=in.read(buffer))!=-1)out.write(buffer,0,read);
                } catch(Exception e) {
                    Log.e(TAG,"checkSound",e);
                    file=null;
                }
            }
            File copied=file;
            runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(this))return;
                if(copied==null) {
                    setError(soundError,duration>SOUND_MAX_MS?R.string.ai_sound_error_long:R.string.ai_sound_error_read);
                    return;
                }
                soundFile=copied;
                soundTitle=getString(R.string.ai_sound_file,title,duration/1000f);
                soundId=null;
                updateSound();
            });
            return null;
        });
    }

    //Длительность в мс, 0 - не прочиталась
    private long readDuration(Uri uri) {
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        try {
            retriever.setDataSource(this,uri);
            return Long.parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch(Exception e) {
            Log.e(TAG,"readDuration",e);
            return 0;
        } finally {
            try {
                retriever.release();
            } catch(Exception e) {
                Log.e(TAG,"readDuration release",e);
            }
        }
    }

    private void playSound() {
        stopSound();
        try {
            player=new MediaPlayer();
            player.setDataSource(soundFile.getPath());
            player.setOnCompletionListener(p->stopSound());
            player.prepare();
            player.start();
        } catch(IOException e) {
            Log.e(TAG,"playSound",e);
            stopSound();
            setError(soundError,R.string.ai_sound_error_play);
        }
    }

    private void stopSound() {
        if(player!=null)player.release();
        player=null;
    }

    @Override
    protected void onStop() {
        stopSound();
        super.onStop();
    }

    //Create

    /**
     * Параметры createPersonAI из полей, без avatar и sound_message: их id появляются после загрузки в HalDrive
     *
     * @return Параметры запроса
     * @throws JSONException Ошибка сборки JSON
     */
    private JSONObject collect() throws JSONException {
        JSONObject device=new JSONObject();
        if(mobile.isChecked()) {
            JSONObject config=new JSONObject();
            JSONArray list=mobileLoras.toJson();
            if(list.length()>0)config.put("ai_loras",list);
            if(mobileModel!=0)config.put("ai_model",mobileModel);
            device.put("mobile",config);
        }
        return new JSONObject().put("name",text(name)).put("description",text(desc))
                .put("ai_model",modelId).put("ai_loras",loras.toJson())
                .put("aiConfig",new JSONObject().put("temperature",temp.value).put("repetition_penalty",rep.value)
                        .put("top_k",(int)topK.value).put("top_p",topP.value)
                        .put("compress_context",ctxSum.isSelected()?1:0).put("prompt",text(prompt)))
                .put("personConfig",new JSONObject().put("greeting",text(greeting)).put("nickname",shownName()))
                .put("deviceConfig",device)
                .put("isPublic",publish.isChecked()?1:0).put("agreement",agree.isChecked()?1:0);
    }

    private void create() {
        //Персонаж уже создан, не открылся только чат: второго такого же не создаём
        if(marketId!=0) {
            setCreating(true);
            openChat();
            return;
        }
        JSONObject data;
        try {
            data=collect();
        } catch(JSONException e) {
            Log.e(TAG,"create",e);
            return;
        }
        setCreating(true);
        Uri image=avatarUri;
        File audio=sound.isChecked()?soundFile:null;
        TaskExecutorManager.getInstance().submitSend("createPersonAI",()->{
            try {
                if(avatarId==null)avatarId=upload(makeAvatarFile(image),"image/png");
                if(audio!=null&&soundId==null)soundId=upload(copySound(audio),soundType(audio));
                data.getJSONObject("personConfig").put("avatar",avatarId).put("sound_message",audio==null?DEFAULT_SOUND:soundId);
            } catch(Exception e) {
                Log.e(TAG,"create upload",e);
                fail(getString(NetRoute.isRelay()?R.string.relay_upload_blocked:R.string.ai_upload_failed));
                return null;
            }
            if(isAborted)return null;
            hc.hcapi.apiReqJson("createPersonAI",data).whenComplete((res,error)->{
                if(error!=null) {
                    Log.e(TAG,"createPersonAI",error);
                    fail(getString(R.string.call_failed_network));
                } else if(res.optInt("errorCode",-1)!=0) {
                    fail(res.optString("error",getString(R.string.ai_create_failed)));
                } else {
                    long id=res.optLong("marketId");
                    runOnUiThread(()->{
                        marketId=id;
                        if(!isAborted)openChat();
                    });
                }
            });
            return null;
        });
    }

    private void openChat() {
        new HalChatMarket(hc).createAIChat(this,marketId,0,text(name),false,"",()->setCreating(false));
    }

    //Загружает файл в папку system, как HDUploader на вебе. Файл перемещается в HalDriveFiles
    private String upload(File file,String type) throws IOException {
        String id=hc.hd.uploadHDFileWithoutThread("system",1,1,file,type,false);
        if(id==null)throw new IOException("Unable to upload "+type);
        return id;
    }

    //Без своей картинки - градиент с роботом, как на экране: сервер требует аватар
    private File makeAvatarFile(Uri uri) throws Exception {
        Bitmap bitmap;
        if(uri!=null) {
            bitmap=Glide.with(getApplicationContext()).asBitmap().load(uri).centerCrop().submit(AVATAR_SIZE,AVATAR_SIZE).get();
        } else {
            bitmap=Bitmap.createBitmap(AVATAR_SIZE,AVATAR_SIZE,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);
            int pad=AVATAR_SIZE/4;
            Drawable background=AppCompatResources.getDrawable(this,R.drawable.hal_avatar_new).mutate();
            background.setBounds(0,0,AVATAR_SIZE,AVATAR_SIZE);
            background.draw(canvas);
            Drawable icon=AppCompatResources.getDrawable(this,R.drawable.ic_robot).mutate();
            icon.setBounds(pad,pad,AVATAR_SIZE-pad,AVATAR_SIZE-pad);
            icon.draw(canvas);
        }
        File file=new File(hc.hd.directory,"aiAvatar"+System.currentTimeMillis()+".png");
        try(FileOutputStream out=new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
        }
        return file;
    }

    //Загруженный файл перемещается, а звук ещё нужен экрану для прослушивания
    private File copySound(File audio) throws IOException {
        File file=new File(hc.hd.directory,audio.getName());
        HalChatFunctionsLib.copyFile(audio,file);
        return file;
    }

    private static String soundType(File audio) {
        String name=audio.getName();
        return name.endsWith("mp3")?"audio/mpeg":name.endsWith("wav")?"audio/wav":"audio/webm";
    }

    private void fail(String text) {
        runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            Toast.makeText(this,text,Toast.LENGTH_LONG).show();
            setCreating(false);
        });
    }

    private void setCreating(boolean isCreating) {
        this.isCreating=isCreating;
        next.setEnabled(!isCreating);
        next.setText(isCreating?R.string.ai_creating:R.string.ai_create);
    }
}
