package com.mafiizz.planilha;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Estilos de célula (fontes, preenchimentos, bordas, alinhamento, formato numérico). */
final class Styles {
    static final class Font {
        boolean bold, italic, underline, strike, hasColor;
        int color;
        float size = 11f;
    }

    static final class Border {
        final int[] style = new int[4];   // esquerda, direita, topo, base (0 = nenhuma)
        final int[] color = new int[4];
    }

    static final class Xf {
        int numFmtId, fontId, fillId, borderId;
        String fmtCode = "General";
        int hAlign;   // 0 geral, 1 esquerda, 2 centro, 3 direita
        int vAlign = 3; // 1 topo, 2 centro, 3 base
        boolean wrap;
        int indent;
    }

    final ArrayList<Font> fonts = new ArrayList<>();
    final ArrayList<Integer> fills = new ArrayList<>();    // 0 = sem preenchimento
    final ArrayList<Border> borders = new ArrayList<>();
    final ArrayList<Xf> xfs = new ArrayList<>();
    private final HashMap<Integer, String> custom = new HashMap<>();
    private int[] theme = {0xFFFFFFFF, 0xFF000000, 0xFFE7E6E6, 0xFF44546A, 0xFF4472C4, 0xFFED7D31,
            0xFFA5A5A5, 0xFFFFC000, 0xFF5B9BD5, 0xFF70AD47, 0xFF0563C1, 0xFF954F72};
    private static final int[] INDEXED = {0xFF000000, 0xFFFFFFFF, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF,
            0xFFFFFF00, 0xFFFF00FF, 0xFF00FFFF};

    private final Font defFont = new Font();
    private final Border defBorder = new Border();
    private final Xf defXf = new Xf();

    Xf xf(int i) { return i >= 0 && i < xfs.size() ? xfs.get(i) : defXf; }
    Font font(int i) { return i >= 0 && i < fonts.size() ? fonts.get(i) : defFont; }
    int fill(int i) { return i >= 0 && i < fills.size() ? fills.get(i) : 0; }
    Border border(int i) { return i >= 0 && i < borders.size() ? borders.get(i) : defBorder; }

    private static String local(String n) {
        int i = n.indexOf(':');
        return i >= 0 ? n.substring(i + 1) : n;
    }

    private static String attr(XmlPullParser p, String name) {
        for (int i = 0; i < p.getAttributeCount(); i++) {
            if (local(p.getAttributeName(i)).equals(name)) return p.getAttributeValue(i);
        }
        return null;
    }

    private static int intAttr(XmlPullParser p, String name, int def) {
        String v = attr(p, name);
        if (v == null) return def;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static Styles parse(ZipFile zf) {
        Styles st = new Styles();
        try {
            st.parseTheme(zf);
        } catch (Exception ignored) {
        }
        try {
            st.parseStyles(zf);
        } catch (Exception ignored) {
        }
        if (st.xfs.isEmpty()) st.xfs.add(new Xf());
        return st;
    }

    private void parseTheme(ZipFile zf) throws Exception {
        ZipEntry e = zf.getEntry("xl/theme/theme1.xml");
        if (e == null) return;
        InputStream in = zf.getInputStream(e);
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, null);
            String[] order = {"lt1", "dk1", "lt2", "dk2", "accent1", "accent2", "accent3", "accent4",
                    "accent5", "accent6", "hlink", "folHlink"};
            boolean inScheme = false;
            String cur = null;
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = local(p.getName());
                    if (n.equals("clrScheme")) inScheme = true;
                    else if (inScheme) {
                        if (n.equals("srgbClr") || n.equals("sysClr")) {
                            String v = n.equals("srgbClr") ? attr(p, "val") : attr(p, "lastClr");
                            if (cur != null && v != null) {
                                for (int i = 0; i < order.length; i++) {
                                    if (order[i].equals(cur)) {
                                        try {
                                            theme[i] = 0xFF000000 | (int) Long.parseLong(v, 16);
                                        } catch (NumberFormatException ignored) {
                                        }
                                    }
                                }
                            }
                        } else {
                            cur = n;
                        }
                    }
                } else if (ev == XmlPullParser.END_TAG && local(p.getName()).equals("clrScheme")) {
                    break;
                }
            }
        } finally {
            in.close();
        }
    }

    private int parseColor(XmlPullParser p) {
        String rgb = attr(p, "rgb");
        int color = 0;
        if (rgb != null) {
            try {
                color = 0xFF000000 | (int) (Long.parseLong(rgb, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
            }
            return color;
        }
        String th = attr(p, "theme");
        if (th != null) {
            try {
                int idx = Integer.parseInt(th);
                if (idx >= 0 && idx < theme.length) color = theme[idx];
            } catch (NumberFormatException ignored) {
            }
            String tint = attr(p, "tint");
            if (tint != null && color != 0) {
                try {
                    color = applyTint(color, Double.parseDouble(tint));
                } catch (NumberFormatException ignored) {
                }
            }
            return color;
        }
        String ix = attr(p, "indexed");
        if (ix != null) {
            try {
                int idx = Integer.parseInt(ix);
                if (idx >= 0 && idx < 8) return INDEXED[idx];
                if (idx >= 8 && idx < 16) return INDEXED[idx - 8];
                return 0xFF000000;
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    private static int applyTint(int c, double tint) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        if (tint < 0) {
            r = (int) (r * (1 + tint));
            g = (int) (g * (1 + tint));
            b = (int) (b * (1 + tint));
        } else {
            r = (int) (r + (255 - r) * tint);
            g = (int) (g + (255 - g) * tint);
            b = (int) (b + (255 - b) * tint);
        }
        return 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    private void parseStyles(ZipFile zf) throws Exception {
        ZipEntry e = zf.getEntry("xl/styles.xml");
        if (e == null) return;
        InputStream in = zf.getInputStream(e);
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, null);
            String section = "";
            Font font = null;
            Border border = null;
            int side = -1;
            int fillColor = 0;
            boolean fillSolid = false;
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = local(p.getName());
                    if (n.equals("numFmts") || n.equals("fonts") || n.equals("fills") || n.equals("borders")
                            || n.equals("cellXfs") || n.equals("cellStyleXfs") || n.equals("dxfs")
                            || n.equals("cellStyles")) {
                        section = n;
                        continue;
                    }
                    switch (section) {
                        case "numFmts":
                            if (n.equals("numFmt")) {
                                int id = intAttr(p, "numFmtId", -1);
                                String code = attr(p, "formatCode");
                                if (id >= 0 && code != null) custom.put(id, code);
                            }
                            break;
                        case "fonts":
                            if (n.equals("font")) {
                                font = new Font();
                            } else if (font != null) {
                                if (n.equals("b")) font.bold = !"0".equals(attr(p, "val")) && !"false".equals(attr(p, "val"));
                                else if (n.equals("i")) font.italic = !"0".equals(attr(p, "val")) && !"false".equals(attr(p, "val"));
                                else if (n.equals("u")) font.underline = !"none".equals(attr(p, "val"));
                                else if (n.equals("strike")) font.strike = !"0".equals(attr(p, "val"));
                                else if (n.equals("sz")) {
                                    try {
                                        font.size = Float.parseFloat(attr(p, "val"));
                                    } catch (Exception ignored) {
                                    }
                                } else if (n.equals("color")) {
                                    int col = parseColor(p);
                                    if (col != 0) {
                                        font.color = col;
                                        font.hasColor = true;
                                    }
                                }
                            }
                            break;
                        case "fills":
                            if (n.equals("fill")) {
                                fillColor = 0;
                                fillSolid = false;
                            } else if (n.equals("patternFill")) {
                                fillSolid = "solid".equals(attr(p, "patternType"));
                            } else if (n.equals("fgColor") && fillSolid) {
                                fillColor = parseColor(p);
                            }
                            break;
                        case "borders":
                            if (n.equals("border")) {
                                border = new Border();
                            } else if (border != null) {
                                if (n.equals("left") || n.equals("start")) side = 0;
                                else if (n.equals("right") || n.equals("end")) side = 1;
                                else if (n.equals("top")) side = 2;
                                else if (n.equals("bottom")) side = 3;
                                else if (n.equals("diagonal")) side = -1;
                                if ((n.equals("left") || n.equals("start") || n.equals("right") || n.equals("end")
                                        || n.equals("top") || n.equals("bottom")) && side >= 0) {
                                    String s = attr(p, "style");
                                    border.style[side] = s == null ? 0 : (s.startsWith("medium") || s.equals("thick") ? 2 : 1);
                                    border.color[side] = 0xFF000000;
                                } else if (n.equals("color") && side >= 0 && border.style[side] != 0) {
                                    int col = parseColor(p);
                                    if (col != 0) border.color[side] = col;
                                }
                            }
                            break;
                        case "cellXfs":
                            if (n.equals("xf")) {
                                Xf xf = new Xf();
                                xf.numFmtId = intAttr(p, "numFmtId", 0);
                                xf.fontId = intAttr(p, "fontId", 0);
                                xf.fillId = intAttr(p, "fillId", 0);
                                xf.borderId = intAttr(p, "borderId", 0);
                                xfs.add(xf);
                            } else if (n.equals("alignment") && !xfs.isEmpty()) {
                                Xf xf = xfs.get(xfs.size() - 1);
                                String h = attr(p, "horizontal");
                                if (h != null) {
                                    if (h.equals("left") || h.equals("fill") || h.equals("justify")) xf.hAlign = 1;
                                    else if (h.equals("center") || h.equals("centerContinuous")) xf.hAlign = 2;
                                    else if (h.equals("right")) xf.hAlign = 3;
                                }
                                String v = attr(p, "vertical");
                                if (v != null) {
                                    if (v.equals("top")) xf.vAlign = 1;
                                    else if (v.equals("center")) xf.vAlign = 2;
                                    else xf.vAlign = 3;
                                }
                                String w = attr(p, "wrapText");
                                xf.wrap = "1".equals(w) || "true".equals(w);
                                xf.indent = intAttr(p, "indent", 0);
                            }
                            break;
                        default:
                            break;
                    }
                } else if (ev == XmlPullParser.END_TAG) {
                    String n = local(p.getName());
                    if (n.equals("numFmts") || n.equals("fonts") || n.equals("fills") || n.equals("borders")
                            || n.equals("cellXfs") || n.equals("cellStyleXfs") || n.equals("dxfs")
                            || n.equals("cellStyles")) {
                        section = "";
                    } else if (section.equals("fonts") && n.equals("font") && font != null) {
                        fonts.add(font);
                        font = null;
                    } else if (section.equals("fills") && n.equals("fill")) {
                        fills.add(fillColor);
                    } else if (section.equals("borders") && n.equals("border") && border != null) {
                        borders.add(border);
                        border = null;
                        side = -1;
                    }
                }
            }
        } finally {
            in.close();
        }
        for (Xf xf : xfs) {
            String code = custom.get(xf.numFmtId);
            if (code == null) code = NumFmt.builtin(xf.numFmtId);
            xf.fmtCode = code == null ? "General" : code;
        }
    }
}
