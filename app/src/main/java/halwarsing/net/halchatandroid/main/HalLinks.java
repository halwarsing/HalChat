package halwarsing.net.halchatandroid.main;

import android.net.Uri;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

//Личные ссылки HalChat: показываем halch.at/~ник, понимаем ещё @ник и halch.at/@ник
public final class HalLinks {
    private static final String NICK_URL="halch.at/~";
    private static final Pattern NICK_LINK=Pattern.compile("(?:https?://)?halch\\.at/(?:~|@|%7E|%40)([^/?#\\s]+)\\S*",Pattern.CASE_INSENSITIVE);
    private static final Pattern HAL_NO_SCHEME=Pattern.compile("(?:halch\\.at|halchat\\.halwarsing\\.net)/",Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT_CODE=Pattern.compile("[A-Za-z0-9]{6}");

    private HalLinks() {
    }

    /**
     * Личная ссылка для показа
     *
     * @param nickname Ник без «~»
     * @return halch.at/~ник
     */
    public static String getNickText(String nickname) {
        return NICK_URL+nickname;
    }

    /**
     * Личная ссылка для отправки и копирования
     *
     * @param nickname Ник без «~»
     * @return https://halch.at/~ник
     */
    public static String getNickUrl(String nickname) {
        return "https://"+getNickText(nickname);
    }

    /**
     * Ник из ввода: ~ник, @ник, halch.at/~ник, halch.at/@ник. Остальной текст возвращается как есть
     *
     * @param text Ввод
     * @return Ник без знака в начале или сам текст без пробелов по краям
     */
    public static String parseNick(String text) {
        String t=text.trim();
        Matcher m=NICK_LINK.matcher(t);
        if(m.matches())return Uri.decode(m.group(1));
        return t.startsWith("~")||t.startsWith("@")?t.substring(1):t;
    }

    /**
     * Ссылка HalChat, которую открывает само приложение: приглашение (/join, /call, hc://join), короткая (/c/код) или личная (/~ник)
     *
     * @param text Текст, можно без https://
     * @return Ссылка или null, если это что-то другое
     */
    public static Uri parseHal(String text) {
        String t=text.trim();
        Uri link=Uri.parse(HAL_NO_SCHEME.matcher(t).lookingAt()?"https://"+t:t);
        if(link.isOpaque())return null;
        List<String> segments=link.getPathSegments();
        if(segments.isEmpty())return null;
        if("hc".equalsIgnoreCase(link.getScheme()))return "join".equals(link.getHost())?link:null;
        if(!isHalHost(link))return null;
        String first=segments.get(0);
        if(first.length()>1&&(first.startsWith("~")||first.startsWith("@")))return link;
        return segments.size()>1&&(isShort(link)||first.equals("join")||first.equals("call"))?link:null;
    }

    /**
     * Короткая ссылка /c/код: куда она ведёт, знает только сервер
     *
     * @param link Ссылка из parseHal
     * @return true, если короткая
     */
    public static boolean isShort(Uri link) {
        List<String> segments=link.getPathSegments();
        return isHalHost(link)&&segments.size()==2&&segments.get(0).equals("c")&&SHORT_CODE.matcher(segments.get(1)).matches();
    }

    private static boolean isHalHost(Uri link) {
        String scheme=link.getScheme(),host=link.getHost();
        return ("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme))&&("halch.at".equalsIgnoreCase(host)||"halchat.halwarsing.net".equalsIgnoreCase(host));
    }
}
