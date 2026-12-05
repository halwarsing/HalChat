package halwarsing.net.halchatandroid.main;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;

public class ShareReceiverActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = getIntent();
        String action = intent.getAction();
        String type = intent.getType();

        if (Intent.ACTION_SEND.equals(action) && type != null) {
            handleSend(intent, type);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action) && type != null) {
            handleSendMultiple(intent);
        }

        finish();
    }

    private void handleSend(Intent intent, String type) {
        Uri fileUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        //Ссылка из YouTube и т.п. приходит как text/plain, файл - в EXTRA_STREAM (бывает и с типом text/plain)
        if (fileUri == null) {
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if(sharedText==null)return;
            Intent chatIntent=newChatIntent(intent);
            chatIntent.putExtra("shared_text", sharedText);
            startActivity(chatIntent);
            return;
        }
        ArrayList<Uri> uris=new ArrayList<>();
        uris.add(fileUri);
        openHalChatWithUris(intent,uris);
    }

    private void handleSendMultiple(Intent intent) {
        ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if(uris==null||uris.isEmpty())return;
        openHalChatWithUris(intent,uris);
    }

    /**
     * Передаёт файлы в MainActivity вместе с правом на чтение: право выдано этому экрану и пропадает после finish
     *
     * @param source Исходный Intent «Поделиться»
     * @param uris Файлы
     * @return void
     */
    private void openHalChatWithUris(Intent source,ArrayList<Uri> uris) {
        Intent chatIntent=newChatIntent(source);
        chatIntent.putParcelableArrayListExtra("shared_uris", uris);
        ClipData clip=ClipData.newRawUri(null,uris.get(0));
        for(int i=1;i<uris.size();i++)clip.addItem(new ClipData.Item(uris.get(i)));
        chatIntent.setClipData(clip);
        chatIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(chatIntent);
    }

    /**
     * Intent на MainActivity с UID чата, если он выбран прямо в меню «Поделиться»
     *
     * @param source Исходный Intent «Поделиться»
     * @return Intent
     */
    private Intent newChatIntent(Intent source) {
        Intent chatIntent = new Intent(this, MainActivity.class);
        chatIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        long chatId=HalShareShortcuts.chatIdFromShare(source);
        if(chatId>=0)chatIntent.putExtra("shared_chat",chatId);
        return chatIntent;
    }
}
