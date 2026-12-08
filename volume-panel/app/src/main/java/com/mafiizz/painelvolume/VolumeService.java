package com.mafiizz.painelvolume;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Captura os botões de volume, muda o volume sem mostrar o painel do sistema
 * e desenha o painel personalizado por cima (janela de acessibilidade, sem
 * precisar da permissão "Exibir sobre outros apps").
 */
public class VolumeService extends AccessibilityService implements PanelView.Host {
    static VolumeService instance;

    private AudioManager am;
    private WindowManager wm;
    private PanelView panel;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = new Runnable() {
        @Override public void run() { hidePanel(); }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    public boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        if (am == null || !Prefs.enabled(this)) return false;
        int mode = am.getMode();
        // Durante ligações, deixa o sistema cuidar do volume
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) return false;

        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            int stream = pickStream();
            int dir = code == KeyEvent.KEYCODE_VOLUME_UP
                    ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            try {
                am.adjustStreamVolume(stream, dir, AudioManager.FLAG_ALLOW_RINGER_MODES);
            } catch (SecurityException ignored) {
            }
            showPanel(stream);
        }
        return true; // consome o evento: o painel do sistema não aparece
    }

    private int pickStream() {
        if (panel != null && panel.isExpanded()) return panel.getActiveStream();
        if (am.isMusicActive() || Prefs.alwaysMedia(this)) return AudioManager.STREAM_MUSIC;
        return AudioManager.STREAM_RING;
    }

    void showPanel(int stream) {
        if (wm == null || am == null) return;
        if (panel == null) {
            panel = new PanelView(this, am, this, Prefs.accent(this));
            DisplayMetrics dm = getResources().getDisplayMetrics();
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | (Prefs.left(this) ? Gravity.START : Gravity.END);
            lp.x = Util.dp(this, 12);
            lp.y = Math.round(dm.heightPixels * 0.18f);
            panel.setAlpha(0f);
            try {
                wm.addView(panel, lp);
            } catch (RuntimeException ex) {
                panel = null;
                return;
            }
            panel.animate().alpha(1f).setDuration(120).start();
        }
        panel.setActiveStream(stream);
        keepAlive();
    }

    @Override
    public void keepAlive() {
        handler.removeCallbacks(hideRunnable);
        long delay = (panel != null && panel.isExpanded()) ? 5000 : 3000;
        handler.postDelayed(hideRunnable, delay);
    }

    @Override
    public void dismiss() { hidePanel(); }

    private void hidePanel() {
        handler.removeCallbacks(hideRunnable);
        if (panel == null) return;
        final PanelView p = panel;
        panel = null;
        p.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
            @Override public void run() {
                try {
                    wm.removeView(p);
                } catch (RuntimeException ignored) {
                }
            }
        }).start();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        hidePanel();
        instance = null;
        return super.onUnbind(intent);
    }
}
