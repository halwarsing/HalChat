package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.widget.EditText;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.type.HNUser;

//Общее для входа, регистрации и подтверждения почты
public final class HalLogin {
    private static final String TAG="HCALOGIN";

    private HalLogin() {
    }

    /**
     * Запрос с паролем аккаунта: хэш считается не в UI-потоке
     *
     * @param hc HalChat
     * @param req auth или register
     * @param params Остальные параметры
     * @param password Введённый пароль
     * @return Future с ответом сервера
     */
    public static CompletableFuture<JSONObject> request(HalChat hc,String req,JSONObject params,String password) {
        return CompletableFuture.supplyAsync(()->{
            try {
                return params.put("password",hc.hh.Str2Hash(password,256,64));
            } catch(JSONException e) {
                throw new IllegalStateException(e);
            }
        }).thenCompose(p->HalNetAPI.apiReqWU(req,p));
    }

    /**
     * Сохраняет сессию из ответа auth или confirmReg, запускает HalChat и открывает список чатов. Вызывать не из UI-потока.
     * Экран входа мог пересоздаться при повороте, поэтому список открывается от приложения
     *
     * @param context Экран
     * @param hc HalChat
     * @param data Ответ сервера: id, uid (сессия), nickname, icon
     * @return true, если вход выполнен
     */
    public static boolean enter(Context context,HalChat hc,JSONObject data) {
        Context app=context.getApplicationContext();
        try {
            long id=data.getLong("id");
            String uid=data.getString("uid");
            SQLiteDatabase db=new HalChatDatabaseHelper(app).getWritableDatabase();
            db.execSQL("INSERT INTO `sessions` (`id`, `fromId`) VALUES (?, ?)",new String[]{uid,String.valueOf(id)});
            new HalNetUsers(null,db,new HalDrive(app,db,uid)).addUser(new HNUser(-1,id,data.getString("nickname"),data.getString("icon"),false,""));
            if(!hc.init(app))return false;
            HalTraining.onLogIn(hc);
        } catch(Exception e) {
            Log.e(TAG,"enter",e);
            return false;
        }
        app.startActivity(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        return true;
    }

    /**
     * Вызывает onChange после каждого изменения текста
     *
     * @param field Поле
     * @param onChange Что сделать
     * @return void
     */
    public static void onText(EditText field,Runnable onChange) {
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}

            @Override
            public void onTextChanged(CharSequence s,int start,int before,int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                onChange.run();
            }
        });
    }
}
