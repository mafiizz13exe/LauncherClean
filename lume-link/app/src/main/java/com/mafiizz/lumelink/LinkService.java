package com.mafiizz.lumelink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class LinkService extends Service {
    static final String ACT_STOP = "com.mafiizz.lumelink.STOP";
    private static final int NID = 7;
    private static final String CH = "lume_link";

    static volatile String status = "Desconectado";
    static volatile boolean active;

    private MediaProjection proj;
    private volatile Socket sock;
    private volatile DataOutputStream out;
    private HandlerThread capThread;
    private Handler capH, mainH;
    private ImageReader reader;
    private VirtualDisplay vd;
    private volatile boolean streaming;
    private android.media.AudioRecord rec;
    private volatile boolean audioOn;
    private boolean muted;
    private View overlay;
    private PowerManager.WakeLock wl;
    private Bitmap tmp;
    private final ByteArrayOutputStream jpg = new ByteArrayOutputStream(1 << 17);
    private long lastFrame;
    private int cw, ch, dpi;
    private boolean down;

    @Override public IBinder onBind(Intent i) { return null; }

    @SuppressWarnings("deprecation")
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        mainH = new Handler(Looper.getMainLooper());
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (ACT_STOP.equals(intent.getAction())) { shutdown(); return START_NOT_STICKY; }
        if (active) cleanup();

        final String host = intent.getStringExtra("host");
        final int port = intent.getIntExtra("port", 0);
        final String tok = intent.getStringExtra("token");
        int rc = intent.getIntExtra("rc", 0);
        Intent data = intent.getParcelableExtra("data");

        startFg();
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        try {
            proj = mpm.getMediaProjection(rc, data);
        } catch (Exception e) {
            proj = null;
        }
        if (proj == null) {
            status = "Sem permissão de captura de tela";
            shutdown();
            return START_NOT_STICKY;
        }
        proj.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { mainH.post(new Runnable() { public void run() { shutdown(); } }); }
        }, mainH);

        active = true;
        down = false;
        status = "Conectando…";
        capThread = new HandlerThread("lume-cap");
        capThread.start();
        capH = new Handler(capThread.getLooper());
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumelink:net");
        wl.acquire(6 * 60 * 60 * 1000L);
        addOverlay();

        Thread t = new Thread(new Runnable() { public void run() { netLoop(host, port, tok); } }, "lume-net");
        t.setDaemon(true);
        t.start();
        return START_NOT_STICKY;
    }

    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CH, "Lume Link", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, CH);
        } else {
            b = new Notification.Builder(this);
        }
        Intent stop = new Intent(this, LinkService.class).setAction(ACT_STOP);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getService(this, 0, stop, fl);
        b.setContentTitle("Lume Link").setContentText("Celular conectado à TV. Toque para desconectar.")
                .setSmallIcon(android.R.drawable.ic_menu_share).setContentIntent(pi).setOngoing(true);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(NID, n);
    }

    /** Janelinha invisível: dá permissão para abrir apps em segundo plano (Android 10+). */
    private void addOverlay() {
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            overlay = new View(this);
            int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            wm.addView(overlay, lp);
        } catch (Exception e) {
            overlay = null;
        }
    }

    // ------------------------------------------------------------ rede

    private void netLoop(String host, int port, String tok) {
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(host, port), 6000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(20000);
            sock = s;
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
            final DataOutputStream o = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 1 << 16));
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(b);
            d.writeUTF(tok == null ? "" : tok);
            d.writeUTF(Build.MODEL == null ? "Celular" : Build.MODEL);
            Proto.write(o, Proto.HELLO, b.toByteArray());
            Proto.Msg m = Proto.read(in);
            if (m.type != Proto.HELLO_OK) {
                status = "Código recusado pela TV. Escaneie o QR de novo.";
                return;
            }
            out = o;
            status = "Conectado à TV";
            sendApps(o);
            Thread ping = new Thread(new Runnable() {
                public void run() {
                    while (active && sock != null) {
                        try { Thread.sleep(5000); Proto.write(o, Proto.PING, new byte[0]); } catch (Exception e) { return; }
                    }
                }
            }, "lume-ping");
            ping.setDaemon(true);
            ping.start();
            while (active) {
                Proto.Msg x = Proto.read(in);
                handle(x);
            }
        } catch (Exception e) {
            if (active) status = "Conexão perdida";
        } finally {
            mainH.post(new Runnable() { public void run() { shutdown(); } });
        }
    }

    private void handle(Proto.Msg x) throws Exception {
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(x.data));
        switch (x.type) {
            case Proto.LAUNCH: {
                final String pkg = d.readUTF();
                mainH.post(new Runnable() {
                    public void run() {
                        if (!pkg.isEmpty()) launch(pkg);
                        startStreaming();
                    }
                });
                break;
            }
            case Proto.STOP: streaming = false; stopAudio(); break;
            case Proto.TOUCH: {
                int a = d.readByte();
                float x1 = d.readFloat(), y1 = d.readFloat(), x2 = d.readFloat(), y2 = d.readFloat();
                int dur = d.readInt();
                LumeAccessibilityService s = LumeAccessibilityService.inst;
                if (s != null) s.gesture(a, x1, y1, x2, y2, dur);
                else status = "Conectado (ative a Acessibilidade para controlar pela TV)";
                break;
            }
            case Proto.KEY: {
                int k = d.readInt();
                LumeAccessibilityService s = LumeAccessibilityService.inst;
                if (s != null) s.global(k);
                break;
            }
            default: break;
        }
    }

    private void launch(String pkg) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
            }
        } catch (Exception ignored) { }
    }

    private void sendApps(DataOutputStream o) throws Exception {
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = new ArrayList<>(pm.queryIntentActivities(q, 0));
        final PackageManager fpm = pm;
        Collections.sort(l, new Comparator<ResolveInfo>() {
            @Override public int compare(ResolveInfo a, ResolveInfo b) {
                return String.valueOf(a.loadLabel(fpm)).compareToIgnoreCase(String.valueOf(b.loadLabel(fpm)));
            }
        });
        Set<String> seen = new HashSet<>();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        List<ResolveInfo> use = new ArrayList<>();
        for (ResolveInfo ri : l) {
            String pk = ri.activityInfo.packageName;
            if (pk.equals(getPackageName()) || !seen.add(pk)) continue;
            use.add(ri);
        }
        d.writeInt(use.size());
        for (ResolveInfo ri : use) {
            d.writeUTF(String.valueOf(ri.loadLabel(pm)));
            d.writeUTF(ri.activityInfo.packageName);
            byte[] png = icon(ri.loadIcon(pm));
            d.writeInt(png.length);
            d.write(png);
        }
        Proto.write(o, Proto.APPS, b.toByteArray());
    }

    private byte[] icon(Drawable dr) {
        int s = 96;
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        dr.setBounds(0, 0, s, s);
        dr.draw(c);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 100, bo);
        bm.recycle();
        return bo.toByteArray();
    }

    // ------------------------------------------------------------ captura

    private void startStreaming() {
        if (proj == null || !active) return;
        if (vd == null) {
            int[] size = captureSize();
            cw = size[0];
            ch = size[1];
            try {
                reader = newReader();
                vd = proj.createVirtualDisplay("lume", cw, ch, dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, capH);
                ((DisplayManager) getSystemService(DISPLAY_SERVICE)).registerDisplayListener(rotation, capH);
            } catch (Exception e) {
                status = "Falha ao capturar a tela";
                return;
            }
        }
        streaming = true;
        startAudio();
    }

    /** Tamanho da captura na posição atual do celular (em pé ou deitado). */
    @SuppressWarnings("deprecation")
    private int[] captureSize() {
        DisplayMetrics dm = new DisplayMetrics();
        ((DisplayManager) getSystemService(DISPLAY_SERVICE))
                .getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(dm);
        float sc = Math.min(1f, 1280f / Math.max(dm.widthPixels, dm.heightPixels));
        dpi = dm.densityDpi;
        return new int[]{((int) (dm.widthPixels * sc)) & ~15, ((int) (dm.heightPixels * sc)) & ~1};
    }

    private ImageReader newReader() {
        ImageReader r = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2);
        r.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader x) { onImage(x); }
        }, capH);
        return r;
    }

    /** Ao girar o celular, redimensiona a captura (roda na thread de captura). */
    private final DisplayManager.DisplayListener rotation = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) {
            if (id != android.view.Display.DEFAULT_DISPLAY || vd == null) return;
            int[] size = captureSize();
            if (size[0] == cw && size[1] == ch) return;
            cw = size[0];
            ch = size[1];
            try {
                ImageReader old = reader;
                reader = newReader();
                // redimensiona a mesma captura: o Android 14 não deixa criar outra
                vd.resize(cw, ch, dpi);
                vd.setSurface(reader.getSurface());
                old.close();
            } catch (Exception e) {
                status = "Falha ao girar a captura";
            }
        }
    };

    /** Captura o som do celular e manda para a TV; opcionalmente silencia o celular. */
    private void startAudio() {
        if (audioOn || Build.VERSION.SDK_INT < 29 || proj == null) return;
        android.content.SharedPreferences sp = getSharedPreferences("lume", MODE_PRIVATE);
        if (!sp.getBoolean("audio_tv", true)) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        try {
            android.media.AudioPlaybackCaptureConfiguration cfg =
                    new android.media.AudioPlaybackCaptureConfiguration.Builder(proj)
                            .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(android.media.AudioAttributes.USAGE_UNKNOWN)
                            .build();
            android.media.AudioFormat fmt = new android.media.AudioFormat.Builder()
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(48000)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_IN_STEREO)
                    .build();
            int min = android.media.AudioRecord.getMinBufferSize(48000,
                    android.media.AudioFormat.CHANNEL_IN_STEREO, android.media.AudioFormat.ENCODING_PCM_16BIT);
            rec = new android.media.AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(Math.max(min, 3840 * 4))
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build();
            rec.startRecording();
        } catch (Throwable t) {
            try { if (rec != null) rec.release(); } catch (Exception ignored) { }
            rec = null;
            return;
        }
        audioOn = true;
        if (sp.getBoolean("mute_phone", true)) muteMusic(sp);
        final android.media.AudioRecord r = rec;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                byte[] b = new byte[3840]; // 20 ms
                while (audioOn && r == rec) {
                    int n = r.read(b, 0, b.length);
                    if (n < 0) break;
                    DataOutputStream o = out;
                    if (n > 0 && streaming && o != null) {
                        try {
                            byte[] p = n == b.length ? b : java.util.Arrays.copyOf(b, n);
                            Proto.write(o, Proto.AUDIO, p);
                        } catch (Exception e) { break; }
                    }
                }
            }
        }, "lume-audio");
        t.setDaemon(true);
        t.start();
    }

    private void muteMusic(android.content.SharedPreferences sp) {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
            if (cur > 0) sp.edit().putInt("saved_vol", cur).apply();
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0);
            muted = true;
        } catch (Exception ignored) { }
    }

    static void restoreVolume(Context c) {
        try {
            android.content.SharedPreferences sp = c.getSharedPreferences("lume", MODE_PRIVATE);
            int v = sp.getInt("saved_vol", -1);
            if (v >= 0) {
                android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(AUDIO_SERVICE);
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0);
                sp.edit().remove("saved_vol").apply();
            }
        } catch (Exception ignored) { }
    }

    private void stopAudio() {
        audioOn = false;
        android.media.AudioRecord r = rec;
        rec = null;
        if (r != null) {
            try { r.stop(); } catch (Exception ignored) { }
            try { r.release(); } catch (Exception ignored) { }
        }
        if (muted) {
            muted = false;
            restoreVolume(this);
        }
    }

    private void onImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            long now = SystemClock.uptimeMillis();
            DataOutputStream o = out;
            if (!streaming || o == null || now - lastFrame < 45) return;
            lastFrame = now;
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int bw = p.getRowStride() / p.getPixelStride();
            if (tmp == null || tmp.getWidth() != bw || tmp.getHeight() != ch)
                tmp = Bitmap.createBitmap(bw, ch, Bitmap.Config.ARGB_8888);
            tmp.copyPixelsFromBuffer(buf);
            jpg.reset();
            if (bw == cw) {
                tmp.compress(Bitmap.CompressFormat.JPEG, 55, jpg);
            } else {
                Bitmap crop = Bitmap.createBitmap(tmp, 0, 0, cw, ch);
                crop.compress(Bitmap.CompressFormat.JPEG, 55, jpg);
                crop.recycle();
            }
            Proto.write(o, Proto.FRAME, jpg.toByteArray());
        } catch (Exception ignored) {
        } finally {
            if (img != null) img.close();
        }
    }

    // ------------------------------------------------------------ encerrar

    private void cleanup() {
        stopAudio();
        active = false;
        streaming = false;
        out = null;
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        sock = null;
        try { ((DisplayManager) getSystemService(DISPLAY_SERVICE)).unregisterDisplayListener(rotation); } catch (Exception ignored) { }
        try { if (vd != null) vd.release(); } catch (Exception ignored) { }
        vd = null;
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        reader = null;
        try { if (proj != null) proj.stop(); } catch (Exception ignored) { }
        proj = null;
        try {
            if (overlay != null) ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(overlay);
        } catch (Exception ignored) { }
        overlay = null;
        try { if (capThread != null) capThread.quitSafely(); } catch (Exception ignored) { }
        capThread = null;
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception ignored) { }
        tmp = null;
    }

    private void shutdown() {
        cleanup();
        if (status.startsWith("Conectado") || status.startsWith("Conectando")) status = "Desconectado";
        try { stopForeground(true); } catch (Exception ignored) { }
        stopSelf();
    }

    @Override public void onDestroy() {
        cleanup();
        super.onDestroy();
    }
}
