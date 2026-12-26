package com.mafiizz.lumetv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Servidor da TV: recebe a conexão do celular (Lume Link), lista de apps e quadros de vídeo. */
final class Link {
    interface Sink { void onFrame(Bitmap b); }

    static final class Item {
        String label, pkg;
        Drawable icon;
        Bitmap bmp;
    }

    static final Link I = new Link();

    volatile String token = "";
    volatile int port;
    volatile boolean connected;
    volatile String phoneName = "";
    volatile List<Item> phoneApps = new ArrayList<>();
    volatile Sink sink;
    volatile Runnable events;
    volatile int tvW = 1920, tvH = 1080;

    private ServerSocket server;
    private volatile Socket cur;
    private volatile DataOutputStream out;
    private final ExecutorService tx = Executors.newSingleThreadExecutor();
    private Bitmap bufA, bufB;
    private boolean useA;

    synchronized void start() {
        if (server != null) return;
        try {
            server = new ServerSocket(0);
        } catch (IOException e) {
            return;
        }
        port = server.getLocalPort();
        token = newToken();
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    final Socket s = server.accept();
                    Thread c = new Thread(() -> serve(s), "lume-client");
                    c.setDaemon(true);
                    c.start();
                } catch (IOException e) {
                    break;
                }
            }
        }, "lume-accept");
        t.setDaemon(true);
        t.start();
        Thread p = new Thread(() -> {
            while (true) {
                try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
                if (connected) send(Proto.PING, new byte[0]);
            }
        }, "lume-ping");
        p.setDaemon(true);
        p.start();
    }

    private static String newToken() {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }

    static String ip() {
        try {
            String best = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        String n = ni.getName();
                        if (n.startsWith("wlan") || n.startsWith("eth")) return a.getHostAddress();
                        if (best == null) best = a.getHostAddress();
                    }
                }
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    String qrText() {
        String ip = ip();
        if (ip == null || port == 0) return null;
        return "lume://" + ip + ":" + port + "/" + token;
    }

    private void changed() {
        Runnable r = events;
        if (r != null) r.run();
    }

    private void serve(Socket s) {
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(20000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
            DataOutputStream o = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 1 << 16));
            Proto.Msg m = Proto.read(in);
            if (m.type != Proto.HELLO) { s.close(); return; }
            DataInputStream d = new DataInputStream(new ByteArrayInputStream(m.data));
            String tk = d.readUTF();
            String name = d.readUTF();
            if (!tk.equals(token)) {
                Proto.write(o, Proto.HELLO_FAIL, new byte[0]);
                s.close();
                return;
            }
            Socket old = cur;
            if (old != null) { try { old.close(); } catch (Exception ignored) { } }
            cur = s;
            out = o;
            phoneName = name;
            connected = true;
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream bd = new DataOutputStream(b);
            bd.writeInt(tvW);
            bd.writeInt(tvH);
            Proto.write(o, Proto.HELLO_OK, b.toByteArray());
            changed();
            while (true) {
                Proto.Msg x = Proto.read(in);
                switch (x.type) {
                    case Proto.APPS: parseApps(x.data); break;
                    case Proto.AUDIO: AudioPlayer.I.push(x.data); break;
                    case Proto.FRAME: {
                        Bitmap bm = decode(x.data);
                        Sink k = sink;
                        if (bm != null && k != null) k.onFrame(bm);
                        break;
                    }
                    default: break;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cur == s) {
                AudioPlayer.I.reset();
                connected = false;
                cur = null;
                out = null;
                phoneApps = new ArrayList<>();
                changed();
            }
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private void parseApps(byte[] data) throws IOException {
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(data));
        int n = d.readInt();
        List<Item> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Item it = new Item();
            it.label = d.readUTF();
            it.pkg = d.readUTF();
            int len = d.readInt();
            byte[] png = new byte[len];
            d.readFully(png);
            it.bmp = BitmapFactory.decodeByteArray(png, 0, len);
            l.add(it);
        }
        phoneApps = l;
        changed();
    }

    private Bitmap decode(byte[] j) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        Bitmap target = useA ? bufA : bufB;
        if (target != null) o.inBitmap = target;
        Bitmap r = null;
        try {
            r = BitmapFactory.decodeByteArray(j, 0, j.length, o);
        } catch (IllegalArgumentException ignored) { }
        if (r == null) {
            o.inBitmap = null;
            r = BitmapFactory.decodeByteArray(j, 0, j.length, o);
        }
        if (r != null) {
            if (useA) bufA = r; else bufB = r;
            useA = !useA;
        }
        return r;
    }

    void send(final byte type, final byte[] data) {
        final DataOutputStream o = out;
        if (o == null) return;
        tx.execute(() -> {
            try { Proto.write(o, type, data); } catch (Exception ignored) { }
        });
    }

    void sendLaunch(String pkg) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeUTF(pkg == null ? "" : pkg);
            send(Proto.LAUNCH, b.toByteArray());
        } catch (IOException ignored) { }
    }

    void sendStop() { send(Proto.STOP, new byte[0]); }

    void sendKey(int code) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeInt(code);
            send(Proto.KEY, b.toByteArray());
        } catch (IOException ignored) { }
    }

    void sendTouch(int action, float x1, float y1, float x2, float y2, int dur) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(b);
            d.writeByte(action);
            d.writeFloat(x1); d.writeFloat(y1); d.writeFloat(x2); d.writeFloat(y2);
            d.writeInt(dur);
            send(Proto.TOUCH, b.toByteArray());
        } catch (IOException ignored) { }
    }
}
