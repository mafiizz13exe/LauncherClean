package com.mafiizz.painelvolume;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String ADB_CMD =
            "adb shell pm grant com.mafiizz.painelvolume android.permission.WRITE_SECURE_SETTINGS";

    private boolean night;
    private int pageBg;
    private int cardBg;
    private int fg;
    private int muted;
    private int tonal;
    private int accent;

    private View statusDot;
    private TextView statusTitle;
    private TextView statusSub;
    private TextView chkService;
    private TextView chkShizuku;
    private TextView chkSecure;
    private LinearLayout setupCard;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        pageBg = night ? 0xFF111113 : 0xFFF2F2F6;
        cardBg = night ? 0xFF1C1C20 : 0xFFFFFFFF;
        fg = night ? 0xFFF2F2F4 : 0xFF1C1C1E;
        muted = night ? 0xFF9A9AA2 : 0xFF7A7A82;
        tonal = night ? 0xFF2E2E34 : 0xFFEBEBF0;
        accent = Prefs.accent(this);

        getWindow().setStatusBarColor(pageBg);
        getWindow().setNavigationBarColor(pageBg);
        if (!night) {
            View d = getWindow().getDecorView();
            d.setSystemUiVisibility(d.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(pageBg);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(28), dp(16), dp(32));
        sv.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);

        TextView title = tv("Painel de Volume", 28, fg, true);
        title.setPadding(dp(4), 0, 0, 0);
        root.addView(title);
        TextView sub = tv("Um painel de volume novo no lugar do padrão do sistema.", 14, muted, false);
        sub.setPadding(dp(4), dp(2), 0, dp(4));
        root.addView(sub);

        // ---- Status ----
        LinearLayout status = card();
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(14), dp(14));
        dl.rightMargin = dp(12);
        top.addView(statusDot, dl);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        statusTitle = tv("", 18, fg, true);
        statusSub = tv("", 13, muted, false);
        col.addView(statusTitle);
        col.addView(statusSub);
        top.addView(col);
        status.addView(top);
        chkService = tv("", 13, muted, false);
        chkShizuku = tv("", 13, muted, false);
        chkSecure = tv("", 13, muted, false);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = dp(12);
        LinearLayout checks = new LinearLayout(this);
        checks.setOrientation(LinearLayout.VERTICAL);
        checks.addView(chkService);
        checks.addView(chkShizuku);
        checks.addView(chkSecure);
        status.addView(checks, cl);
        status.addView(button("Testar painel", false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (VolumeService.instance == null) {
                    toast("Ative o serviço de acessibilidade primeiro.");
                } else {
                    VolumeService.instance.showPanel(AudioManager.STREAM_MUSIC);
                }
            }
        }));
        root.addView(status);

        // ---- Ativação ----
        setupCard = card();
        setupCard.addView(tv("Ativar o painel", 17, fg, true));
        TextView sd = tv("O jeito mais fácil: com o Shizuku aberto e iniciado, um toque libera a configuração "
                + "restrita, concede a permissão e liga o serviço.", 13, muted, false);
        sd.setPadding(0, dp(4), 0, 0);
        setupCard.addView(sd);
        setupCard.addView(button("Liberar e ativar com Shizuku", true, new View.OnClickListener() {
            @Override public void onClick(View v) { shizukuSetup(); }
        }));
        TextView manual = tv("Sem Shizuku", 14, fg, true);
        manual.setPadding(0, dp(16), 0, 0);
        setupCard.addView(manual);
        TextView md = tv("Abra a acessibilidade e ligue “Painel de Volume”. Se o Android disser “Configuração "
                + "restrita”, vá em Informações do app → menu ⋮ → “Permitir configurações restritas” e tente de novo.", 13, muted, false);
        md.setPadding(0, dp(4), 0, 0);
        setupCard.addView(md);
        setupCard.addView(button("Abrir acessibilidade", false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        }));
        setupCard.addView(button("Informações do app", false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        }));
        root.addView(setupCard);

        // ---- Ajustes ----
        LinearLayout set = card();
        set.addView(tv("Ajustes", 17, fg, true));
        set.addView(switchRow("Painel personalizado", "Desligue para voltar ao painel do sistema.",
                Prefs.enabled(this), new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                        Prefs.setEnabled(MainActivity.this, on);
                    }
                }));
        set.addView(switchRow("Sempre controlar a mídia", "Os botões mexem no volume da mídia mesmo sem nada tocando.",
                Prefs.alwaysMedia(this), new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                        Prefs.setAlwaysMedia(MainActivity.this, on);
                    }
                }));
        set.addView(switchRow("Painel no lado esquerdo", "Por padrão ele aparece no lado direito.",
                Prefs.left(this), new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                        Prefs.setLeft(MainActivity.this, on);
                    }
                }));
        TextView cor = tv("Cor do painel", 16, fg, false);
        cor.setPadding(0, dp(14), 0, dp(4));
        set.addView(cor);
        LinearLayout colors = new LinearLayout(this);
        colors.setOrientation(LinearLayout.HORIZONTAL);
        int[] cs = {0xFFE8002D, 0xFF2979FF, 0xFF00C853, 0xFF8E24AA, 0xFFFF9100};
        for (final int c : cs) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            if (c == accent) g.setStroke(dp(3), fg);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
            lp.rightMargin = dp(12);
            lp.topMargin = dp(6);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.setAccent(MainActivity.this, c);
                    recreate();
                }
            });
            colors.addView(dot, lp);
        }
        set.addView(colors);
        root.addView(set);

        // ---- Avançado ----
        LinearLayout adv = card();
        adv.addView(tv("Avançado (ADB)", 17, fg, true));
        TextView ad = tv("Rode uma vez por ADB ou depuração sem fio. Depois, o app consegue ligar o serviço sozinho.", 13, muted, false);
        ad.setPadding(0, dp(4), 0, dp(8));
        adv.addView(ad);
        TextView cmd = tv(ADB_CMD, 12, fg, false);
        cmd.setTypeface(Typeface.MONOSPACE);
        cmd.setTextIsSelectable(true);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(tonal);
        cg.setCornerRadius(dp(12));
        cmd.setBackground(cg);
        cmd.setPadding(dp(12), dp(10), dp(12), dp(10));
        adv.addView(cmd);
        adv.addView(button("Copiar comando", false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("adb", ADB_CMD));
                toast("Comando copiado");
            }
        }));
        adv.addView(button("Ativar serviço (após o comando)", false, new View.OnClickListener() {
            @Override public void onClick(View v) { autoEnable(); }
        }));
        root.addView(adv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
    }

    private void updateStatus() {
        boolean on = serviceEnabled();
        boolean shz = ShizukuHelper.running();
        boolean sec = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? 0xFF00C853 : 0xFFE8002D);
        statusDot.setBackground(g);
        statusTitle.setText(on ? "Painel ativo" : "Painel desligado");
        statusSub.setText(on ? "Os botões de volume já usam o painel novo."
                : "Siga a ativação abaixo para ligar o serviço.");
        chkService.setText(mark(on) + "  Serviço de acessibilidade");
        chkShizuku.setText(mark(shz) + "  Shizuku em execução");
        chkSecure.setText(mark(sec) + "  Permissão de ativação automática");
        setupCard.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    private String mark(boolean ok) { return ok ? "✔" : "○"; }

    private boolean serviceEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        ComponentName me = new ComponentName(this, VolumeService.class);
        for (String part : s.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(part);
            if (me.equals(cn)) return true;
        }
        return false;
    }

    private void shizukuSetup() {
        if (!ShizukuHelper.running()) {
            toast("Abra o app Shizuku e inicie o serviço primeiro.");
            return;
        }
        if (!ShizukuHelper.granted()) {
            ShizukuHelper.requestPermission();
            toast("Permita o acesso no Shizuku e toque no botão de novo.");
            return;
        }
        toast("Liberando…");
        new Thread(new Runnable() {
            @Override public void run() {
                String pkg = getPackageName();
                String r1;
                String r2;
                try {
                    r1 = ShizukuHelper.exec("appops set " + pkg + " ACCESS_RESTRICTED_SETTINGS allow");
                    r2 = ShizukuHelper.exec("pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS");
                } catch (Throwable t) {
                    final String msg = String.valueOf(t);
                    runOnUiThread(new Runnable() {
                        @Override public void run() { toast("Falha no Shizuku: " + msg); }
                    });
                    return;
                }
                final String info = (r1 + " " + r2).trim();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!info.isEmpty()) toast(info);
                        autoEnable();
                    }
                });
            }
        }).start();
    }

    private void autoEnable() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            toast("Permissão ainda não concedida. Use o Shizuku ou o comando ADB.");
            return;
        }
        try {
            String cur = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String me = new ComponentName(this, VolumeService.class).flattenToString();
            if (!serviceEnabled()) {
                String novo = (cur == null || cur.isEmpty()) ? me : cur + ":" + me;
                Settings.Secure.putString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, novo);
            }
            Settings.Secure.putInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            toast("Serviço ativado");
            updateStatus();
        } catch (SecurityException e) {
            toast("Sem permissão para alterar configurações seguras.");
        }
    }

    // ---------- helpers de UI ----------

    private int dp(float v) { return Util.dp(this, v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cardBg);
        g.setCornerRadius(dp(22));
        l.setBackground(g);
        l.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        l.setLayoutParams(lp);
        return l;
    }

    private TextView button(String s, boolean primary, View.OnClickListener l) {
        TextView t = tv(s, 15, primary ? 0xFFFFFFFF : fg, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(14), dp(12), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(primary ? accent : tonal);
        g.setCornerRadius(dp(16));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), g, null));
        t.setClickable(true);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout switchRow(String title, String subtitle, boolean checked,
                                   CompoundButton.OnCheckedChangeListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(4));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 16, fg, false));
        col.addView(tv(subtitle, 12, muted, false));
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(this);
        sw.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{0xFFFFFFFF, night ? 0xFFB0B0B8 : 0xFFFFFFFF}));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{accent, night ? 0xFF55555C : 0xFFC9C9D0}));
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(l);
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.toggle(); }
        });
        return row;
    }
}
