package halwarsing.net.halchatandroid.main;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import halwarsing.net.halchatandroid.type.HCSpace;

//Дерево пространств из плоского списка HalChatSpaces.getSpaces: дети в порядке сервера, уровни (корень = 1), пути, вложенные
public class SpaceTree {
    public static final int MAX_DEPTH=4;

    public final List<HCSpace> spaces;
    private final Map<Long,HCSpace> byUid=new HashMap<>();
    private final Map<Long,List<HCSpace>> children=new HashMap<>();

    public SpaceTree(List<HCSpace> spaces) {
        this.spaces=spaces;
        for(HCSpace s:spaces)byUid.put(s.uid,s);
        for(HCSpace s:spaces) {
            //Родителя нет в дереве (удалён раньше детей) - показываем в корне, чтобы не потерять
            long parent=byUid.containsKey(s.subId)&&s.subId!=s.uid?s.subId:0;
            children.computeIfAbsent(parent,k->new ArrayList<>()).add(s);
        }
    }

    public HCSpace get(long uid) {
        return byUid.get(uid);
    }

    public boolean isEmpty() {
        return spaces.isEmpty();
    }

    /**
     * Дети пространства по порядку
     *
     * @param uid uid родителя, 0 - корень
     * @return Дети (без копии, не менять)
     */
    public List<HCSpace> children(long uid) {
        List<HCSpace> out=children.get(uid);
        return out==null?Collections.emptyList():out;
    }

    public boolean hasChildren(long uid) {
        return !children(uid).isEmpty();
    }

    /**
     * Родитель с учётом пространств без родителя в дереве
     *
     * @param uid uid пространства
     * @return uid родителя, 0 - корень
     */
    public long parent(long uid) {
        HCSpace s=byUid.get(uid);
        return s==null||!byUid.containsKey(s.subId)||s.subId==uid?0:s.subId;
    }

    /**
     * Уровень: в корне - 1, вложенное - 2...
     *
     * @param uid uid пространства, 0 - основной чат
     * @return Уровень, 0 - основной чат или нет в дереве
     */
    public int level(long uid) {
        if(!byUid.containsKey(uid))return 0;
        int level=0;
        //Ограничение на случай цикла в данных
        for(long cur=uid;cur!=0&&level<=MAX_DEPTH*4;cur=parent(cur))level++;
        return level;
    }

    /**
     * Родители от корня (без самого пространства)
     *
     * @param uid uid пространства
     * @return Родители, пустой список - в корне
     */
    public List<HCSpace> path(long uid) {
        List<HCSpace> out=new ArrayList<>();
        int guard=0;
        for(long cur=parent(uid);cur!=0&&guard<MAX_DEPTH*4;cur=parent(cur),guard++)out.add(0,byUid.get(cur));
        return out;
    }

    /**
     * Все вложенные в порядке показа (без самого пространства)
     *
     * @param uid uid пространства, 0 - всё дерево
     * @return Вложенные
     */
    public List<HCSpace> descendants(long uid) {
        List<HCSpace> out=new ArrayList<>();
        collect(uid,out,0);
        return out;
    }

    private void collect(long uid,List<HCSpace> out,int depth) {
        if(depth>MAX_DEPTH*4)return;
        for(HCSpace c:children(uid)) {
            out.add(c);
            collect(c.uid,out,depth+1);
        }
    }

    /**
     * Глубина ветки: без вложенных - 1
     *
     * @param uid uid пространства
     * @return Число уровней ветки вместе с самим пространством
     */
    public int branchDepth(long uid) {
        int base=level(uid),max=base;
        for(HCSpace d:descendants(uid))max=Math.max(max,level(d.uid));
        return max-base+1;
    }

    /**
     * Сумма непрочитанных во вложенных (для свёрнутой ветки)
     *
     * @param uid uid пространства
     * @return Количество сообщений
     */
    public int branchUnread(long uid) {
        int out=0;
        for(HCSpace d:descendants(uid))out+=d.unread;
        return out;
    }

    /**
     * Путь для шапки: «Чат › Родитель › ...»
     *
     * @param chatName Название чата
     * @param uid uid пространства
     * @param sep Разделитель (space_path_sep)
     * @return Строка пути
     */
    public String pathText(String chatName,long uid,String sep) {
        StringBuilder out=new StringBuilder(chatName);
        for(HCSpace p:path(uid))out.append(' ').append(sep).append(' ').append(p.name);
        return out.toString();
    }
}
