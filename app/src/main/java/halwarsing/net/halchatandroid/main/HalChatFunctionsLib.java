package halwarsing.net.halchatandroid.main;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.util.Log;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

import halwarsing.net.halchatandroid.R;
import halwarsing.net.halchatandroid.encryption.PasswordGenerator;
import halwarsing.net.halchatandroid.type.Emoji;
import halwarsing.net.halchatandroid.type.HCMessage;

//Библиотека всех основных независимых функций для оптимизации часто используемых функций
public class HalChatFunctionsLib {
    /**
     * Ставит картинку из HalDrive в ImageView. Если файла нет на устройстве, он скачивается, и future завершается
     * в фоновом потоке, поэтому View меняется только в UI-потоке и только пока экран жив и View ждёт этот же файл
     * (строка списка могла уже достаться другому). Вызывать из UI-потока
     *
     * @param activity Экран с ImageView
     * @param hd HalDrive
     * @param fileId ID файла (может быть null - тогда ничего не делает)
     * @param view ImageView
     * @return void
     */
    public static void setImageFromHalDrive(Activity activity,HalDrive hd,String fileId,ImageView view) {
        view.setTag(R.id.halDriveImage,fileId);
        if(fileId==null)return;
        hd.getFileForView(fileId).thenAccept(file->activity.runOnUiThread(()->{
            if(file==null||!isAliveContext(activity)||!fileId.equals(view.getTag(R.id.halDriveImage)))return;
            view.setImageBitmap(BitmapFactory.decodeFile(file.getAbsolutePath()));
        })).exceptionally(error->{
            Log.e("HCFL","Unable to load image "+fileId,error);
            return null;
        });
    }

    /**
     * Скачивает документ из HalDrive (если его нет на устройстве) и открывает как PDF прямо из папки приложения
     * через HalDriveFileProvider: без копии в Загрузки и без разрешений на память
     *
     * @param activity Экран
     * @param hd HalDrive
     * @param fileId ID файла в HalDrive
     * @param name Имя документа без расширения, его видит приложение для PDF
     * @return void
     */
    public static void openPdfFromHalDrive(Activity activity,HalDrive hd,String fileId,String name) {
        Toast.makeText(activity,"Подождите, идёт загрузка...",Toast.LENGTH_SHORT).show();
        hd.getFileById(fileId).whenComplete((file,error)->activity.runOnUiThread(()->{
            if(!isAliveContext(activity))return;
            if(file==null||!file.exists()) {
                Log.e("HCFL","Unable to load pdf "+fileId,error);
                Toast.makeText(activity,"Не удалось загрузить документ, проверьте интернет",Toast.LENGTH_SHORT).show();
                return;
            }
            Intent open=new Intent(Intent.ACTION_VIEW);
            open.setDataAndType(HalDriveFileProvider.getUri(activity,fileId,name+".pdf"),"application/pdf");
            open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                activity.startActivity(Intent.createChooser(open,"Открыть PDF"));
            } catch(ActivityNotFoundException e) {
                Toast.makeText(activity,R.string.file_no_app,Toast.LENGTH_SHORT).show();
            }
        }));
    }

    /**
     * Текст сообщения для уведомления и списка чатов. Без текста - что в сообщении: голосовое, пиксель, опрос, файлы
     *
     * @param context Контекст (строки)
     * @param msg Сообщение (может быть null)
     * @param text Расшифрованный текст (может быть null)
     * @return Текст или подпись содержимого
     */
    public static String getMessagePreview(Context context,HCMessage msg,String text) {
        if(text!=null&&!text.trim().isEmpty())return text;
        if(msg==null)return text==null?"":text;
        if(msg.recordMic!=null&&!msg.recordMic.equals("-1"))return context.getString(R.string.preview_voice);
        if(msg.pixelId>0)return context.getString(R.string.preview_pixel);
        if(msg.type==4)return context.getString(R.string.preview_poll);
        int files=0;
        for(int i=0;msg.attachments!=null&&i<msg.attachments.length();i++) {
            String id=msg.attachments.optString(i,"");
            if(!id.isEmpty()&&!id.equals("-1"))files++;
        }
        if(files==1)return context.getString(R.string.preview_file);
        if(files>1)return context.getResources().getQuantityString(R.plurals.preview_files,files,files);
        return text==null?"":text;
    }

    //Chat password
    //32 - длина авто-пароля чата, как generatePassword на вебе
    private static final int AUTO_PASSWORD_LENGTH=32;
    //8 и 100 - границы своего пароля чата, как на вебе
    private static final int MIN_PASSWORD_LENGTH=8;
    private static final int MAX_PASSWORD_LENGTH=100;

    /**
     * Пароль нового чата, который создаётся сам («Создать чат» / «Начать чат» без своего пароля)
     *
     * @return Случайный пароль из 32 символов
     */
    public static String generateChatPassword() {
        char[] chars=PasswordGenerator.generatePassword(AUTO_PASSWORD_LENGTH);
        String password=new String(chars);
        PasswordGenerator.clearPassword(chars);
        return password;
    }

    /**
     * Нижняя панель «Пароль чата» (layout/sheet_chat_password): пароль и повтор от 8 до 100 символов,
     * «Придумать за меня» заполняет оба поля и показывает пароль. При ошибке панель не закрывается
     *
     * @param activity Экран
     * @param confirmText Подпись кнопки подтверждения: «Создать чат» у группы, «Начать чат» у личного чата
     * @param onPassword Получает пароль после подтверждения
     * @return void
     */
    public static void showChatPasswordDialog(Activity activity,int confirmText,Consumer<String> onPassword) {
        BottomSheetDialog sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_chat_password);
        // Сразу полностью: в свёрнутой панели клавиатура закрывает кнопки
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        EditText passwordInput=sheet.findViewById(R.id.chatPassword);
        EditText repeatInput=sheet.findViewById(R.id.chatPasswordRepeat);
        Button confirmBtn=sheet.findViewById(R.id.chatPasswordConfirm);
        confirmBtn.setText(confirmText);

        sheet.findViewById(R.id.chatPasswordGen).setOnClickListener((View v)->{
            String password=generateChatPassword();
            passwordInput.setText(password);
            repeatInput.setText(password);
            // Без маски, как setPasswordVisible(true) на вебе; «глаз» TextInputLayout дальше переключает как обычно
            passwordInput.setTransformationMethod(null);
            repeatInput.setTransformationMethod(null);
        });
        sheet.findViewById(R.id.chatPasswordCancel).setOnClickListener((View v)->sheet.dismiss());
        confirmBtn.setOnClickListener((View v)->{
            String password=passwordInput.getText().toString();
            if(password.length()<MIN_PASSWORD_LENGTH) {
                Toast.makeText(activity,"Пароль должен быть не короче 8 символов",Toast.LENGTH_SHORT).show();
            } else if(password.length()>MAX_PASSWORD_LENGTH) {
                Toast.makeText(activity,"Пароль должен быть не длиннее 100 символов",Toast.LENGTH_SHORT).show();
            } else if(!password.equals(repeatInput.getText().toString())) {
                Toast.makeText(activity,"Пароли не совпадают",Toast.LENGTH_SHORT).show();
            } else {
                sheet.dismiss();
                onPassword.accept(password);
            }
        });
        sheet.show();
    }

    /**
     * Жив ли экран контекста. Нужна перед отложенной загрузкой (файл докачался, экран уже закрыт): Glide.with(уничтоженный экран)
     * бросает IllegalArgumentException и роняет приложение
     *
     * @param context Контекст (Activity, View.getContext() или контекст приложения)
     * @return false - экран уничтожен или закрывается, true - жив или это не экран
     */
    public static boolean isAliveContext(Context context) {
        Context c=context;
        while(c instanceof ContextWrapper) {
            if(c instanceof Activity) {
                Activity activity=(Activity)c;
                return !activity.isFinishing()&&!activity.isDestroyed();
            }
            c=((ContextWrapper)c).getBaseContext();
        }
        return true;
    }

    private static final String[] titles_seconds=new String[]{"секунду","секунды","секунд"};
    private static final String[] titles_minutes=new String[]{"минуту","минуты","минут"};
    private static final String[] titles_hours=new String[]{"час","часа","часов"};
    private static final String[] titles_days=new String[]{"день","дня","дней"};
    private static final String[] titles_weeks=new String[]{"неделю","недели","недель"};
    private static final String[] titles_months=new String[]{"месяц","месяца","месяцев"};
    private static final String TAG="HCFLib";

    private static final HashMap<String,Integer> emojiMap=createEmojiMap();

    private static HashMap<String,Integer> createEmojiMap() {
        HashMap<String, Integer> map = new HashMap<>();
        map.put("cringe", R.drawable.cringe);
        map.put("grinning",R.drawable.grinning);
        map.put("grinning_big_eyes",R.drawable.grinning_big_eyes);
        map.put("grinning_smiling_eyes",R.drawable.grinning_smiling_eyes);
        map.put("grinning_squinting",R.drawable.grinning_squinting);
        map.put("grinning_with_sweat",R.drawable.grinning_with_sweat);
        map.put("rolling_on_the_floor_laughing",R.drawable.rolling_on_the_floor_laughing);
        map.put("sad",R.drawable.sad);
        map.put("smile",R.drawable.smile);
        map.put("upside_down_smile",R.drawable.upside_down_smile);
        return map;
    }

    //Чтение текста из соединения
    public static String getStringFromConnection(HttpsURLConnection connection) throws IOException {
        InputStream inputStream=connection.getInputStream();
        BufferedReader reader=new BufferedReader(new InputStreamReader(inputStream));
        StringBuilder jsonBuilder=new StringBuilder();
        String line;
        while ((line=reader.readLine())!=null) {
            jsonBuilder.append(line);
        }

        reader.close();
        inputStream.close();

        return jsonBuilder.toString();
    }

    /**
     * Токен пользователя в запрос. В режиме RELAY ещё и в X-HalChat-Cookie: Cookie Yandex Cloud Functions отбрасывает
     *
     * @param connection Соединение до отправки
     * @param codeUser Токен пользователя
     * @return void
     */
    private static void setAuthHeaders(HttpsURLConnection connection,String codeUser) {
        connection.setRequestProperty("Cookie","uid="+codeUser);
        if(NetRoute.isRelay())connection.setRequestProperty("X-HalChat-Cookie","uid="+codeUser);
    }

    //Создание GET запроса
    public static HttpsURLConnection getHTTPSRequest(String urls, String codeUser) throws IOException {
        URL url=new URL(NetRoute.rewrite(urls));
        HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
        connection.setDoOutput(true);
        connection.setDoInput(true);
        connection.setRequestMethod("GET");
        setAuthHeaders(connection,codeUser);
        return connection;
    }

    //Создание POST запроса
    public static HttpsURLConnection postHTTPSRequest(String urls,String postData,String codeUser) throws IOException {
        URL url=new URL(NetRoute.rewrite(urls));
        HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
        connection.setDoOutput(true);
        connection.setDoInput(true);
        connection.setRequestMethod("POST");
        connection.setRequestProperty( "Content-Type", "application/x-www-form-urlencoded");
        connection.setRequestProperty("charset","utf-8");
        connection.setRequestProperty("Content-Length", Integer.toString(postData.length()));
        setAuthHeaders(connection,codeUser);
        connection.setUseCaches(false);
        DataOutputStream wr=new DataOutputStream(connection.getOutputStream());
        wr.write(postData.getBytes(StandardCharsets.UTF_8));
        return connection;
    }

    public static HttpsURLConnection postHTTPSRequestWithoutData(String urls, String codeUser) throws IOException {
        URL url=new URL(NetRoute.rewrite(urls));
        HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
        connection.setDoOutput(true);
        connection.setDoInput(true);
        connection.setRequestMethod("POST");
        setAuthHeaders(connection,codeUser);
        connection.setUseCaches(false);
        return connection;
    }

    public static HttpsURLConnection postJSONHTTPSRequest(String urls, JSONObject postDataJSON, String codeUser) throws IOException {
        byte[] postDataBytes = postDataJSON.toString().getBytes(StandardCharsets.UTF_8);

        URL url = new URL(NetRoute.rewrite(urls));
        HttpsURLConnection conn = (HttpsURLConnection) url.openConnection();
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Accept", "application/json");
        setAuthHeaders(conn,codeUser);
        conn.setUseCaches(false);
        conn.setFixedLengthStreamingMode(postDataBytes.length);

        conn.connect();

        try (OutputStream os = conn.getOutputStream()) {
            os.write(postDataBytes);
            os.flush();
        }

        return conn;
    }

    private static String readStream(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = is.read(buffer)) != -1) {
            baos.write(buffer, 0, read);
        }
        return baos.toString(StandardCharsets.UTF_8.name());
    }

    public static byte[] hexStringToByteArray(String s) {
        int len = s.length();
        byte[] data = new byte[(len+1) / 2];
        for (int i = 0; i < len; i += 2) {
            data[i / 2] = (byte) ((Character.digit(s.charAt(i), 16) << 4)+((i+1)!=len?Character.digit(s.charAt(i+1), 16):0));
        }
        return data;
    }

    protected static final char[] HEX_ARRAY = "0123456789abcdef".toCharArray();
    public static String bytesToHex(byte[] bytes) {
        char[] hexChars = new char[bytes.length * 2];
        for (int j = 0; j < bytes.length; j++) {
            int v = bytes[j] & 0xFF;
            hexChars[j * 2] = HEX_ARRAY[v >>> 4];
            hexChars[j * 2 + 1] = HEX_ARRAY[v & 0x0F];
        }
        return new String(hexChars);
    }

    public static void setClipboard(Context context, String label,String text) {
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        android.content.ClipData clip = android.content.ClipData.newPlainText(label, text);
        clipboard.setPrimaryClip(clip);
    }

    public static String getContentType(File file) {
        // Сначала пытаемся получить MIME-тип по расширению
        String extension = getFileExtension(file);
        if (extension != null) {
            String mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase());
            if (mimeType != null) {
                return mimeType;
            }
        }
        // Если не получилось, пробуем через URLConnection
        String type=URLConnection.guessContentTypeFromName(file.getName());
        if(type==null) {
            return "*/*";
        }
        return type;
    }

    public static String getFileExtension(File file) {
        String name = file.getName();
        int lastIndex = name.lastIndexOf(".");
        if (lastIndex != -1) {
            return name.substring(lastIndex + 1);
        }
        return null;
    }

    public static String case_num(int number,String[] titles,int[] cases) {
        return titles[(number%100>4&&number%100<20)?2:cases[Math.min(number % 10, 5)]];
    }

    public static String getTimeFromSeconds(int seconds) {
        if (seconds<60) {
            return seconds+" "+case_num(seconds,titles_seconds,new int[]{2, 0, 1, 1, 1, 2})+" назад";
        } else if (seconds<3600) {
            int minutes=seconds/60;
            return minutes+" "+case_num(minutes,titles_minutes,new int[]{2,0,1,1,1,2})+" назад";
        } else if (seconds<86400) {
            int hours=seconds/3600;
            return hours+" "+case_num(hours,titles_hours,new int[]{2,0,1,1,1,2})+" назад";
        } else if (seconds<604800) {
            int days=seconds/86400;
            return days+" "+case_num(days,titles_days,new int[]{2,0,1,1,1,2})+" назад";
        } else if (seconds<2592000) {
            int weeks=seconds/604800;
            return weeks+" "+case_num(weeks,titles_weeks,new int[]{2,0,1,1,1,2})+" назад";
        } else if (seconds<31536000) {
            int months=seconds/2592000;
            return months+" "+case_num(months,titles_months,new int[]{2,0,1,1,1,2})+" назад";
        } else {
            int years=seconds/31536000;
            return years+" "+(years==1?"год":(years<5?"года":"лет"))+" назад";
        }
    }

    public static String getFileNameFromUri(ContentResolver contentResolver, Uri uri) {
        String fileName = null;
        Cursor cursor = null;
        try {
            String[] projection = {OpenableColumns.DISPLAY_NAME};
            cursor = contentResolver.query(uri, projection, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                fileName = cursor.getString(nameIndex);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return fileName;
    }

    /**
     * Размер файла из системного выбора
     *
     * @param contentResolver ContentResolver
     * @param uri Файл
     * @return Размер в байтах, 0 - неизвестен
     */
    public static long getFileSizeFromUri(ContentResolver contentResolver,Uri uri) {
        try(Cursor cursor=contentResolver.query(uri,new String[]{OpenableColumns.SIZE},null,null,null)) {
            if(cursor==null||!cursor.moveToFirst())return 0;
            int index=cursor.getColumnIndex(OpenableColumns.SIZE);
            return index<0?0:cursor.getLong(index);
        }
    }

    public static void copyFile(File src, File dst) throws IOException {
        InputStream in = new FileInputStream(src);
        try {
            OutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[1024];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    public static Spannable replaceEmojis(Context context, TextView textView, HalChat hc, String text) {
        if(text.isEmpty()||text==null)return null;

        textView.setTag(text);

        final SpannableString spannableString=new SpannableString(text);

        Pattern pattern= Pattern.compile("\\[emoji-([0-9]+)\\]");
        Matcher matcher=pattern.matcher(text);

        final int size = (int) (textView.getTextSize() * 1.2);

        while(matcher.find()) {
            long emojiId=Long.parseLong(matcher.group(1));
            Emoji emoji=hc.EPSystem.getEmojiById(emojiId);

            if(emoji!=null) {
                /*Drawable drawable= ResourcesCompat.getDrawable(context.getResources(),emojiResId,null);

                drawable.setBounds(0,0,50,50);
                PaddedImageSpan imageSpan=new PaddedImageSpan(context,drawable,5,10);

                spannableString.setSpan(imageSpan,matcher.start(),matcher.end(),Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);*/

                Drawable placeholderDrawable = new ColorDrawable(Color.TRANSPARENT);
                placeholderDrawable.setBounds(0, 0, size, size);

                // Создание ImageSpan
                final PaddedImageSpan placeholderSpan = new PaddedImageSpan(context,placeholderDrawable,5,10);

                spannableString.setSpan(placeholderSpan, matcher.start(), matcher.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

                hc.hd.getFileForView(emoji.image).thenAccept(fileIcon->{
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if(!text.equals(textView.getTag())||!isAliveContext(context))return;
                        Glide.with(context)
                                .asDrawable()
                                .load(fileIcon)
                                .override(size, size)
                                .into(new CustomTarget<Drawable>() {
                                    @Override
                                    public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                                        if(!text.equals(textView.getTag()))return;
                                        resource.setBounds(0, 0, size, size);
                                        PaddedImageSpan readyImageSpan = new PaddedImageSpan(context, resource, 5, 10);

                                        int start = spannableString.getSpanStart(placeholderSpan);
                                        int end = spannableString.getSpanEnd(placeholderSpan);

                                        if (start != -1 && end != -1) {
                                            spannableString.removeSpan(placeholderSpan);
                                            spannableString.setSpan(readyImageSpan, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

                                            textView.setText(spannableString);
                                        }
                                    }

                                    @Override
                                    public void onLoadCleared(@Nullable Drawable placeholder) {

                                    }

                                    @Override
                                    public void onLoadFailed(@Nullable Drawable errorDrawable) {

                                    }
                                });
                    });
                });
            }


        }
        return spannableString;
    }

    public static double round(double value, int places) {
        if(places<0)return 0.0;

        BigDecimal bd=BigDecimal.valueOf(value);
        bd=bd.setScale(places, RoundingMode.HALF_UP);
        return bd.doubleValue();
    }

    public static long getLongCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return 0L;
        return cursor.getLong(idx);
    }

    public static int getIntCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return 0;
        return cursor.getInt(idx);
    }

    public static String getStringCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return "";
        return cursor.getString(idx);
    }

    public static short getShortCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return 0;
        return cursor.getShort(idx);
    }

    public static float getFloatCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return 0.0f;
        return cursor.getFloat(idx);
    }

    public static double getDoubleCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return 0.0;
        return cursor.getDouble(idx);
    }

    public static byte[] getBlobCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return new byte[]{};
        return cursor.getBlob(idx);
    }

    public static JSONObject getJSONObjectCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return new JSONObject();

        String text=cursor.getString(idx);

        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            Log.e(TAG,"Error getJSONObject from Cursor: ",e);
            return new JSONObject();
        }
    }

    public static JSONArray getJSONArrayCursor(Cursor cursor, String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return new JSONArray();

        String text=cursor.getString(idx);

        try {
            return new JSONArray(text);
        } catch (JSONException e) {
            Log.e(TAG,"Error getJSONArray from Cursor: ",e);
            return new JSONArray();
        }
    }

    public static boolean getBooleanCursor(Cursor cursor,String name) {
        int idx=cursor.getColumnIndex(name);
        if(idx<0)return false;

        return cursor.getInt(idx)>0;
    }

    /**
     * Короткое число просмотров, как formatViews на вебе: до 999 как есть, дальше 1,5К / 12К / 1,2М
     *
     * @param n Число просмотров
     * @return Короткая запись
     */
    public static String formatViews(long n) {
        if(n<1000)return String.valueOf(n);
        if(n<1000000)return (n<10000?oneDecimal(n/100):String.valueOf(n/1000))+"К";
        return (n<10000000?oneDecimal(n/100000):String.valueOf(n/1000000))+"М";
    }

    //tenths - число в десятых: 15 → «1,5», 10 → «1»
    private static String oneDecimal(long tenths) {
        return tenths%10==0?String.valueOf(tenths/10):(tenths/10)+","+(tenths%10);
    }

    /**
     * Полное число с пробелами между разрядами, как toLocaleString("ru-RU") на вебе: 1 534
     *
     * @param n Число
     * @return Запись числа
     */
    public static String formatCount(long n) {
        return String.format(new Locale("ru"),"%,d",n);
    }
}

