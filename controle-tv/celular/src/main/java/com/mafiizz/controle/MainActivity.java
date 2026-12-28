package com.mafiizz.controle;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Lê o QR code da TV e envia os botões pela rede Wi-Fi. */
public class MainActivity extends Activity {
    private Handler net;
    private Socket socket;
    private OutputStream out;
    private volatile String state = "S 0 8 128 128 128 128 0";
    private TextView status;
    private boolean visible;

    private final Runnable keepAlive = new Runnable() {
        public void run() {
            write(state);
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
        root.addView(new PadView(this, (buttons, hat, a, home) -> {
            state = "S " + buttons + " " + hat + " " + (a[0] & 255) + " " + (a[1] & 255) + " "
                    + (a[2] & 255) + " " + (a[3] & 255) + " " + (home ? 1 : 0);
            String now = state;
            net.post(() -> write(now));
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

    private void connect() {
        String saved = getPreferences(MODE_PRIVATE).getString("tv", null);
        if (saved == null) return;
        Uri u = Uri.parse(saved);
        status.setText("Conectando...");
        net.post(() -> {
            close();
            try {
                Socket s = new Socket();
                s.connect(new InetSocketAddress(u.getHost(), u.getPort()), 4000);
                s.setTcpNoDelay(true);
                s.setSoTimeout(15000);
                s.getOutputStream().write((u.getLastPathSegment() + "\n").getBytes());
                String reply = new BufferedReader(new InputStreamReader(s.getInputStream())).readLine();
                if (reply == null || !reply.startsWith("OK ")) {
                    s.close();
                    show(reply == null ? "A TV recusou. Leia o QR code de novo" : reply);
                    return;
                }
                socket = s;
                out = s.getOutputStream();
                show("Conectado: Jogador " + reply.substring(3));
                net.removeCallbacks(keepAlive);
                net.post(keepAlive);
            } catch (IOException e) {
                show("Não achei a TV. Os dois estão no mesmo Wi-Fi?");
            }
        });
    }

    private void write(String line) {
        if (out == null) return;
        try {
            out.write((line + "\n").getBytes());
        } catch (IOException e) {
            close();
            show("Conexão perdida. Leia o QR code de novo");
        }
    }

    private void close() {
        net.removeCallbacks(keepAlive);
        if (socket != null) try { socket.close(); } catch (IOException ignored) { }
        socket = null;
        out = null;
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
