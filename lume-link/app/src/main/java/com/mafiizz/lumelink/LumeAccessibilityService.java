package com.mafiizz.lumelink;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/** Executa toques/gestos e botões globais pedidos pela TV. */
public class LumeAccessibilityService extends AccessibilityService {
    static volatile LumeAccessibilityService inst;

    @Override protected void onServiceConnected() { inst = this; }

    @Override public boolean onUnbind(android.content.Intent i) {
        inst = null;
        return super.onUnbind(i);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }

    @Override public void onInterrupt() { }

    void gesture(int action, float x1, float y1, float x2, float y2, int dur) {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        float ax = Math.max(0, Math.min(1, x1)) * dm.widthPixels, ay = Math.max(0, Math.min(1, y1)) * dm.heightPixels;
        float bx = Math.max(0, Math.min(1, x2)) * dm.widthPixels, by = Math.max(0, Math.min(1, y2)) * dm.heightPixels;
        Path p = new Path();
        p.moveTo(ax, ay);
        if (action == Proto.TOUCH_SWIPE) p.lineTo(bx, by);
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(p, 0, Math.max(20, dur)));
        try { dispatchGesture(b.build(), null, null); } catch (Exception ignored) { }
    }

    void global(int code) {
        switch (code) {
            case Proto.KEY_BACK: performGlobalAction(GLOBAL_ACTION_BACK); break;
            case Proto.KEY_HOME: performGlobalAction(GLOBAL_ACTION_HOME); break;
            case Proto.KEY_RECENTS: performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case Proto.KEY_NOTIF: performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
            default: break;
        }
    }
}
