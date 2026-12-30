package halwarsing.net.halchatandroid.main;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.HCYear;
import halwarsing.net.halchatandroid.views.SaluteView;
import halwarsing.net.halchatandroid.views.YearArtView;

/* state - история 1, пока нет итогов
0 - загрузка
1 - ошибка, «Повторить»
2 - итоги загружены
*/

//Истории итогов года. Номера историй - как в YearArtView, истории без данных пропускаются
public class YearStoryAdapter extends RecyclerView.Adapter<YearStoryAdapter.StoryHolder> {
    private static final String TAG="HCAYEARSTORY";
    protected static final int STATE_LOADING=0;
    protected static final int STATE_ERROR=1;
    private static final int STATE_READY=2;
    private static final int STORY_ROLE=8;
    private static final int[] BACKGROUNDS={R.color.halYear1,R.color.halYear2,R.color.halYear3,R.color.halYear4,R.color.halYear5,
            R.color.halYear6,R.color.halYear7,R.color.halYear8,R.color.halYear9,R.color.halYear10};
    private static final Object PAYLOAD_INTRO=new Object();

    //Движение, мс
    private static final long IN_MS=600;
    private static final long IN_STEP_MS=250;
    private static final long COUNT_MS=1400;
    private static final long HINT_MS=1600;

    //Крупнее шрифт из настроек телефона не делаем: текст не поместится на экран
    private static final float MAX_FONT_SCALE=1.3f;
    private static final int MIN_NUMBER_SP=44;
    private static final int ICON_SIZE=400;

    private final YearActivity activity;
    private final HalChat hc;
    private final boolean isLand;
    private final List<Integer> stories=new ArrayList<>();
    private final Set<StoryHolder> attached=new HashSet<>();
    private int state=STATE_LOADING;
    private HCYear year=null;
    private int current=0;
    private Insets insets=Insets.NONE;

    public YearStoryAdapter(YearActivity activity,HalChat hc) {
        this.activity=activity;
        this.hc=hc;
        isLand=activity.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        stories.add(1);
    }

    /**
     * Загрузка или ошибка на истории 1. Вызывать из UI-потока
     *
     * @param state STATE_LOADING или STATE_ERROR
     * @return void
     */
    protected void setState(int state) {
        this.state=state;
        notifyItemChanged(0,PAYLOAD_INTRO);
    }

    /**
     * Показывает итоги: добавляет истории, для которых есть данные. Вызывать из UI-потока один раз
     *
     * @param year Итоги
     * @return void
     */
    protected void setYear(HCYear year) {
        this.year=year;
        if(year.messages>0)for(int i=2;i<=5;i++)stories.add(i);
        if(year.friend!=null)stories.add(6);
        if(year.chat!=null)stories.add(7);
        if(!year.titles.isEmpty())stories.add(STORY_ROLE);
        stories.add(9);
        stories.add(10);
        setState(STATE_READY);
        notifyItemRangeInserted(1,stories.size()-1);
    }

    /**
     * Делает историю текущей: у неё начинается анимация, у остальных всё возвращается в начало
     *
     * @param position Место в списке
     * @return void
     */
    protected void setCurrent(int position) {
        current=position;
        for(StoryHolder holder:attached)holder.setActive(holder.getAdapterPosition()==position);
    }

    protected void setInsets(Insets insets) {
        this.insets=insets;
        for(StoryHolder holder:attached)holder.applyInsets();
    }

    protected void setPaused(boolean isPaused) {
        for(StoryHolder holder:attached)holder.setPaused(isPaused);
    }

    protected int getBackground(int position) {
        return ContextCompat.getColor(activity,BACKGROUNDS[stories.get(position)-1]);
    }

    //Светлый фон: текст, полоски и значки системных панелей тёмные
    protected boolean isDarkText(int position) {
        return stories.get(position)==STORY_ROLE;
    }

    @Override
    public int getItemCount() {
        return stories.size();
    }

    @NonNull
    @Override
    public StoryHolder onCreateViewHolder(@NonNull ViewGroup parent,int viewType) {
        return new StoryHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_year_story,parent,false),parent.getWidth());
    }

    @Override
    public void onBindViewHolder(@NonNull StoryHolder holder,int position) {
        holder.bind(stories.get(position),getBackground(position));
    }

    @Override
    public void onBindViewHolder(@NonNull StoryHolder holder,int position,@NonNull List<Object> payloads) {
        if(payloads.isEmpty())onBindViewHolder(holder,position);
        else holder.updateIntro();
    }

    @Override
    public void onViewAttachedToWindow(@NonNull StoryHolder holder) {
        attached.add(holder);
        holder.applyInsets();
        holder.setActive(holder.getAdapterPosition()==current);
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull StoryHolder holder) {
        attached.remove(holder);
        holder.setActive(false);
    }

    public class StoryHolder extends RecyclerView.ViewHolder {
        private final YearArtView art;
        private final SaluteView salute;
        private final LinearLayout text;
        private final TextView label,title,number,subtitle,body,more;
        private final TextView totalMessages,totalReactions,totalChats;
        private final View totals,buttons;
        private final Button whiteBtn,mainBtn,againBtn;
        //Появляются по очереди
        private final View[] parts;
        private final float density;
        private final float titleSize,roleSize,numberSize,minNumberSize;
        private final int textWidth;

        private int story=0;
        private boolean isActive=false;
        //Числа, которые досчитываются при показе
        private final Map<TextView,Long> counts=new LinkedHashMap<>();
        private ValueAnimator counter;
        private ObjectAnimator hint;

        public StoryHolder(@NonNull View itemView,int width) {
            super(itemView);
            art=itemView.findViewById(R.id.storyArt);
            salute=itemView.findViewById(R.id.storySalute);
            text=itemView.findViewById(R.id.storyText);
            label=itemView.findViewById(R.id.storyLabel);
            title=itemView.findViewById(R.id.storyTitle);
            number=itemView.findViewById(R.id.storyNumber);
            subtitle=itemView.findViewById(R.id.storySubtitle);
            body=itemView.findViewById(R.id.storyBody);
            more=itemView.findViewById(R.id.storyMore);
            totals=itemView.findViewById(R.id.storyTotals);
            totalMessages=itemView.findViewById(R.id.storyTotalMessages);
            totalReactions=itemView.findViewById(R.id.storyTotalReactions);
            totalChats=itemView.findViewById(R.id.storyTotalChats);
            buttons=itemView.findViewById(R.id.storyButtons);
            whiteBtn=itemView.findViewById(R.id.storyWhiteBtn);
            mainBtn=itemView.findViewById(R.id.storyMainBtn);
            againBtn=itemView.findViewById(R.id.storyAgainBtn);
            parts=new View[]{label,title,number,subtitle,body,more,totals,buttons};

            Resources res=itemView.getResources();
            density=res.getDisplayMetrics().density;
            float fontLimit=Math.min(1,MAX_FONT_SCALE/res.getConfiguration().fontScale);
            if(fontLimit<1)limitFont(text,fontLimit);
            titleSize=title.getTextSize();
            numberSize=number.getTextSize();
            roleSize=res.getDimension(R.dimen.yearRoleText)*fontLimit;
            minNumberSize=TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,MIN_NUMBER_SP,res.getDisplayMetrics())*fontLimit;

            if(isLand) {
                FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)text.getLayoutParams();
                params.width=Math.round(width*0.48f);
                params.height=ViewGroup.LayoutParams.MATCH_PARENT;
                params.gravity=Gravity.END;
                text.setLayoutParams(params);
                text.setGravity(Gravity.CENTER_VERTICAL);
                textWidth=params.width-dp(24);
            } else textWidth=width-dp(48);
            text.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->art.setBounds(top,insets.top));

            whiteBtn.setOnClickListener((View v)->{
                if(story==1)activity.load();
                else activity.openFriend();
            });
            mainBtn.setOnClickListener((View v)->{
                if(story==STORY_ROLE)activity.share();
                else activity.openChats();
            });
            againBtn.setOnClickListener((View v)->activity.showFirst());
        }

        private int dp(int value) {
            return Math.round(value*density);
        }

        private void limitFont(ViewGroup group,float limit) {
            for(int i=0;i<group.getChildCount();i++) {
                View child=group.getChildAt(i);
                if(child instanceof ViewGroup)limitFont((ViewGroup)child,limit);
                else if(child instanceof TextView)((TextView)child).setTextSize(TypedValue.COMPLEX_UNIT_PX,((TextView)child).getTextSize()*limit);
            }
        }

        private void applyInsets() {
            if(isLand)text.setPadding(0,insets.top+dp(32),insets.right+dp(24),insets.bottom+dp(24));
            else text.setPadding(insets.left+dp(24),0,insets.right+dp(24),insets.bottom+dp(40));
            art.setBounds(text.getTop(),insets.top);
        }

        //Bind

        private void bind(int story,int background) {
            stop();
            this.story=story;
            itemView.setBackgroundColor(background);
            art.setStory(story,year,isLand);
            salute.setVisibility(story==10?View.VISIBLE:View.GONE);
            counts.clear();
            for(View v:parts)v.setVisibility(View.GONE);
            for(View v:new View[]{whiteBtn,mainBtn,againBtn})v.setVisibility(View.GONE);
            int color=ContextCompat.getColor(activity,story==STORY_ROLE?R.color.halYearDark:R.color.white);
            for(TextView v:new TextView[]{label,title,body,more})v.setTextColor(color);
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX,story==STORY_ROLE?roleSize:titleSize);

            if(story==1)bindIntro();
            else if(story==2)bindMessages();
            else if(story==3)bindDays();
            else if(story==4)bindTime();
            else if(story==5)bindMonths();
            else if(story==6)bindFriend();
            else if(story==7)bindChat();
            else if(story==STORY_ROLE)bindRole();
            else if(story==9)bindTotals();
            else bindEnd();
        }

        private void setText(TextView view,CharSequence value) {
            view.setText(value);
            view.setVisibility(View.VISIBLE);
        }

        private void showButton(Button button,int textId) {
            button.setText(textId);
            button.setVisibility(View.VISIBLE);
            buttons.setVisibility(View.VISIBLE);
        }

        //Экранный диктор сразу читает готовое число
        private void setCount(TextView view,long value) {
            String count=HalChatFunctionsLib.formatCount(value);
            counts.put(view,value);
            view.setContentDescription(count);
            setText(view,count);
        }

        private void fitNumber() {
            number.setTextSize(TypedValue.COMPLEX_UNIT_PX,numberSize);
            float width=number.getPaint().measureText(number.getText().toString());
            if(width>textWidth)number.setTextSize(TypedValue.COMPLEX_UNIT_PX,Math.max(minNumberSize,numberSize*textWidth/width));
        }

        private void bindIntro() {
            setText(title,activity.getString(R.string.year_intro));
            setText(body,activity.getString(state==STATE_LOADING?R.string.year_loading:state==STATE_ERROR?R.string.year_error
                    :year.messages>0?R.string.year_ready:R.string.year_empty));
            more.setVisibility(View.GONE);
            buttons.setVisibility(View.GONE);
            if(state==STATE_READY)setText(more,activity.getString(R.string.year_hint));
            else if(state==STATE_ERROR)showButton(whiteBtn,R.string.year_retry);
        }

        //Загрузка закончилась или началась снова, пока история 1 на экране: без повторного появления
        private void updateIntro() {
            if(story!=1)return;
            bindIntro();
            if(!isActive)return;
            showParts();
            startHint(0);
            activity.announce(getAdapterPosition(),getText());
        }

        private void bindMessages() {
            setText(title,activity.getString(R.string.year_wrote));
            setCount(number,year.messages);
            fitNumber();
            int perDay=Math.max(1,Math.round((float)year.messages/Math.max(1,year.days)));
            setText(body,activity.getResources().getQuantityString(R.plurals.year_per_day,year.messages,HalChatFunctionsLib.formatCount(perDay)));
        }

        private void bindDays() {
            setCount(number,year.days);
            fitNumber();
            setText(subtitle,activity.getResources().getQuantityString(R.plurals.year_days,year.days));
            if(year.bestDay==0)return;
            Calendar day=Calendar.getInstance();
            day.clear();
            day.set(HalNewYear.RESULTS_YEAR,Calendar.JANUARY,1);
            day.set(Calendar.DAY_OF_YEAR,year.bestDay);
            setText(body,activity.getString(R.string.year_best_day,new SimpleDateFormat("d MMMM",new Locale("ru")).format(day.getTime()),HalChatFunctionsLib.formatCount(year.bestDayCount)));
        }

        private void bindTime() {
            int hour=HCYear.getMaxIndex(year.hours);
            setText(title,activity.getString(R.string.year_time));
            setText(number,hour+":00");
            number.setContentDescription(null);
            fitNumber();
            setText(body,activity.getString(hour<5||hour==23?R.string.year_time_night:hour<12?R.string.year_time_morning:hour<18?R.string.year_time_day:R.string.year_time_evening));
        }

        private void bindMonths() {
            int month=HCYear.getMaxIndex(year.months);
            setText(title,activity.getString(R.string.year_month,activity.getResources().getStringArray(R.array.year_months)[month]));
            setText(body,activity.getString(R.string.year_month_text,HalChatFunctionsLib.formatCount(year.months[month])));
        }

        private void bindFriend() {
            setText(label,activity.getString(R.string.year_friend));
            setText(title,"~"+year.friend.name);
            setText(body,activity.getResources().getQuantityString(R.plurals.year_friend_text,year.friend.count,HalChatFunctionsLib.formatCount(year.friend.count)));
            showButton(whiteBtn,R.string.year_greet);
            loadIcon(year.friend.icon);
        }

        private void bindChat() {
            setText(label,activity.getString(R.string.year_chat));
            setText(title,year.chat.name);
            setText(body,activity.getString(R.string.year_chat_text,HalChatFunctionsLib.formatCount(year.chat.count),HalChatFunctionsLib.formatCount(year.chat.mine)));
            loadIcon(year.chat.icon);
        }

        private void bindRole() {
            setText(label,activity.getString(R.string.year_role));
            setText(title,year.titles.get(0));
            setText(body,year.titleText);
            List<String> others=new ArrayList<>();
            for(int i=1;i<year.titles.size();i++)others.add("«"+year.titles.get(i)+"»");
            if(!others.isEmpty())setText(more,activity.getString(R.string.year_role_more,String.join(activity.getString(R.string.year_role_and),others)));
            showButton(mainBtn,R.string.inv_share);
        }

        private void bindTotals() {
            setText(title,activity.getString(R.string.year_total));
            totals.setVisibility(View.VISIBLE);
            setCount(totalMessages,year.totalMessages);
            setCount(totalReactions,year.totalReactions);
            setCount(totalChats,year.totalChats);
        }

        private void bindEnd() {
            setText(title,activity.getString(R.string.ny_new_title,HalNewYear.RESULTS_YEAR+1));
            setText(body,activity.getString(R.string.ny_new_text));
            showButton(mainBtn,R.string.year_to_chats);
            showButton(againBtn,R.string.year_again);
        }

        private void loadIcon(String icon) {
            if(icon.isEmpty())return;
            int forStory=story;
            hc.hd.getFileForView(icon).thenAccept(file->activity.runOnUiThread(()->{
                if(file==null||story!=forStory||!HalChatFunctionsLib.isAliveContext(activity))return;
                Glide.with(activity).asBitmap().load(file).override(ICON_SIZE,ICON_SIZE).centerCrop().into(new CustomTarget<Bitmap>() {
                    @Override
                    public void onResourceReady(@NonNull Bitmap bitmap,@Nullable Transition<? super Bitmap> transition) {
                        if(story==forStory)art.setIcon(bitmap);
                    }

                    @Override
                    public void onLoadCleared(@Nullable Drawable placeholder) {
                        if(story==forStory)art.setIcon(null);
                    }
                });
            })).exceptionally(error->{
                Log.e(TAG,"loadIcon",error);
                return null;
            });
        }

        //Animation

        private void setActive(boolean isActive) {
            if(this.isActive==isActive)return;
            if(isActive)play();
            else stop();
        }

        private void play() {
            isActive=true;
            art.setActive(true);
            if(story==10)salute.start(true);
            activity.announce(getAdapterPosition(),getText());
            if(!ValueAnimator.areAnimatorsEnabled()) {
                showParts();
                return;
            }
            int shown=0;
            for(View v:parts) {
                if(v.getVisibility()!=View.VISIBLE)continue;
                //Титул - после того, как подпрыгнет подарок
                long delay=Math.max(story==STORY_ROLE?IN_STEP_MS:0,Math.min(shown++,2)*IN_STEP_MS);
                v.setAlpha(0);
                v.setTranslationY(dp(28));
                v.animate().alpha(1).translationY(0).setStartDelay(delay).setDuration(IN_MS).setInterpolator(new DecelerateInterpolator()).start();
            }
            startCount();
            startHint(IN_MS+2*IN_STEP_MS);
        }

        private void stop() {
            isActive=false;
            art.setActive(false);
            salute.stop();
            if(counter!=null)counter.cancel();
            stopHint();
            counter=null;
            float alpha=ValueAnimator.areAnimatorsEnabled()?0:1;
            for(View v:parts) {
                v.animate().cancel();
                v.setAlpha(alpha);
                v.setTranslationY(0);
            }
        }

        private void showParts() {
            for(View v:parts) {
                v.animate().cancel();
                v.setAlpha(1);
                v.setTranslationY(0);
            }
        }

        private void startCount() {
            if(counts.isEmpty())return;
            counter=ValueAnimator.ofFloat(0,1);
            counter.setDuration(COUNT_MS);
            //1,5 - как 1-(1-x)^3 на вебе
            counter.setInterpolator(new DecelerateInterpolator(1.5f));
            counter.addUpdateListener(animator->{
                double part=(float)animator.getAnimatedValue();
                for(Map.Entry<TextView,Long> count:counts.entrySet())count.getKey().setText(HalChatFunctionsLib.formatCount(Math.round(count.getValue()*part)));
            });
            counter.start();
        }

        //«↑ Листайте» покачивается
        private void startHint(long delay) {
            stopHint();
            if(story!=1||state!=STATE_READY||!ValueAnimator.areAnimatorsEnabled())return;
            hint=ObjectAnimator.ofFloat(more,View.TRANSLATION_Y,0,-dp(6),0);
            hint.setDuration(HINT_MS);
            hint.setStartDelay(delay);
            hint.setRepeatCount(ValueAnimator.INFINITE);
            hint.start();
        }

        private void stopHint() {
            if(hint!=null)hint.cancel();
            hint=null;
        }

        private void setPaused(boolean isPaused) {
            if(hint==null)return;
            if(isPaused)hint.pause();
            else hint.resume();
        }

        /**
         * Текст истории для экранного диктора
         *
         * @return Видимый текст без кнопок
         */
        private String getText() {
            StringBuilder out=new StringBuilder();
            for(View v:parts) {
                if(!(v instanceof TextView)||v.getVisibility()!=View.VISIBLE)continue;
                CharSequence value=v.getContentDescription()!=null?v.getContentDescription():((TextView)v).getText();
                out.append(value).append(' ');
            }
            return out.toString().trim();
        }
    }
}
