package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import halwarsing.net.halchatandroid.R;

//Кнопка «Скачать» просмотра фото и видео: файл HalDrive в Загрузки/HalChat. Создавать в поле экрана: здесь регистрируется запрос разрешения
public class FileSaver {
    private static final String TAG="HCASAVER";
    private final AppCompatActivity activity;
    private final HalPermissions permissions;

    public FileSaver(AppCompatActivity activity) {
        this.activity=activity;
        permissions=new HalPermissions(activity);
    }

    /**
     * Сохраняет файл (если его нет на устройстве, сначала скачивает). До Android 10 спрашивает разрешение на запись
     *
     * @param id ID файла HalDrive
     * @return void
     */
    public void save(String id) {
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.Q&&!HalPermissions.isAllowed(activity,Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            permissions.ask(Manifest.permission.WRITE_EXTERNAL_STORAGE,activity.getString(R.string.perm_storage_text),()->save(id));
            return;
        }
        HalDrive hd=((HalChatApp)activity.getApplicationContext()).getHalChat().hd;
        hd.getFileById(id).thenCompose(file->TaskExecutorManager.getInstance().submitFileDownload("saveFile:"+id,()->hd.saveToDownloads(hd.getHDFileById(id))))
                .whenComplete((uri,error)->activity.runOnUiThread(()->{
                    if(error!=null)Log.e(TAG,"Unable to save file "+id,error);
                    toast(error==null?R.string.file_saved:R.string.file_save_failed);
                }));
    }

    private void toast(int text) {
        Toast.makeText(activity.getApplicationContext(),text,Toast.LENGTH_SHORT).show();
    }
}
