package com.mafiizz.painelvolume;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Barra vertical de volume (arrastável). */
class VSlider extends View {
    interface Listener {
        void onChange(float fraction);
        void onTouch();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int accent;
    private final int track;
    private float value;
    private Listener listener;

    VSlider(Context c, int accent, int track) {
        super(c);
        this.accent = accent;
        this.track = track;
    }

    void setListener(Listener l) { listener = l; }

    void setValue(float v) {
        value = Math.max(0f, Math.min(1f, v));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = Util.dp(getContext(), 10);
        float cx = getWidth() / 2f;
        float top = Util.dp(getContext(), 4);
        float bottom = getHeight() - top;
        paint.setColor(track);
        rect.set(cx - w / 2, top, cx + w / 2, bottom);
        c.drawRoundRect(rect, w / 2, w / 2, paint);
        if (value > 0f) {
            float fy = bottom - (bottom - top) * value;
            rect.set(cx - w / 2, Math.min(fy, bottom - w), cx + w / 2, bottom);
            paint.setColor(accent);
            c.drawRoundRect(rect, w / 2, w / 2, paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            if (a == MotionEvent.ACTION_DOWN && getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            float top = Util.dp(getContext(), 4);
            float bottom = getHeight() - top;
            float f = 1f - (e.getY() - top) / (bottom - top);
            value = Math.max(0f, Math.min(1f, f));
            invalidate();
            if (listener != null) {
                listener.onTouch();
                listener.onChange(value);
            }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            if (listener != null) listener.onTouch();
        }
        return true;
    }
}
