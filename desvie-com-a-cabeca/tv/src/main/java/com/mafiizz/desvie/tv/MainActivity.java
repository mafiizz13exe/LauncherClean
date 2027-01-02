package com.mafiizz.desvie.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.mafiizz.desvie.Protocolo;
import java.net.*;
import java.security.SecureRandom;
import java.util.Collections;

public class MainActivity extends Activity {
    private boolean noQr;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); inicio(); }

    private LinearLayout tela() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(Color.rgb(12, 6, 32));
        setContentView(l);
        return l;
    }

    private void texto(LinearLayout l, String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER); t.setPadding(8, 8, 8, 8);
        l.addView(t);
    }

    private Button botao(LinearLayout l, String s, Runnable acao) {
        Button bt = new Button(this);
        bt.setText(s); bt.setOnClickListener(v -> acao.run());
        l.addView(bt, new LinearLayout.LayoutParams(500, -2));
        return bt;
    }

    private void inicio() {
        noQr = false;
        LinearLayout l = tela();
        texto(l, "DESVIE COM A CABEÇA", 40);
        botao(l, "Jogar", this::qr).requestFocus();
        botao(l, "Como jogar", () -> new AlertDialog.Builder(this)
            .setMessage("Deixe o celular parado de frente para você e desvie das paredes mexendo a cabeça.")
            .setPositiveButton("OK", null).show());
    }

    private void qr() {
        noQr = true;
        LinearLayout l = tela();
        String codigo = String.format("%06d", new SecureRandom().nextInt(1000000));
        String ip = ip();
        if (ip == null) { texto(l, "Conecte a TV ao Wi-Fi e tente de novo.", 24); return; }
        try {
            BitMatrix m = new QRCodeWriter().encode(Protocolo.qr(ip, codigo), BarcodeFormat.QR_CODE, 420, 420);
            Bitmap bmp = Bitmap.createBitmap(420, 420, Bitmap.Config.RGB_565);
            for (int x = 0; x < 420; x++)
                for (int y = 0; y < 420; y++) bmp.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            ImageView img = new ImageView(this);
            img.setImageBitmap(bmp);
            l.addView(img, new LinearLayout.LayoutParams(420, 420));
        } catch (Exception e) { texto(l, "Erro ao gerar o QR Code", 20); }
        texto(l, "Leia com o aplicativo do celular", 24);
        texto(l, "IP " + ip + "   Código " + codigo, 20);
    }

    private String ip() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (SocketException ignored) { }
        return null;
    }

    @Override public void onBackPressed() { if (noQr) inicio(); else super.onBackPressed(); }
}
