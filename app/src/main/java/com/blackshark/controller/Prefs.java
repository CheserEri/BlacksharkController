package com.blackshark.controller;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 配置读取。所有参数都保存在 SharedPreferences 中，服务和界面共用。
 */
final class Prefs {

    private static final String FILE = "settings";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** 1..20 档灵敏度，每档 100px/s。 */
    static int sensitivity(Context c) {
        return sp(c).getInt("sensitivity", 10);
    }

    static void setSensitivity(Context c, int v) {
        sp(c).edit().putInt("sensitivity", v).apply();
    }

    static int speedPxPerSec(Context c) {
        return sensitivity(c) * 100;
    }

    /** 一次上/下滑动的像素距离。 */
    static int scrollDistance(Context c) {
        return sp(c).getInt("scroll_distance", 700);
    }

    static void setScrollDistance(Context c, int v) {
        sp(c).edit().putInt("scroll_distance", v).apply();
    }

    /** 按住方向键时的连发间隔。 */
    static int repeatInterval(Context c) {
        return sp(c).getInt("repeat_interval", 280);
    }

    static void setRepeatInterval(Context c, int v) {
        sp(c).edit().putInt("repeat_interval", v).apply();
    }

    static boolean mouseEnabled(Context c) {
        return sp(c).getBoolean("mouse_enabled", false);
    }

    static void setMouseEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("mouse_enabled", v).apply();
    }

    static String comboPackage(Context c, String id) {
        return sp(c).getString("combo_pkg_" + id, "");
    }

    static String comboLabel(Context c, String id) {
        return sp(c).getString("combo_label_" + id, "");
    }

    static void setCombo(Context c, String id, String pkg, String label) {
        sp(c).edit()
                .putString("combo_pkg_" + id, pkg == null ? "" : pkg)
                .putString("combo_label_" + id, label == null ? "" : label)
                .apply();
    }
}
