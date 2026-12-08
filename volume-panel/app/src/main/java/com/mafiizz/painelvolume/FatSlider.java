package com.mafiizz.painelvolume;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** Barra de volume grossa e arredondada, com o ícone dentro (estilo Android 14). */
class FatSlider extends View {
    interface Listener {
        void onChange(float fraction);
        void onTouch();
        void onRelease();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PorterDuffXfermode atop = new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP);
    private final RectF rect = new RectF();
    private final int accent;
    private final int track;
    private final int iconIdle;
    private final int iconOn;
    private Drawable icon;
    private int iconRes;
    private float shown;
    private boolean dragging;
    private ValueAnimator anim;
    private Listener listener;

    FatSlider(Context c, int accent, int track, int iconIdle, int iconOn) {
        super(c);
        this.accent = accent;
        this.track = track;
        this.iconIdle = iconIdle;
        this.iconOn = iconOn;
    }

    void setListener(Listener l) { listener = l; }

    boolean isDragging() { return dragging; }

    void setIcon(int res) {
        if (res == iconRes) return;
        iconRes = res;
        icon = getContext().getDrawable(res).mutate();
        invalidate();
    }

    void setValue(float v, boolean animate) {
        final float target = Math.max(0f, Math.min(1f, v));
        if (anim != null) anim.cancel();
        if (!animate || Math.abs(target - shown) < 0.001f || !isAttachedToWindow()) {
            shown = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(shown, target);
        anim.setDuration(140);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                shown = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float r = Util.dp(getContext(), 26);
        int sc = c.saveLayer(0, 0, w, h, null);
        paint.setXfermode(null);
        paint.setColor(track);
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, r, r, paint);
        if (shown > 0f) {
            paint.setXfermode(atop);
            paint.setColor(accent);
            float fy = h * (1f - shown);
            rect.set(0, fy, w, h + r);
            c.drawRoundRect(rect, r, r, paint);
            paint.setXfermode(null);
        }
        c.restoreToCount(sc);

        if (icon != null) {
            int s = Util.dp(getContext(), 24);
            int cx = (int) (w / 2);
            int cy = (int) (h - Util.dp(getContext(), 30));
            boolean on = shown * h >= Util.dp(getContext(), 42);
            icon.setTint(on ? iconOn : iconIdle);
            icon.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
            icon.draw(c);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            if (a == MotionEvent.ACTION_DOWN) {
                dragging = true;
                if (anim != null) anim.cancel();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            }
            float f = 1f - e.getY() / getHeight();
            shown = Math.max(0f, Math.min(1f, f));
            invalidate();
            if (listener != null) {
                listener.onTouch();
                listener.onChange(shown);
            }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            if (listener != null) {
                listener.onTouch();
                listener.onRelease();
            }
        }
        return true;
    }
}
