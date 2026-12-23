package halwarsing.net.halchatandroid.main;

import android.os.SystemClock;

import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.BufferedSink;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

public class ProgressRequestBody extends RequestBody {
    private final File file;
    private final String contentType;
    private final ProgressCallback listener;

    public interface ProgressCallback {
        void onProgressUpdate(long loaded,long total);
    }

    //Не чаще 2 раз в секунду, но конец файла сообщается всегда
    private static final long PROGRESS_MS=500;

    public ProgressRequestBody(File file, String contentType, ProgressCallback listener) {
        this.file = file;
        this.contentType = contentType;
        this.listener = listener;
    }

    @Override
    public MediaType contentType() {
        return MediaType.parse(contentType);
    }

    @Override
    public long contentLength() {
        return file.length();
    }

    @Override
    public void writeTo(BufferedSink sink) throws IOException {
        long fileLength = file.length();
        byte[] buffer = new byte[65536];
        try (FileInputStream in = new FileInputStream(file)) {
            long uploaded=0,lastTime=0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                uploaded += read;
                sink.write(buffer, 0, read);
                long now=SystemClock.elapsedRealtime();
                if(listener!=null&&(uploaded>=fileLength||now-lastTime>=PROGRESS_MS)) {
                    listener.onProgressUpdate(uploaded,fileLength);
                    lastTime=now;
                }
            }
        }
    }
}