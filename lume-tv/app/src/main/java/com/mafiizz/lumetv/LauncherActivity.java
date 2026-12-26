package com.mafiizz.lumetv;

import android.app.Activity;
import android.app.Dialog;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Rational;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class LauncherActivity extends Activity {
    private static final int ACCENT = 0xFF7C5CFF;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root, mirrorLayer, rightPanel;
    private LinearLayout home, qrBox, phoneBox, menu;
    private GridView tvGrid, phoneGrid;
    private ImageView qrImg;
    private TextView qrCaption, phoneTitle, status, hint;
    private MirrorView mirror;
    private final List<Link.Item> tvApps = new ArrayList<>();
    private boolean mirroring, menuOpen, inPip, viewOnly;
    private TextView menuTitle, audioLater, audioEarlier;
    private String shownQr = "";
    private long pressT, lastScroll;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); ui.postDelayed(this, 4000); }
    };

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Link.I.tvW = getResources().getDisplayMetrics().widthPixels;
        Link.I.tvH = getResources().getDisplayMetrics().heightPixels;
        Link.I.start();
        buildUi();
        Link.I.events = new Runnable() { @Override public void run() { ui.post(new Runnable() { @Override public void run() { refresh(); } }); } };
        Link.I.sink = new Link.Sink() { @Override public void onFrame(Bitmap b) { mirror.showFrame(b); } };
        loadTvApps();
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        loadTvApps();
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    // ---------------------------------------------------------------- UI

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private Drawable selector() {
        GradientDrawable g = rounded(0x557C5CFF, 12);
        g.setStroke(dp(3), 0xFFB9A6FF);
        return g;
    }

    private Drawable btnBg() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, rounded(ACCENT, 10));
        s.addState(new int[]{}, rounded(0xFF23232F, 10));
        return s;
    }

    private TextView label(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return v;
    }

    private GridView grid(int cols) {
        GridView g = new GridView(this);
        g.setNumColumns(cols);
        g.setSelector(selector());
        g.setDrawSelectorOnTop(false);
        g.setVerticalSpacing(dp(4));
        g.setHorizontalSpacing(dp(4));
        g.setFocusable(true);
        g.setClipToPadding(false);
        g.setPadding(dp(4), dp(4), dp(4), dp(4));
        g.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        return g;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B0B14);

        // ----- home
        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(36), dp(24), dp(36), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label("Lume TV", 26, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        status = label("", 14, 0xFF9A9AB0, false);
        header.addView(status);
        home.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setPadding(0, dp(14), 0, 0);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(label("Apps da TV", 16, 0xFFB9B9D0, true));
        tvGrid = grid(4);
        left.addView(tvGrid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        body.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3));

        rightPanel = new FrameLayout(this);
        rightPanel.setBackground(rounded(0xFF14141F, 16));
        rightPanel.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2);
        rlp.leftMargin = dp(20);
        body.addView(rightPanel, rlp);

        qrBox = new LinearLayout(this);
        qrBox.setOrientation(LinearLayout.VERTICAL);
        qrBox.setGravity(Gravity.CENTER_HORIZONTAL);
        qrBox.addView(label("Conectar o celular", 18, Color.WHITE, true));
        qrImg = new ImageView(this);
        qrImg.setBackgroundColor(Color.WHITE);
        qrImg.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(dp(210), dp(210));
        qlp.topMargin = dp(10);
        qrBox.addView(qrImg, qlp);
        TextView how = label("1. Abra o app Lume Link no celular\n2. Toque em \"Escanear QR da TV\"\n3. Aponte para este código", 13, 0xFFB9B9D0, false);
        how.setPadding(0, dp(10), 0, 0);
        qrBox.addView(how);
        qrCaption = label("", 11, 0xFF6C6C85, false);
        qrCaption.setPadding(0, dp(6), 0, 0);
        qrBox.addView(qrCaption);
        rightPanel.addView(qrBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        phoneBox = new LinearLayout(this);
        phoneBox.setOrientation(LinearLayout.VERTICAL);
        phoneTitle = label("Celular", 16, 0xFFB9B9D0, true);
        phoneBox.addView(phoneTitle);
        phoneGrid = grid(3);
        phoneBox.addView(phoneGrid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        rightPanel.addView(phoneBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        phoneBox.setVisibility(View.GONE);

        home.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(home, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        tvGrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { launchTv(tvApps.get(pos).pkg); }
        });
        phoneGrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Link.Item it = (Link.Item) p.getItemAtPosition(pos);
                boolean only = "__view__".equals(it.pkg);
                Link.I.sendLaunch(only ? "" : it.pkg);
                enterMirror(only);
            }
        });

        // ----- espelho
        mirrorLayer = new FrameLayout(this);
        mirror = new MirrorView(this);
        mirrorLayer.addView(mirror, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hint = label("Setas: mover cursor   OK: tocar (segure p/ toque longo)   Menu: opções   Voltar: voltar no celular", 13, 0xFFE0E0F0, false);
        hint.setBackground(rounded(0xAA000000, 8));
        hint.setPadding(dp(12), dp(6), dp(12), dp(6));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.bottomMargin = dp(16);
        mirrorLayer.addView(hint, hlp);

        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(rounded(0xEE0B0B14, 14));
        menu.setPadding(dp(12), dp(12), dp(12), dp(12));
        menuTitle = label("Controle do celular", 16, Color.WHITE, true);
        menu.addView(menuTitle);
        addMenuBtn("Voltar (celular)", new Runnable() { public void run() { Link.I.sendKey(Proto.KEY_BACK); closeMenu(); } });
        addMenuBtn("Início (celular)", new Runnable() { public void run() { Link.I.sendKey(Proto.KEY_HOME); closeMenu(); } });
        addMenuBtn("Apps recentes", new Runnable() { public void run() { Link.I.sendKey(Proto.KEY_RECENTS); closeMenu(); } });
        addMenuBtn("Notificações", new Runnable() { public void run() { Link.I.sendKey(Proto.KEY_NOTIF); closeMenu(); } });
        addMenuBtn("Rolar para cima", new Runnable() { public void run() { swipe(KeyEvent.KEYCODE_DPAD_UP); } });
        addMenuBtn("Rolar para baixo", new Runnable() { public void run() { swipe(KeyEvent.KEYCODE_DPAD_DOWN); } });
        AudioPlayer.I.delayMs = getSharedPreferences("lume", MODE_PRIVATE).getInt("adelay", 200);
        audioLater = addMenuBtn("", new Runnable() { public void run() { bumpDelay(50); } });
        audioEarlier = addMenuBtn("", new Runnable() { public void run() { bumpDelay(-50); } });
        syncText();
        addMenuBtn("Dividir com app da TV", new Runnable() { public void run() { showTvPicker(); } });
        addMenuBtn("Parar espelhamento", new Runnable() { public void run() { exitMirror(true); } });
        addMenuBtn("Fechar menu", new Runnable() { public void run() { closeMenu(); } });
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        mlp.rightMargin = dp(24);
        mirrorLayer.addView(menu, mlp);
        menu.setVisibility(View.GONE);

        root.addView(mirrorLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mirrorLayer.setVisibility(View.GONE);
        setContentView(root);
    }

    private TextView addMenuBtn(String t, final Runnable r) {
        TextView b = label(t, 15, Color.WHITE, false);
        b.setPadding(dp(14), dp(9), dp(14), dp(9));
        b.setBackground(btnBg());
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        menu.addView(b, lp);
        return b;
    }

    private void syncText() { audioLater.setText("Áudio atrasar +50 ms  (" + AudioPlayer.I.delayMs + ")"); audioEarlier.setText("Áudio adiantar −50 ms"); }

    private void bumpDelay(int d) {
        int v = Math.max(0, Math.min(2000, AudioPlayer.I.delayMs + d));
        AudioPlayer.I.delayMs = v;
        getSharedPreferences("lume", MODE_PRIVATE).edit().putInt("adelay", v).apply();
        syncText();
    }

    private class ItemAdapter extends BaseAdapter {
        final List<Link.Item> l;
        ItemAdapter(List<Link.Item> l) { this.l = l; }
        @Override public int getCount() { return l.size(); }
        @Override public Object getItem(int i) { return l.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View cv, ViewGroup p) {
            LinearLayout v;
            ImageView iv;
            TextView tv;
            if (cv == null) {
                v = new LinearLayout(LauncherActivity.this);
                v.setOrientation(LinearLayout.VERTICAL);
                v.setGravity(Gravity.CENTER);
                v.setPadding(dp(6), dp(8), dp(6), dp(8));
                v.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
                iv = new ImageView(LauncherActivity.this);
                iv.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(52)));
                tv = label("", 12, 0xFFEDEDF5, false);
                tv.setSingleLine();
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                v.addView(iv);
                v.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                v.setTag(new View[]{iv, tv});
            } else {
                v = (LinearLayout) cv;
                View[] t = (View[]) v.getTag();
                iv = (ImageView) t[0];
                tv = (TextView) t[1];
            }
            Link.Item it = l.get(i);
            if (it.bmp != null) iv.setImageBitmap(it.bmp); else iv.setImageDrawable(it.icon);
            tv.setText(it.label);
            return v;
        }
    }

    // ---------------------------------------------------------------- apps da TV

    private void loadTvApps() {
        PackageManager pm = getPackageManager();
        Map<String, Link.Item> map = new LinkedHashMap<>();
        String[] cats = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};
        for (String cat : cats) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pk = ri.activityInfo.packageName;
                if (pk.equals(getPackageName()) || map.containsKey(pk)) continue;
                Link.Item it = new Link.Item();
                it.label = String.valueOf(ri.loadLabel(pm));
                it.pkg = pk;
                it.icon = ri.loadIcon(pm);
                map.put(pk, it);
            }
        }
        tvApps.clear();
        tvApps.addAll(map.values());
        tvGrid.setAdapter(new ItemAdapter(tvApps));
    }

    private Intent launchIntent(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i;
    }

    private void launchTv(String pkg) {
        Intent i = launchIntent(pkg);
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        }
    }

    // ---------------------------------------------------------------- estado

    private void refresh() {
        boolean c = Link.I.connected;
        qrBox.setVisibility(c ? View.GONE : View.VISIBLE);
        phoneBox.setVisibility(c ? View.VISIBLE : View.GONE);
        if (!c) {
            String q = Link.I.qrText();
            if (q == null) {
                qrCaption.setText("Sem rede: conecte a TV ao Wi-Fi");
                if (!shownQr.isEmpty()) { qrImg.setImageDrawable(null); shownQr = ""; }
            } else {
                if (!q.equals(shownQr)) { qrImg.setImageBitmap(makeQr(q)); shownQr = q; }
                qrCaption.setText("TV: " + Link.ip() + ":" + Link.I.port);
            }
            status.setText("Aguardando celular…");
            if (mirroring) exitMirror(false);
        } else {
            status.setText("Conectado: " + Link.I.phoneName);
            phoneTitle.setText("Celular: " + Link.I.phoneName);
            List<Link.Item> l = new ArrayList<>();
            Link.Item full = new Link.Item();
            full.label = "Tela inteira (com controle)";
            full.pkg = "";
            full.bmp = screenIcon();
            Link.Item only = new Link.Item();
            only.label = "Só espelhar";
            only.pkg = "__view__";
            only.bmp = screenIcon();
            l.add(only);
            l.add(full);
            l.addAll(Link.I.phoneApps);
            phoneGrid.setAdapter(new ItemAdapter(l));
        }
    }

    private Bitmap screenIcon() {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(ACCENT);
        c.drawRoundRect(new android.graphics.RectF(26, 8, 70, 88), 10, 10, p);
        p.setColor(0xFF0B0B14);
        c.drawRoundRect(new android.graphics.RectF(31, 16, 65, 74), 4, 4, p);
        return b;
    }

    private Bitmap makeQr(String text) {
        try {
            Map<EncodeHintType, Object> h = new EnumMap<>(EncodeHintType.class);
            h.put(EncodeHintType.MARGIN, 1);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512, h);
            int w = m.getWidth(), hh = m.getHeight();
            int[] px = new int[w * hh];
            for (int y = 0; y < hh; y++)
                for (int x = 0; x < w; x++) px[y * w + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
            return Bitmap.createBitmap(px, w, hh, Bitmap.Config.ARGB_8888);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- espelho

    private void enterMirror(boolean only) {
        viewOnly = only;
        mirror.setCursorVisible(!only);
        hint.setText(only
                ? "Só espelhando a tela do celular.   Voltar: parar   Menu/OK: opções"
                : "Setas: mover cursor   OK: tocar (segure p/ toque longo)   Menu: opções   Voltar: voltar no celular");
        menuTitle.setText(only ? "Espelhamento" : "Controle do celular");
        for (int i = 1; i <= 6; i++) menu.getChildAt(i).setVisibility(only ? View.GONE : View.VISIBLE);
        mirroring = true;
        menuOpen = false;
        menu.setVisibility(View.GONE);
        home.setVisibility(View.GONE);
        mirrorLayer.setVisibility(View.VISIBLE);
        hint.setVisibility(View.VISIBLE);
        mirror.requestFocus();
        ui.postDelayed(new Runnable() { @Override public void run() { hint.setVisibility(View.GONE); } }, 9000);
    }

    private void exitMirror(boolean tell) {
        if (tell) Link.I.sendStop();
        AudioPlayer.I.reset();
        mirroring = false;
        viewOnly = false;
        mirror.setCursorVisible(true);
        menuOpen = false;
        mirror.clearFrame();
        mirrorLayer.setVisibility(View.GONE);
        home.setVisibility(View.VISIBLE);
        tvGrid.requestFocus();
    }

    private void openMenu() {
        menuOpen = true;
        menu.setVisibility(View.VISIBLE);
        for (int i = 1; i < menu.getChildCount(); i++) {
            View c = menu.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE) { c.requestFocus(); break; }
        }
    }

    private void closeMenu() {
        menuOpen = false;
        menu.setVisibility(View.GONE);
        mirror.requestFocus();
    }

    private void swipe(int dir) {
        long now = SystemClock.uptimeMillis();
        if (now - lastScroll < 280) return;
        lastScroll = now;
        float x = mirror.cx();
        switch (dir) {
            case KeyEvent.KEYCODE_DPAD_UP: Link.I.sendTouch(Proto.TOUCH_SWIPE, x, .30f, x, .75f, 260); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: Link.I.sendTouch(Proto.TOUCH_SWIPE, x, .75f, x, .30f, 260); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: Link.I.sendTouch(Proto.TOUCH_SWIPE, .25f, mirror.cy(), .75f, mirror.cy(), 260); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: Link.I.sendTouch(Proto.TOUCH_SWIPE, .75f, mirror.cy(), .25f, mirror.cy(), 260); break;
            default: break;
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (!mirroring || inPip) return super.dispatchKeyEvent(e);
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (menuOpen) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_MENU) {
                if (!down) closeMenu();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (viewOnly) {
            switch (k) {
                case KeyEvent.KEYCODE_BACK:
                    if (!down) exitMirror(true);
                    return true;
                case KeyEvent.KEYCODE_MENU:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    if (!down) openMenu();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                if (down) {
                    int px = 14 + Math.min(e.getRepeatCount(), 30) * 3;
                    int dx = k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
                    int dy = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
                    int edge = mirror.move(dx, dy, px);
                    if (edge != 0) swipe(k);
                }
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A: {
                if (down) {
                    if (e.getRepeatCount() == 0) pressT = SystemClock.uptimeMillis();
                } else {
                    long d = SystemClock.uptimeMillis() - pressT;
                    int dur = (int) Math.max(50, Math.min(1500, d));
                    Link.I.sendTouch(Proto.TOUCH_TAP, mirror.cx(), mirror.cy(), mirror.cx(), mirror.cy(), dur);
                }
                return true;
            }
            case KeyEvent.KEYCODE_BACK:
                if (!down) Link.I.sendKey(Proto.KEY_BACK);
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (!down) openMenu();
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down) swipe(KeyEvent.KEYCODE_DPAD_DOWN);
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (down) swipe(KeyEvent.KEYCODE_DPAD_UP);
                return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (down) swipe(KeyEvent.KEYCODE_DPAD_RIGHT);
                return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (down) swipe(KeyEvent.KEYCODE_DPAD_LEFT);
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    @Override public void onBackPressed() {
        // launcher: Voltar não sai da tela inicial
    }

    // ---------------------------------------------------------------- tela dividida

    private void showTvPicker() {
        closeMenu();
        final Dialog d = new Dialog(this, android.R.style.Theme_Material_Dialog);
        d.setTitle("Abrir app da TV ao lado");
        GridView g = grid(4);
        g.setAdapter(new ItemAdapter(tvApps));
        g.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                d.dismiss();
                splitWith(tvApps.get(pos).pkg);
            }
        });
        d.setContentView(g, new ViewGroup.LayoutParams(dp(620), dp(360)));
        d.show();
    }

    /**
     * Tenta lado a lado (multi-janela) e, como o Fire OS quase nunca tem tela dividida de verdade,
     * deixa o espelho do celular numa janela flutuante (PiP) e abre o app da TV em tela cheia.
     */
    private void splitWith(final String pkg) {
        boolean pip = false;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
                int w = mirror.frameW(), h = mirror.frameH();
                if (w > 0 && h > 0) {
                    float r = Math.max(0.42f, Math.min(2.39f, (float) w / h));
                    b.setAspectRatio(new Rational((int) (r * 1000), 1000));
                }
                pip = enterPictureInPictureMode(b.build());
            } catch (Throwable t) {
                pip = false;
            }
        }
        if (!pip) Toast.makeText(this, "Esta TV não aceita janela flutuante; abrindo o app em tela cheia.", Toast.LENGTH_LONG).show();
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                Intent i = launchIntent(pkg);
                if (i == null) return;
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT);
                startActivity(i);
            }
        }, pip ? 600 : 0);
    }

    @Override public void onPictureInPictureModeChanged(boolean in, Configuration cfg) {
        super.onPictureInPictureModeChanged(in, cfg);
        inPip = in;
        mirror.setCursorVisible(!in && !viewOnly);
        if (in) {
            menu.setVisibility(View.GONE);
            hint.setVisibility(View.GONE);
            menuOpen = false;
        } else if (mirroring) {
            mirror.requestFocus();
        }
    }
}
