package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;

import halwarsing.net.halchatandroid.R;

//Вводная после первого входа: приветствие, уведомления (Android 13+), работа в фоне (без сервисов Google)
public class OnboardingActivity extends AppCompatActivity {
    //Шаг - его разметка. Набор сохраняется: после выданного разрешения он посчитался бы иначе
    private ArrayList<Integer> steps;
    private int index=0;
    private final ActivityResultLauncher<String> notifyLauncher=registerForActivityResult(new ActivityResultContracts.RequestPermission(),isGranted->next());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        if(savedInstanceState!=null) {
            steps=savedInstanceState.getIntegerArrayList("steps");
            index=savedInstanceState.getInt("index");
        }
        if(steps==null)steps=findSteps();
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                next();
            }
        });
        showStep();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putIntegerArrayList("steps",steps);
        outState.putInt("index",index);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(findViewById(R.id.permBatteryRow)!=null)HalPermissions.updateBackground(findViewById(android.R.id.content));
    }

    private ArrayList<Integer> findSteps() {
        ArrayList<Integer> list=new ArrayList<>();
        list.add(R.layout.onboarding_welcome);
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)list.add(R.layout.onboarding_notify);
        if(!HalPush.isAvailable(this)&&!(HalPermissions.isBatteryAllowed(this)&&HalPermissions.isAlarmAllowed(this)))list.add(R.layout.onboarding_background);
        return list;
    }

    private void next() {
        index++;
        if(index<steps.size()) {
            showStep();
            return;
        }
        if(isFinishing())return;
        HalTraining.setShown(this,HalTraining.KEY_WELCOME);
        startActivity(MainActivity.getChatListIntent(this));
        finish();
    }

    private void showStep() {
        int layout=steps.get(index);
        setContentView(layout);
        View root=((ViewGroup)findViewById(android.R.id.content)).getChildAt(0);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        //Разметка меняется в том же окне: отступы ей надо запросить заново
        ViewCompat.requestApplyInsets(root);

        if(layout==R.layout.onboarding_welcome)bindWelcome();
        else if(layout==R.layout.onboarding_notify)bindNotify();
        else bindBackground();
    }

    private void bindWelcome() {
        HalChat hc=((HalChatApp)getApplicationContext()).getHalChat();
        ((TextView)findViewById(R.id.obHelloTitle)).setText(getString(R.string.ob_hello,"~"+hc.nickname));
        ViewGroup dots=findViewById(R.id.obDots);
        for(int i=0;i<dots.getChildCount();i++) {
            dots.getChildAt(i).setSelected(i==0);
            dots.getChildAt(i).setVisibility(i<steps.size()?View.VISIBLE:View.GONE);
        }
        findViewById(R.id.obStart).setOnClickListener((View v)->next());
    }

    @SuppressLint("InlinedApi")
    private void bindNotify() {
        findViewById(R.id.obNotifyOn).setOnClickListener((View v)->{
            //Второе нажатие дало бы второй ответ и лишний переход
            v.setEnabled(false);
            HalPermissions.setAsked(this,Manifest.permission.POST_NOTIFICATIONS);
            notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        });
        findViewById(R.id.obNotifyLater).setOnClickListener((View v)->next());
    }

    private void bindBackground() {
        HalPermissions.bindBackground(this,findViewById(android.R.id.content));
        findViewById(R.id.obBgDone).setOnClickListener((View v)->next());
        findViewById(R.id.obBgLater).setOnClickListener((View v)->next());
    }
}
