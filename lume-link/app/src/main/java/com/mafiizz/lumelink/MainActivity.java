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
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int RQ_SCAN = 1, RQ_PROJ = 2, RQ_CAM = 3;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView status, accState, ovState;
    private String pHost, pTok;
    private int pPort;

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

    private TextView txt(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF0B0B14);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(22), dp(36), dp(22), dp(24));
        sv.addView(l);

        l.addView(txt("Lume Link", 28, Color.WHITE, true));
        TextView sub = txt("Use o celular na TV (Fire TV Stick com o Lume TV).", 14, 0xFF9A9AB0, false);
        sub.setPadding(0, dp(4), 0, dp(14));
        l.addView(sub);
        status = txt("Desconectado", 16, 0xFFB9A6FF, true);
        status.setPadding(0, 0, 0, dp(6));
        l.addView(status);

        l.addView(btn("Escanear QR da TV", 0xFF7C5CFF, new View.OnClickListener() { public void onClick(View v) { startScan(); } }));
        l.addView(btn("Reconectar na última TV", 0xFF3A3A55, new View.OnClickListener() { public void onClick(View v) { reconnect(); } }));
        l.addView(btn("Desconectar", 0xFF553A3A, new View.OnClickListener() { public void onClick(View v) {
            startService(new Intent(MainActivity.this, LinkService.class).setAction(LinkService.ACT_STOP)); } }));

        TextView perm = txt("Permissões (uma vez só)", 16, Color.WHITE, true);
        perm.setPadding(0, dp(26), 0, 0);
        l.addView(perm);
        ovState = txt("", 13, 0xFF9A9AB0, false);
        l.addView(ovState);
        l.addView(btn("Permitir sobrepor outros apps", 0xFF2B2B3D, new View.OnClickListener() { public void onClick(View v) { openOverlaySettings(); } }));
        accState = txt("", 13, 0xFF9A9AB0, false);
        accState.setPadding(0, dp(10), 0, 0);
        l.addView(accState);
        l.addView(btn("Ativar controle pela TV (Acessibilidade)", 0xFF2B2B3D, new View.OnClickListener() { public void onClick(View v) {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } }));

        TextView foot = txt("• Celular e TV precisam estar no mesmo Wi-Fi.\n• Mantenha a tela do celular ligada durante o uso.\n• \"Sobrepor outros apps\" deixa a TV abrir apps no celular.\n• Acessibilidade deixa a TV tocar, rolar e usar Voltar/Início.", 12, 0xFF6C6C85, false);
        foot.setPadding(0, dp(20), 0, 0);
        l.addView(foot);
        setContentView(sv);

        SharedPreferences sp = getSharedPreferences("lume", MODE_PRIVATE);
        pHost = sp.getString("host", null);
        pPort = sp.getInt("port", 0);
        pTok = sp.getString("token", null);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 99);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            status.setText(LinkService.status);
            boolean ov = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(MainActivity.this);
            ovState.setText(ov ? "Sobrepor apps: ativado" : "Sobrepor apps: DESATIVADO");
            accState.setText(accEnabled() ? "Controle (acessibilidade): ativado" : "Controle (acessibilidade): DESATIVADO — a TV só vai ver a tela, sem tocar");
            h.postDelayed(this, 1000);
        }
    };

    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private boolean accEnabled() {
        try {
            String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(getPackageName() + "/" + LumeAccessibilityService.class.getName());
        } catch (Exception e) {
            return false;
        }
    }

    private void openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= 23)
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
    }

    private boolean ensureOverlay() {
        if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) return true;
        new AlertDialog.Builder(this)
                .setTitle("Permissão necessária")
                .setMessage("Para a TV abrir apps do celular, ative \"Sobrepor outros apps\" para o Lume Link e volte.")
                .setPositiveButton("Abrir configurações", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { openOverlaySettings(); } })
                .setNegativeButton("Agora não", null)
                .show();
        return false;
    }

    private void startScan() {
        if (!ensureOverlay()) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, RQ_CAM);
            return;
        }
        startActivityForResult(new Intent(this, ScanActivity.class), RQ_SCAN);
    }

    @Override public void onRequestPermissionsResult(int rq, String[] p, int[] r) {
        if (rq == RQ_CAM && r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) startScan();
        else if (rq == RQ_CAM) Toast.makeText(this, "A câmera é necessária para ler o QR", Toast.LENGTH_LONG).show();
    }

    private void reconnect() {
        if (pHost == null || pTok == null) { Toast.makeText(this, "Escaneie o QR da TV primeiro", Toast.LENGTH_SHORT).show(); return; }
        if (!ensureOverlay()) return;
        askProjection();
    }

    private void askProjection() {
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(m.createScreenCaptureIntent(), RQ_PROJ);
    }

    @Override protected void onActivityResult(int rq, int rc, Intent data) {
        super.onActivityResult(rq, rc, data);
        if (rq == RQ_SCAN && rc == RESULT_OK && data != null) {
            try {
                Uri u = Uri.parse(data.getStringExtra("qr"));
                pHost = u.getHost();
                pPort = u.getPort();
                String path = u.getPath();
                pTok = path == null ? "" : path.replace("/", "");
                getSharedPreferences("lume", MODE_PRIVATE).edit()
                        .putString("host", pHost).putInt("port", pPort).putString("token", pTok).apply();
                askProjection();
            } catch (Exception e) {
                Toast.makeText(this, "QR inválido", Toast.LENGTH_SHORT).show();
            }
        } else if (rq == RQ_PROJ) {
            if (rc == RESULT_OK && data != null) {
                Intent i = new Intent(this, LinkService.class);
                i.putExtra("host", pHost).putExtra("port", pPort).putExtra("token", pTok)
                        .putExtra("rc", rc).putExtra("data", data);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            } else {
                Toast.makeText(this, "Sem permissão para capturar a tela", Toast.LENGTH_LONG).show();
            }
        }
    }
}
