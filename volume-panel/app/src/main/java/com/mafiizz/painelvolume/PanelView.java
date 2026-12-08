package com.mafiizz.painelvolume;

import android.app.NotificationManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** O painel de volume: modo compacto (1 barra) e expandido (4 barras). */
class PanelView extends LinearLayout {
    interface Host {
        void keepAlive();
        void dismiss();
    }

    private static final int[] STREAMS = {
            AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM};
    private static final String[] NAMES = {"Mídia", "Toque", "Notificação", "Alarme"};
    private static final int[] ICONS = {R.drawable.ic_vol, R.drawable.ic_bell, R.drawable.ic_chat, R.drawable.ic_alarm};

    private final AudioManager am;
    private final Host host;
    private final int accent;
    private final int bg;
    private final int fg;
    private final int track;

    private boolean expanded;
    private int active;
    private final VSlider[] sliders = new VSlider[4];
    private final ImageView[] icons = new ImageView[4];
    private TextView title;
    private ImageView ringerIcon;
    private TextView ringerLabel;

    PanelView(Context c, AudioManager am, Host host, int accent) {
        super(c);
        this.am = am;
        this.host = host;
        this.accent = accent;
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = night ? 0xFF2C2C30 : 0xFFFFFFFF;
        fg = night ? 0xFFEDEDED : 0xFF222222;
        track = night ? 0xFF4A4A50 : 0xFFE8E8E8;
        setOrientation(VERTICAL);
        build();
    }

    int getActiveStream() { return STREAMS[active]; }
    boolean isExpanded() { return expanded; }

    void setActiveStream(int stream) {
        int i = 0;
        for (int k = 0; k < STREAMS.length; k++) if (STREAMS[k] == stream) i = k;
        if (i != active && !expanded) {
            active = i;
            build();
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
        g.setCornerRadius(Util.dp(getContext(), radiusDp));
        l.setBackground(g);
        return l;
    }

    private ImageView icon(int res, int sizeDp) {
        ImageView iv = new ImageView(getContext());
        iv.setImageResource(res);
        iv.setColorFilter(fg);
        iv.setLayoutParams(new LayoutParams(Util.dp(getContext(), sizeDp), Util.dp(getContext(), sizeDp)));
        return iv;
    }

    private VSlider makeSlider(final int i) {
        VSlider s = new VSlider(getContext(), accent, track);
        s.setListener(new VSlider.Listener() {
            @Override public void onChange(float f) { setVol(i, f); }
            @Override public void onTouch() { host.keepAlive(); }
        });
        sliders[i] = s;
        return s;
    }

    private void build() {
        Context c = getContext();
        removeAllViews();
        for (int i = 0; i < 4; i++) { sliders[i] = null; icons[i] = null; }
        title = null;

        LinearLayout card = card(28);
        card.setOrientation(VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Util.dp(c, 10), Util.dp(c, 14), Util.dp(c, 10), Util.dp(c, 12));

        if (expanded) {
            title = new TextView(c);
            title.setTextColor(fg);
            title.setTextSize(13);
            LayoutParams tl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            tl.gravity = Gravity.START;
            tl.leftMargin = Util.dp(c, 6);
            tl.bottomMargin = Util.dp(c, 8);
            card.addView(title, tl);

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            for (int i = 0; i < 4; i++) {
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(VERTICAL);
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                col.addView(makeSlider(i), new LayoutParams(Util.dp(c, 52), Util.dp(c, 180)));
                ImageView iv = icon(ICONS[i], 24);
                LayoutParams il = new LayoutParams(Util.dp(c, 24), Util.dp(c, 24));
                il.topMargin = Util.dp(c, 12);
                icons[i] = iv;
                col.addView(iv, il);
                row.addView(col, new LayoutParams(Util.dp(c, 56), LayoutParams.WRAP_CONTENT));
            }
            card.addView(row);
        } else {
            TextView dots = new TextView(c);
            dots.setText("•••");
            dots.setTextColor(fg);
            dots.setTextSize(14);
            dots.setGravity(Gravity.CENTER);
            dots.setPadding(Util.dp(c, 8), 0, Util.dp(c, 8), Util.dp(c, 8));
            dots.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    expanded = true;
                    build();
                    host.keepAlive();
                }
            });
            card.addView(dots, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            card.addView(makeSlider(active), new LayoutParams(Util.dp(c, 52), Util.dp(c, 180)));
            ImageView iv = icon(ICONS[active], 24);
            LayoutParams il = new LayoutParams(Util.dp(c, 24), Util.dp(c, 24));
            il.topMargin = Util.dp(c, 12);
            icons[active] = iv;
            card.addView(iv, il);
        }
        addView(card, new LayoutParams(expanded ? LayoutParams.WRAP_CONTENT : Util.dp(c, 72),
                LayoutParams.WRAP_CONTENT));

        // Cartão do modo de toque (som / vibrar / silencioso)
        LinearLayout rc = card(26);
        rc.setOrientation(HORIZONTAL);
        rc.setGravity(expanded ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
        rc.setPadding(Util.dp(c, 16), 0, Util.dp(c, 16), 0);
        ringerIcon = icon(R.drawable.ic_bell, 24);
        rc.addView(ringerIcon, new LayoutParams(Util.dp(c, 24), Util.dp(c, 24)));
        if (expanded) {
            ringerLabel = new TextView(c);
            ringerLabel.setTextColor(fg);
            ringerLabel.setTextSize(18);
            LayoutParams ll = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            ll.leftMargin = Util.dp(c, 16);
            rc.addView(ringerLabel, ll);
        } else {
            ringerLabel = null;
        }
        rc.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { cycleRinger(); }
        });
        LayoutParams rlp = new LayoutParams(expanded ? LayoutParams.MATCH_PARENT : Util.dp(c, 72), Util.dp(c, 52));
        rlp.topMargin = Util.dp(c, 8);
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
        for (int i = 0; i < 4; i++) {
            if (sliders[i] == null) continue;
            int stream = STREAMS[i];
            int min = minVol(stream);
            int max = am.getStreamMaxVolume(stream);
            int cur = am.getStreamVolume(stream);
            sliders[i].setValue(max == min ? 0f : (cur - min) / (float) (max - min));
            if (icons[i] != null) {
                int res = ICONS[i];
                if (i == 0 && cur == 0) res = R.drawable.ic_vol_off;
                icons[i].setImageResource(res);
            }
        }
        if (title != null) title.setText(NAMES[active]);
        int mode = am.getRingerMode();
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
