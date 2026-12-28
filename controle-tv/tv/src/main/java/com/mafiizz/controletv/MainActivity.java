package com.mafiizz.controletv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Handler;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.net.*;
import java.util.Collections;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.HashMap;
import java.util.Map;

/** Mostra os controles conectados e testa os botões de cada um. */
public class MainActivity extends Activity implements InputManager.InputDeviceListener {
    private final Map<Integer, String> last = new HashMap<>();
    private InputManager input;
    private TextView list, info;
    private ImageView qr;
    private String shown;
    private final Handler handler = new Handler();
    private final Runnable tick = new Runnable() {
        public void run() {
            showQr();
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    static boolean isPad(InputDevice d) {
        return d != null && !d.isVirtual()
                && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
    }

    private void showQr() {
        String ip = null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) ip = a.getHostAddress();
        } catch (Exception ignored) { }
        info.setText(ip == null ? "Conecte a TV no Wi-Fi"
                : ServerService.adbStatus + "\nLeia o QR code no app do celular (mesmo Wi-Fi)");
        if (ip == null) return;
        String url = "controletv://" + ip + ":" + ServerService.PORT + "/" + ServerService.token(this);
        if (url.equals(shown)) return;
        try {
            BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 340, 340);
            Bitmap b = Bitmap.createBitmap(340, 340, Bitmap.Config.RGB_565);
            for (int x = 0; x < 340; x++)
                for (int y = 0; y < 340; y++) b.setPixel(x, y, m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
            qr.setImageBitmap(b);
            shown = url;
        } catch (Exception ignored) { }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        input = (InputManager) getSystemService(INPUT_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(60, 20, 60, 20);
        root.setBackgroundColor(0xFF10131A);
        root.addView(text("Controle TV", 32));
        info = text("", 18);
        root.addView(info);
        qr = new ImageView(this);
        root.addView(qr, new LinearLayout.LayoutParams(340, 340));
        list = text("", 22);
        root.addView(list);
        setContentView(root);
        startForegroundService(new Intent(this, ServerService.class));
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFFFFFFFF);
        t.setPadding(0, 12, 0, 12);
        return t;
    }

    private void refresh() {
        StringBuilder s = new StringBuilder();
        int n = 0;
        for (int id : input.getInputDeviceIds()) {
            InputDevice d = input.getInputDevice(id);
            if (!isPad(d)) continue;
            n++;
            s.append("Jogador ").append(n).append(": ").append(d.getName())
                    .append("   ").append(last.containsKey(id) ? last.get(id) : "aperte um botão").append('\n');
        }
        list.setText(n == 0 ? "Nenhum controle conectado" : n + " controle(s) conectado(s)\n\n" + s);
    }

    // eventos de gamepad ficam na tela de teste; o controle remoto continua navegando
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (isPad(e.getDevice())) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                last.put(e.getDeviceId(), KeyEvent.keyCodeToString(e.getKeyCode()).replace("KEYCODE_", ""));
                refresh();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return super.dispatchGenericMotionEvent(e);
        last.put(e.getDeviceId(), String.format("esq %.1f %.1f | dir %.1f %.1f | cruz %.0f %.0f",
                e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
                e.getAxisValue(MotionEvent.AXIS_Z), e.getAxisValue(MotionEvent.AXIS_RZ),
                e.getAxisValue(MotionEvent.AXIS_HAT_X), e.getAxisValue(MotionEvent.AXIS_HAT_Y)));
        refresh();
        return true;
    }

    @Override protected void onResume() { super.onResume(); input.registerInputDeviceListener(this, null); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); input.unregisterInputDeviceListener(this); }
    @Override public void onInputDeviceAdded(int id) { refresh(); }
    @Override public void onInputDeviceRemoved(int id) { refresh(); }
    @Override public void onInputDeviceChanged(int id) { refresh(); }
}
