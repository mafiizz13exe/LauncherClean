package com.mafiizz.planilha;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

public class MainActivity extends Activity implements GridView.Listener {
    private static final int REQ_OPEN = 1, REQ_CREATE = 2, REQ_PERM = 3;
    private static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final int GREEN = 0xFF217346, GREEN_DARK = 0xFF185C37;

    private static final class Change {
        Sheet s;
        int r, c;
        Cell before, after;
    }

    private static final class Edit {
        final ArrayList<Change> list = new ArrayList<>();
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private View loading;
    private TextView loadingText;

    private Workbook wb;
    private Sheet cur;
    private GridView grid;
    private LinearLayout editorView, tabs;
    private TextView title, cellLabel, searchCount;
    private EditText formulaEdit, searchEdit;
    private ImageView okBtn, cancelBtn, undoBtn, redoBtn;
    private View searchBar;
    private HorizontalScrollView tabScroll;

    private boolean editing, suppress;
    private int editR, editC;
    private final ArrayList<Edit> undoStack = new ArrayList<>();
    private final ArrayList<Edit> redoStack = new ArrayList<>();
    private Cell clipCell;
    private int clipR, clipC;
    private String clipText;
    private long[] matches;
    private String matchesFor = "";
    private Uri pendingUri;
    private boolean pendingClose;

    // ================================================================ ciclo de vida

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN_DARK);
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFFFFFFFF);
        setContentView(root);
        buildLoading();
        if (!handleIntent(getIntent())) showHome();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private boolean handleIntent(Intent i) {
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            openUri(i.getData());
            return true;
        }
        return false;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (wb != null) wb.close();
    }

    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        if (editing) { cancelEdit(); return; }
        if (wb != null) { goBack(); return; }
        super.onBackPressed();
    }

    // ================================================================ utilidades de UI

    private int dp(float v) { return Util.dp(this, v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void showError(String title, String msg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    private void buildLoading() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0x88000000);
        f.setClickable(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(24), dp(28), dp(24));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(dp(16));
        box.setBackground(g);
        box.addView(new ProgressBar(this));
        loadingText = new TextView(this);
        loadingText.setTextColor(0xFF202124);
        loadingText.setTextSize(15);
        loadingText.setPadding(0, dp(12), 0, 0);
        box.addView(loadingText);
        f.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        f.setVisibility(View.GONE);
        loading = f;
    }

    private void showLoading(String msg) {
        loadingText.setText(msg);
        loading.setVisibility(View.VISIBLE);
    }

    private void hideLoading() { loading.setVisibility(View.GONE); }

    private void setContent(View v) {
        root.removeAllViews();
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(loading, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private ImageView icon(int res, int tint, View.OnClickListener l) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(tint);
        iv.setPadding(dp(12), dp(12), dp(12), dp(12));
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            iv.setBackgroundResource(tv.resourceId);
        }
        iv.setOnClickListener(l);
        return iv;
    }

    private TextView button(String text, boolean primary, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(primary ? 0xFFFFFFFF : GREEN);
        t.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        if (primary) {
            g.setColor(GREEN);
        } else {
            g.setColor(0xFFFFFFFF);
            g.setStroke(dp(2), GREEN);
        }
        t.setBackground(g);
        t.setClickable(true);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        t.setLayoutParams(lp);
        return t;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View v = getCurrentFocus();
        if (imm != null) imm.hideSoftInputFromWindow(v != null ? v.getWindowToken() : root.getWindowToken(), 0);
        if (editorView != null) editorView.requestFocus();
    }

    private void showKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
    }

    // ================================================================ tela inicial

    private void showHome() {
        closeWorkbook();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFFF3F4F6);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(GREEN);
        head.setPadding(dp(24), dp(48), dp(24), dp(28));
        TextView t = new TextView(this);
        t.setText("Planilha");
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(32);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t);
        TextView st = new TextView(this);
        st.setText("Abra, veja e edite arquivos .xlsx");
        st.setTextColor(0xCCFFFFFF);
        st.setTextSize(15);
        head.addView(st);
        page.addView(head);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), dp(20));
        body.addView(button("Abrir planilha", true, new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        }));
        body.addView(button("Nova planilha", false, new View.OnClickListener() {
            @Override public void onClick(View v) { newWorkbook(); }
        }));

        ArrayList<String[]> rec = loadRecents();
        if (!rec.isEmpty()) {
            TextView lab = new TextView(this);
            lab.setText("Recentes");
            lab.setTextColor(0xFF5F6368);
            lab.setTextSize(14);
            lab.setTypeface(Typeface.DEFAULT_BOLD);
            lab.setPadding(dp(4), dp(24), 0, dp(6));
            body.addView(lab);
            for (final String[] r : rec) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(14), dp(14), dp(14));
                GradientDrawable g = new GradientDrawable();
                g.setColor(0xFFFFFFFF);
                g.setCornerRadius(dp(12));
                row.setBackground(g);
                ImageView ic = new ImageView(this);
                ic.setImageResource(R.drawable.ic_folder);
                ic.setColorFilter(GREEN);
                row.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
                TextView nm = new TextView(this);
                nm.setText(r[1]);
                nm.setTextColor(0xFF202124);
                nm.setTextSize(16);
                nm.setSingleLine(true);
                nm.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                nl.leftMargin = dp(14);
                row.addView(nm, nl);
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openUri(Uri.parse(r[0])); }
                });
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rl.topMargin = dp(8);
                body.addView(row, rl);
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        page.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContent(page);
    }

    private ArrayList<String[]> loadRecents() {
        ArrayList<String[]> out = new ArrayList<>();
        String s = getSharedPreferences("planilha", MODE_PRIVATE).getString("recents", "");
        for (String line : s.split("\n")) {
            String[] p = line.split("\t");
            if (p.length == 2 && !p[0].isEmpty()) out.add(p);
        }
        return out;
    }

    private void saveRecents(ArrayList<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] p : list) sb.append(p[0]).append('\t').append(p[1]).append('\n');
        getSharedPreferences("planilha", MODE_PRIVATE).edit().putString("recents", sb.toString()).apply();
    }

    private void addRecent(Uri uri, String name) {
        ArrayList<String[]> list = loadRecents();
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i)[0].equals(uri.toString())) list.remove(i);
        list.add(0, new String[]{uri.toString(), name.replace('\t', ' ').replace('\n', ' ')});
        while (list.size() > 8) list.remove(list.size() - 1);
        saveRecents(list);
    }

    private void removeRecent(Uri uri) {
        ArrayList<String[]> list = loadRecents();
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i)[0].equals(uri.toString())) list.remove(i);
        saveRecents(list);
    }

    // ================================================================ abrir / criar

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{MIME, "application/octet-stream", "application/zip"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (RuntimeException e) {
            showError("Erro", "Não foi possível abrir o seletor de arquivos.");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) {
            pendingClose = false;
            return;
        }
        Uri uri = data.getData();
        takePersist(uri, data.getFlags());
        if (req == REQ_OPEN) {
            openUri(uri);
        } else if (req == REQ_CREATE && wb != null) {
            wb.name = displayName(uri);
            doSave(uri, pendingClose);
            pendingClose = false;
        }
    }

    private void takePersist(Uri uri, int flags) {
        try {
            int f = flags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (f != 0) getContentResolver().takePersistableUriPermission(uri, f);
        } catch (RuntimeException ignored) {
        }
    }

    private String displayName(Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            Cursor c = null;
            try {
                c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (c != null && c.moveToFirst()) name = c.getString(0);
            } catch (RuntimeException ignored) {
            } finally {
                if (c != null) c.close();
            }
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = "planilha.xlsx";
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        return name;
    }

    private File copyToCache(Uri uri) throws IOException {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("Não foi possível ler o arquivo.");
        File f = new File(getCacheDir(), "aberto_" + System.currentTimeMillis() + ".xlsx");
        OutputStream out = new FileOutputStream(f);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
            out.close();
        }
        return f;
    }

    private void cleanupCache(File keep) {
        File[] files = getCacheDir().listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if ((n.startsWith("aberto_") || n.startsWith("novo_")) && !f.equals(keep)) f.delete();
        }
    }

    private Sheet firstVisible(Workbook w) {
        for (Sheet s : w.sheets) if (!s.hidden) return s;
        return w.sheets.get(0);
    }

    private String errMsg(Throwable t) {
        if (t instanceof OutOfMemoryError) return "O arquivo é grande demais para a memória deste aparelho.";
        String m = t.getMessage();
        return m != null && !m.isEmpty() ? m : t.toString();
    }

    private void openUri(final Uri uri) {
        pendingUri = uri;
        showLoading("Abrindo…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File f = copyToCache(uri);
                    final Workbook w = XlsxReader.open(f);
                    w.uri = uri;
                    w.name = displayName(uri);
                    final Sheet first = firstVisible(w);
                    w.ensureLoaded(first);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            showEditor(w, first);
                            if (!"file".equals(uri.getScheme())) addRecent(uri, w.name);
                        }
                    });
                } catch (final SecurityException se) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            onNoPermission(uri);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            removeRecent(uri);
                            showError("Não foi possível abrir", errMsg(t));
                            if (wb == null) showHome();
                        }
                    });
                }
            }
        }).start();
    }

    private void onNoPermission(Uri uri) {
        if (Build.VERSION.SDK_INT >= 23 && "file".equals(uri.getScheme())
                && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
            return;
        }
        removeRecent(uri);
        showError("Sem permissão", "O Android não deixou o app ler este arquivo. Abra-o pelo botão "
                + "\"Abrir planilha\".");
        if (wb == null) showHome();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_PERM && pendingUri != null) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) openUri(pendingUri);
            else {
                showError("Sem permissão", "Sem acesso aos arquivos não dá para abrir este arquivo. "
                        + "Use o botão \"Abrir planilha\".");
                if (wb == null) showHome();
            }
        }
    }

    private void newWorkbook() {
        showLoading("Criando…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File f = new File(getCacheDir(), "novo_" + System.currentTimeMillis() + ".xlsx");
                    XlsxWriter.createBlank(f);
                    final Workbook w = XlsxReader.open(f);
                    w.name = "Nova planilha.xlsx";
                    final Sheet first = firstVisible(w);
                    w.ensureLoaded(first);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            showEditor(w, first);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            showError("Erro", errMsg(t));
                        }
                    });
                }
            }
        }).start();
    }

    private void closeWorkbook() {
        if (wb != null) wb.close();
        wb = null;
        cur = null;
        editing = false;
        undoStack.clear();
        redoStack.clear();
        matches = null;
        editorView = null;
        grid = null;
    }

    // ================================================================ editor

    private void showEditor(Workbook w, Sheet first) {
        closeWorkbook();
        wb = w;
        cleanupCache(w.file);
        buildEditorUi();
        setContent(editorView);
        applySheet(first);
        updateTitle();
        updateUndoButtons();
    }

    private LinearLayout actionButton(int res, String label, View.OnClickListener l) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(0xFF3C4043);
        b.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setTextColor(0xFF3C4043);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = dp(6);
        b.addView(t, tl);
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
            b.setBackgroundResource(tv.resourceId);
        }
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private void buildEditorUi() {
        editorView = new LinearLayout(this);
        editorView.setOrientation(LinearLayout.VERTICAL);
        editorView.setBackgroundColor(0xFFFFFFFF);
        editorView.setFocusable(true);
        editorView.setFocusableInTouchMode(true);

        // barra superior
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(GREEN);
        top.setPadding(dp(4), 0, dp(4), 0);
        top.setElevation(dp(4));
        top.addView(icon(R.drawable.ic_back, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { goBack(); }
        }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        title = new TextView(this);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = dp(4);
        top.addView(title, tl);
        undoBtn = icon(R.drawable.ic_undo, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { undo(); }
        });
        redoBtn = icon(R.drawable.ic_redo, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { redo(); }
        });
        top.addView(undoBtn, new LinearLayout.LayoutParams(dp(44), dp(48)));
        top.addView(redoBtn, new LinearLayout.LayoutParams(dp(44), dp(48)));
        top.addView(icon(R.drawable.ic_search, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSearch(); }
        }), new LinearLayout.LayoutParams(dp(44), dp(48)));
        top.addView(icon(R.drawable.ic_save, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { save(false); }
        }), new LinearLayout.LayoutParams(dp(44), dp(48)));
        final ImageView more = icon(R.drawable.ic_more, 0xFFFFFFFF, null);
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(more); }
        });
        top.addView(more, new LinearLayout.LayoutParams(dp(44), dp(48)));
        editorView.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // busca
        LinearLayout sb = new LinearLayout(this);
        sb.setOrientation(LinearLayout.HORIZONTAL);
        sb.setGravity(Gravity.CENTER_VERTICAL);
        sb.setBackgroundColor(0xFFE6F4EA);
        sb.setPadding(dp(12), 0, dp(4), 0);
        searchEdit = new EditText(this);
        searchEdit.setHint("Buscar na aba");
        searchEdit.setSingleLine(true);
        searchEdit.setTextSize(15);
        searchEdit.setBackground(null);
        searchEdit.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEdit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                runSearch(1);
                return true;
            }
        });
        sb.addView(searchEdit, new LinearLayout.LayoutParams(0, dp(44), 1f));
        searchCount = new TextView(this);
        searchCount.setTextSize(13);
        searchCount.setTextColor(0xFF5F6368);
        sb.addView(searchCount);
        sb.addView(icon(R.drawable.ic_up, 0xFF3C4043, new View.OnClickListener() {
            @Override public void onClick(View v) { runSearch(-1); }
        }), new LinearLayout.LayoutParams(dp(44), dp(44)));
        sb.addView(icon(R.drawable.ic_down, 0xFF3C4043, new View.OnClickListener() {
            @Override public void onClick(View v) { runSearch(1); }
        }), new LinearLayout.LayoutParams(dp(44), dp(44)));
        sb.addView(icon(R.drawable.ic_close, 0xFF3C4043, new View.OnClickListener() {
            @Override public void onClick(View v) { closeSearch(); }
        }), new LinearLayout.LayoutParams(dp(44), dp(44)));
        sb.setVisibility(View.GONE);
        searchBar = sb;
        editorView.addView(sb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // barra de fórmulas
        LinearLayout fb = new LinearLayout(this);
        fb.setOrientation(LinearLayout.HORIZONTAL);
        fb.setGravity(Gravity.CENTER_VERTICAL);
        fb.setBackgroundColor(0xFFFFFFFF);
        cellLabel = new TextView(this);
        cellLabel.setTextSize(14);
        cellLabel.setTypeface(Typeface.DEFAULT_BOLD);
        cellLabel.setTextColor(0xFF14532D);
        cellLabel.setGravity(Gravity.CENTER);
        cellLabel.setBackgroundColor(0xFFF1F3F4);
        fb.addView(cellLabel, new LinearLayout.LayoutParams(dp(64), dp(44)));
        formulaEdit = new EditText(this);
        formulaEdit.setSingleLine(true);
        formulaEdit.setTextSize(15);
        formulaEdit.setHint("Valor ou =fórmula");
        formulaEdit.setBackground(null);
        formulaEdit.setPadding(dp(12), 0, dp(8), 0);
        formulaEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        formulaEdit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        formulaEdit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                commitEdit(true);
                return true;
            }
        });
        formulaEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (suppress) return;
                if (!editing && grid != null) {
                    editing = true;
                    editR = grid.getSelR();
                    editC = grid.getSelC();
                }
                updateEditButtons();
            }
        });
        formulaEdit.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) { updateEditButtons(); }
        });
        fb.addView(formulaEdit, new LinearLayout.LayoutParams(0, dp(44), 1f));
        cancelBtn = icon(R.drawable.ic_close, 0xFF5F6368, new View.OnClickListener() {
            @Override public void onClick(View v) { cancelEdit(); }
        });
        okBtn = icon(R.drawable.ic_check, GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { commitEdit(true); }
        });
        cancelBtn.setVisibility(View.GONE);
        okBtn.setVisibility(View.GONE);
        fb.addView(cancelBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        fb.addView(okBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        editorView.addView(fb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        View line = new View(this);
        line.setBackgroundColor(0xFFDADCE0);
        editorView.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // grade
        grid = new GridView(this);
        grid.setListener(this);
        editorView.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ações
        LinearLayout ab = new LinearLayout(this);
        ab.setOrientation(LinearLayout.HORIZONTAL);
        ab.setBackgroundColor(0xFFF8F9FA);
        ab.setElevation(dp(2));
        ab.addView(actionButton(R.drawable.ic_copy, "Copiar", new View.OnClickListener() {
            @Override public void onClick(View v) { copyCell(); }
        }), new LinearLayout.LayoutParams(0, dp(44), 1f));
        ab.addView(actionButton(R.drawable.ic_paste, "Colar", new View.OnClickListener() {
            @Override public void onClick(View v) { pasteCell(); }
        }), new LinearLayout.LayoutParams(0, dp(44), 1f));
        ab.addView(actionButton(R.drawable.ic_delete, "Limpar", new View.OnClickListener() {
            @Override public void onClick(View v) { clearCell(); }
        }), new LinearLayout.LayoutParams(0, dp(44), 1f));
        editorView.addView(ab, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        // abas
        tabScroll = new HorizontalScrollView(this);
        tabScroll.setBackgroundColor(0xFFE8EAED);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabScroll.addView(tabs, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        editorView.addView(tabScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
    }

    private void buildTabs() {
        tabs.removeAllViews();
        for (final Sheet s : wb.sheets) {
            if (s.hidden && s != cur) continue;
            TextView t = new TextView(this);
            t.setText(s.name);
            t.setTextSize(14);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(18), 0, dp(18), 0);
            t.setSingleLine(true);
            if (s == cur) {
                t.setTextColor(GREEN);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setBackgroundColor(0xFFFFFFFF);
            } else {
                t.setTextColor(0xFF5F6368);
            }
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectSheet(s); }
            });
            tabs.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private void selectSheet(final Sheet s) {
        if (s == cur) return;
        if (editing) commitEdit(false);
        if (s.loaded) {
            applySheet(s);
            return;
        }
        showLoading("Carregando aba…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    wb.ensureLoaded(s);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            applySheet(s);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            showError("Não foi possível carregar a aba", errMsg(t));
                        }
                    });
                }
            }
        }).start();
    }

    private void applySheet(Sheet s) {
        cur = s;
        matches = null;
        grid.setSheet(wb, s);
        buildTabs();
        refreshFormulaBar();
    }

    private void updateTitle() {
        if (title != null && wb != null) title.setText((wb.modified ? "• " : "") + wb.name);
    }

    private void updateUndoButtons() {
        if (undoBtn != null) undoBtn.setAlpha(undoStack.isEmpty() ? 0.4f : 1f);
        if (redoBtn != null) redoBtn.setAlpha(redoStack.isEmpty() ? 0.4f : 1f);
    }

    private void updateEditButtons() {
        boolean show = editing || (formulaEdit != null && formulaEdit.hasFocus());
        int v = show ? View.VISIBLE : View.GONE;
        if (okBtn != null) okBtn.setVisibility(v);
        if (cancelBtn != null) cancelBtn.setVisibility(v);
    }

    private void refreshFormulaBar() {
        if (grid == null || cur == null) return;
        int r = grid.getSelR(), c = grid.getSelC();
        cellLabel.setText(Refs.cellName(r, c));
        suppress = true;
        formulaEdit.setText(wb.editText(cur.get(r, c)));
        suppress = false;
        updateEditButtons();
    }

    // ================================================================ GridView.Listener

    @Override
    public void onSelect(int r, int c) {
        if (editing) commitEdit(false);
        hideKeyboard();
        refreshFormulaBar();
    }

    @Override
    public void onDoubleTap(int r, int c) {
        formulaEdit.requestFocus();
        formulaEdit.setSelection(formulaEdit.getText().length());
        showKeyboard(formulaEdit);
    }

    @Override
    public void onLongPress(int r, int c) {
        final String[] items = {"Editar", "Copiar", "Colar", "Limpar"};
        new AlertDialog.Builder(this).setTitle(Refs.cellName(r, c)).setItems(items,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) onDoubleTap(grid.getSelR(), grid.getSelC());
                        else if (which == 1) copyCell();
                        else if (which == 2) pasteCell();
                        else clearCell();
                    }
                }).show();
    }

    // ================================================================ edição

    private void commitEdit(boolean moveDown) {
        if (!editing) {
            hideKeyboard();
            if (moveDown && grid != null) grid.moveSelection(1, 0);
            return;
        }
        String txt = formulaEdit.getText().toString();
        editing = false;
        hideKeyboard();
        updateEditButtons();
        applyInput(editR, editC, txt);
        if (moveDown) grid.moveSelection(1, 0);
        else refreshFormulaBar();
    }

    private void cancelEdit() {
        editing = false;
        hideKeyboard();
        refreshFormulaBar();
    }

    private void applyInput(int r, int c, String txt) {
        Cell old = cur.get(r, c);
        if (txt.equals(wb.editText(old))) return;
        ArrayList<int[]> pos = new ArrayList<>();
        ArrayList<Cell> cells = new ArrayList<>();
        pos.add(new int[]{r, c});
        cells.add(wb.parseInput(txt, old));
        applyBatch(pos, cells);
    }

    /** Aplica várias células de uma vez (uma única entrada de "desfazer"). */
    private void applyBatch(ArrayList<int[]> pos, ArrayList<Cell> cells) {
        Edit edit = new Edit();
        for (int i = 0; i < pos.size(); i++) {
            Change ch = new Change();
            ch.s = cur;
            ch.r = pos.get(i)[0];
            ch.c = pos.get(i)[1];
            Cell old = cur.get(ch.r, ch.c);
            ch.before = old == null ? null : old.copy();
            edit.list.add(ch);
            wb.setCell(cur, ch.r, ch.c, cells.get(i));
        }
        wb.recalcAll();
        for (Change ch : edit.list) {
            Cell now = cur.get(ch.r, ch.c);
            ch.after = now == null ? null : now.copy();
        }
        undoStack.add(edit);
        if (undoStack.size() > 100) undoStack.remove(0);
        redoStack.clear();
        matches = null;
        wb.modified = true;
        afterChange();
        if (wb.unsupportedNote) {
            wb.unsupportedNote = false;
            toast("Fórmula não calculada pelo app: o Excel calcula ao abrir");
        }
    }

    private void afterChange() {
        grid.invalidate();
        refreshFormulaBar();
        updateTitle();
        updateUndoButtons();
    }

    private void undo() {
        if (editing) cancelEdit();
        if (undoStack.isEmpty()) return;
        Edit e = undoStack.remove(undoStack.size() - 1);
        for (int i = e.list.size() - 1; i >= 0; i--) {
            Change ch = e.list.get(i);
            wb.setCell(ch.s, ch.r, ch.c, ch.before == null ? null : ch.before.copy());
        }
        wb.recalcAll();
        redoStack.add(e);
        matches = null;
        afterChange();
    }

    private void redo() {
        if (editing) cancelEdit();
        if (redoStack.isEmpty()) return;
        Edit e = redoStack.remove(redoStack.size() - 1);
        for (Change ch : e.list) wb.setCell(ch.s, ch.r, ch.c, ch.after == null ? null : ch.after.copy());
        wb.recalcAll();
        undoStack.add(e);
        matches = null;
        afterChange();
    }

    // ================================================================ copiar / colar / limpar

    private void copyCell() {
        if (grid == null) return;
        int r = grid.getSelR(), c = grid.getSelC();
        Cell cell = cur.get(r, c);
        clipCell = cell == null ? null : cell.copy();
        clipR = r;
        clipC = c;
        clipText = cell == null ? "" : wb.display(cell);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("celula", clipText));
        toast("Copiado");
    }

    private void pasteCell() {
        if (grid == null) return;
        if (editing) cancelEdit();
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        String sys = null;
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (cs != null) sys = cs.toString();
        }
        int r = grid.getSelR(), c = grid.getSelC();
        ArrayList<int[]> pos = new ArrayList<>();
        ArrayList<Cell> cells = new ArrayList<>();
        if (clipText != null && sys != null && sys.equals(clipText)) {
            Cell nw = clipCell == null ? new Cell() : clipCell.copy();
            if (nw.formula != null) {
                nw.formula = Refs.shift(nw.formula, r - clipR, c - clipC);
                nw.sharedSi = -1;
                nw.sharedMaster = false;
            }
            pos.add(new int[]{r, c});
            cells.add(nw);
        } else if (sys != null && !sys.isEmpty()) {
            String[] lines = sys.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
            int n = lines.length;
            if (n > 1 && lines[n - 1].isEmpty()) n--;
            if ((long) n * 30 > 20000) {
                showError("Texto grande demais", "Cole um pedaço menor de cada vez.");
                return;
            }
            for (int i = 0; i < n; i++) {
                String[] parts = lines[i].split("\t", -1);
                for (int j = 0; j < parts.length && c + j < 16384; j++) {
                    int rr = r + i, cc = c + j;
                    pos.add(new int[]{rr, cc});
                    cells.add(wb.parseInput(parts[j], cur.get(rr, cc)));
                }
            }
        } else {
            toast("Nada para colar");
            return;
        }
        applyBatch(pos, cells);
    }

    private void clearCell() {
        if (grid == null) return;
        if (editing) cancelEdit();
        applyInput(grid.getSelR(), grid.getSelC(), "");
    }

    // ================================================================ busca

    private void toggleSearch() {
        if (searchBar.getVisibility() == View.VISIBLE) {
            closeSearch();
        } else {
            searchBar.setVisibility(View.VISIBLE);
            searchEdit.requestFocus();
            showKeyboard(searchEdit);
        }
    }

    private void closeSearch() {
        searchBar.setVisibility(View.GONE);
        hideKeyboard();
    }

    private void runSearch(int dir) {
        if (cur == null) return;
        String q = searchEdit.getText().toString().trim().toLowerCase();
        if (q.isEmpty()) return;
        if (matches == null || !q.equals(matchesFor)) {
            ArrayList<Long> keys = new ArrayList<>();
            for (Map.Entry<Long, Cell> en : cur.cells.entrySet()) {
                Cell c = en.getValue();
                if (c.isBlank()) continue;
                if (wb.display(c).toLowerCase().contains(q)
                        || (c.formula != null && c.formula.toLowerCase().contains(q))) keys.add(en.getKey());
            }
            matches = new long[keys.size()];
            for (int i = 0; i < matches.length; i++) matches[i] = keys.get(i);
            Arrays.sort(matches);
            matchesFor = q;
        }
        if (matches.length == 0) {
            searchCount.setText("0 resultados  ");
            return;
        }
        long curKey = Sheet.key(grid.getSelR(), grid.getSelC());
        int idx = -1;
        if (dir > 0) {
            for (int i = 0; i < matches.length; i++) if (matches[i] > curKey) { idx = i; break; }
            if (idx < 0) idx = 0;
        } else {
            for (int i = matches.length - 1; i >= 0; i--) if (matches[i] < curKey) { idx = i; break; }
            if (idx < 0) idx = matches.length - 1;
        }
        searchCount.setText((idx + 1) + "/" + matches.length + "  ");
        hideKeyboard();
        grid.select(Sheet.keyRow(matches[idx]), Sheet.keyCol(matches[idx]));
    }

    // ================================================================ salvar / menu / sair

    private void showMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Salvar como…");
        pm.getMenu().add(0, 2, 1, "Nova planilha");
        pm.getMenu().add(0, 3, 2, "Abrir outro arquivo");
        pm.getMenu().add(0, 4, 3, "Fechar planilha");
        pm.getMenu().add(0, 5, 4, "Sobre");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case 1: save(true); break;
                    case 2: askThen(new Runnable() { @Override public void run() { newWorkbook(); } }); break;
                    case 3: askThen(new Runnable() { @Override public void run() { pickFile(); } }); break;
                    case 4: goBack(); break;
                    default:
                        showError("Planilha 1.0", "Abre, mostra e edita arquivos .xlsx.\n\n"
                                + "• Edita valores, textos e fórmulas básicas (SOMA/SUM, MÉDIA/AVERAGE, SE/IF, "
                                + "CONT.SE/COUNTIF e outras).\n"
                                + "• Ao salvar, só as células alteradas são reescritas; estilos, gráficos e "
                                + "imagens do arquivo são preservados.\n"
                                + "• Não edita formatação (cor, negrito) nem cria gráficos.\n"
                                + "• O formato antigo .xls não é suportado.");
                }
                return true;
            }
        });
        pm.show();
    }

    /** Executa a ação; se houver alterações não salvas, pergunta antes. */
    private void askThen(final Runnable action) {
        if (editing) commitEdit(false);
        if (wb == null || !wb.modified) {
            action.run();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Alterações não salvas")
                .setMessage("Deseja descartar as alterações de \"" + wb.name + "\"?")
                .setPositiveButton("Descartar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { action.run(); }
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void goBack() {
        if (editing) commitEdit(false);
        if (wb == null) return;
        if (!wb.modified) {
            showHome();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Salvar alterações?")
                .setMessage("\"" + wb.name + "\" tem alterações que ainda não foram salvas.")
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { saveAndClose(); }
                })
                .setNeutralButton("Descartar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { showHome(); }
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void saveAndClose() {
        if (wb.uri == null) {
            pendingClose = true;
            startCreate();
        } else {
            doSave(wb.uri, true);
        }
    }

    private void save(boolean asNew) {
        if (wb == null) return;
        if (editing) commitEdit(false);
        if (wb.uri == null || asNew) {
            pendingClose = false;
            startCreate();
        } else {
            doSave(wb.uri, false);
        }
    }

    private void startCreate() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(MIME);
        String n = wb.name;
        if (!n.toLowerCase().endsWith(".xlsx")) n = n + ".xlsx";
        i.putExtra(Intent.EXTRA_TITLE, n);
        try {
            startActivityForResult(i, REQ_CREATE);
        } catch (RuntimeException e) {
            showError("Erro", "Não foi possível abrir o seletor para salvar.");
        }
    }

    private void doSave(final Uri uri, final boolean thenClose) {
        showLoading("Salvando…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File tmp = new File(getCacheDir(), "salvando.tmp");
                    FileOutputStream fo = new FileOutputStream(tmp);
                    try {
                        wb.save(fo);
                    } finally {
                        fo.close();
                    }
                    OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                    if (os == null) throw new IOException("Sem acesso ao arquivo de destino.");
                    java.io.FileInputStream fi = new java.io.FileInputStream(tmp);
                    try {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = fi.read(buf)) > 0) os.write(buf, 0, n);
                        os.flush();
                    } finally {
                        fi.close();
                        os.close();
                    }
                    tmp.delete();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            wb.uri = uri;
                            wb.modified = false;
                            updateTitle();
                            toast("Salvo");
                            if (!"file".equals(uri.getScheme())) addRecent(uri, wb.name);
                            if (thenClose) showHome();
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            new AlertDialog.Builder(MainActivity.this).setTitle("Não foi possível salvar")
                                    .setMessage(errMsg(t) + "\n\nQuer salvar uma cópia em outro lugar?")
                                    .setPositiveButton("Salvar como…", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            pendingClose = thenClose;
                                            startCreate();
                                        }
                                    })
                                    .setNegativeButton("Cancelar", null).show();
                        }
                    });
                }
            }
        }).start();
    }
}
