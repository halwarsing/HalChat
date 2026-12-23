package halwarsing.net.halchatandroid.type;

public class HCUser {
    public long uid,id,chatId,toId;
    public byte permissions;
    public boolean isJoin;
    public HNUser user;
    //Только из getChatUsers, в секундах; 0 - неизвестно
    public long joined=0,lastOnline=0;
    public boolean isOwner=false;

    public HCUser(long uid,long id,long chatId,long toId,byte permissions,boolean isJoin,HNUser user) {
        this.uid=uid;
        this.id=id;
        this.chatId=chatId;
        this.toId=toId;
        this.permissions=permissions;
        this.isJoin=isJoin;
        this.user=user;
    }
}
