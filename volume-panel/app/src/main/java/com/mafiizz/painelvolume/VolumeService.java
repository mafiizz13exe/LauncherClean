package com.mafiizz.painelvolume;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.DecelerateInterpolator;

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
    private WindowManager.LayoutParams lp;
    private boolean receiverOn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = new Runnable() {
        @Override public void run() { hidePanel(); }
    };
    private final Runnable refreshRunnable = new Runnable() {
        @Override public void run() { if (panel != null) panel.refresh(); }
    };
    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            handler.removeCallbacks(refreshRunnable);
            handler.postDelayed(refreshRunnable, 30);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (!receiverOn) {
            try {
                IntentFilter f = new IntentFilter();
                f.addAction("android.media.VOLUME_CHANGED_ACTION");
                f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(volumeReceiver, f, Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(volumeReceiver, f);
                }
                receiverOn = true;
            } catch (RuntimeException ignored) {
            }
        }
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
            boolean up = code == KeyEvent.KEYCODE_VOLUME_UP;
            int before = am.getStreamVolume(stream);
            try {
                am.adjustStreamVolume(stream,
                        up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_ALLOW_RINGER_MODES);
            } catch (SecurityException ignored) {
            }
            // Se o sistema ignorou o comando, aplica o novo valor diretamente
            if (am.getStreamVolume(stream) == before) {
                int min = Build.VERSION.SDK_INT >= 28 ? am.getStreamMinVolume(stream) : 0;
                int max = am.getStreamMaxVolume(stream);
                int target = before + (up ? 1 : -1);
                if (target >= min && target <= max) {
                    try {
                        am.setStreamVolume(stream, target, 0);
                    } catch (SecurityException ignored) {
                    }
                }
            }
            showPanel(stream);
            handler.removeCallbacks(refreshRunnable);
            handler.postDelayed(refreshRunnable, 80);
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
            boolean left = Prefs.left(this);
            lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | (left ? Gravity.START : Gravity.END);
            lp.x = Util.dp(this, 4);
            lp.y = Math.round(dm.heightPixels * 0.10f);
            panel.setAlpha(0f);
            panel.setTranslationX((left ? -1 : 1) * Util.dp(this, 40));
            try {
                wm.addView(panel, lp);
            } catch (RuntimeException ex) {
                panel = null;
                return;
            }
            panel.animate().alpha(1f).translationX(0f).setDuration(170)
                    .setInterpolator(new DecelerateInterpolator()).start();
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

    /** Redimensiona a janela depois que o painel troca entre compacto e expandido. */
    @Override
    public void relayout() {
        final PanelView p = panel;
        if (p == null || lp == null) return;
        p.post(new Runnable() {
            @Override public void run() {
                try {
                    if (panel == p) wm.updateViewLayout(p, lp);
                } catch (RuntimeException ignored) {
                }
            }
        });
    }

    private void hidePanel() {
        handler.removeCallbacks(hideRunnable);
        if (panel == null) return;
        final PanelView p = panel;
        panel = null;
        boolean left = Prefs.left(this);
        p.animate().alpha(0f).translationX((left ? -1 : 1) * Util.dp(this, 30)).setDuration(140)
                .withEndAction(new Runnable() {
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
    public boolean onUnbind(Intent intent) {
        hidePanel();
        if (receiverOn) {
            try {
                unregisterReceiver(volumeReceiver);
            } catch (RuntimeException ignored) {
            }
            receiverOn = false;
        }
        instance = null;
        return super.onUnbind(intent);
    }
}
