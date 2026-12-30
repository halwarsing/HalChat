package halwarsing.net.halchatandroid.main;

import android.content.Context;

import org.json.JSONObject;

import halwarsing.net.halchatandroid.R;

/* errorCode - joinChat
-1 - нет связи или сбой
0 - вошли
3 - неверный пароль или чат не найден
4 - новый аккаунт входит в слишком много чатов
5 - пароль верный, но в закрытый чат не приглашали
6 - слишком много попыток, waitSec - сколько секунд ждать
*/
//Итог входа в чат по паролю
public class JoinResult {
    protected final int errorCode;
    private final String error;
    private final long waitSec;

    protected JoinResult(int errorCode) {
        this.errorCode=errorCode;
        error="";
        waitSec=0;
    }

    protected JoinResult(JSONObject res) {
        errorCode=res.optInt("errorCode",-1);
        error=res.optString("error");
        waitSec=res.optLong("wait");
    }

    protected boolean isOk() {
        return errorCode==0;
    }

    /**
     * Текст ошибки для человека
     *
     * @param context Контекст
     * @return Текст, для кода 4 - как прислал сервер
     */
    protected String getError(Context context) {
        if(errorCode==3)return context.getString(R.string.join_psw_wrong);
        if(errorCode==4&&!error.isEmpty())return error;
        if(errorCode==5)return context.getString(R.string.join_not_invited);
        if(errorCode==6) {
            if(waitSec<60)return context.getString(R.string.jc_too_many_sec,Math.max(waitSec,1));
            return context.getString(R.string.jc_too_many,(waitSec+59)/60);
        }
        return context.getString(R.string.views_error_hint);
    }
}
