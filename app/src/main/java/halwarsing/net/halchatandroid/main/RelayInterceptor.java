package halwarsing.net.halchatandroid.main;

import androidx.annotation.NonNull;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Добавляется в OkHttpClient для REST (sharedClient в HalChat, staticClient в HalNetAPI).
 * В обычном режиме считает ошибки прямых запросов, в режиме релея переписывает адрес на функцию.
 * В клиент WebSocketService НЕ добавлять: wss через функцию не ходит.
 */
public final class RelayInterceptor implements Interceptor {
    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request req=chain.request();
        if(!NetRoute.isKnownHost(req.url().host()))return chain.proceed(req);

        if(NetRoute.isRelay()) {
            //Без WebSocketService (приложение в фоне) опроса нет: прямой путь перепроверяем отсюда, не чаще раза в 60 с
            NetRoute.maybeRecheckDirect();
            RequestBody body=req.body();
            if(body!=null&&NetRoute.isUploadBlocked(body.contentLength()))throw new IOException("Relay: request body is larger than "+NetRoute.RELAY_MAX_UPLOAD);
            Request.Builder b=req.newBuilder().url(NetRoute.rewrite(req.url()));
            String cookie=req.header("Cookie");
            if(cookie!=null)b.header("X-HalChat-Cookie",cookie);
            return chain.proceed(b.build());
        }

        try {
            Response r=chain.proceed(req);
            NetRoute.reportDirect(true);
            return r;
        } catch(IOException e) {
            if(!chain.call().isCanceled())NetRoute.reportDirect(false);
            throw e;
        }
    }
}
