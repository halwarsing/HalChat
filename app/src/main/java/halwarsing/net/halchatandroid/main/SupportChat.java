package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.encryption.RSAEncryptor;

//Чат «Техподдержка»: обычная группа с аккаунтом поддержки, как createSystemChat на вебе
public final class SupportChat {
    private static final String TAG="HCASUPPORT";
    //47 - аккаунт поддержки HalNet
    private static final long SUPPORT_USER_ID=47;
    //4 - уже приглашён
    private static final int ERROR_ALREADY_INVITED=4;
    //Повторное нажатие не создаёт второй чат: строка списка за это время могла пересоздаться. Только в UI-потоке
    private static boolean isCreating=false;

    private SupportChat() {
    }

    /**
     * Создаёт группу с автоматическим паролем, приглашает поддержку и открывает чат. Вызывать из UI-потока
     *
     * @param activity Экран
     * @param hc HalChat
     * @return void
     */
    public static void create(Activity activity,HalChat hc) {
        if(isCreating)return;
        isCreating=true;
        String name=activity.getString(R.string.cl_support);
        //HalHash и RSA - не в UI-потоке
        CompletableFuture.supplyAsync(()->{
            String p=hc.hh.Str2Hash(HalChatFunctionsLib.generateChatPassword(),100,10);
            JSONObject args=new JSONObject();
            try {
                args.put("password",RSAEncryptor.encryptPassword(p));
                args.put("hashPassword",hc.hh.Str2Hash(p,100,10));
                args.put("name",name);
                args.put("type",0);
                args.put("publicType","true");
                args.put("description","");
            } catch(Exception e) {
                throw new IllegalStateException(e);
            }
            return new Object[]{p,args};
        }).thenCompose(a->hc.hcapi.apiReq("createChat",(JSONObject)a[1]).thenCompose(res->{
            if(res.optInt("errorCode",-1)!=0) {
                end(activity,res.optString("error"));
                return CompletableFuture.<Void>completedFuture(null);
            }
            long chatId=res.optLong("chatId");
            String p=(String)a[0];
            return hc.chatGroupChats.addChat(chatId,p).thenAccept(v->{
                hc.chatGroupChats.setPasswordChat(chatId,p);
                invite(activity,hc,chatId);
            });
        })).exceptionally(error->{
            Log.e(TAG,"createChat",error);
            end(activity,activity.getString(R.string.views_error_hint));
            return null;
        });
    }

    private static void invite(Activity activity,HalChat hc,long chatId) {
        JSONObject params=new JSONObject();
        try {
            params.put("chatId",chatId);
            params.put("userId",SUPPORT_USER_ID);
        } catch(Exception e) {
            Log.e(TAG,"inviteUser",e);
        }
        hc.hcapi.apiReq("inviteUser",params).whenComplete((res,error)->{
            int code=res==null?-1:res.optInt("errorCode",-1);
            boolean isInvited=code==0||code==ERROR_ALREADY_INVITED;
            if(!isInvited)Log.e(TAG,"inviteUser: "+code,error);
            end(activity,isInvited?null:"Не удалось пригласить поддержку. Выйдите из этого чата и попробуйте ещё раз");
            activity.runOnUiThread(()->{
                if(HalChatFunctionsLib.isAliveContext(activity))ChatActivity.openOverChatList(activity,chatId);
            });
        });
    }

    private static void end(Activity activity,String text) {
        activity.runOnUiThread(()->{
            isCreating=false;
            if(!HalChatFunctionsLib.isAliveContext(activity))return;
            if(text!=null)Toast.makeText(activity,text.isEmpty()?activity.getString(R.string.views_error_hint):text,Toast.LENGTH_LONG).show();
        });
    }
}
