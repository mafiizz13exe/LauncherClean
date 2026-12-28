package com.mafiizz.controletv;

import android.app.Service;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.IBinder;
import android.view.InputDevice;
import android.widget.Toast;
import java.util.HashMap;
import java.util.Map;

/** Avisa na tela quando um controle conecta ou sai. */
public class WatchService extends Service implements InputManager.InputDeviceListener {
    private final Map<Integer, String> pads = new HashMap<>();
    private InputManager input;

    static boolean isPad(InputDevice d) {
        return d != null && !d.isVirtual()
                && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
    }

    @Override
    public void onCreate() {
        input = (InputManager) getSystemService(INPUT_SERVICE);
        for (int id : input.getInputDeviceIds())
            if (isPad(input.getInputDevice(id))) pads.put(id, input.getInputDevice(id).getName());
        input.registerInputDeviceListener(this, null);
    }

    @Override
    public void onInputDeviceAdded(int id) {
        InputDevice d = input.getInputDevice(id);
        if (!isPad(d)) return;
        pads.put(id, d.getName());
        Toast.makeText(this, "Controle conectado: " + d.getName() + " (" + pads.size() + " no total)", Toast.LENGTH_LONG).show();
    }

    @Override
    public void onInputDeviceRemoved(int id) {
        String name = pads.remove(id);
        if (name != null) Toast.makeText(this, "Controle desconectado: " + name, Toast.LENGTH_LONG).show();
    }

    @Override public void onInputDeviceChanged(int id) { }
    @Override public int onStartCommand(Intent i, int f, int s) { return START_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }
}
