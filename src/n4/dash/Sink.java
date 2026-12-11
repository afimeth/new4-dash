package n4.dash;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.Collections;

/** Wi-Fi audio sink: raw s16le 44.1 kHz stereo, same format as the iPhone n4sink. Some Android vendor skins drop inbound
 *  connections to apps, so this one dials OUT to the box (N4Cast pull mode, :5056) and sends the token first.
 *  Runs as a foreground service only while "Ses: Telefon" is selected. While it plays, it also computes
 *  4 band levels per 10 ms chunk, indexed by frame, so the dashboard animation follows what you hear. */
public class Sink extends Service {
    static final int PORT = 5056, RATE = 44100, CHUNK = RATE / 100;  // 441 frames = 10 ms
    static volatile boolean running, receiving;
    static volatile AudioTrack track;
    static final int RING = 1024;
    static final float[][] bands = new float[RING][4];  // per chunk: low, low-mid, mid, high (0..1)
    static volatile long framesWritten, lastRx;

    Thread th; volatile Socket cur; PowerManager.WakeLock wl; WifiManager.WifiLock wfl;

    /** Current band levels for the frame that is coming out of the speaker now; null if nothing plays. */
    static float[] now() {
        AudioTrack t = track;
        if (t == null || !receiving || System.currentTimeMillis() - lastRx > 400) return null;
        long head;
        try { head = t.getPlaybackHeadPosition() & 0xffffffffL; } catch (Exception e) { return null; }
        long c = head / CHUNK;
        if (c <= 0 || framesWritten / CHUNK - c > RING - 2) return null;
        return bands[(int) (c % RING)];
    }

    static String wifiIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || !ni.getName().startsWith("wlan")) continue;
                for (InetAddress ia : Collections.list(ni.getInetAddresses()))
                    if (ia.getAddress().length == 4 && ia.isSiteLocalAddress()) return ia.getHostAddress();
            }
        } catch (Exception e) { }
        return null;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (th != null) return START_STICKY;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("sink", "Ses alıcısı", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "sink").setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("New4 · ses alıcısı").setContentText("Kutunun sesi bu telefondan çalıyor").setOngoing(true).build();
        startForeground(1, n);
        wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "n4:sink"); wl.acquire();
        wfl = ((WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "n4:sink"); wfl.acquire();
        running = true;
        th = new Thread(this::serve, "n4sink"); th.start();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        try { if (cur != null) cur.close(); } catch (Exception e) { }
        if (th != null) th.interrupt();
        if (wl != null && wl.isHeld()) wl.release();
        if (wfl != null && wfl.isHeld()) wfl.release();
        super.onDestroy();
    }

    void serve() {
        String token = getString(getResources().getIdentifier("token", "string", getPackageName()));
        String[] BOX = Dash.boxHosts(this);
        if (BOX.length == 0) { stopSelf(); return; }
        int k = 0;
        while (running) {
            Socket s = new Socket(); cur = s;
            try {
                s.connect(new InetSocketAddress(BOX[k % BOX.length], PORT), k % BOX.length == 0 ? 1500 : 4000);
                s.getOutputStream().write((token + "\n").getBytes()); s.getOutputStream().flush();
                play(s);
            } catch (Exception e) { k++; } finally { receiving = false; try { s.close(); } catch (Exception e) { } }
            try { Thread.sleep(700); } catch (InterruptedException e) { return; }
        }
    }

    void play(Socket s) throws Exception {
        s.setTcpNoDelay(true); s.setSoTimeout(3000); s.setReceiveBufferSize(64 * 1024);
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min * 2, RATE * 4 / 6))  // ~160 ms
                .setTransferMode(AudioTrack.MODE_STREAM).build();
        InputStream in = s.getInputStream();
        byte[] buf = new byte[CHUNK * 4];
        framesWritten = 0; track = t; t.play();
        // one-pole filters for a cheap 4-band split
        float l1 = 0, l2 = 0, l3 = 0;
        final float a1 = 0.02f, a2 = 0.08f, a3 = 0.3f;   // ~140 Hz, ~600 Hz, ~2.6 kHz
        float[] env = new float[4];
        try {
            while (running) {
                int got = 0;
                while (got < buf.length) { int n = in.read(buf, got, buf.length - got); if (n < 0) return; got += n; }
                receiving = true; lastRx = System.currentTimeMillis();
                // latency guard: if more than ~250 ms is waiting in the socket, drop a chunk instead of drifting behind
                if (in.available() > RATE * 4 / 4) continue;
                float e0 = 0, e1 = 0, e2 = 0, e3 = 0;
                for (int i = 0; i < buf.length; i += 4) {
                    float x = ((short) ((buf[i] & 0xff) | (buf[i + 1] << 8)) + (short) ((buf[i + 2] & 0xff) | (buf[i + 3] << 8))) / 65536f;
                    l1 += a1 * (x - l1); l2 += a2 * (x - l2); l3 += a3 * (x - l3);
                    e0 += l1 * l1; e1 += (l2 - l1) * (l2 - l1); e2 += (l3 - l2) * (l3 - l2); e3 += (x - l3) * (x - l3);
                }
                float[] raw = {e0, e1, e2, e3}; float[] gain = {9f, 14f, 22f, 40f};
                float[] out = bands[(int) ((framesWritten / CHUNK) % RING)];
                for (int b = 0; b < 4; b++) {
                    float v = (float) Math.sqrt(raw[b] / CHUNK) * gain[b];
                    v = Math.min(1f, v);
                    env[b] = v > env[b] ? v : env[b] * 0.86f + v * 0.14f;   // fast attack, smooth release
                    out[b] = env[b];
                }
                int w = 0; while (w < buf.length) { int n = t.write(buf, w, buf.length - w); if (n <= 0) break; w += n; }
                framesWritten += CHUNK;
            }
        } finally {
            track = null; receiving = false;
            try { t.stop(); } catch (Exception e) { }
            t.release();
        }
    }
}
