package com.mafiizz.controle;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import java.util.Random;

/** Lê o QR code da TV e envia os botões pela rede Wi-Fi. */
public class MainActivity extends Activity {
    private Handler net;
    private Adb adb;
    private Adb.Stream pad;
    private int id;
    private boolean home;
    private volatile String state = "1,0,0,8,128,128,128,128";
    private volatile boolean homeDown;
    private TextView status;
    private boolean visible;

    /** Percebe quando a TV cai. */
    private final Runnable watch = new Runnable() {
        public void run() {
            if (adb == null) return;
            if (!adb.connected || pad.closed) {
                show("Conexão perdida: " + pad.output);
                close();
                return;
            }
            net.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        HandlerThread t = new HandlerThread("net");
        t.start();
        net = new Handler(t.getLooper());

        FrameLayout root = new FrameLayout(this);
        root.addView(new PadView(this, (buttons, hat, ax, h) -> {
            state = "1," + (buttons & 255) + "," + (buttons >> 8 & 255) + "," + hat + "," + (ax[0] & 255) + ","
                    + (ax[1] & 255) + "," + (ax[2] & 255) + "," + (ax[3] & 255);
            homeDown = h;
            String now = state;
            net.post(() -> send(now, h));
        }));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        status = new TextView(this);
        status.setTextColor(0xFFFFFFFF);
        status.setGravity(Gravity.CENTER);
        status.setText("Toque em Ler QR code");
        bar.addView(status);
        Button scan = new Button(this);
        scan.setText("Ler QR code");
        scan.setOnClickListener(v -> new IntentIntegrator(this)
                .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setPrompt("Aponte para o QR code da TV")
                .setBeepEnabled(false)
                .initiateScan());
        bar.addView(scan, new LinearLayout.LayoutParams(-2, -2));
        root.addView(bar, new FrameLayout.LayoutParams(
                getResources().getDisplayMetrics().widthPixels / 3, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(root);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        IntentResult r = IntentIntegrator.parseActivityResult(req, res, data);
        if (r == null || r.getContents() == null) return;
        if (!r.getContents().startsWith("controletv://")) {
            status.setText("Esse QR code não é da TV");
            return;
        }
        getPreferences(MODE_PRIVATE).edit().putString("tv", r.getContents()).apply();
        if (visible) connect();
    }

    /** Entra no ADB da TV e cria um gamepad nela. */
    private void connect() {
        String saved = getPreferences(MODE_PRIVATE).getString("tv", null);
        if (saved == null) return;
        String host = Uri.parse(saved).getHost();
        status.setText("Conectando... olhe a TV e marque \"Sempre permitir\"");
        net.post(() -> {
            close();
            Adb a = new Adb();
            try {
                a.connect(getFilesDir(), host, true);
                Adb.Stream s = a.open("exec:hid - 2>&1");
                SharedPreferences p = getPreferences(MODE_PRIVATE);
                id = p.getInt("id", 0);
                if (id == 0) {
                    id = 1 + new Random().nextInt(30000);
                    p.edit().putInt("id", id).apply();
                }
                String model = Build.MODEL.replaceAll("[^A-Za-z0-9 _-]", "");
                a.write(s, "{\"id\":" + id + ",\"command\":\"register\",\"name\":\"Controle " + model
                        + "\",\"vid\":4660,\"pid\":" + id + ",\"descriptor\":" + Hid.DESCRIPTOR + "}\n"
                        + "{\"id\":" + id + ",\"command\":\"delay\",\"duration\":500}\n");
                Thread.sleep(1000);
                if (s.closed || !a.connected) {
                    a.close();
                    show("A TV não criou o controle: " + s.output);
                    return;
                }
                adb = a;
                pad = s;
                home = false;
                send(state, homeDown);
                show("Controle conectado na TV");
                net.postDelayed(watch, 1000);
            } catch (Exception e) {
                a.close();
                show("Falha ao " + a.step + "\n" + e.getClass().getSimpleName() + " " + e.getMessage());
            }
        });
    }

    private void send(String report, boolean h) {
        if (adb == null) return;
        adb.write(pad, line(report));
        if (h != home) adb.write(pad, line("2," + (h ? 1 : 0)));
        home = h;
    }

    private String line(String report) {
        return "{\"id\":" + id + ",\"command\":\"report\",\"report\":[" + report + "]}\n";
    }

    private void close() {
        net.removeCallbacks(watch);
        if (adb != null) {
            adb.closeStream(pad); // fecha o hid e o controle some da TV
            adb.close();
        }
        adb = null;
        pad = null;
    }

    private void show(String s) { runOnUiThread(() -> status.setText(s)); }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
        connect();
    }

    @Override
    protected void onPause() {
        visible = false;
        net.post(this::close);
        super.onPause();
    }
}
