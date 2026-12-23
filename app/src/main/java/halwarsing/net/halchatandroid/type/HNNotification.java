package halwarsing.net.halchatandroid.type;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/* type - вид уведомления HalNet
text - только текст
url - вся строка открывает ссылку
buttons - текст и кнопки со ссылками
*/

//Уведомление HalNet (getNotifications, getAllNotifications)
public class HNNotification {
    public static class Button {
        public final String text,url;

        Button(String text,String url) {
            this.text=text;
            this.url=url;
        }
    }

    public final long uid;
    public final String type,text;
    //null - не ссылка
    public final String url;
    public final List<Button> buttons=new ArrayList<>();
    //-1 - сервер не прислал
    public final int service,typeReq;
    //Время в секундах, 0 - сервер не прислал
    public final long time;
    public boolean isNew;
    //Чат приглашения, 0 - нет
    public final long chatId;
    //Отправитель, fromNick null - системное
    public final long fromId;
    public final String fromNick,fromIcon;
    public final JSONObject json;

    public HNNotification(JSONObject json) {
        this.json=json;
        uid=json.optLong("uid");
        service=json.optInt("service",-1);
        typeReq=json.optInt("typeReq",-1);
        time=json.optLong("time");
        isNew=json.optInt("isChecked",1)==0;

        JSONObject from=json.optJSONObject("from");
        fromId=from==null?0:from.optLong("id");
        fromNick=from==null?null:from.optString("nickname");
        fromIcon=from==null||from.isNull("icon")||from.optString("icon").isEmpty()?null:from.optString("icon");

        JSONObject data=json.optJSONObject("data");
        if(data==null) {
            try {
                data=new JSONObject(json.optString("data"));
            } catch(JSONException e) {
                data=new JSONObject();
            }
        }
        text=data.optString("text");
        chatId=data.optLong("chatId");
        //HalChat 2-4 - обмен паролем чата через страницы сайта: только текст (решение владельца)
        type=service==1&&typeReq>=2&&typeReq<=4?"text":json.optString("type");
        url=type.equals("url")?data.optString("url"):null;
        JSONArray jbuttons=type.equals("buttons")?data.optJSONArray("buttons"):null;
        for(int i=0;jbuttons!=null&&i<jbuttons.length();i++) {
            JSONObject button=jbuttons.optJSONObject(i);
            if(button!=null)buttons.add(new Button(button.optString("text"),button.optString("url")));
        }
    }

    public boolean isMissedCall() {
        return service==11&&typeReq==7;
    }

    //Приглашение в чат: 0 - ссылкой, 1 - с кнопкой «Принять»
    public boolean isInvite() {
        return service==1&&(typeReq==0||typeReq==1);
    }

    public static List<HNNotification> listFromJson(JSONArray array) {
        List<HNNotification> list=new ArrayList<>();
        for(int i=0;array!=null&&i<array.length();i++) {
            JSONObject json=array.optJSONObject(i);
            if(json!=null)list.add(new HNNotification(json));
        }
        return list;
    }
}
