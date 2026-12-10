package com.mafiizz.planilha;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

final class Sheet {
    final Workbook wb;
    final String name;
    final String part;
    boolean hidden;
    boolean loaded;

    final HashMap<Long, Cell> cells = new HashMap<>();
    final HashSet<Long> dirty = new HashSet<>();
    final HashSet<Integer> brokenSi = new HashSet<>();
    final ArrayList<int[]> merges = new ArrayList<>();            // r1,c1,r2,c2
    final ArrayList<float[]> colRanges = new ArrayList<>();       // min,max,largura,oculta
    final HashMap<Integer, Float> rowHeights = new HashMap<>();
    final HashSet<Integer> hiddenRows = new HashSet<>();
    float defaultColW = 64f;
    float defaultRowH = 20f;
    int usedRows;
    int usedCols;

    Sheet(Workbook wb, String name, String part) {
        this.wb = wb;
        this.name = name;
        this.part = part;
    }

    static long key(int r, int c) { return ((long) r << 14) | c; }
    static int keyRow(long k) { return (int) (k >> 14); }
    static int keyCol(long k) { return (int) (k & 0x3FFF); }

    Cell get(int r, int c) { return cells.get(key(r, c)); }

    void recomputeUsed() {
        int mr = 0, mc = 0;
        for (Map.Entry<Long, Cell> en : cells.entrySet()) {
            if (en.getValue().isBlank()) continue;
            int r = keyRow(en.getKey());
            int c = keyCol(en.getKey());
            if (r + 1 > mr) mr = r + 1;
            if (c + 1 > mc) mc = c + 1;
        }
        for (int[] m : merges) {
            if (m[2] + 1 > mr) mr = m[2] + 1;
            if (m[3] + 1 > mc) mc = m[3] + 1;
        }
        usedRows = mr;
        usedCols = mc;
    }

    float colWidth(int c) {
        for (float[] rg : colRanges) {
            if (c >= rg[0] && c <= rg[1]) return rg[3] != 0 ? 0f : rg[2];
        }
        return defaultColW;
    }

    float rowHeight(int r) {
        if (hiddenRows.contains(r)) return 0f;
        Float h = rowHeights.get(r);
        return h != null ? h : defaultRowH;
    }
}
