package com.mafiizz.parcelai;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/** Sistema visual único: cores, tipografia, espaçamentos e componentes. */
final class Ui {
    static final int BG = 0xFF0A0F10, SURFACE = 0xFF121A1B, SURFACE2 = 0xFF1A2425, LINE = 0xFF263334,
            TEXT = 0xFFF2F6F5, MUTED = 0xFF93A5A3, PRIMARY = 0xFF10B981, ON_PRIMARY = 0xFF04231A,
            WARN = 0xFFFBBF24, DANGER = 0xFFF87171, OK = 0xFF34D399;
    // tipografia (sp) e raios (dp)
    static final int TITLE = 24, SECTION = 17, VALUE = 32, VALUE2 = 20, BODY = 15, CAPTION = 13;
    static final int RADIUS = 18, RADIUS_SMALL = 12;

    final Context c;
    Ui(Context c) { this.c = c; }

    int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    RippleDrawable ripple(GradientDrawable g, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, shape(Color.WHITE, radius, 0));
    }

    /** Redução leve de escala ao tocar. */
    static void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start();
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            return false;
        });
    }

    TextView text(CharSequence s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setFontFeatureSettings("tnum");
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Centavos menores, como em app de banco. */
    static CharSequence money(String formatted) {
        SpannableString s = new SpannableString(formatted);
        int comma = formatted.lastIndexOf(',');
        if (comma > 0 && comma + 3 <= formatted.length())
            s.setSpan(new RelativeSizeSpan(0.68f), comma, comma + 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    ImageView icon(int res, int color, int sizeDp) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return i;
    }

    /** Ícone dentro de um quadrado arredondado. */
    ImageView tile(int res, int color) {
        ImageView i = icon(res, color, 44);
        i.setPadding(dp(11), dp(11), dp(11), dp(11));
        i.setBackground(shape(alpha(color, 0x26), RADIUS_SMALL, 0));
        return i;
    }

    /** Monograma próprio de cada banco (sem logo oficial). */
    TextView monogram(String name, String fallback, int sizeDp) {
        String n = name.toLowerCase(Locale.ROOT), label;
        int bg, fg = Color.WHITE;
        if (n.contains("c6")) { label = "C6"; bg = 0xFF2B2B2E; fg = 0xFFE5C887; }
        else if (n.contains("neon")) { label = "N"; bg = 0xFF00D3E6; fg = 0xFF032B3A; }
        else if (n.contains("picpay")) { label = "P"; bg = 0xFF11C76F; fg = 0xFF032B18; }
        else if (n.contains("mercado")) { label = "MP"; bg = 0xFFFFE14D; fg = 0xFF11306B; }
        else if (n.contains("revolut")) { label = "R"; bg = 0xFF5B5BD6; }
        else {
            label = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
            try { bg = Color.parseColor(fallback); } catch (IllegalArgumentException e) { bg = 0xFF64748B; }
        }
        TextView t = text(label, Math.max(12, sizeDp / 3), fg, true);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sizeDp * 0.36f);
        t.setGravity(Gravity.CENTER);
        t.setBackground(shape(bg, sizeDp / 3, 0x22FFFFFF));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }

    TextView pill(String s, int color) {
        TextView t = text(s, 12, color, true);
        t.setPadding(dp(8), dp(3), dp(8), dp(3));
        t.setBackground(shape(alpha(color, 0x22), 20, 0));
        t.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        return t;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false); // evita bordas cortadas em cards lado a lado
        return l;
    }

    static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    /** Linha padrão: ícone, título e legenda, valor e seta. */
    LinearLayout item(View lead, String title, String caption, CharSequence value, boolean arrow) {
        LinearLayout r = row();
        r.setPadding(0, dp(10), 0, dp(10));
        r.setMinimumHeight(dp(56));
        if (lead != null) {
            r.addView(lead);
            ((LinearLayout.LayoutParams) lead.getLayoutParams()).rightMargin = dp(12);
        }
        LinearLayout mid = column();
        mid.addView(text(title, BODY, TEXT, true));
        if (caption != null && !caption.isEmpty()) mid.addView(text(caption, CAPTION, MUTED, false));
        r.addView(mid, weight());
        if (value != null) {
            TextView v = text(value, BODY, TEXT, true);
            v.setPadding(dp(8), 0, 0, 0);
            r.addView(v);
        }
        if (arrow) r.addView(icon(R.drawable.ic_arrow, MUTED, 18));
        return r;
    }

    /** Barra de progresso arredondada. */
    View progress(long part, long total, int color) {
        final float f = total <= 0 ? 0 : Math.max(0, Math.min(1f, (float) part / total));
        View v = new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas cv) {
                float h = getHeight(), w = getWidth();
                p.setColor(LINE);
                cv.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
                p.setColor(color);
                if (f > 0) cv.drawRoundRect(0, 0, Math.max(h, w * f), h, h / 2, h / 2, p);
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(8));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(6);
        v.setLayoutParams(lp);
        return v;
    }

    static int usageColor(long used, long limit) {
        long pct = limit <= 0 ? 0 : used * 100 / limit;
        return pct <= 50 ? OK : pct <= 80 ? WARN : DANGER;
    }

    /** Rosca com legenda; valores já positivos. */
    View donut(List<Long> values, List<Integer> colors) {
        View v = new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas cv) {
                long total = 0;
                for (long x : values) total += x;
                float size = Math.min(getWidth(), getHeight()), stroke = dp(18);
                RectF r = new RectF((getWidth() - size) / 2 + stroke / 2, stroke / 2, (getWidth() + size) / 2 - stroke / 2, size - stroke / 2);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(stroke);
                float start = -90;
                for (int i = 0; i < values.size(); i++) {
                    float sweep = 360f * values.get(i) / total;
                    p.setColor(colors.get(i));
                    cv.drawArc(r, start, Math.max(0.5f, sweep - 1.5f), false, p);
                    start += sweep;
                }
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(140)));
        return v;
    }

    /** Folha inferior usada em menus, listas e confirmações. */
    Dialog sheet(View content) {
        Dialog d = new Dialog(c, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(12), dp(20), dp(20));
        box.setBackground(shape(SURFACE2, 24, LINE));
        View grab = new View(c);
        grab.setBackground(shape(LINE, 4, 0));
        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(dp(40), dp(4));
        g.gravity = Gravity.CENTER_HORIZONTAL;
        g.bottomMargin = dp(12);
        box.addView(grab, g);
        box.addView(content);
        ScrollView s = new ScrollView(c);
        s.addView(box);
        d.setContentView(s);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setGravity(Gravity.BOTTOM);
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return d;
    }

    /** Puxar para atualizar. */
    static final class PullScroll extends ScrollView {
        Runnable onPull; // null = desligado nesta tela
        private float startY = -1;
        private final int threshold;
        private final ImageView spinner;

        PullScroll(Context c, ImageView spinner) {
            super(c);
            this.spinner = spinner;
            threshold = Math.round(110 * c.getResources().getDisplayMetrics().density);
            setOverScrollMode(OVER_SCROLL_NEVER);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (onPull != null) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) startY = getScrollY() == 0 ? e.getY() : -1;
                else if (startY >= 0 && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    float d = getScrollY() == 0 ? Math.max(0, e.getY() - startY) : 0;
                    spinner.setAlpha(Math.min(1f, d / threshold));
                    spinner.setRotation(d);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    boolean go = startY >= 0 && getScrollY() == 0 && e.getY() - startY > threshold
                            && e.getActionMasked() == MotionEvent.ACTION_UP;
                    spinner.animate().alpha(0).setDuration(200).start();
                    startY = -1;
                    if (go) {
                        MotionEvent cancel = MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        onPull.run();
                        return true;
                    }
                }
            }
            return super.dispatchTouchEvent(e);
        }
    }

    static void pulse(View v) {
        ValueAnimator a = ValueAnimator.ofFloat(1f, 0.45f);
        a.setDuration(700);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setRepeatMode(ValueAnimator.REVERSE);
        a.addUpdateListener(x -> v.setAlpha((float) x.getAnimatedValue()));
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View w) { a.start(); }
            public void onViewDetachedFromWindow(View w) { a.cancel(); }
        });
    }
}
