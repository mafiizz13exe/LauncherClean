package com.mafiizz.painelvolume;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String ADB_CMD =
            "adb shell pm grant com.mafiizz.painelvolume android.permission.WRITE_SECURE_SETTINGS";

    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Util.dp(this, 20);
        root.setPadding(pad, Util.dp(this, 40), pad, pad);
        sv.addView(root);
        setContentView(sv);

        root.addView(text("Painel de Volume", 26, true));
        status = text("", 15, false);
        status.setPadding(0, Util.dp(this, 8), 0, Util.dp(this, 8));
        root.addView(status);

        root.addView(text("Liberar com Shizuku (recomendado)", 18, true));
        root.addView(text("Se o Android mostrar “Configuração restrita” ao ativar o serviço, use este botão. "
                + "Precisa do app Shizuku aberto e iniciado (depuração sem fio). Ele libera a configuração restrita, "
                + "concede a permissão segura e já liga o serviço.", 14, false));
        root.addView(button("Liberar e ativar com Shizuku", new View.OnClickListener() {
            @Override public void onClick(View v) { shizukuSetup(); }
        }));
        root.addView(space(16));
        root.addView(text("Ou ative manualmente", 18, true));
        root.addView(text("Ative o serviço “Painel de Volume” em Acessibilidade. Ele só detecta os botões de volume.", 14, false));
        root.addView(button("Abrir acessibilidade", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        }));
        root.addView(text("Se o Android disser que a configuração está restrita (app instalado fora da Play Store): "
                + "Informações do app → menu ⋮ (canto superior) → “Permitir configurações restritas”. Depois volte e ative o serviço.", 13, false));
        root.addView(button("Abrir informações do app", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        }));
        root.addView(button("Testar painel", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (VolumeService.instance == null) {
                    Toast.makeText(MainActivity.this, "Ative o serviço de acessibilidade primeiro.", Toast.LENGTH_LONG).show();
                } else {
                    VolumeService.instance.showPanel(AudioManager.STREAM_MUSIC);
                }
            }
        }));

        root.addView(space(16));
        root.addView(text("2. Ajustes", 18, true));
        root.addView(sw("Painel personalizado ligado", Prefs.enabled(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { Prefs.setEnabled(MainActivity.this, on); }
        }));
        root.addView(sw("Controlar mídia mesmo sem nada tocando", Prefs.alwaysMedia(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { Prefs.setAlwaysMedia(MainActivity.this, on); }
        }));
        root.addView(sw("Painel no lado esquerdo", Prefs.left(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { Prefs.setLeft(MainActivity.this, on); }
        }));

        root.addView(text("Cor do painel", 14, false));
        LinearLayout colors = new LinearLayout(this);
        colors.setOrientation(LinearLayout.HORIZONTAL);
        int[] cs = {0xFFE8002D, 0xFF2979FF, 0xFF00C853, 0xFF8E24AA, 0xFFFF9100};
        for (final int col : cs) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(col);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Util.dp(this, 40), Util.dp(this, 40));
            lp.rightMargin = Util.dp(this, 12);
            lp.topMargin = Util.dp(this, 8);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.setAccent(MainActivity.this, col);
                    Toast.makeText(MainActivity.this, "Cor salva", Toast.LENGTH_SHORT).show();
                }
            });
            colors.addView(dot, lp);
        }
        root.addView(colors);

        root.addView(space(16));
        root.addView(text("3. Ativação automática (opcional)", 18, true));
        root.addView(text("Com o Shizuku, ADB ou depuração sem fio, rode o comando abaixo uma vez. "
                + "Depois disso o app consegue ativar o serviço sozinho, sem passar pelas configurações.", 14, false));
        TextView cmd = text(ADB_CMD, 12, false);
        cmd.setTextIsSelectable(true);
        root.addView(cmd);
        root.addView(button("Copiar comando", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("adb", ADB_CMD));
                Toast.makeText(MainActivity.this, "Comando copiado", Toast.LENGTH_SHORT).show();
            }
        }));
        root.addView(button("Ativar serviço automaticamente", new View.OnClickListener() {
            @Override public void onClick(View v) { autoEnable(); }
        }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean on = serviceEnabled();
        status.setText(on ? "● Serviço ativo — os botões de volume já usam o painel novo."
                : "○ Serviço desligado — siga o passo 1.");
    }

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
            Toast.makeText(this, "Abra o app Shizuku e inicie o serviço primeiro.", Toast.LENGTH_LONG).show();
            return;
        }
        if (!ShizukuHelper.granted()) {
            ShizukuHelper.requestPermission();
            Toast.makeText(this, "Permita o acesso no Shizuku e toque no botão de novo.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Liberando…", Toast.LENGTH_SHORT).show();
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
                        @Override public void run() {
                            Toast.makeText(MainActivity.this, "Falha no Shizuku: " + msg, Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                final String info = (r1 + " " + r2).trim();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!info.isEmpty()) Toast.makeText(MainActivity.this, info, Toast.LENGTH_LONG).show();
                        autoEnable();
                    }
                });
            }
        }).start();
    }

    private void autoEnable() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Permissão ainda não concedida. Rode o comando do passo 3.", Toast.LENGTH_LONG).show();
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
            Toast.makeText(this, "Serviço ativado", Toast.LENGTH_SHORT).show();
            onResume();
        } catch (SecurityException e) {
            Toast.makeText(this, "Sem permissão para alterar configurações seguras.", Toast.LENGTH_LONG).show();
        }
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, Util.dp(this, 4), 0, Util.dp(this, 4));
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setOnClickListener(l);
        return bt;
    }

    private Switch sw(String s, boolean checked, CompoundButton.OnCheckedChangeListener l) {
        Switch w = new Switch(this);
        w.setText(s);
        w.setChecked(checked);
        w.setOnCheckedChangeListener(l);
        w.setPadding(0, Util.dp(this, 10), 0, Util.dp(this, 10));
        return w;
    }

    private View space(int dp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, Util.dp(this, dp)));
        return v;
    }
}
