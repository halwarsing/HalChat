package halwarsing.net.halchatandroid.type;

//Фото из сообщения чата (просмотр фото)
public class HCPhoto {
    public final long msgId;
    public final String fileId;

    public HCPhoto(long msgId,String fileId) {
        this.msgId=msgId;
        this.fileId=fileId;
    }
}
