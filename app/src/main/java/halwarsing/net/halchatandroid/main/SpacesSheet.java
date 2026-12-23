package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCSpace;
import halwarsing.net.halchatandroid.type.HNUser;
import halwarsing.net.halchatandroid.type.HalChatSpacesI;

//Панель пространств чата (sheet_spaces): дерево из кэша, поиск, сворачивание, кто в голосовом, управление (только canManage и с сетью)
public class SpacesSheet implements HalChatSpacesI {
    private static final String PREFS="hca_spaces";

    public interface Callback {
        /**
         * @param spaceUid uid текстового пространства, 0 - основной чат
         */
        void onOpenSpace(long spaceUid);

        /**
         * @param voiceId Текстовый id голосового (HCSpace.MAIN_VOICE_ID - «Голосовой канал»)
         * @param name Название для экранов голосового
         */
        void onOpenVoice(String voiceId,String name);
    }

    //Данные панели, собираются не в UI-потоке
    static class Snapshot {
        SpaceTree tree;
        Map<String,List<HNUser>> voice=new HashMap<>();
        int mainUnread;
        boolean canManage,hasCache;
    }

    private final Activity activity;
    private final HalChat hc;
    private final HCChat chat;
    private final long currentUid;
    private final Callback callback;
    private BottomSheetDialog sheet;
    private SpaceRowAdapter adapter;
    private Snapshot snap;
    private boolean online=true,treeFailed=false;
    private String query="";
    private final Set<Long> folded=new HashSet<>();
    //Последний шаг обучения, null - обычное открытие
    private Runnable onTrainingEnd;
    private int trainingBefore;
    private boolean isTrainingShown=false;

    private TextView foundText,noneText,noRights,offline;
    private ImageButton addBtn,foldBtn;
    private View emptyBlock,errorBlock;
    private RecyclerView list;

    public SpacesSheet(Activity activity,HalChat hc,HCChat chat,long currentUid,Callback callback) {
        this.activity=activity;
        this.hc=hc;
        this.chat=chat;
        this.currentUid=currentUid;
        this.callback=callback;
    }

    public void show() {
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_spaces);
        expandTall(activity,sheet);

        foundText=sheet.findViewById(R.id.spacesFound);
        noneText=sheet.findViewById(R.id.spacesNone);
        noRights=sheet.findViewById(R.id.spacesNoRights);
        offline=sheet.findViewById(R.id.spacesOffline);
        addBtn=sheet.findViewById(R.id.spacesAdd);
        foldBtn=sheet.findViewById(R.id.spacesFold);
        emptyBlock=sheet.findViewById(R.id.spacesEmpty);
        errorBlock=sheet.findViewById(R.id.spacesError);
        list=sheet.findViewById(R.id.spacesList);
        EditText search=sheet.findViewById(R.id.spacesSearch);

        folded.clear();
        for(String s:prefs(activity).getStringSet(foldKey(),new HashSet<>()))folded.add(Long.parseLong(s));

        adapter=new SpaceRowAdapter(activity,hc,new SpaceRowAdapter.Listener() {
            @Override
            public void onClick(SpaceRowAdapter.Row row) {
                open(row);
            }

            @Override
            public boolean onLongClick(SpaceRowAdapter.Row row,View anchor) {
                if(row.space==null||!canEdit())return false;
                showMenu(row.space,anchor);
                return true;
            }

            @Override
            public void onFold(SpaceRowAdapter.Row row) {
                if(!folded.remove(row.uid))folded.add(row.uid);
                saveFolded();
                render();
            }
        });
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(adapter);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                query=s.toString().trim();
                render();
            }
        });
        foldBtn.setOnClickListener(v->toggleFoldAll());
        addBtn.setOnClickListener(v->new SpaceEditSheet(activity,hc,chat,snapTree()).create(0,HCSpace.TYPE_TEXT));
        sheet.findViewById(R.id.spacesAddText).setOnClickListener(v->new SpaceEditSheet(activity,hc,chat,snapTree()).create(0,HCSpace.TYPE_TEXT));
        sheet.findViewById(R.id.spacesAddVoice).setOnClickListener(v->new SpaceEditSheet(activity,hc,chat,snapTree()).create(0,HCSpace.TYPE_VOICE));
        sheet.findViewById(R.id.spacesRetry).setOnClickListener(v->loadTree());

        hc.chatSpaces.addListener(this);
        sheet.setOnDismissListener(d->{
            hc.chatSpaces.removeListener(this);
            endTraining();
        });
        sheet.show();
        refresh();
        loadTree();
    }

    /**
     * Открывает панель с последним шагом обучения
     *
     * @param before Сколько шагов уже показано на экране чата
     * @param onEnd Шаг пройден или панель закрыли
     * @return void
     */
    public void showTraining(int before,Runnable onEnd) {
        trainingBefore=before;
        onTrainingEnd=onEnd;
        show();
    }

    private void startTraining() {
        if(onTrainingEnd==null||isTrainingShown)return;
        isTrainingShown=true;
        boolean isEdit=canEdit();
        int[] create={R.drawable.ic_plus,R.string.tour_spaces_create};
        int[] voice={R.drawable.ic_microphone,R.string.tour_spaces_voice};
        int[] sub={R.drawable.ic_hash,R.string.tour_spaces_sub};
        TourOverlayView.Step step=new TourOverlayView.Step(()->isEdit?addBtn:list,R.string.tour_spaces_in,0);
        if(isEdit)step.points(create,voice,sub);
        else step.points(voice,sub);
        List<TourOverlayView.Step> steps=new ArrayList<>();
        steps.add(step);
        //«Назад» закрывает панель вместе с подсказкой
        TourOverlayView.show(sheet.findViewById(android.R.id.content),null,steps,trainingBefore,0,0,new TourOverlayView.Listener() {
            @Override
            public void onStep(int index) {}

            @Override
            public void onEnd(boolean isSkipped) {
                endTraining();
            }
        });
    }

    private void endTraining() {
        if(onTrainingEnd==null)return;
        Runnable onEnd=onTrainingEnd;
        onTrainingEnd=null;
        onEnd.run();
    }

    private void loadTree() {
        hc.chatSpaces.loadTree(chat.chatUID).thenAccept(ok->activity.runOnUiThread(()->{
            online=ok;
            treeFailed=!ok;
            refresh();
        }));
    }

    @Override
    public void onSpacesChanged(long chatId) {
        if(chatId==chat.chatUID)refresh();
    }

    @Override
    public void onVoiceChanged(long chatId) {
        if(chatId==chat.chatUID)refresh();
    }

    /**
     * Перечитывает дерево из БД (не в UI-потоке) и перерисовывает
     *
     * @return void
     */
    private void refresh() {
        CompletableFuture.supplyAsync(()->snapshot(hc,chat.chatUID)).thenAccept(s->activity.runOnUiThread(()->{
            if(sheet==null||!sheet.isShowing())return;
            snap=s;
            render();
            //После раскладки: до неё у показанных кнопок и списка нет размеров
            if(onTrainingEnd!=null)list.post(()->{
                if(sheet.isShowing())startTraining();
            });
        }));
    }

    static Snapshot snapshot(HalChat hc,long chatId) {
        Snapshot s=new Snapshot();
        s.tree=new SpaceTree(hc.chatSpaces.getSpaces(chatId));
        s.mainUnread=hc.chatGroupChats.getUnreadCount(chatId);
        s.canManage=hc.chatSpaces.canManage(chatId);
        s.hasCache=hc.chatSpaces.hasCache(chatId);
        s.voice.put(HCSpace.MAIN_VOICE_ID,hc.chatSpaces.getVoiceUsers(chatId,HCSpace.MAIN_VOICE_ID));
        for(HCSpace sp:s.tree.spaces)if(sp.isVoice())s.voice.put(sp.id,hc.chatSpaces.getVoiceUsers(chatId,sp.id));
        return s;
    }

    private SpaceTree snapTree() {
        return snap==null?new SpaceTree(new ArrayList<>()):snap.tree;
    }

    private boolean canEdit() {
        return online&&snap!=null&&snap.canManage;
    }

    private void render() {
        if(snap==null)return;
        boolean searching=!query.isEmpty();
        boolean error=treeFailed&&!snap.hasCache;
        errorBlock.setVisibility(error?View.VISIBLE:View.GONE);
        offline.setVisibility(treeFailed&&snap.hasCache?View.VISIBLE:View.GONE);
        addBtn.setVisibility(canEdit()?View.VISIBLE:View.GONE);
        foldBtn.setVisibility(searching?View.GONE:View.VISIBLE);
        boolean anyOpen=false;
        for(HCSpace s:snap.tree.spaces)if(snap.tree.hasChildren(s.uid)&&!isFolded(s.uid))anyOpen=true;
        foldBtn.setImageResource(anyOpen?R.drawable.ic_space_collapse:R.drawable.ic_space_expand);
        foldBtn.setContentDescription(activity.getString(anyOpen?R.string.space_collapse_all:R.string.space_expand_all));
        if(error) {
            list.setVisibility(View.GONE);
            emptyBlock.setVisibility(View.GONE);
            noRights.setVisibility(View.GONE);
            noneText.setVisibility(View.GONE);
            foundText.setVisibility(View.GONE);
            return;
        }
        list.setVisibility(View.VISIBLE);

        List<SpaceRowAdapter.Row> rows=searching?searchRows():treeRows();
        adapter.setRows(rows);

        boolean empty=snap.tree.isEmpty()&&!searching&&(snap.hasCache||!treeFailed);
        emptyBlock.setVisibility(empty&&canEdit()?View.VISIBLE:View.GONE);
        noRights.setVisibility(empty&&!snap.canManage?View.VISIBLE:View.GONE);
        int found=0;
        for(SpaceRowAdapter.Row r:rows)if(r.kind==SpaceRowAdapter.KIND_SPACE&&!r.faded)found++;
        foundText.setVisibility(searching?View.VISIBLE:View.GONE);
        foundText.setText(activity.getString(R.string.space_search_found,found));
        noneText.setVisibility(searching&&found==0?View.VISIBLE:View.GONE);
        noneText.setText(activity.getString(R.string.space_search_none,query));
    }

    /**
     * Свёрнута ли ветка: ветка с текущим пространством всегда раскрыта
     *
     * @param uid uid пространства
     * @return true - свёрнута
     */
    private boolean isFolded(long uid) {
        if(!folded.contains(uid))return false;
        for(HCSpace p:snap.tree.path(currentUid))if(p.uid==uid)return false;
        return true;
    }

    private List<SpaceRowAdapter.Row> treeRows() {
        List<SpaceRowAdapter.Row> rows=new ArrayList<>();
        addBuiltins(rows,null);
        addBranch(rows,0);
        return rows;
    }

    private void addBranch(List<SpaceRowAdapter.Row> rows,long parent) {
        for(HCSpace s:snap.tree.children(parent)) {
            SpaceRowAdapter.Row row=spaceRow(s,s.name);
            rows.add(row);
            addUsers(rows,s.isVoice()?s.id:null,row.level);
            if(!row.folded)addBranch(rows,s.uid);
        }
    }

    private List<SpaceRowAdapter.Row> searchRows() {
        String q=query.toLowerCase(Locale.ROOT);
        List<SpaceRowAdapter.Row> rows=new ArrayList<>();
        addBuiltins(rows,q);
        Set<Long> matched=new HashSet<>(),shown=new HashSet<>();
        for(HCSpace s:snap.tree.spaces) {
            if(!s.name.toLowerCase(Locale.ROOT).contains(q))continue;
            matched.add(s.uid);
            shown.add(s.uid);
            for(HCSpace p:snap.tree.path(s.uid))shown.add(p.uid);
        }
        for(HCSpace s:snap.tree.descendants(0)) {
            if(!shown.contains(s.uid))continue;
            SpaceRowAdapter.Row row=spaceRow(s,matched.contains(s.uid)?mark(s.name,q):s.name);
            row.folded=false;
            row.faded=!matched.contains(s.uid);
            rows.add(row);
        }
        return rows;
    }

    /**
     * «Основной чат» и «Голосовой канал» - всегда первыми (в поиске - если подходят)
     *
     * @param rows Куда добавить
     * @param q Запрос в нижнем регистре, null - без поиска
     * @return void
     */
    private void addBuiltins(List<SpaceRowAdapter.Row> rows,String q) {
        String mainName=activity.getString(R.string.space_main_chat);
        String voiceName=activity.getString(R.string.space_main_voice);
        if(q==null||mainName.toLowerCase(Locale.ROOT).contains(q)) {
            SpaceRowAdapter.Row main=new SpaceRowAdapter.Row();
            main.uid=SpaceRowAdapter.UID_MAIN;
            main.name=q==null?mainName:mark(mainName,q);
            main.icon=R.drawable.ic_space_main;
            main.level=1;
            main.selected=currentUid==0;
            main.unread=snap.mainUnread;
            main.muted=chat.notifyMode!=0;
            rows.add(main);
        }
        if(q==null||voiceName.toLowerCase(Locale.ROOT).contains(q)) {
            SpaceRowAdapter.Row voice=new SpaceRowAdapter.Row();
            voice.uid=SpaceRowAdapter.UID_MAIN_VOICE;
            voice.name=q==null?voiceName:mark(voiceName,q);
            voice.icon=R.drawable.ic_space_voice;
            voice.level=1;
            voice.voice=voiceUsers(HCSpace.MAIN_VOICE_ID).size();
            rows.add(voice);
            if(q==null)addUsers(rows,HCSpace.MAIN_VOICE_ID,1);
        }
    }

    private SpaceRowAdapter.Row spaceRow(HCSpace s,CharSequence name) {
        SpaceRowAdapter.Row row=new SpaceRowAdapter.Row();
        row.uid=s.uid;
        row.space=s;
        row.name=name;
        row.icon=s.isVoice()?R.drawable.ic_space_voice:R.drawable.ic_space_text;
        row.level=snap.tree.level(s.uid);
        row.hasKids=snap.tree.hasChildren(s.uid);
        row.folded=row.hasKids&&isFolded(s.uid);
        row.sum=row.folded?snap.tree.branchUnread(s.uid):0;
        row.selected=s.uid==currentUid;
        row.unread=s.unread;
        row.muted=chat.notifyMode!=0;
        if(s.isVoice())row.voice=voiceUsers(s.id).size();
        return row;
    }

    private void addUsers(List<SpaceRowAdapter.Row> rows,String voiceId,int level) {
        if(voiceId==null)return;
        List<HNUser> users=voiceUsers(voiceId);
        if(users.isEmpty())return;
        SpaceRowAdapter.Row row=new SpaceRowAdapter.Row();
        row.kind=SpaceRowAdapter.KIND_USERS;
        row.level=level;
        row.users=users;
        rows.add(row);
    }

    private List<HNUser> voiceUsers(String voiceId) {
        List<HNUser> users=snap.voice.get(voiceId);
        return users==null?new ArrayList<>():users;
    }

    private CharSequence mark(String text,String q) {
        SpannableString out=new SpannableString(text);
        int at=text.toLowerCase(Locale.ROOT).indexOf(q);
        if(at>=0)out.setSpan(new BackgroundColorSpan(ContextCompat.getColor(activity,R.color.halSpaceMark)),at,at+q.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return out;
    }

    private void toggleFoldAll() {
        boolean anyOpen=false;
        for(HCSpace s:snap.tree.spaces)if(snap.tree.hasChildren(s.uid)&&!isFolded(s.uid))anyOpen=true;
        folded.clear();
        if(anyOpen)for(HCSpace s:snap.tree.spaces)if(snap.tree.hasChildren(s.uid))folded.add(s.uid);
        saveFolded();
        render();
    }

    private void open(SpaceRowAdapter.Row row) {
        if(row.kind!=SpaceRowAdapter.KIND_SPACE)return;
        sheet.dismiss();
        if(row.uid==SpaceRowAdapter.UID_MAIN_VOICE)callback.onOpenVoice(HCSpace.MAIN_VOICE_ID,activity.getString(R.string.space_main_voice));
        else if(row.space!=null&&row.space.isVoice())callback.onOpenVoice(row.space.id,row.space.name);
        else callback.onOpenSpace(row.uid);
    }

    //Management

    private void showMenu(HCSpace space,View anchor) {
        View menu=LayoutInflater.from(activity).inflate(R.layout.context_menu_space,null);
        PopupWindow popup=new PopupWindow(menu,ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,true);
        ((ImageView)menu.findViewById(R.id.spaceMenuIcon)).setImageResource(space.isVoice()?R.drawable.ic_space_voice:R.drawable.ic_space_text);
        ((TextView)menu.findViewById(R.id.spaceMenuName)).setText(space.name);
        SpaceTree tree=snap.tree;
        View inside=menu.findViewById(R.id.spaceMenuInside);
        inside.setVisibility(tree.level(space.uid)>=SpaceTree.MAX_DEPTH?View.GONE:View.VISIBLE);
        menu.findViewById(R.id.spaceMenuRename).setOnClickListener(v->{
            popup.dismiss();
            new SpaceEditSheet(activity,hc,chat,tree).rename(space);
        });
        inside.setOnClickListener(v->{
            popup.dismiss();
            new SpaceEditSheet(activity,hc,chat,tree).create(space.uid,HCSpace.TYPE_TEXT);
        });
        menu.findViewById(R.id.spaceMenuMove).setOnClickListener(v->{
            popup.dismiss();
            new SpaceMoveSheet(activity,hc,chat,tree).move(space);
        });
        menu.findViewById(R.id.spaceMenuSort).setOnClickListener(v->{
            popup.dismiss();
            new SpaceMoveSheet(activity,hc,chat,tree).sort();
        });
        menu.findViewById(R.id.spaceMenuDelete).setOnClickListener(v->{
            popup.dismiss();
            confirmDelete(space,tree);
        });
        showPopupAt(activity,popup,menu,anchor);
    }

    private void confirmDelete(HCSpace space,SpaceTree tree) {
        List<HCSpace> kids=tree.descendants(space.uid);
        StringBuilder text=new StringBuilder();
        if(kids.isEmpty()) {
            text.append(activity.getString(R.string.space_delete_text_single));
        } else {
            text.append(activity.getString(R.string.space_delete_kids));
            for(int i=0;i<kids.size()&&i<3;i++)text.append("\n• ").append(kids.get(i).name);
            if(kids.size()>3)text.append('\n').append(activity.getString(R.string.space_delete_more,kids.size()-3));
            text.append("\n\n").append(activity.getString(R.string.space_delete_text));
        }
        AlertDialog dialog=new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.space_delete_title,space.name))
                .setMessage(text)
                .setNegativeButton(R.string.space_cancel,null)
                .setPositiveButton(R.string.space_delete,(d,w)->hc.chatSpaces.delete(chat.chatUID,space.uid)
                        .thenAccept(res->activity.runOnUiThread(()->showError(activity,hc,chat.chatUID,res,false))))
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ContextCompat.getColor(activity,R.color.halDanger));
    }

    //Shared

    /**
     * Текст ошибки сервера по управлению пространствами (PROTOCOL-CORE.md §1)
     *
     * @param context Контекст
     * @param res Ответ сервера (null - нет связи)
     * @param isCreate true - создание (ошибка 5 бывает и про лимит 100)
     * @param count Пространств в чате сейчас
     * @return Текст или null - успех
     */
    static String errorText(Context context,JSONObject res,boolean isCreate,int count) {
        if(HalChatSpaces.isOk(res))return null;
        if(res==null)return context.getString(R.string.space_offline);
        switch(res.optInt("errorCode",-1)) {
            case 3:return context.getString(R.string.space_no_rights);
            case 4:return context.getString(R.string.space_address_taken);
            case 5:return context.getString(isCreate&&count>=100?R.string.space_limit:R.string.space_too_deep);
            default:return res.optString("error",context.getString(R.string.space_load_error));
        }
    }

    /**
     * Показывает ошибку управления тостом; ошибка 3 (нет прав) - ещё и перезапрос дерева
     *
     * @param activity Экран
     * @param hc HalChat
     * @param chatId UID чата
     * @param res Ответ сервера
     * @param isCreate true - создание
     * @return true - успех
     */
    static boolean showError(Activity activity,HalChat hc,long chatId,JSONObject res,boolean isCreate) {
        String error=errorText(activity,res,isCreate,0);
        if(error==null)return true;
        if(res!=null&&res.optInt("errorCode",-1)==3)hc.chatSpaces.loadTree(chatId);
        Toast.makeText(activity,error,Toast.LENGTH_SHORT).show();
        return false;
    }

    /**
     * Высокая нижняя панель: до 64dp от верха, сразу раскрыта
     *
     * @param activity Экран
     * @param sheet Панель (после setContentView)
     * @return void
     */
    static void expandTall(Activity activity,BottomSheetDialog sheet) {
        View content=sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(content==null)return;
        Rect frame=new Rect();
        activity.getWindow().getDecorView().getWindowVisibleDisplayFrame(frame);
        int height=frame.height()-(int)(64*activity.getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp=content.getLayoutParams();
        lp.height=height;
        content.setLayoutParams(lp);
        BottomSheetBehavior<FrameLayout> behavior=sheet.getBehavior();
        behavior.setPeekHeight(height);
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    /**
     * Всплывающее меню под строкой (над ней, если не помещается), как context_menu_message
     *
     * @param activity Экран
     * @param popup Окно
     * @param menu Содержимое
     * @param anchor Строка
     * @return void
     */
    static void showPopupAt(Activity activity,PopupWindow popup,View menu,View anchor) {
        Rect frame=new Rect();
        View decor=activity.getWindow().getDecorView();
        decor.getWindowVisibleDisplayFrame(frame);
        menu.measure(View.MeasureSpec.makeMeasureSpec(frame.width(),View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(frame.height(),View.MeasureSpec.AT_MOST));
        int w=menu.getMeasuredWidth(),h=menu.getMeasuredHeight();
        int margin=(int)(8*activity.getResources().getDisplayMetrics().density);
        int[] at=new int[2];
        anchor.getLocationOnScreen(at);
        int x=Math.max(frame.left+margin,Math.min(at[0]+(anchor.getWidth()-w)/2,frame.right-w-margin));
        int y=at[1]+anchor.getHeight();
        if(y+h>frame.bottom-margin)y=at[1]-h;
        y=Math.max(frame.top+margin,Math.min(y,frame.bottom-h-margin));
        popup.setWidth(w);
        popup.setHeight(h);
        popup.showAtLocation(anchor.getRootView(),Gravity.TOP|Gravity.START,x,y);
    }

    private SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }

    private String foldKey() {
        return "fold_"+chat.chatUID;
    }

    private void saveFolded() {
        Set<String> out=new HashSet<>();
        for(long uid:folded)out.add(String.valueOf(uid));
        prefs(activity).edit().putStringSet(foldKey(),out).apply();
    }
}
