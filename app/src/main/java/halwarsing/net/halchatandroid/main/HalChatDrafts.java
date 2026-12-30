package halwarsing.net.halchatandroid.main;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import halwarsing.net.halchatandroid.encryption.AESGCMHelper;

//Черновики: недописанный текст каждого места (чат, пространство, комментарии поста). Только на устройстве, текст зашифрован ключом чата, как сообщения
public class HalChatDrafts {
    private static final String TAG="HCADRAFTS";
    private static final String PLACE_WHERE="`chatId`=? AND `fromSpace`=? AND `commentMsg`=?";

    private final SQLiteDatabase db;
    private final HalChat hc;

    //answerMsg - на какое сообщение отвечали, -1 - ни на какое
    public static class Draft {
        public final String text;
        public final long answerMsg;

        Draft(String text,long answerMsg) {
            this.text=text;
            this.answerMsg=answerMsg;
        }
    }

    public HalChatDrafts(SQLiteDatabase db,HalChat hc) {
        this.db=db;
        this.hc=hc;
    }

    /**
     * Сохраняет черновик места, пустой текст его удаляет
     *
     * @param chatId UID чата
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @param text Текст поля ввода
     * @param answerMsg На какое сообщение отвечают, -1 - ни на какое
     * @return void
     */
    public void save(long chatId,long space,long comment,String text,long answerMsg) {
        if(text.trim().isEmpty()) {
            db.delete("drafts",PLACE_WHERE,placeArgs(chatId,space,comment));
            return;
        }
        //Чат удалили, пока он был открыт
        if(!hc.chatGroupChats.hasChatInDB(chatId))return;
        try {
            ContentValues values=new ContentValues();
            values.put("chatId",chatId);
            values.put("fromSpace",space);
            values.put("commentMsg",comment);
            values.put("text",AESGCMHelper.encrypt(text,chatId));
            values.put("answerMsg",answerMsg);
            db.insertWithOnConflict("drafts",null,values,SQLiteDatabase.CONFLICT_REPLACE);
        } catch(Exception e) {
            Log.e(TAG,"save",e);
        }
    }

    /**
     * Черновик места
     *
     * @param chatId UID чата
     * @param space uid пространства, 0 - основной чат
     * @param comment id поста, -1 - лента
     * @return Черновик или null, если его нет
     */
    public Draft get(long chatId,long space,long comment) {
        Cursor cur=db.rawQuery("SELECT `text`,`answerMsg` FROM `drafts` WHERE "+PLACE_WHERE,placeArgs(chatId,space,comment));
        try {
            if(!cur.moveToFirst())return null;
            return new Draft(AESGCMHelper.decrypt(HalChatFunctionsLib.hexStringToByteArray(cur.getString(0)),chatId),cur.getLong(1));
        } catch(Exception e) {
            Log.e(TAG,"get",e);
            return null;
        } finally {
            cur.close();
        }
    }

    private static String[] placeArgs(long chatId,long space,long comment) {
        return new String[]{String.valueOf(chatId),String.valueOf(space),String.valueOf(comment)};
    }
}
