package com.mafiizz.controletv;

import android.app.*;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.*;

/** Recebe os celulares pelo Wi-Fi e cria um gamepad virtual para cada um. */
public class ServerService extends Service {
    static final int PORT = 47800;
    static volatile String adbStatus = "Conectando à depuração ADB...";
    static final String[] players = new String[4];

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Adb adb;
    private ServerSocket server;
    private String token;
    private volatile boolean running = true;

    static String token(android.content.Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("cfg", MODE_PRIVATE);
        String t = p.getString("token", null);
        if (t == null) {
            t = UUID.randomUUID().toString().substring(0, 8);
            p.edit().putString("token", t).commit();
        }
        return t;
    }

    @Override
    public void onCreate() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("srv", "Controle TV", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "srv").setSmallIcon(R.drawable.ic)
                .setContentTitle("Controle TV ativo").build());
        token = token(this);
        new Thread(this::adbLoop).start();
        new Thread(this::serve).start();
    }

    private static List<String> hosts() {
        List<String> list = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) list.add(a.getHostAddress());
        } catch (Exception ignored) { }
        list.add("127.0.0.1");
        return list;
    }

    private void adbLoop() {
        adbStatus = "Conectando... se aparecer um aviso, marque \"Sempre permitir\"";
        while (running) {
            if (adb == null || !adb.connected) {
                StringBuilder errors = new StringBuilder("Falha no ADB:");
                boolean ok = false;
                List<String> hosts = hosts();
                for (int i = 0; i < hosts.size() * 2 && !ok; i++) {
                    String host = hosts.get(i / 2);
                    boolean modern = i % 2 == 0;
                    Adb a = new Adb();
                    try {
                        a.connect(getFilesDir(), host, modern);
                        adb = a;
                        ok = true;
                    } catch (Exception e) {
                        a.close();
                        errors.append("\n").append(host).append(modern ? " novo" : " antigo").append(" (").append(a.step).append("): ")
                                .append(e.getClass().getSimpleName()).append(" ").append(e.getMessage());
                    }
                }
                adbStatus = ok ? "Pronto para conectar" : errors.toString();
            }
            try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
        }
    }

    private void serve() {
        try {
            server = new ServerSocket(PORT);
            while (running) {
                Socket s = server.accept();
                new Thread(() -> client(s)).start();
            }
        } catch (IOException e) {
            if (running) adbStatus = "Erro na rede: " + e.getMessage();
        }
    }

    private void client(Socket s) {
        int slot = -1;
        Adb a = null;
        Adb.Stream pad = null;
        try (Socket socket = s) {
            socket.setSoTimeout(4000);
            socket.setTcpNoDelay(true);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            OutputStream out = socket.getOutputStream();
            if (!token.equals(in.readLine())) return;
            a = adb;
            if (a == null || !a.connected) {
                out.write("A TV não conectou no ADB: veja o erro na tela dela\n".getBytes());
                return;
            }
            synchronized (players) {
                for (int i = 0; i < players.length && slot < 0; i++)
                    if (players[i] == null) {
                        slot = i;
                        players[i] = socket.getInetAddress().getHostAddress();
                    }
            }
            if (slot < 0) {
                out.write("Já tem 4 controles\n".getBytes());
                return;
            }
            int n = slot + 1;
            pad = a.open("exec:hid - 2>&1");
            a.write(pad, "{\"id\":" + n + ",\"command\":\"register\",\"name\":\"Controle TV J" + n
                    + "\",\"vid\":4660,\"pid\":" + (22136 + n) + ",\"descriptor\":" + Hid.DESCRIPTOR + "}\n"
                    + "{\"id\":" + n + ",\"command\":\"delay\",\"duration\":500}\n");
            Thread.sleep(700);
            if (pad.closed) {
                out.write("A TV não deixou criar o controle\n".getBytes());
                adbStatus = "Falha ao criar controle: " + pad.output;
                return;
            }
            out.write(("OK " + n + "\n").getBytes());
            toast("Jogador " + n + " conectado");
            String previous = "", line;
            boolean home = false;
            while (running && !pad.closed && a.connected && (line = in.readLine()) != null) {
                if (line.equals(previous)) continue;
                previous = line;
                String[] p = line.split(" ");
                if (p.length != 8) continue;
                int buttons = Integer.parseInt(p[1]);
                a.write(pad, report(n, "1," + (buttons & 255) + "," + (buttons >> 8 & 255) + ","
                        + p[2] + "," + p[3] + "," + p[4] + "," + p[5] + "," + p[6]));
                boolean h = p[7].equals("1");
                if (h != home) a.write(pad, report(n, "2," + (h ? 1 : 0)));
                home = h;
            }
        } catch (Exception ignored) {
            // celular saiu ou rede caiu
        } finally {
            if (pad != null) a.closeStream(pad); // fecha o hid e remove o controle
            if (slot >= 0) {
                synchronized (players) { players[slot] = null; }
                toast("Jogador " + (slot + 1) + " desconectado");
            }
        }
    }

    private static String report(int id, String bytes) {
        return "{\"id\":" + id + ",\"command\":\"report\",\"report\":[" + bytes + "]}\n";
    }

    private void toast(String s) { ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

    @Override
    public void onDestroy() {
        running = false;
        try { server.close(); } catch (Exception ignored) { }
        if (adb != null) adb.close();
    }

    @Override public int onStartCommand(Intent i, int f, int s) { return START_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }
}
