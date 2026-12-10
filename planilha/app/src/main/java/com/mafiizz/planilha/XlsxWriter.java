package com.mafiizz.planilha;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Grava o .xlsx alterando só o que mudou: copia o arquivo original e reescreve apenas as
 * células editadas (o resto — estilos, gráficos, imagens, larguras — fica intacto).
 */
final class XlsxWriter {
    private XlsxWriter() {}

    private static final Pattern ROW_R = Pattern.compile("\\sr=\"(\\d+)\"");
    private static final Pattern CELL_R = Pattern.compile("\\sr=\"([A-Za-z]+)(\\d+)\"");

    static void save(Workbook wb, OutputStream out) throws IOException {
        HashMap<String, byte[]> repl = new HashMap<>();
        for (Sheet s : wb.sheets) {
            if (!s.loaded || (s.dirty.isEmpty() && s.brokenSi.isEmpty())) continue;
            String xml = readString(wb.zf, s.part);
            repl.put(s.part, patchSheet(xml, s).getBytes("UTF-8"));
        }
        if (!repl.isEmpty() && wb.fullCalc) {
            String wx = readString(wb.zf, "xl/workbook.xml");
            repl.put("xl/workbook.xml", patchWorkbook(wx).getBytes("UTF-8"));
        }
        ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(out));
        try {
            Enumeration<? extends ZipEntry> en = wb.zf.entries();
            byte[] buf = new byte[16384];
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                ZipEntry ne = new ZipEntry(e.getName());
                zos.putNextEntry(ne);
                byte[] r = repl.get(e.getName());
                if (r != null) {
                    zos.write(r);
                } else {
                    InputStream in = wb.zf.getInputStream(e);
                    try {
                        int n;
                        while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                    } finally {
                        in.close();
                    }
                }
                zos.closeEntry();
            }
            zos.finish();
            zos.flush();
        } finally {
            zos.close();
        }
    }

    private static String readString(ZipFile zf, String name) throws IOException {
        ZipEntry e = zf.getEntry(name);
        if (e == null) throw new IOException("Parte não encontrada: " + name);
        InputStream in = zf.getInputStream(e);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String s = new String(bo.toByteArray(), "UTF-8");
            if (!s.isEmpty() && s.charAt(0) == '\uFEFF') s = s.substring(1);
            return s;
        } finally {
            in.close();
        }
    }

    private static String patchWorkbook(String xml) {
        Matcher m = Pattern.compile("<calcPr\\b[^>]*?/?>").matcher(xml);
        if (m.find()) {
            String tag = m.group();
            String nt;
            if (tag.contains("fullCalcOnLoad")) {
                nt = tag.replaceAll("fullCalcOnLoad=\"[^\"]*\"", "fullCalcOnLoad=\"1\"");
            } else {
                nt = tag.replaceFirst("<calcPr", "<calcPr fullCalcOnLoad=\"1\"");
            }
            return xml.substring(0, m.start()) + nt + xml.substring(m.end());
        }
        String[] after = {"<oleSize", "<customWorkbookViews", "<pivotCaches", "<smartTagPr", "<smartTagTypes",
                "<webPublishing", "<fileRecoveryPr", "<webPublishObjects", "<extLst"};
        int at = -1;
        for (String a : after) {
            int i = xml.indexOf(a);
            if (i >= 0 && (at < 0 || i < at)) at = i;
        }
        if (at < 0) at = xml.lastIndexOf("</workbook>");
        if (at < 0) return xml;
        return xml.substring(0, at) + "<calcPr fullCalcOnLoad=\"1\"/>" + xml.substring(at);
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                default:
                    if (ch >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') sb.append(ch);
            }
        }
        return sb.toString();
    }

    static String numStr(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return "0";
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return Double.toString(d);
    }

    private static String cellXml(int r, int c, Cell cell) {
        if (cell == null) return null;
        if (cell.type == Cell.EMPTY && cell.formula == null && cell.style == 0) return null;
        StringBuilder sb = new StringBuilder("<c r=\"").append(Refs.cellName(r, c)).append('"');
        if (cell.style != 0) sb.append(" s=\"").append(cell.style).append('"');
        String tAttr = null;
        String inner;
        String f = cell.formula != null ? "<f>" + esc(cell.formula) + "</f>" : "";
        switch (cell.type) {
            case Cell.NUM:
                inner = f + "<v>" + numStr(cell.num) + "</v>";
                break;
            case Cell.STR:
                if (cell.formula != null) {
                    tAttr = "str";
                    inner = f + "<v>" + esc(cell.str) + "</v>";
                } else {
                    tAttr = "inlineStr";
                    inner = "<is><t xml:space=\"preserve\">" + esc(cell.str) + "</t></is>";
                }
                break;
            case Cell.BOOL:
                tAttr = "b";
                inner = f + "<v>" + (cell.num != 0 ? "1" : "0") + "</v>";
                break;
            case Cell.ERR:
                tAttr = "e";
                inner = f + "<v>" + esc(cell.str) + "</v>";
                break;
            default:
                inner = f;
        }
        if (tAttr != null) sb.append(" t=\"").append(tAttr).append('"');
        if (inner.isEmpty()) sb.append("/>");
        else sb.append('>').append(inner).append("</c>");
        return sb.toString();
    }

    private static String patchSheet(String xml, Sheet s) throws IOException {
        // fórmulas compartilhadas cujo "mestre" mudou: os dependentes viram fórmulas explícitas
        HashSet<Long> dirty = new HashSet<>(s.dirty);
        if (!s.brokenSi.isEmpty()) {
            for (java.util.Map.Entry<Long, Cell> en : s.cells.entrySet()) {
                Cell c = en.getValue();
                if (c.sharedSi >= 0 && !c.sharedMaster && s.brokenSi.contains(c.sharedSi)) dirty.add(en.getKey());
            }
        }

        int sd = xml.indexOf("<sheetData");
        if (sd < 0) throw new IOException("Formato de aba não suportado para salvar.");
        int tagEnd = xml.indexOf('>', sd);
        boolean selfClosing = xml.charAt(tagEnd - 1) == '/';
        String head, tail, inner;
        if (selfClosing) {
            head = xml.substring(0, sd) + "<sheetData>";
            inner = "";
            tail = xml.substring(tagEnd + 1);
        } else {
            int sdEnd = xml.indexOf("</sheetData>");
            if (sdEnd < 0) throw new IOException("Formato de aba não suportado para salvar.");
            head = xml.substring(0, tagEnd + 1);
            inner = xml.substring(tagEnd + 1, sdEnd);
            tail = xml.substring(sdEnd + "</sheetData>".length());
        }

        // linhas existentes
        TreeMap<Integer, String[]> rows = new TreeMap<>();   // r -> {tagInicial, corpo, texto original}
        int pos = 0;
        int prevRow = 0;
        while (true) {
            int rs = inner.indexOf("<row", pos);
            if (rs < 0) break;
            char nc = inner.charAt(rs + 4);
            if (nc != ' ' && nc != '>' && nc != '/') { pos = rs + 4; continue; }
            int te = inner.indexOf('>', rs);
            boolean sc = inner.charAt(te - 1) == '/';
            String startTag = inner.substring(rs, te + 1);
            String body;
            int endIdx;
            if (sc) {
                body = "";
                endIdx = te + 1;
            } else {
                int re = inner.indexOf("</row>", te);
                body = inner.substring(te + 1, re);
                endIdx = re + 6;
            }
            Matcher m = ROW_R.matcher(startTag);
            int r = m.find() ? Integer.parseInt(m.group(1)) : prevRow + 1;
            prevRow = r;
            rows.put(r, new String[]{startTag, body, inner.substring(rs, endIdx)});
            pos = endIdx;
        }

        // células alteradas, por linha
        TreeMap<Integer, TreeSet<Integer>> dirtyRows = new TreeMap<>();
        for (long k : dirty) {
            int r = Sheet.keyRow(k) + 1;
            TreeSet<Integer> set = dirtyRows.get(r);
            if (set == null) {
                set = new TreeSet<>();
                dirtyRows.put(r, set);
            }
            set.add(Sheet.keyCol(k));
        }

        TreeSet<Integer> allRows = new TreeSet<>(rows.keySet());
        allRows.addAll(dirtyRows.keySet());
        StringBuilder out = new StringBuilder(inner.length() + 1024);
        for (int r : allRows) {
            String[] row = rows.get(r);
            TreeSet<Integer> dcols = dirtyRows.get(r);
            if (dcols == null) {
                out.append(row[2]);
                continue;
            }
            String startTag;
            TreeMap<Integer, String> cells = new TreeMap<>();
            if (row != null) {
                startTag = row[0].replaceAll("\\sspans=\"[^\"]*\"", "");
                if (startTag.endsWith("/>")) startTag = startTag.substring(0, startTag.length() - 2).trim() + ">";
                parseCells(row[1], cells);
            } else {
                startTag = "<row r=\"" + r + "\">";
            }
            for (int c : dcols) {
                String t = cellXml(r - 1, c, s.get(r - 1, c));
                if (t == null) cells.remove(c);
                else cells.put(c, t);
            }
            out.append(startTag);
            for (String t : cells.values()) out.append(t);
            out.append("</row>");
        }

        String result = head + out + "</sheetData>" + tail;
        // dimensão
        s.recomputeUsed();
        if (s.usedRows > 0 && s.usedCols > 0) {
            String dim = "A1:" + Refs.cellName(s.usedRows - 1, s.usedCols - 1);
            result = result.replaceFirst("<dimension\\s+ref=\"[^\"]*\"\\s*/>",
                    Matcher.quoteReplacement("<dimension ref=\"" + dim + "\"/>"));
        }
        return result;
    }

    private static void parseCells(String body, TreeMap<Integer, String> cells) {
        int pos = 0;
        int nextCol = 0;
        while (true) {
            int cs = body.indexOf("<c", pos);
            if (cs < 0) break;
            char nc = body.charAt(cs + 2);
            if (nc != ' ' && nc != '>' && nc != '/') { pos = cs + 2; continue; }
            int te = body.indexOf('>', cs);
            boolean sc = body.charAt(te - 1) == '/';
            int end;
            if (sc) {
                end = te + 1;
            } else {
                int ce = body.indexOf("</c>", te);
                end = ce + 4;
            }
            String text = body.substring(cs, end);
            Matcher m = CELL_R.matcher(body.substring(cs, te + 1));
            int col;
            if (m.find()) col = Refs.colIndex(m.group(1));
            else col = nextCol;
            nextCol = col + 1;
            cells.put(col, text);
            pos = end;
        }
    }

    /** Cria um .xlsx em branco (uma aba vazia). */
    static void createBlank(File out) throws IOException {
        ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)));
        try {
            put(zos, "[Content_Types].xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                            + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                            + "</Types>");
            put(zos, "_rels/.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                            + "</Relationships>");
            put(zos, "xl/workbook.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                            + "<sheets><sheet name=\"Planilha1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            put(zos, "xl/_rels/workbook.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                            + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                            + "</Relationships>");
            put(zos, "xl/styles.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<fonts count=\"1\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                            + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
                            + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                            + "<cellXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/></cellXfs>"
                            + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
                            + "</styleSheet>");
            put(zos, "xl/worksheets/sheet1.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<sheetViews><sheetView workbookViewId=\"0\"/></sheetViews>"
                            + "<sheetData></sheetData></worksheet>");
            zos.finish();
        } finally {
            zos.close();
        }
    }

    private static void put(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes("UTF-8"));
        zos.closeEntry();
    }
}
