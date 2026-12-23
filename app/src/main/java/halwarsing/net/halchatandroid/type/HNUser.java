package halwarsing.net.halchatandroid.type;

import android.graphics.Bitmap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class HNUser {
    public long uid, id;
    public String nickname,icon,fullPathIcon;
    public boolean isBot;
    public Bitmap iconImage;

    public HNUser(long uid,long id,String nickname,String icon,boolean isBot,String fullPathIcon) {
        this.uid=uid;
        this.id=id;
        this.nickname=nickname;
        this.icon=icon;
        this.isBot=isBot;
        this.fullPathIcon=fullPathIcon;
    }

    /**
     * Люди из ответа поиска или списка друзей
     *
     * @param users Массив [{id,nickname,icon,isBot}], isBot - число или boolean. null - пустой список
     * @param exceptId Кого пропустить (себя)
     * @return Список людей, uid=-1
     */
    public static List<HNUser> listFromJson(JSONArray users,long exceptId) {
        List<HNUser> out=new ArrayList<>();
        for(int i=0;users!=null&&i<users.length();i++) {
            JSONObject u=users.optJSONObject(i);
            if(u==null||u.optLong("id",-1)==exceptId)continue;
            out.add(new HNUser(-1,u.optLong("id",-1),u.optString("nickname"),u.optString("icon"),u.optInt("isBot")==1||u.optBoolean("isBot"),""));
        }
        return out;
    }

    public void loadIcon(Bitmap iconImage) {
        this.iconImage=iconImage;
    }
}
