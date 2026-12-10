package com.mafiizz.planilha;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Leitor de .xlsx escrito à mão (sem bibliotecas, funciona do Android 5 em diante). */
final class XlsxReader {
    private XlsxReader() {}

    static String local(String n) {
        int i = n.indexOf(':');
        return i >= 0 ? n.substring(i + 1) : n;
    }

    static String attr(XmlPullParser p, String name) {
        for (int i = 0; i < p.getAttributeCount(); i++) {
            if (local(p.getAttributeName(i)).equals(name)) return p.getAttributeValue(i);
        }
        return null;
    }

    static int intAttr(XmlPullParser p, String name, int def) {
        String v = attr(p, name);
        if (v == null) return def;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static float floatAttr(XmlPullParser p, String name, float def) {
        String v = attr(p, name);
        if (v == null) return def;
        try {
            return Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean boolAttr(XmlPullParser p, String name) {
        String v = attr(p, name);
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    static Workbook open(File f) throws IOException {
        Workbook wb = new Workbook();
        wb.file = f;
        try {
            wb.zf = new ZipFile(f);
        } catch (ZipException e) {
            throw new IOException("Este arquivo não é um .xlsx válido (o formato antigo .xls não é suportado).");
        }
        if (wb.zf.getEntry("xl/workbook.xml") == null) {
            wb.close();
            throw new IOException("Este arquivo não é um .xlsx válido.");
        }
        try {
            HashMap<String, String> rels = readRels(wb.zf);
            parseWorkbook(wb, rels);
            wb.shared = readShared(wb.zf);
            wb.styles = Styles.parse(wb.zf);
        } catch (XmlPullParserException e) {
            wb.close();
            throw new IOException("Arquivo danificado: " + e.getMessage());
        }
        if (wb.sheets.isEmpty()) {
            wb.close();
            throw new IOException("A planilha não tem abas.");
        }
        return wb;
    }

    private static String normalize(String path) {
        ArrayList<String> out = new ArrayList<>();
        for (String part : path.split("/")) {
            if (part.equals("..")) {
                if (!out.isEmpty()) out.remove(out.size() - 1);
            } else if (!part.equals(".") && !part.isEmpty()) {
                out.add(part);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String s : out) {
            if (sb.length() > 0) sb.append('/');
            sb.append(s);
        }
        return sb.toString();
    }

    private static HashMap<String, String> readRels(ZipFile zf) throws IOException, XmlPullParserException {
        HashMap<String, String> map = new HashMap<>();
        ZipEntry e = zf.getEntry("xl/_rels/workbook.xml.rels");
        if (e == null) return map;
        InputStream in = zf.getInputStream(e);
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, null);
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && local(p.getName()).equals("Relationship")) {
                    String id = attr(p, "Id");
                    String target = attr(p, "Target");
                    if (id == null || target == null) continue;
                    String full = target.startsWith("/") ? target.substring(1) : "xl/" + target;
                    map.put(id, normalize(full));
                }
            }
        } finally {
            in.close();
        }
        return map;
    }

    private static void parseWorkbook(Workbook wb, HashMap<String, String> rels)
            throws IOException, XmlPullParserException {
        InputStream in = wb.zf.getInputStream(wb.zf.getEntry("xl/workbook.xml"));
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, null);
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev != XmlPullParser.START_TAG) continue;
                String n = local(p.getName());
                if (n.equals("workbookPr")) {
                    wb.date1904 = boolAttr(p, "date1904");
                } else if (n.equals("sheet")) {
                    String name = attr(p, "name");
                    String id = attr(p, "id");
                    String state = attr(p, "state");
                    String part = id == null ? null : rels.get(id);
                    if (name == null || part == null || part.contains("chartsheets/")) continue;
                    if (wb.zf.getEntry(part) == null) continue;
                    Sheet s = new Sheet(wb, name, part);
                    s.hidden = state != null && !state.equals("visible");
                    wb.sheets.add(s);
                }
            }
        } finally {
            in.close();
        }
    }

    private static String[] readShared(ZipFile zf) throws IOException, XmlPullParserException {
        ZipEntry e = zf.getEntry("xl/sharedStrings.xml");
        if (e == null) return new String[0];
        ArrayList<String> out = new ArrayList<>();
        InputStream in = zf.getInputStream(e);
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, null);
            StringBuilder cur = null;
            int rph = 0;
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = local(p.getName());
                    if (n.equals("si")) cur = new StringBuilder();
                    else if (n.equals("rPh")) rph++;
                    else if (n.equals("t") && cur != null && rph == 0) cur.append(p.nextText());
                } else if (ev == XmlPullParser.END_TAG) {
                    String n = local(p.getName());
                    if (n.equals("si")) {
                        out.add(cur == null ? "" : cur.toString());
                        cur = null;
                    } else if (n.equals("rPh")) {
                        rph--;
                    }
                }
            }
        } finally {
            in.close();
        }
        return out.toArray(new String[0]);
    }

    private static String readInline(XmlPullParser p) throws IOException, XmlPullParserException {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        int rph = 0;
        while (depth > 0) {
            int ev = p.next();
            if (ev == XmlPullParser.START_TAG) {
                String n = local(p.getName());
                if (n.equals("t") && rph == 0) {
                    sb.append(p.nextText());
                } else {
                    if (n.equals("rPh")) rph++;
                    depth++;
                }
            } else if (ev == XmlPullParser.END_TAG) {
                if (local(p.getName()).equals("rPh")) rph--;
                depth--;
            } else if (ev == XmlPullParser.END_DOCUMENT) {
                break;
            }
        }
        return sb.toString();
    }

    static void readSheet(Workbook wb, Sheet s) throws IOException {
        ZipEntry e = wb.zf.getEntry(s.part);
        if (e == null) throw new IOException("Aba não encontrada no arquivo.");
        InputStream in = wb.zf.getInputStream(e);
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, null);
            int curRow = -1;
            int[] nextCol = {0};
            HashMap<Integer, Object[]> sharedMap = new HashMap<>();
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev != XmlPullParser.START_TAG) continue;
                String n = local(p.getName());
                switch (n) {
                    case "sheetFormatPr": {
                        float dcw = floatAttr(p, "defaultColWidth", -1f);
                        if (dcw > 0) s.defaultColW = Math.max(1f, dcw * 7f);
                        float drh = floatAttr(p, "defaultRowHeight", -1f);
                        if (drh > 0) s.defaultRowH = Math.max(1f, drh * 4f / 3f);
                        break;
                    }
                    case "col": {
                        int min = intAttr(p, "min", 1) - 1;
                        int max = intAttr(p, "max", min + 1) - 1;
                        float w = floatAttr(p, "width", -1f);
                        boolean hid = boolAttr(p, "hidden");
                        if (min >= 0) {
                            s.colRanges.add(new float[]{min, Math.min(max, 16383),
                                    w > 0 ? w * 7f : s.defaultColW, hid ? 1f : 0f});
                        }
                        break;
                    }
                    case "row": {
                        int r = intAttr(p, "r", curRow + 2) - 1;
                        curRow = Math.max(0, r);
                        nextCol[0] = 0;
                        float ht = floatAttr(p, "ht", -1f);
                        if (ht >= 0) s.rowHeights.put(curRow, Math.max(1f, ht * 4f / 3f));
                        if (boolAttr(p, "hidden")) s.hiddenRows.add(curRow);
                        break;
                    }
                    case "c":
                        readCell(wb, p, s, curRow, nextCol, sharedMap);
                        break;
                    case "mergeCell": {
                        String ref = attr(p, "ref");
                        if (ref != null && ref.contains(":")) {
                            String[] parts = ref.split(":");
                            int[] a = Refs.parse(parts[0]);
                            int[] b = Refs.parse(parts[1]);
                            if (a != null && b != null && (a[0] != b[0] || a[1] != b[1])) {
                                s.merges.add(new int[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]),
                                        Math.max(a[0], b[0]), Math.max(a[1], b[1])});
                            }
                        }
                        break;
                    }
                    default:
                        break;
                }
            }
        } catch (XmlPullParserException ex) {
            throw new IOException("Aba danificada: " + ex.getMessage());
        } finally {
            in.close();
        }
        s.recomputeUsed();
    }

    private static void readCell(Workbook wb, XmlPullParser p, Sheet s, int curRow, int[] nextCol,
                                 HashMap<Integer, Object[]> sharedMap) throws IOException, XmlPullParserException {
        String ref = attr(p, "r");
        int r = Math.max(0, curRow);
        int c = nextCol[0];
        if (ref != null) {
            int[] rc = Refs.parse(ref);
            if (rc != null) {
                r = rc[0];
                c = rc[1];
            }
        }
        nextCol[0] = c + 1;
        String t = attr(p, "t");
        int style = intAttr(p, "s", 0);
        String v = null, f = null, fT = null, fSi = null, inl = null;
        if (!p.isEmptyElementTag()) {
            int depth = 1;
            while (depth > 0) {
                int ev = p.next();
                if (ev == XmlPullParser.START_TAG) {
                    String n = local(p.getName());
                    if (n.equals("v")) {
                        v = p.nextText();
                    } else if (n.equals("f")) {
                        fT = attr(p, "t");
                        fSi = attr(p, "si");
                        f = p.nextText();
                    } else if (n.equals("is")) {
                        inl = readInline(p);
                    } else {
                        depth++;
                    }
                } else if (ev == XmlPullParser.END_TAG) {
                    depth--;
                } else if (ev == XmlPullParser.END_DOCUMENT) {
                    break;
                }
            }
        }
        if (c > 16383) return;

        Cell cell = new Cell();
        cell.style = style;
        if (t == null || t.equals("n")) {
            if (v != null && !v.trim().isEmpty()) {
                try {
                    cell.num = Double.parseDouble(v.trim());
                    cell.type = Cell.NUM;
                } catch (NumberFormatException ignored) {
                }
            }
        } else if (t.equals("s")) {
            try {
                int idx = Integer.parseInt(v.trim());
                cell.type = Cell.STR;
                cell.str = idx >= 0 && idx < wb.shared.length ? wb.shared[idx] : "";
            } catch (Exception ex) {
                cell.type = Cell.EMPTY;
            }
        } else if (t.equals("str") || t.equals("d")) {
            cell.type = Cell.STR;
            cell.str = v == null ? "" : v;
        } else if (t.equals("inlineStr")) {
            cell.type = Cell.STR;
            cell.str = inl == null ? (v == null ? "" : v) : inl;
        } else if (t.equals("b")) {
            cell.type = Cell.BOOL;
            cell.num = v != null && v.trim().equals("1") ? 1 : 0;
        } else if (t.equals("e")) {
            cell.type = Cell.ERR;
            cell.str = v == null ? "#ERRO" : v;
        }

        if (fT != null || (f != null && !f.isEmpty())) {
            String formula = f == null ? "" : f;
            if ("shared".equals(fT) && fSi != null) {
                int si;
                try {
                    si = Integer.parseInt(fSi.trim());
                } catch (NumberFormatException ex) {
                    si = -1;
                }
                if (si >= 0) {
                    cell.sharedSi = si;
                    if (!formula.isEmpty()) {
                        cell.sharedMaster = true;
                        sharedMap.put(si, new Object[]{formula, r, c});
                    } else {
                        Object[] m = sharedMap.get(si);
                        if (m != null) {
                            formula = Refs.shift((String) m[0], r - (Integer) m[1], c - (Integer) m[2]);
                        }
                    }
                }
            }
            if (!formula.isEmpty()) cell.formula = formula;
        }

        if (cell.type != Cell.EMPTY || cell.formula != null || style != 0) {
            s.cells.put(Sheet.key(r, c), cell);
        }
    }
}
