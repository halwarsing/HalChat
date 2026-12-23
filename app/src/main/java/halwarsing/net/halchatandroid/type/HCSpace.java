package halwarsing.net.halchatandroid.type;

/* type - пространство
0 - текстовое
1 - голосовое
*/

//Пространство чата (hcspace.getTree, кэш в таблице spaces)
public class HCSpace {
    public static final int TYPE_TEXT=0;
    public static final int TYPE_VOICE=1;
    //Голосовой канал есть в каждом чате, в дереве его нет
    public static final String MAIN_VOICE_ID="main-voice";

    public long uid,subId,lastReaded;
    public String id,name;
    public int type,sortOrder,unread;

    public HCSpace(long uid,String id,long subId,int type,String name,int sortOrder) {
        this.uid=uid;
        this.id=id;
        this.subId=subId;
        this.type=type;
        this.name=name;
        this.sortOrder=sortOrder;
        this.unread=0;
        this.lastReaded=0;
    }

    public boolean isVoice() {
        return type==TYPE_VOICE;
    }
}
