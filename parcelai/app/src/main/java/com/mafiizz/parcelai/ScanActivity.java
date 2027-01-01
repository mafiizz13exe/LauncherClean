package com.mafiizz.parcelai;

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
        f.addView(new Frame(this), new FrameLayout.LayoutParams(-1, -1));
        Ui ui = new Ui(this);
        TextView t = ui.text("Aponte para o QR Code do Pix", 16, Color.WHITE, true);
        t.setBackground(ui.shape(0xCC121A1B, 24, 0));
        t.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = ui.dp(72);
        f.addView(t, lp);
        if (getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_FLASH)) {
            android.widget.ImageView flash = ui.icon(R.drawable.ic_flash, Color.WHITE, 64);
            flash.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18));
            flash.setBackground(ui.shape(0xCC121A1B, 32, 0));
            flash.setContentDescription("Lanterna");
            flash.setOnClickListener(v -> torch(flash, ui));
            FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(ui.dp(64), ui.dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            fp.bottomMargin = ui.dp(72);
            f.addView(flash, fp);
        }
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

    private boolean torchOn;

    @SuppressWarnings("deprecation")
    private void torch(android.widget.ImageView button, Ui ui) {
        if (cam == null) return;
        try {
            Camera.Parameters p = cam.getParameters();
            java.util.List<String> modes = p.getSupportedFlashModes();
            if (modes == null || !modes.contains(Camera.Parameters.FLASH_MODE_TORCH)) {
                Toast.makeText(this, "Lanterna não disponível", Toast.LENGTH_SHORT).show();
                return;
            }
            torchOn = !torchOn;
            p.setFlashMode(torchOn ? Camera.Parameters.FLASH_MODE_TORCH : Camera.Parameters.FLASH_MODE_OFF);
            cam.setParameters(p);
            button.setBackground(ui.shape(torchOn ? Ui.PRIMARY : 0xCC121A1B, 32, 0));
        } catch (Exception e) {
            Toast.makeText(this, "Lanterna não disponível", Toast.LENGTH_SHORT).show();
        }
    }

    /** Moldura com cantos que pulsam. */
    private static final class Frame extends android.view.View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float pulse;
        private final android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);

        Frame(android.content.Context c) {
            super(c);
            a.setDuration(900);
            a.setRepeatCount(-1);
            a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            a.addUpdateListener(x -> { pulse = (float) x.getAnimatedValue(); invalidate(); });
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); a.start(); }
        @Override protected void onDetachedFromWindow() { a.cancel(); super.onDetachedFromWindow(); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), side = Math.min(w, h) * 0.68f;
            float l = (w - side) / 2, t = (h - side) / 2, r = l + side, b = t + side;
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0x99000000);
            c.drawRect(0, 0, w, t, p);
            c.drawRect(0, b, w, h, p);
            c.drawRect(0, t, l, b, p);
            c.drawRect(r, t, w, b, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(5 * d);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setColor(Ui.PRIMARY);
            float len = (28 + 10 * pulse) * d;
            float[] lines = {l, t, l + len, t, l, t, l, t + len, r, t, r - len, t, r, t, r, t + len,
                    l, b, l + len, b, l, b, l, b - len, r, b, r - len, b, r, b, r, b - len};
            c.drawLines(lines, p);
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
        if (text == null || !text.startsWith("000201") || done) return;
        done = true;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                setResult(RESULT_OK, new Intent().putExtra("qr", text));
                finish();
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        });
    }

    @Override public void surfaceCreated(SurfaceHolder h) { open(h); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { close(); }
    @Override protected void onDestroy() { super.onDestroy(); close(); ex.shutdownNow(); }
}
