package com.mafiizz.painelvolume;

import android.app.NotificationManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** O painel de volume: compacto (1 barra grossa) ou expandido (4 barras). */
class PanelView extends LinearLayout {
    interface Host {
        void keepAlive();
        void dismiss();
        void relayout();
    }

    private static final int[] STREAMS = {
            AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM};
    private static final String[] SHORT = {"Mídia", "Toque", "Notif.", "Alarme"};
    private static final int[] ICONS = {R.drawable.ic_vol, R.drawable.ic_bell, R.drawable.ic_chat, R.drawable.ic_alarm};

    private final AudioManager am;
    private final Host host;
    private final int accent;
    private final int bg;
    private final int fg;
    private final int muted;
    private final int track;

    private boolean expanded;
    private int active;
    private final FatSlider[] sliders = new FatSlider[4];
    private final TextView[] pcts = new TextView[4];
    private final TextView[] labels = new TextView[4];
    private ImageView ringerIcon;
    private TextView ringerLabel;

    PanelView(Context c, AudioManager am, Host host, int accent) {
        super(c);
        this.am = am;
        this.host = host;
        this.accent = accent;
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = night ? 0xFF2A2A2E : 0xFFFFFFFF;
        fg = night ? 0xFFF0F0F2 : 0xFF1C1C1E;
        muted = night ? 0xFFA0A0A8 : 0xFF8A8A90;
        track = night ? 0xFF45454B : 0xFFE9E9EE;
        setOrientation(VERTICAL);
        setPadding(dp(12), dp(12), dp(12), dp(12));
        setClipChildren(false);
        setClipToPadding(false);
        build();
    }

    private int dp(float v) { return Util.dp(getContext(), v); }

    int getActiveStream() { return STREAMS[active]; }
    boolean isExpanded() { return expanded; }

    void setActiveStream(int stream) {
        int i = 0;
        for (int k = 0; k < STREAMS.length; k++) if (STREAMS[k] == stream) i = k;
        if (i != active && !expanded) {
            active = i;
            build();
            host.relayout();
        } else {
            active = i;
            refresh();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
            host.dismiss();
            return true;
        }
        return super.onTouchEvent(e);
    }

    private LinearLayout card(float radiusDp) {
        LinearLayout l = new LinearLayout(getContext());
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(radiusDp));
        l.setBackground(g);
        l.setElevation(dp(6));
        return l;
    }

    private ImageView iconView(int res, int color) {
        ImageView iv = new ImageView(getContext());
        iv.setImageResource(res);
        iv.setColorFilter(color);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    private FatSlider makeSlider(final int i) {
        FatSlider s = new FatSlider(getContext(), accent, track, fg, 0xFFFFFFFF);
        s.setListener(new FatSlider.Listener() {
            @Override public void onChange(float f) { setVol(i, f); }
            @Override public void onTouch() { host.keepAlive(); }
            @Override public void onRelease() { refresh(); }
        });
        sliders[i] = s;
        return s;
    }

    private void build() {
        Context c = getContext();
        removeAllViews();
        for (int i = 0; i < 4; i++) { sliders[i] = null; pcts[i] = null; labels[i] = null; }

        LinearLayout card = card(32);
        card.setOrientation(VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(14));

        if (expanded) {
            LinearLayout header = new LinearLayout(c);
            header.setOrientation(HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = tv("Volume", 16, fg, true);
            header.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            ImageView close = iconView(R.drawable.ic_close, muted);
            close.setPadding(dp(6), dp(6), dp(6), dp(6));
            close.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    expanded = false;
                    build();
                    host.relayout();
                    host.keepAlive();
                }
            });
            header.addView(close, new LayoutParams(dp(32), dp(32)));
            LayoutParams hl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            hl.leftMargin = dp(8);
            hl.bottomMargin = dp(8);
            card.addView(header, hl);

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            for (int i = 0; i < 4; i++) {
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(VERTICAL);
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                pcts[i] = tv("", 12, muted, false);
                LayoutParams pl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                pl.bottomMargin = dp(6);
                col.addView(pcts[i], pl);
                col.addView(makeSlider(i), new LayoutParams(dp(56), dp(200)));
                labels[i] = tv(SHORT[i], 11, muted, false);
                LayoutParams ll = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                ll.topMargin = dp(8);
                col.addView(labels[i], ll);
                row.addView(col, new LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));
            }
            card.addView(row);
        } else {
            ImageView more = iconView(R.drawable.ic_more, fg);
            more.setPadding(dp(8), dp(8), dp(8), dp(8));
            more.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    expanded = true;
                    build();
                    host.relayout();
                    host.keepAlive();
                }
            });
            card.addView(more, new LayoutParams(dp(44), dp(40)));
            pcts[active] = tv("", 12, muted, false);
            LayoutParams pl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            pl.bottomMargin = dp(6);
            card.addView(pcts[active], pl);
            card.addView(makeSlider(active), new LayoutParams(dp(56), dp(220)));
        }
        addView(card, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        // Botão do modo de toque (som / vibrar / silencioso)
        LinearLayout rc = card(28);
        rc.setOrientation(HORIZONTAL);
        rc.setGravity(expanded ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
        ringerIcon = iconView(R.drawable.ic_bell, fg);
        if (expanded) {
            rc.setPadding(dp(22), 0, dp(22), 0);
            rc.addView(ringerIcon, new LayoutParams(dp(24), dp(24)));
            LinearLayout tx = new LinearLayout(c);
            tx.setOrientation(VERTICAL);
            ringerLabel = tv("", 16, fg, true);
            tx.addView(ringerLabel);
            tx.addView(tv("Toque para alternar", 11, muted, false));
            LayoutParams tl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            tl.leftMargin = dp(16);
            rc.addView(tx, tl);
        } else {
            ringerLabel = null;
            rc.addView(ringerIcon, new LayoutParams(dp(24), dp(24)));
        }
        rc.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { cycleRinger(); }
        });
        LayoutParams rlp = expanded
                ? new LayoutParams(LayoutParams.MATCH_PARENT, dp(56))
                : new LayoutParams(dp(56), dp(56));
        rlp.topMargin = dp(10);
        if (!expanded) rlp.gravity = Gravity.CENTER_HORIZONTAL;
        addView(rc, rlp);

        refresh();
    }

    private int minVol(int stream) {
        return Build.VERSION.SDK_INT >= 28 ? am.getStreamMinVolume(stream) : 0;
    }

    private void setVol(int i, float f) {
        int stream = STREAMS[i];
        int min = minVol(stream);
        int max = am.getStreamMaxVolume(stream);
        int v = min + Math.round(f * (max - min));
        try {
            am.setStreamVolume(stream, v, 0);
        } catch (SecurityException ignored) {
            // Ex.: zerar o toque sem acesso a "Não perturbe"
        }
        active = i;
        refresh();
    }

    void refresh() {
        int mode = am.getRingerMode();
        for (int i = 0; i < 4; i++) {
            FatSlider s = sliders[i];
            if (s == null) continue;
            int stream = STREAMS[i];
            int min = minVol(stream);
            int max = am.getStreamMaxVolume(stream);
            int cur = am.getStreamVolume(stream);
            float frac = max == min ? 0f : (cur - min) / (float) (max - min);
            if (!s.isDragging()) s.setValue(frac, true);
            int res = ICONS[i];
            if (i == 0 && cur == 0) res = R.drawable.ic_vol_off;
            if (i == 1 && mode == AudioManager.RINGER_MODE_VIBRATE) res = R.drawable.ic_vibrate;
            if (i == 1 && mode == AudioManager.RINGER_MODE_SILENT) res = R.drawable.ic_vol_off;
            s.setIcon(res);
            if (pcts[i] != null) pcts[i].setText(Math.round(frac * 100) + "%");
            if (labels[i] != null) {
                boolean a = i == active;
                labels[i].setTextColor(a ? accent : muted);
                labels[i].setTypeface(a ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
        int res = R.drawable.ic_bell;
        String label = "Toque";
        if (mode == AudioManager.RINGER_MODE_VIBRATE) {
            res = R.drawable.ic_vibrate;
            label = "Vibrar";
        } else if (mode == AudioManager.RINGER_MODE_SILENT) {
            res = R.drawable.ic_vol_off;
            label = "Silencioso";
        }
        if (ringerIcon != null) ringerIcon.setImageResource(res);
        if (ringerLabel != null) ringerLabel.setText(label);
    }

    private void cycleRinger() {
        host.keepAlive();
        try {
            int m = am.getRingerMode();
            if (m == AudioManager.RINGER_MODE_NORMAL) {
                am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
            } else if (m == AudioManager.RINGER_MODE_VIBRATE) {
                NotificationManager nm = (NotificationManager)
                        getContext().getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                    am.setRingerMode(AudioManager.RINGER_MODE_SILENT);
                } else {
                    am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
                }
            } else {
                am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
            }
        } catch (SecurityException ignored) {
        }
        refresh();
    }
}
