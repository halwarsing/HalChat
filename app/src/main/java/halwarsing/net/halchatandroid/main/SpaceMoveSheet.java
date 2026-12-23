package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.LongConsumer;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCSpace;

/* mode - режим панели
0 - перенести пространство
1 - выбрать «Где» для нового
2 - изменить порядок перетаскиванием
*/

//Выбор места и порядок (sheet_space_move). Строки - item_space, дерево раскрыто целиком
public class SpaceMoveSheet {
    private static final int MODE_MOVE=0;
    private static final int MODE_PICK=1;
    private static final int MODE_SORT=2;

    private final Activity activity;
    private final HalChat hc;
    private final HCChat chat;
    private SpaceTree tree;
    private BottomSheetDialog sheet;
    private SpaceRowAdapter adapter;
    private int mode;
    private HCSpace subject; //переносимое
    private long selected;
    private String query="";
    private Button confirm;

    public SpaceMoveSheet(Activity activity,HalChat hc,HCChat chat,SpaceTree tree) {
        this.activity=activity;
        this.hc=hc;
        this.chat=chat;
        this.tree=tree;
    }

    /**
     * Перенести пространство вместе с вложенными (в конец уровня)
     *
     * @param space Пространство
     * @return void
     */
    public void move(HCSpace space) {
        mode=MODE_MOVE;
        subject=space;
        selected=tree.parent(space.uid);
        open();
        title(activity.getString(R.string.space_move_title,space.name),activity.getString(R.string.space_move_depth,tree.branchDepth(space.uid)));
        confirm.setOnClickListener(v->{
            long target=selected;
            int index=0;
            for(HCSpace c:tree.children(target))if(c.uid!=space.uid)index++;
            confirm.setEnabled(false);
            hc.chatSpaces.move(chat.chatUID,space.uid,target,index).thenAccept(res->activity.runOnUiThread(()->{
                confirm.setEnabled(true);
                if(SpacesSheet.showError(activity,hc,chat.chatUID,res,false))sheet.dismiss();
            }));
        });
        render();
        sheet.show();
    }

    /**
     * «Где» для нового пространства
     *
     * @param current uid выбранного родителя, 0 - корень
     * @param onPick Получает uid родителя
     * @return void
     */
    public void pick(long current,LongConsumer onPick) {
        mode=MODE_PICK;
        selected=current;
        open();
        title(activity.getString(R.string.space_where),null);
        confirm.setText(R.string.space_sort_done);
        confirm.setOnClickListener(v->{
            sheet.dismiss();
            onPick.accept(selected);
        });
        render();
        sheet.show();
    }

    /**
     * Порядок: ручка ≡, только внутри своего уровня, ветка едет целиком. Каждое отпускание - hcspace.move
     *
     * @return void
     */
    public void sort() {
        mode=MODE_SORT;
        open();
        title(activity.getString(R.string.space_sort_title),activity.getString(R.string.space_sort_hint));
        sheet.findViewById(R.id.spaceMoveSearchBox).setVisibility(View.GONE);
        sheet.findViewById(R.id.spaceMoveHint).setVisibility(View.GONE);
        confirm.setVisibility(View.GONE);
        Button done=sheet.findViewById(R.id.spaceMoveDone);
        done.setVisibility(View.VISIBLE);
        done.setOnClickListener(v->sheet.dismiss());
        ItemTouchHelper helper=new ItemTouchHelper(new SortCallback());
        helper.attachToRecyclerView(sheet.findViewById(R.id.spaceMoveList));
        adapterListener.helper=helper;
        render();
        sheet.show();
    }

    private void open() {
        sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_space_move);
        SpacesSheet.expandTall(activity,sheet);
        confirm=sheet.findViewById(R.id.spaceMoveConfirm);
        adapter=new SpaceRowAdapter(activity,hc,adapterListener);
        RecyclerView list=sheet.findViewById(R.id.spaceMoveList);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(adapter);
        EditText search=sheet.findViewById(R.id.spaceMoveSearch);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                query=s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
    }

    private void title(String title,String sub) {
        ((TextView)sheet.findViewById(R.id.spaceMoveTitle)).setText(title);
        TextView subView=sheet.findViewById(R.id.spaceMoveSub);
        subView.setVisibility(sub==null?View.GONE:View.VISIBLE);
        subView.setText(sub);
    }

    private final RowListener adapterListener=new RowListener();

    private class RowListener implements SpaceRowAdapter.Listener {
        ItemTouchHelper helper;

        @Override
        public void onClick(SpaceRowAdapter.Row row) {
            if(mode==MODE_SORT)return;
            selected=row.uid;
            render();
        }

        @Override
        public void onStartDrag(RecyclerView.ViewHolder holder) {
            if(helper!=null)helper.startDrag(holder);
        }
    }

    /**
     * Можно ли положить сюда: не само, не во вложенное, и вся ветка не глубже 4
     *
     * @param target uid родителя, 0 - корень
     * @return true - можно
     */
    private boolean canPlace(long target) {
        int depth=mode==MODE_MOVE?tree.branchDepth(subject.uid):1;
        if(mode==MODE_MOVE) {
            if(target==subject.uid)return false;
            for(HCSpace d:tree.descendants(subject.uid))if(d.uid==target)return false;
        }
        return tree.level(target)+depth<=SpaceTree.MAX_DEPTH;
    }

    private void render() {
        List<SpaceRowAdapter.Row> rows=new ArrayList<>();
        if(mode==MODE_SORT) {
            rows.add(builtin(activity.getString(R.string.space_main_chat),R.drawable.ic_space_main,false));
            rows.add(builtin(activity.getString(R.string.space_main_voice),R.drawable.ic_space_voice,false));
        } else if(query.isEmpty()) {
            SpaceRowAdapter.Row root=builtin(activity.getString(R.string.space_move_root),R.drawable.ic_space_main,canPlace(0));
            root.checked=selected==0;
            root.tag=mode==MODE_MOVE&&tree.parent(subject.uid)==0;
            rows.add(root);
        }
        Set<Long> shown=null;
        if(!query.isEmpty()&&mode!=MODE_SORT) {
            shown=new HashSet<>();
            for(HCSpace s:tree.spaces) {
                if(!s.name.toLowerCase(Locale.ROOT).contains(query))continue;
                shown.add(s.uid);
                for(HCSpace p:tree.path(s.uid))shown.add(p.uid);
            }
        }
        for(HCSpace s:tree.descendants(0)) {
            if(shown!=null&&!shown.contains(s.uid))continue;
            SpaceRowAdapter.Row row=new SpaceRowAdapter.Row();
            row.uid=s.uid;
            row.space=s;
            row.name=s.name;
            row.icon=s.isVoice()?R.drawable.ic_space_voice:R.drawable.ic_space_text;
            row.level=tree.level(s.uid);
            if(mode==MODE_SORT) {
                row.drag=true;
            } else {
                row.enabled=canPlace(s.uid);
                row.checked=selected==s.uid;
                row.tag=mode==MODE_MOVE&&tree.parent(subject.uid)==s.uid;
            }
            rows.add(row);
        }
        adapter.setRows(rows);
        if(mode!=MODE_SORT)confirm.setEnabled(canPlace(selected)&&(mode!=MODE_MOVE||selected!=tree.parent(subject.uid)));
    }

    private SpaceRowAdapter.Row builtin(String name,int icon,boolean enabled) {
        SpaceRowAdapter.Row row=new SpaceRowAdapter.Row();
        row.uid=0;
        row.name=name;
        row.icon=icon;
        row.level=1;
        row.enabled=enabled;
        return row;
    }

    //Перетаскивание только среди братьев; отпускание - hcspace.move на новую позицию
    private class SortCallback extends ItemTouchHelper.SimpleCallback {
        SortCallback() {
            super(ItemTouchHelper.UP|ItemTouchHelper.DOWN,0);
        }

        @Override
        public boolean isLongPressDragEnabled() {
            return false;
        }

        /**
         * Меняет местами ветку перетаскиваемого и соседнюю ветку брата (по одной строке notifyItemMoved, чтобы жест не прервался)
         */
        @Override
        public boolean onMove(@NonNull RecyclerView rv,@NonNull RecyclerView.ViewHolder from,@NonNull RecyclerView.ViewHolder to) {
            List<SpaceRowAdapter.Row> rows=adapter.getRows();
            int xs=from.getAdapterPosition();
            SpaceRowAdapter.Row a=rows.get(xs);
            if(a.space==null)return false;
            //Брат, в ветку которого попали
            int ts=to.getAdapterPosition();
            while(ts>=0&&rows.get(ts).space!=null&&rows.get(ts).level>a.level)ts--;
            if(ts<0||rows.get(ts).space==null||ts==xs||tree.parent(rows.get(ts).uid)!=tree.parent(a.uid))return false;
            int kx=blockSize(rows,xs),kt=blockSize(rows,ts);
            if(ts==xs+kx) {
                for(int i=0;i<kt;i++)adapter.moveRow(ts+i,xs+i);
            } else if(ts+kt==xs) {
                for(int i=0;i<kx;i++)adapter.moveRow(xs+i,ts+i);
            } else {
                return false;
            }
            return true;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder,int direction) {}

        @Override
        public void clearView(@NonNull RecyclerView rv,@NonNull RecyclerView.ViewHolder holder) {
            super.clearView(rv,holder);
            int pos=holder.getAdapterPosition();
            if(pos==RecyclerView.NO_POSITION)return;
            SpaceRowAdapter.Row row=adapter.getRows().get(pos);
            if(row.space==null)return;
            long parent=tree.parent(row.uid);
            int index=0;
            for(SpaceRowAdapter.Row r:adapter.getRows()) {
                if(r.uid==row.uid)break;
                if(r.space!=null&&tree.parent(r.uid)==parent)index++;
            }
            if(index==tree.children(parent).indexOf(row.space))return;
            hc.chatSpaces.move(chat.chatUID,row.uid,parent,index).thenAccept(res->activity.runOnUiThread(()->{
                SpacesSheet.showError(activity,hc,chat.chatUID,res,false);
                tree=new SpaceTree(hc.chatSpaces.getSpaces(chat.chatUID));
                render();
            }));
        }
    }

    /**
     * Строк в ветке: сама строка и идущие за ней строки глубже
     *
     * @param rows Строки
     * @param pos Позиция строки
     * @return Размер ветки
     */
    private static int blockSize(List<SpaceRowAdapter.Row> rows,int pos) {
        int level=rows.get(pos).level,n=1;
        while(pos+n<rows.size()&&rows.get(pos+n).level>level)n++;
        return n;
    }
}
