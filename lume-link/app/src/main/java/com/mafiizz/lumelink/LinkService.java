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

/** Conecta na TV, envia a lista de apps, abre apps a pedido e transmite a tela (MediaProjection). */
public class LinkService extends Service {
    static final String ACT_STOP = "com.mafiizz.lumelink.STOP";
    private static final String CH = "lumelink";
    private static final int NID = 7;

    static volatile String status = "Desconectado";
    static volatile boolean active;

    private MediaProjection proj;
    private Socket sock;
    private volatile DataOutputStream out;
    private HandlerThread capThread;
    private Handler capH, mainH;
    private ImageReader reader;
    private VirtualDisplay vd;
    private volatile boolean streaming;
    private View overlay;
    private PowerManager.WakeLock wl;
    private Bitmap tmp;
    private int cw, ch, dpi;
    private final ByteArrayOutputStream jpg = new ByteArrayOutputStream(1 << 17);
    private long lastFrame;
    private boolean down;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        mainH = new Handler(Looper.getMainLooper());
        if (ACT_STOP.equals(intent.getAction())) { shutdown(); return START_NOT_STICKY; }
        if (active) cleanup();

        final String host = intent.getStringExtra("host");
        final int port = intent.getIntExtra("port", 0);
        final String tok = intent.getStringExtra("token");
        int rc = intent.getIntExtra("rc", 0);
        @SuppressWarnings("deprecation")
        Intent data = intent.getParcelableExtra("data");

        startFg();
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        try {
            proj = mpm.getMediaProjection(rc, data);
        } catch (Exception e) {
            proj = null;
        }
        if (proj == null) { status = "Sem permissão de captura de tela"; shutdown(); return START_NOT_STICKY; }
        proj.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { mainH.post(new Runnable() { public void run() { shutdown(); } }); }
        }, mainH);

        active = true;
        down = false;
        status = "Conectando…";
        addOverlay();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumelink:net");
        wl.acquire(4 * 60 * 60 * 1000L);
        capThread = new HandlerThread("lume-cap");
        capThread.start();
        capH = new Handler(capThread.getLooper());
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
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), fl);
        b.setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentTitle("Lume Link")
                .setContentText("Conectado à TV. Toque para abrir.")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Desconectar", pi);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else
            startForeground(NID, n);
    }

    /** Janela de 1px: dá permissão para abrir apps vindo do segundo plano. */
    private void addOverlay() {
        try {
            if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) return;
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            overlay = new View(this);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1,
                    Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            wm.addView(overlay, lp);
        } catch (Exception e) {
            overlay = null;
        }
    }

    // ---------------------------------------------------------------- rede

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
            d.writeUTF(Build.MODEL);
            Proto.write(o, Proto.HELLO, b.toByteArray());
            Proto.Msg m = Proto.read(in);
            if (m.type != Proto.HELLO_OK) { status = "Código da TV recusado. Escaneie o QR de novo."; return; }
            out = o;
            status = "Conectado à TV";
            down = true;
            sendApps(o);
            Thread ping = new Thread(new Runnable() {
                public void run() {
                    while (active && out != null) {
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
            if (active && !down) status = "Não foi possível conectar na TV (mesmo Wi-Fi?)";
            else if (active) status = "Conexão perdida";
        } finally {
            mainH.post(new Runnable() { public void run() { shutdown(); } });
        }
    }

    private void handle(Proto.Msg x) throws Exception {
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(x.data));
        switch (x.type) {
            case Proto.LAUNCH: {
                final String pkg = d.readUTF();
                mainH.post(new Runnable() { public void run() { launchApp(pkg); } });
                capH.post(new Runnable() { public void run() { ensureCapture(); streaming = true; } });
                break;
            }
            case Proto.STOP:
                streaming = false;
                break;
            case Proto.TOUCH: {
                int act = d.readByte();
                float x1 = d.readFloat(), y1 = d.readFloat(), x2 = d.readFloat(), y2 = d.readFloat();
                int dur = d.readInt();
                LumeAccessibilityService s = LumeAccessibilityService.inst;
                if (s != null) s.gesture(act, x1, y1, x2, y2, dur);
                break;
            }
            case Proto.KEY: {
                int code = d.readInt();
                LumeAccessibilityService s = LumeAccessibilityService.inst;
                if (s != null) s.key(code);
                break;
            }
            default:
                break;
        }
    }

    private void launchApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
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
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bo);
        List<ResolveInfo> keep = new ArrayList<>();
        for (ResolveInfo ri : l) {
            String pk = ri.activityInfo.packageName;
            if (pk.equals(getPackageName()) || !seen.add(pk)) continue;
            keep.add(ri);
        }
        d.writeInt(keep.size());
        for (ResolveInfo ri : keep) {
            d.writeUTF(String.valueOf(ri.loadLabel(pm)));
            d.writeUTF(ri.activityInfo.packageName);
            byte[] png = icon(ri.loadIcon(pm));
            d.writeInt(png.length);
            d.write(png);
        }
        Proto.write(o, Proto.APPS, bo.toByteArray());
    }

    private byte[] icon(Drawable dr) {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        dr.setBounds(0, 0, s, s);
        dr.draw(c);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, bo);
        b.recycle();
        return bo.toByteArray();
    }

    // ---------------------------------------------------------------- captura

    private void ensureCapture() {
        if (vd != null || proj == null) return;
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        float sc = Math.min(1f, 1280f / Math.max(dm.widthPixels, dm.heightPixels));
        cw = ((int) (dm.widthPixels * sc)) & ~15;
        ch = ((int) (dm.heightPixels * sc)) & ~1;
        dpi = dm.densityDpi;
        reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) { onImage(r); }
        }, capH);
        vd = proj.createVirtualDisplay("lume", cw, ch, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, capH);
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

    // ---------------------------------------------------------------- encerrar

    private void cleanup() {
        active = false;
        streaming = false;
        out = null;
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        sock = null;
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
        if (capThread != null) { capThread.quitSafely(); capThread = null; }
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception ignored) { }
        tmp = null;
    }

    private void shutdown() {
        boolean was = active;
        cleanup();
        if (was && (status.startsWith("Conectado") || status.startsWith("Conectando"))) status = "Desconectado";
        stopForeground(true);
        stopSelf();
    }

    @Override public void onDestroy() { cleanup(); super.onDestroy(); }
}
