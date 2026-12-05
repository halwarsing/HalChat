package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collection;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.encryption.PasswordGenerator;
import halwarsing.net.halchatandroid.encryption.RSAEncryptor;
import halwarsing.net.halchatandroid.type.HCMarketItem;

/* errorCode - marketBuyItem
4 - товар уже есть на аккаунте
5 - не хватает HBN (status=2, needHBN) или ошибка оплаты
*/

//HalNetMarket: запросы маркета (как resources/js/market/index.js, item.js), получение товаров и чат с ИИ.
//Покупка за HBN, пополнение и панель управления - на сайте
public class HalChatMarket {
    private static final String TAG="HCAMARKET";
    public static final String ITEM_URL="https://halchat.halwarsing.net/market/item/";
    public static final String DASHBOARD_URL="https://halchat.halwarsing.net/market/dashboard";
    public static final int PAGE_LIMIT=24;
    private static final Pattern BOLD_PATTERN=Pattern.compile("\\*\\*(.*?)\\*\\*");

    //AI demo: платный ИИ 18+ (market.uid) -> его бесплатное демо, как AI_PAID_TO_DEMO в item.js
    private static final long[][] AI_PAID_TO_DEMO=new long[][]{{41,40},{43,51},{42,52},{44,53},{45,54},{46,55},{47,56},{48,57},{49,58},{50,59}};
    //60 - черновик конструктора ИИ, в «Похожих» не показывается (как на сайте)
    private static final long AI_CUSTOM_DRAFT=60;

    private final HalChat hc;

    public HalChatMarket(HalChat hc) {
        this.hc=hc;
    }

    //REST API

    /**
     * Страница каталога
     *
     * @param query Поиск по названию и описанию
     * @param adult true - раздел 18+ (только подтвердившим возраст, иначе errorCode 8)
     * @param categories Категории (plugins, emoji, pixels, ai, ai_person), пусто - все
     * @param freeOnly true - только бесплатные
     * @param sort pop, new, az, za, priceAsc или priceDesc
     * @param offset Сдвиг страницы (nextOffset прошлого ответа)
     * @param limit Размер страницы
     * @return Future с ответом: results, hasMore, nextOffset, total (только при offset=0)
     */
    public CompletableFuture<JSONObject> search(String query,boolean adult,Collection<String> categories,boolean freeOnly,String sort,int offset,int limit) {
        JSONObject p=new JSONObject();
        try {
            p.put("query",query);
            p.put("section",adult?"adult":"main");
            p.put("categories",new JSONArray(categories));
            JSONObject allow=new JSONObject();
            allow.put("free",true);
            allow.put("hbn",!freeOnly);
            allow.put("rub",!freeOnly);
            JSONObject price=new JSONObject();
            price.put("freeOnly",freeOnly);
            price.put("allow",allow);
            p.put("price",price);
            p.put("sort",sort);
            p.put("currency","hbn");
            p.put("offset",offset);
            p.put("limit",limit);
        } catch (Exception e) {
            Log.e(TAG,"search",e);
        }
        return hc.hcapi.apiReqJson("searchMarket",p);
    }

    /**
     * Товар целиком
     *
     * @param id UID товара (market.uid)
     * @return Future с ответом: result
     */
    public CompletableFuture<JSONObject> getItem(long id) {
        return hc.hcapi.apiReqJson("getMarketItem",args("id",id));
    }

    /**
     * Добавляет бесплатный товар на аккаунт. Платные товары здесь не покупаются (только на сайте)
     *
     * @param id UID товара
     * @return Future с ответом сервера, коды ошибок в блоке над классом
     */
    private CompletableFuture<JSONObject> claimFree(long id) {
        JSONObject p=args("id",id);
        try {
            p.put("currency","hbn");
        } catch (Exception e) {
            Log.e(TAG,"claimFree",e);
        }
        return hc.hcapi.apiReqJson("marketBuyItem",p);
    }

    /**
     * Возраст пользователя для раздела 18+. Отдельного метода у маркета нет, берётся из hcmeet.config:
     * он отвечает и без подтверждённого возраста (тот же hcAgeState, что у market/index.php)
     *
     * @return Future с ответом: age (adult, child или unknown)
     */
    public CompletableFuture<JSONObject> getAge() {
        return hc.hcapi.apiReqJson("hcmeet.config",new JSONObject());
    }

    /**
     * Указывает дату рождения (только один раз, общая с HalChatMeet)
     *
     * @param date Дата в формате yyyy-MM-dd
     * @return Future с ответом: age
     */
    public CompletableFuture<JSONObject> confirmAge(String date) {
        return hc.hcapi.apiReqJson("confirmAge",args("date",date));
    }

    /**
     * Список «Чат с ИИ»: рекомендуемые и мои ИИ (как createAIChat.php)
     *
     * @return Future с ответом: recommended, mine [{key,pluginAI,marketId,name,desc,icon,prompt,public,locked,adult}]
     */
    public CompletableFuture<JSONObject> getAIList() {
        return hc.hcapi.apiReqJson("getAIList",new JSONObject());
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

    public static boolean isOk(JSONObject res) {
        return res!=null&&res.optInt("errorCode",-1)==0;
    }

    //Actions

    /**
     * Кнопка товара: «Написать» (свой ИИ), «Получить бесплатно» или «Купить на сайте»
     *
     * @param activity Экран, с которого нажали
     * @param item Товар
     * @param onEnd Вызывается в UI-потоке, когда можно обновить кнопку (item.hasItem мог измениться)
     * @return void
     */
    public void action(Activity activity,HCMarketItem item,Runnable onEnd) {
        if(item.hasItem) {
            if(item.isAI()) {
                createAIChat(activity,item.id,0,item.title,false,"",onEnd);
            } else {
                onEnd.run();
            }
        } else if(item.isFree) {
            claim(activity,item,onEnd);
        } else {
            openSite(activity,ITEM_URL+item.id);
            onEnd.run();
        }
    }

    private void claim(Activity activity,HCMarketItem item,Runnable onEnd) {
        claimFree(item.id).thenAccept(res->{
            int code=res.optInt("errorCode",-1);
            if(code!=0&&code!=4) {
                end(activity,onEnd,res.optString("error","Не удалось получить товар"));
                return;
            }
            item.setHasItem();
            //Набор - api-запрос по купленному: пересканировать и предзагрузить, чтобы он сразу был в панели
            if(item.isPack())hc.EPSystem.sync();
            if(item.isAI()) {
                activity.runOnUiThread(()->createAIChat(activity,item.id,0,item.title,false,"",onEnd));
                return;
            }
            end(activity,onEnd,"Добавлено в ваш аккаунт");
        }).exceptionally(error->{
            Log.e(TAG,"claim",error);
            end(activity,onEnd,"Нет связи с сервером");
            return null;
        });
    }

    /**
     * Создаёт личный чат с ИИ с автоматическим паролем и открывает его (как createChatAuto в вебе)
     *
     * @param activity Экран, с которого нажали
     * @param marketId UID товара или 0, если ИИ - системный плагин
     * @param pluginAI UID системного плагина (если marketId=0)
     * @param name Имя чата
     * @param isPublic Публичный тип чата (только Halwashka)
     * @param description Описание персонажа для ИИ из конструктора, иначе пусто
     * @param onEnd Вызывается в UI-потоке, когда можно снова включить кнопку
     * @return void
     */
    public void createAIChat(Activity activity,long marketId,long pluginAI,String name,boolean isPublic,String description,Runnable onEnd) {
        Toast.makeText(activity,"Подождите, идёт создание чата...",Toast.LENGTH_SHORT).show();
        //HalHash и RSA - не в UI-потоке
        CompletableFuture.runAsync(()->{
            String p=hc.hh.Str2Hash(new String(PasswordGenerator.generatePassword(16)),100,10);
            JSONObject args=new JSONObject();
            try {
                args.put("password",RSAEncryptor.encryptPassword(p));
                args.put("hashPassword",hc.hh.Str2Hash(p,100,10));
                args.put("name",name);
                args.put("type",0);
                args.put("publicType",isPublic?"true":"false");
                args.put("description",description);
                if(marketId>0) {
                    args.put("marketId",marketId);
                } else {
                    args.put("pluginAI",pluginAI);
                }
            } catch (Exception e) {
                Log.e(TAG,"createAIChat args",e);
                end(activity,onEnd,"Ошибка: чат не создан");
                return;
            }
            hc.hcapi.apiReq("createChat",args).thenAccept(res->{
                if(!isOk(res)) {
                    end(activity,onEnd,res.optString("error","Ошибка: чат не создан"));
                    //7 - ИИ не приобретён
                    if(res.optInt("errorCode")==7&&marketId>0)activity.runOnUiThread(()->openItem(activity,marketId,false));
                    return;
                }
                long chatId=res.optLong("chatId");
                hc.chatGroupChats.addChat(chatId,p).thenRun(()->{
                    hc.db.execSQL("UPDATE `groupChats` SET `password`=? WHERE `chatUID`=?",new String[]{p,String.valueOf(chatId)});
                    activity.runOnUiThread(()->{
                        onEnd.run();
                        if(HalChatFunctionsLib.isAliveContext(activity))ChatActivity.openOverChatList(activity,chatId);
                    });
                });
            }).exceptionally(error->{
                Log.e(TAG,"createAIChat",error);
                end(activity,onEnd,"Нет связи с сервером, чат не создан");
                return null;
            });
        });
    }

    /**
     * Карточка товара в приложении
     *
     * @param activity Экран
     * @param id UID товара
     * @param adult true - товар из раздела 18+ (оттуда же берутся «Похожие»)
     * @return void
     */
    public static void openItem(Activity activity,long id,boolean adult) {
        if(!HalChatFunctionsLib.isAliveContext(activity))return;
        Intent intent=new Intent(activity,MarketItemActivity.class);
        intent.putExtra("id",id);
        intent.putExtra("adult",adult);
        activity.startActivity(intent);
    }

    /**
     * Страница сайта в браузере (покупка, пополнение HBN, панель управления)
     *
     * @param activity Экран
     * @param url Адрес
     * @return void
     */
    public static void openSite(Activity activity,String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity,"Нет приложения для открытия ссылки",Toast.LENGTH_SHORT).show();
        }
    }

    private static void end(Activity activity,Runnable onEnd,String text) {
        activity.runOnUiThread(()->{
            onEnd.run();
            if(HalChatFunctionsLib.isAliveContext(activity))Toast.makeText(activity,text,Toast.LENGTH_SHORT).show();
        });
    }

    //Texts

    /**
     * Текст кнопки товара
     *
     * @param item Товар
     * @return Текст или null - кнопки нет
     */
    public static String actionLabel(HCMarketItem item) {
        if(item.hasItem)return item.isAI()?"Написать":"Уже имеется";
        if(item.isFree)return "Получить бесплатно";
        return item.priceHBN>0?"Купить на сайте":null;
    }

    /**
     * Бесплатное демо платного ИИ 18+
     *
     * @param id UID товара
     * @return UID демо или -1, если демо нет
     */
    public static long demoOf(long id) {
        for(long[] pair:AI_PAID_TO_DEMO) {
            if(pair[0]==id)return pair[1];
        }
        return -1;
    }

    /**
     * Не показывать в «Похожих» ИИ: демо (у платного есть своя кнопка) и черновик конструктора
     *
     * @param id UID товара
     * @return true - скрыть
     */
    public static boolean isHiddenInRelated(long id) {
        if(id==AI_CUSTOM_DRAFT)return true;
        for(long[] pair:AI_PAID_TO_DEMO) {
            if(pair[1]==id)return true;
        }
        return false;
    }

    public static boolean isActionEnabled(HCMarketItem item) {
        return !item.hasItem||item.isAI();
    }

    public static String priceText(HCMarketItem item) {
        if(item.isFree)return "Бесплатно";
        return item.priceHBN>0?String.format(Locale.US,"%.2f HBN",item.priceHBN):"";
    }

    public static String categoryText(String category) {
        switch(category) {
            case HCMarketItem.CAT_PLUGINS:return "Плагин";
            case HCMarketItem.CAT_EMOJI:return "Набор эмодзи";
            case HCMarketItem.CAT_PIXELS:return "Набор пикселей";
            case HCMarketItem.CAT_AI:
            case HCMarketItem.CAT_AI_PERSON:return "ИИ-персонаж";
            default:return "Цифровой товар";
        }
    }

    /**
     * Версия показывается только у плагинов и ИИ (как на сайте)
     *
     * @param item Товар
     * @return «v1.2.0» или пустая строка
     */
    public static String versionText(HCMarketItem item) {
        boolean show=HCMarketItem.CAT_PLUGINS.equals(item.category)||HCMarketItem.CAT_AI.equals(item.category);
        return show&&!item.version.isEmpty()?"v"+item.version:"";
    }

    /**
     * Описание товара: переносы строк и **жирный**, как md() на сайте
     *
     * @param text Описание
     * @return Текст для TextView
     */
    public static CharSequence formatDescription(String text) {
        SpannableStringBuilder sb=new SpannableStringBuilder();
        Matcher m=BOLD_PATTERN.matcher(text);
        int last=0;
        while(m.find()) {
            sb.append(text,last,m.start());
            int start=sb.length();
            sb.append(m.group(1));
            sb.setSpan(new StyleSpan(Typeface.BOLD),start,sb.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            last=m.end();
        }
        sb.append(text,last,text.length());
        return sb;
    }

    //Views

    /**
     * Добавляет строку списка: похожий товар или ИИ
     *
     * @param activity Экран
     * @param hd HalDrive для иконки
     * @param parent Куда добавить
     * @param icon ID иконки в HalDrive, может быть пустым
     * @param title Название
     * @param text Подпись, может быть пустой
     * @param onClick Нажатие на строку
     * @return void
     */
    public static void addRow(Activity activity,HalDrive hd,LinearLayout parent,String icon,String title,String text,Runnable onClick) {
        View row=LayoutInflater.from(activity).inflate(R.layout.item_market_row,parent,false);
        ((TextView)row.findViewById(R.id.marketRowTitle)).setText(title);
        TextView textView=row.findViewById(R.id.marketRowText);
        textView.setText(text);
        textView.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
        if(!icon.isEmpty())HalChatFunctionsLib.setImageFromHalDrive(activity,hd,icon,row.findViewById(R.id.marketRowIcon));
        row.setOnClickListener((View v)->onClick.run());
        parent.addView(row);
    }

    /**
     * Дата из ISO 8601 (date('c') сервера)
     *
     * @param iso 2025-08-01T12:00:00+03:00
     * @return 01.08.2025 или «—»
     */
    public static String formatDate(String iso) {
        if(iso==null||iso.length()<10||iso.startsWith("1970"))return "—";
        return iso.substring(8,10)+"."+iso.substring(5,7)+"."+iso.substring(0,4);
    }
}
