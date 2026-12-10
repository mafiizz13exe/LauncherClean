package com.mafiizz.planilha;

import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

final class Workbook {
    File file;
    ZipFile zf;
    final ArrayList<Sheet> sheets = new ArrayList<>();
    String[] shared = new String[0];
    Styles styles;
    boolean date1904;
    boolean modified;
    boolean fullCalc;
    boolean unsupportedNote;
    Uri uri;
    String name = "";

    private static final Pattern NUM = Pattern.compile("^[+-]?(\\d+([.,]\\d+)?|[.,]\\d+)([eE][+-]?\\d+)?%?$");

    Sheet sheetByName(String n) {
        for (Sheet s : sheets) if (s.name.equalsIgnoreCase(n)) return s;
        return null;
    }

    void ensureLoaded(Sheet s) throws IOException {
        if (!s.loaded) {
            XlsxReader.readSheet(this, s);
            s.loaded = true;
        }
    }

    String display(Cell c) {
        if (c.disp != null) return c.disp;
        String d;
        switch (c.type) {
            case Cell.NUM: d = NumFmt.format(c.num, styles.xf(c.style).fmtCode, date1904); break;
            case Cell.STR: d = c.str == null ? "" : c.str; break;
            case Cell.BOOL: d = c.num != 0 ? "TRUE" : "FALSE"; break;
            case Cell.ERR: d = c.str == null ? "#ERRO" : c.str; break;
            default: d = "";
        }
        c.disp = d;
        return d;
    }

    /** Texto mostrado na barra de edição. */
    String editText(Cell c) {
        if (c == null) return "";
        if (c.formula != null) return "=" + c.formula;
        switch (c.type) {
            case Cell.NUM: return NumFmt.plain(c.num);
            case Cell.STR: return c.str == null ? "" : c.str;
            case Cell.BOOL: return c.num != 0 ? "TRUE" : "FALSE";
            case Cell.ERR: return c.str == null ? "" : c.str;
            default: return "";
        }
    }

    static Double parseNumber(String t) {
        if (!NUM.matcher(t).matches()) return null;
        boolean pct = t.endsWith("%");
        String s = pct ? t.substring(0, t.length() - 1) : t;
        try {
            double d = Double.parseDouble(s.replace(',', '.'));
            return pct ? d / 100.0 : d;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Converte o que foi digitado em uma célula (mantendo o estilo da antiga). */
    Cell parseInput(String in, Cell old) {
        Cell n = new Cell();
        n.style = old == null ? 0 : old.style;
        if (in == null || in.isEmpty()) {
            n.type = Cell.EMPTY;
            return n;
        }
        if (in.length() > 1 && in.charAt(0) == '=') {
            n.formula = in.substring(1).trim();
            n.type = Cell.NUM;
            n.fresh = true;
            return n;
        }
        if (in.charAt(0) == '\'') {
            n.type = Cell.STR;
            n.str = in.substring(1);
            return n;
        }
        String t = in.trim();
        if (t.equalsIgnoreCase("true") || t.equalsIgnoreCase("verdadeiro")) {
            n.type = Cell.BOOL;
            n.num = 1;
            return n;
        }
        if (t.equalsIgnoreCase("false") || t.equalsIgnoreCase("falso")) {
            n.type = Cell.BOOL;
            n.num = 0;
            return n;
        }
        Double d = parseNumber(t);
        if (d != null) {
            n.type = Cell.NUM;
            n.num = d;
            return n;
        }
        n.type = Cell.STR;
        n.str = in;
        return n;
    }

    /** Troca (ou remove, se null) uma célula e marca como alterada. */
    void setCell(Sheet s, int r, int c, Cell nw) {
        long k = Sheet.key(r, c);
        Cell old = s.cells.get(k);
        if (old != null && old.sharedMaster && old.sharedSi >= 0) s.brokenSi.add(old.sharedSi);
        if (nw == null || (nw.isBlank() && nw.style == 0)) {
            s.cells.remove(k);
        } else {
            nw.disp = null;
            s.cells.put(k, nw);
            if (!nw.isBlank()) {
                if (r + 1 > s.usedRows) s.usedRows = r + 1;
                if (c + 1 > s.usedCols) s.usedCols = c + 1;
            }
        }
        s.dirty.add(k);
        modified = true;
        if (nw != null && nw.formula != null) fullCalc = true;
    }

    void recalcAll() {
        int count = 0;
        for (Sheet s : sheets) {
            if (!s.loaded) continue;
            for (Cell c : s.cells.values()) if (c.formula != null) count++;
        }
        if (count == 0) return;
        if (count > 40000) {
            fullCalc = true;
            return;
        }
        Formula.Recalc rc = new Formula.Recalc();
        for (Sheet s : new ArrayList<>(sheets)) {
            if (!s.loaded) continue;
            ArrayList<Map.Entry<Long, Cell>> list = new ArrayList<>(s.cells.entrySet());
            for (Map.Entry<Long, Cell> en : list) {
                Cell c = en.getValue();
                if (c.formula != null) {
                    rc.valueOf(this, s, Sheet.keyRow(en.getKey()), Sheet.keyCol(en.getKey()), c);
                }
            }
        }
        if (rc.unsupportedUser) unsupportedNote = true;
        if (rc.changed) {
            fullCalc = true;
            modified = true;
        }
    }

    void save(OutputStream out) throws IOException {
        XlsxWriter.save(this, out);
    }

    void close() {
        try {
            if (zf != null) zf.close();
        } catch (IOException ignored) {
        }
        zf = null;
    }
}
