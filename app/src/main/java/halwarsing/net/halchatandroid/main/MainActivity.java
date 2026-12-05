package halwarsing.net.halchatandroid.main;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.type.ChatListI;
import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;
import halwarsing.net.halchatandroid.type.ShareData;
import halwarsing.net.halchatandroid.type.ShareDataFiles;
import halwarsing.net.halchatandroid.type.ShareDataText;

//Главная страница со списком всех чатов
public class MainActivity extends AppCompatActivity {
    private static final int REQUEST_CODE_PERMISSIONS=322;
    private static final int REQUEST_CODE_PERMISSIONS_NEW=345;
    private static final int REQUEST_CODE_MANAGE_EXTERNAL_STORAGE=321;
    private static final String TAG="HCAMAIN";
    protected HalChat hc=null;
    private RecyclerView chatRecyclerView;
    private ChatListI chatListI;
    private ChatListAdapter chatListAdapter=null;
    private ShareData shareData=null;
    private final HalChat.HalChatEvent onNewChatEvent=this::onNewChat;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        //startActivity(new Intent(MainActivity.this, OprosActivity.class));
        //return;

        //Toast.makeText(this, "Отключите оптимизацию батареи для стабильной работы HalChat!", Toast.LENGTH_LONG).show();

        //Intent dintent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        //dintent.setData(Uri.parse("package:" + getPackageName()));
        //startActivity(dintent);

        /*int i;
        long startTime=System.nanoTime();
        BigInteger num0=new BigInteger("14588");
        BigInteger num1=new BigInteger("532452334534512");
        BigInteger result=num0;
        for(i=0;i<10000;i++) {
            result = result.divide(num1);
        }
        //String resultStr=result.toString();
        long endTime=System.nanoTime();
        String resultStr="-1";
        Log.e(TAG,"BigInteger: "+resultStr+";"+((endTime-startTime))+"ns");

        HalHash hh=new HalHash();
        BigInteger[] test=hh.getHalfInt(new BigInteger("14588"));
        Log.e(TAG,test[0].toString()+":"+test[1].toString());*/

        /*if (Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED||ContextCompat.checkSelfPermission(this,Manifest.permission.READ_EXTERNAL_STORAGE)
                    !=PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,new String[]{
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                },REQUEST_CODE_PERMISSIONS_NEW);
            } else {
                start();
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        REQUEST_CODE_PERMISSIONS);
            } else {
                start();
            }
        }*/


        start();
    }

    private void checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {  // Android 13 и выше
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {

                ActivityCompat.requestPermissions(this, new String[]{
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.POST_NOTIFICATIONS
                }, REQUEST_CODE_PERMISSIONS_NEW);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {  // Android 11 и выше
            if (!Environment.isExternalStorageManager()) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, REQUEST_CODE_MANAGE_EXTERNAL_STORAGE);
            }
        } else {  // Android 10 и ниже
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {

                ActivityCompat.requestPermissions(this, new String[]{
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                }, REQUEST_CODE_PERMISSIONS);
            }
        }

    }

    private void checkBatteryOptimization() {
        // Проверка оптимизации батареи
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Intent tintent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            tintent.setAction(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            tintent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(tintent);
        }
    }

    @SuppressLint("ScheduleExactAlarm")
    private void start() {
        HalChatApp app=(HalChatApp)getApplicationContext();
        hc=app.getHalChat();

        if(!hc.isLogIn) {
            startActivity(new Intent(MainActivity.this, RegActivity.class));
            return;
        }

        hc.chatGroupChats.checkSendMessages();
        hc.chatGroupChats.checkChats();

        checkPermissions();
        checkBatteryOptimization();

        WebSocketService.start(this);

        //Intent serviceIntent=new Intent(this,HalLPService.class);
        //startService(serviceIntent);

        hc.setChatListInterface(new ChatListI() {

            @Override
            public void onNewChat(HCChat chat) {
                if(chatListAdapter!=null) {
                    //HCChat chat=hc.chatGroupChats.getChatInfo(data.getLong("fromChat"));
                    if(chat==null)return;
                    runOnUiThread(() -> {
                        try {
                            chatListAdapter.addNewChat(chat,hc.chatGroupChats.getLastMessage(chat));
                        } catch (JSONException e) {
                            Log.e(TAG,"onNewChat",e);
                        }
                    });

                }
            }

            @Override
            public void onNewMessage(HCChat chat, HCMessage message) {
                if(chatListAdapter!=null&&message!=null&&message.commentMsg==-1) {
                    runOnUiThread(() -> chatListAdapter.onNewMessage(chat,message));
                }
            }

            @Override
            public void onDeleteChat(HCChat chat) {
                if(chatListAdapter!=null) {
                    runOnUiThread(() -> chatListAdapter.deleteChat(chat));
                }
            }

            @Override
            public void onEnterChat(HCChat chat) {
                updateChatListItem(chat);
            }

            @Override
            public void onChatUpdated(HCChat chat) {
                updateChatListItem(chat);
            }
        });

        /*Intent intent = new Intent();
        String packageName = getPackageName();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            intent.setAction(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + packageName));
            startActivity(intent);
        }*/

        startMainView();
        //context.startActivity(new Intent(MainActivity.this, LogInActivity.class));
    }

    private void updateChatListItem(HCChat chat) {
        if(chatListAdapter==null || chat==null) {
            return;
        }

        TaskExecutorManager.getInstance().submitDecryptChatActivity(
                "updateChatList:chatId:" + chat.chatUID,
                () -> {
                    try {
                        HCMessage lastMsg=hc.chatGroupChats.getLastMessage(chat);
                        if(lastMsg!=null && !lastMsg.isDecrypted) {
                            lastMsg=hc.chatGroupChats.deencryptMessage(
                                    lastMsg,
                                    hc.chatGroupChats.getPasswordChat(chat.chatUID)
                            );
                        }

                        HCMessage finalLastMsg = lastMsg;
                        runOnUiThread(() -> {
                            if(chatListAdapter!=null) {
                                chatListAdapter.updateChat(chat, finalLastMsg);
                            }
                        });
                    } catch (JSONException e) {
                        Log.e(TAG,"updateChatListItem",e);
                    }
                    return null;
                }
        );
    }

    /**
     * Intent списка чатов: уже открытый список поднимается, а экраны над ним закрываются (второй список не создаётся)
     *
     * @param context Откуда открывается список
     * @return Intent на MainActivity
     */
    protected static Intent getChatListIntent(Context context) {
        Intent intent=new Intent(context,MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    protected void openChat(long uid,String name) {
        Intent intent;
        if (hc.chatGroupChats.hasPasswordChat(uid)) {
            intent=new Intent(this,ChatActivity.class);
            intent.putExtra("uid",uid);

            //ShareData
            if(shareData!=null) {
                if(shareData instanceof ShareDataText) {
                    intent.putExtra("shareDataText",((ShareDataText) shareData).getData());
                } else if(shareData instanceof ShareDataFiles) {
                    ArrayList<File> files=((ShareDataFiles) shareData).getFiles();
                    String[] filesStr=new String[files.size()];
                    for(int i=0;i<filesStr.length;i++) {
                        filesStr[i]=files.get(i).getAbsolutePath();
                    }
                    intent.putExtra("shareDataFiles",filesStr);
                }
                shareData=null;
            }

            startActivity(intent);
            return;
        }

        intent=new Intent(this, JoinChatActivity.class);
        intent.putExtra("uid",uid);
        intent.putExtra("codeUser",hc.codeUser);
        intent.putExtra("name",name);

        startActivity(intent);
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    private void startMainView() {
        handleSharedData(getIntent());

        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars=insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(),systemBars.top,v.getPaddingRight(),systemBars.bottom);
            return insets;
        });

        //Shortcut
        getSystemService(ShortcutManager.class).removeDynamicShortcuts(Collections.singletonList("share_to_halchat"));

        //Initialize variables
        Toolbar toolbar=findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayShowTitleEnabled(false);

        //Set event on click buttons
        findViewById(R.id.addChatImgBtn).setOnClickListener((View v)->showNewChatSheet());
        HalTabs.setup(this,HalTabs.TAB_CHATS);

        chatRecyclerView=findViewById(R.id.chatRecyclerView);
        chatRecyclerView.setLayoutManager(new LinearLayoutManager(this));

        chatListAdapter=new ChatListAdapter(hc.chatGroupChats.getChatInfoList(),this,hc);
        chatRecyclerView.setAdapter(chatListAdapter);
        chatListAdapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                HalTabs.updateChatsBadge(MainActivity.this);
            }

            @Override
            public void onItemRangeChanged(int positionStart,int itemCount) {
                onChanged();
            }

            @Override
            public void onItemRangeInserted(int positionStart,int itemCount) {
                onChanged();
            }

            @Override
            public void onItemRangeRemoved(int positionStart,int itemCount) {
                onChanged();
            }
        });
    }

    /**
     * Нижняя панель «Новое» по кнопке «+»: написать другу, группа, чат с ИИ, приглашение
     *
     * @return void
     */
    private void showNewChatSheet() {
        BottomSheetDialog sheet=new BottomSheetDialog(this);
        sheet.setContentView(R.layout.sheet_new_chat);
        sheet.findViewById(R.id.newChatFriend).setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,SearchPeopleActivity.class));
        });
        sheet.findViewById(R.id.newChatGroup).setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,AddChatActivity.class));
        });
        sheet.findViewById(R.id.newChatAI).setOnClickListener((View v)->{
            sheet.dismiss();
            startActivity(new Intent(this,AIListActivity.class));
        });
        sheet.findViewById(R.id.newChatInvite).setOnClickListener((View v)->{
            sheet.dismiss();
            Intent send=new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT,getString(R.string.hal_invite_text));
            startActivity(Intent.createChooser(send,getString(R.string.hal_new_invite)));
        });
        sheet.show();
    }

    @Override
    protected void onResume() {
        super.onResume();

        hc.addEventListener("onNewChat",onNewChatEvent);
    }

    private void onNewChat(Object... args) {
        try {
            if(chatListAdapter!=null) {
                //HCChat chat=hc.chatGroupChats.getChatInfo(data.getLong("fromChat"));
                HCChat chat=(HCChat) args[0];
                if(chat==null)return;
                runOnUiThread(() -> {
                    try {
                        chatListAdapter.addNewChat(chat,hc.chatGroupChats.getLastMessage(chat));
                    } catch (JSONException e) {
                        Log.e(TAG,"onNewChat",e);
                    }
                });

            }
        } catch (Exception e) {
            Log.e(TAG,"onNewChat",e);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (grantResults.length>0&&grantResults[0]==PackageManager.PERMISSION_GRANTED) {
                start();
            } else {
                finishAndRemoveTask();
            }
        } else if (requestCode==REQUEST_CODE_PERMISSIONS_NEW) {
            if(grantResults.length>3&&grantResults[0]==PackageManager.PERMISSION_GRANTED&&
            grantResults[1]==PackageManager.PERMISSION_GRANTED&&grantResults[2]==PackageManager.PERMISSION_GRANTED&&
            grantResults[3]==PackageManager.PERMISSION_GRANTED) {
                start();
            } else {
                finishAndRemoveTask();
            }
        }
    }

    //Share data

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleSharedData(intent);
    }

    //NAF SHARE CHAT

    private File saveTempFileFromUri(Uri fileUri) {
        try {
            //Загрузка изображения
            InputStream inputStream=getContentResolver().openInputStream(fileUri);
            String fileName = HalChatFunctionsLib.getFileNameFromUri(getContentResolver(), fileUri);
            if (fileName == null) {
                fileName = new File(fileUri.getPath()).getName(); // Резервное имя, если имя файла не удалось получить
            }
            File tempFile=new File(hc.hd.directory,fileName);

            try (OutputStream outputStream= Files.newOutputStream(tempFile.toPath())) {
                byte[] buffer=new byte[8192];
                int bytesRead;

                while((bytesRead=inputStream.read(buffer))!=-1) {
                    outputStream.write(buffer,0,bytesRead);
                }
                outputStream.flush();
            } finally {
                if(inputStream!=null) {
                    inputStream.close();
                }
            }
            return tempFile;
        }catch (IOException e) {
            Log.e(TAG,"saveTempFIleFromUri",e);
        }
        return null;
    }

    private void handleSharedData(Intent intent) {
        if(hc==null)return;

        String action=intent.getAction();
        Uri data=intent.getData();

        if(Intent.ACTION_VIEW.equals(action) && data!=null) {
            String host=data.getHost();
            String path=data.getPath();
            if(host.equals("join")) {
                //TODO: PROVERKA
                List<String> segments=data.getPathSegments();
                if(segments.size()!=2)return;

                Intent newintent=new Intent(MainActivity.this, JoinChatByLinkActivity.class);
                newintent.putExtra("chatId",segments.get(0));
                newintent.putExtra("psw",segments.get(1));
                startActivity(newintent);
            }
        } else if (intent.hasExtra("shared_text")) {
            String text = intent.getStringExtra("shared_text");
            // Отправь в чат
            if(text!=null)shareData=new ShareDataText(text);
        } else if (intent.hasExtra("shared_uri")) {
            Uri uri = Uri.parse(intent.getStringExtra("shared_uri"));
            // Загрузка файла или предпросмотр

            if(uri!=null) {
                ArrayList<Uri> uris=new ArrayList<>();
                uris.add(uri);
                setShareFiles(uris);
            }
        } else if (intent.hasExtra("shared_uris")) {
            setShareFiles(intent.getParcelableArrayListExtra("shared_uris"));
        }
        openSharedChat(intent.getLongExtra("shared_chat",-1));
    }

    /**
     * Копирует присланные файлы во временные и запоминает их для отправки. Файлы, которые не удалось прочитать, пропускаются
     *
     * @param uris Файлы (может быть null)
     * @return void
     */
    private void setShareFiles(ArrayList<Uri> uris) {
        if(uris==null)return;
        ArrayList<File> files=new ArrayList<>();
        for(Uri uri:uris) {
            File file=uri==null?null:saveTempFileFromUri(uri);
            if(file!=null)files.add(file);
        }
        if(!files.isEmpty())shareData=new ShareDataFiles(files);
    }

    /**
     * Чат выбран прямо в меню «Поделиться» (HalShareShortcuts): сразу открывает его с присланным.
     * Чата нет (удалён) - остаётся список чатов, присланное отправится в выбранный там чат
     *
     * @param chatId UID чата или -1
     * @return void
     */
    private void openSharedChat(long chatId) {
        if(chatId<0||shareData==null)return;
        HCChat chat=hc.chatGroupChats.getChatInfo(chatId);
        if(chat==null) {
            HalShareShortcuts.removeChat(this,chatId);
            return;
        }
        openChat(chatId,chat.name);
    }
}
