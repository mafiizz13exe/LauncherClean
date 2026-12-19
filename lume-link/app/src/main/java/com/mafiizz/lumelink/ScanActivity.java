package com.mafiizz.lumelink;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private Camera cam;
    private SurfaceView sv;
    private final MultiFormatReader reader = new MultiFormatReader();
    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile boolean done;
    private int pw, ph;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        reader.setHints(hints);

        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Color.BLACK);
        sv = new SurfaceView(this);
        f.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView t = new TextView(this);
        t.setText("Aponte para o QR code na tela da TV");
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setBackgroundColor(0xAA000000);
        t.setPadding(32, 24, 32, 24);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = 96;
        f.addView(t, lp);
        setContentView(f);
        sv.getHolder().addCallback(this);
    }

    @SuppressWarnings("deprecation")
    private void open(SurfaceHolder holder) {
        try {
            cam = Camera.open();
            Camera.Parameters p = cam.getParameters();
            Camera.Size best = null;
            for (Camera.Size s : p.getSupportedPreviewSizes()) {
                if (best == null || Math.abs(s.width * s.height - 1280 * 720) < Math.abs(best.width * best.height - 1280 * 720)) best = s;
            }
            if (best != null) { p.setPreviewSize(best.width, best.height); pw = best.width; ph = best.height; }
            if (p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            cam.setParameters(p);
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0, info);
            int rot = 0;
            switch (getWindowManager().getDefaultDisplay().getRotation()) {
                case Surface.ROTATION_90: rot = 90; break;
                case Surface.ROTATION_180: rot = 180; break;
                case Surface.ROTATION_270: rot = 270; break;
                default: break;
            }
            cam.setDisplayOrientation((info.orientation - rot + 360) % 360);
            cam.setPreviewDisplay(holder);
            cam.setPreviewCallback(this);
            cam.startPreview();
        } catch (Exception e) {
            Toast.makeText(this, "Não foi possível abrir a câmera", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @SuppressWarnings("deprecation")
    private void close() {
        if (cam != null) {
            try { cam.setPreviewCallback(null); cam.stopPreview(); cam.release(); } catch (Exception ignored) { }
            cam = null;
        }
    }

    @Override public void onPreviewFrame(byte[] data, Camera c) {
        if (done || pw == 0) return;
        if (!busy.compareAndSet(false, true)) return;
        final byte[] copy = data.clone();
        ex.execute(new Runnable() {
            @Override public void run() {
                try {
                    PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(copy, pw, ph, 0, 0, pw, ph, false);
                    Result r = reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(src)));
                    found(r.getText());
                } catch (Exception ignored) {
                } finally {
                    reader.reset();
                    busy.set(false);
                }
            }
        });
    }

    private void found(final String text) {
        if (text == null || !text.startsWith("lume://") || done) return;
        done = true;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                setResult(RESULT_OK, new Intent().putExtra("qr", text));
                finish();
            }
        });
    }

    @Override public void surfaceCreated(SurfaceHolder h) { open(h); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { close(); }
    @Override protected void onDestroy() { super.onDestroy(); close(); ex.shutdownNow(); }
}
