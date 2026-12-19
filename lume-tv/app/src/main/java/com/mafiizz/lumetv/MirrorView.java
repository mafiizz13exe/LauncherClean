package com.mafiizz.lumetv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

/** Mostra a tela do celular e o cursor controlado pelo controle remoto. */
final class MirrorView extends SurfaceView implements SurfaceHolder.Callback {
    private final Object lock = new Object();
    private Bitmap frame;
    private boolean ready, cursorOn = true;
    private float cx = .5f, cy = .5f;
    private final Rect dst = new Rect();
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dens;

    MirrorView(Context c) {
        super(c);
        dens = c.getResources().getDisplayMetrics().density;
        getHolder().addCallback(this);
        fill.setColor(0xCCFFFFFF);
        ring.setColor(0xFF000000);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.5f * dens);
        txt.setColor(0xFF9A9AB0);
        txt.setTextSize(18 * dens);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    void showFrame(Bitmap b) {
        synchronized (lock) { frame = b; drawLocked(); }
    }

    void clearFrame() {
        synchronized (lock) { frame = null; drawLocked(); }
    }

    void redraw() {
        synchronized (lock) { drawLocked(); }
    }

    void setCursorVisible(boolean v) {
        synchronized (lock) { cursorOn = v; drawLocked(); }
    }

    float cx() { return cx; }
    float cy() { return cy; }

    int frameW() { Bitmap f = frame; return f == null ? 0 : f.getWidth(); }
    int frameH() { Bitmap f = frame; return f == null ? 0 : f.getHeight(); }

    /** Move o cursor; retorna bits de borda atingida: 1 esq, 2 dir, 4 cima, 8 baixo. */
    int move(int dx, int dy, int px) {
        synchronized (lock) {
            float w = Math.max(1, dst.width()), h = Math.max(1, dst.height());
            float nx = cx + dx * px / w, ny = cy + dy * px / h;
            int edge = 0;
            if (nx < 0) { nx = 0; if (dx < 0) edge |= 1; }
            if (nx > 1) { nx = 1; if (dx > 0) edge |= 2; }
            if (ny < 0) { ny = 0; if (dy < 0) edge |= 4; }
            if (ny > 1) { ny = 1; if (dy > 0) edge |= 8; }
            cx = nx; cy = ny;
            drawLocked();
            return edge;
        }
    }

    private void drawLocked() {
        if (!ready) return;
        SurfaceHolder h = getHolder();
        Canvas c = null;
        try {
            c = h.lockCanvas();
            if (c == null) return;
            c.drawColor(Color.BLACK);
            int vw = c.getWidth(), vh = c.getHeight();
            if (frame != null) {
                float s = Math.min((float) vw / frame.getWidth(), (float) vh / frame.getHeight());
                int w = (int) (frame.getWidth() * s), hh = (int) (frame.getHeight() * s);
                dst.set((vw - w) / 2, (vh - hh) / 2, (vw + w) / 2, (vh + hh) / 2);
                c.drawBitmap(frame, null, dst, bmpPaint);
            } else {
                dst.set(0, 0, vw, vh);
                c.drawText("Aguardando a imagem do celular…", vw / 2f, vh / 2f, txt);
            }
            if (cursorOn) {
                float px = dst.left + cx * dst.width(), py = dst.top + cy * dst.height();
                c.drawCircle(px, py, 9 * dens, fill);
                c.drawCircle(px, py, 9 * dens, ring);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                try { h.unlockCanvasAndPost(c); } catch (Exception ignored) { }
            }
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { ready = true; redraw(); }
    @Override public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) { redraw(); }
    @Override public void surfaceDestroyed(SurfaceHolder holder) { ready = false; }
}
