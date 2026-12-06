package com.nova.lite;

import android.content.Context;
import android.content.SharedPreferences;

/** Тонкая обёртка над SharedPreferences. */
final class Cfg {
    private final SharedPreferences sp;

    Cfg(Context c) { sp = c.getSharedPreferences("nova_lite", Context.MODE_PRIVATE); }

    boolean has(String k) { return sp.contains(k); }
    int i(String k, int d) { return sp.getInt(k, d); }
    boolean b(String k, boolean d) { return sp.getBoolean(k, d); }
    String s(String k, String d) { return sp.getString(k, d); }

    void put(String k, int v) { sp.edit().putInt(k, v).apply(); }
    void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    void put(String k, String v) { sp.edit().putString(k, v).apply(); }

    void reset() { sp.edit().clear().apply(); }
}
