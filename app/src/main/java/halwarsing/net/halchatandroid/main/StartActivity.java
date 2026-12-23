package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import halwarsing.net.halchatandroid.R;

//Первый экран без входа: создать аккаунт или войти. «Назад» - выход из приложения
public class StartActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_start);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main),(v,insets)->{
            Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });

        findViewById(R.id.startCreate).setOnClickListener((View v)->startActivity(new Intent(this,RegActivity.class)));
        findViewById(R.id.startLogin).setOnClickListener((View v)->startActivity(new Intent(this,AuthActivity.class)));
        findViewById(R.id.startQr).setOnClickListener((View v)->startActivity(new Intent(this,QrLoginActivity.class)));
    }
}
