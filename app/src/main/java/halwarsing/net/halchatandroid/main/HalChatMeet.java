package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;
import android.widget.CompoundButton;
import android.widget.Toast;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import halwarsing.net.halchatandroid.type.HCMeet;

/* age - hcmeet.config / confirmAge
adult - 18 и старше
child - младше 18
unknown - дата рождения не указана
*/

//HalChatMeet: запросы hcmeet.* (как resources/js/meet/index2.js), вход по публикации и тексты карточек
public class HalChatMeet {
    private static final String TAG="HCAMEET";
    public static final String MEET_URL="https://halchat.halwarsing.net/meet/id";
    public static final int TAGS_MAX=5;
    public static final int DESC_MAX=300;

    private final HalChat hc;

    public HalChatMeet(HalChat hc) {
        this.hc=hc;
    }

    //REST API

    /**
     * Возраст, теги, мои чаты для публикации и флаг модератора одним запросом
     *
     * @return Future с ответом: age, при age=adult ещё tags [{id,name}], chats [{uid,name}], isModerator
     */
    public CompletableFuture<JSONObject> getConfig() {
        return req("hcmeet.config",new JSONObject());
    }

    /**
     * Указывает дату рождения (только один раз)
     *
     * @param date Дата в формате yyyy-MM-dd
     * @return Future с ответом: age
     */
    public CompletableFuture<JSONObject> confirmAge(String date) {
        return req("confirmAge",args("date",date));
    }

    /**
     * Страница ленты, сохранённого или «Давно не заходили»
     *
     * @param search Поиск по названию и описанию (до 90 символов)
     * @param sortBy popular или date
     * @param kind all, chat или person
     * @param tags ID выбранных тегов (до 5)
     * @param offset Сдвиг страницы (nextOffset прошлого ответа)
     * @param favorites true - только сохранённое
     * @param inactive true - раздел «Давно не заходили»
     * @return Future с ответом: meets, hasMore, nextOffset
     */
    public CompletableFuture<JSONObject> list(String search,String sortBy,String kind,Collection<Long> tags,int offset,boolean favorites,boolean inactive) {
        JSONObject p=args("search",search);
        try {
            p.put("sortBy",sortBy);
            p.put("kind",kind);
            p.put("tags",new JSONArray(tags));
            p.put("offset",offset);
            p.put("favorites",favorites?1:0);
            p.put("activity",inactive?"inactive":"active");
        } catch (Exception e) {
            Log.e(TAG,"list",e);
        }
        return req("hcmeet.list",p);
    }

    /**
     * Публикация целиком, засчитывает просмотр
     *
     * @param uid UID публикации
     * @return Future с ответом: meet
     */
    public CompletableFuture<JSONObject> open(long uid) {
        return req("hcmeet.open",args("uid",uid));
    }

    /**
     * Добавляет в сохранённое или убирает из него
     *
     * @param uid UID публикации
     * @param value true - сохранить
     * @return Future с ответом сервера
     */
    public CompletableFuture<JSONObject> favorite(long uid,boolean value) {
        JSONObject p=args("uid",uid);
        try {
            p.put("value",value?1:0);
        } catch (Exception e) {
            Log.e(TAG,"favorite",e);
        }
        return req("hcmeet.favorite",p);
    }

    /**
     * Жалоба модераторам
     *
     * @param uid UID публикации
     * @param reason Причина (от 3 до 300 символов)
     * @return Future с ответом сервера, errorCode 4 - жалоба уже отправлена
     */
    public CompletableFuture<JSONObject> report(long uid,String reason) {
        JSONObject p=args("uid",uid);
        try {
            p.put("reason",reason);
        } catch (Exception e) {
            Log.e(TAG,"report",e);
        }
        return req("hcmeet.report",p);
    }

    /**
     * Мои публикации со статусом и причиной отказа
     *
     * @return Future с ответом: meets
     */
    public CompletableFuture<JSONObject> mine() {
        return req("hcmeet.mine",new JSONObject());
    }

    /**
     * Новая публикация (уходит на проверку)
     *
     * @param chatId UID чата или -1 - мой профиль
     * @param psw Пароль чата (null для профиля)
     * @param desc Описание
     * @param tags ID тегов (от 1 до 5)
     * @return Future с ответом сервера, errorCode 4 - уже публиковали или нет согласия
     */
    public CompletableFuture<JSONObject> create(long chatId,String psw,String desc,Collection<Long> tags) {
        JSONObject p=args("desc",desc);
        try {
            //createMeet ждёт теги строкой JSON, как веб
            p.put("tags",new JSONArray(tags).toString());
            p.put("chatId",chatId);
            p.put("confirm","1");
            if(psw!=null)p.put("psw",psw);
        } catch (Exception e) {
            Log.e(TAG,"create",e);
        }
        return req("createMeet",p);
    }

    /**
     * Правка описания и тегов, публикация снова уходит на проверку
     *
     * @param uid UID публикации
     * @param desc Описание
     * @param tags ID тегов (от 1 до 5)
     * @return Future с ответом сервера
     */
    public CompletableFuture<JSONObject> update(long uid,String desc,Collection<Long> tags) {
        JSONObject p=args("uid",uid);
        try {
            p.put("desc",desc);
            p.put("tags",new JSONArray(tags));
        } catch (Exception e) {
            Log.e(TAG,"update",e);
        }
        return req("hcmeet.update",p);
    }

    /**
     * Удаляет мою публикацию
     *
     * @param uid UID публикации
     * @return Future с ответом сервера
     */
    public CompletableFuture<JSONObject> delete(long uid) {
        return req("deleteMeet",args("uid",uid));
    }

    private CompletableFuture<JSONObject> req(String reqAction,JSONObject params) {
        return hc.hcapi.apiReqJson(reqAction,params);
    }

    private static JSONObject args(String key,Object value) {
        JSONObject p=new JSONObject();
        try {
            p.put(key,value);
        } catch (Exception e) {
            Log.e(TAG,"args",e);
        }
        return p;
    }

    /**
     * Успешен ли ответ API
     *
     * @param res Ответ (может быть null)
     * @return true, если errorCode=0
     */
    public static boolean isOk(JSONObject res) {
        return res!=null&&res.optInt("errorCode",-1)==0;
    }

    //Join

    /**
     * Кнопка «Вступить» / «Открыть чат» / «Написать». Данные для входа берутся из hcmeet.joinData:
     * чат - вход по паролю из публикации и сразу открытие чата, человек - создание личного чата
     *
     * @param activity Экран, с которого нажали
     * @param m Публикация
     * @param onEnd Вызывается в UI-потоке, когда можно снова включить кнопку
     * @return void
     */
    public void join(Activity activity,HCMeet m,Runnable onEnd) {
        req("hcmeet.joinData",args("uid",m.uid)).thenAccept(res->{
            if(!isOk(res)) {
                endJoin(activity,onEnd,res.optString("error","Не удалось открыть публикацию"));
                return;
            }
            if(!HCMeet.KIND_CHAT.equals(res.optString("kind"))) {
                long toId=res.optLong("userId",-1);
                activity.runOnUiThread(()->{
                    onEnd.run();
                    if(!HalChatFunctionsLib.isAliveContext(activity))return;
                    Intent intent=new Intent(activity,CreatePrivateChatActivity.class);
                    intent.putExtra("toId",toId);
                    activity.startActivity(intent);
                });
                return;
            }
            long chatUid=res.optLong("chatUid",-1);
            String psw=res.optString("psw");
            if(chatUid<=0||!psw.matches("[a-fA-F0-9]{100}")) {
                endJoin(activity,onEnd,"Ссылка на чат в публикации устарела");
                return;
            }
            TaskExecutorManager.getInstance().submitDecryptChatActivity("meetJoin:"+chatUid,()->{
                CompletableFuture<JoinResult> entered;
                try {
                    entered=enterChat(chatUid,psw);
                } catch (Exception e) {
                    Log.e(TAG,"enterChat",e);
                    entered=CompletableFuture.completedFuture(new JoinResult(-1));
                }
                entered.thenAccept(result->activity.runOnUiThread(()->{
                    onEnd.run();
                    if(!HalChatFunctionsLib.isAliveContext(activity))return;
                    if(result.isOk()) {
                        ChatActivity.openOverChatList(activity,chatUid);
                    } else {
                        //3 - пароль в публикации: человек его не вводил, «Пароль не подходит» непонятно
                        String error=result.errorCode==3?"Не удалось вступить в чат":result.getError(activity);
                        Toast.makeText(activity,error,Toast.LENGTH_LONG).show();
                    }
                }));
                return null;
            });
        }).exceptionally(error->{
            Log.e(TAG,"join",error);
            endJoin(activity,onEnd,"Нет связи с сервером");
            return null;
        });
    }

    /**
     * Вход в чат по паролю: уже есть пароль - ничего не делает, чат есть без пароля - вход, чата нет - добавление.
     * Вызывать не в UI-потоке (SQL и HalHash)
     *
     * @param chatUid UID чата
     * @param psw Пароль чата (100 hex)
     * @return Future с итогом: isOk - можно открывать чат
     */
    private CompletableFuture<JoinResult> enterChat(long chatUid,String psw) {
        if(hc.chatGroupChats.hasPasswordChat(chatUid))return CompletableFuture.completedFuture(new JoinResult(0));
        String hash=hc.hh.Str2Hash(psw,100,10);
        if(hc.chatGroupChats.hasChatInDB(chatUid)) {
            return hc.chatGroupChats.enterChatWithoutThread(chatUid,psw,hash).exceptionally(error->{
                Log.e(TAG,"enterChat",error);
                return new JoinResult(-1);
            });
        }
        return hc.chatGroupChats.enterNewChatWithoutThread(chatUid,psw,hash);
    }

    private static void endJoin(Activity activity,Runnable onEnd,String error) {
        activity.runOnUiThread(()->{
            onEnd.run();
            if(HalChatFunctionsLib.isAliveContext(activity))Toast.makeText(activity,error,Toast.LENGTH_SHORT).show();
        });
    }

    //Texts

    /**
     * Русское склонение числа: 1 участник, 2 участника, 5 участников
     *
     * @param n Число
     * @param one Форма для 1
     * @param few Форма для 2-4
     * @param many Форма для 5-20
     * @return Число с подходящей формой
     */
    public static String count(long n,String one,String few,String many) {
        long a=Math.abs(n)%100;
        long b=a%10;
        String form=a>10&&a<20?many:(b>1&&b<5?few:(b==1?one:many));
        return n+" "+form;
    }

    /**
     * Сколько прошло: «5 минут назад», после 30 дней - дата
     *
     * @param time Время в секундах
     * @return Текст
     */
    public static String ago(long time) {
        if(time<=0)return "нет данных";
        long sec=System.currentTimeMillis()/1000-time;
        if(sec<60)return "только что";
        long min=sec/60;
        if(min<60)return count(min,"минуту","минуты","минут")+" назад";
        long hours=min/60;
        if(hours<24)return count(hours,"час","часа","часов")+" назад";
        long days=hours/24;
        if(days<30)return count(days,"день","дня","дней")+" назад";
        return new SimpleDateFormat("d MMMM yyyy",new Locale("ru")).format(new Date(time*1000));
    }

    public static String formatDate(long time) {
        return new SimpleDateFormat("d MMM yyyy",new Locale("ru")).format(new Date(time*1000));
    }

    public static String kindText(HCMeet m) {
        if(m.isGone)return m.isChat()?"Чат удалён":"Профиль недоступен";
        return m.isChat()?"Чат":"Профиль";
    }

    public static String activityText(HCMeet m) {
        if(!m.isChat())return m.isOnline?"В сети":"Был(-а) "+ago(m.lastActivity);
        return "Активность: "+ago(m.lastActivity);
    }

    public static String actionLabel(HCMeet m) {
        if(!m.isChat())return "Написать";
        return m.isMember?"Открыть чат":"Вступить";
    }

    /**
     * Строка статистики карточки: участники, онлайн, голосовой; у человека - статус
     *
     * @param m Публикация
     * @return Текст
     */
    public static String statsText(HCMeet m) {
        if(!m.isChat())return activityText(m);
        StringBuilder sb=new StringBuilder(count(m.members,"участник","участника","участников"));
        if(m.online>0)sb.append(" · ").append(m.online).append(" онлайн");
        if(m.voice>0)sb.append(" · ").append(m.voice).append(" в голосовом");
        return sb.toString();
    }

    public static String viewsText(long views) {
        return count(views,"просмотр","просмотра","просмотров");
    }

    /**
     * Чипы тегов с выбором до TAGS_MAX (фильтр ленты и редактор)
     *
     * @param activity Экран
     * @param group Куда добавить чипы (старые удаляются)
     * @param tags Теги из hcmeet.config [{id,name}], может быть null
     * @param selected Выбранные ID, меняется при нажатии
     * @param onChange Вызывается после изменения выбора, может быть null
     * @return void
     */
    public static void fillTagChips(Activity activity,ChipGroup group,JSONArray tags,Set<Long> selected,Runnable onChange) {
        group.removeAllViews();
        if(tags==null)return;
        for(int i=0;i<tags.length();i++) {
            JSONObject t=tags.optJSONObject(i);
            if(t==null)continue;
            long id=t.optLong("id");
            Chip chip=new Chip(activity);
            chip.setText(t.optString("name"));
            chip.setCheckable(true);
            chip.setChecked(selected.contains(id));
            chip.setOnCheckedChangeListener((CompoundButton b,boolean checked)->{
                if(checked&&!selected.contains(id)&&selected.size()>=TAGS_MAX) {
                    b.setChecked(false);
                    Toast.makeText(activity,"Можно выбрать до "+TAGS_MAX+" тегов",Toast.LENGTH_SHORT).show();
                    return;
                }
                if((checked?selected.add(id):selected.remove(id))&&onChange!=null)onChange.run();
            });
            group.addView(chip);
        }
    }

    public static String tagsText(HCMeet m) {
        StringBuilder sb=new StringBuilder();
        for(String t:m.tagNames) {
            if(sb.length()>0)sb.append("  ");
            sb.append('#').append(t);
        }
        return sb.toString();
    }
}
