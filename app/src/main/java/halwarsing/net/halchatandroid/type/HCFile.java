package halwarsing.net.halchatandroid.type;

public class HCFile {
    public String id,name;
    public int icon;
    public boolean disabled;
    //Сервер не принял файл из-за размера
    public boolean isTooLarge=false;
    //Текст отказа сервера для человека (лимит места или числа файлов), null - нет
    public String error=null;
    public HCFile(String id,int icon,String name) {
        this.id=id;
        this.icon=icon;
        this.name=name;
        this.disabled=false;
    }
}
