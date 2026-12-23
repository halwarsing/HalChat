package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.net.ConnectivityManager;
import android.util.Log;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/* netMode - альтернативная работа сети (SharedPreferences HalChatApp, выбирается в профиле)
0 - автоматически: RELAY, когда HalChat напрямую недоступен, а релей доступен (белые списки, блокировка)
1 - всегда RELAY
2 - всегда напрямую
*/

/**
 * Выбор пути до серверов: напрямую (обычный режим) или через релей Yandex Cloud Function
 * (ограниченный мобильный интернет). Режим общий на всё приложение.
 * Автоматически: HalChat напрямую не ответил дважды подряд (вторая проверка с долгим таймаутом) или ответил,
 * но не отдал файл проверки целиком (оператор подвешивает большие ответы), а релей ответил - RELAY.
 * В RELAY прямой путь перепроверяется раз в 30 с и сразу при смене сети
 */
public final class NetRoute {
    private static final String TAG="NetRoute";

    public static final String RELAY_URL="https://functions.yandexcloud.net/d4elqlokdn6lk7irq0vj";
    public static final boolean IGNORE_PUSH=false;

    public static final int MODE_AUTO=0;
    public static final int MODE_RELAY=1;
    public static final int MODE_DIRECT=2;
    private static final String KEY_MODE="netMode";

    private static final String DIRECT_PROBE_URL="https://halchat.halwarsing.net/robots.txt";
    private static final String RELAY_PROBE_URL=RELAY_URL+"?ping=1";
    //~95 КБ: больше, чем оператор пропускает до зависания соединения (~16 КБ)
    private static final String FILE_PROBE_URL="https://halchat.halwarsing.net/test-forever.ico";
    //Файл прошёл - не скачиваем снова столько времени (частые неудачи запросов на плохой сети не тратят трафик)
    private static final long FILE_PROBE_GAP_MS=60_000;

    //После смены сети: если за это время не было ни одного успешного прямого запроса - проверка
    private static final long NETWORK_WATCHDOG_MS=8_000;
    //Пока HalChat напрямую недоступен, а режим не включён - повторная проверка
    private static final long DOWN_RECHECK_MS=10_000;
    private static final long MIN_CHECK_GAP_MS=5_000;
    private static final long DIRECT_RECHECK_MS=30_000;

    //262144 - 256 КБ, больше функция не принимает
    public static final long RELAY_MAX_UPLOAD=262_144;

    private static final Map<String,String> HOSTS=new HashMap<>();
    static {
        HOSTS.put("halchat.halwarsing.net","hc");
        HOSTS.put("halwarsing.net","hn");
        HOSTS.put("haldrive.halwarsing.net","hd");
    }

    private static volatile int mode=MODE_AUTO;
    private static volatile boolean relay=false;
    private static volatile ConnectivityManager cm;
    //Начало недоступности HalChat напрямую, 0 - доступен
    private static volatile long downSince=0;
    private static volatile long lastCheck=0;
    private static volatile long lastDirectCheck=0;
    private static volatile long networkSince=0;
    private static volatile long lastDirectOk=0;
    private static volatile long lastDirectFail=0;
    private static volatile long lastFileOk=0;
    private static final AtomicBoolean checking=new AtomicBoolean(false);
    private static final List<Runnable> listeners=new CopyOnWriteArrayList<>();
    private static final ScheduledExecutorService checker=Executors.newSingleThreadScheduledExecutor();
    private static final ExecutorService probePool=Executors.newFixedThreadPool(2);
    private static ScheduledFuture<?> pendingCheck;

    //Клиент для проверок: без RelayInterceptor, без редиректов (хватает любого ответа)
    private static final OkHttpClient probeClient=new OkHttpClient.Builder()
            .connectTimeout(5,TimeUnit.SECONDS)
            .readTimeout(5,TimeUnit.SECONDS)
            .callTimeout(6,TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build();
    //Подтверждение недоступности HalChat и проверка релея: перегруженная мобильная сеть отвечает медленно,
    //холодный старт функции тоже занимает секунды
    private static final OkHttpClient longProbeClient=probeClient.newBuilder()
            .connectTimeout(10,TimeUnit.SECONDS)
            .readTimeout(10,TimeUnit.SECONDS)
            .callTimeout(12,TimeUnit.SECONDS)
            .build();
    //Файл проверки: readTimeout ловит зависшее соединение, callTimeout ограничивает всю загрузку
    private static final OkHttpClient fileProbeClient=probeClient.newBuilder()
            .connectTimeout(10,TimeUnit.SECONDS)
            .readTimeout(8,TimeUnit.SECONDS)
            .callTimeout(20,TimeUnit.SECONDS)
            .build();

    private NetRoute() {}

    /**
     * Вызывать из HalChatApp.onCreate: читает выбранный режим, нужен ConnectivityManager
     *
     * @param context Контекст
     * @return void
     */
    public static void init(Context context) {
        cm=(ConnectivityManager)context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        mode=context.getSharedPreferences(HalChatApp.PREFS_APP,Context.MODE_PRIVATE).getInt(KEY_MODE,MODE_AUTO);
        relay=mode==MODE_RELAY;
        if(relay)Log.w(TAG,"Switched to RELAY (mode)");
    }

    public static boolean isRelay() {
        return relay;
    }

    /** @return MODE_AUTO, MODE_RELAY или MODE_DIRECT */
    public static int getMode() {
        return mode;
    }

    /**
     * Сохраняет и применяет режим из настроек. MODE_AUTO сразу запускает проверку
     *
     * @param context Контекст
     * @param value MODE_AUTO, MODE_RELAY или MODE_DIRECT
     * @return void
     */
    public static void setMode(Context context,int value) {
        context.getSharedPreferences(HalChatApp.PREFS_APP,Context.MODE_PRIVATE).edit().putInt(KEY_MODE,value).apply();
        mode=value;
        Log.w(TAG,"Mode "+value);
        if(value==MODE_AUTO) {
            if(!relay)downSince=System.currentTimeMillis();
            lastCheck=0;
            check();
        } else {
            setRelay(value==MODE_RELAY);
        }
    }

    public static boolean isKnownHost(String host) {
        return HOSTS.containsKey(host);
    }

    /**
     * Нельзя ли сейчас отправить на сервер тело такого размера (загрузка файла)
     *
     * @param size Размер в байтах, -1 если неизвестен
     * @return true - режим RELAY и размер больше RELAY_MAX_UPLOAD
     */
    public static boolean isUploadBlocked(long size) {
        return relay&&size>RELAY_MAX_UPLOAD;
    }

    /** Вызывается при смене режима (из фонового потока) */
    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    /** https://halchat.halwarsing.net/api?req=x → https://functions.yandexcloud.net/ID?h=hc&p=/api&req=x */
    public static HttpUrl rewrite(HttpUrl url) {
        if(!relay)return url;
        String key=HOSTS.get(url.host());
        if(key==null)return url;
        HttpUrl.Builder b=HttpUrl.parse(RELAY_URL).newBuilder()
                .addQueryParameter("h",key)
                .addQueryParameter("p",url.encodedPath());
        for(String name:url.queryParameterNames()) {
            for(String value:url.queryParameterValues(name)) {
                b.addQueryParameter(name,value);
            }
        }
        return b.build();
    }

    /** То же для старых мест на HttpsURLConnection */
    public static String rewrite(String url) {
        if(!relay)return url;
        HttpUrl parsed=HttpUrl.parse(url);
        return parsed==null?url:rewrite(parsed).toString();
    }

    /**
     * Результат прямого запроса к нашим серверам (REST или WebSocket). Первая же неудача запускает проверку
     *
     * @param ok Успешен ли запрос
     * @return void
     */
    public static void reportDirect(boolean ok) {
        if(ok) {
            markDirectOk();
            return;
        }
        lastDirectFail=System.currentTimeMillis();
        if(relay||mode!=MODE_AUTO)return;
        if(downSince==0)downSince=System.currentTimeMillis();
        check();
    }

    /**
     * Нет ли связи с HalChat: телефон без сети либо WebSocket закрыт и последний запрос не прошёл. В режиме RELAY - всегда false
     *
     * @param isWsReady Подключён ли WebSocket HalChat
     * @return true - связи нет
     */
    public static boolean isOffline(boolean isWsReady) {
        if(relay)return false;
        ConnectivityManager c=cm;
        if(c!=null&&c.getActiveNetwork()==null)return true;
        return !isWsReady&&lastDirectFail>lastDirectOk;
    }

    /** Вызывать периодически (опрос HalChatPoll, запросы через релей): пора ли вернуться на прямой путь */
    public static void maybeRecheckDirect() {
        if(relay&&mode==MODE_AUTO&&System.currentTimeMillis()-lastDirectCheck>=DIRECT_RECHECK_MS)check();
    }

    /**
     * Сеть сменилась (Wi-Fi ↔ мобильная, VPN). В RELAY сразу проверяем прямой путь, иначе через NETWORK_WATCHDOG_MS
     * без успешного прямого запроса - проверка. Сразу после смены сеть бывает не готова, поэтому сторож и в RELAY
     *
     * @return void
     */
    public static void onNetworkChanged() {
        long now=System.currentTimeMillis();
        networkSince=now;
        downSince=now;
        lastFileOk=0; //в новой сети файл проверки скачиваем заново
        if(mode!=MODE_AUTO)return;
        lastCheck=0;
        if(relay)check();
        checker.schedule(()->{
            if(relay||lastDirectOk<networkSince)check();
        },NETWORK_WATCHDOG_MS,TimeUnit.MILLISECONDS);
    }

    private static void markDirectOk() {
        lastDirectOk=System.currentTimeMillis();
        downSince=0;
    }

    private static void check() {
        long now=System.currentTimeMillis();
        if(mode!=MODE_AUTO||now-lastCheck<MIN_CHECK_GAP_MS||!checking.compareAndSet(false,true))return;
        lastCheck=now;
        checker.execute(()->{
            try {
                if(relay) {
                    recheckDirect();
                } else {
                    assess();
                }
            } catch(Exception e) {
                Log.e(TAG,"check",e);
            } finally {
                checking.set(false);
            }
        });
    }

    /** В RELAY: HalChat снова доступен напрямую - возвращаемся */
    private static void recheckDirect() {
        lastDirectCheck=System.currentTimeMillis();
        //Тот же критерий, что в assess, иначе при зависании больших ответов режим переключался бы туда-обратно
        if(probe(probeClient,DIRECT_PROBE_URL,false)&&probeFileIfDue()) {
            markDirectOk();
            setAutoRelay(false);
        }
    }

    /**
     * Нужен ли RELAY. Прямой путь и релей проверяются параллельно, затем недоступность прямого пути подтверждается
     * второй проверкой с долгим таймаутом (не включаем режим из-за одного медленного ответа). Если HalChat отвечает,
     * скачиваем файл проверки: оператор может пропускать маленькие ответы и подвешивать большие. Не дольше ~30 с
     *
     * @return void
     */
    private static void assess() throws Exception {
        Future<Boolean> relayOk=probePool.submit(()->probe(longProbeClient,RELAY_PROBE_URL,true));
        boolean reachable=probe(probeClient,DIRECT_PROBE_URL,false)||probe(longProbeClient,DIRECT_PROBE_URL,false);
        if(reachable&&probeFileIfDue()) {
            markDirectOk();
            return;
        }
        if(downSince==0)downSince=System.currentTimeMillis();
        long since=downSince; //может обнулиться из другого потока (пришёл успешный запрос)
        Log.w(TAG,(reachable?"HalChat answers, but large responses hang":"HalChat is unreachable directly")
                +(since==0?"":" for "+(System.currentTimeMillis()-since)/1000+" s"));
        if(relayOk.get()) {
            setAutoRelay(true);
            return;
        }
        //Нет ни прямого пути, ни релея (сети нет или она ещё не готова): пробуем снова, пока есть активная сеть
        Log.w(TAG,"Relay is unreachable too");
        ConnectivityManager c=cm;
        if(c!=null&&c.getActiveNetwork()!=null)scheduleCheck(DOWN_RECHECK_MS);
    }

    private static synchronized void scheduleCheck(long delayMs) {
        if(pendingCheck!=null)pendingCheck.cancel(false);
        pendingCheck=checker.schedule(NetRoute::check,delayMs,TimeUnit.MILLISECONDS);
    }

    /**
     * Проверка доступности адреса
     *
     * @param client Клиент (обычный или с долгими таймаутами)
     * @param url Адрес
     * @param needOk true - нужен ответ 2xx (релей), false - хватит любого HTTP-ответа: белый список не отвечает совсем,
     *               а 3xx/404/5xx значат, что сервер достижим (robots.txt может и не быть)
     * @return Доступен ли
     */
    private static boolean probe(OkHttpClient client,String url,boolean needOk) {
        try(Response r=client.newCall(new Request.Builder().url(url).get().build()).execute()) {
            Log.d(TAG,"probe "+url+" → "+r.code());
            return !needOk||r.isSuccessful();
        } catch(IOException e) {
            Log.d(TAG,"probe "+url+" failed: "+e);
            return false;
        }
    }

    /**
     * Скачивает файл проверки целиком, если он не проходил последние FILE_PROBE_GAP_MS
     *
     * @return true - файл скачан (или недавно скачивался), либо сервер ответил не 2xx: файла нет, по нему не судим
     */
    private static boolean probeFileIfDue() {
        if(System.currentTimeMillis()-lastFileOk<FILE_PROBE_GAP_MS)return true;
        try(Response r=fileProbeClient.newCall(new Request.Builder().url(FILE_PROBE_URL).get().build()).execute()) {
            if(!r.isSuccessful()) {
                Log.w(TAG,"probe file → "+r.code()+": hanging of large responses is not checked");
                return true;
            }
            int size=r.body()!=null?r.body().bytes().length:0;
            Log.d(TAG,"probe file → "+size+" bytes");
            lastFileOk=System.currentTimeMillis();
            return true;
        } catch(IOException e) {
            Log.d(TAG,"probe file failed: "+e);
            return false;
        }
    }

    //Решение автоматической проверки: пока она шла, пользователь мог выбрать режим вручную
    private static void setAutoRelay(boolean value) {
        if(mode==MODE_AUTO)setRelay(value);
    }

    private static void setRelay(boolean value) {
        if(relay==value)return;
        relay=value;
        Log.w(TAG,value?"Switched to RELAY":"Switched back to DIRECT");
        for(Runnable r:listeners) {
            try {
                r.run();
            } catch(Exception e) {
                Log.e(TAG,"listener",e);
            }
        }
    }
}
