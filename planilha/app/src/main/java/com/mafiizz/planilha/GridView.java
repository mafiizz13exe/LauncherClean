package com.mafiizz.planilha;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.HashMap;

/** A grade da planilha: rolagem, zoom por pinça, seleção e desenho das células. */
class GridView extends View {
    interface Listener {
        void onSelect(int r, int c);
        void onDoubleTap(int r, int c);
        void onLongPress(int r, int c);
    }

    private static final int MAX_ROWS = 1048576;
    private static final int MAX_COLS = 16384;
    private static final Typeface TF_B = Typeface.DEFAULT_BOLD;
    private static final Typeface TF_I = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC);
    private static final Typeface TF_BI = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC);

    private Listener listener;
    private Workbook wb;
    private Sheet sheet;
    private Styles st;

    private final float density;
    private float scale = 1f;
    private int rows, cols;
    private float[] colStart = new float[2];
    private float[] rowStart = new float[2];
    private float scrollX, scrollY;
    private int selR, selC;
    private final float rhW, chH;
    private final HashMap<Long, int[]> mergeOf = new HashMap<>();
    private final RectF rect = new RectF();

    private final Paint gridPaint = new Paint();
    private final Paint fillPaint = new Paint();
    private final Paint borderPaint = new Paint();
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final OverScroller scroller;
    private final GestureDetector gd;
    private final ScaleGestureDetector sgd;

    GridView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        rhW = 46 * density;
        chH = 28 * density;
        scroller = new OverScroller(c);
        gridPaint.setColor(0xFFDADCE0);
        gridPaint.setStrokeWidth(Math.max(1f, density * 0.6f));
        fillPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        selPaint.setStyle(Paint.Style.STROKE);
        selPaint.setColor(0xFF217346);
        selPaint.setStrokeWidth(2f * density);
        headPaint.setTextAlign(Paint.Align.CENTER);

        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                scroller.forceFinished(true);
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent e) {
                int[] rc = hit(e.getX(), e.getY());
                if (rc != null) selectInternal(rc[0], rc[1]);
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                int[] rc = hit(e.getX(), e.getY());
                if (rc != null) {
                    selectInternal(rc[0], rc[1]);
                    if (listener != null) listener.onDoubleTap(selR, selC);
                }
                return true;
            }

            @Override public void onLongPress(MotionEvent e) {
                int[] rc = hit(e.getX(), e.getY());
                if (rc != null) {
                    selectInternal(rc[0], rc[1]);
                    if (listener != null) listener.onLongPress(selR, selC);
                }
            }

            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                scrollX += dx;
                scrollY += dy;
                clampScroll();
                maybeExtend();
                invalidate();
                return true;
            }

            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                scroller.fling((int) scrollX, (int) scrollY, (int) -vx, (int) -vy,
                        0, (int) maxScrollX(), 0, (int) maxScrollY());
                postInvalidateOnAnimation();
                return true;
            }
        });
        sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float old = scale;
                float ns = Math.max(0.4f, Math.min(3f, old * d.getScaleFactor()));
                float fx = d.getFocusX() - rhW;
                float fy = d.getFocusY() - chH;
                float cx = (scrollX + fx) / old;
                float cy = (scrollY + fy) / old;
                scale = ns;
                scrollX = cx * ns - fx;
                scrollY = cy * ns - fy;
                clampScroll();
                invalidate();
                return true;
            }
        });
    }

    void setListener(Listener l) { listener = l; }
    int getSelR() { return selR; }
    int getSelC() { return selC; }

    void setSheet(Workbook wb, Sheet s) {
        this.wb = wb;
        this.sheet = s;
        this.st = wb.styles;
        rows = Math.min(MAX_ROWS, Math.max(s.usedRows + 40, 100));
        cols = Math.min(MAX_COLS, Math.max(s.usedCols + 6, 26));
        rebuild();
        rebuildMerges();
        scrollX = 0;
        scrollY = 0;
        selR = 0;
        selC = 0;
        invalidate();
    }

    /** Recalcula larguras/alturas (após mudanças na estrutura) e redesenha. */
    void rebuild() {
        if (sheet == null) return;
        colStart = new float[cols + 1];
        for (int c = 0; c < cols; c++) colStart[c + 1] = colStart[c] + sheet.colWidth(c) * density;
        rowStart = new float[rows + 1];
        for (int r = 0; r < rows; r++) rowStart[r + 1] = rowStart[r] + sheet.rowHeight(r) * density;
    }

    private void rebuildMerges() {
        mergeOf.clear();
        for (int[] m : sheet.merges) {
            long area = (long) (m[2] - m[0] + 1) * (m[3] - m[1] + 1);
            if (area > 200000) continue;
            for (int r = m[0]; r <= m[2]; r++) {
                for (int c = m[1]; c <= m[3]; c++) mergeOf.put(Sheet.key(r, c), m);
            }
        }
    }

    private void extendRows(int n) {
        if (rows >= MAX_ROWS) return;
        rows = Math.min(MAX_ROWS, rows + n);
        rebuild();
    }

    private void extendCols(int n) {
        if (cols >= MAX_COLS) return;
        cols = Math.min(MAX_COLS, cols + n);
        rebuild();
    }

    private void ensureContains(int r, int c) {
        if (r >= rows) { rows = Math.min(MAX_ROWS, Math.max(rows + 100, r + 50)); rebuild(); }
        if (c >= cols) { cols = Math.min(MAX_COLS, Math.max(cols + 10, c + 6)); rebuild(); }
    }

    private void maybeExtend() {
        if (scrollY > maxScrollY() - 200 * density) extendRows(100);
        if (scrollX > maxScrollX() - 200 * density) extendCols(10);
    }

    private float maxScrollX() { return Math.max(0f, colStart[cols] * scale - (getWidth() - rhW)); }
    private float maxScrollY() { return Math.max(0f, rowStart[rows] * scale - (getHeight() - chH)); }

    private void clampScroll() {
        scrollX = Math.max(0f, Math.min(scrollX, maxScrollX()));
        scrollY = Math.max(0f, Math.min(scrollY, maxScrollY()));
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX();
            scrollY = scroller.getCurrY();
            clampScroll();
            maybeExtend();
            postInvalidateOnAnimation();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        sgd.onTouchEvent(e);
        if (!sgd.isInProgress()) gd.onTouchEvent(e);
        return true;
    }

    private static int findIdx(float[] starts, int n, float pos) {
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (starts[mid] <= pos) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    private int[] hit(float x, float y) {
        if (sheet == null || x < rhW || y < chH) return null;
        float bx = (x - rhW + scrollX) / scale;
        float by = (y - chH + scrollY) / scale;
        if (bx >= colStart[cols] || by >= rowStart[rows]) return null;
        return new int[]{findIdx(rowStart, rows, by), findIdx(colStart, cols, bx)};
    }

    // ---------------------------------------------------------- seleção

    private void selectInternal(int r, int c) {
        ensureContains(r, c);
        int[] m = mergeOf.get(Sheet.key(r, c));
        if (m != null) { r = m[0]; c = m[1]; }
        selR = r;
        selC = c;
        scrollToCell(r, c);
        invalidate();
        if (listener != null) listener.onSelect(r, c);
    }

    void select(int r, int c) { selectInternal(Math.max(0, r), Math.max(0, c)); }

    void moveSelection(int dr, int dc) {
        int r = selR, c = selC;
        int[] m = mergeOf.get(Sheet.key(r, c));
        if (m != null) {
            if (dr > 0) r = m[2];
            if (dc > 0) c = m[3];
        }
        select(Math.max(0, r + dr), Math.max(0, c + dc));
    }

    private void cellRect(int r, int c, RectF out) {
        int r0 = r, c0 = c, r1 = r, c1 = c;
        int[] m = mergeOf.get(Sheet.key(r, c));
        if (m != null) { r0 = m[0]; c0 = m[1]; r1 = m[2]; c1 = m[3]; }
        out.set(colStart[c0] * scale, rowStart[r0] * scale, colStart[c1 + 1] * scale, rowStart[r1 + 1] * scale);
    }

    private void scrollToCell(int r, int c) {
        if (getWidth() == 0) return;
        cellRect(r, c, rect);
        float viewW = getWidth() - rhW;
        float viewH = getHeight() - chH;
        if (rect.left < scrollX) scrollX = rect.left;
        else if (rect.right > scrollX + viewW) scrollX = rect.right - viewW;
        if (rect.top < scrollY) scrollY = rect.top;
        else if (rect.bottom > scrollY + viewH) scrollY = rect.bottom - viewH;
        clampScroll();
    }

    // ---------------------------------------------------------- desenho

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (sheet != null) {
            clampScroll();
            scrollToCell(selR, selC);
        }
    }

    @Override
    protected void onDraw(Canvas cv) {
        cv.drawColor(0xFFFFFFFF);
        if (sheet == null) return;
        int w = getWidth(), h = getHeight();
        float viewW = w - rhW, viewH = h - chH;
        float sx = scrollX / scale, sy = scrollY / scale;
        int c0 = findIdx(colStart, cols, sx);
        int c1 = findIdx(colStart, cols, sx + viewW / scale);
        int r0 = findIdx(rowStart, rows, sy);
        int r1 = findIdx(rowStart, rows, sy + viewH / scale);

        cv.save();
        cv.clipRect(rhW, chH, w, h);
        cv.translate(rhW - scrollX, chH - scrollY);

        float top = rowStart[r0] * scale, bottom = rowStart[Math.min(r1 + 1, rows)] * scale;
        float left = colStart[c0] * scale, right = colStart[Math.min(c1 + 1, cols)] * scale;
        for (int c = c0; c <= c1 + 1 && c <= cols; c++) {
            float x = colStart[c] * scale;
            cv.drawLine(x, top, x, bottom, gridPaint);
        }
        for (int r = r0; r <= r1 + 1 && r <= rows; r++) {
            float y = rowStart[r] * scale;
            cv.drawLine(left, y, right, y, gridPaint);
        }

        // preenchimentos
        for (int r = r0; r <= r1; r++) {
            if (rowStart[r + 1] <= rowStart[r]) continue;
            for (int c = c0; c <= c1; c++) {
                Cell cell = sheet.get(r, c);
                if (cell == null || cell.style == 0 || mergeOf.containsKey(Sheet.key(r, c))) continue;
                fill(cv, cell, colStart[c] * scale, rowStart[r] * scale,
                        (colStart[c + 1] - colStart[c]) * scale, (rowStart[r + 1] - rowStart[r]) * scale);
            }
        }
        for (int[] m : sheet.merges) {
            if (m[2] < r0 || m[0] > r1 || m[3] < c0 || m[1] > c1) continue;
            Cell cell = sheet.get(m[0], m[1]);
            if (cell == null) continue;
            fill(cv, cell, colStart[m[1]] * scale, rowStart[m[0]] * scale,
                    (colStart[m[3] + 1] - colStart[m[1]]) * scale, (rowStart[m[2] + 1] - rowStart[m[0]]) * scale);
        }
        // bordas e texto
        for (int r = r0; r <= r1; r++) {
            if (rowStart[r + 1] <= rowStart[r]) continue;
            for (int c = c0; c <= c1; c++) {
                Cell cell = sheet.get(r, c);
                if (cell == null || mergeOf.containsKey(Sheet.key(r, c))) continue;
                float x = colStart[c] * scale, y = rowStart[r] * scale;
                float cw = (colStart[c + 1] - colStart[c]) * scale, ch = (rowStart[r + 1] - rowStart[r]) * scale;
                if (cw <= 0) continue;
                if (cell.style != 0) borders(cv, cell, x, y, cw, ch);
                text(cv, cell, r, c, x, y, cw, ch, true);
            }
        }
        for (int[] m : sheet.merges) {
            if (m[2] < r0 || m[0] > r1 || m[3] < c0 || m[1] > c1) continue;
            Cell cell = sheet.get(m[0], m[1]);
            if (cell == null) continue;
            float x = colStart[m[1]] * scale, y = rowStart[m[0]] * scale;
            float cw = (colStart[m[3] + 1] - colStart[m[1]]) * scale;
            float ch = (rowStart[m[2] + 1] - rowStart[m[0]]) * scale;
            if (cell.style != 0) borders(cv, cell, x, y, cw, ch);
            text(cv, cell, m[0], m[1], x, y, cw, ch, false);
        }

        // seleção
        if (selR < rows && selC < cols) {
            cellRect(selR, selC, rect);
            cv.drawRect(rect, selPaint);
        }
        cv.restore();

        drawHeaders(cv, w, h, c0, c1, r0, r1);
    }

    private void fill(Canvas cv, Cell cell, float x, float y, float w, float h) {
        Styles.Xf xf = st.xf(cell.style);
        int fc = st.fill(xf.fillId);
        if (fc == 0) return;
        fillPaint.setColor(fc);
        cv.drawRect(x, y, x + w, y + h, fillPaint);
    }

    private void borders(Canvas cv, Cell cell, float x, float y, float w, float h) {
        Styles.Xf xf = st.xf(cell.style);
        Styles.Border b = st.border(xf.borderId);
        for (int i = 0; i < 4; i++) {
            if (b.style[i] == 0) continue;
            borderPaint.setColor(b.color[i] == 0 ? 0xFF000000 : b.color[i]);
            borderPaint.setStrokeWidth(Math.max(1f, density * (b.style[i] == 2 ? 2f : 1f)));
            switch (i) {
                case 0: cv.drawLine(x, y, x, y + h, borderPaint); break;
                case 1: cv.drawLine(x + w, y, x + w, y + h, borderPaint); break;
                case 2: cv.drawLine(x, y, x + w, y, borderPaint); break;
                default: cv.drawLine(x, y + h, x + w, y + h, borderPaint); break;
            }
        }
    }

    private void text(Canvas cv, Cell cell, int r, int c, float x, float y, float w, float h, boolean overflow) {
        if (cell.type == Cell.EMPTY) return;
        String text = wb.display(cell);
        if (text.isEmpty()) return;
        Styles.Xf xf = st.xf(cell.style);
        Styles.Font f = st.font(xf.fontId);
        textPaint.setTextSize(Math.max(4f, f.size * 4f / 3f * density * scale));
        textPaint.setTypeface(f.bold && f.italic ? TF_BI : (f.bold ? TF_B : (f.italic ? TF_I : Typeface.DEFAULT)));
        textPaint.setColor(f.hasColor ? f.color : 0xFF000000);
        textPaint.setUnderlineText(f.underline);
        textPaint.setStrikeThruText(f.strike);

        int ha = xf.hAlign;
        if (ha == 0) ha = cell.type == Cell.NUM ? 3 : (cell.type == Cell.STR ? 1 : 2);
        float pad = Math.max(2f, 3f * density * scale);
        float indent = xf.indent * 9f * density * scale;
        float avail = w - 2 * pad - indent;
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float lineH = fm.descent - fm.ascent;

        if (xf.wrap && cell.type == Cell.STR && text.length() > 1) {
            ArrayList<String> lines = wrap(text, avail);
            float total = lineH * lines.size();
            float by;
            if (xf.vAlign == 1) by = y + pad - fm.ascent;
            else if (xf.vAlign == 2) by = y + (h - total) / 2f - fm.ascent;
            else by = y + h - pad - total - fm.ascent;
            cv.save();
            cv.clipRect(x, y, x + w, y + h);
            for (String line : lines) {
                float tw = textPaint.measureText(line);
                float tx = ha == 3 ? x + w - pad - tw : (ha == 2 ? x + (w - tw) / 2f : x + pad + indent);
                cv.drawText(line, tx, by, textPaint);
                by += lineH;
            }
            cv.restore();
            return;
        }

        float tw = textPaint.measureText(text);
        if (cell.type == Cell.NUM && tw > avail) {
            float hw = textPaint.measureText("#");
            int n = Math.max(1, (int) (avail / Math.max(1f, hw)));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < n; i++) sb.append('#');
            text = sb.toString();
            tw = textPaint.measureText(text);
        }
        float clipW = w;
        if (overflow && ha == 1 && cell.type == Cell.STR && tw > avail) {
            float extra = 0;
            int cc = c + 1;
            int guard = 0;
            while (cc < cols && extra < tw - avail && guard++ < 60) {
                Cell nx = sheet.get(r, cc);
                if ((nx != null && !nx.isBlank()) || mergeOf.containsKey(Sheet.key(r, cc))) break;
                extra += (colStart[cc + 1] - colStart[cc]) * scale;
                cc++;
            }
            clipW = w + extra;
        }
        float tx;
        if (ha == 3) tx = x + w - pad - tw;
        else if (ha == 2) tx = x + (w - tw) / 2f;
        else tx = x + pad + indent;
        float by;
        if (xf.vAlign == 1) by = y + pad - fm.ascent;
        else if (xf.vAlign == 2) by = y + (h - lineH) / 2f - fm.ascent;
        else by = y + h - pad / 2f - fm.descent;
        cv.save();
        cv.clipRect(x, y, x + clipW, y + h);
        cv.drawText(text, tx, by, textPaint);
        cv.restore();
    }

    private ArrayList<String> wrap(String text, float maxW) {
        ArrayList<String> out = new ArrayList<>();
        for (String para : text.split("\n", -1)) {
            if (para.isEmpty()) { out.add(""); continue; }
            StringBuilder line = new StringBuilder();
            for (String wd : para.split(" ", -1)) {
                String cand = line.length() == 0 ? wd : line + " " + wd;
                if (line.length() == 0 || textPaint.measureText(cand) <= maxW) {
                    line = new StringBuilder(cand);
                } else {
                    out.add(line.toString());
                    line = new StringBuilder(wd);
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    private void drawHeaders(Canvas cv, int w, int h, int c0, int c1, int r0, int r1) {
        float hs = 12f * density;
        headPaint.setTextSize(hs);
        // cabeçalho das colunas
        cv.save();
        cv.clipRect(rhW, 0, w, chH);
        fillPaint.setColor(0xFFF1F3F4);
        cv.drawRect(rhW, 0, w, chH, fillPaint);
        for (int c = c0; c <= c1; c++) {
            float x = rhW + colStart[c] * scale - scrollX;
            float cw = (colStart[c + 1] - colStart[c]) * scale;
            if (cw <= 0) continue;
            if (c == selC) {
                fillPaint.setColor(0xFFCDE8D8);
                cv.drawRect(x, 0, x + cw, chH, fillPaint);
            }
            cv.drawLine(x + cw, 0, x + cw, chH, gridPaint);
            headPaint.setColor(c == selC ? 0xFF14532D : 0xFF5F6368);
            headPaint.setFakeBoldText(c == selC);
            cv.drawText(Refs.colName(c), x + cw / 2f, chH / 2f + hs / 3f, headPaint);
        }
        cv.restore();
        // cabeçalho das linhas
        cv.save();
        cv.clipRect(0, chH, rhW, h);
        fillPaint.setColor(0xFFF1F3F4);
        cv.drawRect(0, chH, rhW, h, fillPaint);
        for (int r = r0; r <= r1; r++) {
            float y = chH + rowStart[r] * scale - scrollY;
            float rh = (rowStart[r + 1] - rowStart[r]) * scale;
            if (rh <= 0) continue;
            if (r == selR) {
                fillPaint.setColor(0xFFCDE8D8);
                cv.drawRect(0, y, rhW, y + rh, fillPaint);
            }
            cv.drawLine(0, y + rh, rhW, y + rh, gridPaint);
            headPaint.setColor(r == selR ? 0xFF14532D : 0xFF5F6368);
            headPaint.setFakeBoldText(r == selR);
            cv.drawText(String.valueOf(r + 1), rhW / 2f, y + rh / 2f + hs / 3f, headPaint);
        }
        cv.restore();
        headPaint.setFakeBoldText(false);
        // canto
        fillPaint.setColor(0xFFE8EAED);
        cv.drawRect(0, 0, rhW, chH, fillPaint);
        cv.drawLine(rhW, 0, rhW, h, gridPaint);
        cv.drawLine(0, chH, w, chH, gridPaint);
    }
}
