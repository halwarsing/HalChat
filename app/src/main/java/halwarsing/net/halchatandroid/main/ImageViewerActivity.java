package halwarsing.net.halchatandroid.main;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.method.ScrollingMovementMethod;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.HCPhoto;
import halwarsing.net.halchatandroid.type.HDFile;
import halwarsing.net.halchatandroid.views.ZoomableImageView;

/* EXTRA_ACTION - что сделать чату после закрытия
1 - перейти к сообщению
2 - ответить
3 - удалить
*/
//Просмотр фото чата: листание, масштаб, поделиться, скачать, ответить
public class ImageViewerActivity extends AppCompatActivity {
    private static final String TAG="HCAIMAGES";
    protected static final String EXTRA_CHAT="chatId";
    protected static final String EXTRA_SPACE="spaceUid";
    protected static final String EXTRA_COMMENT="commentId";
    protected static final String EXTRA_MSG="msgId";
    protected static final String EXTRA_FILE="fileId";
    protected static final String EXTRA_ACTION="action";
    protected static final int ACTION_GOTO=1;
    protected static final int ACTION_REPLY=2;
    protected static final int ACTION_DELETE=3;

    //Больше не декодируем: 4 байта на точку, а в памяти до трёх страниц
    private static final int MAX_IMAGE_SIDE=3072;
    private static final int THUMB_SIDE=300;
    private static final int CAPTION_LINES=3;
    private static final int CAPTION_LINES_FULL=14;
    private static final int PULL_CLOSE_DP=110;
    private static final long ZOOM_SHOW_MS=1000;

    private HalChat hc;
    private long chatId;
    private List<HCPhoto> photos=Collections.emptyList();
    private int current=-1;
    //Сообщение текущего фото, null - ещё читается
    private HCMessage message;
    private boolean isCaptionFull=false;
    private final FileSaver saver=new FileSaver(this);

    private View root,controls,menuBtn,replyBtn;
    private ViewPager2 pager;
    private RecyclerView thumbs;
    private ImageView avatarView;
    private TextView nameView,timeView,countView,captionView,zoomView;
    private final Runnable hideZoom=()->zoomView.setVisibility(View.GONE);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        //Просмотр тёмный в обеих темах, его меню и диалог тоже
        getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this,SystemBarStyle.dark(Color.TRANSPARENT),SystemBarStyle.dark(Color.TRANSPARENT));
        hc=((HalChatApp)getApplicationContext()).getHalChat();
        if(!hc.isLogIn) {
            finish();
            return;
        }
        setContentView(R.layout.activity_image_viewer);

        root=findViewById(R.id.main);
        //Прозрачность меняется, пока тянут вниз: без mutate она досталась бы и другим чёрным фонам
        root.getBackground().mutate();
        controls=findViewById(R.id.viewerControls);
        menuBtn=findViewById(R.id.viewerMenu);
        replyBtn=findViewById(R.id.viewerReply);
        pager=findViewById(R.id.viewerPager);
        thumbs=findViewById(R.id.viewerThumbs);
        avatarView=findViewById(R.id.viewerAvatar);
        nameView=findViewById(R.id.viewerName);
        timeView=findViewById(R.id.viewerTime);
        countView=findViewById(R.id.viewerCount);
        captionView=findViewById(R.id.viewerCaption);
        zoomView=findViewById(R.id.viewerZoom);
        View closeBtn=findViewById(R.id.viewerClose);

        padBars(root,(View)closeBtn.getParent(),(View)captionView.getParent());
        ViewCompat.setOnApplyWindowInsetsListener(countView,(v,insets)->{
            v.setTranslationY(getBars(insets).top);
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(zoomView,(v,insets)->{
            v.setTranslationY(-getBars(insets).bottom);
            return insets;
        });

        closeBtn.setOnClickListener((View v)->finish());
        menuBtn.setOnClickListener((View v)->showMenu());
        replyBtn.setOnClickListener((View v)->finishWith(ACTION_REPLY));
        findViewById(R.id.viewerShare).setOnClickListener((View v)->withFile(this::share));
        findViewById(R.id.viewerDownload).setOnClickListener((View v)->{
            if(current!=-1)saver.save(photos.get(current).fileId);
        });
        captionView.setOnClickListener((View v)->setCaptionFull(!isCaptionFull));
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                select(position);
            }
        });

        Intent intent=getIntent();
        chatId=intent.getLongExtra(EXTRA_CHAT,-1);
        Bundle opened=savedInstanceState!=null&&savedInstanceState.containsKey(EXTRA_FILE)?savedInstanceState:intent.getExtras();
        HCPhoto photo=new HCPhoto(opened.getLong(EXTRA_MSG,-1),opened.getString(EXTRA_FILE));
        long spaceUid=intent.getLongExtra(EXTRA_SPACE,0);
        long commentId=intent.getLongExtra(EXTRA_COMMENT,-1);
        CompletableFuture.supplyAsync(()->hc.chatGroupChats.getChatPhotos(chatId,spaceUid,commentId)).whenComplete((list,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(error!=null)Log.e(TAG,"getChatPhotos",error);
            showPhotos(list,photo);
        }));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if(current==-1)return;
        outState.putLong(EXTRA_MSG,photos.get(current).msgId);
        outState.putString(EXTRA_FILE,photos.get(current).fileId);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0,android.R.anim.fade_out);
    }

    private static Insets getBars(WindowInsetsCompat insets) {
        return insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
    }

    /**
     * Отступы верхней и нижней панели просмотра от системных панелей: затемнение остаётся до края экрана
     *
     * @param root Корень экрана
     * @param top Верхняя панель
     * @param bottom Нижняя панель
     * @return void
     */
    protected static void padBars(View root,View top,View bottom) {
        int left=top.getPaddingLeft(),topPadding=top.getPaddingTop(),right=top.getPaddingRight();
        int bottomLeft=bottom.getPaddingLeft(),bottomPadding=bottom.getPaddingBottom(),bottomRight=bottom.getPaddingRight();
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            Insets bars=getBars(insets);
            top.setPadding(left+bars.left,topPadding+bars.top,right+bars.right,top.getPaddingBottom());
            bottom.setPadding(bottomLeft+bars.left,bottom.getPaddingTop(),bottomRight+bars.right,bottomPadding+bars.bottom);
            return insets;
        });
    }

    //list - null при ошибке. Фото может не быть в списке: пост над комментариями, ещё не отправленное сообщение
    private void showPhotos(List<HCPhoto> list,HCPhoto photo) {
        int position=-1;
        for(int i=0;list!=null&&i<list.size();i++) {
            if(list.get(i).msgId==photo.msgId&&list.get(i).fileId.equals(photo.fileId))position=i;
        }
        photos=position==-1?Collections.singletonList(photo):list;
        position=Math.max(position,0);
        boolean isMany=photos.size()>1;
        countView.setVisibility(isMany?View.VISIBLE:View.GONE);
        thumbs.setVisibility(isMany?View.VISIBLE:View.GONE);
        if(isMany)thumbs.setAdapter(new ThumbAdapter());
        pager.setAdapter(new PageAdapter());
        pager.setCurrentItem(position,false);
        select(position);
    }

    private void select(int position) {
        if(position==current||position>=photos.size())return;
        int old=current;
        current=position;
        message=null;
        if(old!=-1)resetPage(old);
        countView.setText(getString(R.string.iv_count,position+1,photos.size()));
        RecyclerView.Adapter<?> adapter=thumbs.getAdapter();
        if(adapter!=null) {
            if(old!=-1)adapter.notifyItemChanged(old);
            adapter.notifyItemChanged(position);
            //После layout: до него ширина ленты неизвестна
            thumbs.post(()->((LinearLayoutManager)thumbs.getLayoutManager()).scrollToPositionWithOffset(current,thumbs.getWidth()/2));
        }
        loadMessage(photos.get(position));
    }

    //Уходящая страница возвращается к обычному масштабу
    private void resetPage(int position) {
        RecyclerView.ViewHolder holder=((RecyclerView)pager.getChildAt(0)).findViewHolderForAdapterPosition(position);
        if(holder!=null)((PageHolder)holder).image.resetZoom();
    }

    private void loadMessage(HCPhoto photo) {
        //Без id (ещё не отправлено) нет ни автора в БД, ни действий с сообщением
        int visibility=photo.msgId>0?View.VISIBLE:View.INVISIBLE;
        menuBtn.setVisibility(visibility);
        replyBtn.setVisibility(visibility);
        if(photo.msgId<=0)return;
        CompletableFuture.supplyAsync(()->{
            HCMessage msg=hc.chatGroupChats.getMessageById(chatId,photo.msgId);
            return msg==null?null:hc.chatGroupChats.decryptMessages(chatId,Collections.singletonList(msg)).get(0);
        }).whenComplete((msg,error)->runOnUiThread(()->{
            if(error!=null)Log.e(TAG,"loadMessage",error);
            if(!HalChatFunctionsLib.isAliveContext(this)||photos.get(current)!=photo)return;
            showMessage(msg);
        }));
    }

    private void showMessage(HCMessage msg) {
        message=msg;
        String caption=msg==null||msg.decryptedMessage==null?"":msg.decryptedMessage.trim();
        setCaptionFull(false);
        captionView.setVisibility(caption.isEmpty()?View.GONE:View.VISIBLE);
        if(!caption.isEmpty())captionView.setText(HalChatFunctionsLib.replaceEmojis(getApplicationContext(),captionView,hc,caption),TextView.BufferType.SPANNABLE);
        timeView.setText(msg==null?"":MessageViewsSheet.formatViewTime(this,msg.time));
        nameView.setText("");
        avatarView.setImageDrawable(null);
        if(msg==null)return;
        hc.hnUsers.getUserByUserId(msg.fromId).thenAccept(user->runOnUiThread(()->{
            if(user==null||message!=msg||!HalChatFunctionsLib.isAliveContext(this))return;
            nameView.setText("~"+user.nickname);
            HalChatFunctionsLib.setImageFromHalDrive(this,hc.hd,user.icon,avatarView);
        }));
    }

    //Целиком длинная подпись прокручивается, а не уходит за экран
    private void setCaptionFull(boolean isFull) {
        isCaptionFull=isFull;
        captionView.setMaxLines(isFull?CAPTION_LINES_FULL:CAPTION_LINES);
        captionView.setEllipsize(isFull?null:TextUtils.TruncateAt.END);
        captionView.setMovementMethod(isFull?ScrollingMovementMethod.getInstance():null);
        captionView.scrollTo(0,0);
        //setMovementMethod(null) снимает и нажатие
        captionView.setClickable(true);
    }

    private void showMenu() {
        View view=LayoutInflater.from(this).inflate(R.layout.menu_image_viewer,null);
        PopupWindow popup=new PopupWindow(view,LinearLayout.LayoutParams.WRAP_CONTENT,LinearLayout.LayoutParams.WRAP_CONTENT,true);
        view.findViewById(R.id.viewerMenuGoto).setOnClickListener((View v)->{
            popup.dismiss();
            finishWith(ACTION_GOTO);
        });
        view.findViewById(R.id.viewerMenuCopy).setOnClickListener((View v)->{
            popup.dismiss();
            withFile(this::copy);
        });
        View delete=view.findViewById(R.id.viewerMenuDelete);
        delete.setVisibility(message!=null&&message.isFrom?View.VISIBLE:View.GONE);
        delete.setOnClickListener((View v)->{
            popup.dismiss();
            HCPhoto photo=photos.get(current);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.iv_delete_q)
                    .setMessage(R.string.iv_delete_text)
                    .setPositiveButton(R.string.delete_msg,(d,which)->finishWith(ACTION_DELETE,photo))
                    .setNegativeButton(R.string.hdw_no,null)
                    .show();
        });
        popup.showAsDropDown(menuBtn,0,0,Gravity.END);
    }

    private void finishWith(int action) {
        if(current!=-1)finishWith(action,photos.get(current));
    }

    private void finishWith(int action,HCPhoto photo) {
        setResult(RESULT_OK,new Intent().putExtra(EXTRA_ACTION,action).putExtra(EXTRA_MSG,photo.msgId));
        finish();
    }

    //Файл текущего фото, скачанный на устройство
    private void withFile(Consumer<HDFile> use) {
        if(current==-1)return;
        String id=photos.get(current).fileId;
        hc.hd.getFileById(id).whenComplete((file,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            HDFile hdFile=error==null?hc.hd.getHDFileById(id):null;
            if(hdFile==null) {
                Log.e(TAG,"Unable to load photo "+id,error);
                Toast.makeText(this,R.string.file_download_failed,Toast.LENGTH_SHORT).show();
                return;
            }
            use.accept(hdFile);
        }));
    }

    private void share(HDFile file) {
        Uri uri=HalDriveFileProvider.getUri(this,file);
        Intent intent=new Intent(Intent.ACTION_SEND);
        intent.setType(HalDrive.getMimeType(file));
        intent.putExtra(Intent.EXTRA_STREAM,uri);
        //ClipData - чтобы разрешение на чтение получил и список приложений (превью)
        intent.setClipData(ClipData.newUri(getContentResolver(),"HalChat",uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent,getString(R.string.iv_share)));
    }

    private void copy(HDFile file) {
        ClipData clip=ClipData.newUri(getContentResolver(),"HalChat",HalDriveFileProvider.getUri(this,file));
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        Toast.makeText(this,R.string.scan_copied,Toast.LENGTH_SHORT).show();
    }

    private void toggleControls() {
        controls.setVisibility(controls.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
    }

    private final ZoomableImageView.ZoomListener zoomListener=new ZoomableImageView.ZoomListener() {
        @Override
        public void onZoom(float zoom) {
            zoomView.setText(String.format(Locale.getDefault(),"%.1f×",zoom));
            //Под нижней панелью метку не видно
            zoomView.setVisibility(controls.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
            zoomView.removeCallbacks(hideZoom);
            zoomView.postDelayed(hideZoom,ZOOM_SHOW_MS);
        }

        @Override
        public boolean canPull() {
            return true;
        }

        @Override
        public void onPull(float dy) {
            float part=Math.min(1f,dy/Math.max(root.getHeight(),1));
            pager.setTranslationY(dy);
            controls.setAlpha(Math.max(0f,1f-part*4));
            root.getBackground().setAlpha((int)(255*(1f-part)));
        }

        @Override
        public void onPullEnd(float dy) {
            if(dy>PULL_CLOSE_DP*getResources().getDisplayMetrics().density) {
                finish();
                return;
            }
            pager.animate().translationY(0).setDuration(150).start();
            controls.animate().alpha(1f).setDuration(150).start();
            root.getBackground().setAlpha(255);
        }
    };

    private static class PageHolder extends RecyclerView.ViewHolder {
        final ZoomableImageView image;
        final View loading;
        String fileId;

        PageHolder(View view) {
            super(view);
            image=view.findViewById(R.id.viewerPageImage);
            loading=view.findViewById(R.id.viewerPageLoading);
        }
    }

    private class PageAdapter extends RecyclerView.Adapter<PageHolder> {
        @NonNull
        @Override
        public PageHolder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
            PageHolder holder=new PageHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_viewer_page,parent,false));
            holder.image.setOnClickListener((View v)->toggleControls());
            holder.image.setZoomListener(zoomListener);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull PageHolder holder,int position) {
            String id=photos.get(position).fileId;
            holder.fileId=id;
            Glide.with(ImageViewerActivity.this).clear(holder.image);
            holder.image.resetZoom();
            holder.loading.setVisibility(hc.hd.isDownloaded(id)?View.GONE:View.VISIBLE);
            hc.hd.getFileForView(id).whenComplete((file,error)->runOnUiThread(()->{
                if(!HalChatFunctionsLib.isAliveContext(ImageViewerActivity.this)||!id.equals(holder.fileId))return;
                holder.loading.setVisibility(View.GONE);
                if(error!=null)Log.e(TAG,"Unable to load photo "+id,error);
                Glide.with(ImageViewerActivity.this)
                        .load(file)
                        .thumbnail(Glide.with(ImageViewerActivity.this).load(file).override(THUMB_SIDE))
                        .downsample(DownsampleStrategy.CENTER_INSIDE)
                        .override(MAX_IMAGE_SIDE)
                        .error(R.drawable.image)
                        .into(holder.image);
            }));
        }

        @Override
        public int getItemCount() {
            return photos.size();
        }
    }

    private static class ThumbHolder extends RecyclerView.ViewHolder {
        ThumbHolder(View view) {
            super(view);
        }
    }

    private class ThumbAdapter extends RecyclerView.Adapter<ThumbHolder> {
        @NonNull
        @Override
        public ThumbHolder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
            return new ThumbHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_viewer_thumb,parent,false));
        }

        @Override
        public void onBindViewHolder(@NonNull ThumbHolder holder,int position) {
            ImageView view=(ImageView)holder.itemView;
            view.setSelected(position==current);
            view.setAlpha(position==current?1f:0.55f);
            view.setOnClickListener((View v)->{
                int clicked=holder.getAdapterPosition();
                if(clicked!=RecyclerView.NO_POSITION)pager.setCurrentItem(clicked,false);
            });
            //Только скачанные: лента не должна качать все фото чата
            String id=photos.get(position).fileId;
            Glide.with(ImageViewerActivity.this)
                    .load(hc.hd.isDownloaded(id)?hc.hd.getLocalFile(id):null)
                    .fallback(R.drawable.image)
                    .override(THUMB_SIDE)
                    .dontAnimate()
                    .into(view);
        }

        @Override
        public int getItemCount() {
            return photos.size();
        }
    }
}
