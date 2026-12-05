package halwarsing.net.halchatandroid.type;

import org.json.JSONObject;

/* category - market.category (в ответе API строкой)
plugins - плагин (0)
emoji - набор эмодзи (1)
pixels - набор пикселей (2)
ai - ИИ-персонаж на плагине (3)
ai_person - ИИ-персонаж из конструктора (4)
*/

//Товар HalNetMarket (searchMarket / getMarketItem)
public class HCMarketItem {
    public static final String CAT_PLUGINS="plugins";
    public static final String CAT_EMOJI="emoji";
    public static final String CAT_PIXELS="pixels";
    public static final String CAT_AI="ai";
    public static final String CAT_AI_PERSON="ai_person";

    public long id,dataId,fromId;
    public String title,description,author,category,version,icon,createdAt,updatedAt;
    public int versionCode,popularity;
    public boolean isFree,hasItem;
    //-1 - нет цены в HBN
    public double priceHBN;
    //Исходный JSON: передаётся между экранами
    public final JSONObject json;

    public HCMarketItem(JSONObject json) {
        this.json=json;
        id=json.optLong("id");
        dataId=json.optLong("dataId");
        fromId=json.optLong("fromId",-1);
        title=json.optString("title");
        description=json.optString("description");
        author=json.optString("author");
        category=json.optString("category");
        version=json.optString("version");
        versionCode=json.optInt("versionCode");
        icon=json.optString("icon");
        createdAt=json.optString("createdAt");
        updatedAt=json.optString("updatedAt");
        popularity=json.optInt("popularity");
        //hasItem приходит числом 0/1
        hasItem=json.optInt("hasItem",json.optBoolean("hasItem")?1:0)==1;
        JSONObject price=json.optJSONObject("price");
        isFree=price!=null&&price.optBoolean("free");
        priceHBN=price==null||price.isNull("hbn")?-1:price.optDouble("hbn",-1);
    }

    public boolean isAI() {
        return CAT_AI.equals(category)||CAT_AI_PERSON.equals(category);
    }

    public boolean isPack() {
        return CAT_EMOJI.equals(category)||CAT_PIXELS.equals(category);
    }

    /**
     * Отмечает товар полученным и в исходном JSON, чтобы отметка не терялась при передаче между экранами
     *
     * @return void
     */
    public void setHasItem() {
        hasItem=true;
        try {
            json.put("hasItem",1);
        } catch (Exception ignored) {}
    }
}
