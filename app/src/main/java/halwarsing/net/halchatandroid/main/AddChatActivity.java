package halwarsing.net.halchatandroid.main;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.text.HtmlCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.imageview.ShapeableImageView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.encryption.RSAEncryptor;

//Новый чат, как createChat.php на вебе: фото, название, группа/канал, кто может войти, HalChatMeet, описание. Пароль создаётся сам
public class AddChatActivity extends AppCompatActivity {
    private final static String TAG="HCAAddChat";
    //512 - сторона фото чата, как OUT_SIZE на вебе
    private static final int ICON_SIZE=512;
    //81 - тег публикации нового чата в HalChatMeet, как на вебе
    private static final long MEET_TAG_CHAT=81;
    //Карточка варианта читается TalkBack как переключатель: «выбрано» по setSelected
    private static final View.AccessibilityDelegate OPTION_A11Y=new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host,info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(host.isSelected());
        }
    };
    private HalChat hc;
    private EditText nameInput,descInput;
    private View typeGroup,typeChannel,visPublic,visPrivate,meetRow;
    private Switch meetSwitch;
    private ShapeableImageView avatarView;
    private TextView avatarHint;
    private Button createBtn,customBtn;
    private Uri avatarUri=null;
    private boolean isCreating=false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        setContentView(R.layout.activity_add_chat);
        View footer=findViewById(R.id.addChatFooter);
        int footerPadding=footer.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            // Низ отдаём панели с кнопкой: она поднимается над клавиатурой, а её фон уходит под навигацию
            footer.setPadding(footer.getPaddingLeft(),footer.getPaddingTop(),footer.getPaddingRight(),footerPadding+Math.max(systemBars.bottom,ime.bottom));
            return insets;
        });

        findViewById(R.id.toolbar_back).setOnClickListener((View v)->finish());
        nameInput=findViewById(R.id.addChatName);
        descInput=findViewById(R.id.addChatDesc);
        typeGroup=findViewById(R.id.addChatTypeGroup);
        typeChannel=findViewById(R.id.addChatTypeChannel);
        visPublic=findViewById(R.id.addChatPublic);
        visPrivate=findViewById(R.id.addChatPrivate);
        meetRow=findViewById(R.id.addChatMeetRow);
        meetSwitch=findViewById(R.id.addChatMeet);
        avatarView=findViewById(R.id.addChatAvatar);
        avatarHint=findViewById(R.id.addChatAvatarHint);
        createBtn=findViewById(R.id.addChatCreate);
        customBtn=findViewById(R.id.addChatCustom);

        //Options: по умолчанию «Группа» и «Все по ссылке», как на вебе
        boolean isChannel=savedInstanceState!=null&&savedInstanceState.getBoolean("channel");
        boolean isPrivate=savedInstanceState!=null&&savedInstanceState.getBoolean("private");
        initOptionPair(typeGroup,typeChannel,isChannel);
        initOptionPair(visPublic,visPrivate,isPrivate);
        updateMeetRow();

        //HalChatMeet
        meetRow.setOnClickListener((View v)->meetSwitch.toggle());
        TextView meetDesc=findViewById(R.id.addChatMeetDesc);
        meetDesc.setText(HtmlCompat.fromHtml(getString(R.string.add_chat_meet_desc),HtmlCompat.FROM_HTML_MODE_LEGACY));
        meetDesc.setMovementMethod(LinkMovementMethod.getInstance());

        //Photo: Photo Picker, без разрешений на память
        ActivityResultLauncher<PickVisualMediaRequest> pickPhoto=registerForActivityResult(new ActivityResultContracts.PickVisualMedia(),uri->{
            if(uri!=null)setAvatar(uri);
        });
        avatarView.setOnClickListener((View v)->pickPhoto.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        if(savedInstanceState!=null&&savedInstanceState.getString("avatar")!=null) {
            setAvatar(Uri.parse(savedInstanceState.getString("avatar")));
        }

        //Description
        TextView descCount=findViewById(R.id.addChatDescCount);
        descCount.setText(getString(R.string.add_chat_desc_count,descInput.length()));
        descInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                descCount.setText(getString(R.string.add_chat_desc_count,s.length()));
            }
        });

        //Create: «Готово» на клавиатуре в названии - как «Создать чат» (Enter на вебе)
        nameInput.setOnEditorActionListener((TextView v,int actionId,KeyEvent e)->{
            if(actionId!=EditorInfo.IME_ACTION_DONE)return false;
            createBtn.performClick();
            return true;
        });
        createBtn.setOnClickListener((View v)->{
            if(checkName())createChat(HalChatFunctionsLib.generateChatPassword());
        });
        customBtn.setOnClickListener((View v)->{
            if(checkName())HalChatFunctionsLib.showChatPasswordDialog(this,R.string.add_chat_create,this::createChat);
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if(avatarUri!=null)outState.putString("avatar",avatarUri.toString());
        outState.putBoolean("channel",typeChannel.isSelected());
        outState.putBoolean("private",visPrivate.isSelected());
    }

    /**
     * Пара карточек-вариантов: выбрана одна, нажатие переносит выбор (отметку справа рисует разметка по setSelected)
     *
     * @param first Первая карточка
     * @param second Вторая карточка
     * @param isSecond true - выбрана вторая
     * @return void
     */
    private void initOptionPair(View first,View second,boolean isSecond) {
        first.setSelected(!isSecond);
        second.setSelected(isSecond);
        first.setAccessibilityDelegate(OPTION_A11Y);
        second.setAccessibilityDelegate(OPTION_A11Y);
        first.setOnClickListener((View v)->selectOption(first,second));
        second.setOnClickListener((View v)->selectOption(second,first));
    }

    private void selectOption(View selected,View other) {
        selected.setSelected(true);
        other.setSelected(false);
        updateMeetRow();
    }

    //HalChatMeet - только для чатов «Все по ссылке», как agreementDiv на вебе
    private void updateMeetRow() {
        meetRow.setVisibility(visPublic.isSelected()?View.VISIBLE:View.GONE);
    }

    private void setAvatar(Uri uri) {
        avatarUri=uri;
        //contentPadding, а не padding: от padding уменьшается и маска углов. setPadding - после поворота, когда отступ ещё не применён и ушёл бы в минус
        avatarView.setContentPadding(0,0,0,0);
        avatarView.setPadding(0,0,0,0);
        Glide.with(this).load(uri).centerCrop().into(avatarView);
        avatarHint.setText(R.string.add_chat_avatar_hint_change);
    }

    private boolean checkName() {
        if(nameInput.getText().toString().trim().length()<2) {
            Toast.makeText(this,"Введите название чата — хотя бы 2 символа",Toast.LENGTH_SHORT).show();
            nameInput.requestFocus();
            return false;
        }
        return true;
    }

    /**
     * Создаёт чат (фото, если выбрано, сначала загружается в HalDrive), при «Показать в HalChatMeet» отправляет публикацию
     * на проверку и открывает чат
     *
     * @param passwordText Пароль чата (авто или свой)
     * @return void
     */
    private void createChat(String passwordText) {
        if(isCreating)return;
        setCreating(true);
        String name=nameInput.getText().toString().trim();
        String description=descInput.getText().toString();
        String type=typeChannel.isSelected()?"2":"0";
        boolean isPublic=visPublic.isSelected();
        boolean isPublishMeet=isPublic&&meetSwitch.isChecked();
        Uri icon=avatarUri;

        TaskExecutorManager.getInstance().submitSend("createChat",()->{
            try {
                JSONObject args=new JSONObject();
                if(icon!=null) {
                    //publicType 3 - фото публикации видно в HalChatMeet всем, 2 - только участникам (как на вебе)
                    File iconFile=makeIconFile(icon);
                    if(iconFile!=null&&NetRoute.isUploadBlocked(iconFile.length())) {
                        fail(getString(R.string.relay_upload_blocked));
                        return null;
                    }
                    String iconId=iconFile==null?null:hc.hd.uploadHDFileWithoutThread("system",isPublishMeet?3:2,1,iconFile,"image/png",false);
                    if(iconId==null) {
                        fail("Не удалось загрузить фото чата. Попробуйте ещё раз или создайте чат без него.");
                        return null;
                    }
                    args.put("icon",iconId);
                }
                String p=hc.hh.Str2Hash(passwordText,100,10);
                args.put("password",RSAEncryptor.encryptPassword(p));
                args.put("hashPassword",hc.hh.Str2Hash(p,100,10));
                args.put("name",name);
                args.put("type",type);
                args.put("publicType",isPublic?"true":"false");
                args.put("description",description);
                hc.hcapi.apiReq("createChat",args).thenAccept(res->{
                    if(res.optInt("errorCode",-1)!=0) {
                        Log.e(TAG,"createChat: "+res.optString("error"));
                        fail(res.optString("error","Ошибка: чат не создан"));
                        return;
                    }
                    long chatId=res.optLong("chatId");
                    hc.chatGroupChats.addChat(chatId,p).thenAccept(n->{
                        hc.chatGroupChats.setPasswordChat(chatId,p);
                        if(isPublishMeet) {
                            publishMeet(chatId,p,description);
                        } else {
                            openChat(chatId);
                        }
                    });
                }).exceptionally(error->{
                    Log.e(TAG,"createChat",error);
                    fail("Нет связи с сервером, чат не создан");
                    return null;
                });
            } catch (Exception e) {
                Log.e(TAG,"createChat",e);
                fail("Ошибка: чат не создан");
            }
            return null;
        });
    }

    /**
     * Публикация нового чата в HalChatMeet (на проверку). Ошибка показывается, но чат всё равно открывается, как на вебе
     *
     * @param chatId UID чата
     * @param p Пароль чата (хэш, как в БД)
     * @param description Описание чата
     * @return void
     */
    private void publishMeet(long chatId,String p,String description) {
        new HalChatMeet(hc).create(chatId,p,description,Collections.singletonList(MEET_TAG_CHAT)).handle((res,error)->{
            if(error!=null) {
                Log.e(TAG,"publishMeet",error);
                toast("Чат создан, но в HalChatMeet не отправлен: нет связи с сервером");
            } else if(res.optInt("errorCode",-1)!=0) {
                toast(res.optString("error","Чат создан, но в HalChatMeet не отправлен"));
            } else {
                toast("Чат отправлен на проверку в HalChatMeet");
            }
            openChat(chatId);
            return null;
        });
    }

    /**
     * Квадрат 512 из выбранного фото в PNG для загрузки в HalDrive как фото чата (systemType 1). Вызывать не из главного потока
     *
     * @param uri Выбранное фото
     * @return Файл PNG или null при ошибке
     */
    private File makeIconFile(Uri uri) {
        try {
            Bitmap bitmap=Glide.with(getApplicationContext()).asBitmap().load(uri).centerCrop().submit(ICON_SIZE,ICON_SIZE).get();
            // Своё имя на каждый чат: с replace одно имя перезаписало бы фото прошлого созданного чата
            File file=new File(hc.hd.directory,"chatIcon"+System.currentTimeMillis()+".png");
            try(FileOutputStream out=new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
            }
            return file;
        } catch (Exception e) {
            Log.e(TAG,"makeIconFile",e);
            return null;
        }
    }

    private void openChat(long chatId) {
        runOnUiThread(()->ChatActivity.openOverChatList(this,chatId));
    }

    private void fail(String text) {
        runOnUiThread(()->{
            Toast.makeText(this,text,Toast.LENGTH_LONG).show();
            setCreating(false);
        });
    }

    private void toast(String text) {
        runOnUiThread(()->Toast.makeText(this,text,Toast.LENGTH_LONG).show());
    }

    private void setCreating(boolean creating) {
        isCreating=creating;
        createBtn.setEnabled(!creating);
        customBtn.setEnabled(!creating);
        createBtn.setText(creating?R.string.add_chat_creating:R.string.add_chat_create);
    }
}
