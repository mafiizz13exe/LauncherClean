package com.mafiizz.lumelink;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class LumeAccessibilityService extends AccessibilityService {
    static volatile LumeAccessibilityService inst;

    @Override protected void onServiceConnected() { inst = this; }
    @Override public boolean onUnbind(android.content.Intent i) { inst = null; return super.onUnbind(i); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    void gesture(int action, float x1, float y1, float x2, float y2, int dur) {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        Path p = new Path();
        p.moveTo(x1 * dm.widthPixels, y1 * dm.heightPixels);
        if (action == Proto.TOUCH_SWIPE) p.lineTo(x2 * dm.widthPixels, y2 * dm.heightPixels);
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(p, 0, Math.max(1, dur)));
        dispatchGesture(b.build(), null, null);
    }

    void key(int code) {
        switch (code) {
            case Proto.KEY_BACK: performGlobalAction(GLOBAL_ACTION_BACK); break;
            case Proto.KEY_HOME: performGlobalAction(GLOBAL_ACTION_HOME); break;
            case Proto.KEY_RECENTS: performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case Proto.KEY_NOTIF: performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
            default: break;
        }
    }
}
