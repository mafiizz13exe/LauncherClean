package com.mafiizz.planilha;

final class Cell {
    static final byte EMPTY = 0, NUM = 1, STR = 2, BOOL = 3, ERR = 4;

    byte type;
    double num;
    String str;
    String formula;       // sem o "="
    int style;
    String disp;          // texto exibido (cache)
    Object ast;           // fórmula compilada (cache)
    int sharedSi = -1;    // grupo de fórmula compartilhada
    boolean sharedMaster;
    boolean fresh;        // acabou de ser digitada pelo usuário

    Cell copy() {
        Cell c = new Cell();
        c.type = type;
        c.num = num;
        c.str = str;
        c.formula = formula;
        c.style = style;
        c.sharedSi = sharedSi;
        c.sharedMaster = sharedMaster;
        return c;
    }

    boolean isBlank() { return type == EMPTY && formula == null; }
}
