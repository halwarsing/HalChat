package halwarsing.net.halchatandroid.type;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

//Итоги года из getYearResults: личные цифры и общие по HalChat
public class HCYear {
    public final int messages;
    public final int days;
    //По номеру дня года, с 1
    public final boolean[] litDays=new boolean[367];
    //День года с 1, 0 - сообщений не было
    public final int bestDay,bestDayCount;
    public final int[] hours,months;

    //С кем чаще на связи, null - ни с кем
    public final Person friend;
    //Самый живой чат, null - нет
    public final Person chat;

    //Титулы, первый - главный. Могут быть и без сообщений: за файлы и друзей
    public final List<String> titles=new ArrayList<>();
    public final String titleText;

    //Общие цифры HalChat
    public final long totalMessages,totalReactions,totalChats;

    //Друг или чат. id - ID пользователя, у чата -1: сервер присылает id из ссылки, а не uid. mine - только у чата
    public static class Person {
        public final long id;
        public final String name;
        public final String icon;
        public final int count;
        public final int mine;

        private Person(JSONObject data,boolean isChat) throws JSONException {
            id=isChat?-1:data.getLong("id");
            name=data.getString(isChat?"name":"nickname");
            icon=data.isNull("icon")?"":data.getString("icon");
            count=data.getInt("count");
            mine=data.optInt("mine");
        }
    }

    private HCYear(JSONObject personal,JSONObject totals) throws JSONException {
        messages=personal.getInt("messages");
        days=personal.getInt("days");
        JSONArray dayList=personal.getJSONArray("dayList");
        for(int i=0;i<dayList.length();i++) {
            int day=dayList.getInt(i);
            if(day>0&&day<litDays.length)litDays[day]=true;
        }
        JSONObject best=personal.optJSONObject("bestDay");
        bestDay=best==null?0:best.getInt("day");
        bestDayCount=best==null?0:best.getInt("count");
        hours=getInts(personal.getJSONArray("hours"),24);
        months=getInts(personal.getJSONArray("months"),12);

        JSONArray friends=personal.getJSONArray("friends");
        friend=friends.length()==0?null:new Person(friends.getJSONObject(0),false);
        JSONObject chatData=personal.optJSONObject("chat");
        chat=chatData==null?null:new Person(chatData,true);

        JSONArray titlesData=personal.getJSONArray("titles");
        for(int i=0;i<titlesData.length();i++)titles.add(titlesData.getJSONObject(i).getString("name"));
        titleText=titles.isEmpty()?"":titlesData.getJSONObject(0).getString("text");

        totalMessages=totals.getLong("messages");
        totalReactions=totals.getLong("reactions");
        totalChats=totals.getLong("chats");
    }

    /**
     * Разбирает ответ getYearResults
     *
     * @param res Ответ сервера с errorCode 0
     * @return Итоги
     * @throws JSONException В ответе нет нужных данных
     */
    public static HCYear fromJson(JSONObject res) throws JSONException {
        return new HCYear(res.getJSONObject("personal"),res.getJSONObject("totals"));
    }

    private static int[] getInts(JSONArray data,int count) throws JSONException {
        int[] out=new int[count];
        for(int i=0;i<count;i++)out[i]=data.getInt(i);
        return out;
    }

    /**
     * Номер самого большого числа, при равенстве - первого
     *
     * @param list Числа
     * @return Номер с 0
     */
    public static int getMaxIndex(int[] list) {
        int out=0;
        for(int i=1;i<list.length;i++)if(list[i]>list[out])out=i;
        return out;
    }
}
