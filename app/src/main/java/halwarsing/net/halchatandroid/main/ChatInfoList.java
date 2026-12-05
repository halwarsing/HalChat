package halwarsing.net.halchatandroid.main;

import halwarsing.net.halchatandroid.type.HCMessage;

//Информация чата для списка
public class ChatInfoList {
    private String name;
    private HalChatGroupChats.HCEncryptedMessage lastMessage;
    private String icon;
    private String time;
    private long uid;
    private int secTime;
    private int chatType;
    private boolean isAI;
    private int unread;
    private int notifyMode;

    public ChatInfoList(long uid, String name, HalChatGroupChats.HCEncryptedMessage lastMessage, String icon, String time, int secTime, int chatType, boolean isAI, int unread, int notifyMode) {
        this.uid=uid;
        this.name=name;
        this.lastMessage=lastMessage;
        this.icon=icon;
        this.time=time;
        this.secTime=secTime;
        this.chatType=chatType;
        this.isAI=isAI;
        this.unread=unread;
        this.notifyMode=notifyMode;
    }

    /**
     * Уведомления чата без звука или выключены (HCChat.notifyMode больше 0): 🔕 и серый счётчик
     *
     * @return true - чат заглушён
     */
    public boolean isMuted() {
        return notifyMode>0;
    }

    public boolean isAI() {
        return isAI;
    }

    public int getUnread() {
        return unread;
    }

    public String getName() {
        return name;
    }

    public String getIcon() {
        return icon;
    }

    public HalChatGroupChats.HCEncryptedMessage getLastMessage() {
        return lastMessage;
    }

    public String getTime() {
        return time;
    }

    public long getUid() {
        return uid;
    }

    public long getSecTime(){return secTime;}

    /**
     * Личный чат (chatType 1 или 3): аватар человека круглый
     *
     * @return true - личный чат
     */
    public boolean isPrivate() {
        return chatType==1||chatType==3;
    }
}
