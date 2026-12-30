package halwarsing.net.halchatandroid.main;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import halwarsing.net.halchatandroid.type.HCChat;
import halwarsing.net.halchatandroid.type.HCMessage;

//HalChatHistory: история мест чата страницами по 100 - последние при входе, старше при прокрутке, дыры в истории (messageGaps) докачиваются в фоне от новых к старым
public class HalChatHistory {
    private static final String TAG="HCAHISTORY";
    protected static final int PAGE=100;
    //Сколько запросов в дыру делает прокрутка, прежде чем показать то, что есть
    private static final int PREPARE_STEPS=3;
    //Запросов фоновой догрузки сразу: к серверу их пускают 16 (HalChat), открытый чат за фоном в очереди не стоит
    private static final int HEAD_THREADS=4;
    private static final long[] HEAD_RETRY_DELAYS_MS={3000,10000,30000};

    private final SQLiteDatabase db;
    private final HalChat hc;
    //Место => последний запрос по нему: запросы одного места идут по очереди (фон и прокрутка не качают одну дыру дважды)
    private final ConcurrentHashMap<String,CompletableFuture<Integer>> placeLoads=new ConcurrentHashMap<>();
    private final AtomicBoolean isFillingAll=new AtomicBoolean(false);
    private final Handler retryHandler=new Handler(Looper.getMainLooper());

    //Место фоновой догрузки. serverTime - время последнего сообщения на сервере (0 - неизвестно), newest - последнее сохранённое (-1 - нет)
    private static class Head {
        final HCChat chat;
        final long space;
        final long serverTime;
        final long newest;

        Head(HCChat chat,long space,long serverTime,long newest) {
            this.chat=chat;
            this.space=space;
            this.serverTime=serverTime;
            this.newest=newest;
        }
    }

    //Дыра в истории места: на сервере есть сообщения с uid в (afterId, beforeId), на устройстве нет
    protected static class Gap {
        final long uid;
        final long afterId;
        final long beforeId;

        Gap(long uid,long afterId,long beforeId) {
            this.uid=uid;
            this.afterId=afterId;
            this.beforeId=beforeId;
        }
    }

    public HalChatHistory(SQLiteDatabase db,HalChat hc) {
        this.db=db;
        this.hc=hc;
    }

    //REST API

    /**
     * Последние PAGE сообщений места с сервера (getMessages без start). Если страница полная, её первое сообщение новое
     * для устройства, а ниже есть сохранённые - между ними дыра: запоминается и докачивается отдельно (fillGaps)
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @param isNotify true - новые в список чатов и уведомления (фоновая догрузка), false - только в БД (место открыто, первая загрузка)
     * @return Future с количеством новых для устройства сообщений, -1 - ошибка
     */
    public CompletableFuture<Integer> syncHead(HCChat chat,long space,long comment,boolean isNotify) {
        return hc.chatGroupChats.getMessagesReq(placeParams(chat.chatUID,space,comment)).<CompletableFuture<Integer>>handle((res,error)->{
            JSONArray msgs=getMessages(res,error,"syncHead");
            if(msgs==null)return CompletableFuture.completedFuture(-1);
            if(space==0||!isNotify||!hasNewMessages(msgs))return CompletableFuture.completedFuture(storeHead(msgs,chat,space,comment,isNotify));
            //Позицию прочитанного пространства без WS знает только getTree: без неё уведомления пришли бы и о прочитанном на другом устройстве
            return hc.chatSpaces.loadTree(chat.chatUID).thenApply(ok->storeHead(msgs,chat,space,comment,true));
        }).thenCompose(future->future);
    }

    /**
     * Сохраняет последнюю страницу места (syncHead) и дыру под ней
     *
     * @param msgs Ответ getMessages, от новых к старым
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @param isNotify true - новые в список чатов и уведомления
     * @return Количество новых для устройства сообщений, -1 - ошибка записи
     */
    private int storeHead(JSONArray msgs,HCChat chat,long space,long comment,boolean isNotify) {
        if(msgs.length()==0) {
            setHistoryEnd(chat.chatUID,space,comment);
            return 0;
        }
        long min=getEdgeUid(msgs,false);
        //До вставки: после неё не отличить, было ли первое сообщение страницы на устройстве
        boolean isMinNew=!hc.chatGroupChats.hasStoredMessageById(min);
        long below=getStoredEdge(chat.chatUID,space,comment,min,false);
        //Сервер отдаёт от новых к старым, в БД и уведомления - по порядку
        int inserted=hc.chatGroupChats.insertMessagesBatch(reverse(msgs),chat,isNotify,isNotify);
        if(space!=0&&isNotify&&inserted>0)hc.chatSpaces.onMissedMessages(chat.chatUID,space);
        if(msgs.length()<PAGE) {
            setHistoryEnd(chat.chatUID,space,comment);
        } else if(isMinNew&&below>0) {
            addGap(chat.chatUID,space,comment,below,min);
        }
        return inserted;
    }

    private boolean hasNewMessages(JSONArray msgs) {
        for(int i=0;i<msgs.length();i++)if(!hc.chatGroupChats.hasStoredMessageById(msgs.optJSONObject(i).optLong("uid")))return true;
        return false;
    }

    /**
     * Следующие PAGE сообщений старше первого сохранённого в месте (прокрутка вверх, когда в БД кончилось).
     * Пространства грузят старые через HalChatSpaces.loadMessages
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @return Future с количеством полученных сообщений (PAGE - есть ещё), -1 - ошибка
     */
    public CompletableFuture<Integer> loadOlder(HCChat chat,long space,long comment) {
        return runForPlace(placeKey(chat.chatUID,space,comment),()->{
            JSONObject p=placeParams(chat.chatUID,space,comment);
            long first=getStoredEdge(chat.chatUID,space,comment,Long.MAX_VALUE,true);
            if(first>0)put(p,"start",first);
            return hc.chatGroupChats.getMessagesReq(p).handle((res,error)->{
                JSONArray msgs=getMessages(res,error,"loadOlder");
                if(msgs==null)return -1;
                hc.chatGroupChats.insertMessagesBatch(msgs,chat,false,false);
                if(msgs.length()<PAGE)setHistoryEnd(chat.chatUID,space,comment);
                return msgs.length();
            });
        });
    }

    /**
     * Один запрос в дыру: сверху (PAGE старше beforeId) или снизу (PAGE новее afterId). В открытый чат и уведомления не идёт,
     * экран берёт эти сообщения из БД при прокрутке
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @param gapUid uid дыры (перечитывается перед запросом: пока ждали очереди, её могли закрыть)
     * @param fromTop true - сверху (к старым), false - снизу (к новым)
     * @return Future: 1 - дыра ещё есть, 0 - закрыта или её уже нет, -1 - ошибка сети
     */
    public CompletableFuture<Integer> fillGapStep(HCChat chat,long space,long comment,long gapUid,boolean fromTop) {
        return runForPlace(placeKey(chat.chatUID,space,comment),()->{
            Gap gap=getGap(gapUid);
            if(gap==null)return CompletableFuture.completedFuture(0);
            JSONObject p=placeParams(chat.chatUID,space,comment);
            put(p,"start",fromTop?gap.beforeId:gap.afterId);
            if(!fromTop)put(p,"isNew","1");
            return hc.chatGroupChats.getMessagesReq(p).handle((res,error)->{
                JSONArray msgs=getMessages(res,error,"fillGapStep");
                if(msgs==null)return -1;
                hc.chatGroupChats.insertMessagesBatch(msgs,chat,false,false);
                boolean isClosed;
                if(fromTop) {
                    long min=getEdgeUid(msgs,false);
                    isClosed=msgs.length()<PAGE||min<=gap.afterId;
                    if(!isClosed)updateGap(gap.uid,"beforeId",min);
                } else {
                    long max=getEdgeUid(msgs,true);
                    isClosed=msgs.length()<PAGE||max>=gap.beforeId;
                    if(!isClosed)updateGap(gap.uid,"afterId",max);
                }
                if(isClosed)deleteGap(gap.uid);
                return isClosed?0:1;
            });
        });
    }

    //Background

    /**
     * Фоновая догрузка после запуска, появления сети и push: последние страницы основного чата каждого чата с паролем
     * и пространств, где уже есть сообщения. Сначала чаты с самыми новыми сообщениями, пространства в конце.
     * Дыры после этого докачиваются в фоне (fillAllGaps), Future их не ждёт
     *
     * @return Future, завершается, когда все последние страницы загружены (ошибки чатов только в лог)
     */
    protected CompletableFuture<Void> syncAllHeads() {
        //Новый проход и так берёт все чаты
        retryHandler.removeCallbacksAndMessages(null);
        List<Head> heads=new ArrayList<>();
        List<Head> spaces=new ArrayList<>();
        Cursor chatCur=db.rawQuery("SELECT * FROM `groupChats` WHERE `isDelete`=0 AND `password`!='-1'",null);
        try {
            while(chatCur.moveToNext()) {
                HCChat chat=HalChatGroupChats.getChatFromCursor(chatCur);
                if(chat==null)continue;
                heads.add(new Head(chat,0,hc.chatGroupChats.getServerLastTime(chat.chatUID),getStoredEdge(chat.chatUID,0,-1,Long.MAX_VALUE,false)));
                for(long space:getSpacesWithMessages(chat.chatUID))spaces.add(new Head(chat,space,0,-1));
            }
        } catch (Exception e) {
            Log.e(TAG,"syncAllHeads",e);
        } finally {
            chatCur.close();
        }
        heads.sort(Comparator.comparingLong((Head h)->h.serverTime).thenComparingLong(h->h.newest).reversed());
        heads.addAll(spaces);
        return loadHeads(heads,0);
    }

    /**
     * Загружает последние страницы по HEAD_THREADS сразу. Не загрузившиеся повторяются через HEAD_RETRY_DELAYS_MS, Future повторы не ждёт
     *
     * @param heads Места в порядке загрузки
     * @param attempt Номер попытки, с 0
     * @return Future, завершается, когда по каждому месту был ответ или ошибка
     */
    private CompletableFuture<Void> loadHeads(List<Head> heads,int attempt) {
        Queue<Head> queue=new ConcurrentLinkedQueue<>(heads);
        Queue<Head> failed=new ConcurrentLinkedQueue<>();
        CompletableFuture<?>[] workers=new CompletableFuture<?>[HEAD_THREADS];
        for(int i=0;i<HEAD_THREADS;i++)workers[i]=loadNextHead(queue,failed);
        return CompletableFuture.allOf(workers).whenComplete((v,error)->{
            if(!failed.isEmpty())scheduleHeadsRetry(new ArrayList<>(failed),attempt);
            fillAllGaps();
        });
    }

    private CompletableFuture<Void> loadNextHead(Queue<Head> queue,Queue<Head> failed) {
        Head head=queue.poll();
        if(head==null)return CompletableFuture.completedFuture(null);
        //Первая загрузка чата не уведомляет о всей истории. Пространства здесь только те, где сообщения уже есть
        return syncHead(head.chat,head.space,-1,head.space!=0||head.newest>0).exceptionally(error->{
            Log.e(TAG,"loadNextHead",error);
            return -1;
        }).thenCompose(count->{
            if(count<0)failed.add(head);
            return loadNextHead(queue,failed);
        });
    }

    private void scheduleHeadsRetry(List<Head> failed,int attempt) {
        if(attempt>=HEAD_RETRY_DELAYS_MS.length)return;
        Log.w(TAG,"Не загрузилось мест: "+failed.size()+", повтор через "+HEAD_RETRY_DELAYS_MS[attempt]+" мс");
        retryHandler.postDelayed(()->TaskExecutorManager.getInstance().submitAPI("headsRetry",()->{
            loadHeads(failed,attempt+1);
            return null;
        }),HEAD_RETRY_DELAYS_MS[attempt]);
    }

    /**
     * Докачивает все дыры лент (основной чат и пространства) по очереди, от новых к старым. Дыры комментариев - только когда они открыты
     *
     * @return void
     */
    public void fillAllGaps() {
        if(!isFillingAll.compareAndSet(false,true))return;
        List<long[]> places=new ArrayList<>();
        Cursor cur=db.rawQuery("SELECT DISTINCT `chatId`,`fromSpace` FROM `messageGaps` WHERE `commentMsg`=-1",null);
        while(cur.moveToNext())places.add(new long[]{cur.getLong(0),cur.getLong(1)});
        cur.close();

        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        for(long[] place:places) {
            chain=chain.thenCompose(v->{
                HCChat chat=hc.chatGroupChats.getChatInfo(place[0]);
                if(chat==null||!hc.chatGroupChats.hasPasswordChat(place[0]))return CompletableFuture.completedFuture(null);
                return fillGaps(chat,place[1],-1);
            });
        }
        chain.whenComplete((v,error)->{
            isFillingAll.set(false);
            if(error!=null)Log.e(TAG,"fillAllGaps",error);
        });
    }

    /**
     * Докачивает дыры одного места сверху вниз, пока они есть. Ошибка сети - останавливается (продолжит следующая догрузка)
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @return Future, завершается, когда дыр нет или сеть упала
     */
    public CompletableFuture<Void> fillGaps(HCChat chat,long space,long comment) {
        Gap gap=getGapBelow(chat.chatUID,space,comment,Long.MAX_VALUE);
        if(gap==null)return CompletableFuture.completedFuture(null);
        return fillGapsFrom(chat,space,comment,gap.uid).thenRun(()->{
            //Непрочитанные в списке считаются по БД: строка обновляется один раз после докачки, а не на каждый запрос
            if(space==0&&comment==-1)hc.chatGroupChats.notifyChatListUpdated(chat.chatUID);
        });
    }

    private CompletableFuture<Void> fillGapsFrom(HCChat chat,long space,long comment,long gapUid) {
        return fillGapStep(chat,space,comment,gapUid,true).thenCompose(r->{
            Gap next=r<0?null:getGapBelow(chat.chatUID,space,comment,Long.MAX_VALUE);
            return next==null?CompletableFuture.<Void>completedFuture(null):fillGapsFrom(chat,space,comment,next.uid);
        });
    }

    //Debug

    /**
     * Сверка истории места с сервером (отладка): uid с сервера от последнего до первого сохранённого на устройстве
     * против сохранённых. Только чтение (noRead), по 1000 за запрос. Ждёт сеть - вызывать не из UI-потока
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @return Текст отчёта: сколько на сервере и на устройстве, чего не хватает (и сколько из этого в известных дырах), лишнее
     */
    public String verifyPlace(HCChat chat,long space,long comment) {
        long first=getStoredEdge(chat.chatUID,space,comment,Long.MAX_VALUE,true);
        if(first<=0)return "На устройстве нет сообщений этого места";
        //Новее последнего сохранённого - ещё не пришли, это не пропуск
        long last=getNewestStored(chat.chatUID,space,comment);
        TreeSet<Long> server=new TreeSet<>();
        long start=-1;
        while(true) {
            JSONObject p=placeParams(chat.chatUID,space,comment);
            put(p,"limit",1000);
            if(start>0)put(p,"start",start);
            JSONArray msgs;
            try {
                msgs=getMessages(hc.chatGroupChats.getMessagesReq(p).get(),null,"verifyPlace");
            } catch (Exception e) {
                msgs=null;
            }
            if(msgs==null)return "Нет связи с сервером";
            for(int i=0;i<msgs.length();i++) {
                long uid=msgs.optJSONObject(i).optLong("uid");
                if(uid>=first&&uid<=last)server.add(uid);
            }
            if(msgs.length()<1000)break;
            start=getEdgeUid(msgs,false);
            if(start<=first)break;
        }

        TreeSet<Long> local=new TreeSet<>();
        Cursor cur=db.rawQuery("SELECT `msgId` FROM `groupChatsMessages` WHERE `chatId`=? AND "+HalChatGroupChats.placeWhere(space,comment)+" AND `isDelete`=0 AND `msgId`>=?",
                new String[]{String.valueOf(chat.chatUID),String.valueOf(first)});
        while(cur.moveToNext())local.add(cur.getLong(0));
        cur.close();

        List<Gap> gaps=new ArrayList<>();
        cur=db.rawQuery("SELECT * FROM `messageGaps` WHERE "+gapPlaceWhere(chat.chatUID,space,comment),null);
        while(cur.moveToNext())gaps.add(new Gap(cur.getLong(cur.getColumnIndexOrThrow("uid")),cur.getLong(cur.getColumnIndexOrThrow("afterId")),cur.getLong(cur.getColumnIndexOrThrow("beforeId"))));
        cur.close();

        List<Long> missing=new ArrayList<>();
        int inGaps=0;
        for(long uid:server) {
            if(local.contains(uid))continue;
            missing.add(uid);
            for(Gap g:gaps)if(uid>g.afterId&&uid<g.beforeId){inGaps++;break;}
        }
        int extra=0;
        for(long uid:local)if(!server.contains(uid))extra++;

        Log.d(TAG,"verifyPlace "+chat.chatUID+"/"+space+"/"+comment+": missing "+missing+", gaps "+gaps.size());
        return "Сервер: "+server.size()+" (uid "+first+".."+last+")\n"
                +"На устройстве: "+local.size()+"\n"
                +"Не хватает: "+missing.size()+(missing.isEmpty()?"":" (в известных дырах: "+inGaps+", вне дыр: "+(missing.size()-inGaps)+")")+"\n"
                +"Лишних (удалены на сервере?): "+extra+"\n"
                +"Дыр сейчас: "+gaps.size()
                +(missing.isEmpty()?"":"\nПервые пропущенные: "+missing.subList(0,Math.min(10,missing.size())));
    }

    //Pages (вызываются не из UI-потока: ждут сеть)

    /**
     * Перед чтением из БД страницы старше msgId: если ниже дыра и до неё меньше PAGE сохранённых - докачивает её сверху
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @param msgId Первое показанное сообщение (Long.MAX_VALUE - с самого низа)
     * @return Дыра, оставшаяся ниже msgId (страницу обрезать clipOlder), или null
     */
    public Gap prepareOlderPage(HCChat chat,long space,long comment,long msgId) {
        for(int i=0;i<PREPARE_STEPS;i++) {
            Gap gap=getGapBelow(chat.chatUID,space,comment,msgId);
            if(gap==null||countStored(chat.chatUID,space,comment,gap.beforeId-1,msgId)>=PAGE)break;
            if(await(fillGapStep(chat,space,comment,gap.uid,true))<0)break;
        }
        return getGapBelow(chat.chatUID,space,comment,msgId);
    }

    /**
     * Перед чтением из БД страницы новее msgId: если выше дыра и до неё меньше PAGE сохранённых - докачивает её снизу
     *
     * @param chat Чат
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @param msgId Последнее показанное сообщение
     * @return Дыра, оставшаяся выше msgId (страницу обрезать clipNewer), или null
     */
    public Gap prepareNewerPage(HCChat chat,long space,long comment,long msgId) {
        for(int i=0;i<PREPARE_STEPS;i++) {
            Gap gap=getGapAbove(chat.chatUID,space,comment,msgId);
            if(gap==null||countStored(chat.chatUID,space,comment,msgId,gap.afterId+1)>=PAGE)break;
            if(await(fillGapStep(chat,space,comment,gap.uid,false))<0)break;
        }
        return getGapAbove(chat.chatUID,space,comment,msgId);
    }

    /**
     * Убирает из страницы старых сообщения ниже дыры: показ идёт без пропусков, ниже докачается при прокрутке
     *
     * @param page Страница из БД
     * @param gap Дыра ниже показанного или null
     * @return Та же страница без сообщений ниже дыры
     */
    public static List<HCMessage> clipOlder(List<HCMessage> page,Gap gap) {
        if(gap!=null)page.removeIf(m->m.msgId<gap.beforeId);
        return page;
    }

    /**
     * Убирает из страницы новых сообщения выше дыры
     *
     * @param page Страница из БД
     * @param gap Дыра выше показанного или null
     * @return Та же страница без сообщений выше дыры
     */
    public static List<HCMessage> clipNewer(List<HCMessage> page,Gap gap) {
        if(gap!=null)page.removeIf(m->m.msgId>gap.afterId);
        return page;
    }

    //Gaps (БД)

    /**
     * Ближайшая дыра ниже msgId (вся ниже: beforeId ≤ msgId)
     *
     * @param chatId UID чата
     * @param space uid пространства
     * @param comment id поста, -1 - лента
     * @param msgId Граница (Long.MAX_VALUE - самая верхняя дыра места)
     * @return Дыра или null
     */
    public Gap getGapBelow(long chatId,long space,long comment,long msgId) {
        return queryGap("SELECT * FROM `messageGaps` WHERE "+gapPlaceWhere(chatId,space,comment)+" AND `beforeId`<=? ORDER BY `beforeId` DESC LIMIT 1",msgId);
    }

    /**
     * Ближайшая дыра выше msgId (вся выше: afterId ≥ msgId)
     *
     * @param chatId UID чата
     * @param space uid пространства
     * @param comment id поста, -1 - лента
     * @param msgId Граница
     * @return Дыра или null
     */
    public Gap getGapAbove(long chatId,long space,long comment,long msgId) {
        return queryGap("SELECT * FROM `messageGaps` WHERE "+gapPlaceWhere(chatId,space,comment)+" AND `afterId`>=? ORDER BY `afterId` ASC LIMIT 1",msgId);
    }

    private Gap getGap(long uid) {
        return queryGap("SELECT * FROM `messageGaps` WHERE `uid`=? LIMIT 1",uid);
    }

    private Gap queryGap(String sql,long arg) {
        Cursor cur=db.rawQuery(sql,new String[]{String.valueOf(arg)});
        Gap out=cur.moveToFirst()?new Gap(cur.getLong(cur.getColumnIndexOrThrow("uid")),cur.getLong(cur.getColumnIndexOrThrow("afterId")),cur.getLong(cur.getColumnIndexOrThrow("beforeId"))):null;
        cur.close();
        return out;
    }

    private void addGap(long chatId,long space,long comment,long afterId,long beforeId) {
        db.execSQL("INSERT INTO `messageGaps` (`chatId`,`fromSpace`,`commentMsg`,`afterId`,`beforeId`) VALUES (?,?,?,?,?)",
                new String[]{String.valueOf(chatId),String.valueOf(space),String.valueOf(comment),String.valueOf(afterId),String.valueOf(beforeId)});
        Log.d(TAG,"Дыра в истории "+chatId+"/"+space+"/"+comment+": "+afterId+".."+beforeId);
    }

    //column - afterId или beforeId (только из этого класса)
    private void updateGap(long uid,String column,long value) {
        db.execSQL("UPDATE `messageGaps` SET `"+column+"`=? WHERE `uid`=?",new String[]{String.valueOf(value),String.valueOf(uid)});
    }

    private void deleteGap(long uid) {
        db.execSQL("DELETE FROM `messageGaps` WHERE `uid`=?",new String[]{String.valueOf(uid)});
    }

    //Комментарии поста лежат в его пространстве, commentMsg уникален в чате - как placeWhere у сообщений
    private static String gapPlaceWhere(long chatId,long space,long comment) {
        if(comment!=-1)return "`chatId`="+chatId+" AND `commentMsg`="+comment;
        return "`chatId`="+chatId+" AND `fromSpace`="+space+" AND `commentMsg`=-1";
    }

    //Messages (БД)

    /**
     * Ближайшее сохранённое сообщение места ниже границы или первое в месте (удалённые тоже: сервер их не отдаёт, но место они занимали)
     *
     * @param chatId UID чата
     * @param space uid пространства
     * @param comment id поста, -1 - лента
     * @param limit Граница (Long.MAX_VALUE - без границы)
     * @param isFirst true - первое сообщение места, false - последнее ниже границы
     * @return msgId или -1
     */
    private long getStoredEdge(long chatId,long space,long comment,long limit,boolean isFirst) {
        Cursor cur=db.rawQuery("SELECT IFNULL("+(isFirst?"MIN":"MAX")+"(`msgId`),-1) FROM `groupChatsMessages` WHERE `chatId`=? AND "+HalChatGroupChats.placeWhere(space,comment)+" AND `msgId`>0 AND `msgId`<?",
                new String[]{String.valueOf(chatId),String.valueOf(limit)});
        long out=cur.moveToFirst()?cur.getLong(0):-1;
        cur.close();
        return out;
    }

    /**
     * Последнее сохранённое сообщение места (экран сверяет с показанным)
     *
     * @param chatId UID чата
     * @param space uid пространства
     * @param comment id поста, -1 - лента
     * @return msgId или -1
     */
    public long getNewestStored(long chatId,long space,long comment) {
        Cursor cur=db.rawQuery("SELECT IFNULL(MAX(`msgId`),-1) FROM `groupChatsMessages` WHERE `chatId`=? AND "+HalChatGroupChats.placeWhere(space,comment)+" AND `isDelete`=0",
                new String[]{String.valueOf(chatId)});
        long out=cur.moveToFirst()?cur.getLong(0):-1;
        cur.close();
        return out;
    }

    //Сохранённые (не удалённые) сообщения места с msgId в (from, to)
    private int countStored(long chatId,long space,long comment,long from,long to) {
        Cursor cur=db.rawQuery("SELECT COUNT(*) FROM `groupChatsMessages` WHERE `chatId`=? AND "+HalChatGroupChats.placeWhere(space,comment)+" AND `isDelete`=0 AND `msgId`>? AND `msgId`<?",
                new String[]{String.valueOf(chatId),String.valueOf(from),String.valueOf(to)});
        int out=cur.moveToFirst()?cur.getInt(0):0;
        cur.close();
        return out;
    }

    //Текстовые пространства чата, где есть сохранённые сообщения (заходили или пришли по WS)
    private List<Long> getSpacesWithMessages(long chatId) {
        List<Long> out=new ArrayList<>();
        Cursor cur=db.rawQuery("SELECT DISTINCT m.`fromSpace` FROM `groupChatsMessages` m INNER JOIN `spaces` s ON s.`chatId`=m.`chatId` AND s.`spaceUid`=m.`fromSpace` AND s.`type`=0" +
                " WHERE m.`chatId`=? AND m.`fromSpace`!=0 AND m.`commentMsg`=-1",new String[]{String.valueOf(chatId)});
        while(cur.moveToNext())out.add(cur.getLong(0));
        cur.close();
        return out;
    }

    //Начало истории основного чата (groupChats.isEnd). У пространств и комментариев конец видит экран по пустой странице
    private void setHistoryEnd(long chatId,long space,long comment) {
        if(space!=0||comment!=-1)return;
        db.execSQL("UPDATE `groupChats` SET `isEnd`=1 WHERE `chatUID`=?",new String[]{String.valueOf(chatId)});
    }

    //Helpers

    /**
     * Запросы одного места по очереди: следующий начинается после предыдущего (его ошибка очередь не рвёт)
     *
     * @param key Место (placeKey)
     * @param load Запрос
     * @return Future этого запроса
     */
    private CompletableFuture<Integer> runForPlace(String key,Supplier<CompletableFuture<Integer>> load) {
        return placeLoads.compute(key,(k,cur)->cur==null||cur.isDone()?load.get():cur.handle((r,e)->0).thenCompose(v->load.get()));
    }

    private static String placeKey(long chatId,long space,long comment) {
        return chatId+":"+space+":"+comment;
    }

    //chatId и limit; spaceId - пространство (у комментариев - пространство поста), postId - комментарии
    private static JSONObject placeParams(long chatId,long space,long comment) {
        JSONObject p=new JSONObject();
        put(p,"chatId",chatId);
        put(p,"limit",PAGE);
        if(space!=0)put(p,"spaceId",String.valueOf(space));
        if(comment!=-1)put(p,"postId",String.valueOf(comment));
        return p;
    }

    private static void put(JSONObject p,String key,Object value) {
        try {
            p.put(key,value);
        } catch (JSONException e) {
            Log.e(TAG,"put "+key,e);
        }
    }

    private static JSONArray getMessages(JSONObject res,Throwable error,String label) {
        if(error!=null||res==null||res.optInt("errorCode",-1)!=0) {
            Log.e(TAG,label+": "+(error!=null?error:res));
            return null;
        }
        JSONArray msgs=res.optJSONArray("messages");
        return msgs==null?new JSONArray():msgs;
    }

    //Наибольший или наименьший uid в ответе getMessages
    private static long getEdgeUid(JSONArray msgs,boolean isMax) {
        long out=isMax?Long.MIN_VALUE:Long.MAX_VALUE;
        for(int i=0;i<msgs.length();i++) {
            long uid=msgs.optJSONObject(i).optLong("uid");
            out=isMax?Math.max(out,uid):Math.min(out,uid);
        }
        return out;
    }

    private static JSONArray reverse(JSONArray msgs) {
        JSONArray out=new JSONArray();
        for(int i=msgs.length()-1;i>=0;i--)out.put(msgs.opt(i));
        return out;
    }

    private static int await(CompletableFuture<Integer> future) {
        try {
            return future.get();
        } catch (Exception e) {
            Log.e(TAG,"await",e);
            return -1;
        }
    }
}
