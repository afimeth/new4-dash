package n4.dash;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** New4 Dashboard — a phone remote for an Android TV box. Room 1: TV (remote over the n4remote HTTP server on the box).
 *  Box addresses and the auth token come from res/values/config.xml (see config.example.xml). */
public class Dash extends Activity {
    static final int REMOTE_PORT = 7070;
    static String[] HOSTS;
    static final int[] PAL = {0xffff2d95, 0xff7a5cff, 0xff00e5ff, 0xff7a5cff, 0xffff2d95};
    static String TOKEN;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService net = Executors.newSingleThreadExecutor();
    final ExecutorService poll = Executors.newSingleThreadExecutor();
    volatile String host;
    float d;
    Card card;
    TextView status, castChip;
    boolean resumed, cast;
    String lastTitle, castTo = "";
    long sinkAt;
    volatile float bpm;  // from Deezer for the current track, 0 = unknown
    float hue;  // palette shift, moved by touches

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TOKEN = getString(getResources().getIdentifier("token", "string", getPackageName()));
        String[] boxes = boxHosts(this);
        HOSTS = new String[boxes.length];
        for (int i = 0; i < boxes.length; i++) HOSTS[i] = "http://" + boxes[i] + ":" + REMOTE_PORT;
        d = getResources().getDisplayMetrics().density;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(0xff0b0b10);
        getWindow().setNavigationBarColor(0xff0b0b10);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff0b0b10);
        root.setPadding(dp(16), dp(14), dp(16), dp(10));
        setContentView(root);

        // header: wordmark, rooms, connection dot
        LinearLayout top = row();
        TextView mark = text("NEW4", 15, Typeface.BOLD, 0xffffffff);
        mark.setLetterSpacing(0.25f);
        top.addView(mark);
        top.addView(space(14));
        top.addView(chip("TV", true, null));
        top.addView(chip("Cihazlar", false, null));
        top.addView(chip("Ses", false, null));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        status = text("●", 16, Typeface.BOLD, 0xff555566);
        top.addView(status);
        root.addView(top);
        root.addView(space(12));

        card = new Card(this);
        root.addView(card, new LinearLayout.LayoutParams(-1, dp(118)));
        root.addView(space(8));
        LinearLayout media = row();
        media.setGravity(Gravity.CENTER);
        media.addView(btn("⏮", 56, () -> get("/media?c=prev")));
        media.addView(space(18));
        media.addView(btn("⏯", 70, () -> get("/media?c=toggle")));
        media.addView(space(18));
        media.addView(btn("⏭", 56, () -> get("/media?c=next")));
        root.addView(media);
        root.addView(space(12));

        Pad pad = new Pad(this);
        root.addView(pad, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(space(12));

        LinearLayout nav = row();
        nav.setGravity(Gravity.CENTER);
        nav.addView(btn("↩", 52, () -> get("/key?c=4")));
        nav.addView(space(10));
        nav.addView(btn("⌂", 52, () -> get("/key?c=3")));
        nav.addView(space(10));
        nav.addView(btn("⌨", 52, this::keyboard));
        nav.addView(space(10));
        nav.addView(btn("−", 52, () -> get("/vol?d=down")));
        nav.addView(space(10));
        nav.addView(btn("⊘", 52, () -> get("/vol?d=mute")));
        nav.addView(space(10));
        nav.addView(btn("+", 52, () -> get("/vol?d=up")));
        root.addView(nav);
        root.addView(space(12));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout apps = row();
        String[][] list = {{"SmartTube", "org.smarttube.stable"}, {"YouTube", "com.google.android.youtube.tv"},
                {"Netflix", "com.netflix.ninja"}, {"Moonlight", "com.limelight.root"}, {"Stremio", "com.stremio.one"},
                {"Kodi", "org.xbmc.kodi"}, {"tabii", "com.trt.tabii.android"}, {"Disney+", "com.disney.disneyplus"},
                {"Prime", "com.amazon.amazonvideo.livingroom"}, {"Exxen", "com.exxen.android"}};
        for (String[] a : list) { apps.addView(chip(a[0], false, () -> get("/launch?p=" + a[1]))); apps.addView(space(8)); }
        hs.addView(apps);
        root.addView(hs);
        root.addView(space(10));

        LinearLayout bottom = row();
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        castChip = chip("Ses: Kutu", false, this::chooseOutput);
        bottom.addView(castChip);
        bottom.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        TextView sig = new TextView(this);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("NEW4 · powered by ");
        sb.setSpan(new android.text.style.ForegroundColorSpan(0x55ffffff), 0, sb.length(), 0);
        int st = sb.length(); sb.append("agent");
        sb.setSpan(new android.text.style.ForegroundColorSpan(0xd9d97857), st, sb.length(), 0);
        sig.setText(sb); sig.setTextSize(10); sig.setLetterSpacing(0.08f);
        bottom.addView(sig);
        root.addView(bottom);
        agentIntent(getIntent());
    }

    // ------------------------------------------------------------------ net

    void get(final String path) {
        net.execute(() -> fetch(path, false));
    }

    byte[] fetch(String path, boolean quiet) {
        String[] order = HOSTS;
        if (host != null) { order = new String[HOSTS.length + 1]; order[0] = host; System.arraycopy(HOSTS, 0, order, 1, HOSTS.length); }
        for (String base : order) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
                // first configured host is the LAN one: short connect timeout
                c.setConnectTimeout(HOSTS.length > 0 && base.equals(HOSTS[0]) ? 700 : 2500); c.setReadTimeout(4000);
                c.setRequestProperty("X-N4", TOKEN);
                if (c.getResponseCode() != 200) { c.disconnect(); continue; }
                InputStream in = c.getInputStream(); ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192]; for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                in.close(); host = base; online(true); return o.toByteArray();
            } catch (Exception e) { }
        }
        host = null; online(false); return null;
    }

    void online(final boolean ok) { h.post(() -> status.setTextColor(ok ? 0xff3ddc84 : 0xffff4d6d)); }

    final Runnable tick = new Runnable() { public void run() {
        if (!resumed) return;
        poll.execute(() -> {
            byte[] r = fetch("/np", true);
            if (r != null) try {
                final JSONObject j = new JSONObject(new String(r, "UTF-8"));
                final String t = j.isNull("title") ? null : j.optString("title", null);
                Bitmap art = null;
                if (t != null && !t.equals(lastTitle)) {
                    byte[] a = fetch("/art", true);
                    if (a != null) art = BitmapFactory.decodeByteArray(a, 0, a.length);
                    bpm = 0; bpm = lookupBpm(j.optString("artist", ""), t);
                }
                final Bitmap fa = art;
                h.post(() -> {
                    boolean changed = t != null && !t.equals(lastTitle);
                    lastTitle = t;
                    card.set(t, j.optString("artist", ""), j.optBoolean("playing"), j.optLong("pos"), j.optLong("dur"),
                            j.optLong("age"), changed ? fa : card.art, changed);
                    cast = "1".equals(j.optString("cast")); castTo = j.optString("to", ""); paintCast();
                });
            } catch (Exception e) { }
            h.postDelayed(tick, 1000);
        });
    } };

    /** For agents over adb:  am start -n n4.dash/.Dash --ei sink 1|0  (start/stop the audio sink service). */
    void agentIntent(Intent i) {
        if (i == null || !i.hasExtra("sink")) return;
        if (i.getIntExtra("sink", 0) == 1) { sinkAt = SystemClock.elapsedRealtime(); startForegroundService(new Intent(this, Sink.class)); } else stopService(new Intent(this, Sink.class));
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); agentIntent(i); }

    @Override protected void onResume() { super.onResume(); resumed = true; card.start(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); resumed = false; card.stop(); h.removeCallbacks(tick); }

    void keyboard() {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setHint("TV'ye yazılacak metin");
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Klavye").setView(e)
                .setPositiveButton("Gönder", (di, w) -> {
                    try { get("/text?s=" + URLEncoder.encode(e.getText().toString(), "UTF-8")); get("/key?c=66"); } catch (Exception x) { }
                }).setNegativeButton("Vazgeç", null).show();
        e.requestFocus();
    }

    /** Where the box's sound goes: the box itself, this phone (Sink service), or a second receiver (an iPhone running n4sink). */
    void chooseOutput() {
        String[] items = {"Kutu (TV / USB)", "Bu telefon", "iPhone"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Ses çıkışı")
                .setItems(items, (di, w) -> {
                    String me = Sink.wifiIp();
                    if (w == 1) {
                        sinkAt = SystemClock.elapsedRealtime(); startForegroundService(new Intent(this, Sink.class));
                        cast = true; castTo = "pull"; paintCast();
                        get("/cast?to=pull");
                    } else {
                        stopService(new Intent(this, Sink.class));
                        cast = w == 2; castTo = ""; paintCast();
                        get(w == 2 ? "/cast?to=5s" + (me != null ? "&ex=" + me : "") : "/cast?on=0");
                    }
                }).show();
    }

    boolean toPhone() { return cast && "pull".equals(castTo); }

    void paintCast() {
        boolean op = toPhone();
        // box moved its sound elsewhere (TV tile, another agent): stop listening, but give a fresh start time to land
        if (!op && Sink.running && SystemClock.elapsedRealtime() - sinkAt > 8000) stopService(new Intent(this, Sink.class));
        castChip.setText(!cast ? "Ses: Kutu" : op ? "Ses: Telefon" : "Ses: iPhone");
        castChip.setTextColor(cast ? 0xff0b0b10 : 0xffe8e8f0);
        castChip.getBackground().setTint(cast ? 0xff7a5cff : 0x22ffffff);
    }

    /** Deezer tempo for artist + title (plain search; first hit). 0 if unknown. */
    float lookupBpm(String artist, String title) {
        try {
            String clean = title.replaceAll("[\\(\\[][^\\)\\]]*[\\)\\]]", " ").replaceAll("(?i)\\b(official|video|audio|lyrics?|klip|4k|hd)\\b", " ");
            String q = (clean.contains(" - ") ? clean : artist.replaceAll("(?i) - topic|vevo", "") + " " + clean).trim();
            JSONObject r = new JSONObject(httpGet("https://api.deezer.com/search?limit=1&q=" + URLEncoder.encode(q, "UTF-8")));
            long id = r.getJSONArray("data").getJSONObject(0).getLong("id");
            return (float) new JSONObject(httpGet("https://api.deezer.com/track/" + id)).optDouble("bpm", 0);
        } catch (Exception e) { return 0; }
    }

    /** Comma-separated box addresses from the "box_hosts" string resource, LAN address first. */
    static String[] boxHosts(Context ctx) {
        String raw = ctx.getString(ctx.getResources().getIdentifier("box_hosts", "string", ctx.getPackageName()));
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (String h : raw.split(",")) if (!h.trim().isEmpty()) out.add(h.trim());
        return out.toArray(new String[0]);
    }

    static String httpGet(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection(); c.setConnectTimeout(4000); c.setReadTimeout(5000);
        InputStream in = c.getInputStream(); ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n); in.close(); return o.toString("UTF-8");
    }

    // ------------------------------------------------------------------ ui helpers

    int dp(float v) { return (int) (v * d + 0.5f); }
    View space(int dpw) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpw), dp(dpw))); return v; }
    LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    TextView text(String s, float sp, int style, int color) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTypeface(Typeface.DEFAULT, style); t.setTextColor(color); return t;
    }

    void nudge(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        hue += 0.06f; card.invalidate();
    }

    TextView chip(String s, boolean on, final Runnable r) {
        TextView t = text(s, 13, Typeface.BOLD, on ? 0xff0b0b10 : (r == null ? 0x66e8e8f0 : 0xffe8e8f0));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(18)); g.setColor(on ? 0xffffffff : 0x22ffffff);
        t.setBackground(g); t.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6); t.setLayoutParams(lp);
        if (r != null) press(t, r);
        return t;
    }

    View btn(String glyph, int size, Runnable r) {
        Glow g = new Glow(this, glyph);
        g.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        press(g, r);
        return g;
    }

    void press(final View v, final Runnable r) {
        v.setOnTouchListener((vv, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { vv.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).start(); vv.setAlpha(0.8f); }
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                vv.animate().scaleX(1f).scaleY(1f).setInterpolator(new OvershootInterpolator(4)).setDuration(280).start(); vv.setAlpha(1f);
                if (e.getAction() == MotionEvent.ACTION_UP) { nudge(vv); r.run(); vv.invalidate(); }
            }
            return true;
        });
    }

    SweepGradient sweep(float cx, float cy, float rot) {
        int[] cols = new int[PAL.length];
        for (int i = 0; i < PAL.length; i++) {
            float[] hsv = new float[3]; Color.colorToHSV(PAL[i], hsv); hsv[0] = (hsv[0] + hue * 360) % 360; cols[i] = Color.HSVToColor(hsv);
        }
        SweepGradient s = new SweepGradient(cx, cy, cols, null);
        Matrix m = new Matrix(); m.setRotate(rot, cx, cy); s.setLocalMatrix(m);
        return s;
    }

    // ------------------------------------------------------------------ views

    /** Round glowing button with a glyph. */
    class Glow extends View {
        final String glyph; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        Glow(Context c, String g) { super(c); glyph = g; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), r = w / 2 - dp(3);
            p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(0xff16161e); c.drawCircle(w / 2, w / 2, r, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setShader(sweep(w / 2, w / 2, card.t * 360)); c.drawCircle(w / 2, w / 2, r, p);
            tp.setColor(0xffffffff); tp.setTextSize(w * 0.36f); tp.setTextAlign(Paint.Align.CENTER);
            c.drawText(glyph, w / 2, w / 2 - (tp.descent() + tp.ascent()) / 2, tp);
        }
    }

    /** Island-style now-playing card: spinning glow rim, cover, title, artist, progress, equalizer. Tap = play/pause. */
    class Card extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF(), ar = new RectF(); final Path clip = new Path();
        String title, artist; Bitmap art; boolean playing; long pos, dur, stampAt; float t; ValueAnimator an;
        final float[] bars = new float[4]; float pulse = 0.45f, glow; long lastFrame;
        Card(Context c) { super(c); setOnClickListener(v -> { nudge(v); get("/media?c=toggle"); }); }
        void set(String ti, String ar, boolean pl, long po, long du, long age, Bitmap b, boolean changed) {
            title = ti; artist = ar; playing = pl; pos = po + (pl ? age : 0); dur = du; stampAt = SystemClock.elapsedRealtime();
            if (changed) art = b; invalidate();
        }
        void start() {
            if (an != null) return;
            an = ValueAnimator.ofFloat(0, 1); an.setDuration(7000); an.setRepeatCount(ValueAnimator.INFINITE); an.setInterpolator(new LinearInterpolator());
            an.addUpdateListener(a -> { step(); invalidate(); ((View) getParent()).invalidate(); invalidateAll((ViewGroup) getParent()); });
            an.start();
        }
        void invalidateAll(ViewGroup g) { for (int i = 0; i < g.getChildCount(); i++) { View v = g.getChildAt(i); if (v instanceof Glow) v.invalidate(); else if (v instanceof ViewGroup) invalidateAll((ViewGroup) v); } }
        void stop() { if (an != null) { an.cancel(); an = null; } }

        /** Drive rim, glow and bars from the real signal (phone sink) or from the song's tempo, anchored to its position. */
        void step() {
            long nowMs = SystemClock.uptimeMillis(); float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (nowMs - lastFrame) / 1000f); lastFrame = nowMs;
            float[] lv = Sink.now(); float[] target = new float[4]; float speed;   // speed = rim turns per second
            if (lv != null) {
                float e = 0; for (int i = 0; i < 4; i++) { target[i] = lv[i]; e += lv[i]; }
                pulse = 0.55f + 0.45f * lv[0]; speed = 1 / 14f + e / 4 * 0.12f;
            } else if (playing && bpm > 0) {
                long p = pos + (SystemClock.elapsedRealtime() - stampAt);
                double beats = p * bpm / 60000.0; float frac = (float) (beats - Math.floor(beats));
                float kick = (float) Math.exp(-frac * 5);                 // on every beat
                float off = (float) (beats * 2 - Math.floor(beats * 2)); // eighth notes
                float bar = (float) ((beats / 4) - Math.floor(beats / 4));
                target[0] = 0.25f + 0.75f * kick;
                target[1] = 0.25f + 0.55f * (float) Math.exp(-off * 6) + 0.2f * kick;
                target[2] = 0.3f + 0.5f * (float) Math.exp(-((frac + 0.5f) % 1) * 4);   // backbeat
                target[3] = 0.2f + 0.6f * (float) Math.exp(-off * 9) * (bar < 0.5f ? 1 : 0.6f);
                pulse = 0.7f + 0.3f * kick; speed = bpm / 60f / 16f;    // one turn per 16 beats
            } else if (playing) {
                float s = nowMs / 1000f;
                for (int i = 0; i < 4; i++) target[i] = 0.35f + 0.3f * (float) Math.sin(s * (1.1f + i * 0.37f) + i);
                pulse = 0.75f; speed = 1 / 12f;
            } else { for (int i = 0; i < 4; i++) target[i] = 0.08f; pulse = 0.45f; speed = 1 / 30f; }
            for (int i = 0; i < 4; i++) bars[i] += (target[i] - bars[i]) * Math.min(1, dt * (target[i] > bars[i] ? 30 : 10));
            t = (t + speed * dt) % 1f;
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight(), pad = dp(10);
            r.set(pad, pad, w - pad, hh - pad); float rad = r.height() / 2;
            SweepGradient sg = sweep(w / 2, hh / 2, t * 360);
            p.setStyle(Paint.Style.STROKE); p.setColor(0xffffffff); p.setShader(sg);
            for (int i = 5; i >= 1; i--) { p.setStrokeWidth(i * 3.5f * d); p.setAlpha((int) (pulse * (18 + (5 - i) * 12))); c.drawRoundRect(r, rad, rad, p); }
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setAlpha(255); p.setColor(0xff101016); c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setShader(sg); c.drawRoundRect(r, rad, rad, p); p.setShader(null);
            float as = r.height() - dp(14), ax = r.left + dp(7), ay = r.top + dp(7);
            ar.set(ax, ay, ax + as, ay + as); clip.reset(); clip.addOval(ar, Path.Direction.CW);
            c.save(); c.clipPath(clip);
            p.setStyle(Paint.Style.FILL);
            if (art != null) { p.setColor(0xffffffff); c.drawBitmap(art, null, ar, p); } else { p.setColor(0xff23232e); c.drawRect(ar, p); }
            c.restore();
            float tx = ar.right + dp(12), right = r.right - dp(44), tw = right - tx;
            tp.setColor(0xffffffff); tp.setTypeface(Typeface.DEFAULT_BOLD); tp.setTextSize(dp(16));
            c.drawText(TextUtils.ellipsize(title == null ? "TV'de bir şey çalmıyor" : title, tp, tw, TextUtils.TruncateAt.END).toString(), tx, r.top + r.height() * 0.40f, tp);
            tp.setColor(0xffb6b6c8); tp.setTypeface(Typeface.DEFAULT); tp.setTextSize(dp(12.5f));
            c.drawText(TextUtils.ellipsize(artist == null ? "" : artist, tp, tw, TextUtils.TruncateAt.END).toString(), tx, r.top + r.height() * 0.64f, tp);
            if (dur > 0) {
                long now = pos + (playing ? SystemClock.elapsedRealtime() - stampAt : 0);
                float f = Math.max(0, Math.min(1, now / (float) dur)), py = r.bottom - dp(13), ph = dp(2.5f);
                p.setColor(0x30ffffff); c.drawRoundRect(tx, py, right, py + ph, ph, ph, p);
                p.setColor(0xffffffff); p.setShader(sg); c.drawRoundRect(tx, py, tx + tw * f, py + ph, ph, ph, p); p.setShader(null);
            }
            p.setColor(0xffffffff); p.setShader(sg);
            float bw = dp(3.5f), gap = dp(3.5f), bx = r.right - dp(34), cy = r.centerY();
            for (int i = 0; i < 4; i++) {
                float bh = Math.max(dp(4), bars[i] * dp(24));
                c.drawRoundRect(bx + i * (bw + gap), cy - bh / 2, bx + i * (bw + gap) + bw, cy + bh / 2, bw / 2, bw / 2, p);
            }
            p.setShader(null);
        }
    }

    /** Touchpad: swipe = D-pad, tap = OK, long press = back. */
    class Pad extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); final RectF r = new RectF(); final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        float sx, sy, rx = -1, ry; long downAt; float ripple; String flash; long flashAt;
        final Runnable longPress = () -> { flash("↩"); nudge(this); get("/key?c=4"); downAt = 0; };
        Pad(Context c) { super(c); }
        void flash(String s) { flash = s; flashAt = SystemClock.elapsedRealtime(); invalidate(); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: sx = e.getX(); sy = e.getY(); rx = sx; ry = sy; downAt = SystemClock.elapsedRealtime(); h.postDelayed(longPress, 550); invalidate(); return true;
                case MotionEvent.ACTION_MOVE: if (Math.hypot(e.getX() - sx, e.getY() - sy) > dp(18)) h.removeCallbacks(longPress); rx = e.getX(); ry = e.getY(); invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    h.removeCallbacks(longPress);
                    if (downAt == 0) { rx = -1; invalidate(); return true; }
                    float dx = e.getX() - sx, dy = e.getY() - sy;
                    if (Math.hypot(dx, dy) < dp(22)) { flash("OK"); nudge(this); get("/key?c=23"); }
                    else if (Math.abs(dx) > Math.abs(dy)) { flash(dx > 0 ? "→" : "←"); nudge(this); get("/key?c=" + (dx > 0 ? 22 : 21)); }
                    else { flash(dy > 0 ? "↓" : "↑"); nudge(this); get("/key?c=" + (dy > 0 ? 20 : 19)); }
                    rx = -1; invalidate(); return true;
            }
            return super.onTouchEvent(e);
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight(), rad = dp(28);
            r.set(dp(2), dp(2), w - dp(2), hh - dp(2));
            p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(0xff121219); c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.5f)); p.setShader(sweep(w / 2, hh / 2, card.t * 360 + 90)); p.setAlpha(150);
            c.drawRoundRect(r, rad, rad, p); p.setShader(null); p.setAlpha(255);
            tp.setColor(0x40ffffff); tp.setTextSize(dp(13)); tp.setTextAlign(Paint.Align.CENTER);
            c.drawText("kaydır · dokun = OK · basılı tut = geri", w / 2, hh - dp(18), tp);
            if (rx >= 0) { p.setStyle(Paint.Style.FILL); p.setColor(0x307a5cff); c.drawCircle(rx, ry, dp(46), p); p.setColor(0x60ffffff); c.drawCircle(rx, ry, dp(10), p); }
            long fa = SystemClock.elapsedRealtime() - flashAt;
            if (flash != null && fa < 450) {
                tp.setColor(Color.argb((int) (255 * (1 - fa / 450f)), 255, 255, 255)); tp.setTextSize(dp(54)); tp.setTypeface(Typeface.DEFAULT_BOLD);
                c.drawText(flash, w / 2, hh / 2 + dp(18), tp); tp.setTypeface(Typeface.DEFAULT); postInvalidateOnAnimation();
            }
        }
    }
}
