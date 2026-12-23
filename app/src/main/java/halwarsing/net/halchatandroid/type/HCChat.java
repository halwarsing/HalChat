package halwarsing.net.halchatandroid.type;

//Класс чата (вся информация)
public class HCChat {
    public long uid,chatUID,created;
    public String id,name,icon,password,description;
    public int publicType,chatType;
    public boolean fromMe,isAllowMessages,isDelete,isAllowComments;
    public long lastSeen=0;
    public boolean isAI=false;
    /* notifyMode - уведомления чата (только на устройстве)
    0 - обычные
    1 - без звука
    2 - выключены
    */
    public int notifyMode=0;
    public HCChat(long uid,long chatUID,long created,int publicType,int chatType,String id,String name,String icon,String password,boolean fromMe,boolean isAllowMessages,boolean isDelete,boolean isAllowComments,String description) {
        this.uid=uid;
        this.chatUID=chatUID;
        this.created=created;
        this.publicType=publicType;
        this.chatType=chatType;
        this.id=id;
        this.name=name;
        this.icon=icon;
        this.password=password;
        this.fromMe=fromMe;
        this.isAllowMessages=isAllowMessages;
        this.isDelete=isDelete;
        this.isAllowComments=isAllowComments;
        this.description=description;
    }

    /**
     * Личный чат (chatType 1 или 3): в нём только двое, приглашать в него нельзя
     *
     * @return true, если чат личный
     */
    public boolean isPrivate() {
        return chatType==1||chatType==3;
    }
}
