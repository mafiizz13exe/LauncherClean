package com.mafiizz.controletv;

import android.app.Activity;
import android.content.Intent;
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
    private TextView list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        input = (InputManager) getSystemService(INPUT_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(80, 50, 80, 50);
        root.setBackgroundColor(0xFF10131A);
        root.addView(text("Controle TV", 32));
        root.addView(text("1. Abra o app Controle TV no celular e toque em \"Parear nova TV\"\n"
                + "2. Aqui na TV: Configurações > Controles e dispositivos Bluetooth > Outros dispositivos Bluetooth > Adicionar\n"
                + "3. Repita com o segundo celular para jogar em dois", 18));
        Button open = new Button(this);
        open.setText("Abrir configurações");
        open.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (Exception e) { Toast.makeText(this, "Abra pelo menu da TV", Toast.LENGTH_LONG).show(); }
        });
        root.addView(open, new LinearLayout.LayoutParams(-2, -2));
        list = text("", 22);
        root.addView(list);
        setContentView(root);
        startService(new Intent(this, WatchService.class));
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
            if (!WatchService.isPad(d)) continue;
            n++;
            s.append("Jogador ").append(n).append(": ").append(d.getName())
                    .append("   ").append(last.containsKey(id) ? last.get(id) : "aperte um botão").append('\n');
        }
        list.setText(n == 0 ? "Nenhum controle conectado" : n + " controle(s) conectado(s)\n\n" + s);
    }

    // eventos de gamepad ficam na tela de teste; o controle remoto continua navegando
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (WatchService.isPad(e.getDevice())) {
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

    @Override protected void onResume() { super.onResume(); input.registerInputDeviceListener(this, null); refresh(); }
    @Override protected void onPause() { super.onPause(); input.unregisterInputDeviceListener(this); }
    @Override public void onInputDeviceAdded(int id) { refresh(); }
    @Override public void onInputDeviceRemoved(int id) { refresh(); }
    @Override public void onInputDeviceChanged(int id) { refresh(); }
}
