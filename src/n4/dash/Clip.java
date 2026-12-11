package n4.dash;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;

/** Agent clipboard bridge (Android 10+ only lets the focused app touch the clipboard, so this is a
 *  transparent activity that takes focus for a moment).
 *    read : am start -n n4.dash/.Clip              -> /sdcard/Android/data/n4.dash/files/clip.txt
 *    write: am start -n n4.dash/.Clip --es b64 <base64 utf-8 text>
 *  Typing into any app = write, then `input keyevent 279` (paste): exact text, no autocorrect. */
public class Clip extends Activity {
    boolean done;
    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has || done) return;
        done = true;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            String b64 = getIntent().getStringExtra("b64");
            File out = new File(getExternalFilesDir(null), "clip.txt");
            if (b64 != null) {
                cm.setPrimaryClip(ClipData.newPlainText("n4", new String(Base64.decode(b64, Base64.DEFAULT), "UTF-8")));
                try (FileOutputStream o = new FileOutputStream(new File(getExternalFilesDir(null), "clip.set"))) { o.write("ok".getBytes()); }
            } else {
                ClipData c = cm.getPrimaryClip();
                CharSequence t = c == null || c.getItemCount() == 0 ? "" : c.getItemAt(0).coerceToText(this);
                try (FileOutputStream o = new FileOutputStream(out)) { o.write(t.toString().getBytes("UTF-8")); }
            }
        } catch (Exception e) { }
        finish(); overridePendingTransition(0, 0);
    }
}
