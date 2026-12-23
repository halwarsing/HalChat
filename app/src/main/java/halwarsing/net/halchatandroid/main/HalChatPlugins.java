package halwarsing.net.halchatandroid.main;

import android.annotation.SuppressLint;
import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import halwarsing.net.halchatandroid.halsm.HalSMExecutable;
import halwarsing.net.halchatandroid.halsm.HalSMNative;
import halwarsing.net.halchatandroid.halsm.LocalLLMHalSM;
import halwarsing.net.halchatandroid.type.ChatPlugin;
import halwarsing.net.halchatandroid.type.HCMessage;

public class HalChatPlugins {
    public static volatile HalChatPlugins Main;
    public final long chatId;

    private static final String TAG="HCPlugins";

    //Пустой интерфейс для закрытого чата: поздние вызовы плагина (и модели) ничего не делают и не держат закрытую ChatActivity
    private static final HalChatPluginsInterface CLOSED_INTERFACE=new HalChatPluginsInterface() {
        @Override public void showMessage(String text) {}
        @Override public void setPluginDisabledIcon(String iconUrl) {}
        @Override public void disableUserSend() {}
        @Override public void enableUserSend() {}
        @Override public void setMessageInput(String text) {}
        @Override public String getMessageInput() {return "";}
        @Override public void sendMessagePlugin(String text, List<String> attachments, String pluginData, String soundMsg) {}
        @Override public void editMessagePlugin(long msgId, String text) {}
        @Override public void editLocalMessagePlugin(long msgId, String text) {}
        @Override public void onGenerateDone() {}
        @Override public void stopLoadScreen() {}
        @Override public void createLoadScreen(JSONObject options) {}
        @Override public void updateLoadScreen(JSONObject progress) {}
        @Override public void askInviteUser(String nickname, Runnable onAllow) {}
    };

    //Один поток на всё приложение: состояние HalSMNative общее, вызовы из разных чатов не должны идти параллельно
    private static final ExecutorService hsmExecutor=Executors.newSingleThreadExecutor();
    //Плагины открытого чата (для вызовов из ChatActivity)
    private static volatile HalChatPlugins current;

    public volatile HalChatPluginsInterface pluginsInterface;
    public final HalSMExecutable hsme;
    public final HalChat hc;
    public final Context context;
    public final String description;
    public final boolean is_start_chat;
    private volatile boolean closed;

    public HalChatPlugins(long chatId, HalChatPluginsInterface pluginsInterface, Context context, String description, boolean is_start_chat) {
        this.chatId=chatId;
        this.pluginsInterface=pluginsInterface;
        this.context=context;
        HalChatApp app=(HalChatApp)context;
        hc=app.getHalChat();
        hsme=new HalSMExecutable();
        this.description=description;
        this.is_start_chat=is_start_chat;

        //Инициализация HalSM в его потоке: в UI-потоке она шла параллельно с кодом плагина прошлого чата
        post(()->{
            hsme.init(new HalSMNative.Host() {
                @Override
                public void print(String text) {
                    Log.d(TAG,text);
                }

                @Override
                public void printError(String text) {
                    Log.e(TAG,text);
                }

                @Override
                public String input(String prompt) {
                    return "";
                }
            });

            hsme.addModule("HalChat",HalChatModule.class);
            hsme.addModule("LocalLLM",LocalLLMHalSM.class);
        });
    }

    /**
     * Открывает плагины чата. Плагины прошлого чата закрываются, их задачи в очереди HalSM отменяются
     *
     * @param chatId UID чата
     * @param pluginsInterface Интерфейс ChatActivity
     * @param context Контекст приложения
     * @param description Описание чата
     * @param is_start_chat true - в чате ещё нет сообщений
     * @return Плагины чата
     */
    public static synchronized HalChatPlugins open(long chatId, HalChatPluginsInterface pluginsInterface, Context context, String description, boolean is_start_chat) {
        if(current!=null)current.closeInstance();
        current=new HalChatPlugins(chatId,pluginsInterface,context,description,is_start_chat);
        return current;
    }

    /**
     * Закрывает плагины, если это плагины открытого чата (из onDestroy ChatActivity)
     *
     * @param plugins Плагины закрываемого чата
     * @return void
     */
    public static synchronized void close(HalChatPlugins plugins) {
        if(current!=plugins)return;
        current.closeInstance();
        current=null;
    }

    /**
     * Закрывает плагины без ожидания: новые и ждущие в очереди задачи не выполняются, ChatActivity отпускается,
     * локальная модель закрывается в потоке HalSM после задачи, которая выполняется сейчас
     *
     * @return void
     */
    private void closeInstance() {
        closed=true;
        pluginsInterface=CLOSED_INTERFACE;
        hsmExecutor.execute(()->{
            try {
                LocalLLMHalSM.close();
            } catch (Exception e) {
                Log.e(TAG,"Error close LocalLLM: ",e);
            }
        });
    }

    /**
     * Выполняет задачу в потоке HalSM. Задачи закрытых плагинов пропускаются
     *
     * @param task Задача
     * @return void
     */
    public void post(Runnable task) {
        if(closed)return;
        hsmExecutor.execute(()->{
            if(closed)return;
            Main=this;
            try {
                task.run();
            } catch (Exception e) {
                Log.e(TAG,"Error in HalSM thread: ",e);
            }
        });
    }

    public static void runEvent(String name, List<?> args, Map<String,?> pluginTag) {
        HalChatPlugins plugins=current;
        if(plugins==null)return;
        plugins.post(()->{
            if(plugins.hsme.isLoadedPlugins)plugins.hsme.runEvent(name,args,pluginTag);
        });
    }

    public static CompletableFuture<Void> loadPlugin(ChatPlugin chatPlugin,Object data) {
        HalChatPlugins plugins=current;
        if(plugins==null)return CompletableFuture.completedFuture(null);
        return plugins.hc.hd.getFileById(chatPlugin.plugin.plugin).thenCompose(filePlugin->{
            CompletableFuture<Void> future=new CompletableFuture<>();
            plugins.post(()->{
                try {
                    plugins.hsme.loadPlugin(filePlugin.getAbsolutePath(),String.valueOf(chatPlugin.plugin.pluginId),data);
                } finally {
                    future.complete(null);
                }
            });
            return future;
        });
    }

    public static CompletableFuture<Void> loadPlugin(ChatPlugin chatPlugin) {
        return loadPlugin(chatPlugin,new ArrayList<>());
    }

    public List<HCMessage> getLastMessages(int count) {
        return hc.chatGroupChats.getChatLastMessages(chatId,0,-1,count,true);
    }

    public void setStorageData(String pluginId, String key, String value) {
        Cursor cursor=hc.db.rawQuery("SELECT * FROM `storagePlugins` WHERE `pluginId`=? AND `key`=?",new String[]{pluginId,key});

        if(cursor.moveToFirst()) {
            cursor.close();
            hc.db.execSQL("UPDATE `storagePlugins` SET `value`=? WHERE `pluginId`=? AND `key`=?",new String[]{value,pluginId,key});
            return;
        }

        cursor.close();
        hc.db.execSQL("INSERT INTO `storagePlugins` (`pluginId`, `key`, `value`) VALUES (?, ?, ?)",new String[]{pluginId,key,value});
    }

    public String getStorageData(String pluginId, String key) {
        Cursor cursor=hc.db.rawQuery("SELECT * FROM `storagePlugins` WHERE `pluginId`=? AND `key`=?",new String[]{pluginId,key});

        if(cursor.moveToFirst()) {
            @SuppressLint("Range") String value=cursor.getString(cursor.getColumnIndex("value"));
            cursor.close();
            return value;
        }

        cursor.close();
        return null;
    }

    public interface HalChatPluginsInterface {
        void showMessage(String text);
        void setPluginDisabledIcon(String iconUrl);
        void disableUserSend();
        void enableUserSend();
        void setMessageInput(String text);
        String getMessageInput();
        void sendMessagePlugin(String text, List<String> attachments, String pluginData, String soundMsg);
        void editMessagePlugin(long msgId, String text);
        void editLocalMessagePlugin(long msgId, String text);
        void onGenerateDone();
        void stopLoadScreen();
        void createLoadScreen(JSONObject options);
        void updateLoadScreen(JSONObject progress);
        //Спросить пользователя, разрешает ли он плагину пригласить ~nickname. onAllow вызывается только по «Да»
        void askInviteUser(String nickname, Runnable onAllow);
    }
}
