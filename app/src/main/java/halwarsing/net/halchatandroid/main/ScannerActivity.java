package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.Size;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.TorchState;
import androidx.camera.view.CameraController;
import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.zxing.PlanarYUVLuminanceSource;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.views.ScanMaskView;

//Сканер QR: вход на компьютере, приглашения, личные ссылки. Чужие ссылки и текст только показывает.
//В режиме входа (EXTRA_LOGIN) принимает только QR «Вход в приложение» и отдаёт его токен в EXTRA_TOKEN
public class ScannerActivity extends AppCompatActivity {
    private static final String TAG="HCASCAN";
    public static final String EXTRA_LOGIN="isLogin";
    public static final String EXTRA_TOKEN="token";
    //HalNet, api/QRLogin.php: hnqr1 - вход на компьютере, hnapp1 - вход в приложении
    private static final Pattern PC_CODE=Pattern.compile("hnqr1:([a-f0-9]{64})");
    private static final Pattern APP_CODE=Pattern.compile("hnapp1:([a-f0-9]{64})");
    //Сколько видна подсказка «Не тот QR», мс
    private static final int CTX_MS=4000;
    //Кадр для распознавания: на 640x480 мелкие коды с паролем чата не читаются
    private static final Size FRAME_SIZE=new Size(720,1280);
    private static final int MAX_IMAGE=1600;
    private static final int LINE_MS=2000;
    //dp: ход линии вверх и вниз от середины рамки
    private static final int LINE_WAY=106;
    //Код, который всё ещё перед камерой после закрытия панели, снова не открываем, пока он не пропадёт на это время, мс
    private static final long SAME_CODE_MS=1500;

    private HalChat hc;
    private final ExecutorService scanExecutor=Executors.newSingleThreadExecutor();
    private LifecycleCameraController camera;
    //true - открыт результат, кадры не разбираются
    private volatile boolean isPaused=false;
    private String lastText;
    private long lastTime;
    private boolean isLoginMode;
    //Токен QR компьютера, который ждёт нашего ответа, null - отвечать не на что
    private String pcToken;
    private final Runnable hideCtx=()->findViewById(R.id.scanCtx).setVisibility(View.GONE);

    //Views
    private ImageView frame;
    private View line;
    private TextView hint;
    private ImageButton torch;
    private ObjectAnimator lineAnimator;

    private final HalPermissions permissions=new HalPermissions(this);
    private final ActivityResultLauncher<PickVisualMediaRequest> galleryLauncher=registerForActivityResult(new ActivityResultContracts.PickVisualMedia(),uri->{
        if(uri!=null)scanImage(uri);
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //Камера тёмная в обеих темах, поэтому иконки системных панелей всегда светлые
        EdgeToEdge.enable(this,SystemBarStyle.dark(Color.TRANSPARENT),SystemBarStyle.dark(Color.TRANSPARENT));
        setContentView(R.layout.activity_scanner);
        hc=((HalChatApp)getApplicationContext()).getHalChat();
        isLoginMode=getIntent().getBooleanExtra(EXTRA_LOGIN,false);
        if(!hc.isLogIn&&!isLoginMode) {
            finish();
            return;
        }

        frame=findViewById(R.id.scanFrame);
        line=findViewById(R.id.scanLine);
        hint=findViewById(R.id.scanHint);
        torch=findViewById(R.id.scanTorch);
        ((ScanMaskView)findViewById(R.id.scanMask)).setFrame(frame);
        setInsets();
        hint.setText(getHint());
        if(isLoginMode) {
            ((TextView)findViewById(R.id.scanTitle)).setText(R.string.qrb_title);
            ((ImageButton)findViewById(R.id.scanClose)).setImageResource(R.drawable.ic_back);
            findViewById(R.id.scanMyQr).setVisibility(View.GONE);
            findViewById(R.id.scanGallery).setVisibility(View.GONE);
        }

        findViewById(R.id.scanClose).setOnClickListener((View v)->finish());
        findViewById(R.id.scanMyQr).setOnClickListener((View v)->{
            QrCardActivity.showMine(this);
            finish();
        });
        findViewById(R.id.scanGallery).setOnClickListener((View v)->galleryLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        torch.setOnClickListener((View v)->{
            if(camera!=null)camera.enableTorch(!v.isSelected());
        });
        if(savedInstanceState==null&&hasCamera()&&!isCameraAllowed()) {
            permissions.ask(Manifest.permission.CAMERA,getString(R.string.perm_cam_scan_text),this::updateCamera);
        }
    }

    private void setInsets() {
        View bar=findViewById(R.id.scanBar),low=findViewById(R.id.scanLow);
        int barPadding=bar.getPaddingLeft(),barHeight=bar.getMinimumHeight();
        ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)low.getLayoutParams();
        int margin=lp.bottomMargin;
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            bar.setPadding(barPadding+bars.left,bars.top,barPadding+bars.right,0);
            bar.setMinimumHeight(barHeight+bars.top);
            lp.bottomMargin=margin+bars.bottom;
            low.setLayoutParams(lp);
            return insets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        //Разрешение могли дать в настройках
        if(frame!=null)updateCamera();
    }

    @Override
    protected void onStop() {
        if(lineAnimator!=null)lineAnimator.cancel();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        scanExecutor.shutdown();
        super.onDestroy();
    }

    //Camera

    private boolean hasCamera() {
        return getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
    }

    private boolean isCameraAllowed() {
        return ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Камера или карточка «Нет доступа к камере» / «Нет камеры»
     *
     * @return void
     */
    private void updateCamera() {
        boolean isReady=hasCamera()&&isCameraAllowed();
        int visibility=isReady?View.VISIBLE:View.GONE;
        for(View v:new View[]{findViewById(R.id.scanMask),frame,line,hint})v.setVisibility(visibility);
        findViewById(R.id.scanPerm).setVisibility(isReady?View.GONE:View.VISIBLE);
        torch.setVisibility(isReady&&getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)?View.VISIBLE:View.GONE);
        if(isReady) {
            if(camera==null)startCamera();
            startLine();
            return;
        }

        Button btn=findViewById(R.id.scanPermBtn);
        if(!hasCamera()) {
            ((TextView)findViewById(R.id.scanPermTitle)).setText(R.string.scan_no_camera);
            findViewById(R.id.scanPermText).setVisibility(View.GONE);
            btn.setVisibility(View.GONE);
            return;
        }
        boolean canRequest=HalPermissions.canRequest(this,Manifest.permission.CAMERA);
        btn.setText(canRequest?R.string.perm_allow:R.string.perm_settings);
        btn.setOnClickListener((View v)->{
            if(canRequest)permissions.request(Manifest.permission.CAMERA,this::updateCamera,null);
            else HalPermissions.openSettings(this,HalPermissions.getAppSettings(this));
        });
    }

    private void startCamera() {
        PreviewView preview=new PreviewView(this);
        ((FrameLayout)findViewById(R.id.scanPreview)).addView(preview);
        camera=new LifecycleCameraController(this);
        //FEATURE_CAMERA - задняя камера, без неё остаётся передняя
        if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA))camera.setCameraSelector(CameraSelector.DEFAULT_FRONT_CAMERA);
        camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS);
        camera.setImageAnalysisTargetSize(new CameraController.OutputSize(FRAME_SIZE));
        camera.setImageAnalysisAnalyzer(scanExecutor,this::scanFrame);
        camera.getTorchState().observe(this,state->{
            boolean isOn=state!=null&&state==TorchState.ON;
            torch.setSelected(isOn);
            torch.setImageTintList(isOn?ColorStateList.valueOf(ContextCompat.getColor(this,R.color.halCallOnIcon)):null);
        });
        camera.bindToLifecycle(this);
        preview.setController(camera);
    }

    private void startLine() {
        //Анимации выключены - линия стоит посередине рамки
        if(!ValueAnimator.areAnimatorsEnabled())return;
        if(lineAnimator==null) {
            float way=LINE_WAY*getResources().getDisplayMetrics().density;
            lineAnimator=ObjectAnimator.ofFloat(line,View.TRANSLATION_Y,-way,way).setDuration(LINE_MS);
            lineAnimator.setRepeatCount(ValueAnimator.INFINITE);
        }
        if(!lineAnimator.isStarted())lineAnimator.start();
    }

    //Scan

    //Поток scanExecutor
    private void scanFrame(ImageProxy image) {
        String text=null;
        try {
            if(!isPaused) {
                //Для QR хватает яркости (плоскость Y), поворот кадра не важен
                ImageProxy.PlaneProxy plane=image.getPlanes()[0];
                ByteBuffer buffer=plane.getBuffer();
                byte[] data=new byte[buffer.remaining()];
                buffer.get(data);
                text=HalQr.decode(new PlanarYUVLuminanceSource(data,plane.getRowStride(),image.getHeight(),0,0,image.getWidth(),image.getHeight(),false));
            }
        } finally {
            image.close();
        }
        if(text==null)return;
        String found=text;
        runOnUiThread(()->{
            if(isPaused||!HalChatFunctionsLib.isAliveContext(this))return;
            long now=SystemClock.elapsedRealtime();
            boolean isSame=found.equals(lastText)&&now-lastTime<SAME_CODE_MS;
            lastText=found;
            lastTime=now;
            if(!isSame)onFound(found);
        });
    }

    private void scanImage(Uri uri) {
        pause();
        CompletableFuture.supplyAsync(()->{
            try {
                Bitmap bitmap=Glide.with(getApplicationContext()).asBitmap().load(uri).centerInside().disallowHardwareConfig().submit(MAX_IMAGE,MAX_IMAGE).get();
                return HalQr.decode(bitmap);
            } catch(Exception e) {
                Log.e(TAG,"scanImage",e);
                return null;
            }
        }).thenAccept(text->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(text!=null) {
                //Снимок кода входа мог прислать мошенник: такой код принимаем только с камеры
                if(PC_CODE.matcher(text.trim()).matches())showCtx(R.string.scan_ctx_camera_title,R.string.scan_ctx_camera_text);
                else onFound(text);
                return;
            }
            Toast.makeText(this,R.string.scan_no_qr_in_image,Toast.LENGTH_SHORT).show();
            resume();
        }));
    }

    private void pause() {
        isPaused=true;
    }

    //Панель закрыли: сканируем дальше
    private void resume() {
        frame.setImageTintList(null);
        hint.setText(getHint());
        lastTime=SystemClock.elapsedRealtime();
        isPaused=false;
    }

    private int getHint() {
        return isLoginMode?R.string.scan_login_hint:R.string.scan_hint;
    }

    //«Не тот QR»: подсказка над кнопками, сканирование продолжается
    private void showCtx(int title,int text) {
        View ctx=findViewById(R.id.scanCtx);
        ((TextView)findViewById(R.id.scanCtxTitle)).setText(title);
        ((TextView)findViewById(R.id.scanCtxText)).setText(text);
        ctx.setVisibility(View.VISIBLE);
        ctx.removeCallbacks(hideCtx);
        ctx.postDelayed(hideCtx,CTX_MS);
        resume();
    }

    /**
     * Код распознан: своё открываем сразу, вход на компьютере и чужие ссылки - только после нажатия
     *
     * @param text Текст кода. Может содержать пароль чата, в лог не писать
     * @return void
     */
    private void onFound(String text) {
        String t=text.trim();
        Matcher pcCode=PC_CODE.matcher(t),appCode=APP_CODE.matcher(t);
        boolean isPcCode=pcCode.matches(),isAppCode=appCode.matches();
        if(isLoginMode!=isAppCode) {
            if(isAppCode)showCtx(R.string.scan_ctx_app_title,R.string.scan_ctx_app_text);
            else if(isPcCode)showCtx(R.string.scan_ctx_pc_title,R.string.scan_ctx_pc_text);
            else showCtx(R.string.scan_ctx_other_title,R.string.scan_ctx_other_text);
            return;
        }
        findViewById(R.id.scanCtx).setVisibility(View.GONE);
        pause();
        frame.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this,R.color.halOnline)));
        hint.setText(R.string.scan_found);
        frame.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

        if(isAppCode) {
            setResult(RESULT_OK,new Intent().putExtra(EXTRA_TOKEN,appCode.group(1)));
            finish();
            return;
        }
        if(isPcCode) {
            showPcSheet(pcCode.group(1));
            return;
        }
        Uri link=HalLinks.parseHal(t);
        if(link!=null) {
            if(HalLinks.isShort(link))openShortLink(link);
            else openLink(link);
            return;
        }
        String host=getWebHost(t);
        if(host!=null)showLinkSheet(t,host);
        else showTextSheet(text);
    }

    //Приглашения и личные ссылки открывает список чатов, как из браузера
    private void openLink(Uri link) {
        startActivity(MainActivity.getChatListIntent(this).setAction(Intent.ACTION_VIEW).setData(link));
        finish();
    }

    private void openShortLink(Uri link) {
        hc.hcapi.resolveShortLink(link).whenComplete((target,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            if(target!=null) {
                openLink(target);
                return;
            }
            Toast.makeText(this,error==null?R.string.join_not_found:R.string.call_failed_network,Toast.LENGTH_SHORT).show();
            resume();
        }));
    }

    /**
     * Домен обычной ссылки. С пробелами и «\» это не ссылка: браузер мог бы понять такой адрес иначе, чем мы показали
     *
     * @param text Текст кода
     * @return Домен или null, если это не http(s)
     */
    private static String getWebHost(String text) {
        Uri uri=Uri.parse(text);
        if(!"https".equalsIgnoreCase(uri.getScheme())&&!"http".equalsIgnoreCase(uri.getScheme()))return null;
        String host=uri.getHost();
        return host==null||host.isEmpty()||text.matches("(?s).*[\\s\\\\].*")?null:host;
    }

    //Results

    private BottomSheetDialog createSheet(int layout) {
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        sheet.setContentView(layout);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.setOnDismissListener(d->resume());
        return sheet;
    }

    private void showLinkSheet(String url,String host) {
        BottomSheetDialog sheet=createSheet(R.layout.sheet_scan_link);
        SpannableString shown=new SpannableString(url);
        int start=url.indexOf("://")+3,end=start;
        while(end<url.length()&&"/?#".indexOf(url.charAt(end))==-1)end++;
        int at=url.substring(0,end).lastIndexOf(host);
        if(at>=start) {
            shown.setSpan(new StyleSpan(Typeface.BOLD),at,at+host.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            shown.setSpan(new ForegroundColorSpan(ContextCompat.getColor(this,R.color.halText)),at,at+host.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        ((TextView)sheet.findViewById(R.id.scanLinkUrl)).setText(shown);
        sheet.findViewById(R.id.scanLinkOpen).setOnClickListener((View v)->{
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
            } catch(ActivityNotFoundException e) {
                Log.e(TAG,"No browser",e);
            }
        });
        sheet.findViewById(R.id.scanLinkCopy).setOnClickListener((View v)->copy(url,R.string.inv_copied));
        sheet.findViewById(R.id.scanLinkAgain).setOnClickListener((View v)->sheet.dismiss());
        sheet.show();
    }

    private void showTextSheet(String text) {
        BottomSheetDialog sheet=createSheet(R.layout.sheet_scan_text);
        ((TextView)sheet.findViewById(R.id.scanText)).setText(text);
        sheet.findViewById(R.id.scanTextCopy).setOnClickListener((View v)->copy(text,R.string.scan_copied));
        sheet.findViewById(R.id.scanTextAgain).setOnClickListener((View v)->sheet.dismiss());
        sheet.show();
    }

    private void copy(String text,int toast) {
        HalChatFunctionsLib.setClipboard(this,"HalChat",text);
        Toast.makeText(this,toast,Toast.LENGTH_SHORT).show();
    }

    /**
     * «Войти на компьютере?». qrAuthInfo закрепляет QR за этим телефоном, поэтому закрытая без ответа панель - отказ
     *
     * @param token Токен из QR
     * @return void
     */
    private void showPcSheet(String token) {
        BottomSheetDialog sheet=createSheet(R.layout.sheet_scan_pc);
        if(sheet.getWindow()!=null)sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        pcToken=token;
        sheet.setOnDismissListener(d->{
            if(pcToken!=null)pcRequest("qrAuthConfirm",pcToken,0,null);
            pcToken=null;
            resume();
        });
        Button confirm=sheet.findViewById(R.id.pcConfirm);
        EditText input=sheet.findViewById(R.id.pcCode);
        confirm.setEnabled(false);
        input.setEnabled(false);
        HalLogin.onText(input,()->confirm.setEnabled(input.length()==2));
        confirm.setOnClickListener((View v)->confirmPc(sheet,token,input.getText().toString()));
        sheet.findViewById(R.id.pcCancel).setOnClickListener((View v)->sheet.dismiss());
        sheet.findViewById(R.id.pcClose).setOnClickListener((View v)->{
            sheet.dismiss();
            finish();
        });
        sheet.findViewById(R.id.pcDevices).setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,DevicesActivity.class));
            finish();
        });
        sheet.show();
        pcRequest("qrAuthInfo",token,0,null).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this)||!sheet.isShowing())return;
            int errorCode=res==null?-1:res.optInt("errorCode",-1);
            if(errorCode!=0) {
                Log.e(TAG,"qrAuthInfo: "+errorCode,error);
                showPcError(sheet,res==null||errorCode>=400?getString(R.string.call_failed_network):res.optString("error"));
                return;
            }
            ((TextView)sheet.findViewById(R.id.pcText)).setText(getString(R.string.scan_pc_device,res.optString("device"),res.optString("ip")));
            input.setEnabled(true);
            input.requestFocus();
        }));
    }

    /**
     * Подтверждает вход на компьютере. Пока ждём ответа, панель не закрыть
     *
     * @param sheet Панель sheet_scan_pc
     * @param token Токен из QR
     * @param code Две цифры с экрана компьютера
     * @return void
     */
    private void confirmPc(BottomSheetDialog sheet,String token,String code) {
        View confirm=sheet.findViewById(R.id.pcConfirm),cancel=sheet.findViewById(R.id.pcCancel),input=sheet.findViewById(R.id.pcCode);
        for(View v:new View[]{confirm,cancel,input})v.setEnabled(false);
        sheet.setCancelable(false);
        pcRequest("qrAuthConfirm",token,1,code).whenComplete((res,error)->runOnUiThread(()->{
            if(!HalChatFunctionsLib.isAliveContext(this))return;
            for(View v:new View[]{confirm,cancel,input})v.setEnabled(true);
            sheet.setCancelable(true);
            int errorCode=res==null?-1:res.optInt("errorCode",-1);
            if(errorCode==0) {
                pcToken=null;
                sheet.findViewById(R.id.pcAsk).setVisibility(View.GONE);
                sheet.findViewById(R.id.pcDone).setVisibility(View.VISIBLE);
                return;
            }
            Log.e(TAG,"qrAuthConfirm: "+errorCode,error);
            //Нет сети: QR ещё может быть верным, оставляем «Подтвердить вход»
            if(res==null||errorCode>=400)Toast.makeText(this,R.string.call_failed_network,Toast.LENGTH_SHORT).show();
            else showPcError(sheet,res.optString("error"));
        }));
    }

    //После ошибки этот QR уже не подтвердить, даже если не совпали цифры: нужен новый
    private void showPcError(BottomSheetDialog sheet,String text) {
        pcToken=null;
        ((TextView)sheet.findViewById(R.id.pcTitle)).setText(R.string.scan_pc_error_title);
        ((TextView)sheet.findViewById(R.id.pcText)).setText(text.isEmpty()?getString(R.string.scan_pc_expired):text);
        for(int id:new int[]{R.id.pcWarn,R.id.pcCode,R.id.pcCancel})sheet.findViewById(id).setVisibility(View.GONE);
        Button confirm=sheet.findViewById(R.id.pcConfirm);
        confirm.setEnabled(true);
        confirm.setText(R.string.scan_again);
        confirm.setOnClickListener((View v)->sheet.dismiss());
    }

    /**
     * Запрос входа на компьютере
     *
     * @param req qrAuthInfo или qrAuthConfirm
     * @param token Токен из QR
     * @param accept 1 - подтвердить, 0 - отклонить, для qrAuthInfo не важно
     * @param code Две цифры с экрана компьютера или null
     * @return Future с ответом сервера
     */
    private CompletableFuture<JSONObject> pcRequest(String req,String token,int accept,String code) {
        JSONObject params=new JSONObject();
        try {
            params.put("token",token);
            params.put("accept",accept);
            if(code!=null)params.put("code",code);
        } catch(JSONException e) {
            Log.e(TAG,req,e);
        }
        return hc.hnapi.apiReq(req,params);
    }
}
