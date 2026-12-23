package halwarsing.net.halchatandroid.main;

import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.util.Locale;

import halwarsing.net.halchatandroid.R;

//Просмотр видео из чата: своя панель (кнопка, время, перемотка) вместо MediaController
public class VideoPlayerActivity extends AppCompatActivity {
    private static final String TAG="HCAVIDEO";
    public static final String EXTRA_PATH="path";
    //ID файла HalDrive для «Скачать» и имя для шапки
    public static final String EXTRA_ID="id";
    public static final String EXTRA_NAME="name";
    private static final int SKIP_MS=10_000;
    private static final String KEY_POSITION="position";
    private static final String KEY_PLAYING="playing";
    private static final long UPDATE_MS=250;
    private static final long HIDE_CONTROLS_MS=3000;

    private VideoView videoView;
    private SeekBar seekBar;
    private TextView timeText,durationText;
    private ImageButton playPauseBtn,bigBtn;
    private View root,controls;
    private boolean isFull=false;
    private final FileSaver saver=new FileSaver(this);
    private final Handler handler=new Handler(Looper.getMainLooper());
    private int position=0;
    private boolean isPlaying=true;
    private boolean isSeeking=false;
    private MediaPlayer mediaPlayer; // из onPrepared, VideoView пересоздаёт его после сворачивания
    private static final long SEEK_TIMEOUT_MS=2000;

    // Если onSeekComplete не пришёл, не держим полосу вечно
    private final Runnable seekFinished=()->isSeeking=false;

    private final Runnable updateProgress=new Runnable() {
        @Override
        public void run() {
            if(!isSeeking&&videoView.getDuration()>0) {
                int pos=videoView.getCurrentPosition();
                seekBar.setProgress(pos);
                timeText.setText(formatTime(pos));
            }
            handler.postDelayed(this,UPDATE_MS);
        }
    };

    private final Runnable hideControls=()->{
        if(videoView.isPlaying()&&!isSeeking)setControlsVisible(false);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this,SystemBarStyle.dark(Color.TRANSPARENT),SystemBarStyle.dark(Color.TRANSPARENT));
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        setContentView(R.layout.activity_video_player);
        if(savedInstanceState!=null) {
            position=savedInstanceState.getInt(KEY_POSITION,0);
            isPlaying=savedInstanceState.getBoolean(KEY_PLAYING,true);
        }

        String path=getIntent().getStringExtra(EXTRA_PATH);
        if(path==null){finish();return;}

        videoView=findViewById(R.id.videoView);
        seekBar=findViewById(R.id.videoSeek);
        timeText=findViewById(R.id.videoTime);
        durationText=findViewById(R.id.videoDuration);
        playPauseBtn=findViewById(R.id.videoPlayPause);
        controls=findViewById(R.id.videoControls);
        bigBtn=findViewById(R.id.videoBig);
        root=findViewById(R.id.videoRoot);
        View closeBtn=findViewById(R.id.videoClose);
        ImageViewerActivity.padBars(root,(View)closeBtn.getParent(),(View)seekBar.getParent());

        ((TextView)findViewById(R.id.videoTitle)).setText(getIntent().getStringExtra(EXTRA_NAME));
        String id=getIntent().getStringExtra(EXTRA_ID);
        View downloadBtn=findViewById(R.id.videoDownload);
        downloadBtn.setVisibility(id==null?View.GONE:View.VISIBLE);
        downloadBtn.setOnClickListener((View v)->saver.save(id));

        // После сворачивания VideoView готовит видео заново: продолжаем с сохранённой позиции
        videoView.setOnPreparedListener(mp->{
            mediaPlayer=mp;
            mp.setOnSeekCompleteListener(player->{
                handler.removeCallbacks(seekFinished);
                isSeeking=false;
            });
            int duration=videoView.getDuration();
            seekBar.setMax(Math.max(duration,0));
            durationText.setText(formatTime(duration));
            if(position>0)seekToExact(position);
            seekBar.setProgress(position);
            timeText.setText(formatTime(position));
            if(isPlaying)videoView.start();
            updatePlayPause();
            scheduleHideControls();
        });
        videoView.setOnCompletionListener(mp->{
            isPlaying=false;
            position=0;
            updatePlayPause();
            setControlsVisible(true);
        });
        videoView.setOnErrorListener((mp,what,extra)->{
            Log.e(TAG,"Video error "+what+";"+extra);
            Toast.makeText(this,R.string.video_play_failed,Toast.LENGTH_SHORT).show();
            finish();
            return true;
        });
        videoView.setVideoPath(path);

        playPauseBtn.setOnClickListener((View v)->togglePlay());
        bigBtn.setOnClickListener((View v)->togglePlay());
        findViewById(R.id.videoBack10).setOnClickListener((View v)->skip(-SKIP_MS));
        findViewById(R.id.videoFwd10).setOnClickListener((View v)->skip(SKIP_MS));
        findViewById(R.id.videoFull).setOnClickListener((View v)->toggleFull());

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar,int progress,boolean fromUser) {
                if(fromUser)timeText.setText(formatTime(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                isSeeking=true;
                handler.removeCallbacks(seekFinished);
                handler.removeCallbacks(hideControls);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                // isSeeking снимется в onSeekComplete, до этого полоса стоит там, куда нажали
                seekToExact(bar.getProgress());
                scheduleHideControls();
            }
        });

        //Касание - панели, двойное слева и справа - назад и вперёд
        GestureDetector taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                return root.performClick();
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                skip(e.getX()<root.getWidth()/2f?-SKIP_MS:SKIP_MS);
                return true;
            }
        });
        root.setOnClickListener((View v)->toggleControls());
        root.setOnTouchListener((v,e)->{
            taps.onTouchEvent(e);
            return true;
        });
        closeBtn.setOnClickListener((View v)->finish());
    }

    private void togglePlay() {
        isPlaying=!videoView.isPlaying();
        if(isPlaying)videoView.start(); else videoView.pause();
        updatePlayPause();
        scheduleHideControls();
    }

    private void skip(int ms) {
        int duration=videoView.getDuration();
        if(duration<=0)return;
        //От полосы, а не от плеера: при нескольких нажатиях подряд он ещё на старом месте
        seekToExact(Math.max(0,Math.min(seekBar.getProgress()+ms,duration)));
        scheduleHideControls();
    }

    //Без системных панелей, широкое видео ещё и поворачивается
    private void toggleFull() {
        isFull=!isFull;
        WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(getWindow(),root);
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if(isFull)bars.hide(WindowInsetsCompat.Type.systemBars()); else bars.show(WindowInsetsCompat.Type.systemBars());
        boolean isWide=videoView.getWidth()>videoView.getHeight();
        setRequestedOrientation(isFull&&isWide?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        scheduleHideControls();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(videoView==null)return;
        handler.removeCallbacks(updateProgress);
        handler.post(updateProgress);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if(videoView==null)return;
        handler.removeCallbacks(updateProgress);
        handler.removeCallbacks(hideControls);
        if(videoView.getCurrentPosition()>0)position=videoView.getCurrentPosition();
        videoView.pause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_POSITION,position);
        outState.putBoolean(KEY_PLAYING,isPlaying);
    }

    /**
     * Перемотка точно в указанное время. VideoView.seekTo прыгает к ключевому кадру перед ним (на несколько секунд раньше)
     *
     * @param ms Время в миллисекундах
     * @return void
     */
    private void seekToExact(int ms) {
        isSeeking=true;
        handler.removeCallbacks(seekFinished);
        handler.postDelayed(seekFinished,SEEK_TIMEOUT_MS);
        seekBar.setProgress(ms);
        timeText.setText(formatTime(ms));
        try {
            if(mediaPlayer!=null) {
                mediaPlayer.seekTo(ms,MediaPlayer.SEEK_CLOSEST);
                return;
            }
        } catch(IllegalStateException e) {
            Log.w(TAG,"seekTo",e);
        }
        videoView.seekTo(ms);
    }

    private void updatePlayPause() {
        int icon=isPlaying?R.drawable.ic_file_pause:R.drawable.ic_file_play;
        playPauseBtn.setImageResource(icon);
        bigBtn.setImageResource(icon);
    }

    private void toggleControls() {
        setControlsVisible(controls.getVisibility()!=View.VISIBLE);
        scheduleHideControls();
    }

    private void setControlsVisible(boolean visible) {
        controls.setVisibility(visible?View.VISIBLE:View.GONE);
    }

    private void scheduleHideControls() {
        handler.removeCallbacks(hideControls);
        handler.postDelayed(hideControls,HIDE_CONTROLS_MS);
    }

    /**
     * Время для панели плеера
     *
     * @param ms Миллисекунды
     * @return m:ss или h:mm:ss
     */
    private static String formatTime(int ms) {
        int s=Math.max(ms,0)/1000;
        if(s>=3600)return String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60);
        return String.format(Locale.ROOT,"%d:%02d",s/60,s%60);
    }
}
