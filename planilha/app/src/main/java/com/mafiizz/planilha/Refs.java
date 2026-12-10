package com.mafiizz.planilha;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Refs {
    private Refs() {}

    private static final Pattern REF = Pattern.compile("^(\\$?)([A-Za-z]{1,3})(\\$?)([0-9]+)$");

    static String colName(int c) {
        StringBuilder sb = new StringBuilder();
        c++;
        while (c > 0) {
            int m = (c - 1) % 26;
            sb.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return sb.toString();
    }

    static int colIndex(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = Character.toUpperCase(s.charAt(i));
            if (ch < 'A' || ch > 'Z') return -1;
            n = n * 26 + (ch - 'A' + 1);
        }
        return n - 1;
    }

    static String cellName(int r, int c) { return colName(c) + (r + 1); }

    /** "B3" ou "$B$3" -> {linha, coluna} (base 0), ou null. */
    static int[] parse(String ref) {
        if (ref == null) return null;
        Matcher m = REF.matcher(ref);
        if (!m.matches()) return null;
        int c = colIndex(m.group(2));
        int r;
        try {
            r = Integer.parseInt(m.group(4)) - 1;
        } catch (NumberFormatException e) {
            return null;
        }
        if (c < 0 || c > 16383 || r < 0 || r > 1048575) return null;
        return new int[]{r, c};
    }

    /** Desloca as referências relativas de uma fórmula (para fórmulas compartilhadas e colar). */
    static String shift(String f, int dr, int dc) {
        if (dr == 0 && dc == 0) return f;
        StringBuilder out = new StringBuilder();
        int n = f.length();
        int i = 0;
        while (i < n) {
            char ch = f.charAt(i);
            if (ch == '"') {
                int j = i + 1;
                while (j < n) {
                    if (f.charAt(j) == '"') {
                        if (j + 1 < n && f.charAt(j + 1) == '"') { j += 2; continue; }
                        break;
                    }
                    j++;
                }
                int end = Math.min(j + 1, n);
                out.append(f, i, end);
                i = end;
                continue;
            }
            if (ch == '\'') {
                int j = i + 1;
                while (j < n && f.charAt(j) != '\'') j++;
                int end = Math.min(j + 1, n);
                out.append(f, i, end);
                i = end;
                continue;
            }
            if (Character.isLetterOrDigit(ch) || ch == '$' || ch == '_' || ch == '.') {
                int j = i;
                while (j < n) {
                    char d = f.charAt(j);
                    if (Character.isLetterOrDigit(d) || d == '$' || d == '_' || d == '.') j++;
                    else break;
                }
                String tok = f.substring(i, j);
                boolean notRef = j < n && (f.charAt(j) == '(' || f.charAt(j) == '!');
                Matcher m = REF.matcher(tok);
                if (!notRef && m.matches()) {
                    boolean absC = !m.group(1).isEmpty();
                    boolean absR = !m.group(3).isEmpty();
                    int c = colIndex(m.group(2));
                    int r = Integer.parseInt(m.group(4)) - 1;
                    if (!absC) c += dc;
                    if (!absR) r += dr;
                    if (c < 0 || r < 0 || c > 16383 || r > 1048575) {
                        out.append("#REF!");
                    } else {
                        out.append(absC ? "$" : "").append(colName(c))
                                .append(absR ? "$" : "").append(r + 1);
                    }
                } else {
                    out.append(tok);
                }
                i = j;
                continue;
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }
}
