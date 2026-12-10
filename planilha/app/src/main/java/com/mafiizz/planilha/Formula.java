package com.mafiizz.planilha;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.regex.Pattern;

/** Interpretador de fórmulas (conjunto básico). O que não for suportado mantém o valor já salvo. */
final class Formula {
    private Formula() {}

    static final Object BAD = new Object();

    static final class Err {
        final String code;
        Err(String c) { code = c; }
    }

    static final class ErrEx extends RuntimeException {
        final String code;
        ErrEx(String c) { super(c); code = c; }
    }

    static final class Unsupported extends RuntimeException {
        Unsupported(String m) { super(m); }
    }

    static final class Range {
        final Sheet sh;
        final int r1, c1, r2, c2;
        Range(Sheet sh, int r1, int c1, int r2, int c2) {
            this.sh = sh;
            this.r1 = Math.min(r1, r2);
            this.c1 = Math.min(c1, c2);
            this.r2 = Math.max(r1, r2);
            this.c2 = Math.max(c1, c2);
        }
    }

    interface Node { Object ev(Ev e); }
    interface CellSink { void accept(Object v); }
    interface Pred { boolean test(Object v); }

    static Object raw(Cell c) {
        switch (c.type) {
            case Cell.NUM: return c.num;
            case Cell.STR: return c.str;
            case Cell.BOOL: return c.num != 0;
            case Cell.ERR: return new Err(c.str);
            default: return null;
        }
    }

    // ------------------------------------------------------------ contexto

    static final class Ev {
        final Workbook wb;
        final Sheet sheet;
        final Recalc rc;

        Ev(Workbook wb, Sheet sheet, Recalc rc) {
            this.wb = wb;
            this.sheet = sheet;
            this.rc = rc;
        }

        Object val(Node n) {
            Object v = n.ev(this);
            if (v instanceof Range) v = scalar((Range) v);
            if (v instanceof Err) throw new ErrEx(((Err) v).code);
            return v;
        }

        Object scalar(Range r) { return cellValue(r.sh, r.r1, r.c1); }

        Sheet resolve(String name) {
            Sheet sh = name == null ? sheet : wb.sheetByName(name);
            if (sh == null) throw new ErrEx("#REF!");
            try {
                wb.ensureLoaded(sh);
            } catch (IOException ex) {
                throw new Unsupported("aba");
            }
            return sh;
        }

        Object cellValue(Sheet sh, int r, int c) {
            Cell cell = sh.get(r, c);
            if (cell == null) return null;
            if (cell.formula != null && rc != null) return rc.valueOf(wb, sh, r, c, cell);
            return raw(cell);
        }
    }

    static final class Recalc {
        final IdentityHashMap<Cell, Object> memo = new IdentityHashMap<>();
        final IdentityHashMap<Cell, Boolean> visiting = new IdentityHashMap<>();
        boolean unsupportedUser;
        boolean changed;

        Object valueOf(Workbook wb, Sheet sh, int r, int c, Cell cell) {
            if (memo.containsKey(cell)) return memo.get(cell);
            if (visiting.containsKey(cell)) return 0.0;
            visiting.put(cell, Boolean.TRUE);
            Object res = null;
            boolean unsupported = false;
            try {
                Object a = cell.ast;
                if (a == null) {
                    try {
                        a = parse(cell.formula);
                    } catch (Unsupported u) {
                        a = BAD;
                    }
                    cell.ast = a;
                }
                if (a == BAD) throw new Unsupported("x");
                Ev ev = new Ev(wb, sh, this);
                Object v = ((Node) a).ev(ev);
                if (v instanceof Range) v = ev.scalar((Range) v);
                res = v == null ? (Object) 0.0 : v;
            } catch (ErrEx ex) {
                res = new Err(ex.code);
            } catch (RuntimeException ex) {
                unsupported = true;
                res = raw(cell);
            } finally {
                visiting.remove(cell);
            }
            if (unsupported) {
                if (cell.fresh) {
                    cell.type = Cell.ERR;
                    cell.str = "#NAME?";
                    cell.disp = null;
                    unsupportedUser = true;
                    changed = true;
                    sh.dirty.add(Sheet.key(r, c));
                    res = new Err("#NAME?");
                }
            } else {
                setCached(sh, r, c, cell, res);
            }
            cell.fresh = false;
            if (res == null) res = 0.0;
            memo.put(cell, res);
            return res;
        }

        private void setCached(Sheet sh, int r, int c, Cell cell, Object res) {
            byte t = Cell.NUM;
            double n = 0;
            String s = null;
            if (res instanceof Double) {
                n = (Double) res;
                if (Double.isNaN(n) || Double.isInfinite(n)) { t = Cell.ERR; s = "#NUM!"; n = 0; }
            } else if (res instanceof String) {
                t = Cell.STR;
                s = (String) res;
            } else if (res instanceof Boolean) {
                t = Cell.BOOL;
                n = ((Boolean) res) ? 1 : 0;
            } else if (res instanceof Err) {
                t = Cell.ERR;
                s = ((Err) res).code;
            }
            boolean sameNum = Math.abs(cell.num - n) <= 1e-12 * Math.max(1.0, Math.abs(n));
            boolean sameStr = s == null ? cell.str == null : s.equals(cell.str);
            if (cell.type == t && sameNum && sameStr) return;
            cell.type = t;
            cell.num = n;
            cell.str = s;
            cell.disp = null;
            changed = true;
            sh.dirty.add(Sheet.key(r, c));
        }
    }

    // ------------------------------------------------------------ conversões

    static double num(Object v) {
        if (v == null) return 0;
        if (v instanceof Double) return (Double) v;
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        if (v instanceof String) {
            String s = ((String) v).trim();
            if (s.isEmpty()) throw new ErrEx("#VALUE!");
            try {
                return Double.parseDouble(s.replace(',', '.'));
            } catch (NumberFormatException e) {
                throw new ErrEx("#VALUE!");
            }
        }
        if (v instanceof Err) throw new ErrEx(((Err) v).code);
        throw new ErrEx("#VALUE!");
    }

    static String str(Object v) {
        if (v == null) return "";
        if (v instanceof String) return (String) v;
        if (v instanceof Double) return NumFmt.general((Double) v);
        if (v instanceof Boolean) return ((Boolean) v) ? "TRUE" : "FALSE";
        if (v instanceof Err) throw new ErrEx(((Err) v).code);
        return String.valueOf(v);
    }

    static boolean bool(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Double) return (Double) v != 0;
        if (v instanceof String) {
            String s = ((String) v).trim();
            if (s.equalsIgnoreCase("TRUE")) return true;
            if (s.equalsIgnoreCase("FALSE")) return false;
        }
        throw new ErrEx("#VALUE!");
    }

    private static int rank(Object o) {
        if (o == null || o instanceof Double) return 1;
        if (o instanceof String) return 2;
        return 3;
    }

    static int cmpValues(Object a, Object b) {
        if (a == null) a = b instanceof String ? (Object) "" : (b instanceof Boolean ? (Object) Boolean.FALSE : (Object) 0.0);
        if (b == null) b = a instanceof String ? (Object) "" : (a instanceof Boolean ? (Object) Boolean.FALSE : (Object) 0.0);
        int ra = rank(a), rb = rank(b);
        if (ra != rb) return ra < rb ? -1 : 1;
        if (a instanceof Double) return Double.compare((Double) a, (Double) b);
        if (a instanceof String) return ((String) a).compareToIgnoreCase((String) b);
        return Boolean.compare((Boolean) a, (Boolean) b);
    }

    private static Object compare(Object a, Object b, String op) {
        int c = cmpValues(a, b);
        switch (op) {
            case "=": return c == 0;
            case "<>": return c != 0;
            case "<": return c < 0;
            case ">": return c > 0;
            case "<=": return c <= 0;
            default: return c >= 0;
        }
    }

    private static double arith(char op, double a, double b) {
        switch (op) {
            case '+': return a + b;
            case '-': return a - b;
            case '*': return a * b;
            case '/':
                if (b == 0) throw new ErrEx("#DIV/0!");
                return a / b;
            default: return Math.pow(a, b);
        }
    }

    // ------------------------------------------------------------ análise

    static Node parse(String src) {
        try {
            Parser p = new Parser(src);
            Node n = p.expr();
            p.ws();
            if (p.pos < p.s.length()) throw new Unsupported("sintaxe");
            return n;
        } catch (Unsupported u) {
            throw u;
        } catch (RuntimeException ex) {
            throw new Unsupported("sintaxe");
        }
    }

    private static final class Parser {
        final String s;
        int pos;

        Parser(String s) { this.s = s; }

        void ws() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }

        boolean eat(String t) {
            ws();
            if (s.startsWith(t, pos)) { pos += t.length(); return true; }
            return false;
        }

        Node expr() {
            Node l = cat();
            for (;;) {
                ws();
                String op = null;
                if (s.startsWith("<=", pos)) op = "<=";
                else if (s.startsWith(">=", pos)) op = ">=";
                else if (s.startsWith("<>", pos)) op = "<>";
                else if (s.startsWith("<", pos)) op = "<";
                else if (s.startsWith(">", pos)) op = ">";
                else if (s.startsWith("=", pos)) op = "=";
                if (op == null) return l;
                pos += op.length();
                final Node a = l;
                final Node b = cat();
                final String o = op;
                l = new Node() {
                    @Override public Object ev(Ev e) { return compare(e.val(a), e.val(b), o); }
                };
            }
        }

        Node cat() {
            Node l = add();
            while (eat("&")) {
                final Node a = l;
                final Node b = add();
                l = new Node() {
                    @Override public Object ev(Ev e) { return str(e.val(a)) + str(e.val(b)); }
                };
            }
            return l;
        }

        Node add() {
            Node l = mul();
            for (;;) {
                ws();
                if (pos >= s.length()) return l;
                char c = s.charAt(pos);
                if (c != '+' && c != '-') return l;
                pos++;
                final char op = c;
                final Node a = l;
                final Node b = mul();
                l = new Node() {
                    @Override public Object ev(Ev e) { return arith(op, num(e.val(a)), num(e.val(b))); }
                };
            }
        }

        Node mul() {
            Node l = pow();
            for (;;) {
                ws();
                if (pos >= s.length()) return l;
                char c = s.charAt(pos);
                if (c != '*' && c != '/') return l;
                pos++;
                final char op = c;
                final Node a = l;
                final Node b = pow();
                l = new Node() {
                    @Override public Object ev(Ev e) { return arith(op, num(e.val(a)), num(e.val(b))); }
                };
            }
        }

        Node pow() {
            Node l = unary();
            while (eat("^")) {
                final Node a = l;
                final Node b = unary();
                l = new Node() {
                    @Override public Object ev(Ev e) { return arith('^', num(e.val(a)), num(e.val(b))); }
                };
            }
            return l;
        }

        Node unary() {
            ws();
            if (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == '-') {
                    pos++;
                    final Node n = unary();
                    return new Node() {
                        @Override public Object ev(Ev e) { return -num(e.val(n)); }
                    };
                }
                if (c == '+') {
                    pos++;
                    return unary();
                }
            }
            return pct();
        }

        Node pct() {
            Node n = primary();
            while (eat("%")) {
                final Node a = n;
                n = new Node() {
                    @Override public Object ev(Ev e) { return num(e.val(a)) / 100.0; }
                };
            }
            return n;
        }

        private boolean idChar(char c) {
            return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '$';
        }

        Node primary() {
            ws();
            final int len = s.length();
            if (pos >= len) throw new Unsupported("fim");
            char ch = s.charAt(pos);
            if (ch == '(') {
                pos++;
                Node n = expr();
                if (!eat(")")) throw new Unsupported(")");
                return n;
            }
            if (ch == '"') {
                pos++;
                StringBuilder sb = new StringBuilder();
                for (;;) {
                    if (pos >= len) throw new Unsupported("aspas");
                    char d = s.charAt(pos++);
                    if (d == '"') {
                        if (pos < len && s.charAt(pos) == '"') { sb.append('"'); pos++; }
                        else break;
                    } else {
                        sb.append(d);
                    }
                }
                final String str = sb.toString();
                return new Node() { @Override public Object ev(Ev e) { return str; } };
            }
            if (Character.isDigit(ch) || ch == '.') {
                int st = pos;
                while (pos < len && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
                if (pos < len && (s.charAt(pos) == 'E' || s.charAt(pos) == 'e')) {
                    int save = pos;
                    pos++;
                    if (pos < len && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                    int ds = pos;
                    while (pos < len && Character.isDigit(s.charAt(pos))) pos++;
                    if (ds == pos) pos = save;
                }
                final Double d = Double.valueOf(s.substring(st, pos));
                return new Node() { @Override public Object ev(Ev e) { return d; } };
            }
            if (ch == '#') {
                int st = pos;
                pos++;
                while (pos < len && (Character.isLetterOrDigit(s.charAt(pos)) || "/!?".indexOf(s.charAt(pos)) >= 0)) pos++;
                final Err er = new Err(s.substring(st, pos).toUpperCase());
                return new Node() { @Override public Object ev(Ev e) { return er; } };
            }
            String sheetName = null;
            if (ch == '\'') {
                pos++;
                StringBuilder sb = new StringBuilder();
                for (;;) {
                    if (pos >= len) throw new Unsupported("aba");
                    char d = s.charAt(pos++);
                    if (d == '\'') {
                        if (pos < len && s.charAt(pos) == '\'') { sb.append('\''); pos++; }
                        else break;
                    } else {
                        sb.append(d);
                    }
                }
                if (pos >= len || s.charAt(pos) != '!') throw new Unsupported("aba");
                pos++;
                sheetName = sb.toString();
            }
            int st = pos;
            while (pos < len && idChar(s.charAt(pos))) pos++;
            String tok = s.substring(st, pos);
            if (tok.isEmpty()) throw new Unsupported("token");
            if (sheetName == null && pos < len && s.charAt(pos) == '!') {
                sheetName = tok;
                pos++;
                st = pos;
                while (pos < len && idChar(s.charAt(pos))) pos++;
                tok = s.substring(st, pos);
            }
            if (sheetName == null && pos < len && s.charAt(pos) == '(') {
                pos++;
                final ArrayList<Node> args = new ArrayList<>();
                ws();
                if (pos < len && s.charAt(pos) == ')') {
                    pos++;
                } else {
                    for (;;) {
                        args.add(expr());
                        ws();
                        if (pos < len && (s.charAt(pos) == ',' || s.charAt(pos) == ';')) { pos++; continue; }
                        if (pos < len && s.charAt(pos) == ')') { pos++; break; }
                        throw new Unsupported("args");
                    }
                }
                final String fname = tok.toUpperCase();
                return new Node() { @Override public Object ev(Ev e) { return call(fname, args, e); } };
            }
            if (sheetName == null && tok.equalsIgnoreCase("TRUE")) {
                return new Node() { @Override public Object ev(Ev e) { return Boolean.TRUE; } };
            }
            if (sheetName == null && tok.equalsIgnoreCase("FALSE")) {
                return new Node() { @Override public Object ev(Ev e) { return Boolean.FALSE; } };
            }
            final int[] a = Refs.parse(tok);
            if (a == null) throw new Unsupported("nome");
            final String sn = sheetName;
            if (pos < len && s.charAt(pos) == ':') {
                pos++;
                int st2 = pos;
                while (pos < len && idChar(s.charAt(pos))) pos++;
                final int[] b = Refs.parse(s.substring(st2, pos));
                if (b == null) throw new Unsupported("faixa");
                return new Node() {
                    @Override public Object ev(Ev e) {
                        return new Range(e.resolve(sn), a[0], a[1], b[0], b[1]);
                    }
                };
            }
            return new Node() {
                @Override public Object ev(Ev e) {
                    return e.cellValue(e.resolve(sn), a[0], a[1]);
                }
            };
        }
    }

    // ------------------------------------------------------------ funções

    private static void each(Ev e, Range r, CellSink sink) {
        int r2 = r.r2, c2 = r.c2;
        if (r.sh.loaded) {
            r2 = Math.min(r2, Math.max(r.r1, r.sh.usedRows - 1));
            c2 = Math.min(c2, Math.max(r.c1, r.sh.usedCols - 1));
        }
        for (int rr = r.r1; rr <= r2; rr++) {
            for (int cc = r.c1; cc <= c2; cc++) sink.accept(e.cellValue(r.sh, rr, cc));
        }
    }

    private static ArrayList<Double> numbers(Ev e, List<Node> args) {
        final ArrayList<Double> out = new ArrayList<>();
        for (Node n : args) {
            Object v = n.ev(e);
            if (v instanceof Range) {
                each(e, (Range) v, new CellSink() {
                    @Override public void accept(Object x) {
                        if (x instanceof Double) out.add((Double) x);
                        else if (x instanceof Err) throw new ErrEx(((Err) x).code);
                    }
                });
            } else if (v instanceof Err) {
                throw new ErrEx(((Err) v).code);
            } else if (v != null) {
                out.add(num(v));
            }
        }
        return out;
    }

    private static void need(List<Node> a, int min) {
        if (a.size() < min) throw new Unsupported("args");
    }

    private static double round(double x, int digits, int mode) {
        if (Double.isNaN(x) || Double.isInfinite(x)) return x;
        RoundingMode rm = mode == 0 ? RoundingMode.HALF_UP : (mode == 1 ? RoundingMode.UP : RoundingMode.DOWN);
        return BigDecimal.valueOf(x).setScale(digits, rm).doubleValue();
    }

    private static Double parseD(String s) {
        try {
            return Double.valueOf(s.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Pred crit(Object c) {
        if (c instanceof Double) {
            final double d = (Double) c;
            return new Pred() {
                @Override public boolean test(Object v) { return v instanceof Double && Math.abs((Double) v - d) < 1e-12; }
            };
        }
        if (c instanceof Boolean) {
            final boolean b = (Boolean) c;
            return new Pred() {
                @Override public boolean test(Object v) { return v instanceof Boolean && (Boolean) v == b; }
            };
        }
        String s = str(c);
        String op = "=";
        String rest = s;
        if (s.startsWith("<=")) { op = "<="; rest = s.substring(2); }
        else if (s.startsWith(">=")) { op = ">="; rest = s.substring(2); }
        else if (s.startsWith("<>")) { op = "<>"; rest = s.substring(2); }
        else if (s.startsWith("<")) { op = "<"; rest = s.substring(1); }
        else if (s.startsWith(">")) { op = ">"; rest = s.substring(1); }
        else if (s.startsWith("=")) { op = "="; rest = s.substring(1); }
        final String o = op;
        final Double nd = rest.trim().isEmpty() ? null : parseD(rest);
        if (nd != null) {
            final double d = nd;
            return new Pred() {
                @Override public boolean test(Object v) {
                    if (!(v instanceof Double)) return o.equals("<>");
                    double x = (Double) v;
                    switch (o) {
                        case "=": return Math.abs(x - d) < 1e-12;
                        case "<>": return Math.abs(x - d) >= 1e-12;
                        case "<": return x < d;
                        case ">": return x > d;
                        case "<=": return x <= d;
                        default: return x >= d;
                    }
                }
            };
        }
        final String t = rest.toLowerCase();
        final Pattern pat = (t.contains("*") || t.contains("?"))
                ? Pattern.compile(Pattern.quote(t).replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q"))
                : null;
        return new Pred() {
            @Override public boolean test(Object v) {
                String x = v == null ? "" : (v instanceof String ? ((String) v).toLowerCase() : str(v).toLowerCase());
                boolean m = pat != null ? pat.matcher(x).matches() : x.equals(t);
                if (o.equals("<>")) return !m;
                return o.equals("=") && m;
            }
        };
    }

    static Object call(String name, List<Node> a, Ev e) {
        switch (name) {
            case "SUM": {
                double s = 0;
                for (double d : numbers(e, a)) s += d;
                return s;
            }
            case "AVERAGE": {
                ArrayList<Double> l = numbers(e, a);
                if (l.isEmpty()) throw new ErrEx("#DIV/0!");
                double s = 0;
                for (double d : l) s += d;
                return s / l.size();
            }
            case "MIN":
            case "MAX": {
                ArrayList<Double> l = numbers(e, a);
                if (l.isEmpty()) return 0.0;
                double m = l.get(0);
                for (double d : l) m = name.equals("MIN") ? Math.min(m, d) : Math.max(m, d);
                return m;
            }
            case "PRODUCT": {
                double p = 1;
                for (double d : numbers(e, a)) p *= d;
                return p;
            }
            case "COUNT": {
                final int[] cnt = {0};
                for (Node n : a) {
                    Object v = n.ev(e);
                    if (v instanceof Range) {
                        each(e, (Range) v, new CellSink() {
                            @Override public void accept(Object x) { if (x instanceof Double) cnt[0]++; }
                        });
                    } else if (v instanceof Double) {
                        cnt[0]++;
                    }
                }
                return (double) cnt[0];
            }
            case "COUNTA": {
                final int[] cnt = {0};
                for (Node n : a) {
                    Object v = n.ev(e);
                    if (v instanceof Range) {
                        each(e, (Range) v, new CellSink() {
                            @Override public void accept(Object x) { if (x != null) cnt[0]++; }
                        });
                    } else if (v != null) {
                        cnt[0]++;
                    }
                }
                return (double) cnt[0];
            }
            case "COUNTIF":
            case "SUMIF": {
                need(a, 2);
                Object rv = a.get(0).ev(e);
                if (!(rv instanceof Range)) throw new Unsupported("faixa");
                Range r = (Range) rv;
                Pred p = crit(e.val(a.get(1)));
                Range sr = r;
                if (name.equals("SUMIF") && a.size() > 2) {
                    Object sv = a.get(2).ev(e);
                    if (!(sv instanceof Range)) throw new Unsupported("faixa");
                    sr = (Range) sv;
                }
                int r2 = r.r2, c2 = r.c2;
                if (r.sh.loaded) {
                    r2 = Math.min(r2, Math.max(r.r1, r.sh.usedRows - 1));
                    c2 = Math.min(c2, Math.max(r.c1, r.sh.usedCols - 1));
                }
                double total = 0;
                int count = 0;
                for (int rr = r.r1; rr <= r2; rr++) {
                    for (int cc = r.c1; cc <= c2; cc++) {
                        Object v = e.cellValue(r.sh, rr, cc);
                        if (!p.test(v)) continue;
                        count++;
                        if (name.equals("SUMIF")) {
                            Object sv = e.cellValue(sr.sh, sr.r1 + (rr - r.r1), sr.c1 + (cc - r.c1));
                            if (sv instanceof Double) total += (Double) sv;
                        }
                    }
                }
                return name.equals("SUMIF") ? total : (double) count;
            }
            case "ABS": need(a, 1); return Math.abs(num(e.val(a.get(0))));
            case "INT": need(a, 1); return Math.floor(num(e.val(a.get(0))));
            case "SQRT": {
                need(a, 1);
                double x = num(e.val(a.get(0)));
                if (x < 0) throw new ErrEx("#NUM!");
                return Math.sqrt(x);
            }
            case "POWER": need(a, 2); return Math.pow(num(e.val(a.get(0))), num(e.val(a.get(1))));
            case "MOD": {
                need(a, 2);
                double n = num(e.val(a.get(0))), d = num(e.val(a.get(1)));
                if (d == 0) throw new ErrEx("#DIV/0!");
                return n - d * Math.floor(n / d);
            }
            case "ROUND":
            case "ROUNDUP":
            case "ROUNDDOWN": {
                need(a, 1);
                double x = num(e.val(a.get(0)));
                int dg = a.size() > 1 ? (int) num(e.val(a.get(1))) : 0;
                return round(x, dg, name.equals("ROUND") ? 0 : (name.equals("ROUNDUP") ? 1 : 2));
            }
            case "IF": {
                need(a, 1);
                boolean cond = bool(e.val(a.get(0)));
                if (cond) return a.size() > 1 ? a.get(1).ev(e) : Boolean.TRUE;
                return a.size() > 2 ? a.get(2).ev(e) : Boolean.FALSE;
            }
            case "IFERROR": {
                need(a, 2);
                try {
                    return e.val(a.get(0));
                } catch (ErrEx x) {
                    return a.get(1).ev(e);
                }
            }
            case "AND":
            case "OR": {
                final boolean isAnd = name.equals("AND");
                final boolean[] acc = {isAnd};
                final boolean[] any = {false};
                for (Node n : a) {
                    Object v = n.ev(e);
                    if (v instanceof Range) {
                        each(e, (Range) v, new CellSink() {
                            @Override public void accept(Object x) {
                                if (x instanceof Boolean || x instanceof Double) {
                                    boolean b = bool(x);
                                    any[0] = true;
                                    acc[0] = isAnd ? (acc[0] && b) : (acc[0] || b);
                                }
                            }
                        });
                    } else {
                        if (v instanceof Err) throw new ErrEx(((Err) v).code);
                        boolean b = bool(v);
                        any[0] = true;
                        acc[0] = isAnd ? (acc[0] && b) : (acc[0] || b);
                    }
                }
                if (!any[0]) throw new ErrEx("#VALUE!");
                return acc[0];
            }
            case "NOT": need(a, 1); return !bool(e.val(a.get(0)));
            case "LEN": need(a, 1); return (double) str(e.val(a.get(0))).length();
            case "UPPER": need(a, 1); return str(e.val(a.get(0))).toUpperCase();
            case "LOWER": need(a, 1); return str(e.val(a.get(0))).toLowerCase();
            case "TRIM": need(a, 1); return str(e.val(a.get(0))).trim().replaceAll(" +", " ");
            case "LEFT":
            case "RIGHT": {
                need(a, 1);
                String t = str(e.val(a.get(0)));
                int n = a.size() > 1 ? (int) num(e.val(a.get(1))) : 1;
                if (n < 0) throw new ErrEx("#VALUE!");
                n = Math.min(n, t.length());
                return name.equals("LEFT") ? t.substring(0, n) : t.substring(t.length() - n);
            }
            case "MID": {
                need(a, 3);
                String t = str(e.val(a.get(0)));
                int st = (int) num(e.val(a.get(1)));
                int n = (int) num(e.val(a.get(2)));
                if (st < 1 || n < 0) throw new ErrEx("#VALUE!");
                if (st > t.length()) return "";
                return t.substring(st - 1, Math.min(t.length(), st - 1 + n));
            }
            case "CONCATENATE":
            case "CONCAT": {
                final StringBuilder sb = new StringBuilder();
                for (Node n : a) {
                    Object v = n.ev(e);
                    if (v instanceof Range) {
                        each(e, (Range) v, new CellSink() {
                            @Override public void accept(Object x) { sb.append(str(x)); }
                        });
                    } else {
                        sb.append(str(v));
                    }
                }
                return sb.toString();
            }
            default:
                throw new Unsupported(name);
        }
    }
}
