package com.mafiizz.painelvolume;

import android.content.Context;

final class Util {
    private Util() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
