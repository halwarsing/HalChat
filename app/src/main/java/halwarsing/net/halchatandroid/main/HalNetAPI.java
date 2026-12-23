package halwarsing.net.halchatandroid.main;

import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class HalNetAPI {
    private static final String TAG="HALNETAPI";
    private static final String API_URL="https://halwarsing.net/api/api";

    private final OkHttpClient client;
    private final String codeUser;

    private static final OkHttpClient staticClient = new OkHttpClient.Builder()
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(HalDevice::addUserAgent)
            .addInterceptor(new RelayInterceptor())
            .build();

    public HalNetAPI(OkHttpClient client, String codeUser) {
        this.client=client;
        this.codeUser=codeUser;
    }

    public CompletableFuture<JSONObject> apiGet(String reqAction, JSONObject params) {
        CompletableFuture<JSONObject> future=new CompletableFuture<>();

        HttpUrl.Builder urlBuilder=HttpUrl.parse(API_URL).newBuilder();
        urlBuilder.addQueryParameter("req",reqAction);

        if(params!=null) {
            Iterator<String> keys=params.keys();
            while(keys.hasNext()) {
                String key=keys.next();
                try {
                    urlBuilder.addQueryParameter(key,String.valueOf(params.get(key)));
                } catch (Exception e) {
                    Log.e(TAG, "Error parse param: "+key,e);
                }
            }
        }

        Request request=new Request.Builder()
                .url(urlBuilder.build())
                .addHeader("Cookie","uid="+codeUser)
                .get()
                .build();

        executeRequest(request, future);
        return future;
    }

    public CompletableFuture<JSONObject> apiReq(String reqAction, JSONObject params) {
        CompletableFuture<JSONObject> future = new CompletableFuture<>();

        HttpUrl url = HttpUrl.parse(API_URL).newBuilder()
                .addQueryParameter("req", reqAction)
                .build();

        FormBody.Builder formBuilder=new FormBody.Builder();

        if(params!=null) {
            Iterator<String> keys=params.keys();
            while(keys.hasNext()) {
                String key=keys.next();
                try {
                    formBuilder.add(key,String.valueOf(params.get(key)));
                } catch (Exception e) {
                    Log.e(TAG,"Error add param: "+key,e);
                }
            }
        }

        RequestBody body=formBuilder.build();

        Request request = new Request.Builder()
                .url(url)
                .addHeader("Cookie", "uid=" + codeUser)
                .post(body)
                .build();

        executeRequest(request, future);
        return future;
    }

    /**
     * Страница моих друзей или подписок, новые сверху
     *
     * @param type 0 - друзья, 1 - подписчики, 2 - мои подписки
     * @param lastId -1 - первая страница, дальше lastId из ответа
     * @return Future с ответом: results [{id,nickname,icon,isBot}], lastId (-2 - больше нет)
     */
    public CompletableFuture<JSONObject> getSubscriptions(int type,long lastId) {
        JSONObject params=new JSONObject();
        try {
            params.put("type",type);
            params.put("limit",100);
            params.put("lastId",lastId);
        } catch (Exception e) {
            Log.e(TAG,"getSubscriptions",e);
        }
        return apiReq("getSubscriptions",params);
    }

    //Without User
    public static CompletableFuture<JSONObject> apiReqWU(String reqAction, JSONObject params) {
        CompletableFuture<JSONObject> future = new CompletableFuture<>();

        HttpUrl url = HttpUrl.parse(API_URL).newBuilder()
                .addQueryParameter("req", reqAction)
                .build();

        FormBody.Builder formBuilder=new FormBody.Builder();

        if(params!=null) {
            Iterator<String> keys=params.keys();
            while(keys.hasNext()) {
                String key=keys.next();
                try {
                    formBuilder.add(key,String.valueOf(params.get(key)));
                } catch (Exception e) {
                    Log.e(TAG,"Error add param: "+key,e);
                }
            }
        }

        RequestBody body=formBuilder.build();

        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .build();

        staticClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                Log.e(TAG, "Ошибка сети при запросе: " + request.url(), e);
                future.completeExceptionally(e);
            }

            @Override
            public void onResponse(Call call, Response response) {
                try {
                    if (!response.isSuccessful()) {
                        Log.e(TAG, "Сервер вернул ошибку HTTP " + response.code());
                        JSONObject errorJson = new JSONObject();
                        errorJson.put("errorCode", response.code());
                        errorJson.put("error", "HTTP Error: " + response.code());
                        future.complete(errorJson);
                        return;
                    }

                    String responseData = response.body() != null ? response.body().string() : "{}";
                    JSONObject jsonResponse = new JSONObject(responseData);
                    future.complete(jsonResponse);

                } catch (Exception e) {
                    Log.e(TAG, "Ошибка парсинга ответа: " + request.url(), e);
                    future.completeExceptionally(e);
                } finally {
                    if (response.body() != null) {
                        response.body().close();
                    }
                }
            }
        });

        return future;
    }

    private void executeRequest(Request request, CompletableFuture<JSONObject> future) {
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                Log.e(TAG, "Ошибка сети при запросе: " + request.url(), e);
                future.completeExceptionally(e);
            }

            @Override
            public void onResponse(Call call, Response response) {
                try {
                    if (!response.isSuccessful()) {
                        Log.e(TAG, "Сервер вернул ошибку HTTP " + response.code());
                        JSONObject errorJson = new JSONObject();
                        errorJson.put("errorCode", response.code());
                        errorJson.put("error", "HTTP Error: " + response.code());
                        future.complete(errorJson);
                        return;
                    }

                    String responseData = response.body() != null ? response.body().string() : "{}";
                    JSONObject jsonResponse = new JSONObject(responseData);
                    future.complete(jsonResponse);

                } catch (Exception e) {
                    Log.e(TAG, "Ошибка парсинга ответа: " + request.url(), e);
                    future.completeExceptionally(e);
                } finally {
                    if (response.body() != null) {
                        response.body().close();
                    }
                }
            }
        });
    }
}
