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
    private ScrollView scroll;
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
            if (Store.migrate(data)) Store.save(this, data);
            if (!new java.io.File(getFilesDir(), "dados.bin").exists()) Store.save(this, data);
        } catch (Exception e) {
            // Não sobrescreve o arquivo: melhor parar do que perder dados.
            TextView t = text("Não foi possível abrir seus dados. Nada foi apagado.\n\n" + e.getMessage(), 18, Color.WHITE);
            t.setBackgroundColor(BG);
            setContentView(t);
            return;
        }
        LinearLayout root = column();
        scroll = new ScrollView(this);
        page = column();
        page.setPadding(dp(16), dp(16), dp(16), dp(32));
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        nav = new LinearLayout(this);
        String[] tabs = {"Início", "Bancos", "Histórico", "Ajustes"};
        Runnable[] pages = {this::home, this::banks, this::history, this::settings};
        for (int i = 0; i < tabs.length; i++) {
            final Runnable r = pages[i];
            Button t = button(tabs[i], CARD, () -> { stack.clear(); go(r); });
            t.setTextSize(14);
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.addView(root);
        LinearLayout lock = column();
        lock.setBackgroundColor(BG);
        lock.setGravity(Gravity.CENTER);
        lock.setPadding(dp(32), 0, dp(32), 0);
        lock.setClickable(true);
        lock.addView(text("Parcelaí Pessoal", 28, Color.WHITE));
        lock.addView(button("Desbloquear", ACCENT, this::unlock));
        lockView = lock;
        frame.addView(lock);
        setContentView(frame);
        go(this::home);
        Reminder.schedule(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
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
        if (stack.size() > 1) { stack.remove(stack.size() - 1); render(); } else super.onBackPressed();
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
            d.setBounds(0, 0, dp(20), dp(20));
            b.setCompoundDrawables(d, null, null, null);
            b.setCompoundDrawablePadding(dp(8));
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

    private void go(Runnable r) { stack.add(r); render(); }
    private void back() { if (stack.size() > 1) stack.remove(stack.size() - 1); render(); }
    private void render() {
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        page.removeAllViews();
        stack.get(stack.size() - 1).run();
        scroll.scrollTo(0, 0);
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

    private void home() {
        title("Parcelaí Pessoal");
        long accounts = 0, boxes = 0, bills = 0, limit = 0;
        List<String> foreign = new ArrayList<>(), alerts = new ArrayList<>();
        long min = data.optJSONObject("cfg").optLong("min");
        for (JSONObject b : list("banks")) {
            if (!b.has("saldo")) continue;
            if (b.optString("moeda", "BRL").equals("BRL")) {
                accounts += b.optLong("saldo");
                if (b.optLong("saldo") < min) alerts.add("Saldo baixo em " + b.optString("nome") + ": " + balance(b));
            } else foreign.add(b.optString("nome") + ": " + balance(b));
        }
        for (JSONObject o : list("boxes")) boxes += o.optLong("valor");
        for (JSONObject c : list("cards")) {
            if (!credit(c)) continue;
            limit += avail(c);
            String name = c.optString("nome");
            if (c.optLong("limite") > 0 && c.optLong("usado") * 100 > c.optLong("limite") * 80) alerts.add(name + ": mais de 80% do limite usado");
            if (c.optLong("fatura") <= 0 || c.optString("data").isEmpty()) { bills += c.optLong("fatura"); continue; }
            LocalDate due = LocalDate.parse(c.optString("data"));
            if (YearMonth.from(due).compareTo(YearMonth.now()) <= 0) bills += c.optLong("fatura");
            long days = ChronoUnit.DAYS.between(LocalDate.now(), due);
            if (days < 0) alerts.add("Fatura VENCIDA: " + name + " (" + brl(c.optLong("fatura")) + ")");
            else if (days <= 7) alerts.add("Fatura " + name + (days == 0 ? " vence hoje" : " vence em " + days + " dia(s)") + ": " + brl(c.optLong("fatura")));
        }
        LinearLayout t = box(null);
        String[][] totals = {{"Total em contas", brl(accounts)}, {"Total em cofrinhos", brl(boxes)},
                {"Faturas do mês", brl(bills)}, {"Limite disponível", brl(limit)}};
        for (String[] x : totals) { t.addView(text(x[0], 15, MUTED)); t.addView(text(x[1], 26, Color.WHITE)); }
        for (String f : foreign) t.addView(text(f, 15, MUTED));
        for (String a : alerts) line("⚠ " + a, a.contains("VENCIDA") ? BAD : WARN);
        add(syncing ? "Sincronizando…" : "Sincronizar agora", () -> {
            if (configured()) sync();
            else go(this::openFinance);
        });
        add("Novo Pix", () -> {
            draftDest = draftValue = draftName = draftCity = draftDesc = "";
            draftType = 0;
            go(this::pix);
        });
        add("Pagar por aproximação", () -> go(this::tap));
        add("Adicionar banco/cartão", () -> { stack.clear(); go(this::banks); });
        section("Saldos");
        for (JSONObject b : list("banks")) {
            LinearLayout l = box(b.optString("cor", "#9CA3AF"));
            l.addView(text(b.optString("nome"), 18, Color.WHITE));
            l.addView(text(balance(b), 22, Color.WHITE));
            age(l, b);
            badge(l, b);
            l.setOnClickListener(v -> quickBalance(b));
        }
        line("Toque numa conta para atualizar o saldo.", MUTED);
    }

    private void age(LinearLayout l, JSONObject b) {
        if (!b.has("quando")) return;
        long days = (System.currentTimeMillis() - b.optLong("quando")) / 86_400_000L;
        l.addView(text("Atualizado " + when(b.optLong("quando")) + (days >= 3 ? " (há " + days + " dias)" : ""), 14, days >= 3 ? WARN : MUTED));
    }

    private void quickBalance(JSONObject b) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_PHONE);
        e.setText(input(b, "saldo"));
        new AlertDialog.Builder(this).setTitle("Saldo de " + b.optString("nome")).setView(e)
                .setPositiveButton("Salvar", (d, w) -> guard(() -> {
                    Long v = Core.parseMoney(s(e));
                    put(b, "saldo", v);
                    put(b, "quando", v == null ? null : System.currentTimeMillis());
                    save();
                    render();
                })).setNegativeButton("Cancelar", null).show();
    }

    // ---------- bancos, cartões e cofrinhos ----------

    private void banks() {
        title("Bancos e cartões");
        add("+ Banco", () -> go(() -> bankForm(null)));
        add("+ Cartão", () -> go(() -> cardForm(null)));
        add("+ Cofrinho", () -> go(() -> boxForm(null)));
        for (JSONObject b : list("banks")) {
            String id = b.optString("id");
            LinearLayout l = box(b.optString("cor", "#9CA3AF"));
            l.addView(text(b.optString("nome") + " · " + b.optString("tipo"), 19, Color.WHITE));
            l.addView(text(balance(b), 18, Color.WHITE));
            age(l, b);
            badge(l, b);
            if (data.optJSONObject("tx") != null && data.optJSONObject("tx").has(id))
                l.addView(button("Ver extrato (30 dias)", 0xFF2A303B, () -> go(() -> statement(b))));
            l.addView(button("Editar conta", 0xFF2A303B, () -> go(() -> bankForm(b))));
            for (JSONObject c : list("cards")) {
                if (!c.optString("bank").equals(id)) continue;
                String flags = (c.optBoolean("wallet") ? " · na carteira" : "") + (c.optBoolean("padrao") ? " · padrão" : "");
                l.addView(text("💳 " + c.optString("nome") + " " + c.optString("bandeira")
                        + (c.optString("final").isEmpty() ? "" : " •••• " + c.optString("final")) + flags, 17, Color.WHITE));
                if (credit(c)) {
                    l.addView(text("Disponível " + brl(avail(c)) + " de " + brl(c.optLong("limite")) + "\nFatura " + brl(c.optLong("fatura"))
                            + (c.optString("data").isEmpty() ? "" : " · vence " + LocalDate.parse(c.optString("data")).format(Core.BR)), 15, MUTED));
                    bar(l, c.optLong("usado"), c.optLong("limite"));
                    if (b.optBoolean("auto")) l.addView(text(manualFields(c), 14, MUTED));
                    if (c.optLong("fatura") > 0) l.addView(button("Marcar fatura como paga", 0xFF2A303B, () ->
                            confirm("Fatura de " + brl(c.optLong("fatura")) + " já foi paga? O limite será liberado.", () -> {
                                put(c, "usado", Math.max(0, c.optLong("usado") - c.optLong("fatura")));
                                put(c, "paga", c.optString("data"));
                                put(c, "fatura", 0L);
                                put(c, "data", null);
                                save();
                                render();
                            })));
                }
                l.addView(button("Editar cartão", 0xFF2A303B, () -> go(() -> cardForm(c))));
            }
            for (JSONObject o : list("boxes")) {
                if (!o.optString("bank").equals(id)) continue;
                l.addView(text("🐷 " + o.optString("nome") + (o.optBoolean("fgc") ? " · com FGC" : " · SEM FGC")
                        + (o.has("cdi") ? " · " + o.optInt("cdi") + "% do CDI" : ""), 17, Color.WHITE));
                l.addView(text((o.has("valor") ? brl(o.optLong("valor")) : "valor não informado")
                        + (o.optLong("meta") > 0 ? " de " + brl(o.optLong("meta")) : ""), 15, MUTED));
                if (o.optLong("meta") > 0) bar(l, o.optLong("valor"), o.optLong("meta"));
                l.addView(button("Editar cofrinho", 0xFF2A303B, () -> go(() -> boxForm(o))));
            }
        }
    }

    private void bankForm(JSONObject old) {
        JSONObject b = old == null ? new JSONObject() : old;
        title(old == null ? "Novo banco" : "Editar banco");
        EditText name = field("Nome do banco", b.optString("nome"), false);
        List<String> types = Arrays.asList("Corrente", "Pagamento", "Multimoeda", "Investimento");
        Picker type = select("Tipo de conta", types, types.indexOf(b.optString("tipo")));
        EditText saldo = field("Saldo atual (vazio = não informado)", input(b, "saldo"), true);
        EditText cur = field("Moeda (BRL, USD, EUR...)", b.optString("moeda", "BRL"), false);
        List<String> colors = Arrays.asList("Azul", "Roxo", "Cinza", "Verde", "Laranja", "Vermelho");
        List<String> hex = Arrays.asList("#00A8E8", "#7C3AED", "#9CA3AF", "#22C55E", "#F97316", "#EF4444");
        Picker color = select("Cor", colors, hex.indexOf(b.optString("cor")));
        add("Salvar", () -> {
            if (s(name).isEmpty()) throw new IllegalArgumentException("Informe o nome");
            String code = s(cur).toUpperCase(Locale.ROOT);
            if (!code.matches("[A-Z]{3}")) throw new IllegalArgumentException("Moeda com 3 letras, ex.: BRL");
            Long v = Core.parseMoney(s(saldo));
            if (!Objects.equals(v, b.has("saldo") ? b.optLong("saldo") : null)) put(b, "quando", v == null ? null : System.currentTimeMillis());
            put(b, "saldo", v);
            put(b, "nome", s(name));
            put(b, "tipo", type.getSelectedItem());
            put(b, "moeda", code);
            put(b, "cor", hex.get(color.getSelectedItemPosition()));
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
        EditText limit = field("Limite total", input(c, "limite"), true);
        EditText used = field("Limite usado", input(c, "usado"), true);
        EditText bill = field("Fatura atual", input(c, "fatura"), true);
        EditText close = field("Dia de fechamento", c.optInt("fecha") > 0 ? "" + c.optInt("fecha") : "", true);
        EditText due = field("Dia de vencimento", c.optInt("venc") > 0 ? "" + c.optInt("venc") : "", true);
        EditText date = field("Vencimento desta fatura (dd/mm/aaaa, opcional)",
                c.optString("data").isEmpty() ? "" : LocalDate.parse(c.optString("data")).format(Core.BR), false);
        EditText rate = field("Juros do Pix no cartão (% ao mês)", c.has("taxa") ? String.valueOf(c.optDouble("taxa")).replace('.', ',') : "", true);
        Switch wallet = check("Está na carteira do celular (Google Wallet)", c.optBoolean("wallet"));
        Switch std = check("É o padrão de aproximação", c.optBoolean("padrao"));
        add("Salvar", () -> {
            if (s(name).isEmpty()) throw new IllegalArgumentException("Informe o apelido");
            if (!s(last).isEmpty() && !s(last).matches("\\d{4}")) throw new IllegalArgumentException("Informe exatamente 4 dígitos");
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
        EditText value = field("Valor guardado", input(o, "valor"), true);
        EditText goal = field("Meta", input(o, "meta"), true);
        EditText cdi = field("Rendimento (% do CDI)", o.has("cdi") ? "" + o.optInt("cdi") : "", true);
        Switch fgc = check("Tem cobertura do FGC", o.optBoolean("fgc"));
        add("Salvar", () -> {
            if (s(name).isEmpty()) throw new IllegalArgumentException("Informe o nome");
            if (!s(cdi).isEmpty() && !s(cdi).matches("\\d{1,4}")) throw new IllegalArgumentException("CDI: só o número, ex.: 100");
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
        l.addView(text(auto ? "● Automático (Pluggy)" : "○ Manual", 14, auto ? 0xFF34D399 : MUTED));
        if (!b.optString("pluggy").isEmpty()) {
            try { l.addView(text("Banco lido pela Pluggy " + when(Instant.parse(b.optString("pluggy")).toEpochMilli()), 13, MUTED)); }
            catch (java.time.format.DateTimeParseException ignored) { }
        }
        if (!b.optString("erro").isEmpty()) l.addView(text("⚠ " + b.optString("erro"), 15, BAD));
    }

    private static String manualFields(JSONObject c) {
        String auto = String.valueOf(c.optJSONArray("auto"));
        List<String> m = new ArrayList<>();
        if (!auto.contains("\"limite\"")) m.add("limite");
        if (!auto.contains("\"usado\"")) m.add("limite usado");
        if (!auto.contains("\"fatura\"")) m.add("fatura");
        return m.isEmpty() ? "Limite e fatura automáticos" : "Manual: " + String.join(", ", m);
    }

    private void statement(JSONObject b) {
        title("Extrato · " + b.optString("nome"));
        JSONArray a = data.optJSONObject("tx") == null ? null : data.optJSONObject("tx").optJSONArray(b.optString("id"));
        if (a == null || a.length() == 0) line("Nenhum lançamento nos últimos 30 dias.", MUTED);
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            LinearLayout l = box(null);
            l.addView(text((t.optBoolean("entrada") ? "+ " : "- ") + Core.money(t.optLong("valor"), t.optString("moeda")), 18, Color.WHITE));
            l.addView(text(LocalDate.parse(t.optString("data")).format(Core.BR) + (t.optBoolean("cartao") ? " · cartão" : "")
                    + "\n" + t.optString("desc"), 15, MUTED));
        }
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
                toast("Sincronização terminada");
            });
        }).start();
    }

    private void forgetAuto(String bankId) {
        JSONObject b = find("banks", bankId);
        if (b != null) for (String k : new String[]{"auto", "sync", "pluggy", "erro"}) b.remove(k);
        for (JSONObject c : list("cards"))
            if (c.optString("bank").equals(bankId)) { c.remove("auto"); c.remove("pluggy"); c.remove("paga"); }
    }

    private void openFinance() {
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        title("Open Finance (Pluggy)");
        line("Somente leitura: o app não move dinheiro, não faz Pix pela API e não paga fatura. Nunca peça nem digite senha de banco aqui.", WARN);
        section("Passo a passo");
        line("1. Abra passport.pluggy.ai e crie sua conta.\n"
                + "2. Conecte cada banco, autorizando no app do próprio banco.\n"
                + "3. Entre em Acesso via API, ative e marque as conexões.\n"
                + "4. Copie o Client ID e o Client Secret (o Secret aparece uma vez só).\n"
                + "5. Em cada conexão disponível na API, copie o itemId.\n"
                + "6. Cole abaixo e toque em Sincronizar agora.", Color.WHITE);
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
            l.addView(text(it.optString("nome") + " → " + bankName(it.optString("bank")), 18, Color.WHITE));
            JSONObject b = find("banks", it.optString("bank"));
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
            if (s(name).isEmpty()) throw new IllegalArgumentException("Informe o apelido");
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
            stack.clear();
            go(this::home);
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
        LinearLayout l = box("#FBBF24");
        l.addView(text("O Parcelaí PREPARA o pagamento; quem executa é o banco. Confira recebedor e valor e confirme no app do banco.", 18, WARN));
    }

    private void pix() {
        title("Novo Pix");
        notice();
        JSONArray favs = data.optJSONArray("favs");
        for (int i = 0; i < favs.length(); i++) {
            final int index = i;
            JSONObject f = favs.optJSONObject(i);
            Button b = button("★ " + f.optString("nome"), 0xFF2A303B, () -> {
                draftDest = f.optString("dest");
                draftName = f.optString("recebedor");
                draftCity = f.optString("cidade");
                draftType = Math.max(0, KEY_TYPES.indexOf(f.optString("tipo")));
                render();
            });
            b.setOnLongClickListener(v -> {
                confirm("Remover o recebedor " + f.optString("nome") + "?", () -> { favs.remove(index); save(); render(); });
                return true;
            });
            page.addView(b);
        }
        EditText dest = field("Chave Pix ou código copia e cola", draftDest, false);
        Picker type = select("Tipo de chave", KEY_TYPES, draftType);
        EditText value = field("Valor (vazio se o código já tiver)", draftValue, true);
        EditText name = field("Nome do recebedor (opcional)", draftName, false);
        EditText city = field("Cidade do recebedor (opcional)", draftCity, false);
        EditText desc = field("Descrição curta (opcional)", draftDesc, false);
        line("Tipo, nome, cidade e descrição valem só para chave digitada. Código pronto é usado sem alteração.", MUTED);
        Runnable keep = () -> {
            draftDest = s(dest); draftValue = s(value); draftName = s(name); draftCity = s(city); draftDesc = s(desc);
            draftType = type.getSelectedItemPosition();
        };
        add("Continuar", () -> {
            keep.run();
            String d = draftDest;
            if (d.isEmpty()) throw new IllegalArgumentException("Informe o destino");
            if (d.startsWith("000201")) {
                Core.Pix p = Core.parseBrCode(d);
                Long v = p.value != null ? p.value : cents(value);
                if (v == null || v <= 0) throw new IllegalArgumentException("O código não traz valor: informe o valor");
                String who = !p.name.isEmpty() ? p.name + (p.key.isEmpty() ? "" : " (" + p.key + ")")
                        : !p.key.isEmpty() ? p.key : "Cobrança por QR Code";
                draftCode = d; // exatamente como recebido
                draftDesc = "";
                String note = p.value == null ? "Este código não traz o valor: digite " + brl(v) + " no app do banco."
                        : !draftValue.isEmpty() && !p.value.equals(cents(value)) ? "Vale o valor do código, não o que você digitou." : null;
                if (note != null) toast(note);
                go(() -> origins(d, who, v));
                return;
            }
            Long v = cents(value);
            if (v == null || v <= 0) throw new IllegalArgumentException("Informe o valor");
            Core.Key k = Core.key(d, KEY_TYPES.get(draftType));
            String code = Core.brCode(k.value, v, draftName, draftCity, draftDesc);
            String who = draftName.isEmpty() ? k.value : draftName + " (" + k.value + ")";
            Runnable next = () -> { draftCode = code; go(() -> origins(d, who, v)); };
            if (k.warning == null) next.run();
            else confirm(k.warning + " Continuar mesmo assim com " + k.value + "?", next);
        });
        add("Colar", () -> {
            ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
            if (c != null && c.getItemCount() > 0) dest.setText(String.valueOf(c.getItemAt(0).coerceToText(this)).trim());
        });
        add("Escanear QR Code", () -> {
            keep.run();
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_SCAN);
            else scan();
        });
        page.addView(button("Salvar recebedor", 0xFF2A303B, () -> {
            keep.run();
            if (draftDest.isEmpty()) throw new IllegalArgumentException("Informe a chave antes");
            favorite(draftName.isEmpty() ? "" : draftName, draftDest);
        }));
        line("Segure um recebedor salvo para remover.", MUTED);
    }

    private void scan() { startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN); }

    private void origins(String dest, String who, long v) {
        title("De onde sai?");
        line("Para: " + who, Color.WHITE);
        line("Valor: " + brl(v), Color.WHITE);
        List<JSONObject> accounts = new ArrayList<>();
        for (JSONObject b : list("banks")) if (b.optString("moeda", "BRL").equals("BRL")) accounts.add(b);
        accounts.sort((a, b) -> Long.compare(b.has("saldo") ? b.optLong("saldo") : Long.MIN_VALUE, a.has("saldo") ? a.optLong("saldo") : Long.MIN_VALUE));
        section("Saldo em conta");
        boolean recommended = false;
        for (JSONObject b : accounts) {
            boolean ok = b.has("saldo") && b.optLong("saldo") >= v;
            String label = b.optString("nome") + " — " + balance(b);
            if (ok && !recommended) { label = "✓ Recomendado: " + label; recommended = true; }
            page.addView(button(label, ok ? ACCENT : CARD, () -> summary(dest, who, v, b, null, 1, v)));
        }
        if (!recommended) line("Nenhuma conta com saldo informado suficiente.", WARN);
        section("Cartão de crédito (tem juros)");
        for (JSONObject c : list("cards")) {
            if (!credit(c)) continue;
            page.addView(button(c.optString("nome") + " — livre " + brl(avail(c)), CARD, () -> go(() -> installments(dest, who, v, c))));
        }
    }

    private void installments(String dest, String who, long v, JSONObject c) {
        title("Simulação: " + c.optString("nome"));
        EditText rate = field("Juros (% ao mês)", String.valueOf(c.optDouble("taxa", 0)).replace('.', ','), true);
        add("Atualizar taxa", () -> {
            double t;
            try { t = Double.parseDouble(s(rate).replace(',', '.')); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("Juros inválido"); }
            if (!(t >= 0 && t <= 100)) throw new IllegalArgumentException("Juros inválido");
            put(c, "taxa", t);
            save();
            render();
        });
        double t = c.optDouble("taxa", 0);
        if (t == 0) line("Taxa 0: confira no app do banco a taxa real. Pix no cartão costuma ter juros e IOF.", WARN);
        for (int n = 1; n <= 12; n++) {
            final int parts = n;
            long each = Core.installment(v, t, n), total = t == 0 ? v : each * n;
            boolean fits = total <= avail(c);
            page.addView(button(n + "x de " + brl(each) + " = " + brl(total) + (fits ? "" : " (sem limite)"), fits ? ACCENT : CARD, () -> {
                if (!fits) throw new IllegalArgumentException("Limite insuficiente");
                summary(dest, who, v, find("banks", c.optString("bank")), c, parts, total);
            }));
        }
    }

    private void summary(String dest, String who, long v, JSONObject bank, JSONObject card, int parts, long total) {
        String bankName = bank.optString("nome");
        String origin = card == null ? bankName + " (saldo)" : card.optString("nome") + " em " + parts + "x (total " + brl(total) + ")";
        go(() -> {
            title("Resumo");
            line("Destino: " + who, Color.WHITE);
            line("Valor: " + brl(v), Color.WHITE);
            line("Origem: " + origin, Color.WHITE);
            notice();
            if (!draftDesc.isEmpty()) line("Descrição: " + draftDesc, Color.WHITE);
            add("Pagar com " + bankName, () -> {
                JSONObject h = new JSONObject();
                put(h, "id", Store.id()); put(h, "tipo", "pix"); put(h, "quando", System.currentTimeMillis());
                put(h, "dest", who); put(h, "codigo", dest); put(h, "payload", draftCode); put(h, "desc", draftDesc);
                put(h, "valor", v); put(h, "total", total); put(h, "parcelas", parts);
                put(h, "bank", bank.optString("id")); put(h, "card", card == null ? null : card.optString("id")); put(h, "origem", origin);
                data.optJSONArray("history").put(h);
                save();
                copy(draftCode);
                toast("Código Pix copiado. Cole em Pix copia e cola no app do banco");
                pendingId = h.optString("id");
                wentToBank = false;
                stack.clear();
                go(this::home);
                go(this::history);
                open(appOf(bank), bankName);
            });
            line("Código que será copiado:", MUTED);
            TextView code = text(draftCode, 13, MUTED);
            code.setTextIsSelectable(true);
            page.addView(code);
            add("Copiar valor", () -> copy(Core.plain(v)));
            add("Salvar destino nos favoritos", () -> favorite(who, dest));
        });
    }

    private void favorite(String name, String dest) {
        for (JSONObject f : list("favs")) if (f.optString("dest").equals(dest)) { toast("Já está nos favoritos"); return; }
        EditText e = new EditText(this);
        e.setText(name);
        new AlertDialog.Builder(this).setTitle("Nome do favorito").setView(e).setPositiveButton("Salvar", (d, w) -> {
            JSONObject f = new JSONObject();
            if (s(e).isEmpty()) { toast("Informe um apelido"); return; }
            put(f, "nome", s(e)); put(f, "dest", dest);
            put(f, "recebedor", draftName); put(f, "cidade", draftCity); put(f, "tipo", KEY_TYPES.get(draftType));
            data.optJSONArray("favs").put(f);
            save();
        }).setNegativeButton("Cancelar", null).show();
    }

    private void copy(String s) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Pix", s));
        toast("Copiado");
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
        new AlertDialog.Builder(this).setMessage("Você pagou o Pix de " + brl(h.optLong("valor")) + " no banco?")
                .setPositiveButton("Sim, pagou", (d, w) -> markPaid(h))
                .setNegativeButton("Ainda não", null).show();
    }

    private void markPaid(JSONObject h) {
        new AlertDialog.Builder(this).setMessage("Descontar " + brl(h.optLong("total")) + " do saldo/limite no app também?")
                .setPositiveButton("Sim, descontar", (d, w) -> { put(h, "enviado", true); apply(h, 1); save(); render(); })
                .setNeutralButton("Só marcar", (d, w) -> { put(h, "enviado", true); save(); render(); })
                .setNegativeButton("Cancelar", null).show();
    }

    private void open(String pkg, String name) {
        Intent i = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) toast("App de " + name + " não encontrado. Abra manualmente; os dados continuam copiados.");
        else startActivity(i);
    }

    // ---------- aproximação ----------

    private void tap() {
        title("Pagar por aproximação");
        EditText value = field("Valor da compra (opcional)", draftValue = "", true);
        add("Recomendar cartão", () -> {
            long v = zero(cents(value));
            go(() -> recommend(v));
        });
        add("Abrir carteira", this::wallet);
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
            line("Nenhum cartão de crédito com limite suficiente.", WARN);
            for (JSONObject c : list("cards")) {
                JSONObject b = find("banks", c.optString("bank"));
                if (!credit(c) && b != null && b.optLong("saldo") >= v) ok.add(c);
            }
        }
        for (int i = 0; i < ok.size(); i++) {
            JSONObject c = ok.get(i);
            LinearLayout l = box(i == 0 ? "#22C55E" : null);
            l.addView(text((i == 0 ? "✓ Use este cartão: " : "") + c.optString("nome")
                    + (c.optString("final").isEmpty() ? "" : " •••• " + c.optString("final")), 20, Color.WHITE));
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
                toast("Compra registrada. Desfaça no Histórico se precisar.");
                stack.clear();
                go(this::home);
                go(this::history);
            }));
        }
        line("Na carteira, selecione o cartão indicado. O Android não deixa este app escolher o cartão.", WARN);
        add("Abrir carteira", this::wallet);
    }

    /** sign = 1 aplica o gasto nos saldos/limites, -1 desfaz. */
    private void apply(JSONObject h, int sign) {
        JSONObject c = find("cards", h.optString("card"));
        if (c != null && credit(c)) {
            long total = h.optLong("total"), part = total / Math.max(1, h.optInt("parcelas", 1));
            put(c, "usado", Math.max(0, c.optLong("usado") + sign * total));
            put(c, "fatura", Math.max(0, c.optLong("fatura") + sign * part));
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

    private Spinner filter(String label, List<String> options, String current, java.util.function.Consumer<String> set) {
        Spinner s = select(label, options, options.indexOf(current));
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                String chosen = options.get(pos);
                String shown = options.contains(current) ? current : options.get(0);
                if (!chosen.equals(shown)) { set.accept(chosen); render(); }
            }
            public void onNothingSelected(AdapterView<?> a) { }
        });
        return s;
    }

    private void history() {
        title("Histórico");
        List<JSONObject> all = list("history");
        Collections.reverse(all);
        List<String> months = new ArrayList<>(Collections.singletonList("Todos")), origins = new ArrayList<>(Collections.singletonList("Todos"));
        for (JSONObject h : all) if (!months.contains(month(h))) months.add(month(h));
        for (JSONObject b : list("banks")) origins.add(b.optString("nome"));
        for (JSONObject c : list("cards")) origins.add("Cartão: " + c.optString("nome"));
        filter("Mês", months, filterMonth, x -> filterMonth = x);
        filter("Banco ou cartão", origins, filterBank, x -> filterBank = x);

        String now = YearMonth.now().format(java.time.format.DateTimeFormatter.ofPattern("MM/yyyy"));
        section("Gasto este mês por cartão");
        for (JSONObject c : list("cards")) {
            long sum = 0;
            for (JSONObject h : all)
                if (h.optString("card").equals(c.optString("id")) && month(h).equals(now) && h.optBoolean("aplicado")) sum += h.optLong("total");
            line(c.optString("nome") + ": " + brl(sum), MUTED);
        }
        section("Lançamentos");
        for (JSONObject h : all) {
            if (!filterMonth.equals("Todos") && !month(h).equals(filterMonth)) continue;
            JSONObject c = find("cards", h.optString("card"));
            if (!filterBank.equals("Todos") && !filterBank.equals(bankName(h.optString("bank")))
                    && !(c != null && filterBank.equals("Cartão: " + c.optString("nome")))) continue;
            boolean isPix = h.optString("tipo").equals("pix");
            LinearLayout l = box(null);
            String status = isPix ? (h.optBoolean("enviado") ? "Pago" : "Preparado") : (h.optBoolean("aplicado") ? "Registrado" : "Desfeito");
            l.addView(text(brl(h.optLong("valor")) + " · " + h.optString("dest"), 18, Color.WHITE));
            l.addView(text(new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", new Locale("pt", "BR")).format(new Date(h.optLong("quando")))
                    + "\n" + h.optString("origem") + " · " + status, 15, MUTED));
            if (isPix) {
                if (!h.optBoolean("enviado")) l.addView(button("Marcar como pago", ACCENT, () -> markPaid(h)));
                l.addView(button("Repetir este Pix", 0xFF2A303B, () -> {
                    draftDest = h.optString("codigo"); draftValue = Core.plain(h.optLong("valor"));
                    draftName = draftCity = ""; draftDesc = h.optString("desc"); draftType = 0;
                    go(this::pix);
                }));
            }
            if (h.optBoolean("aplicado")) l.addView(button("Desfazer lançamento", 0xFF2A303B, () ->
                    confirm("Devolver o valor ao saldo/limite?", () -> {
                        apply(h, -1);
                        if (isPix) put(h, "enviado", false);
                        save();
                        render();
                    })));
        }
        if (all.isEmpty()) line("Nada por aqui ainda.", MUTED);
    }

    // ---------- ajustes e backup ----------

    private void settings() {
        title("Ajustes");
        JSONObject cfg = data.optJSONObject("cfg");
        Switch lock = check("Pedir biometria/PIN ao abrir", cfg.optBoolean("lock", true));
        if (!getSystemService(KeyguardManager.class).isDeviceSecure())
            line("Seu celular não tem bloqueio de tela, então a trava não funciona. Ative um PIN no Android.", BAD);
        EditText min = field("Avisar quando o saldo ficar abaixo de", Core.plain(cfg.optLong("min")), true);
        add("Salvar", () -> {
            put(cfg, "min", zero(cents(min)));
            put(cfg, "lock", lock.isChecked());
            save();
            toast("Salvo");
        });
        add("Open Finance (Pluggy)", () -> go(this::openFinance));
        add("Apps dos bancos", () -> go(this::bankApps));
        section("Backup");
        line("O arquivo JSON NÃO é criptografado e contém seus dados financeiros. Guarde em lugar seguro.", WARN);
        add("Exportar backup", () -> document(Intent.ACTION_CREATE_DOCUMENT, REQ_EXPORT));
        add("Importar backup", () -> document(Intent.ACTION_OPEN_DOCUMENT, REQ_IMPORT));
        page.addView(button("Apagar todos os dados", 0xFF7F1D1D, () -> confirm("Apagar TUDO? Não dá para desfazer.", () ->
                confirm("Tem certeza mesmo?", () -> {
                    generation++;
                    Store.deletePluggy(this);
                    pluggy = emptyPluggy();
                    try { data = Store.empty(); } catch (JSONException e) { throw new IllegalArgumentException(e.getMessage()); }
                    save();
                    stack.clear();
                    go(this::home);
                }))));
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
                    stack.clear();
                    go(this::home);
                });
            }
        } catch (Exception e) {
            toast("Falhou: arquivo inválido ou sem acesso");
        }
    }
}
