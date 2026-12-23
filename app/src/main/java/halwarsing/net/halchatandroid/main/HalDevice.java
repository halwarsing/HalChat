package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.os.Build;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.R;
import okhttp3.Interceptor;
import okhttp3.Response;

//Устройство сеанса по User-Agent: сервер запоминает его при входе и отдаёт в getSessions
public final class HalDevice {
    //В заголовке допустим только ASCII, скобки и «;» разделяют части
    private static final String USER_AGENT="HalChat-Android ("+Build.MODEL.replaceAll("[^\\x20-\\x7E]|[();]","")+"; Android "+Build.VERSION.RELEASE.replaceAll("[^\\w.]","")+")";
    private static final Pattern APP=Pattern.compile("^HalChat-Android[^(]*\\(([^;]*);");
    //Порядок важен: User-Agent Android содержит Linux, iPhone и iPad - Mac OS, а почти все браузеры - Chrome и Safari
    private static final String[][] SYSTEMS={{"Android","Android"},{"iPhone","iPhone"},{"iPad","iPad"},{"Windows","Windows"},{"Mac OS","macOS"},{"Linux","Linux"}};
    private static final String[][] BROWSERS={{"YaBrowser","Яндекс Браузер"},{"Edg","Edge"},{"OPR","Opera"},{"Firefox","Firefox"},{"Chrome","Chrome"},{"Safari","Safari"}};

    public final String name,app;
    public final boolean isMobile;

    /**
     * Разбирает User-Agent сеанса
     *
     * @param context Контекст
     * @param userAgent User-Agent из getSessions
     */
    public HalDevice(Context context,String userAgent) {
        Matcher m=APP.matcher(userAgent);
        //okhttp - вход из HalChat Android до появления своего User-Agent
        if(m.find()||userAgent.startsWith("okhttp")) {
            name=userAgent.startsWith("okhttp")||m.group(1).trim().isEmpty()?"Android":m.group(1).trim();
            app=context.getString(R.string.dev_app_android);
            isMobile=true;
            return;
        }
        String system=find(SYSTEMS,userAgent),browser=find(BROWSERS,userAgent);
        if(browser==null)browser=context.getString(R.string.dev_app_unknown);
        name=system==null?browser:system+" · "+browser;
        app=context.getString(R.string.dev_app_web);
        isMobile="Android".equals(system)||"iPhone".equals(system)||"iPad".equals(system);
    }

    private static String find(String[][] names,String userAgent) {
        for(String[] n:names)if(userAgent.contains(n[0]))return n[1];
        return null;
    }

    /**
     * Interceptor для OkHttpClient: свой User-Agent вместо okhttp/4.x
     *
     * @param chain Запрос
     * @return Ответ
     * @throws IOException Ошибка сети
     */
    public static Response addUserAgent(Interceptor.Chain chain) throws IOException {
        return chain.proceed(chain.request().newBuilder().header("User-Agent",USER_AGENT).build());
    }
}
