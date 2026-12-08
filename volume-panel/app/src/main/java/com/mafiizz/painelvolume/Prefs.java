package com.mafiizz.painelvolume;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private Prefs() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("painel", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return p(c).getBoolean("enabled", true); }
    static void setEnabled(Context c, boolean v) { p(c).edit().putBoolean("enabled", v).apply(); }

    /** Sem nada tocando, o botão de volume controla a mídia (em vez do toque). */
    static boolean alwaysMedia(Context c) { return p(c).getBoolean("always_media", true); }
    static void setAlwaysMedia(Context c, boolean v) { p(c).edit().putBoolean("always_media", v).apply(); }

    static boolean left(Context c) { return p(c).getBoolean("left", false); }
    static void setLeft(Context c, boolean v) { p(c).edit().putBoolean("left", v).apply(); }

    static int accent(Context c) { return p(c).getInt("accent", 0xFFE8002D); }
    static void setAccent(Context c, int v) { p(c).edit().putInt("accent", v).apply(); }
}
