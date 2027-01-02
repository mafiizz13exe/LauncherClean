package com.mafiizz.parcelai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

public class MainActivity extends Activity {
    private static final int BG = Ui.BG, CARD = Ui.SURFACE2, ACCENT = Ui.PRIMARY, MUTED = Ui.MUTED, WARN = Ui.WARN, BAD = Ui.DANGER;
    private static final int REQ_SCAN = 1, REQ_EXPORT = 2, REQ_IMPORT = 3, REQ_UNLOCK = 4;
    private static final String[][] APPS = {
            {"mercado", "com.mercadopago.wallet"}, {"neon", "br.com.neon"}, {"revolut", "com.revolut.revolut"}, {"c6", "com.c6bank.app"},
            {"nubank", "com.nu.production"}, {"inter", "br.com.intermedium"}, {"itau", "com.itau"}, {"itaú", "com.itau"},
            {"bradesco", "com.bradesco"}, {"santander", "com.santander.app"}, {"caixa", "br.com.gabba.Caixa"},
            {"banco do brasil", "br.com.bb.android"}, {"picpay", "com.picpay"}, {"pagbank", "br.com.uol.ps.myaccount"}};

    private JSONObject data, pluggy;
    private boolean syncing;
    private int generation; // muda quando dados ou credenciais são apagados/trocados
    private final List<Runnable> stack = new ArrayList<>();
    private LinearLayout page, nav;
    private Ui.PullScroll scroll;
    private int currentTab;
    private long shownTotal = Long.MIN_VALUE;
    private final LinearLayout[] tabViews = new LinearLayout[4];
    private View lockView;
    private boolean unlocked, prompting;
    private long leftAt;
    private String draftDest = "", draftValue = "", draftName = "", draftCity = "", draftDesc = "", draftCode = "";
    private int draftType;
    private String pendingId; // pagamento aberto no banco, aguardando você voltar
    private boolean wentToBank;
    private String filterMonth = "Todos", filterBank = "Todos";

    // ---------- ciclo de vida e trava ----------

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        try {
            data = Store.load(this);
            pluggy = Store.loadPluggy(this);
            if (Store.migrate(data) | Store.migrateBills(data)) Store.save(this, data);
            if (!new java.io.File(getFilesDir(), "dados.bin").exists()) Store.save(this, data);
        } catch (Exception e) {
            // Não sobrescreve o arquivo: melhor parar do que perder dados.
            TextView t = text("Não foi possível abrir seus dados. Nada foi apagado.\n\n" + e.getMessage(), 18, Color.WHITE);
            t.setBackgroundColor(BG);
            setContentView(t);
            return;
        }
        LinearLayout root = column();
        ImageView spinner = ui.icon(R.drawable.ic_sync, Ui.PRIMARY, 32);
        spinner.setAlpha(0f);
        scroll = new Ui.PullScroll(this, spinner);
        scroll.setFillViewport(true);
        page = column();
        page.setPadding(dp(18), dp(14), dp(18), dp(32));
        scroll.addView(page);
        FrameLayout body = new FrameLayout(this);
        body.addView(scroll);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        sp.topMargin = dp(8);
        body.addView(spinner, sp);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        nav = ui.row();
        nav.setBackgroundColor(Ui.SURFACE);
        nav.setPadding(dp(8), dp(6), dp(8), dp(6));
        String[] tabs = {"Início", "Bancos", "Histórico", "Ajustes"};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_bank, R.drawable.ic_history, R.drawable.ic_settings};
        for (int i = 0; i < tabs.length; i++) {
            final int n = i;
            LinearLayout t = column();
            t.setGravity(Gravity.CENTER);
            t.setMinimumHeight(dp(56));
            t.setContentDescription("aba " + tabs[i]);
            t.addView(ui.icon(icons[i], Ui.MUTED, 22));
            TextView label = ui.text(tabs[i], 12, Ui.MUTED, true);
            label.setGravity(Gravity.CENTER);
            t.addView(label);
            t.setOnClickListener(v -> { haptic(); tabTo(n); });
            Ui.pressable(t);
            tabViews[i] = t;
            nav.addView(t, Ui.weight());
        }
        root.addView(nav);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Ui.BG);
        frame.addView(root);
        LinearLayout lock = column();
        lock.setBackgroundColor(Ui.BG);
        lock.setGravity(Gravity.CENTER);
        lock.setPadding(dp(32), 0, dp(32), 0);
        lock.setClickable(true);
        lock.addView(ui.icon(R.drawable.ic_lock, Ui.PRIMARY, 48));
        TextView name = ui.text("Parcelaí Pessoal", Ui.TITLE, Ui.TEXT, true);
        name.setPadding(0, dp(12), 0, dp(20));
        lock.addView(name);
        lock.addView(button("Desbloquear", ACCENT, R.drawable.ic_finger, this::unlock));
        lockView = lock;
        frame.addView(lock);
        if (b == null) splash(frame);
        setContentView(frame);
        if (data.optJSONObject("cfg").optBoolean("hideOpen")) put(data.optJSONObject("cfg"), "hide", true);
        tabTo(0);
        Reminder.schedule(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
    }

    /** Abertura curta por cima da tela; não atrasa o carregamento. */
    private void splash(FrameLayout frame) {
        if (!anim()) return;
        LinearLayout l = column();
        l.setBackgroundColor(Ui.BG);
        l.setGravity(Gravity.CENTER);
        l.addView(ui.icon(R.drawable.ic_p, Color.WHITE, 140));
        // o vetor usa duas cores próprias
        ((ImageView) l.getChildAt(0)).setImageTintList(null);
        TextView t = ui.text("Parcelaí", 28, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        l.addView(t);
        frame.addView(l);
        l.animate().alpha(0f).setStartDelay(550).setDuration(300).withEndAction(() -> frame.removeView(l)).start();
    }

    private void tabTo(int n) {
        currentTab = n;
        for (int i = 0; i < tabViews.length; i++) {
            boolean on = i == n;
            tabViews[i].setBackground(on ? ui.shape(Ui.alpha(Ui.PRIMARY, 0x22), Ui.RADIUS_SMALL, 0) : null);
            tabViews[i].setSelected(on);
            ((ImageView) tabViews[i].getChildAt(0)).setImageTintList(android.content.res.ColorStateList.valueOf(on ? Ui.PRIMARY : Ui.MUTED));
            ((TextView) tabViews[i].getChildAt(1)).setTextColor(on ? Ui.PRIMARY : Ui.MUTED);
        }
        Runnable[] pages = {this::home, this::banks, this::history, this::settings};
        stack.clear();
        go(pages[n]);
    }

    @Override protected void onResume() {
        super.onResume();
        if (data == null) return;
        if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000) unlocked = false;
        boolean need = data.optJSONObject("cfg").optBoolean("lock", true)
                && getSystemService(KeyguardManager.class).isDeviceSecure() && !unlocked;
        lockView.setVisibility(need ? View.VISIBLE : View.GONE);
        if (need) unlock();
        else { autoSync(); askPaid(); }
    }

    @Override protected void onStop() {
        super.onStop();
        if (pendingId != null) wentToBank = true;
        if (unlocked || leftAt == 0) leftAt = SystemClock.elapsedRealtime();
    }

    private void opened() {
        unlocked = true;
        prompting = false;
        leftAt = 0;
        lockView.setVisibility(View.GONE);
        autoSync();
        askPaid();
    }

    @SuppressWarnings("deprecation")
    private void unlock() {
        if (prompting) return;
        prompting = true;
        if (Build.VERSION.SDK_INT < 29) {
            Intent i = getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent("Parcelaí Pessoal", "Confirme que é você");
            startActivityForResult(i, REQ_UNLOCK);
            return;
        }
        BiometricPrompt.Builder pb = new BiometricPrompt.Builder(this).setTitle("Parcelaí Pessoal");
        if (Build.VERSION.SDK_INT >= 30)
            pb.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        else pb.setDeviceCredentialAllowed(true);
        pb.build().authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { opened(); }
            @Override public void onAuthenticationError(int code, CharSequence msg) { prompting = false; }
        });
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() {
        if (lockView != null && lockView.getVisibility() == View.VISIBLE) { moveTaskToBack(true); return; }
        if (stack.size() > 1) back(); else if (currentTab != 0) tabTo(0); else super.onBackPressed();
    }

    // ---------- componentes ----------

    private Ui ui;
    private final Map<View, TextView> errors = new HashMap<>();

    private int dp(int v) { return ui.dp(v); }
    private LinearLayout column() { return ui.column(); }
    private boolean anim() { return data.optJSONObject("cfg").optBoolean("anim", true); }
    private boolean hidden() { return data.optJSONObject("cfg").optBoolean("hide"); }

    private void haptic() {
        if (data.optJSONObject("cfg").optBoolean("haptic", true))
            getWindow().getDecorView().performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = ui.text(s, sp, color, false);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private Button button(String s, int color, Runnable r) { return button(s, color, 0, r); }

    /** ACCENT = principal; 0xFF7F1D1D = perigo; qualquer outra = secundário. */
    private Button button(String s, int color, int icon, Runnable r) {
        boolean primary = color == ACCENT, danger = color == 0xFF7F1D1D;
        int fg = primary ? Ui.ON_PRIMARY : danger ? Ui.DANGER : Ui.TEXT;
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        b.setTextColor(fg);
        b.setBackground(ui.ripple(ui.shape(primary ? Ui.PRIMARY : danger ? Ui.alpha(Ui.DANGER, 0x1A) : Ui.SURFACE2,
                Ui.RADIUS_SMALL, primary ? 0 : danger ? Ui.alpha(Ui.DANGER, 0x55) : Ui.LINE), Ui.RADIUS_SMALL));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(50));
        b.setMinimumHeight(dp(50));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        if (icon != 0) {
            android.graphics.drawable.Drawable d = getDrawable(icon).mutate();
            d.setTint(fg);
            d.setBounds(0, 0, dp(18), dp(18));
            // ícone junto do texto, os dois centralizados
            android.text.SpannableString label = new android.text.SpannableString("\u00A0\u00A0\u00A0" + s);
            int align = Build.VERSION.SDK_INT >= 29 ? android.text.style.ImageSpan.ALIGN_CENTER : android.text.style.ImageSpan.ALIGN_BASELINE;
            label.setSpan(new android.text.style.ImageSpan(d, align), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setText(label);
        }
        Ui.pressable(b);
        b.setOnClickListener(v -> guard(r));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private static final class FieldError extends IllegalArgumentException {
        final transient View view;
        FieldError(View v, String m) { super(m); view = v; }
    }

    private void guard(Runnable r) {
        for (TextView t : errors.values()) t.setVisibility(View.GONE);
        try { r.run(); }
        catch (FieldError e) {
            TextView t = errors.get(e.view);
            if (t == null) { toast(e.getMessage()); return; }
            t.setText(e.getMessage());
            t.setVisibility(View.VISIBLE);
            e.view.requestFocus();
            e.view.requestRectangleOnScreen(new android.graphics.Rect(0, 0, e.view.getWidth(), e.view.getHeight() * 2));
        }
        catch (IllegalArgumentException | java.time.format.DateTimeParseException e) { toast(e.getMessage()); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void title(String s) {
        LinearLayout r = ui.row();
        if (stack.size() > 1) {
            ImageView back = ui.icon(R.drawable.ic_arrow, Ui.TEXT, 40);
            back.setRotation(180);
            back.setPadding(dp(10), dp(10), dp(10), dp(10));
            back.setContentDescription("Voltar");
            back.setOnClickListener(v -> back());
            r.addView(back);
        }
        r.addView(ui.text(s, Ui.TITLE, Ui.TEXT, true), Ui.weight());
        r.setPadding(0, 0, 0, dp(6));
        page.addView(r);
    }

    private void section(String s) {
        TextView t = ui.text(s, Ui.SECTION, Ui.TEXT, true);
        t.setPadding(0, dp(22), 0, dp(4));
        page.addView(t);
    }

    private void line(String s, int color) { page.addView(text(s, Ui.BODY, color)); }
    private void add(String s, Runnable r) { page.addView(button(s, ACCENT, r)); }

    private LinearLayout card(ViewGroup parent, int fill, int stroke) {
        LinearLayout l = column();
        l.setBackground(ui.shape(fill, Ui.RADIUS, stroke));
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        l.setElevation(dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        parent.addView(l, lp);
        return l;
    }

    private LinearLayout box(String cor) {
        return card(page, Ui.SURFACE, cor == null ? Ui.LINE : Ui.alpha(Color.parseColor(cor), 0x66));
    }

    private void clickable(View v, Runnable r) {
        GradientDrawable g = v.getBackground() instanceof GradientDrawable ? (GradientDrawable) v.getBackground() : ui.shape(0, Ui.RADIUS_SMALL, 0);
        v.setBackground(ui.ripple(g, Ui.RADIUS));
        Ui.pressable(v);
        v.setOnClickListener(x -> guard(r));
    }

    /** Aviso com ícone; toque opcional. */
    private void banner(int icon, String s, int color, Runnable onTap) {
        LinearLayout l = card(page, Ui.alpha(color, 0x18), Ui.alpha(color, 0x55));
        LinearLayout r = ui.row();
        r.addView(ui.icon(icon, color, 22));
        TextView t = ui.text(s, Ui.BODY, Ui.TEXT, false);
        t.setPadding(dp(12), 0, 0, 0);
        r.addView(t, Ui.weight());
        if (onTap != null) { r.addView(ui.icon(R.drawable.ic_arrow, color, 18)); clickable(l, onTap); }
        l.addView(r);
    }

    private void empty(int icon, String s) {
        LinearLayout l = card(page, Ui.SURFACE, Ui.LINE);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(dp(20), dp(28), dp(20), dp(28));
        l.addView(ui.icon(icon, Ui.MUTED, 44));
        TextView t = text(s, Ui.BODY, Ui.MUTED);
        t.setGravity(Gravity.CENTER);
        l.addView(t);
    }

    private void errorSlot(View v) {
        TextView e = ui.text("", Ui.CAPTION, Ui.DANGER, false);
        e.setVisibility(View.GONE);
        errors.put(v, e);
        page.addView(e);
    }

    private void label(String s) {
        TextView t = ui.text(s, Ui.CAPTION, Ui.MUTED, true);
        t.setPadding(dp(2), dp(14), 0, dp(6));
        page.addView(t);
    }

    private EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setContentDescription(hint);
        e.setTextSize(16);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(0xFF5E7270);
        e.setSingleLine(true);
        e.setMinHeight(dp(52));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setBackground(ui.shape(Ui.SURFACE, Ui.RADIUS_SMALL, Ui.LINE));
        e.setOnFocusChangeListener((v, focus) ->
                e.setBackground(ui.shape(Ui.SURFACE, Ui.RADIUS_SMALL, focus ? Ui.PRIMARY : Ui.LINE)));
        return e;
    }

    private EditText field(String name, String value, boolean numeric) {
        label(name);
        EditText e = input(name);
        e.setText(value);
        e.setInputType(numeric ? InputType.TYPE_CLASS_PHONE : InputType.TYPE_CLASS_TEXT);
        page.addView(e);
        errorSlot(e);
        return e;
    }

    /** Máscara de dinheiro: os dígitos entram pelos centavos. Vazio continua vazio. */
    private static void mask(EditText e) {
        e.setInputType(InputType.TYPE_CLASS_PHONE);
        e.addTextChangedListener(new android.text.TextWatcher() {
            boolean busy;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) {
                if (busy) return;
                String raw = s.toString(), digits = raw.replaceAll("\\D", "").replaceFirst("^0+", "");
                if (digits.length() > 12) digits = digits.substring(0, 12);
                String out = "";
                if (!raw.replaceAll("\\D", "").isEmpty()) {
                    long v = digits.isEmpty() ? 0 : Long.parseLong(digits);
                    String whole = String.format(new Locale("pt", "BR"), "%,d", v / 100);
                    out = (raw.startsWith("-") ? "-" : "") + whole + "," + String.format(Locale.ROOT, "%02d", v % 100);
                } else if (raw.startsWith("-")) out = "-";
                busy = true;
                s.replace(0, s.length(), out);
                busy = false;
            }
        });
    }

    private EditText moneyField(String name, String value) {
        EditText e = field(name, "", true);
        mask(e);
        e.setText(value);
        return e;
    }

    /** Seletor em folha inferior, com a mesma leitura do antigo Spinner. */
    private final class Picker {
        final List<String> options;
        private int index;
        final TextView view;
        java.util.function.IntConsumer onChange;

        Picker(String name, List<String> options, int start) {
            this.options = options;
            index = options.isEmpty() ? -1 : Math.max(0, start);
            label(name);
            view = ui.text("", 16, Ui.TEXT, false);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setMinHeight(dp(52));
            view.setPadding(dp(14), dp(12), dp(14), dp(12));
            view.setBackground(ui.shape(Ui.SURFACE, Ui.RADIUS_SMALL, Ui.LINE));
            view.setContentDescription(name);
            android.graphics.drawable.Drawable d = getDrawable(R.drawable.ic_arrow).mutate();
            d.setTint(Ui.MUTED);
            view.setCompoundDrawablesWithIntrinsicBounds(null, null, d, null);
            clickable(view, () -> {
                List<Runnable> actions = new ArrayList<>();
                for (int i = 0; i < options.size(); i++) {
                    final int n = i;
                    actions.add(() -> {
                        index = n;
                        view.setText(options.get(n));
                        if (onChange != null) onChange.accept(n);
                    });
                }
                menu(name, options, null, actions);
            });
            view.setText(index < 0 ? "—" : options.get(index));
            page.addView(view);
            errorSlot(view);
        }

        int getSelectedItemPosition() { return index; }
        String getSelectedItem() { return options.get(index); }
    }

    private Picker select(String name, List<String> options, int index) { return new Picker(name, options, index); }

    private Switch check(String name, boolean v) {
        Switch c = new Switch(this);
        c.setText(name);
        c.setTextSize(Ui.BODY);
        c.setTextColor(Ui.TEXT);
        c.setChecked(v);
        c.setMinHeight(dp(52));
        int[][] states = {{android.R.attr.state_checked}, {}};
        c.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{Ui.PRIMARY, Ui.MUTED}));
        c.setTrackTintList(new android.content.res.ColorStateList(states, new int[]{Ui.alpha(Ui.PRIMARY, 0x88), Ui.LINE}));
        page.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private void menu(String title, List<String> labels, int[] icons, List<Runnable> actions) {
        LinearLayout l = column();
        l.addView(ui.text(title, Ui.SECTION, Ui.TEXT, true));
        android.app.Dialog d = ui.sheet(l);
        for (int i = 0; i < labels.size(); i++) {
            final int n = i;
            boolean danger = labels.get(i).startsWith("Excluir");
            LinearLayout r = ui.row();
            r.setMinimumHeight(dp(52));
            if (icons != null) r.addView(ui.icon(icons[i], danger ? Ui.DANGER : Ui.MUTED, 22));
            TextView t = ui.text(labels.get(i), 16, danger ? Ui.DANGER : Ui.TEXT, false);
            t.setPadding(icons == null ? 0 : dp(14), dp(12), 0, dp(12));
            r.addView(t, Ui.weight());
            clickable(r, () -> { d.dismiss(); actions.get(n).run(); });
            l.addView(r);
        }
        d.show();
    }

    /** Confirmação em folha; o botão destrutivo fica separado, embaixo de "Cancelar". */
    private void ask(String title, View extra, String[] labels, Runnable[] actions, boolean danger) {
        LinearLayout l = column();
        TextView t = ui.text(title, Ui.SECTION, Ui.TEXT, true);
        t.setPadding(0, 0, 0, dp(8));
        l.addView(t);
        if (extra != null) l.addView(extra);
        android.app.Dialog d = ui.sheet(l);
        Button[] made = new Button[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int n = i;
            made[i] = button(labels[i], i == 0 ? (danger ? 0xFF7F1D1D : ACCENT) : CARD, () -> {
                d.dismiss();
                if (actions[n] != null) { haptic(); actions[n].run(); }
            });
        }
        if (danger && made.length == 2) {
            l.addView(made[1]);
            ((LinearLayout.LayoutParams) made[0].getLayoutParams()).topMargin = dp(28);
            l.addView(made[0]);
        } else for (Button b : made) l.addView(b);
        d.show();
    }

    private void confirm(String msg, Runnable yes) {
        boolean danger = msg.startsWith("Remover") || msg.startsWith("Apagar") || msg.startsWith("Excluir");
        ask(msg, null, new String[]{"Sim", "Não"}, new Runnable[]{yes, null}, danger);
    }

    private void go(Runnable r) { stack.add(r); render(); scroll.scrollTo(0, 0); enter(1); }
    private void back() {
        if (stack.size() > 1) stack.remove(stack.size() - 1);
        render();
        scroll.scrollTo(0, 0);
        enter(-1);
    }

    private void enter(int direction) {
        page.animate().cancel();
        page.setAlpha(1f);
        page.setTranslationX(0);
        if (!anim()) return;
        page.setAlpha(0f);
        page.setTranslationX(direction * dp(36));
        page.animate().alpha(1f).translationX(0).setDuration(220).start();
    }

    private void render() {
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        scroll.onPull = null;
        errors.clear();
        page.removeAllViews();
        stack.get(stack.size() - 1).run();
    }
    private void save() { Store.save(this, data); }
    private void saveBack() { save(); back(); }

    // ---------- dados ----------

    private List<JSONObject> list(String name) {
        JSONArray a = data.optJSONArray(name);
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(a.optJSONObject(i));
        return l;
    }

    private JSONObject find(String name, String id) {
        for (JSONObject o : list(name)) if (o.optString("id").equals(id)) return o;
        return null;
    }

    private void remove(String name, String key, String value) {
        JSONArray a = data.optJSONArray(name);
        for (int i = a.length() - 1; i >= 0; i--) if (a.optJSONObject(i).optString(key).equals(value)) a.remove(i);
    }

    private static void put(JSONObject o, String k, Object v) {
        try { if (v == null) o.remove(k); else o.put(k, v); }
        catch (JSONException e) { throw new IllegalArgumentException("Dado inválido"); }
    }

    private String bankName(String id) { JSONObject b = find("banks", id); return b == null ? "?" : b.optString("nome"); }
    private String brl(long v) { return cash(v, "BRL"); }
    private String cash(long v, String currency) { return hidden() ? "••••" : Core.money(v, currency); }
    private static boolean credit(JSONObject c) { return c.optString("tipo").equals("Crédito"); }
    private static long avail(JSONObject c) { return Math.max(0, c.optLong("limite") - c.optLong("usado")); }
    private String balance(JSONObject b) { return b.has("saldo") ? cash(b.optLong("saldo"), b.optString("moeda", "BRL")) : "saldo não informado"; }
    private static String input(JSONObject o, String k) { return o.has(k) ? Core.plain(o.optLong(k)) : ""; }
    private static String s(EditText e) { return e.getText().toString().trim(); }
    private static Long cents(EditText e) {
        Long v = Core.parseMoney(s(e));
        if (v != null && v < 0) throw new IllegalArgumentException("Use um valor positivo");
        return v;
    }
    private static long zero(Long v) { return v == null ? 0 : v; }
    private static int day(EditText e) {
        if (s(e).isEmpty()) return 0;
        int d = s(e).matches("\\d{1,2}") ? Integer.parseInt(s(e)) : 0;
        if (d < 1 || d > 31) throw new IllegalArgumentException("Dia deve ser de 1 a 31");
        return d;
    }
    private static String packageFor(String bank) {
        String n = bank.toLowerCase(Locale.ROOT);
        for (String[] a : APPS) if (n.contains(a[0])) return a[1];
        return null;
    }

    // ---------- início ----------

    private void pullToSync() {
        scroll.onPull = () -> {
            haptic();
            if (configured()) sync();
            else toast("Open Finance não configurado (Ajustes).");
        };
    }

    private void newPix() {
        draftDest = draftValue = draftName = draftCity = draftDesc = "";
        draftType = 0;
        go(this::pix);
    }

    private void home() {
        pullToSync();
        long accounts = 0, boxes = 0, bills = 0, limit = 0, nextValue = 0;
        LocalDate nextDue = null;
        int missing = 0;
        List<String> foreign = new ArrayList<>();
        for (JSONObject b : list("banks")) {
            if (!b.has("saldo")) continue;
            if (b.optString("moeda", "BRL").equals("BRL")) accounts += b.optLong("saldo");
            else foreign.add(b.optString("nome") + ": " + balance(b));
        }
        for (JSONObject o : list("boxes")) boxes += o.optLong("valor");
        for (JSONObject c : list("cards")) {
            if (!credit(c)) continue;
            limit += avail(c);
            Fatura.State f = Fatura.of(c, LocalDate.now());
            if (!f.known()) { missing++; continue; }
            bills += f.value;
            if (f.value > 0 && f.due != null && !f.due.isBefore(LocalDate.now()) && (nextDue == null || f.due.isBefore(nextDue))) {
                nextDue = f.due;
                nextValue = f.value;
            }
        }

        LinearLayout head = ui.row();
        ImageView logo = ui.icon(R.drawable.ic_p, Color.WHITE, 48);
        logo.setImageTintList(null);
        logo.setBackground(ui.shape(0xFF0B3B33, Ui.RADIUS_SMALL, 0));
        logo.setContentDescription("Parcelaí");
        head.addView(logo);
        LinearLayout hello = column();
        hello.setPadding(dp(12), 0, 0, 0);
        int hour = java.time.LocalTime.now().getHour();
        hello.addView(ui.text(hour < 12 ? "Bom dia" : hour < 18 ? "Boa tarde" : "Boa noite", 20, Ui.TEXT, true));
        hello.addView(ui.text(LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", new Locale("pt", "BR"))),
                Ui.CAPTION, Ui.MUTED, false));
        head.addView(hello, Ui.weight());
        ImageView eye = ui.icon(hidden() ? R.drawable.ic_eye_off : R.drawable.ic_eye, Ui.TEXT, 48);
        eye.setPadding(dp(12), dp(12), dp(12), dp(12));
        eye.setContentDescription("Mostrar ou ocultar valores");
        eye.setOnClickListener(v -> { haptic(); put(data.optJSONObject("cfg"), "hide", !hidden()); save(); render(); });
        head.addView(eye);
        page.addView(head);

        LinearLayout hero = card(page, Ui.SURFACE, 0);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF0E5A48, 0xFF0F2A2C});
        g.setCornerRadius(dp(22));
        g.setStroke(dp(1), 0x3334D399);
        hero.setBackground(g);
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));
        hero.addView(ui.text("Patrimônio", Ui.CAPTION, 0xCCFFFFFF, true));
        TextView total = ui.text("", Ui.VALUE, Color.WHITE, true);
        hero.addView(total);
        countTo(total, accounts + boxes);
        LinearLayout split = ui.row();
        split.setPadding(0, dp(12), 0, 0);
        stat(split, "Total em contas", brl(accounts));
        stat(split, "Total em cofrinhos", brl(boxes));
        hero.addView(split);
        long spent = monthSpent(), received = monthReceived();
        if (spent > 0 || received > 0) {
            TextView m = ui.text("Este mês: gasto " + brl(spent) + (received > 0 ? " · recebido " + brl(received) : ""), Ui.CAPTION, 0xCCFFFFFF, false);
            m.setPadding(0, dp(10), 0, 0);
            hero.addView(m);
        }
        for (String f : foreign) hero.addView(ui.text(f, Ui.CAPTION, 0xCCFFFFFF, false));

        LinearLayout r1 = ui.row(), r2 = ui.row();
        mini(r1, R.drawable.ic_card, "Faturas do mês", brl(bills)
                + (missing > 0 ? "\n+ " + missing + (missing == 1 ? " cartão sem valor" : " cartões sem valor") : ""));
        mini(r1, R.drawable.ic_check, "Limite disponível", brl(limit));
        mini(r2, R.drawable.ic_calendar, "Próximo vencimento", nextDue == null ? "Nenhum"
                : nextDue.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")) + " · " + brl(nextValue));
        mini(r2, R.drawable.ic_bank, missing > 0 ? "Saldo livre (incompleto)" : "Saldo livre estimado", brl(accounts - bills));
        page.addView(r1);
        page.addView(r2);

        alerts();

        section("Ações rápidas");
        LinearLayout a = ui.row(), b2 = ui.row();
        quick(a, R.drawable.ic_pix, "Novo Pix", this::newPix);
        quick(a, R.drawable.ic_qr, "Ler QR Code", () -> { newPix(); startScan(); });
        quick(a, R.drawable.ic_sync, syncing ? "Sincronizando" : "Sincronizar", () -> {
            if (configured()) { haptic(); sync(); }
            else go(this::openFinance);
        });
        quick(b2, R.drawable.ic_nfc, "Aproximação", () -> go(this::tap));
        quick(b2, R.drawable.ic_plus, "Adicionar banco", () -> tabTo(1));
        quick(b2, R.drawable.ic_backup, "Backup", () -> tabTo(3));
        page.addView(a);
        page.addView(b2);

        section("Seus bancos");
        LinearLayout banks = card(page, Ui.SURFACE, Ui.LINE);
        int i = 0;
        for (JSONObject b : list("banks")) {
            if (i++ > 0) divider(banks);
            String caption = (b.optBoolean("auto") ? "Automático" : "Manual")
                    + (b.has("quando") ? " · " + when(b.optLong("quando")) : "");
            LinearLayout row = ui.item(ui.monogram(b.optString("nome"), b.optString("cor"), 44), b.optString("nome"), caption,
                    Ui.money(b.has("saldo") ? balance(b) : "—"), true);
            clickable(row, () -> go(() -> bankDetail(b)));
            banks.addView(row);
            if (syncing && b.optBoolean("auto")) Ui.pulse(row);
        }
        if (i == 0) banks.addView(ui.text("Nenhum banco cadastrado.", Ui.BODY, Ui.MUTED, false));

        section("Distribuição");
        chart();
    }

    private void stat(LinearLayout parent, String name, String value) {
        LinearLayout l = column();
        l.addView(ui.text(name, 12, 0xB3FFFFFF, false));
        l.addView(ui.text(Ui.money(value), Ui.BODY + 2, Color.WHITE, true));
        parent.addView(l, Ui.weight());
    }

    private void mini(LinearLayout row, int icon, String name, String value) {
        LinearLayout l = column();
        l.setBackground(ui.shape(Ui.SURFACE, Ui.RADIUS, Ui.LINE));
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        l.addView(ui.icon(icon, Ui.PRIMARY, 20));
        TextView n = ui.text(name, 12, Ui.MUTED, false);
        n.setPadding(0, dp(8), 0, 0);
        l.addView(n);
        l.addView(ui.text(Ui.money(value), Ui.BODY, Ui.TEXT, true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(row.getChildCount() == 0 ? 0 : dp(5), dp(10), row.getChildCount() == 0 ? dp(5) : 0, 0);
        row.setGravity(Gravity.TOP); // centralizar somaria a margem e cortaria a borda
        row.addView(l, lp);
    }

    private void quick(LinearLayout row, int icon, String name, Runnable r) {
        LinearLayout l = column();
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(dp(4), dp(10), dp(4), dp(8));
        ImageView i = ui.tile(icon, Ui.PRIMARY);
        l.addView(i);
        if (syncing && icon == R.drawable.ic_sync && anim()) {
            android.view.animation.RotateAnimation spin = new android.view.animation.RotateAnimation(0, 360, 1, 0.5f, 1, 0.5f);
            spin.setDuration(900);
            spin.setRepeatCount(android.view.animation.Animation.INFINITE);
            spin.setInterpolator(new android.view.animation.LinearInterpolator());
            i.startAnimation(spin);
        }
        TextView t = ui.text(name, 12, Ui.TEXT, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(6), 0, 0);
        l.addView(t);
        clickable(l, r);
        row.addView(l, Ui.weight());
    }

    private void divider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        parent.addView(v, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
    }

    private void countTo(TextView t, long value) {
        long from = shownTotal;
        shownTotal = value;
        t.setText(Ui.money(brl(value)));
        if (hidden() || !anim() || from == Long.MIN_VALUE || from == value) return;
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1);
        a.setDuration(600);
        a.addUpdateListener(x -> t.setText(Ui.money(brl(from + Math.round((value - from) * (double) (float) x.getAnimatedValue())))));
        a.start();
    }

    private void alerts() {
        long min = data.optJSONObject("cfg").optLong("min");
        for (JSONObject b : list("banks"))
            if (!b.optString("erro").isEmpty())
                banner(R.drawable.ic_sync, b.optString("nome") + ": " + b.optString("erro"), Ui.DANGER, () -> go(() -> bankDetail(b)));
        for (JSONObject b : list("banks"))
            if (b.has("saldo") && b.optString("moeda", "BRL").equals("BRL") && b.optLong("saldo") < min)
                banner(R.drawable.ic_alert, "Saldo baixo em " + b.optString("nome") + ": " + balance(b), Ui.WARN, () -> go(() -> bankDetail(b)));
        for (JSONObject c : list("cards")) {
            if (!credit(c)) continue;
            String name = c.optString("nome");
            JSONObject b = find("banks", c.optString("bank"));
            Runnable open = b == null ? null : () -> go(() -> bankDetail(b));
            if (c.optLong("limite") > 0 && c.optLong("usado") * 100 > c.optLong("limite") * 80)
                banner(R.drawable.ic_card, name + ": mais de 80% do limite usado", Ui.WARN, open);
            Fatura.State f = Fatura.of(c, LocalDate.now());
            if (f.value <= 0 || f.due == null) continue;
            long days = ChronoUnit.DAYS.between(LocalDate.now(), f.due);
            String what = (f.source == Fatura.Source.OPEN ? "Fatura aberta (estimada) " : "Fatura ") + name;
            if (days < 0) banner(R.drawable.ic_alert, "Fatura vencida: " + name + " (" + brl(f.value) + ")", Ui.DANGER, open);
            else if (days <= 7) banner(R.drawable.ic_calendar, what + (days == 0 ? " vence hoje" : " vence em " + days + " dia(s)")
                    + ": " + brl(f.value), Ui.WARN, open);
        }
    }

    private static String thisMonth() { return YearMonth.now().format(java.time.format.DateTimeFormatter.ofPattern("MM/yyyy")); }

    private long monthSpent() {
        long sum = 0;
        for (JSONObject h : list("history")) if (h.optBoolean("aplicado") && month(h).equals(thisMonth())) sum += h.optLong("total");
        return sum;
    }

    /** Entradas em conta no extrato automático deste mês. */
    private long monthReceived() {
        long sum = 0;
        JSONObject tx = data.optJSONObject("tx");
        String prefix = YearMonth.now().toString();
        for (JSONObject b : list("banks")) {
            JSONArray a = tx == null ? null : tx.optJSONArray(b.optString("id"));
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject t = a.optJSONObject(i);
                if (t.optBoolean("entrada") && !t.optBoolean("cartao") && t.optString("moeda", "BRL").equals("BRL")
                        && t.optString("data").startsWith(prefix)) sum += t.optLong("valor");
            }
        }
        return sum;
    }

    private static int bankColor(JSONObject b, int index) {
        String n = b.optString("nome").toLowerCase(Locale.ROOT);
        if (n.contains("c6")) return 0xFFE5C887;
        if (n.contains("neon")) return 0xFF00D3E6;
        if (n.contains("picpay")) return 0xFF11C76F;
        if (n.contains("mercado")) return 0xFFFFE14D;
        if (n.contains("revolut")) return 0xFF7C7CF0;
        int[] extra = {0xFFF97316, 0xFFEC4899, 0xFF38BDF8, 0xFFA3E635};
        return extra[index % extra.length];
    }

    private void chart() {
        List<Long> values = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        List<String> names = new ArrayList<>();
        int i = 0;
        for (JSONObject b : list("banks")) {
            if (b.optString("moeda", "BRL").equals("BRL") && b.optLong("saldo") > 0) {
                values.add(b.optLong("saldo"));
                colors.add(bankColor(b, i));
                names.add(b.optString("nome"));
            }
            i++;
        }
        if (values.size() < 2) {
            empty(R.drawable.ic_info, "O gráfico aparece quando houver saldo em pelo menos dois bancos.");
            return;
        }
        long total = 0;
        for (long v : values) total += v;
        LinearLayout l = card(page, Ui.SURFACE, Ui.LINE);
        l.addView(ui.donut(values, colors));
        for (int k = 0; k < values.size(); k++) {
            TextView t = ui.text("●  " + names.get(k) + " · " + (hidden() ? "••" : values.get(k) * 100 / total + "%"), Ui.CAPTION, colors.get(k), false);
            t.setPadding(0, dp(4), 0, 0);
            l.addView(t);
        }
    }

    private void age(LinearLayout l, JSONObject b) {
        if (!b.has("quando")) return;
        long days = (System.currentTimeMillis() - b.optLong("quando")) / 86_400_000L;
        l.addView(text("Atualizado " + when(b.optLong("quando")) + (days >= 3 ? " (há " + days + " dias)" : ""), Ui.CAPTION, days >= 3 ? WARN : MUTED));
    }

    private void quickBalance(JSONObject b) {
        EditText e = input("Saldo");
        mask(e);
        e.setText(input(b, "saldo"));
        ask("Saldo de " + b.optString("nome"), e, new String[]{"Salvar", "Cancelar"}, new Runnable[]{() -> guard(() -> {
            Long v = Core.parseMoney(s(e));
            put(b, "saldo", v);
            put(b, "quando", v == null ? null : System.currentTimeMillis());
            save();
            render();
        }), null}, false);
    }

    // ---------- bancos, cartões e cofrinhos ----------

    private void chip(LinearLayout row, int icon, String name, String description, Runnable r) {
        Button b = button(name, CARD, icon, r);
        b.setContentDescription(description);
        b.setTextSize(14);
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        LinearLayout.LayoutParams lp = Ui.weight();
        lp.setMargins(row.getChildCount() == 0 ? 0 : dp(8), dp(8), 0, 0);
        row.setGravity(Gravity.TOP);
        row.addView(b, lp);
    }

    private void more(LinearLayout row, String description, Runnable r) {
        ImageView m = ui.icon(R.drawable.ic_more, Ui.MUTED, 48);
        m.setPadding(dp(12), dp(12), dp(12), dp(12));
        m.setContentDescription(description);
        m.setOnClickListener(v -> guard(r));
        row.addView(m);
    }

    private void banks() {
        pullToSync();
        title("Bancos e cartões");
        LinearLayout add = ui.row();
        chip(add, R.drawable.ic_plus, "Banco", "Adicionar banco", () -> go(() -> bankForm(null)));
        chip(add, R.drawable.ic_plus, "Cartão", "Adicionar cartão", () -> go(() -> cardForm(null)));
        chip(add, R.drawable.ic_plus, "Cofrinho", "Adicionar cofrinho", () -> go(() -> boxForm(null)));
        page.addView(add);
        if (list("banks").isEmpty()) empty(R.drawable.ic_bank, "Nenhum banco cadastrado.");
        for (JSONObject b : list("banks")) {
            LinearLayout l = box(null);
            bankHeader(l, b);
            for (JSONObject c : list("cards")) if (c.optString("bank").equals(b.optString("id"))) { divider(l); cardBlock(l, b, c); }
            for (JSONObject o : list("boxes")) if (o.optString("bank").equals(b.optString("id"))) { divider(l); boxBlock(l, o); }
            clickable(l, () -> go(() -> bankDetail(b)));
            if (syncing && b.optBoolean("auto")) Ui.pulse(l);
        }
    }

    private void bankHeader(LinearLayout l, JSONObject b) {
        LinearLayout top = ui.row();
        top.addView(ui.monogram(b.optString("nome"), b.optString("cor"), 48));
        LinearLayout names = column();
        names.setPadding(dp(12), 0, 0, 0);
        names.addView(ui.text(b.optString("nome"), Ui.SECTION, Ui.TEXT, true));
        names.addView(ui.text(b.optString("tipo"), Ui.CAPTION, Ui.MUTED, false));
        top.addView(names, Ui.weight());
        more(top, "Ações de " + b.optString("nome"), () -> menu(b.optString("nome"),
                Arrays.asList("Ver extrato", "Atualizar saldo", "Editar", "Excluir"),
                new int[]{R.drawable.ic_history, R.drawable.ic_sync, R.drawable.ic_edit, R.drawable.ic_trash},
                Arrays.asList(() -> go(() -> bankDetail(b)), () -> quickBalance(b), () -> go(() -> bankForm(b)), () -> removeBank(b))));
        l.addView(top);
        TextView v = ui.text(b.has("saldo") ? Ui.money(balance(b)) : "Saldo não informado", b.has("saldo") ? 28 : Ui.BODY,
                b.has("saldo") ? Ui.TEXT : Ui.MUTED, true);
        v.setPadding(0, dp(10), 0, 0);
        l.addView(v);
        age(l, b);
        badge(l, b);
    }

    private void removeBank(JSONObject b) {
        confirm("Excluir o banco " + b.optString("nome") + ", seus cartões e cofrinhos?", () -> {
            remove("cards", "bank", b.optString("id"));
            remove("boxes", "bank", b.optString("id"));
            remove("banks", "id", b.optString("id"));
            save();
            tabTo(1);
        });
    }

    private void cardBlock(LinearLayout l, JSONObject b, JSONObject c) {
        LinearLayout top = ui.row();
        top.setPadding(0, dp(8), 0, 0);
        top.addView(ui.icon(R.drawable.ic_card, Ui.MUTED, 22));
        LinearLayout names = column();
        names.setPadding(dp(10), 0, 0, 0);
        names.addView(ui.text(c.optString("nome") + (c.optString("final").isEmpty() ? "" : " •••• " + c.optString("final")), Ui.BODY, Ui.TEXT, true));
        String flags = c.optString("tipo") + (c.optString("bandeira").isEmpty() ? "" : " · " + c.optString("bandeira"))
                + (c.optBoolean("wallet") ? " · na carteira" : "") + (c.optBoolean("padrao") ? " · padrão" : "");
        names.addView(ui.text(flags, Ui.CAPTION, Ui.MUTED, false));
        top.addView(names, Ui.weight());
        List<String> labels = new ArrayList<>(Collections.singletonList("Editar"));
        List<Runnable> actions = new ArrayList<>();
        actions.add(() -> go(() -> cardForm(c)));
        List<Integer> icons = new ArrayList<>(Collections.singletonList(R.drawable.ic_edit));
        if (credit(c) && !c.optString("diag").isEmpty()) {
            labels.add("Diagnóstico da fatura");
            actions.add(() -> ask("Diagnóstico: " + c.optString("nome"), ui.text(c.optString("diag"), Ui.BODY, Ui.TEXT, false),
                    new String[]{"Copiar", "Fechar"}, new Runnable[]{() -> copy(c.optString("diag")), null}, false));
            icons.add(R.drawable.ic_info);
        }
        Fatura.State state = Fatura.of(c, LocalDate.now());
        if (credit(c) && state.value > 0 && state.source != Fatura.Source.OPEN) {
            labels.add("Marcar fatura como paga");
            actions.add(() -> payBill(c));
            icons.add(R.drawable.ic_check);
        }
        labels.add("Excluir");
        actions.add(() -> confirm("Excluir o cartão " + c.optString("nome") + "?", () -> {
            remove("cards", "id", c.optString("id"));
            save();
            render();
        }));
        icons.add(R.drawable.ic_trash);
        more(top, "Ações do cartão " + c.optString("nome"), () ->
                menu(c.optString("nome"), labels, icons.stream().mapToInt(Integer::intValue).toArray(), actions));
        l.addView(top);
        if (!credit(c)) return;
        long used = c.optLong("usado"), limit = c.optLong("limite");
        int color = Ui.usageColor(used, limit);
        l.addView(ui.progress(used, limit, color));
        LinearLayout r = ui.row();
        r.addView(ui.text("Disponível " + brl(avail(c)) + " de " + brl(limit), Ui.CAPTION, Ui.MUTED, false), Ui.weight());
        r.addView(ui.text(limit > 0 ? used * 100 / limit + "% usado" : "sem limite", Ui.CAPTION, color, true));
        l.addView(r);
        billBlock(l, c, state);
        if (b.optBoolean("auto")) l.addView(ui.text(manualFields(c), 12, Ui.MUTED, false));
    }

    private void billBlock(LinearLayout l, JSONObject c, Fatura.State f) {
        if (!f.known()) {
            l.addView(ui.text("Fatura não informada pela conexão", Ui.BODY, Ui.WARN, true));
            l.addView(button("Informar fatura", CARD, R.drawable.ic_edit, () -> go(() -> cardForm(c))));
            return;
        }
        String name = f.source == Fatura.Source.CLOSED ? "Fatura fechada" : f.source == Fatura.Source.OPEN ? "Fatura aberta (estimada)" : "Fatura";
        l.addView(ui.text(name + " " + brl(f.value), Ui.BODY, Ui.TEXT, true));
        String dates = f.due != null ? (f.source == Fatura.Source.OPEN ? "Vencimento previsto " : "Vence ") + f.due.format(Core.BR)
                : c.optInt("venc") > 0 ? "Vence dia " + c.optInt("venc") : "";
        if (f.source == Fatura.Source.OPEN && c.optInt("fecha") > 0) dates += (dates.isEmpty() ? "" : " · ") + "fecha dia " + c.optInt("fecha");
        if (f.minimum != null && f.value > 0) dates += (dates.isEmpty() ? "" : " · ") + "mínimo " + brl(f.minimum);
        if (!dates.isEmpty()) l.addView(ui.text(dates, Ui.CAPTION, Ui.MUTED, false));
        if (f.source == Fatura.Source.ZERO) return;
        TextView p = ui.pill(f.source == Fatura.Source.CLOSED ? "Automático (Pluggy)"
                : f.source == Fatura.Source.OPEN ? "Estimativa pelas transações" : "Manual",
                f.source == Fatura.Source.CLOSED ? Ui.OK : f.source == Fatura.Source.OPEN ? Ui.WARN : Ui.MUTED);
        l.addView(p);
        ((LinearLayout.LayoutParams) p.getLayoutParams()).topMargin = dp(4);
    }

    private void payBill(JSONObject c) {
        Fatura.State f = Fatura.of(c, LocalDate.now());
        confirm("Fatura de " + brl(f.value) + " já foi paga? O limite será liberado.", () -> {
            put(c, "usado", Math.max(0, c.optLong("usado") - f.value));
            if (f.source == Fatura.Source.CLOSED) {
                put(c, "paga", f.due == null ? null : f.due.toString());
                put(c, "autoFatura", 0L);
            } else {
                put(c, "fatura", 0L);
                put(c, "data", null);
                put(c, "zeroInformado", true);
            }
            save();
            render();
        });
    }

    private void boxBlock(LinearLayout l, JSONObject o) {
        LinearLayout top = ui.row();
        top.setPadding(0, dp(8), 0, 0);
        top.addView(ui.icon(R.drawable.ic_piggy, Ui.PRIMARY, 22));
        LinearLayout names = column();
        names.setPadding(dp(10), 0, 0, 0);
        names.addView(ui.text(o.optString("nome"), Ui.BODY, Ui.TEXT, true));
        names.addView(ui.text((o.optBoolean("fgc") ? "Com FGC" : "Sem FGC") + (o.has("cdi") ? " · " + o.optInt("cdi") + "% do CDI" : ""),
                Ui.CAPTION, Ui.MUTED, false));
        top.addView(names, Ui.weight());
        more(top, "Ações do cofrinho " + o.optString("nome"), () -> menu(o.optString("nome"), Arrays.asList("Editar", "Excluir"),
                new int[]{R.drawable.ic_edit, R.drawable.ic_trash},
                Arrays.asList(() -> go(() -> boxForm(o)), () -> confirm("Excluir este cofrinho?", () -> {
                    remove("boxes", "id", o.optString("id"));
                    save();
                    render();
                }))));
        l.addView(top);
        l.addView(ui.text((o.has("valor") ? brl(o.optLong("valor")) : "Valor não informado")
                + (o.optLong("meta") > 0 ? " de " + brl(o.optLong("meta")) : ""), Ui.BODY, Ui.TEXT, false));
        if (o.optLong("meta") > 0) l.addView(ui.progress(o.optLong("valor"), o.optLong("meta"), Ui.PRIMARY));
    }

    private void bankDetail(JSONObject b) {
        if (find("banks", b.optString("id")) == null) { title("Banco excluído"); return; }
        title(b.optString("nome"));
        LinearLayout head = box(null);
        bankHeader(head, b);
        head.addView(button("Atualizar saldo", CARD, R.drawable.ic_edit, () -> quickBalance(b)));
        for (JSONObject c : list("cards")) if (c.optString("bank").equals(b.optString("id"))) cardBlock(box(null), b, c);
        for (JSONObject o : list("boxes")) if (o.optString("bank").equals(b.optString("id"))) boxBlock(box(null), o);

        section("Extrato");
        JSONArray a = data.optJSONObject("tx") == null ? null : data.optJSONObject("tx").optJSONArray(b.optString("id"));
        if (a == null || a.length() == 0) {
            empty(R.drawable.ic_history, b.optBoolean("auto") ? "Nenhum lançamento nos últimos 30 dias."
                    : "O extrato aparece em bancos conectados pelo Open Finance.");
            return;
        }
        EditText search = input("Buscar no extrato");
        search.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        search.setCompoundDrawablePadding(dp(10));
        page.addView(search);
        LinearLayout list = column();
        int[] days = {30};
        String[] query = {""};
        Runnable fill = () -> statement(list, a, query[0], days[0]);
        chips(Arrays.asList("7 dias", "15 dias", "30 dias"), 2, n -> { days[0] = n == 0 ? 7 : n == 1 ? 15 : 30; fill.run(); });
        page.addView(list);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) { }
            public void afterTextChanged(android.text.Editable s) { query[0] = s.toString().toLowerCase(Locale.ROOT); fill.run(); }
        });
        fill.run();
    }

    /** Fichas selecionáveis, em linhas de três (sem rolagem lateral). */
    private void chips(List<String> names, int selected, java.util.function.IntConsumer onPick) {
        List<TextView> all = new ArrayList<>();
        LinearLayout row = null;
        for (int i = 0; i < names.size(); i++) {
            final int n = i;
            if (i % 3 == 0) { row = ui.row(); page.addView(row); }
            TextView t = ui.text(names.get(i), Ui.CAPTION, Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(48));
            t.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams lp = Ui.weight();
            lp.setMargins(i % 3 == 0 ? 0 : dp(8), dp(8), 0, 0);
            row.setGravity(Gravity.TOP);
            row.addView(t, lp);
            all.add(t);
            t.setOnClickListener(v -> {
                haptic();
                for (int k = 0; k < all.size(); k++) paintChip(all.get(k), k == n);
                onPick.accept(n);
            });
            paintChip(t, i == selected);
        }
        while (row != null && names.size() > 3 && row.getChildCount() < 3) {
            View gap = new View(this);
            LinearLayout.LayoutParams lp = Ui.weight();
            lp.leftMargin = dp(8);
            row.addView(gap, lp);
        }
    }

    private void paintChip(TextView t, boolean on) {
        t.setSelected(on);
        t.setTextColor(on ? Ui.PRIMARY : Ui.MUTED);
        t.setBackground(ui.ripple(ui.shape(on ? Ui.alpha(Ui.PRIMARY, 0x22) : Ui.SURFACE, 24, on ? Ui.PRIMARY : Ui.LINE), 24));
    }

    private String dayName(LocalDate d) {
        if (d.equals(LocalDate.now())) return "Hoje";
        if (d.equals(LocalDate.now().minusDays(1))) return "Ontem";
        return d.format(java.time.format.DateTimeFormatter.ofPattern("d 'de' MMMM", new Locale("pt", "BR")));
    }

    private void statement(LinearLayout list, JSONArray a, String query, int days) {
        list.removeAllViews();
        String min = LocalDate.now().minusDays(days).toString(), last = "";
        LinearLayout group = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            String date = t.optString("data");
            if (date.compareTo(min) < 0 || !t.optString("desc").toLowerCase(Locale.ROOT).contains(query)) continue;
            if (!date.equals(last)) {
                last = date;
                TextView d = ui.text(dayName(LocalDate.parse(date)), Ui.CAPTION, Ui.MUTED, true);
                d.setPadding(dp(2), dp(14), 0, 0);
                list.addView(d);
                group = card(list, Ui.SURFACE, Ui.LINE);
            }
            boolean in = t.optBoolean("entrada");
            LinearLayout row = ui.item(ui.tile(in ? R.drawable.ic_up : R.drawable.ic_down, in ? Ui.OK : Ui.DANGER),
                    t.optString("desc"), t.optBoolean("cartao") ? "Cartão" : "Conta",
                    (in ? "+ " : "- ") + cash(t.optLong("valor"), t.optString("moeda", "BRL")), false);
            group.addView(row);
        }
        if (list.getChildCount() == 0) list.addView(ui.text("Nada encontrado nesse período.", Ui.BODY, Ui.MUTED, false));
    }

    private void bankForm(JSONObject old) {
        JSONObject b = old == null ? new JSONObject() : old;
        title(old == null ? "Novo banco" : "Editar banco");
        EditText name = field("Nome do banco", b.optString("nome"), false);
        List<String> types = Arrays.asList("Corrente", "Pagamento", "Multimoeda", "Investimento");
        Picker type = select("Tipo de conta", types, types.indexOf(b.optString("tipo")));
        EditText saldo = moneyField("Saldo atual (vazio = não informado)", input(b, "saldo"));
        EditText cur = field("Moeda (BRL, USD, EUR...)", b.optString("moeda", "BRL"), false);
        List<String> colors = Arrays.asList("Azul", "Roxo", "Cinza", "Verde", "Laranja", "Vermelho");
        List<String> hex = Arrays.asList("#00A8E8", "#7C3AED", "#9CA3AF", "#22C55E", "#F97316", "#EF4444");
        int[] color = swatches(colors, hex, Math.max(0, hex.indexOf(b.optString("cor"))));
        add("Salvar", () -> {
            if (s(name).isEmpty()) throw new FieldError(name, "Informe o nome");
            String code = s(cur).toUpperCase(Locale.ROOT);
            if (!code.matches("[A-Z]{3}")) throw new FieldError(cur, "Moeda com 3 letras, ex.: BRL");
            Long v = Core.parseMoney(s(saldo));
            if (!Objects.equals(v, b.has("saldo") ? b.optLong("saldo") : null)) put(b, "quando", v == null ? null : System.currentTimeMillis());
            put(b, "saldo", v);
            put(b, "nome", s(name));
            put(b, "tipo", type.getSelectedItem());
            put(b, "moeda", code);
            put(b, "cor", hex.get(color[0]));
            if (old == null) { put(b, "id", Store.id()); data.optJSONArray("banks").put(b); }
            saveBack();
        });
        if (old != null) page.addView(button("Remover banco", 0xFF7F1D1D, () -> confirm("Remover o banco, seus cartões e cofrinhos?", () -> {
            remove("cards", "bank", b.optString("id"));
            remove("boxes", "bank", b.optString("id"));
            remove("banks", "id", b.optString("id"));
            saveBack();
        })));
    }

    private int[] swatches(List<String> names, List<String> hex, int start) {
        int[] chosen = {start};
        label("Cor");
        LinearLayout row = ui.row();
        List<TextView> all = new ArrayList<>();
        for (int i = 0; i < hex.size(); i++) {
            final int n = i;
            TextView t = ui.text(i == start ? "✓" : "", 18, Color.WHITE, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(ui.shape(Color.parseColor(hex.get(i)), 24, 0));
            t.setContentDescription("Cor " + names.get(i));
            t.setOnClickListener(v -> {
                chosen[0] = n;
                for (int k = 0; k < all.size(); k++) all.get(k).setText(k == n ? "✓" : "");
            });
            all.add(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            lp.setMargins(dp(3), 0, dp(3), 0);
            row.addView(t, lp);
        }
        page.addView(row);
        return chosen;
    }

    private EditText picked(String name, String value) {
        EditText e = field(name, value, false);
        e.setFocusable(false);
        e.setCursorVisible(false);
        e.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_calendar, 0);
        return e;
    }

    private EditText dayField(String name, int value) {
        EditText e = picked(name, value > 0 ? "" + value : "");
        e.setOnClickListener(v -> {
            LinearLayout l = column();
            l.addView(ui.text(name, Ui.SECTION, Ui.TEXT, true));
            android.app.Dialog d = ui.sheet(l);
            LinearLayout row = null;
            for (int n = 1; n <= 35; n++) {
                if ((n - 1) % 7 == 0) { row = ui.row(); l.addView(row); }
                TextView t = ui.text(n <= 31 ? "" + n : "", Ui.BODY, Ui.TEXT, false);
                t.setGravity(Gravity.CENTER);
                final int day = n;
                if (n <= 31) clickable(t, () -> { e.setText(String.valueOf(day)); d.dismiss(); });
                row.addView(t, new LinearLayout.LayoutParams(0, dp(48), 1));
            }
            l.addView(button("Não informado", CARD, () -> { e.setText(""); d.dismiss(); }));
            d.show();
        });
        return e;
    }

    private EditText dateField(String name, String value) {
        EditText e = picked(name, value);
        e.setOnClickListener(v -> {
            LocalDate start = s(e).isEmpty() ? LocalDate.now() : LocalDate.parse(s(e), Core.BR);
            android.app.DatePickerDialog d = new android.app.DatePickerDialog(this,
                    (view, y, m, day) -> e.setText(LocalDate.of(y, m + 1, day).format(Core.BR)),
                    start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth());
            d.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Limpar", (x, w) -> e.setText(""));
            d.show();
        });
        return e;
    }

    private Picker bankSelect(String current) {
        List<String> names = new ArrayList<>();
        int sel = 0;
        for (JSONObject b : list("banks")) {
            if (b.optString("id").equals(current)) sel = names.size();
            names.add(b.optString("nome"));
        }
        return select("Banco", names, sel);
    }

    private String chosenBank(Picker s) {
        if (s.getSelectedItemPosition() < 0) throw new IllegalArgumentException("Cadastre um banco primeiro");
        return list("banks").get(s.getSelectedItemPosition()).optString("id");
    }

    private void cardForm(JSONObject old) {
        JSONObject c = old == null ? new JSONObject() : old;
        title(old == null ? "Novo cartão" : "Editar cartão");
        line("Nunca digite o número completo nem a senha.", MUTED);
        Picker bank = bankSelect(c.optString("bank"));
        EditText name = field("Apelido", c.optString("nome"), false);
        Picker type = select("Tipo", Arrays.asList("Crédito", "Débito"), c.optString("tipo").equals("Débito") ? 1 : 0);
        EditText brand = field("Bandeira", c.optString("bandeira"), false);
        EditText last = field("Últimos 4 dígitos", c.optString("final"), true);
        last.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        EditText limit = moneyField("Limite total", input(c, "limite"));
        EditText used = moneyField("Limite usado", input(c, "usado"));
        EditText bill = moneyField("Fatura manual (vazio = não sei)",
                c.optLong("fatura") > 0 || c.optBoolean("zeroInformado") ? input(c, "fatura") : "");
        EditText close = dayField("Dia de fechamento", c.optInt("fecha"));
        EditText due = dayField("Dia de vencimento", c.optInt("venc"));
        EditText date = dateField("Vencimento desta fatura (opcional)",
                c.optString("data").isEmpty() ? "" : LocalDate.parse(c.optString("data")).format(Core.BR));
        EditText rate = field("Juros do Pix no cartão (% ao mês)", c.has("taxa") ? String.valueOf(c.optDouble("taxa")).replace('.', ',') : "", true);
        Switch wallet = check("Está na carteira do celular (Google Wallet)", c.optBoolean("wallet"));
        Switch std = check("É o padrão de aproximação", c.optBoolean("padrao"));
        add("Salvar", () -> {
            if (s(name).isEmpty()) throw new FieldError(name, "Informe o apelido");
            if (!s(last).isEmpty() && !s(last).matches("\\d{4}")) throw new FieldError(last, "Informe exatamente 4 dígitos");
            String bankId = chosenBank(bank);
            // valida tudo antes de alterar o cartão
            long lim = zero(cents(limit)), use = zero(cents(used)), fat = zero(cents(bill));
            int f = day(close), v = day(due);
            double tax = 0;
            if (!s(rate).isEmpty()) {
                try { tax = Double.parseDouble(s(rate).replace(',', '.')); }
                catch (NumberFormatException e) { throw new IllegalArgumentException("Juros inválido"); }
                if (!(tax >= 0 && tax <= 100)) throw new IllegalArgumentException("Juros inválido");
            }
            String iso = null;
            if (fat > 0) {
                if (!s(date).isEmpty()) iso = LocalDate.parse(s(date), Core.BR).toString();
                else if (v > 0) iso = Core.dueFor(LocalDate.now(), 0, v).toString();
            }
            put(c, "bank", bankId);
            put(c, "nome", s(name));
            put(c, "tipo", type.getSelectedItem());
            put(c, "bandeira", s(brand));
            put(c, "final", s(last));
            put(c, "limite", lim);
            put(c, "usado", use);
            put(c, "fatura", fat);
            put(c, "zeroInformado", !s(bill).isEmpty() && fat == 0);
            put(c, "fecha", f);
            put(c, "venc", v);
            put(c, "data", iso);
            put(c, "taxa", tax);
            put(c, "wallet", wallet.isChecked());
            if (std.isChecked()) for (JSONObject x : list("cards")) put(x, "padrao", false);
            put(c, "padrao", std.isChecked());
            if (old == null) { put(c, "id", Store.id()); data.optJSONArray("cards").put(c); }
            saveBack();
        });
        if (old != null) page.addView(button("Remover cartão", 0xFF7F1D1D, () -> confirm("Remover este cartão?", () -> {
            remove("cards", "id", c.optString("id"));
            saveBack();
        })));
    }

    private void boxForm(JSONObject old) {
        JSONObject o = old == null ? new JSONObject() : old;
        title(old == null ? "Novo cofrinho" : "Editar cofrinho");
        Picker bank = bankSelect(o.optString("bank"));
        EditText name = field("Nome do objetivo", o.optString("nome"), false);
        EditText value = moneyField("Valor guardado", input(o, "valor"));
        EditText goal = moneyField("Meta", input(o, "meta"));
        EditText cdi = field("Rendimento (% do CDI)", o.has("cdi") ? "" + o.optInt("cdi") : "", true);
        Switch fgc = check("Tem cobertura do FGC", o.optBoolean("fgc"));
        add("Salvar", () -> {
            if (s(name).isEmpty()) throw new IllegalArgumentException("Informe o nome");
            if (!s(cdi).isEmpty() && !s(cdi).matches("\\d{1,4}")) throw new FieldError(cdi, "Só o número, ex.: 100");
            String bankId = chosenBank(bank);
            Long v = cents(value), m = cents(goal);
            put(o, "bank", bankId);
            put(o, "nome", s(name));
            put(o, "valor", v);
            put(o, "meta", m);
            put(o, "cdi", s(cdi).isEmpty() ? null : Integer.parseInt(s(cdi)));
            put(o, "fgc", fgc.isChecked());
            if (old == null) { put(o, "id", Store.id()); data.optJSONArray("boxes").put(o); }
            saveBack();
        });
        if (old != null) page.addView(button("Remover cofrinho", 0xFF7F1D1D, () -> confirm("Remover este cofrinho?", () -> {
            remove("boxes", "id", o.optString("id"));
            saveBack();
        })));
    }

    // ---------- Open Finance (somente leitura) ----------

    private static String when(long ms) {
        java.time.ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());
        String hour = t.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        if (t.toLocalDate().equals(LocalDate.now())) return "hoje às " + hour;
        if (t.toLocalDate().equals(LocalDate.now().minusDays(1))) return "ontem às " + hour;
        return "em " + t.toLocalDate().format(Core.BR) + " às " + hour;
    }

    private void badge(LinearLayout l, JSONObject b) {
        boolean auto = b.optBoolean("auto");
        TextView p = ui.pill(auto ? "Automático (Pluggy)" : "Manual", auto ? Ui.OK : Ui.MUTED);
        l.addView(p);
        ((LinearLayout.LayoutParams) p.getLayoutParams()).topMargin = dp(6);
        if (!b.optString("pluggy").isEmpty()) {
            try { l.addView(ui.text("Banco lido pela Pluggy " + when(Instant.parse(b.optString("pluggy")).toEpochMilli()), 12, Ui.MUTED, false)); }
            catch (java.time.format.DateTimeParseException ignored) { }
        }
        if (!b.optString("erro").isEmpty()) l.addView(text(b.optString("erro"), Ui.CAPTION, Ui.DANGER));
    }

    private static String manualFields(JSONObject c) {
        String auto = String.valueOf(c.optJSONArray("auto"));
        List<String> m = new ArrayList<>();
        if (!auto.contains("\"limite\"")) m.add("limite");
        if (!auto.contains("\"usado\"")) m.add("limite usado");
        return m.isEmpty() ? "Limite automático (Pluggy)" : "Manual: " + String.join(", ", m);
    }

    private static JSONObject emptyPluggy() {
        JSONObject o = new JSONObject();
        put(o, "items", new JSONArray());
        return o;
    }

    private boolean configured() {
        return !pluggy.optString("id").isEmpty() && !pluggy.optString("secret").isEmpty() && pluggy.optJSONArray("items").length() > 0;
    }

    private void autoSync() {
        if (data != null && configured() && System.currentTimeMillis() - data.optJSONObject("cfg").optLong("sync") >= 6 * 3_600_000L) sync();
    }

    private void refresh() { if (stack.size() == 1) render(); }

    private void sync() {
        if (syncing) return;
        syncing = true;
        final int gen = generation;
        final String id = pluggy.optString("id"), secret = pluggy.optString("secret");
        final List<String[]> items = new ArrayList<>();
        JSONArray a = pluggy.optJSONArray("items");
        for (int i = 0; i < a.length(); i++)
            items.add(new String[]{a.optJSONObject(i).optString("item"), a.optJSONObject(i).optString("bank")});
        put(data.optJSONObject("cfg"), "sync", System.currentTimeMillis());
        save();
        refresh();
        new Thread(() -> {
            Pluggy api = new Pluggy(Pluggy.network());
            String authError = null;
            try { api.auth(id, secret); }
            catch (Pluggy.Failure e) { authError = e.getMessage(); }
            for (String[] item : items) {
                JSONObject result = null;
                String error = authError;
                if (error == null) {
                    try { result = api.fetch(item[0], LocalDate.now()); }
                    catch (Pluggy.Failure e) { error = e.getMessage(); }
                    catch (RuntimeException e) { error = "Falha ao ler este banco."; }
                }
                final JSONObject r = result;
                final String msg = error;
                runOnUiThread(() -> {
                    if (gen != generation) return;
                    JSONObject b = find("banks", item[1]);
                    if (b == null) return;
                    if (r == null) put(b, "erro", msg); // dados antigos ficam como estão
                    else {
                        try { Sync.apply(data, item[1], r, System.currentTimeMillis(), LocalDate.now()); }
                        catch (JSONException e) { put(b, "erro", "Resposta inesperada da Pluggy."); }
                    }
                    save();
                });
            }
            runOnUiThread(() -> {
                syncing = false;
                if (isDestroyed()) return;
                refresh();
                haptic();
                boolean failed = false;
                for (JSONObject b : list("banks")) failed |= !b.optString("erro").isEmpty();
                toast(failed ? "Sincronização terminada com avisos" : "Saldos atualizados");
            });
        }).start();
    }

    private void forgetAuto(String bankId) {
        JSONObject b = find("banks", bankId);
        if (b != null) for (String k : new String[]{"auto", "sync", "pluggy", "erro"}) b.remove(k);
        for (JSONObject c : list("cards"))
            if (c.optString("bank").equals(bankId)) { c.remove("auto"); c.remove("pluggy"); c.remove("paga"); c.remove("diag"); Fatura.clear(c); }
    }

    private void openFinance() {
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        title("Open Finance (Pluggy)");
        line("Somente leitura: o app não move dinheiro, não faz Pix pela API e não paga fatura. Nunca peça nem digite senha de banco aqui.", WARN);
        section("Passo a passo");
        String[] steps = {"Abra passport.pluggy.ai e crie sua conta.", "Conecte cada banco, autorizando no app do próprio banco.",
                "Entre em Acesso via API, ative e marque as conexões.", "Copie o Client ID e o Client Secret (o Secret aparece uma vez só).",
                "Em cada conexão disponível na API, copie o itemId.", "Cole abaixo e toque em Sincronizar agora."};
        LinearLayout guide = box(null);
        for (int n = 0; n < steps.length; n++) {
            TextView num = ui.text("" + (n + 1), Ui.BODY, Ui.PRIMARY, true);
            num.setGravity(Gravity.CENTER);
            num.setBackground(ui.shape(Ui.alpha(Ui.PRIMARY, 0x22), 16, 0));
            num.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
            guide.addView(ui.item(num, steps[n], null, null, false));
        }
        add("Abrir Pluggy Passport", () -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://passport.pluggy.ai"))); }
            catch (android.content.ActivityNotFoundException e) { toast("Nenhum navegador encontrado"); }
        });
        line("A Pluggy atualiza as conexões do Passport a cada 24 horas; sincronizar no app não força o banco a atualizar. A Revolut segue manual.", MUTED);

        section("Credenciais");
        EditText id = field("Client ID", pluggy.optString("id"), false);
        boolean saved = !pluggy.optString("secret").isEmpty();
        EditText secret = field(saved ? "Client Secret (salvo; vazio mantém)" : "Client Secret", "", false);
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_eye, 0);
        boolean[] visible = {false};
        secret.setOnTouchListener((v, e) -> {
            if (e.getAction() != android.view.MotionEvent.ACTION_UP || e.getX() < secret.getWidth() - dp(52)) return false;
            visible[0] = !visible[0];
            secret.setInputType(InputType.TYPE_CLASS_TEXT | (visible[0] ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            secret.setCompoundDrawablesWithIntrinsicBounds(0, 0, visible[0] ? R.drawable.ic_eye_off : R.drawable.ic_eye, 0);
            return true;
        });
        add("Salvar credenciais", () -> {
            if (s(id).isEmpty() || (s(secret).isEmpty() && !saved)) throw new IllegalArgumentException("Cole o Client ID e o Client Secret");
            put(pluggy, "id", s(id));
            if (!s(secret).isEmpty()) put(pluggy, "secret", s(secret));
            Store.savePluggy(this, pluggy);
            toast("Salvo, criptografado neste aparelho");
            render();
        });

        section("Bancos conectados");
        JSONArray items = pluggy.optJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            final int index = i;
            JSONObject it = items.optJSONObject(i);
            LinearLayout l = box(null);
            l.addView(ui.text(it.optString("nome") + " → " + bankName(it.optString("bank")), Ui.SECTION, Ui.TEXT, true));
            JSONObject b = find("banks", it.optString("bank"));
            boolean failed = b != null && !b.optString("erro").isEmpty(), ok = b != null && b.has("sync");
            l.addView(ui.pill(failed ? "Com erro" : ok ? "Sincronizado " + when(b.optLong("sync")) : "Aguardando", failed ? Ui.DANGER : ok ? Ui.OK : Ui.WARN));
            if (b != null) badge(l, b);
            l.addView(button("Remover conexão", 0xFF7F1D1D, () -> confirm("Remover? Os valores atuais ficam, como manuais.", () -> {
                generation++;
                forgetAuto(it.optString("bank"));
                items.remove(index);
                Store.savePluggy(this, pluggy);
                save();
                render();
            })));
        }
        EditText name = field("Apelido (ex.: C6, Neon, PicPay)", "", false);
        EditText item = field("itemId", "", false);
        List<String> options = new ArrayList<>();
        options.add("Criar banco com o apelido");
        for (JSONObject b : list("banks")) options.add(b.optString("nome"));
        Picker target = select("Ligar a qual banco", options, 0);
        add("Adicionar conexão", () -> {
            if (s(name).isEmpty()) throw new FieldError(name, "Informe o apelido");
            if (!s(item).matches("[0-9a-fA-F-]{36}")) throw new IllegalArgumentException("itemId inválido (36 caracteres)");
            int pos = target.getSelectedItemPosition();
            String bankId = pos > 0 ? list("banks").get(pos - 1).optString("id") : Store.id();
            for (int i = 0; i < items.length(); i++) {
                if (items.optJSONObject(i).optString("item").equals(s(item))) throw new IllegalArgumentException("Esse itemId já está cadastrado");
                if (items.optJSONObject(i).optString("bank").equals(bankId)) throw new IllegalArgumentException("Esse banco já tem uma conexão");
            }
            if (pos == 0) {
                JSONObject b = new JSONObject();
                put(b, "id", bankId); put(b, "nome", s(name)); put(b, "tipo", "Corrente"); put(b, "moeda", "BRL"); put(b, "cor", "#22C55E");
                data.optJSONArray("banks").put(b);
                save();
            }
            JSONObject it = new JSONObject();
            put(it, "nome", s(name)); put(it, "item", s(item)); put(it, "bank", bankId);
            items.put(it);
            Store.savePluggy(this, pluggy);
            render();
        });
        add("Sincronizar agora", () -> {
            if (!configured()) throw new IllegalArgumentException("Salve as credenciais e adicione um banco");
            sync();
            tabTo(0);
        });
        page.addView(button("Apagar credenciais da Pluggy", 0xFF7F1D1D, () ->
                confirm("Apagar Client ID, Secret e conexões deste aparelho? Os valores ficam, como manuais.", () -> {
                    generation++;
                    for (JSONObject b : list("banks")) forgetAuto(b.optString("id"));
                    Store.deletePluggy(this);
                    pluggy = emptyPluggy();
                    save();
                    render();
                })));
    }

    private void bankApps() {
        title("Apps dos bancos");
        line("Nome do pacote Android aberto em “Pagar com”. Vazio volta ao padrão.", MUTED);
        Map<JSONObject, EditText> fields = new LinkedHashMap<>();
        for (JSONObject b : list("banks")) {
            String current = appOf(b);
            fields.put(b, field("App de " + b.optString("nome"), current == null ? "" : current, false));
        }
        add("Salvar apps", () -> {
            for (Map.Entry<JSONObject, EditText> f : fields.entrySet()) {
                String p = s(f.getValue());
                if (!p.isEmpty() && !p.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) throw new IllegalArgumentException("Pacote inválido: " + p);
                put(f.getKey(), "pkg", p.isEmpty() || p.equals(packageFor(f.getKey().optString("nome"))) ? null : p);
            }
            save();
            toast("Salvo");
            back();
        });
    }

    // ---------- Pix ----------

    private static final List<String> KEY_TYPES = Arrays.asList("Automático", "CPF", "CNPJ", "E-mail", "Telefone", "Aleatória");

    private void notice() {
        banner(R.drawable.ic_info, "O Parcelaí PREPARA o pagamento; quem executa é o banco. Confira recebedor e valor e confirme no app do banco.", Ui.WARN, null);
    }

    private void scan() { startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN); }

    private void startScan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_SCAN);
        else scan();
    }

    private void favorites() {
        JSONArray favs = data.optJSONArray("favs");
        if (favs.length() == 0) return;
        label("Recebedores frequentes (segure para remover)");
        LinearLayout row = null;
        for (int i = 0; i < 4 * ((favs.length() + 3) / 4); i++) {
            if (i % 4 == 0) { row = ui.row(); row.setGravity(Gravity.TOP); page.addView(row); }
            if (i >= favs.length()) { row.addView(new View(this), Ui.weight()); continue; }
            final int index = i;
            JSONObject f = favs.optJSONObject(i);
            String name = f.optString("nome", "?");
            LinearLayout l = column();
            l.setGravity(Gravity.CENTER_HORIZONTAL);
            l.setPadding(dp(4), dp(4), dp(4), dp(4));
            TextView circle = ui.text(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT), 20, Ui.PRIMARY, true);
            circle.setGravity(Gravity.CENTER);
            circle.setBackground(ui.shape(Ui.alpha(Ui.PRIMARY, 0x22), 28, Ui.alpha(Ui.PRIMARY, 0x55)));
            l.addView(circle, new LinearLayout.LayoutParams(dp(54), dp(54)));
            TextView t = ui.text(name, 12, Ui.TEXT, false);
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(2);
            l.addView(t);
            clickable(l, () -> {
                draftDest = f.optString("dest");
                draftName = f.optString("recebedor");
                draftCity = f.optString("cidade");
                draftType = Math.max(0, KEY_TYPES.indexOf(f.optString("tipo")));
                render();
            });
            l.setOnLongClickListener(v -> {
                confirm("Remover o recebedor " + name + "?", () -> { favs.remove(index); save(); render(); });
                return true;
            });
            row.addView(l, Ui.weight());
        }
    }

    private void pix() {
        title("Novo Pix");
        LinearLayout amount = box(null);
        amount.setGravity(Gravity.CENTER_HORIZONTAL);
        amount.addView(ui.text("Quanto você vai pagar? (R$)", Ui.CAPTION, Ui.MUTED, true));
        EditText value = input("0,00");
        value.setContentDescription("Valor do Pix");
        value.setTextSize(40);
        value.setGravity(Gravity.CENTER);
        value.setBackground(null);
        value.setOnFocusChangeListener(null);
        mask(value);
        value.setText(draftValue);
        amount.addView(value, new LinearLayout.LayoutParams(-1, -2));
        TextView valueError = ui.text("", Ui.CAPTION, Ui.DANGER, false);
        valueError.setVisibility(View.GONE);
        errors.put(value, valueError);
        amount.addView(valueError);

        label("Chave Pix ou código copia e cola");
        EditText dest = input("Chave Pix ou código copia e cola");
        dest.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_key, 0, 0, 0);
        dest.setCompoundDrawablePadding(dp(10));
        dest.setText(draftDest);
        page.addView(dest);
        errorSlot(dest);
        TextView status = ui.text("", Ui.CAPTION, Ui.MUTED, false);
        page.addView(status);
        LinearLayout tools = ui.row();
        chip(tools, R.drawable.ic_qr, "Ler QR Code", "Escanear QR Code", () -> { draftValue = s(value); startScan(); });
        chip(tools, R.drawable.ic_copy, "Colar", "Colar código", () -> {
            ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
            if (c != null && c.getItemCount() > 0) dest.setText(String.valueOf(c.getItemAt(0).coerceToText(this)).trim());
        });
        page.addView(tools);
        favorites();
        Picker type = select("Tipo de chave", KEY_TYPES, draftType);
        EditText name = field("Nome do recebedor (opcional)", draftName, false);
        EditText city = field("Cidade do recebedor (opcional)", draftCity, false);
        EditText desc = field("Descrição curta (opcional)", draftDesc, false);
        line("Tipo, nome, cidade e descrição valem só para chave digitada. Código pronto é usado sem alteração.", MUTED);

        Runnable check = () -> {
            String d = s(dest);
            String msg = "";
            int color = Ui.MUTED;
            if (d.startsWith("000201")) {
                try { Core.parseBrCode(d); msg = "Código Pix válido"; color = Ui.OK; }
                catch (IllegalArgumentException e) { msg = e.getMessage(); color = Ui.DANGER; }
            } else if (!d.isEmpty()) {
                Core.Key k = Core.key(d, KEY_TYPES.get(Math.max(0, type.getSelectedItemPosition())));
                msg = k.warning == null ? k.type + " válido" + ": " + k.value : k.warning;
                color = k.warning == null ? Ui.OK : Ui.WARN;
            }
            status.setText(msg);
            status.setTextColor(color);
        };
        type.onChange = n -> check.run();
        dest.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            public void onTextChanged(CharSequence x, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable x) { check.run(); }
        });
        check.run();

        Runnable keep = () -> {
            draftDest = s(dest); draftValue = s(value); draftName = s(name); draftCity = s(city); draftDesc = s(desc);
            draftType = type.getSelectedItemPosition();
        };
        add("Continuar", () -> {
            keep.run();
            String d = draftDest;
            if (d.isEmpty()) throw new FieldError(dest, "Informe a chave ou o código");
            if (d.startsWith("000201")) {
                Core.Pix p = Core.parseBrCode(d);
                Long v = p.value != null ? p.value : cents(value);
                if (v == null || v <= 0) throw new FieldError(value, "O código não traz valor: informe o valor");
                String who = !p.name.isEmpty() ? p.name + (p.key.isEmpty() ? "" : " (" + p.key + ")")
                        : !p.key.isEmpty() ? p.key : "Cobrança por QR Code";
                draftCode = d; // exatamente como recebido
                draftDesc = "";
                String note = p.value == null ? "Este código não traz o valor: digite " + Core.money(v, "BRL") + " no app do banco."
                        : !draftValue.isEmpty() && !p.value.equals(cents(value)) ? "Vale o valor do código, não o que você digitou." : null;
                if (note != null) toast(note);
                go(() -> origins(d, who, v));
                return;
            }
            Long v = cents(value);
            if (v == null || v <= 0) throw new FieldError(value, "Informe o valor");
            Core.Key k = Core.key(d, KEY_TYPES.get(draftType));
            String code = Core.brCode(k.value, v, draftName, draftCity, draftDesc);
            String who = draftName.isEmpty() ? k.value : draftName + " (" + k.value + ")";
            Runnable next = () -> { draftCode = code; go(() -> origins(d, who, v)); };
            if (k.warning == null) next.run();
            else confirm(k.warning + " Continuar mesmo assim com " + k.value + "?", next);
        });
        page.addView(button("Salvar recebedor", CARD, R.drawable.ic_plus, () -> {
            keep.run();
            if (draftDest.isEmpty()) throw new FieldError(dest, "Informe a chave antes");
            favorite(draftName, draftDest);
        }));
    }

    private void origins(String dest, String who, long v) {
        title("De onde sai?");
        line(Core.money(v, "BRL") + " para " + who, MUTED);
        List<JSONObject> accounts = new ArrayList<>();
        for (JSONObject b : list("banks")) if (b.optString("moeda", "BRL").equals("BRL")) accounts.add(b);
        accounts.sort((a, b) -> Long.compare(b.has("saldo") ? b.optLong("saldo") : Long.MIN_VALUE, a.has("saldo") ? a.optLong("saldo") : Long.MIN_VALUE));
        boolean enough = !accounts.isEmpty() && accounts.get(0).has("saldo") && accounts.get(0).optLong("saldo") >= v;
        int[] chosen = {enough ? 0 : -1};
        List<LinearLayout> rows = new ArrayList<>();
        List<ImageView> marks = new ArrayList<>();
        section("Saldo em conta");
        TextView warn = ui.text("", Ui.CAPTION, Ui.WARN, false);
        Runnable paint = () -> {
            for (int i = 0; i < rows.size(); i++) {
                boolean on = i == chosen[0];
                rows.get(i).setBackground(ui.ripple(ui.shape(on ? Ui.alpha(Ui.PRIMARY, 0x18) : Ui.SURFACE, Ui.RADIUS, on ? Ui.PRIMARY : Ui.LINE), Ui.RADIUS));
                marks.get(i).setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                if (on && anim()) {
                    marks.get(i).setScaleX(0.4f);
                    marks.get(i).setScaleY(0.4f);
                    marks.get(i).animate().scaleX(1).scaleY(1).setDuration(180).start();
                }
            }
            JSONObject b = chosen[0] < 0 ? null : accounts.get(chosen[0]);
            warn.setText(b == null ? "Escolha um banco." : !b.has("saldo") ? "Saldo não informado: confira no banco."
                    : b.optLong("saldo") < v ? "O saldo deste banco é menor que o valor." : "");
        };
        for (int i = 0; i < accounts.size(); i++) {
            final int n = i;
            JSONObject b = accounts.get(i);
            LinearLayout row = ui.item(ui.monogram(b.optString("nome"), b.optString("cor"), 44), b.optString("nome"),
                    balance(b) + (i == 0 && enough ? " · recomendado" : ""), null, false);
            ImageView mark = ui.icon(R.drawable.ic_check, Ui.PRIMARY, 24);
            row.addView(mark);
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            Ui.pressable(row);
            row.setOnClickListener(x -> { haptic(); chosen[0] = n; paint.run(); });
            rows.add(row);
            marks.add(mark);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            page.addView(row, lp);
        }
        paint.run();
        page.addView(warn);
        add("Continuar", () -> {
            if (chosen[0] < 0) throw new IllegalArgumentException("Escolha um banco");
            summary(dest, who, v, accounts.get(chosen[0]), null, 1, v);
        });
        section("Cartão de crédito (tem juros)");
        LinearLayout cards = box(null);
        int count = 0;
        for (JSONObject c : list("cards")) {
            if (!credit(c)) continue;
            LinearLayout row = ui.item(ui.tile(R.drawable.ic_card, Ui.PRIMARY), c.optString("nome"), "Livre " + brl(avail(c)), null, true);
            clickable(row, () -> go(() -> installments(dest, who, v, c)));
            cards.addView(row);
            count++;
        }
        if (count == 0) cards.addView(ui.text("Nenhum cartão de crédito.", Ui.BODY, Ui.MUTED, false));
    }

    private void installments(String dest, String who, long v, JSONObject c) {
        title("Simulação: " + c.optString("nome"));
        EditText rate = field("Juros (% ao mês)", String.valueOf(c.optDouble("taxa", 0)).replace('.', ','), true);
        page.addView(button("Atualizar taxa", CARD, R.drawable.ic_sync, () -> {
            double t;
            try { t = Double.parseDouble(s(rate).replace(',', '.')); }
            catch (NumberFormatException e) { throw new FieldError(rate, "Juros inválido"); }
            if (!(t >= 0 && t <= 100)) throw new FieldError(rate, "Juros inválido");
            put(c, "taxa", t);
            save();
            render();
        }));
        double t = c.optDouble("taxa", 0);
        if (t == 0) banner(R.drawable.ic_alert, "Taxa 0: confira no app do banco a taxa real. Pix no cartão costuma ter juros e IOF.", Ui.WARN, null);
        LinearLayout list = box(null);
        for (int n = 1; n <= 12; n++) {
            final int parts = n;
            long each = Core.installment(v, t, n), total = t == 0 ? v : each * n;
            boolean fits = total <= avail(c);
            LinearLayout row = ui.item(null, n + "x de " + Core.money(each, "BRL"), fits ? "Total " + Core.money(total, "BRL") : "Sem limite", null, fits);
            if (n > 1) divider(list);
            row.setAlpha(fits ? 1f : 0.45f);
            clickable(row, () -> {
                if (!fits) throw new IllegalArgumentException("Limite insuficiente");
                summary(dest, who, v, find("banks", c.optString("bank")), c, parts, total);
            });
            list.addView(row);
        }
    }

    private void detail(LinearLayout parent, String name, CharSequence value) {
        TextView n = ui.text(name, Ui.CAPTION, Ui.MUTED, false);
        n.setPadding(0, dp(12), 0, 0);
        parent.addView(n);
        parent.addView(ui.text(value, Ui.BODY + 1, Ui.TEXT, true));
    }

    private void summary(String dest, String who, long v, JSONObject bank, JSONObject card, int parts, long total) {
        String bankName = bank.optString("nome");
        String origin = card == null ? bankName + " (saldo)" : card.optString("nome") + " em " + parts + "x (total " + Core.money(total, "BRL") + ")";
        go(() -> {
            title("Confira antes de pagar");
            LinearLayout l = box(null);
            l.addView(ui.text("Valor", Ui.CAPTION, Ui.MUTED, false));
            l.addView(ui.text(Ui.money(Core.money(v, "BRL")), Ui.VALUE, Ui.TEXT, true));
            detail(l, "Recebedor", who);
            detail(l, "Chave ou código", dest.startsWith("000201") ? "Pix copia e cola recebido" : dest);
            detail(l, "Banco de origem", origin);
            if (card == null && bank.has("saldo")) detail(l, "Saldo depois do pagamento", brl(bank.optLong("saldo") - v));
            if (!draftDesc.isEmpty()) detail(l, "Descrição", draftDesc);
            notice();
            add("Pagar com " + bankName, () -> {
                JSONObject h = new JSONObject();
                put(h, "id", Store.id()); put(h, "tipo", "pix"); put(h, "quando", System.currentTimeMillis());
                put(h, "dest", who); put(h, "codigo", dest); put(h, "payload", draftCode); put(h, "desc", draftDesc);
                put(h, "valor", v); put(h, "total", total); put(h, "parcelas", parts);
                put(h, "bank", bank.optString("id")); put(h, "card", card == null ? null : card.optString("id")); put(h, "origem", origin);
                data.optJSONArray("history").put(h);
                save();
                String code = draftCode;
                copy(code);
                haptic();
                tabTo(0);
                go(() -> success(h.optString("id"), code, v, bank));
            });
            label("Código que será copiado");
            TextView code = text(draftCode, 12, MUTED);
            code.setTextIsSelectable(true);
            page.addView(code);
            page.addView(button("Copiar valor", CARD, R.drawable.ic_copy, () -> copy(Core.plain(v))));
            page.addView(button("Salvar recebedor", CARD, R.drawable.ic_plus, () -> favorite(who, dest)));
        });
    }

    private void success(String historyId, String code, long v, JSONObject bank) {
        String bankName = bank.optString("nome");
        LinearLayout l = column();
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(0, dp(40), 0, dp(12));
        ImageView ok = ui.icon(R.drawable.ic_check, Ui.ON_PRIMARY, 96);
        ok.setPadding(dp(22), dp(22), dp(22), dp(22));
        ok.setBackground(ui.shape(Ui.PRIMARY, 48, 0));
        ok.setContentDescription("Pronto");
        l.addView(ok);
        if (anim()) {
            ok.setScaleX(0.2f);
            ok.setScaleY(0.2f);
            ok.animate().scaleX(1).scaleY(1).setDuration(350).setInterpolator(new android.view.animation.OvershootInterpolator()).start();
        }
        TextView t = ui.text("Código copiado", Ui.TITLE, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(18), 0, dp(6));
        l.addView(t);
        TextView msg = ui.text("Agora é só colar em Pix copia e cola no app do banco, conferir recebedor e valor de " + Core.money(v, "BRL")
                + " e confirmar lá.", Ui.BODY, Ui.MUTED, false);
        msg.setGravity(Gravity.CENTER);
        l.addView(msg);
        page.addView(l);
        add("Abrir " + bankName, () -> {
            copy(code);
            pendingId = historyId;
            wentToBank = false;
            open(appOf(bank), bankName);
        });
        page.addView(button("Ver no histórico", CARD, R.drawable.ic_history, () -> tabTo(2)));
    }

    private void favorite(String name, String dest) {
        for (JSONObject f : list("favs")) if (f.optString("dest").equals(dest)) { toast("Já está salvo"); return; }
        EditText e = input("Apelido");
        e.setText(name);
        ask("Salvar recebedor", e, new String[]{"Salvar", "Cancelar"}, new Runnable[]{() -> {
            if (s(e).isEmpty()) { toast("Informe um apelido"); return; }
            JSONObject f = new JSONObject();
            put(f, "nome", s(e)); put(f, "dest", dest);
            put(f, "recebedor", draftName); put(f, "cidade", draftCity); put(f, "tipo", KEY_TYPES.get(draftType));
            data.optJSONArray("favs").put(f);
            save();
            render();
        }, null}, false);
    }

    private void copy(String s) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Pix", s));
        toast("Copiado");
        haptic();
    }

    private String appOf(JSONObject bank) {
        return bank.optString("pkg").isEmpty() ? packageFor(bank.optString("nome")) : bank.optString("pkg");
    }

    private void askPaid() {
        if (!wentToBank || pendingId == null) return;
        JSONObject h = find("history", pendingId);
        pendingId = null;
        wentToBank = false;
        if (h == null || h.optBoolean("enviado")) return;
        ask("Você pagou o Pix de " + Core.money(h.optLong("valor"), "BRL") + " no banco?", null,
                new String[]{"Sim, pagou", "Ainda não"}, new Runnable[]{() -> markPaid(h), null}, false);
    }

    private void markPaid(JSONObject h) {
        ask("Descontar " + Core.money(h.optLong("total"), "BRL") + " do saldo/limite no app também?", null,
                new String[]{"Sim, descontar", "Só marcar", "Cancelar"},
                new Runnable[]{() -> { put(h, "enviado", true); apply(h, 1); save(); render(); },
                        () -> { put(h, "enviado", true); save(); render(); }, null}, false);
    }

    private void open(String pkg, String name) {
        Intent i = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) toast("App de " + name + " não encontrado. Abra manualmente; os dados continuam copiados.");
        else startActivity(i);
    }

    // ---------- aproximação ----------

    private void tap() {
        title("Pagar por aproximação");
        draftValue = "";
        EditText value = moneyField("Valor da compra (opcional)", "");
        add("Recomendar cartão", () -> {
            long v = zero(cents(value));
            go(() -> recommend(v));
        });
        page.addView(button("Abrir carteira", CARD, R.drawable.ic_nfc, this::wallet));
    }

    private void wallet() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.google.android.apps.walletnfcrel");
        if (i == null) toast("Google Wallet não encontrado neste celular.");
        else startActivity(i);
    }

    private long daysToDue(JSONObject c) {
        LocalDate d = Core.dueFor(LocalDate.now(), c.optInt("fecha"), c.optInt("venc"));
        return d == null ? -1 : ChronoUnit.DAYS.between(LocalDate.now(), d);
    }

    private void recommend(long v) {
        title("Qual cartão usar");
        List<JSONObject> ok = new ArrayList<>();
        for (JSONObject c : list("cards")) if (credit(c) && avail(c) > 0 && avail(c) >= v) ok.add(c);
        // na carteira primeiro, depois vencimento mais distante, depois menor uso do limite
        ok.sort(Comparator.<JSONObject, Boolean>comparing(c -> !c.optBoolean("wallet"))
                .thenComparing(c -> -daysToDue(c))
                .thenComparingDouble(c -> (double) c.optLong("usado") / c.optLong("limite")));
        if (ok.isEmpty()) {
            banner(R.drawable.ic_alert, "Nenhum cartão de crédito com limite suficiente.", Ui.WARN, null);
            for (JSONObject c : list("cards")) {
                JSONObject b = find("banks", c.optString("bank"));
                if (!credit(c) && b != null && b.optLong("saldo") >= v) ok.add(c);
            }
        }
        for (int i = 0; i < ok.size(); i++) {
            JSONObject c = ok.get(i);
            LinearLayout l = box(i == 0 ? "#34D399" : null);
            l.addView(ui.text((i == 0 ? "Use este cartão: " : "") + c.optString("nome")
                    + (c.optString("final").isEmpty() ? "" : " •••• " + c.optString("final")), Ui.SECTION, i == 0 ? Ui.OK : Ui.TEXT, true));
            long days = daysToDue(c);
            l.addView(text((credit(c) ? "Livre " + brl(avail(c)) : "Débito") + (days >= 0 && credit(c) ? " · vence em " + days + " dias" : "")
                    + (c.optBoolean("wallet") ? "" : " · não marcado como na carteira"), 15, MUTED));
            if (v > 0) l.addView(button("Registrar compra neste cartão", ACCENT, () -> {
                JSONObject h = new JSONObject();
                put(h, "id", Store.id()); put(h, "tipo", "aprox"); put(h, "quando", System.currentTimeMillis());
                put(h, "dest", "Compra por aproximação"); put(h, "valor", v); put(h, "total", v); put(h, "parcelas", 1);
                put(h, "bank", c.optString("bank")); put(h, "card", c.optString("id")); put(h, "origem", c.optString("nome"));
                data.optJSONArray("history").put(h);
                apply(h, 1);
                save();
                haptic();
                toast("Compra registrada. Desfaça no Histórico se precisar.");
                tabTo(0);
                go(this::history);
            }));
        }
        banner(R.drawable.ic_info, "Na carteira, selecione o cartão indicado. O Android não deixa este app escolher o cartão.", Ui.WARN, null);
        add("Abrir carteira", this::wallet);
    }

    /** sign = 1 aplica o gasto nos saldos/limites, -1 desfaz. */
    private void apply(JSONObject h, int sign) {
        JSONObject c = find("cards", h.optString("card"));
        if (c != null && credit(c)) {
            long total = h.optLong("total"), part = total / Math.max(1, h.optInt("parcelas", 1));
            put(c, "usado", Math.max(0, c.optLong("usado") + sign * total));
            if (c.optString("autoFonte").isEmpty()) put(c, "fatura", Math.max(0, c.optLong("fatura") + sign * part));
            if (c.optLong("fatura") == 0) put(c, "data", null);
            else if (c.optString("data").isEmpty()) {
                LocalDate d = Core.dueFor(LocalDate.now(), c.optInt("fecha"), c.optInt("venc"));
                if (d != null) put(c, "data", d.toString());
            }
        } else {
            JSONObject b = find("banks", h.optString("bank"));
            if (b != null && b.has("saldo")) {
                put(b, "saldo", b.optLong("saldo") - sign * h.optLong("total"));
                put(b, "quando", System.currentTimeMillis());
            }
        }
        put(h, "aplicado", sign > 0);
    }

    // ---------- histórico ----------

    private static String month(JSONObject h) {
        return YearMonth.from(Instant.ofEpochMilli(h.optLong("quando")).atZone(ZoneId.systemDefault()))
                .format(java.time.format.DateTimeFormatter.ofPattern("MM/yyyy"));
    }

    private void history() {
        title("Histórico");
        List<JSONObject> all = list("history");
        Collections.reverse(all);
        List<String> months = new ArrayList<>(Collections.singletonList("Todos"));
        for (JSONObject h : all) if (months.size() < 6 && !months.contains(month(h))) months.add(month(h));
        if (!months.contains(filterMonth)) filterMonth = "Todos";
        chips(months, months.indexOf(filterMonth), n -> { filterMonth = months.get(n); render(); });
        List<String> origins = new ArrayList<>(Collections.singletonList("Todos"));
        for (JSONObject b : list("banks")) origins.add(b.optString("nome"));
        for (JSONObject c : list("cards")) origins.add("Cartão: " + c.optString("nome"));
        if (!origins.contains(filterBank)) filterBank = "Todos";
        Picker origin = select("Banco ou cartão", origins, origins.indexOf(filterBank));
        origin.onChange = n -> { filterBank = origins.get(n); render(); };

        List<JSONObject> shown = new ArrayList<>();
        for (JSONObject h : all) {
            if (!filterMonth.equals("Todos") && !month(h).equals(filterMonth)) continue;
            JSONObject c = find("cards", h.optString("card"));
            if (!filterBank.equals("Todos") && !filterBank.equals(bankName(h.optString("bank")))
                    && !(c != null && filterBank.equals("Cartão: " + c.optString("nome")))) continue;
            shown.add(h);
        }
        monthSummary(shown);

        if (shown.isEmpty()) {
            empty(R.drawable.ic_history, "Nenhum lançamento neste filtro.");
            return;
        }
        LocalDate last = null;
        LinearLayout group = null;
        for (JSONObject h : shown) {
            java.time.ZonedDateTime when = Instant.ofEpochMilli(h.optLong("quando")).atZone(ZoneId.systemDefault());
            if (!when.toLocalDate().equals(last)) {
                last = when.toLocalDate();
                section(dayName(last));
                group = card(page, Ui.SURFACE, Ui.LINE);
            } else divider(group);
            entry(group, h, when.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        }
    }

    private void monthSummary(List<JSONObject> shown) {
        long spent = 0, prepared = 0;
        for (JSONObject h : shown) {
            if (h.optBoolean("aplicado")) spent += h.optLong("total");
            else if (h.optString("tipo").equals("pix") && !h.optBoolean("enviado")) prepared += h.optLong("total");
        }
        long received = 0;
        JSONObject tx = data.optJSONObject("tx");
        String prefix = filterMonth.equals("Todos") ? "" : filterMonth.substring(3) + "-" + filterMonth.substring(0, 2);
        for (JSONObject b : list("banks")) {
            if (!filterBank.equals("Todos") && !filterBank.equals(b.optString("nome"))) continue;
            JSONArray a = tx == null ? null : tx.optJSONArray(b.optString("id"));
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject t = a.optJSONObject(i);
                if (t.optBoolean("entrada") && !t.optBoolean("cartao") && t.optString("moeda", "BRL").equals("BRL")
                        && t.optString("data").startsWith(prefix)) received += t.optLong("valor");
            }
        }
        LinearLayout l = box(null);
        LinearLayout r = ui.row();
        String[][] totals = {{"Gasto", brl(spent)}, {"Recebido", brl(received)}, {"Preparado", brl(prepared)}};
        for (String[] t : totals) {
            LinearLayout c = column();
            c.addView(ui.text(t[0], 12, Ui.MUTED, false));
            c.addView(ui.text(Ui.money(t[1]), Ui.BODY, Ui.TEXT, true));
            r.addView(c, Ui.weight());
        }
        l.addView(r);
        l.addView(ui.text("Recebido vem do extrato automático (últimos 30 dias).", 12, Ui.MUTED, false));

        Map<String, Long> perCard = new LinkedHashMap<>();
        long max = 0;
        for (JSONObject c : list("cards")) {
            long sum = 0;
            for (JSONObject h : shown)
                if (h.optString("card").equals(c.optString("id")) && h.optBoolean("aplicado")) sum += h.optLong("total");
            if (sum > 0) perCard.put(c.optString("nome"), sum);
            max = Math.max(max, sum);
        }
        if (perCard.isEmpty()) return;
        l.addView(ui.text("Gasto por cartão", Ui.BODY, Ui.TEXT, true));
        for (Map.Entry<String, Long> e : perCard.entrySet()) {
            l.addView(ui.text(e.getKey() + " · " + brl(e.getValue()), Ui.CAPTION, Ui.MUTED, false));
            l.addView(ui.progress(e.getValue(), max, Ui.PRIMARY));
        }
    }

    private void entry(LinearLayout group, JSONObject h, String hour) {
        boolean isPix = h.optString("tipo").equals("pix"), paid = h.optBoolean("enviado"), applied = h.optBoolean("aplicado");
        String status = isPix ? (paid ? "Pago" : "Preparado") : (applied ? "Registrado" : "Desfeito");
        int color = status.equals("Preparado") ? Ui.WARN : status.equals("Desfeito") ? Ui.MUTED : Ui.OK;
        LinearLayout row = ui.item(ui.tile(isPix ? R.drawable.ic_pix : R.drawable.ic_nfc, color), h.optString("dest"),
                hour + " · " + h.optString("origem"), null, false);
        LinearLayout right = column();
        right.setGravity(Gravity.END);
        right.setPadding(dp(8), 0, 0, 0);
        right.addView(ui.text(Ui.money(brl(h.optLong("valor"))), Ui.BODY, Ui.TEXT, true));
        right.addView(ui.pill(status, color));
        row.addView(right);
        clickable(row, () -> entryMenu(h));
        group.addView(row);
    }

    private void entryMenu(JSONObject h) {
        boolean isPix = h.optString("tipo").equals("pix");
        List<String> labels = new ArrayList<>();
        List<Integer> icons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (isPix) {
            if (!h.optBoolean("enviado")) {
                labels.add("Marcar como pago"); icons.add(R.drawable.ic_check); actions.add(() -> markPaid(h));
            }
            labels.add("Repetir Pix"); icons.add(R.drawable.ic_sync); actions.add(() -> {
                draftDest = h.optString("codigo"); draftValue = Core.plain(h.optLong("valor"));
                draftName = draftCity = ""; draftDesc = h.optString("desc"); draftType = 0;
                go(this::pix);
            });
            String code = h.optString("payload", h.optString("codigo"));
            labels.add("Copiar código"); icons.add(R.drawable.ic_copy); actions.add(() -> copy(code));
        }
        if (h.optBoolean("aplicado")) {
            labels.add("Desfazer lançamento"); icons.add(R.drawable.ic_history); actions.add(() ->
                    confirm("Devolver o valor ao saldo/limite?", () -> {
                        apply(h, -1);
                        if (isPix) put(h, "enviado", false);
                        save();
                        render();
                    }));
        }
        if (labels.isEmpty()) { toast("Sem ações para este lançamento"); return; }
        menu(h.optString("dest"), labels, icons.stream().mapToInt(Integer::intValue).toArray(), actions);
    }

    // ---------- ajustes e backup ----------

    private LinearLayout setting(LinearLayout parent, int icon, String name, String caption) {
        if (parent.getChildCount() > 0) divider(parent);
        LinearLayout r = ui.item(ui.tile(icon, Ui.PRIMARY), name, caption, null, false);
        parent.addView(r);
        return r;
    }

    private void link(LinearLayout parent, int icon, String name, String caption, Runnable r) {
        LinearLayout row = setting(parent, icon, name, caption);
        row.addView(ui.icon(R.drawable.ic_arrow, Ui.MUTED, 18));
        clickable(row, r);
    }

    private void toggle(LinearLayout parent, int icon, String name, String caption, String key, boolean fallback) {
        JSONObject cfg = data.optJSONObject("cfg");
        LinearLayout row = setting(parent, icon, name, caption);
        Switch sw = new Switch(this);
        sw.setChecked(cfg.optBoolean(key, fallback));
        sw.setContentDescription(name);
        sw.setMinimumHeight(dp(48));
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{Ui.PRIMARY, Ui.MUTED}));
        sw.setTrackTintList(new android.content.res.ColorStateList(states, new int[]{Ui.alpha(Ui.PRIMARY, 0x88), Ui.LINE}));
        sw.setOnCheckedChangeListener((b, on) -> { put(cfg, key, on); save(); haptic(); });
        row.addView(sw);
    }

    private LinearLayout group(String name) {
        section(name);
        return box(null);
    }

    private void settings() {
        title("Ajustes");
        JSONObject cfg = data.optJSONObject("cfg");
        LinearLayout security = group("Segurança");
        toggle(security, R.drawable.ic_finger, "Biometria ao abrir", "Biometria ou PIN do celular", "lock", true);
        toggle(security, R.drawable.ic_eye_off, "Ocultar valores ao abrir", "Saldos aparecem como ••••", "hideOpen", false);
        if (!getSystemService(KeyguardManager.class).isDeviceSecure())
            banner(R.drawable.ic_alert, "Seu celular não tem bloqueio de tela, então a trava não funciona. Ative um PIN no Android.", Ui.DANGER, null);

        link(group("Open Finance"), R.drawable.ic_sync, "Open Finance", "Conexão automática pela Pluggy", () -> go(this::openFinance));

        LinearLayout banks = group("Bancos");
        link(banks, R.drawable.ic_bank, "Apps dos bancos", "Qual app abrir em cada banco", () -> go(this::bankApps));
        EditText min = moneyField("Avisar quando o saldo ficar abaixo de", Core.plain(cfg.optLong("min")));
        page.addView(button("Salvar aviso", CARD, R.drawable.ic_check, () -> {
            put(cfg, "min", zero(cents(min)));
            save();
            haptic();
            toast("Salvo");
        }));

        LinearLayout backup = group("Backup");
        link(backup, R.drawable.ic_export, "Exportar backup", "Salva um arquivo JSON", () -> document(Intent.ACTION_CREATE_DOCUMENT, REQ_EXPORT));
        link(backup, R.drawable.ic_import, "Importar backup", "Substitui os dados atuais", () -> document(Intent.ACTION_OPEN_DOCUMENT, REQ_IMPORT));
        banner(R.drawable.ic_lock, "O arquivo de backup NÃO é criptografado e contém seus dados financeiros. Guarde em lugar seguro. Credenciais não vão nele.", Ui.WARN, null);

        LinearLayout look = group("Aparência");
        toggle(look, R.drawable.ic_nfc, "Vibração", "Toque curto nas ações", "haptic", true);
        toggle(look, R.drawable.ic_palette, "Animações", "Desligue para reduzir movimento", "anim", true);

        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        setting(group("Sobre"), R.drawable.ic_info, "Parcelaí Pessoal " + version, "Não move dinheiro. Sem anúncios nem rastreadores.");

        section("Zona de perigo");
        page.addView(button("Apagar todos os dados", 0xFF7F1D1D, R.drawable.ic_trash, () -> go(this::wipeScreen)));
    }

    private void wipeScreen() {
        title("Apagar tudo");
        banner(R.drawable.ic_alert, "Bancos, cartões, cofrinhos, histórico e credenciais serão apagados deste celular. Não dá para desfazer.", Ui.DANGER, null);
        add("Manter meus dados", this::back);
        Button wipe = button("Apagar todos os dados", 0xFF7F1D1D, R.drawable.ic_trash, () ->
                confirm("Apagar TUDO? Tem certeza mesmo?", () -> {
                    generation++;
                    Store.deletePluggy(this);
                    pluggy = emptyPluggy();
                    try { data = Store.empty(); } catch (JSONException e) { throw new IllegalArgumentException(e.getMessage()); }
                    save();
                    tabTo(0);
                }));
        page.addView(wipe);
        ((LinearLayout.LayoutParams) wipe.getLayoutParams()).topMargin = dp(48);
    }

    private void document(String action, int req) {
        Intent i = new Intent(action).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(req == REQ_EXPORT ? "application/json" : "*/*");
        if (req == REQ_EXPORT) i.putExtra(Intent.EXTRA_TITLE, "parcelai-backup-" + LocalDate.now() + ".json");
        startActivityForResult(i, req);
    }

    @Override public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req != REQ_SCAN) return;
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) scan();
        else toast("Sem permissão da câmera. Cole o código em vez de escanear.");
    }

    @Override protected void onActivityResult(int req, int res, Intent i) {
        if (req == REQ_UNLOCK) { prompting = false; if (res == RESULT_OK) opened(); return; }
        if (res != RESULT_OK || i == null || data == null) return;
        if (req == REQ_SCAN) {
            draftDest = i.getStringExtra("qr");
            render();
            try {
                Core.Pix p = Core.parseBrCode(draftDest);
                if (p.value != null) {
                    String code = draftDest, who = !p.name.isEmpty() ? p.name : !p.key.isEmpty() ? p.key : "Cobrança por QR Code";
                    long v = p.value;
                    draftCode = code;
                    draftDesc = "";
                    haptic();
                    go(() -> origins(code, who, v));
                }
            } catch (IllegalArgumentException e) { toast(e.getMessage()); }
            return;
        }
        Uri uri = i.getData();
        try {
            if (req == REQ_EXPORT) {
                try (OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                    o.write(data.toString(2).getBytes(StandardCharsets.UTF_8));
                }
                toast("Backup salvo");
            } else {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) {
                        b.write(buf, 0, n);
                        if (b.size() > 5_000_000) throw new IllegalArgumentException("Arquivo grande demais");
                    }
                }
                JSONObject d = new JSONObject(b.toString("UTF-8"));
                for (String k : new String[]{"banks", "cards", "boxes", "history", "favs"}) {
                    JSONArray a = d.getJSONArray(k);
                    for (int n = 0; n < a.length(); n++) a.getJSONObject(n);
                }
                d.getJSONObject("cfg");
                JSONArray cards = d.getJSONArray("cards");
                for (int n = 0; n < cards.length(); n++) {
                    String date = cards.getJSONObject(n).optString("data");
                    if (!date.isEmpty()) LocalDate.parse(date);
                }
                confirm("Substituir TODOS os dados pelos do backup?", () -> {
                    generation++;
                    data = d;
                    save();
                    tabTo(0);
                });
            }
        } catch (Exception e) {
            toast("Falhou: arquivo inválido ou sem acesso");
        }
    }
}
