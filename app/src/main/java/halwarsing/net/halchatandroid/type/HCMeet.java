package halwarsing.net.halchatandroid.type;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/* status - meets.isChecked
0 - на проверке
1 - опубликовано
2 - отклонено (или скрыто по жалобе)
*/

//Публикация HalChatMeet (карточка из hcmeet.list / hcmeet.open / hcmeet.mine)
public class HCMeet {
    public static final String KIND_CHAT="chat";
    public static final String KIND_PERSON="person";

    public long uid,time,lastActivity,userId;
    public String kind,name,icon,description,rejectReason;
    public int views,status,members,online,voice;
    public boolean isFavorite,isMine,isGone,isMember,isOnline;
    //[id тега, название]
    public final ArrayList<Long> tagIds=new ArrayList<>();
    public final ArrayList<String> tagNames=new ArrayList<>();
    //Исходный JSON: передаётся между экранами и сохраняется при повороте
    public final JSONObject json;

    public HCMeet(JSONObject json) {
        this.json=json;
        uid=json.optLong("uid");
        kind=json.optString("kind",KIND_PERSON);
        name=json.optString("name");
        icon=json.optString("icon");
        description=json.optString("description");
        time=json.optLong("time");
        views=json.optInt("views");
        isFavorite=json.optBoolean("isFavorite");
        isMine=json.optBoolean("isMine");
        status=json.optInt("status");
        isGone=json.optBoolean("isGone");
        members=json.optInt("members");
        online=json.optInt("online");
        voice=json.optInt("voice");
        lastActivity=json.optLong("lastActivity");
        isMember=json.optBoolean("isMember");
        userId=json.optLong("userId",-1);
        isOnline=json.optBoolean("isOnline");
        rejectReason=json.isNull("rejectReason")?null:json.optString("rejectReason");

        JSONArray tags=json.optJSONArray("tags");
        if(tags==null)return;
        for(int i=0;i<tags.length();i++) {
            JSONArray t=tags.optJSONArray(i);
            if(t==null)continue;
            tagIds.add(t.optLong(0));
            tagNames.add(t.optString(1));
        }
    }

    public boolean isChat() {
        return KIND_CHAT.equals(kind);
    }

    /**
     * Меняет отметку «Сохранено» и в исходном JSON, чтобы она не терялась при передаче между экранами
     *
     * @param value true - в сохранённом
     * @return void
     */
    public void setFavorite(boolean value) {
        isFavorite=value;
        try {
            json.put("isFavorite",value);
        } catch (Exception ignored) {}
    }
}
