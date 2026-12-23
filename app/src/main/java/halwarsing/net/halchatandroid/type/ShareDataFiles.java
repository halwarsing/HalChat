package halwarsing.net.halchatandroid.type;

import android.net.Uri;

import java.util.ArrayList;

public class ShareDataFiles extends ShareData {
    private ArrayList<Uri> files;

    public ShareDataFiles(ArrayList<Uri> files) {
        this.files=files;
    }

    public ArrayList<Uri> getFiles() {
        return files;
    }
}
