package halwarsing.net.halchatandroid.main;

import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.bouncycastle.jcajce.provider.asymmetric.RSA;
import org.json.JSONArray;
import org.json.JSONObject;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import halwarsing.net.halchatandroid.encryption.RSACipher;
import halwarsing.net.halchatandroid.type.HCChat;

//Автопередача паролей чатов между устройствами и участниками
public class PasswordSync {
    private static final String TAG="PSWSync";
    private static final String TASK_TAG="checknrequestpasswords";
    //Сколько чатов обрабатывать одновременно
    private static final int BATCH=5;
    //15 - секунд на ответ API, когда ждём его в потоке передачи паролей
    private static final int API_TIMEOUT=15;
    //31000 - сервер принимает повторный запрос пароля чата не раньше чем через 30 секунд
    private static final long RETRY_DELAY=31000;
    //900000 - 15 минут между полными прогонами: WebSocket может жить часами без переподключения
    private static final long FULL_RUN_INTERVAL=900000;
    //60000 - первая проверка ждущих ответов, дальше интервал удваивается до FULL_RUN_INTERVAL
    private static final long CHECK_DELAY=60000;

    protected HalChat hc;
    //Чаты, по которым запрос пароля уже идёт: приглашение, загрузка чата и общий прогон могут совпасть
    private final Set<Long> requesting=ConcurrentHashMap.newKeySet();
    //Время отправки requestPasswordAuto по чату: проверка, ушедшая параллельно, может опередить сам запрос на сервере
    private final ConcurrentHashMap<Long,Long> requestedAt=new ConcurrentHashMap<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean retryPlanned=false;
    private volatile long checkDelay=CHECK_DELAY;
    private final Runnable fullRunTask=this::runAll;
    private final Runnable checkPendingTask=this::checkPending;

    public PasswordSync(HalChat hc) {
        this.hc=hc;
    }

    /**
     * Полный прогон: ответить другим, запросить недостающие пароли, забрать ответы. Новый вызов прерывает текущий.
     * Следующий прогон через FULL_RUN_INTERVAL, если раньше не придёт переподключение WebSocket
     */
    public void runAll() {
        handler.removeCallbacks(fullRunTask);
        handler.removeCallbacks(checkPendingTask);
        handler.postDelayed(fullRunTask,FULL_RUN_INTERVAL);

        TaskExecutorManager.getInstance().cancelTasks(TASK_TAG);
        TaskExecutorManager.getInstance().submitPasswordT(TASK_TAG,
                ()->{
                    checkAllAvailablePasswords();
                    if(Thread.currentThread().isInterrupted())return null;
                    requestMissingPasswords();
                    if(Thread.currentThread().isInterrupted())return null;
                    if(checkRequestsPasswords()>0&&!Thread.currentThread().isInterrupted())planCheckPending(true);
                    return null;
                }
        );
    }

    /**
     * Планирует проверку ждущих ответов (ответ по WebSocket мог не прийти)
     *
     * @param reset true - с первого интервала, false - удвоить интервал
     */
    private void planCheckPending(boolean reset) {
        checkDelay=reset?CHECK_DELAY:Math.min(checkDelay*2,FULL_RUN_INTERVAL);
        handler.removeCallbacks(checkPendingTask);
        handler.postDelayed(checkPendingTask,checkDelay);
    }

    /**
     * Проверяет ждущие ответы и планирует следующую проверку, пока они есть
     */
    private void checkPending() {
        TaskExecutorManager.getInstance().submitPasswordT("checkpendingpasswords",
                ()->{
                    if(checkRequestsPasswords()>0)planCheckPending(false);
                    return null;
                }
        );
    }

    /**
     * Запрашивает или проверяет пароль чата, который пользователь открыл без пароля
     *
     * @param chatUID UID чата
     */
    public void requestOnOpenChat(long chatUID) {
        TaskExecutorManager.getInstance().submitPasswordT("openchat:"+chatUID,
                ()->{
                    requestMissingPassword(chatUID).get(API_TIMEOUT,TimeUnit.SECONDS);
                    return null;
                }
        );
    }

    /**
     * Повторяет прогон, когда сервер попросил подождать (errorCode 7)
     */
    private void planRetry() {
        if(retryPlanned)return;
        retryPlanned=true;
        handler.postDelayed(()->{
            retryPlanned=false;
            runAll();
        },RETRY_DELAY);
    }

    /**
     * Выполняет запросы по чатам, не больше BATCH одновременно, и ждёт их
     *
     * @param chats UID чатов
     * @param func Запрос по чату
     * @return false, если прогон прерван
     */
    private boolean runBatch(List<Long> chats,Function<Long,CompletableFuture<Void>> func) {
        for(int i=0;i<chats.size();i+=BATCH) {
            List<CompletableFuture<Void>> futures=new ArrayList<>();
            for(long chatUID:chats.subList(i,Math.min(i+BATCH,chats.size())))futures.add(func.apply(chatUID));
            try {
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (Exception e) {
                Log.e(TAG,"Error in runBatch",e);
            }
        }
        return true;
    }

    /**
     * UID чатов из локальной базы
     *
     * @param hasPassword true - с паролем, false - без пароля
     * @return UID чатов, сначала с последними сообщениями
     */
    private List<Long> getChatsUIDs(boolean hasPassword) {
        List<Long> chats=new ArrayList<>();
        Cursor chatCur=hc.db.rawQuery("SELECT `chatUID` FROM `groupChats` WHERE `isDelete`=0 AND `password`"+(hasPassword?"!=":"=")+"'-1' ORDER BY `lastMsgId` DESC, `created` DESC",null);
        if(chatCur.moveToFirst()) {
            do {
                chats.add(chatCur.getLong(0));
            } while (chatCur.moveToNext());
        }
        chatCur.close();
        return chats;
    }

    /**
     * Удаляет закрытый ключ запроса пароля чата
     *
     * @param chatUID UID чата
     */
    private void deleteRequestKey(long chatUID) {
        try {
            RSACipher.deletePrivateKeyRSA(hc.context,chatUID);
        } catch (Exception e) {
            Log.e(TAG,"Error delete request key chatUID:"+chatUID,e);
        }
    }

    /**
     * Открытый ключ запроса из hex (spki)
     *
     * @param hex Ключ в hex
     * @return Открытый ключ
     */
    private static PublicKey getPublicKeyFromHex(String hex) throws Exception {
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(hexToBytes(hex)));
    }

    //Send availables passwords

    //Send available password to chat by publicKey and id request. ChatUID need for getting password.
    public CompletableFuture<Void> sendPasswordChat(long chatUID, long id_req, PublicKey publicKey) {
        if(!hc.chatSettingsApp.getBoolean(HalChatSettingsApp.KEY_TRANSFER_PASSWORDS))return CompletableFuture.completedFuture(null);
        if(chatUID>0&&id_req>0&&publicKey!=null&&hc.chatGroupChats.hasPasswordChat(chatUID)) {
            final String password=hc.chatGroupChats.getPasswordChat(chatUID);
            try {
                CompletableFuture<Void> future = new CompletableFuture<>();
                RSACipher rsa=new RSACipher(publicKey,null);
                final String encPSW=rsa.encrypt(password).replaceAll("\\r?\\n","");

                JSONObject postData=new JSONObject();
                postData.put("uid",id_req);
                postData.put("password",encPSW);

                hc.hcapi.apiReq("sendPasswordChatAuto",postData).thenAccept(data->{
                    try {
                        if (data.getInt("errorCode") == 0) {
                            Log.e(TAG,"Successfully sendPasswordChatAuto in chatUID:"+ chatUID);
                            future.complete(null);
                        } else {
                            Log.e(TAG,"Error sendPasswordChatAuto: "+data.getString("error")+";"+data.getInt("errorCode"));
                            future.complete(null);
                        }
                    } catch (Exception e) {
                        Log.e(TAG,"Error in sendPasswordChatAuto",e);
                    }
                    future.complete(null);
                }).exceptionally(throwable -> {
                    future.complete(null);
                    return null;
                });

                return future;
            } catch (Exception e) {
                Log.e(TAG,"Error in sendPasswordChat",e);
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    //Get requests password for chat by chatUID. If requests are existing it send password to request.
    public CompletableFuture<Void> checkToSendRequestsPassword(long chatUID) {
        if(chatUID>0) {
            try {
                JSONObject postData=new JSONObject();
                postData.put("chatId",chatUID);

                return hc.hcapi.apiReq("getRequestsPasswordChat",postData).thenCompose(data->{
                    try {
                        if(data.getInt("errorCode")==0) {
                            JSONObject req;
                            JSONArray requests=data.getJSONArray("requests");
                            List<CompletableFuture<?>> futures = new ArrayList<>();

                            for(int i=0;i<requests.length();i++) {
                                req=requests.getJSONObject(i);
                                CompletableFuture<Void> f=sendPasswordChat(chatUID,req.getLong("uid"),getPublicKeyFromHex(req.getString("publicKey")));
                                futures.add(f);
                            }
                            return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
                        } else {
                            Log.e(TAG,"Error getRequestsPasswordChat: "+data.getString("error")+";"+data.getInt("errorCode"));
                        }
                    } catch (Exception e) {
                        Log.e(TAG,"Error in getRequestsPasswordChat",e);

                    }
                    return CompletableFuture.completedFuture(null);
                });
            } catch (Exception e) {
                Log.e(TAG, "Error in checkToSendRequestsPassword", e);
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Отвечает на все ждущие запросы паролей по чатам, пароли от которых есть на этом устройстве
     */
    public void checkAllAvailablePasswords() {
        JSONObject data;
        try {
            data=hc.hcapi.apiReq("getRequestsPasswordChats",new JSONObject()).get(API_TIMEOUT,TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (Exception e) {
            Log.e(TAG,"Error in checkAllAvailablePasswords",e);
            return;
        }

        try {
            if(data.getInt("errorCode")!=0) {
                // старый сервер без пакетного метода
                Log.e(TAG,"Error getRequestsPasswordChats: "+data.getString("error")+";"+data.getInt("errorCode"));
                runBatch(getChatsUIDs(true),this::checkToSendRequestsPassword);
                return;
            }

            JSONArray requests=data.getJSONArray("requests");
            List<CompletableFuture<Void>> futures=new ArrayList<>();
            for(int i=0;i<requests.length();i++) {
                try {
                    JSONObject req=requests.getJSONObject(i);
                    long chatUID=req.getLong("chatId");
                    if(!hc.chatGroupChats.hasPasswordChat(chatUID))continue;
                    futures.add(sendPasswordChat(chatUID,req.getLong("uid"),getPublicKeyFromHex(req.getString("publicKey"))));
                } catch (Exception e) {
                    Log.e(TAG,"Error in checkAllAvailablePasswords request",e);
                }
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            Log.e(TAG,"Error in checkAllAvailablePasswords",e);
        }
    }

    //Detect and request missing passwords for downloaded chats

    //request missing password by chatUID
    public CompletableFuture<Void> requestMissingPassword(long chatUID) {
        return requestMissingPassword(chatUID,null);
    }

    /**
     * Запрашивает пароль чата у других устройств и участников
     *
     * @param chatUID UID чата
     * @param keys Общая пара ключей прогона, null - создать свою
     * @return Future, завершается после ответа сервера
     */
    public CompletableFuture<Void> requestMissingPassword(long chatUID,KeyPair keys) {
        if(chatUID<=0||hc.chatGroupChats.hasPasswordChat(chatUID))return CompletableFuture.completedFuture(null);
        try {
            if(RSACipher.hasPrivateKeyRSA(hc.context,chatUID))return checkRequestPassword(chatUID);
        } catch (Exception e) {
            Log.e(TAG, "Error in requestMissingPassword", e);
            return CompletableFuture.completedFuture(null);
        }
        if(!requesting.add(chatUID))return CompletableFuture.completedFuture(null);

        CompletableFuture<Void> future=new CompletableFuture<>();
        try {
            String publicKeyHex;
            if(keys==null) {
                publicKeyHex=bytesToHex(new RSACipher(hc.context,chatUID).getPublicKey().getEncoded());
            } else {
                RSACipher.putPrivateKeyRSA(hc.context,chatUID,keys.getPrivate());
                publicKeyHex=bytesToHex(keys.getPublic().getEncoded());
            }

            JSONObject postData=new JSONObject();
            postData.put("chatId",chatUID);
            postData.put("publicKey",publicKeyHex);

            requestedAt.put(chatUID,System.currentTimeMillis());
            hc.hcapi.apiReq("requestPasswordAuto",postData).whenComplete((data,error)->{
                try {
                    if(error!=null) {
                        // запрос мог дойти: ключ оставляем, проверка ответа разберётся
                        Log.e(TAG,"Unable to request password for chatUID:"+chatUID,error);
                    } else if(data.getInt("errorCode")==0) {
                        Log.e(TAG,"Successfully request missing password chatUID:"+chatUID);
                        planCheckPending(true);
                    } else {
                        Log.e(TAG,"Error requestPasswordAuto: "+data.getString("error")+";"+data.getInt("errorCode"));
                        deleteRequestKey(chatUID);
                        if(data.getInt("errorCode")==7)planRetry();
                    }
                } catch (Exception e) {
                    Log.e(TAG,"Error in requestPasswordAuto",e);
                }
                requesting.remove(chatUID);
                future.complete(null);
            });
        } catch (Exception e) {
            Log.e(TAG, "Error in requestMissingPassword", e);
            requesting.remove(chatUID);
            future.complete(null);
        }
        return future;
    }

    /**
     * Запрашивает пароли всех чатов без пароля, сначала чаты с последними сообщениями
     */
    public void requestMissingPasswords() {
        try {
            List<Long> chats=new ArrayList<>();
            for(long chatUID:getChatsUIDs(false)) {
                if(!RSACipher.hasPrivateKeyRSA(hc.context,chatUID))chats.add(chatUID);
            }
            if(chats.isEmpty())return;

            // одна пара ключей на весь прогон: генерация RSA-2048 медленная
            KeyPair keys=RSACipher.generateKeyPairRSA();
            runBatch(chats,chatUID->requestMissingPassword(chatUID,keys));
        } catch (Exception e) {
            Log.e(TAG,"Error in requestMissingPasswords",e);
        }
    }

    //Check sent requests

    /**
     * Расшифровывает пароль, присланный по запросу, проверяет его на сервере и сохраняет
     *
     * @param chatUID UID чата
     * @param psw Пароль, зашифрованный открытым ключом запроса (base64)
     * @return Future с true, если пароль совпал с паролем чата и сохранён
     */
    public CompletableFuture<Boolean> decryptRequestPassword(long chatUID,String psw) {
        final String decryptedPassword;
        try {
            if(chatUID<=0||hc.chatGroupChats.hasPasswordChat(chatUID)||!RSACipher.hasPrivateKeyRSA(hc.context,chatUID))return CompletableFuture.completedFuture(false);
            decryptedPassword=new RSACipher(hc.context,chatUID).decrypt(psw);
        } catch (Exception e) {
            // ответ зашифрован другим ключом: без ключа запрос создастся заново при следующем прогоне
            Log.e(TAG, "Error in decryptRequestPassword", e);
            deleteRequestKey(chatUID);
            return CompletableFuture.completedFuture(false);
        }

        JSONObject postData=new JSONObject();
        try {
            postData.put("chatId",chatUID);
            postData.put("password",hc.hh.Str2Hash(decryptedPassword,100,10));
        } catch (Exception e) {
            Log.e(TAG, "Error in decryptRequestPassword", e);
            return CompletableFuture.completedFuture(false);
        }

        // ответить первым может любой участник: сохраняем только пароль, совпавший с хешем чата
        return hc.hcapi.apiReq("checkPasswordChat",postData).handle((data,error)->{
            try {
                if(error!=null) {
                    Log.e(TAG,"Unable to check password for chatUID:"+chatUID,error);
                    return false;
                } else if(data.getInt("errorCode")==4) {
                    Log.e(TAG,"Received wrong password chatUID:"+chatUID);
                    deleteRequestKey(chatUID);
                    return false;
                } else if(data.getInt("errorCode")!=0) {
                    // сбой сервера: ключ оставляем, ответ заберём при следующей проверке
                    Log.e(TAG,"Error checkPasswordChat: "+data.getString("error")+";"+data.getInt("errorCode"));
                    return false;
                }

                Log.e(TAG,"Successfully decrypted received password chatUID:"+chatUID);
                hc.db.execSQL("UPDATE `groupChats` SET `password`=? WHERE `chatUID`=?", new String[]{decryptedPassword, String.valueOf(chatUID)});
                deleteRequestKey(chatUID);

                if(hc.chatInterface!=null) {
                    hc.chatInterface.onPasswordAvailable(chatUID);
                }

                //Download chat messages and additional info
                hc.chatGroupChats.checkChat(chatUID);

                //Add on chatlist
                if(hc.chatListI!=null) {
                    hc.chatListI.onEnterChat(hc.chatGroupChats.getChatInfo(chatUID));
                }
                return true;
            } catch (Exception e) {
                Log.e(TAG, "Error in decryptRequestPassword", e);
                return false;
            }
        });
    }

    /**
     * Проверяет, пришёл ли ответ на запрос пароля чата
     *
     * @param chatUID UID чата
     * @return Future, завершается после проверки (и сохранения пароля, если пришёл)
     */
    public CompletableFuture<Void> checkRequestPassword(long chatUID) {
        if(chatUID<=0||hc.chatGroupChats.hasPasswordChat(chatUID))return CompletableFuture.completedFuture(null);
        try {
            JSONObject postData=new JSONObject();
            postData.put("chatId",chatUID);

            return hc.hcapi.apiReq("getRequestPasswordAuto",postData)
                    .handle((data,error)->onCheckRequestPassword(chatUID,data,error))
                    .thenCompose(f->f);
        } catch (Exception e) {
            Log.e(TAG, "Error in checkRequestPassword", e);
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Разбирает ответ getRequestPasswordAuto
     *
     * @param chatUID UID чата
     * @param data Ответ сервера
     * @param error Ошибка сети, null - ответ есть
     * @return Future, завершается после обработки ответа
     */
    private CompletableFuture<Void> onCheckRequestPassword(long chatUID,JSONObject data,Throwable error) {
        try {
            if(error!=null) {
                Log.e(TAG,"Unable to check password for chatUID:"+chatUID,error);
            } else if(data.getInt("errorCode")==0) {
                Log.e(TAG, "Successfully received password chatUID:" + chatUID);
                return decryptRequestPassword(chatUID,data.getString("psw")).thenApply(v->null);
            } else if(data.getInt("errorCode")==4) {
                Long sent=requestedAt.get(chatUID);
                if(sent!=null&&System.currentTimeMillis()-sent<RETRY_DELAY) {
                    // запрос только что ушёл и мог ещё не записаться на сервере: ключ нужен для ответа
                    Log.e(TAG,"getRequestPasswordAuto опередил запрос, ключ оставляем chatUID:"+chatUID);
                    return CompletableFuture.completedFuture(null);
                }
                Log.e(TAG,data.getString("error")+" chatUID:"+chatUID);
                deleteRequestKey(chatUID);
                return requestMissingPassword(chatUID);
            } else if(data.getInt("errorCode")==3||data.getInt("errorCode")==6) {
                // чата нет или вышли из него: запрос больше не проверяем
                deleteRequestKey(chatUID);
            } else if(data.getInt("errorCode")!=5) {
                Log.e(TAG,"Error getRequestPasswordAuto: "+data.getString("error")+";"+data.getInt("errorCode"));
            }
        } catch (Exception e) {
            Log.e(TAG,"Error in getRequestPasswordAuto",e);
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Проверяет все запросы паролей этого устройства (сессии)
     *
     * @return Сколько запросов было в ожидании
     */
    public int checkRequestsPasswords() {
        List<Long> chats=new ArrayList<>();
        try {
            for(long chatUID:getChatsUIDs(false)) {
                if(RSACipher.hasPrivateKeyRSA(hc.context,chatUID))chats.add(chatUID);
            }
        } catch (Exception e) {
            Log.e(TAG,"Error in checkRequestsPasswords",e);
        }
        runBatch(chats,this::checkRequestPassword);
        return chats.size();
    }

    //Event on receive password in ws
    public void onReceivePassword(JSONObject data) {
        Log.e(TAG,"onReceivePassword: "+data.toString());
        try {
            TaskExecutorManager.getInstance().submitPasswordT("receivepassword:chatId"+data.getLong("chatId")+":"+data.getLong("reqId"),
                    ()->{
                        if(decryptRequestPassword(data.getLong("chatId"), data.getString("psw")).get(API_TIMEOUT,TimeUnit.SECONDS)) {
                            JSONObject postData=new JSONObject();
                            postData.put("chatId",data.getLong("chatId"));

                            hc.hcapi.apiReq("getRequestPasswordAuto",postData);
                        }
                        return null;
                    }
            );

        } catch (Exception e) {
            Log.e(TAG,"Error in onReceivePassword",e);
        }
    }

    //Event on check password in ws (to send available password)
    public void onCheckPassword(JSONObject data) {
        Log.e(TAG,"onCheckPassword: "+data.toString());
        try {
            TaskExecutorManager.getInstance().submitPasswordT("checkpassword:chatId"+data.getLong("chatId")+":"+data.getLong("reqId"),
                    ()->{
                        sendPasswordChat(data.getLong("chatId"),data.getLong("reqId"),getPublicKeyFromHex(data.getString("publicKey"))).get();
                        return null;
                    }
            );

        } catch (Exception e) {
            Log.e(TAG,"Error in onReceivePassword",e);
        }
    }

    public static byte[] hexToBytes(String hex) {
        if (hex.length() % 2 != 0) {
            throw new IllegalArgumentException("Hex string must have even length");
        }
        int len = hex.length();
        byte[] data = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(hex.charAt(i), 16);
            int lo = Character.digit(hex.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException(
                        "Invalid hex character at position " + i + " or " + (i + 1)
                );
            }
            data[i / 2] = (byte) ((hi << 4) + lo);
        }
        return data;
    }

    public static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
