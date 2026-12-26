package com.mafiizz.lumelink;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int RQ_SCAN = 1, RQ_PROJ = 2, RQ_CAM = 3, RQ_OVERLAY = 4;
    private static final int ACCENT = 0xFF7C5CFF;

    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView status, accState, ovState, lastTv;
    private Button reconnect;
    private String pHost, pTok;
    private int pPort;
    private final Runnable poll = new Runnable() {
        @Override public void run() { refresh(); h.postDelayed(this, 1000); }
    };

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    private Button btn(String t, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(12));
        b.setBackground(g);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView tv(String t, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(0xFF0B0B14);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(22), dp(34), dp(22), dp(24));
        sc.addView(c);

        TextView title = tv("Lume Link", 28, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        c.addView(title);
        TextView sub = tv("Use o celular na TV: espelhe a tela e controle os apps pelo controle remoto.", 14, 0xFF9A9AB0);
        sub.setPadding(0, dp(4), 0, dp(14));
        c.addView(sub);

        status = tv("Desconectado", 18, 0xFFB9A6FF);
        status.setPadding(0, 0, 0, dp(6));
        c.addView(status);

        c.addView(btn("Escanear QR da TV", ACCENT, new View.OnClickListener() {
            @Override public void onClick(View v) { startScan(); }
        }));
        reconnect = btn("Reconectar na última TV", 0xFF2E2E42, new View.OnClickListener() {
            @Override public void onClick(View v) { reconnectLast(); }
        });
        c.addView(reconnect);
        c.addView(btn("Desconectar", 0xFF5A2A3A, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startService(new Intent(MainActivity.this, LinkService.class).setAction(LinkService.ACT_STOP));
            }
        }));

        final Button aTv = btn("", 0xFF2E2E42, null);
        final Button aMute = btn("", 0xFF2E2E42, null);
        aTv.setText(prefs().getBoolean("audio_tv", true) ? "Som na TV: ligado" : "Som na TV: desligado");
        aMute.setText(prefs().getBoolean("mute_phone", true) ? "Silenciar o celular: ligado" : "Silenciar o celular: desligado");
        aTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean n = !prefs().getBoolean("audio_tv", true);
                prefs().edit().putBoolean("audio_tv", n).apply();
                aTv.setText(n ? "Som na TV: ligado" : "Som na TV: desligado");
            }
        });
        aMute.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean n = !prefs().getBoolean("mute_phone", true);
                prefs().edit().putBoolean("mute_phone", n).apply();
                aMute.setText(n ? "Silenciar o celular: ligado" : "Silenciar o celular: desligado");
            }
        });
        c.addView(aTv);
        c.addView(aMute);

        TextView p = tv("Permissões", 16, Color.WHITE);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setPadding(0, dp(24), 0, dp(2));
        c.addView(p);
        ovState = tv("", 13, 0xFF9A9AB0);
        c.addView(ovState);
        c.addView(btn("Permitir sobrepor outros apps", 0xFF2E2E42, new View.OnClickListener() {
            @Override public void onClick(View v) { openOverlaySettings(); }
        }));
        accState = tv("", 13, 0xFF9A9AB0);
        accState.setPadding(0, dp(12), 0, 0);
        c.addView(accState);
        c.addView(btn("Ativar controle pela TV (Acessibilidade)", 0xFF2E2E42, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        }));
        lastTv = tv("", 12, 0xFF6C6C85);
        lastTv.setPadding(0, dp(18), 0, 0);
        c.addView(lastTv);
        TextView note = tv("Mantenha o celular com a tela ligada e no mesmo Wi-Fi da TV. "
                + "Em Acessibilidade, procure por \"Lume Link\" e ative.", 12, 0xFF6C6C85);
        note.setPadding(0, dp(8), 0, 0);
        c.addView(note);
        setContentView(sc);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 99);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!LinkService.active) LinkService.restoreVolume(this);
        h.post(poll);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(poll);
    }

    private SharedPreferences prefs() { return getSharedPreferences("lume", MODE_PRIVATE); }

    private boolean accEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private boolean overlayOk() { return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this); }

    private void refresh() {
        status.setText(LinkService.status);
        ovState.setText(overlayOk() ? "Sobrepor apps: ativado" : "Sobrepor apps: DESATIVADO (necessário para abrir apps pela TV)");
        accState.setText(accEnabled() ? "Acessibilidade: ativada" : "Acessibilidade: desativada (a TV só verá a tela, sem tocar)");
        String host = prefs().getString("host", null);
        reconnect.setVisibility(host == null ? View.GONE : View.VISIBLE);
        lastTv.setText(host == null ? "" : "Última TV: " + host + ":" + prefs().getInt("port", 0));
    }

    private void openOverlaySettings() {
        startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())), RQ_OVERLAY);
    }

    private void startScan() {
        if (!overlayOk()) {
            new AlertDialog.Builder(this).setTitle("Permissão necessária")
                    .setMessage("Para abrir apps do celular quando você escolher na TV, o Lume Link precisa da permissão \"Sobrepor outros apps\".")
                    .setPositiveButton("Abrir configurações", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { openOverlaySettings(); }
                    }).setNegativeButton("Cancelar", null).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 23) {
            java.util.List<String> need = new java.util.ArrayList<>();
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                    && !prefs().getBoolean("asked_audio", false)) {
                need.add(Manifest.permission.RECORD_AUDIO);
                prefs().edit().putBoolean("asked_audio", true).apply();
            }
            if (!need.isEmpty()) {
                requestPermissions(need.toArray(new String[0]), RQ_CAM);
                return;
            }
        }
        startActivityForResult(new Intent(this, ScanActivity.class), RQ_SCAN);
    }

    @Override public void onRequestPermissionsResult(int rq, String[] p, int[] r) {
        super.onRequestPermissionsResult(rq, p, r);
        if (rq == RQ_CAM) {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startScan();
            else Toast.makeText(this, "Sem câmera não dá para ler o QR", Toast.LENGTH_LONG).show();
        }
    }

    private void reconnectLast() {
        String host = prefs().getString("host", null);
        if (host == null) return;
        beginConnect(host, prefs().getInt("port", 0), prefs().getString("token", ""));
    }

    private void beginConnect(String host, int port, String tok) {
        pHost = host; pPort = port; pTok = tok;
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), RQ_PROJ);
    }

    @Override protected void onActivityResult(int rq, int rc, Intent data) {
        super.onActivityResult(rq, rc, data);
        if (rq == RQ_SCAN && rc == RESULT_OK && data != null) {
            Uri u = Uri.parse(data.getStringExtra("qr"));
            String path = u.getPath();
            if (u.getHost() == null || u.getPort() < 0 || TextUtils.isEmpty(path)) {
                Toast.makeText(this, "QR inválido", Toast.LENGTH_LONG).show();
                return;
            }
            String tok = path.substring(1);
            prefs().edit().putString("host", u.getHost()).putInt("port", u.getPort()).putString("token", tok).apply();
            beginConnect(u.getHost(), u.getPort(), tok);
        } else if (rq == RQ_PROJ) {
            if (rc == RESULT_OK && data != null) {
                Intent i = new Intent(this, LinkService.class);
                i.putExtra("host", pHost).putExtra("port", pPort).putExtra("token", pTok).putExtra("rc", rc).putExtra("data", data);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            } else {
                Toast.makeText(this, "É preciso permitir a captura de tela para espelhar na TV", Toast.LENGTH_LONG).show();
            }
        }
    }
}
