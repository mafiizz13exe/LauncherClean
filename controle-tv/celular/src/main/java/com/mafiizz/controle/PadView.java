package com.mafiizz.controle;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;
import java.util.Arrays;

/** Controle estilo PlayStation com multitoque. */
public class PadView extends View {
    public interface Listener { void onState(int buttons, int hat, byte[] axes, boolean home); }

    // bit = número do botão HID - 1 (mapa padrão de gamepad do Android)
    private static final String[] LABEL = {"✕", "○", "□", "△", "L1", "R1", "L2", "R2", "SELECT", "START", "L3", "R3", "PS"};
    private static final int[] BIT = {0, 1, 3, 4, 6, 7, 8, 9, 10, 11, 13, 14, -1};
    private static final int[] COLOR = {0xFF7FB2F0, 0xFFF07F7F, 0xFFE79BD0, 0xFF6FD6B0};
    // posição em fração da tela: x, y, raio (fração da altura)
    private static final float[][] POS = {
            {.84f, .60f, .085f}, {.915f, .46f, .085f}, {.765f, .46f, .085f}, {.84f, .32f, .085f},
            {.07f, .10f, .075f}, {.93f, .10f, .075f}, {.18f, .10f, .075f}, {.82f, .10f, .075f},
            {.40f, .30f, .065f}, {.60f, .30f, .065f}, {.23f, .84f, .06f}, {.77f, .84f, .06f},
            {.50f, .48f, .065f}};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Listener listener;
    private final Vibrator vibrator;
    private final boolean[] down = new boolean[LABEL.length];
    private final int[] stickPointer = {-1, -1};
    private final float[] stick = new float[4];
    private int hat = 8;
    private String last = "";

    public PadView(Context c, Listener l) {
        super(c);
        listener = l;
        vibrator = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        setBackgroundColor(0xFF10131A);
        setKeepScreenOn(true);
    }

    private float dpadX() { return getWidth() * .14f; }
    private float dpadY() { return getHeight() * .44f; }
    private float stickX(int i) { return getWidth() * (i == 0 ? .34f : .66f); }
    private float stickY() { return getHeight() * .73f; }
    private float stickR() { return getHeight() * .17f; }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int lifted = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                ? e.getPointerId(e.getActionIndex()) : -1;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int i = e.getActionIndex();
            for (int s = 0; s < 2; s++) {
                if (stickPointer[s] == -1 && Math.hypot(e.getX(i) - stickX(s), e.getY(i) - stickY()) < stickR() * 1.1f) {
                    stickPointer[s] = e.getPointerId(i);
                    break;
                }
            }
        }
        boolean[] now = new boolean[LABEL.length];
        int newHat = 8;
        Arrays.fill(stick, 0f);
        boolean[] held = new boolean[2];
        if (action != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                int id = e.getPointerId(i);
                if (id == lifted) continue;
                float x = e.getX(i), y = e.getY(i);
                int s = id == stickPointer[0] ? 0 : id == stickPointer[1] ? 1 : -1;
                if (s >= 0) {
                    held[s] = true;
                    float dx = (x - stickX(s)) / stickR(), dy = (y - stickY()) / stickR();
                    float len = (float) Math.hypot(dx, dy);
                    if (len > 1) { dx /= len; dy /= len; }
                    stick[s * 2] = dx;
                    stick[s * 2 + 1] = dy;
                    continue;
                }
                float dx = x - dpadX(), dy = y - dpadY(), d = (float) Math.hypot(dx, dy);
                if (d < getHeight() * .21f && d > getHeight() * .03f) {
                    // 0 = cima, sentido horário, 8 direções
                    newHat = ((int) Math.round(Math.atan2(dx, -dy) / (Math.PI / 4)) + 8) % 8;
                    continue;
                }
                for (int b = 0; b < LABEL.length; b++) {
                    float r = POS[b][2] * getHeight() * 1.1f;
                    if (Math.hypot(x - POS[b][0] * getWidth(), y - POS[b][1] * getHeight()) < r) now[b] = true;
                }
            }
        }
        for (int s = 0; s < 2; s++) if (!held[s]) stickPointer[s] = -1;

        boolean click = newHat != 8 && newHat != hat;
        for (int b = 0; b < LABEL.length; b++) if (now[b] && !down[b]) click = true;
        if (click && vibrator != null) vibrator.vibrate(18);
        System.arraycopy(now, 0, down, 0, now.length);
        hat = newHat;
        send();
        invalidate();
        return true;
    }

    private void send() {
        int buttons = 0;
        for (int b = 0; b < LABEL.length; b++) if (down[b] && BIT[b] >= 0) buttons |= 1 << BIT[b];
        byte[] axes = new byte[4];
        for (int i = 0; i < 4; i++) axes[i] = (byte) Math.round(128 + stick[i] * 127);
        boolean home = down[LABEL.length - 1];
        String state = buttons + ":" + hat + ":" + Arrays.toString(axes) + ":" + home;
        if (!state.equals(last)) {
            last = state;
            listener.onState(buttons, hat, axes, home);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth();
        paint.setTextAlign(Paint.Align.CENTER);
        for (int b = 0; b < LABEL.length; b++) {
            float x = POS[b][0] * w, y = POS[b][1] * h, r = POS[b][2] * h;
            paint.setColor(down[b] ? 0xFF4A5C8C : 0xFF272D3D);
            c.drawCircle(x, y, r, paint);
            paint.setColor(b < 4 ? COLOR[b] : Color.WHITE);
            paint.setTextSize(r * (b < 4 ? 1.2f : LABEL[b].length() > 3 ? .5f : .8f));
            c.drawText(LABEL[b], x, y + paint.getTextSize() * .35f, paint);
        }
        String[] arrows = {"▲", "▶", "▼", "◀"};
        int[][] dir = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
        for (int i = 0; i < 4; i++) {
            float x = dpadX() + dir[i][0] * h * .12f, y = dpadY() + dir[i][1] * h * .12f;
            boolean on = hat != 8 && (hat == i * 2 || hat == (i * 2 + 1) % 8 || hat == (i * 2 + 7) % 8);
            paint.setColor(on ? 0xFF4A5C8C : 0xFF272D3D);
            c.drawRoundRect(x - h * .06f, y - h * .06f, x + h * .06f, y + h * .06f, h * .02f, h * .02f, paint);
            paint.setColor(Color.WHITE);
            paint.setTextSize(h * .055f);
            c.drawText(arrows[i], x, y + h * .02f, paint);
        }
        for (int s = 0; s < 2; s++) {
            paint.setColor(0xFF1C2130);
            c.drawCircle(stickX(s), stickY(), stickR(), paint);
            paint.setColor(0xFF3A435C);
            c.drawCircle(stickX(s) + stick[s * 2] * stickR() * .6f, stickY() + stick[s * 2 + 1] * stickR() * .6f, stickR() * .55f, paint);
        }
    }
}
