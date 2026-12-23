package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCSpace;

//Новое пространство и «Переименовать» (sheet_space_edit). Адрес следует за названием, пока его не правили руками
public class SpaceEditSheet {
    private static final Pattern NOT_ID_CHAR=Pattern.compile("[^a-zа-яё0-9_\\-]+");
    private static final Pattern ID_CHARS=Pattern.compile("^[a-zA-Zа-яА-ЯёЁ0-9_\\-]*$");
    private static final Pattern ID_EDGE=Pattern.compile("^[a-zA-Zа-яА-ЯёЁ0-9].*[a-zA-Zа-яА-ЯёЁ0-9]$|^[a-zA-Zа-яА-ЯёЁ0-9]$");
    private static final Set<String> RESERVED=new HashSet<>(Arrays.asList("main","main-voice","main-chat"));

    private final Activity activity;
    private final HalChat hc;
    private final HCChat chat;
    private final SpaceTree tree;
    private BottomSheetDialog sheet;
    private EditText name,address;
    private TextView nameHint,nameCount,addressHint,addressCount,whereTitle,wherePath;
    private ImageView whereIcon;
    private Button confirm,take;
    private View typeText,typeVoice;
    private int type;
    private long parentUid;
    private boolean isCreate=false,addressManual=false,settingAddress=false;
    private String serverAddressError=null;

    public SpaceEditSheet(Activity activity,HalChat hc,HCChat chat,SpaceTree tree) {
        this.activity=activity;
        this.hc=hc;
        this.chat=chat;
        this.tree=tree;
    }

    /**
     * Создание
     *
     * @param parentUid uid родителя, 0 - корень
     * @param type HCSpace.TYPE_TEXT или HCSpace.TYPE_VOICE
     * @return void
     */
    public void create(long parentUid,int type) {
        this.parentUid=parentUid;
        this.type=type;
        isCreate=true;
        open();
        typeText.setOnClickListener(v->setType(HCSpace.TYPE_TEXT));
        typeVoice.setOnClickListener(v->setType(HCSpace.TYPE_VOICE));
        setType(type);
        sheet.findViewById(R.id.spaceEditWhere).setOnClickListener(v->new SpaceMoveSheet(activity,hc,chat,tree).pick(this.parentUid,uid->{
            this.parentUid=uid;
            bindWhere();
        }));
        bindWhere();
        name.addTextChangedListener(watcher(()->{
            if(!addressManual)autoAddress();
            validate();
        }));
        address.addTextChangedListener(watcher(()->{
            if(settingAddress)return;
            serverAddressError=null;
            //Очистили - адрес снова следует за названием
            addressManual=address.length()>0;
            if(!addressManual)autoAddress();
            validate();
        }));
        take.setOnClickListener(v->{
            setAddress(freeAddress(address.getText().toString()));
            addressManual=true;
            validate();
        });
        confirm.setOnClickListener(v->submitCreate());
        validate();
        sheet.show();
        name.requestFocus();
    }

    /**
     * Переименование: тип, адрес и «Где» скрыты
     *
     * @param space Пространство
     * @return void
     */
    public void rename(HCSpace space) {
        open();
        ((TextView)sheet.findViewById(R.id.spaceEditTitle)).setText(R.string.space_rename);
        sheet.findViewById(R.id.spaceEditTypes).setVisibility(View.GONE);
        sheet.findViewById(R.id.spaceEditAddressBlock).setVisibility(View.GONE);
        sheet.findViewById(R.id.spaceEditWhereBlock).setVisibility(View.GONE);
        TextView fixed=sheet.findViewById(R.id.spaceEditAddressFixed);
        fixed.setVisibility(View.VISIBLE);
        fixed.setText(activity.getString(R.string.space_address_fixed,space.id));
        confirm.setText(R.string.space_save);
        name.setText(space.name);
        name.setSelection(name.length());
        name.addTextChangedListener(watcher(this::validate));
        confirm.setOnClickListener(v->{
            confirm.setEnabled(false);
            hc.chatSpaces.rename(chat.chatUID,space.uid,name.getText().toString()).thenAccept(res->activity.runOnUiThread(()->{
                confirm.setEnabled(true);
                if(SpacesSheet.showError(activity,hc,chat.chatUID,res,false))sheet.dismiss();
            }));
        });
        validate();
        sheet.show();
        name.requestFocus();
    }

    private void open() {
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_space_edit);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        name=sheet.findViewById(R.id.spaceEditName);
        address=sheet.findViewById(R.id.spaceEditAddress);
        nameHint=sheet.findViewById(R.id.spaceEditNameHint);
        nameCount=sheet.findViewById(R.id.spaceEditNameCount);
        addressHint=sheet.findViewById(R.id.spaceEditAddressHint);
        addressCount=sheet.findViewById(R.id.spaceEditAddressCount);
        whereTitle=sheet.findViewById(R.id.spaceEditWhereTitle);
        wherePath=sheet.findViewById(R.id.spaceEditWherePath);
        whereIcon=sheet.findViewById(R.id.spaceEditWhereIcon);
        confirm=sheet.findViewById(R.id.spaceEditConfirm);
        take=sheet.findViewById(R.id.spaceEditAddressTake);
        typeText=sheet.findViewById(R.id.spaceEditTypeText);
        typeVoice=sheet.findViewById(R.id.spaceEditTypeVoice);
        sheet.findViewById(R.id.spaceEditCancel).setOnClickListener(v->sheet.dismiss());
    }

    private void setType(int type) {
        this.type=type;
        typeText.setSelected(type==HCSpace.TYPE_TEXT);
        typeVoice.setSelected(type==HCSpace.TYPE_VOICE);
    }

    private void bindWhere() {
        HCSpace parent=tree.get(parentUid);
        if(parent==null) {
            parentUid=0;
            whereTitle.setText(R.string.space_where_root);
            wherePath.setText(chat.name);
            whereIcon.setImageResource(R.drawable.ic_space_main);
            return;
        }
        whereTitle.setText(activity.getString(R.string.space_where_inside,parent.name));
        wherePath.setText(tree.pathText(chat.name,parent.uid,activity.getString(R.string.space_path_sep))+" "+activity.getString(R.string.space_path_sep)+" "+parent.name);
        whereIcon.setImageResource(parent.isVoice()?R.drawable.ic_space_voice:R.drawable.ic_space_text);
    }

    private void submitCreate() {
        String id=address.getText().toString();
        confirm.setEnabled(false);
        hc.chatSpaces.create(chat.chatUID,parentUid,name.getText().toString(),type,id).thenAccept(res->activity.runOnUiThread(()->{
            String error=SpacesSheet.errorText(activity,res,true,tree.spaces.size());
            if(error==null) {
                sheet.dismiss();
                return;
            }
            if(res!=null&&res.optInt("errorCode",-1)==4) {
                //Занят на сервере (дерево устарело) или зарезервирован
                serverAddressError=error;
                validate();
                return;
            }
            SpacesSheet.showError(activity,hc,chat.chatUID,res,true);
            validate();
        }));
    }

    //Address

    /**
     * Адрес из названия: строчные, пробелы и знаки - «-», без «-»/«_» по краям, до 32; пусто - «space»; занят - «-2», «-3»...
     *
     * @return void
     */
    private void autoAddress() {
        String base=NOT_ID_CHAR.matcher(name.getText().toString().toLowerCase(Locale.ROOT)).replaceAll("-");
        base=trimEdges(base);
        if(base.length()>HalChatSpaces.ID_MAX)base=trimEdges(base.substring(0,HalChatSpaces.ID_MAX));
        if(base.isEmpty())base="space";
        setAddress(freeAddress(base));
    }

    private static String trimEdges(String s) {
        return s.replaceAll("^[-_]+","").replaceAll("[-_]+$","");
    }

    /**
     * Свободный адрес: сам или с «-2», «-3»... (обрезается, чтобы влезть в 32)
     *
     * @param base Желаемый адрес
     * @return Не занятый в дереве и не зарезервированный адрес
     */
    private String freeAddress(String base) {
        if(isFree(base))return base;
        for(int n=2;;n++) {
            String suffix="-"+n;
            String head=base.length()+suffix.length()>HalChatSpaces.ID_MAX?trimEdges(base.substring(0,HalChatSpaces.ID_MAX-suffix.length())):base;
            if(isFree(head+suffix))return head+suffix;
        }
    }

    private boolean isFree(String id) {
        if(RESERVED.contains(id.toLowerCase(Locale.ROOT)))return false;
        //С учётом регистра, как на сервере (utf8mb4_bin)
        for(HCSpace s:tree.spaces)if(s.id.equals(id))return false;
        return true;
    }

    private void setAddress(String id) {
        settingAddress=true;
        address.setText(id);
        address.setSelection(address.length());
        settingAddress=false;
    }

    //Validation

    private void validate() {
        String n=name.getText().toString();
        nameCount.setText(activity.getString(R.string.space_counter,n.length(),HalChatSpaces.NAME_MAX));
        String nameError=n.isEmpty()?null:HalChatSpaces.checkName(n)==null?null:activity.getString(R.string.space_name_error);
        setFieldError(name,nameHint,nameError,R.string.space_name_rules);
        boolean ok=!n.isEmpty()&&nameError==null;

        if(isCreate) {
            String id=address.getText().toString();
            addressCount.setText(activity.getString(R.string.space_counter,id.length(),HalChatSpaces.ID_MAX));
            String addressError=addressError(id);
            setFieldError(address,addressHint,addressError,R.string.space_address_hint);
            boolean taken=addressError!=null&&addressError.equals(activity.getString(R.string.space_address_taken));
            take.setVisibility(taken?View.VISIBLE:View.GONE);
            if(taken)take.setText(activity.getString(R.string.space_address_take,freeAddress(id)));
            ok&=!id.isEmpty()&&addressError==null;
        }
        confirm.setEnabled(ok);
    }

    private String addressError(String id) {
        if(serverAddressError!=null)return serverAddressError;
        if(id.isEmpty())return null;
        if(!ID_CHARS.matcher(id).matches())return activity.getString(R.string.space_address_chars);
        if(!ID_EDGE.matcher(id).matches())return activity.getString(R.string.space_address_edges);
        if(RESERVED.contains(id.toLowerCase(Locale.ROOT)))return activity.getString(R.string.space_address_reserved);
        if(!isFree(id))return activity.getString(R.string.space_address_taken);
        return null;
    }

    private void setFieldError(EditText field,TextView hint,String error,int normalHint) {
        //Смена фона сбрасывает отступы на отступы рисунка
        int l=field.getPaddingStart(),t=field.getPaddingTop(),r=field.getPaddingEnd(),b=field.getPaddingBottom();
        field.setBackgroundResource(error==null?R.drawable.hal_input:R.drawable.hal_input_error);
        field.setPaddingRelative(l,t,r,b);
        hint.setText(error==null?activity.getString(normalHint):error);
        hint.setTextColor(ContextCompat.getColor(activity,error==null?R.color.halMuted:R.color.halDanger));
    }

    private static TextWatcher watcher(Runnable onChange) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override public void afterTextChanged(Editable s) {onChange.run();}
        };
    }
}
