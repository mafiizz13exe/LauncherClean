package com.mafiizz.controle;

import android.util.Base64;
import java.io.*;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import javax.crypto.Cipher;

/** Cliente ADB mínimo, para falar com o próprio Fire Stick da TV (porta 5555). */
class Adb {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;

    static class Stream {
        int local, remote;
        boolean ready, closed;
        final ArrayDeque<String> queue = new ArrayDeque<>();
        String output = "";
    }

    private final Map<Integer, Stream> streams = new HashMap<>();
    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private int nextId = 1;
    volatile boolean connected;
    String step = "preparando a chave";

    void connect(File dir, String host, boolean modern) throws Exception {
        KeyPair key = key(dir);
        step = "abrindo a porta 5555";
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, 5555), 3000);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(60000); // tempo para aceitar o aviso na TV
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = socket.getOutputStream();
        step = "enviando o primeiro contato";
        // "modern": a mesma saudação dos apps de ADB atuais
        if (modern) send(CNXN, 0x01000001, 256 * 1024, "host::features=cmd,shell_v2\0".getBytes());
        else send(CNXN, 0x01000000, 4096, "host::\0".getBytes());
        boolean signed = false;
        while (true) {
            int[] h = header();
            byte[] data = body(h[3]);
            if (h[0] == CNXN) break;
            if (h[0] != AUTH) throw new IOException("resposta ADB inesperada");
            if (!signed) {
                Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
                c.init(Cipher.ENCRYPT_MODE, key.getPrivate());
                // token ADB tratado como hash SHA-1 já pronto
                c.update(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14});
                send(AUTH, 2, 0, c.doFinal(data));
                signed = true;
                step = "conferindo a chave";
            } else {
                step = "esperando você aceitar o aviso na TV";
                send(AUTH, 3, 0, publicKey((RSAPublicKey) key.getPublic()));
            }
        }
        socket.setSoTimeout(0);
        connected = true;
        new Thread(this::readLoop).start();
    }

    synchronized Stream open(String service) throws IOException {
        Stream s = new Stream();
        s.local = nextId++;
        streams.put(s.local, s);
        send(OPEN, s.local, 0, (service + "\0").getBytes());
        return s;
    }

    /** O ADB só aceita uma escrita por vez: o resto espera o OKAY. */
    synchronized void write(Stream s, String text) {
        if (s.closed) return;
        s.queue.add(text);
        flush(s);
    }

    private void flush(Stream s) {
        if (!s.ready || s.queue.isEmpty()) return;
        StringBuilder b = new StringBuilder();
        while (!s.queue.isEmpty() && b.length() + s.queue.peek().length() <= 4096) b.append(s.queue.poll());
        s.ready = false;
        try { send(WRTE, s.local, s.remote, b.toString().getBytes()); }
        catch (IOException e) { close(); }
    }

    synchronized void closeStream(Stream s) {
        s.closed = true;
        streams.remove(s.local);
        try { send(CLSE, s.local, s.remote, new byte[0]); } catch (IOException ignored) { }
    }

    void close() {
        connected = false;
        try { socket.close(); } catch (Exception ignored) { }
    }

    private void readLoop() {
        try {
            while (true) {
                int[] h = header();
                byte[] data = body(h[3]);
                synchronized (this) {
                    Stream s = streams.get(h[2]);
                    if (s == null) continue;
                    if (h[0] == OKAY) {
                        s.remote = h[1];
                        s.ready = true;
                        flush(s);
                    } else if (h[0] == WRTE) {
                        s.output += new String(data);
                        if (s.output.length() > 300) s.output = s.output.substring(s.output.length() - 300);
                        send(OKAY, s.local, h[1], new byte[0]);
                    } else if (h[0] == CLSE) {
                        s.closed = true;
                        streams.remove(s.local);
                    }
                }
            }
        } catch (IOException e) {
            close();
        }
    }

    private int[] header() throws IOException {
        byte[] b = new byte[24];
        in.readFully(b);
        ByteBuffer h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        return new int[]{h.getInt(), h.getInt(), h.getInt(), h.getInt()};
    }

    private byte[] body(int n) throws IOException {
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    private synchronized void send(int cmd, int a, int b, byte[] data) throws IOException {
        int sum = 0;
        for (byte x : data) sum += x & 255;
        ByteBuffer m = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        m.putInt(cmd).putInt(a).putInt(b).putInt(data.length).putInt(sum).putInt(~cmd).put(data);
        out.write(m.array());
        out.flush();
    }

    private static KeyPair key(File dir) throws Exception {
        File priv = new File(dir, "adbkey"), pub = new File(dir, "adbkey.pub");
        if (priv.exists() && pub.exists()) {
            KeyFactory f = KeyFactory.getInstance("RSA");
            return new KeyPair(f.generatePublic(new X509EncodedKeySpec(read(pub))),
                    f.generatePrivate(new PKCS8EncodedKeySpec(read(priv))));
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        try (FileOutputStream o = new FileOutputStream(priv)) { o.write(k.getPrivate().getEncoded()); }
        try (FileOutputStream o = new FileOutputStream(pub)) { o.write(k.getPublic().getEncoded()); }
        return k;
    }

    private static byte[] read(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        try (DataInputStream i = new DataInputStream(new FileInputStream(f))) { i.readFully(b); }
        return b;
    }

    /** Formato de chave pública que o adbd espera. */
    private static byte[] publicKey(RSAPublicKey k) {
        BigInteger n = k.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(n.mod(r32).modInverse(r32).negate().mod(r32).intValue());
        putLittle(b, n);
        putLittle(b, BigInteger.ONE.shiftLeft(4096).mod(n));
        b.putInt(k.getPublicExponent().intValue());
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " ControleTV\0").getBytes();
    }

    private static void putLittle(ByteBuffer b, BigInteger v) {
        for (int i = 0; i < 256; i++) b.put(v.shiftRight(i * 8).byteValue());
    }
}
