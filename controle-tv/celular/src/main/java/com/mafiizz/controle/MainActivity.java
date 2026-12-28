package com.mafiizz.controle;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** O celular vira um gamepad Bluetooth (HID) de verdade. */
public class MainActivity extends Activity {
    private static final byte[] DESCRIPTOR = bytes(
            // gamepad, report 1: 16 botões, direcional (hat), 4 eixos
            0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, 0x01,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
            0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
            0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
            0x65, 0x00, 0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
            0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35, 0x15, 0x00, 0x26, 0xFF, 0x00,
            0x35, 0x00, 0x46, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
            0xC0,
            // report 2: botão PS = Home
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x02, 0x15, 0x00, 0x25, 0x01,
            0x0A, 0x23, 0x02, 0x75, 0x01, 0x95, 0x01, 0x81, 0x02, 0x95, 0x07, 0x81, 0x03, 0xC0);

    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice tv;
    private boolean registered;
    private boolean lastHome;
    private byte[] report = {0, 0, 8, (byte) 128, (byte) 128, (byte) 128, (byte) 128};
    private TextView status;

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.addView(new PadView(this, this::send));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        status = new TextView(this);
        status.setTextColor(0xFFFFFFFF);
        status.setTextSize(11);
        status.setGravity(Gravity.CENTER);
        bar.addView(status);
        LinearLayout buttons = new LinearLayout(this);
        buttons.addView(button("Parear nova TV", v -> discoverable()));
        buttons.addView(button("Conectar", v -> choose()));
        bar.addView(buttons, new LinearLayout.LayoutParams(-2, -2));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                (int) (getResources().getDisplayMetrics().widthPixels * .5f), -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        root.addView(bar, lp);
        setContentView(root);

        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) status.setText("Este celular não tem Bluetooth");
        else if (!hasPermission())
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setOnClickListener(l);
        return b;
    }

    private boolean hasPermission() {
        return Build.VERSION.SDK_INT < 31
                || (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (hasPermission()) start();
        else status.setText("Permita \"Dispositivos por perto\" nas configurações do app");
    }

    private void start() {
        if (adapter == null || !hasPermission()) return;
        if (!adapter.isEnabled()) {
            status.setText("Ligue o Bluetooth e toque em Conectar");
            return;
        }
        if (hid != null) { register(); return; }
        status.setText("Preparando o controle...");
        boolean ok = adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                hid = (BluetoothHidDevice) proxy;
                register();
            }
            public void onServiceDisconnected(int profile) {
                hid = null;
                registered = false;
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) status.setText("Este celular não suporta modo controle Bluetooth (HID)");
    }

    private void register() {
        if (hid == null || registered) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "Controle TV", "Gamepad", "Mafiizz", BluetoothHidDevice.SUBCLASS2_GAMEPAD, DESCRIPTOR);
        boolean ok = hid.registerApp(sdp, null, null, getMainExecutor(), new BluetoothHidDevice.Callback() {
            @Override
            public void onAppStatusChanged(BluetoothDevice device, boolean isRegistered) {
                registered = isRegistered;
                if (!isRegistered) { tv = null; return; }
                status.setText("Pronto. Toque em Parear nova TV ou Conectar");
                String saved = getPreferences(MODE_PRIVATE).getString("tv", null);
                if (saved != null) hid.connect(adapter.getRemoteDevice(saved));
            }

            @Override
            public void onConnectionStateChanged(BluetoothDevice device, int state) {
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    tv = device;
                    getPreferences(MODE_PRIVATE).edit().putString("tv", device.getAddress()).apply();
                    status.setText("Conectado: " + device.getName());
                } else if (state == BluetoothProfile.STATE_CONNECTING) {
                    status.setText("Conectando...");
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    tv = null;
                    status.setText("Desconectado");
                }
            }

            @Override
            public void onGetReport(BluetoothDevice device, byte type, byte id, int size) {
                if (hid != null) hid.replyReport(device, type, id, id == 2 ? new byte[]{0} : report);
            }
        });
        if (!ok) status.setText("Não deu para registrar o controle. Feche outros apps de controle e reabra");
    }

    private void send(int buttons, int hat, byte[] axes, boolean home) {
        report = new byte[]{(byte) buttons, (byte) (buttons >> 8), (byte) hat, axes[0], axes[1], axes[2], axes[3]};
        if (hid == null || tv == null || !hasPermission()) return;
        hid.sendReport(tv, 1, report);
        if (home != lastHome) {
            lastHome = home;
            hid.sendReport(tv, 2, new byte[]{(byte) (home ? 1 : 0)});
        }
    }

    private boolean ready() {
        if (registered && hasPermission()) return true;
        start();
        return false;
    }

    private void discoverable() {
        if (!ready()) return;
        status.setText("Na TV: Configurações > Controles e dispositivos Bluetooth > Outros dispositivos Bluetooth > Adicionar");
        startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300));
    }

    private void choose() {
        if (!ready()) return;
        List<BluetoothDevice> list = new ArrayList<>(adapter.getBondedDevices());
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).getName();
        new AlertDialog.Builder(this).setTitle("Escolha a TV (já pareada)")
                .setItems(names, (d, i) -> { if (hid != null) hid.connect(list.get(i)); }).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
        start();
    }

    @Override
    protected void onDestroy() {
        if (hid != null && hasPermission()) {
            if (tv != null) hid.disconnect(tv);
            hid.unregisterApp();
            adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        }
        super.onDestroy();
    }
}
