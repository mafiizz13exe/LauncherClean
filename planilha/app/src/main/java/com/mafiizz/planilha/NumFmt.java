package com.mafiizz.planilha;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DateFormatSymbols;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/** Formatos numéricos e de data do Excel. */
final class NumFmt {
    private NumFmt() {}

    static String builtin(int id) {
        boolean us = Locale.getDefault().getCountry().equals("US");
        switch (id) {
            case 0: return "General";
            case 1: return "0";
            case 2: return "0.00";
            case 3: return "#,##0";
            case 4: return "#,##0.00";
            case 9: return "0%";
            case 10: return "0.00%";
            case 11: return "0.00E+00";
            case 14: return us ? "m/d/yyyy" : "dd/mm/yyyy";
            case 15: return "d-mmm-yy";
            case 16: return "d-mmm";
            case 17: return "mmm-yy";
            case 18: return "h:mm AM/PM";
            case 19: return "h:mm:ss AM/PM";
            case 20: return "h:mm";
            case 21: return "h:mm:ss";
            case 22: return us ? "m/d/yyyy h:mm" : "dd/mm/yyyy h:mm";
            case 37: return "#,##0 ;(#,##0)";
            case 38: return "#,##0 ;[Red](#,##0)";
            case 39: return "#,##0.00;(#,##0.00)";
            case 40: return "#,##0.00;[Red](#,##0.00)";
            case 41: return "#,##0";
            case 42: return "#,##0";
            case 43: return "#,##0.00";
            case 44: return "#,##0.00";
            case 45: return "mm:ss";
            case 46: return "[h]:mm:ss";
            case 47: return "mm:ss.0";
            case 48: return "##0.0E+0";
            case 49: return "@";
            default: return null;
        }
    }

    private static char decSep() { return DecimalFormatSymbols.getInstance().getDecimalSeparator(); }
    private static char grpSep() { return DecimalFormatSymbols.getInstance().getGroupingSeparator(); }

    static String general(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "#NUM!";
        if (v == Math.rint(v) && Math.abs(v) < 1e11) return String.valueOf((long) v);
        double a = Math.abs(v);
        String s;
        if (a >= 1e11 || a < 1e-9) {
            s = String.format(Locale.US, "%.5E", v);
            int e = s.indexOf('E');
            String mant = s.substring(0, e);
            String exp = s.substring(e);
            if (mant.contains(".")) {
                mant = mant.replaceAll("0+$", "");
                if (mant.endsWith(".")) mant = mant.substring(0, mant.length() - 1);
            }
            s = mant + exp;
        } else {
            s = new BigDecimal(v).round(new MathContext(10)).stripTrailingZeros().toPlainString();
        }
        char d = decSep();
        return d == '.' ? s : s.replace('.', d);
    }

    /** Texto "cru" do número para o campo de edição (sempre com ponto decimal). */
    static String plain(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0";
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    static String format(double v, String code, boolean d1904) {
        if (code == null || code.equalsIgnoreCase("General") || code.equals("@")) return general(v);
        try {
            String[] secs = splitSections(code);
            String sec;
            double x = v;
            boolean negSign = false;
            if (secs.length == 1) {
                sec = secs[0];
                negSign = v < 0;
                x = Math.abs(v);
            } else if (secs.length == 2) {
                if (v < 0) { sec = secs[1]; x = -v; } else sec = secs[0];
            } else {
                if (v > 0) sec = secs[0];
                else if (v < 0) { sec = secs[1]; x = -v; }
                else sec = secs[2];
            }
            if (sec.trim().isEmpty()) return "";
            if (isDate(sec)) return formatDate(v, sec, d1904);
            String r = formatNumber(x, sec, negSign);
            return r == null ? general(v) : r;
        } catch (RuntimeException e) {
            return general(v);
        }
    }

    private static String[] splitSections(String code) {
        ArrayList<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean q = false;
        int br = 0;
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (ch == '"') q = !q;
            else if (!q && ch == '[') br++;
            else if (!q && ch == ']') br--;
            if (ch == ';' && !q && br == 0) {
                out.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        out.add(sb.toString());
        return out.toArray(new String[0]);
    }

    private static boolean isDate(String code) {
        boolean q = false;
        int n = code.length();
        for (int i = 0; i < n; i++) {
            char ch = code.charAt(i);
            if (ch == '"') { q = !q; continue; }
            if (q) continue;
            if (ch == '\\' || ch == '_' || ch == '*') { i++; continue; }
            if (ch == '[') {
                int j = code.indexOf(']', i);
                if (j < 0) break;
                String in = code.substring(i + 1, j).toLowerCase(Locale.US);
                if (in.equals("h") || in.equals("hh") || in.equals("m") || in.equals("mm")
                        || in.equals("s") || in.equals("ss")) return true;
                i = j;
                continue;
            }
            char l = Character.toLowerCase(ch);
            if (l == 'y' || l == 'd' || l == 'h' || l == 's' || l == 'm') return true;
            if (l == 'a' && (code.regionMatches(true, i, "am/pm", 0, 5) || code.regionMatches(true, i, "a/p", 0, 3)))
                return true;
        }
        return false;
    }

    // ------------------------------------------------------------ datas

    private static final class Tok {
        final char k;     // y m d h s  (letras)  L literal  P am/pm  F fração  E elapsed(h/m/s em t)
        final String t;
        final int len;
        boolean minute;
        Tok(char k, String t, int len) { this.k = k; this.t = t; this.len = len; }
    }

    private static String formatDate(double x, String code, boolean d1904) {
        if (x < 0) return "########";
        ArrayList<Tok> toks = new ArrayList<>();
        boolean ampm = false;
        int n = code.length();
        for (int i = 0; i < n; ) {
            char ch = code.charAt(i);
            if (ch == '"') {
                int j = code.indexOf('"', i + 1);
                if (j < 0) j = n;
                toks.add(new Tok('L', code.substring(i + 1, j), 0));
                i = j + 1;
            } else if (ch == '\\') {
                if (i + 1 < n) toks.add(new Tok('L', String.valueOf(code.charAt(i + 1)), 0));
                i += 2;
            } else if (ch == '_') {
                toks.add(new Tok('L', " ", 0));
                i += 2;
            } else if (ch == '*') {
                i += 2;
            } else if (ch == '[') {
                int j = code.indexOf(']', i);
                if (j < 0) j = n - 1;
                String in = code.substring(i + 1, j).toLowerCase(Locale.US);
                if (in.equals("h") || in.equals("hh")) toks.add(new Tok('E', "h", in.length()));
                else if (in.equals("m") || in.equals("mm")) toks.add(new Tok('E', "m", in.length()));
                else if (in.equals("s") || in.equals("ss")) toks.add(new Tok('E', "s", in.length()));
                i = j + 1;
            } else if (code.regionMatches(true, i, "AM/PM", 0, 5)) {
                toks.add(new Tok('P', "AM/PM", 5));
                ampm = true;
                i += 5;
            } else if (code.regionMatches(true, i, "A/P", 0, 3)) {
                toks.add(new Tok('P', "A/P", 3));
                ampm = true;
                i += 3;
            } else if ("ymdhsYMDHS".indexOf(ch) >= 0) {
                char l = Character.toLowerCase(ch);
                int j = i;
                while (j < n && Character.toLowerCase(code.charAt(j)) == l) j++;
                toks.add(new Tok(l, "", j - i));
                i = j;
            } else if (ch == '.' && i + 1 < n && code.charAt(i + 1) == '0' && !toks.isEmpty()
                    && (toks.get(toks.size() - 1).k == 's')) {
                int j = i + 1;
                while (j < n && code.charAt(j) == '0') j++;
                toks.add(new Tok('F', "", j - i - 1));
                i = j;
            } else {
                toks.add(new Tok('L', String.valueOf(ch), 0));
                i++;
            }
        }
        // mês x minuto
        for (int k = 0; k < toks.size(); k++) {
            Tok t = toks.get(k);
            if (t.k != 'm') continue;
            int p = k - 1;
            while (p >= 0 && toks.get(p).k == 'L') p--;
            int q = k + 1;
            while (q < toks.size() && toks.get(q).k == 'L') q++;
            if ((p >= 0 && (toks.get(p).k == 'h' || (toks.get(p).k == 'E' && toks.get(p).t.equals("h"))))
                    || (q < toks.size() && toks.get(q).k == 's')) t.minute = true;
        }

        double days = Math.floor(x);
        long secs = Math.round((x - days) * 86400.0);
        if (secs >= 86400) { secs -= 86400; days += 1; }
        long d = (long) days;
        if (d1904) d += 1462;
        GregorianCalendar cal = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        cal.clear();
        cal.set(1899, Calendar.DECEMBER, 30);
        cal.add(Calendar.DAY_OF_YEAR, (int) (d < 60 ? d + 1 : d));
        int hour = (int) (secs / 3600);
        int min = (int) ((secs % 3600) / 60);
        int sec = (int) (secs % 60);
        long totalSecs = Math.round(x * 86400.0);

        DateFormatSymbols sym = DateFormatSymbols.getInstance();
        StringBuilder sb = new StringBuilder();
        for (Tok t : toks) {
            switch (t.k) {
                case 'L': sb.append(t.t); break;
                case 'y':
                    if (t.len <= 2) sb.append(pad(cal.get(Calendar.YEAR) % 100, 2));
                    else sb.append(cal.get(Calendar.YEAR));
                    break;
                case 'm':
                    if (t.minute) {
                        sb.append(t.len >= 2 ? pad(min, 2) : String.valueOf(min));
                    } else {
                        int mo = cal.get(Calendar.MONTH);
                        if (t.len == 1) sb.append(mo + 1);
                        else if (t.len == 2) sb.append(pad(mo + 1, 2));
                        else if (t.len == 3) sb.append(sym.getShortMonths()[mo]);
                        else if (t.len == 4) sb.append(sym.getMonths()[mo]);
                        else sb.append(sym.getMonths()[mo].substring(0, 1).toUpperCase());
                    }
                    break;
                case 'd':
                    if (t.len == 1) sb.append(cal.get(Calendar.DAY_OF_MONTH));
                    else if (t.len == 2) sb.append(pad(cal.get(Calendar.DAY_OF_MONTH), 2));
                    else if (t.len == 3) sb.append(sym.getShortWeekdays()[cal.get(Calendar.DAY_OF_WEEK)]);
                    else sb.append(sym.getWeekdays()[cal.get(Calendar.DAY_OF_WEEK)]);
                    break;
                case 'h': {
                    int h = hour;
                    if (ampm) h = h % 12 == 0 ? 12 : h % 12;
                    sb.append(t.len >= 2 ? pad(h, 2) : String.valueOf(h));
                    break;
                }
                case 's':
                    sb.append(t.len >= 2 ? pad(sec, 2) : String.valueOf(sec));
                    break;
                case 'F': {
                    sb.append(decSep());
                    for (int i = 0; i < t.len; i++) sb.append('0');
                    break;
                }
                case 'P': {
                    boolean pm = hour >= 12;
                    if (t.t.equals("AM/PM")) sb.append(pm ? "PM" : "AM");
                    else sb.append(pm ? "P" : "A");
                    break;
                }
                case 'E': {
                    long val = t.t.equals("h") ? totalSecs / 3600 : (t.t.equals("m") ? totalSecs / 60 : totalSecs);
                    sb.append(t.len >= 2 ? pad((int) val, 2) : String.valueOf(val));
                    break;
                }
                default: break;
            }
        }
        return sb.toString();
    }

    private static String pad(int v, int w) {
        String s = String.valueOf(v);
        while (s.length() < w) s = "0" + s;
        return s;
    }

    // ------------------------------------------------------------ números

    private static final class It {
        final char k;   // P placeholder, D ponto decimal, C vírgula, L literal
        final String t;
        It(char k, String t) { this.k = k; this.t = t; }
    }

    private static String formatNumber(double x, String code, boolean negSign) {
        ArrayList<It> items = new ArrayList<>();
        int pct = 0;
        boolean exp = false;
        char expSign = '+';
        int expDigits = 0;
        boolean seenD = false;
        int n = code.length();
        for (int i = 0; i < n; i++) {
            char ch = code.charAt(i);
            if (ch == '"') {
                int j = code.indexOf('"', i + 1);
                if (j < 0) j = n;
                items.add(new It('L', code.substring(i + 1, j)));
                i = j;
            } else if (ch == '\\') {
                if (i + 1 < n) items.add(new It('L', String.valueOf(code.charAt(i + 1))));
                i++;
            } else if (ch == '_') {
                items.add(new It('L', " "));
                i++;
            } else if (ch == '*') {
                i++;
            } else if (ch == '[') {
                int j = code.indexOf(']', i);
                if (j < 0) j = n - 1;
                String in = code.substring(i + 1, j);
                if (in.startsWith("$")) {
                    int dash = in.indexOf('-');
                    String sym = dash > 0 ? in.substring(1, dash) : in.substring(1);
                    if (!sym.isEmpty()) items.add(new It('L', sym));
                }
                i = j;
            } else if (ch == '#' || ch == '0' || ch == '?') {
                items.add(new It('P', String.valueOf(ch)));
            } else if (ch == '.' && !seenD) {
                seenD = true;
                items.add(new It('D', "."));
            } else if (ch == ',') {
                items.add(new It('C', ","));
            } else if (ch == '%') {
                pct++;
                items.add(new It('L', "%"));
            } else if ((ch == 'E' || ch == 'e') && i + 1 < n && (code.charAt(i + 1) == '+' || code.charAt(i + 1) == '-')) {
                exp = true;
                expSign = code.charAt(i + 1);
                for (int j = i + 2; j < n && code.charAt(j) == '0'; j++) expDigits++;
                break;
            } else if (ch == '/' ) {
                return null;   // frações: usa o formato geral
            } else {
                items.add(new It('L', String.valueOf(ch)));
            }
        }

        int firstP = -1, lastP = -1, dIdx = -1;
        for (int i = 0; i < items.size(); i++) {
            It it = items.get(i);
            if (it.k == 'P') {
                if (firstP < 0) firstP = i;
                lastP = i;
            } else if (it.k == 'D' && dIdx < 0) {
                dIdx = i;
            }
        }
        if (firstP < 0) {
            StringBuilder lit = new StringBuilder();
            for (It it : items) if (it.k == 'L') lit.append(it.t);
            return lit.toString();
        }
        int lastIntP = -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).k == 'P' && (dIdx < 0 || i < dIdx)) lastIntP = i;
        }
        int decimals = 0, minFrac = 0, minInt = 0;
        for (int i = 0; i < items.size(); i++) {
            It it = items.get(i);
            if (it.k != 'P') continue;
            if (dIdx >= 0 && i > dIdx) {
                decimals++;
                if (it.t.equals("0")) minFrac++;
            } else if (it.t.equals("0")) {
                minInt++;
            }
        }
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < firstP; i++) if (items.get(i).k == 'L') prefix.append(items.get(i).t);
        StringBuilder suffix = new StringBuilder();
        for (int i = lastP + 1; i < items.size(); i++) if (items.get(i).k == 'L') suffix.append(items.get(i).t);

        String sign = negSign ? "-" : "";
        char dec = decSep();

        if (exp) {
            double v = x * Math.pow(100, pct);
            String s = String.format(Locale.US, "%." + decimals + "E", v);
            int e = s.indexOf('E');
            String mant = s.substring(0, e);
            int ex = Integer.parseInt(s.substring(e + 1));
            String es = String.valueOf(Math.abs(ex));
            while (es.length() < expDigits) es = "0" + es;
            String esign = ex < 0 ? "-" : (expSign == '+' ? "+" : "");
            if (dec != '.') mant = mant.replace('.', dec);
            return sign + prefix + mant + "E" + esign + es + suffix;
        }

        int trailing = 0;
        for (int i = lastIntP + 1; i < items.size() && items.get(i).k == 'C'; i++) trailing++;
        boolean grouping = false, interleaved = false;
        for (int i = firstP; i <= lastIntP; i++) {
            if (items.get(i).k == 'C') grouping = true;
            if (items.get(i).k == 'L') interleaved = true;
        }

        double v = x * Math.pow(100, pct) / Math.pow(1000, trailing);
        BigDecimal bd = BigDecimal.valueOf(v).setScale(decimals, RoundingMode.HALF_UP).abs();
        String s = bd.toPlainString();
        String intStr = s;
        String frac = "";
        int dot = s.indexOf('.');
        if (dot >= 0) {
            intStr = s.substring(0, dot);
            frac = s.substring(dot + 1);
        }
        while (frac.length() > minFrac && frac.endsWith("0")) frac = frac.substring(0, frac.length() - 1);
        if (intStr.equals("0") && minInt == 0) intStr = "";

        String intPart;
        if (interleaved && !grouping) {
            StringBuilder rev = new StringBuilder();
            int di = intStr.length() - 1;
            for (int k = lastIntP; k >= firstP; k--) {
                It it = items.get(k);
                if (it.k == 'P') {
                    if (di >= 0) rev.append(intStr.charAt(di--));
                    else if (it.t.equals("0")) rev.append('0');
                    else if (it.t.equals("?")) rev.append(' ');
                } else if (it.k == 'L') {
                    rev.append(new StringBuilder(it.t).reverse());
                }
            }
            while (di >= 0) rev.append(intStr.charAt(di--));
            intPart = rev.reverse().toString();
        } else {
            StringBuilder ib = new StringBuilder(intStr);
            while (ib.length() < minInt) ib.insert(0, '0');
            if (grouping) {
                char g = grpSep();
                for (int p = ib.length() - 3; p > 0; p -= 3) ib.insert(p, g);
            }
            intPart = ib.toString();
        }
        String out = sign + prefix + intPart + (frac.isEmpty() ? "" : dec + frac) + suffix;
        return out;
    }
}
