package com.blackshark.controller;

import android.os.SystemClock;

/**
 * 调试日志（限频），发布版把 DEBUG 关掉即可。
 */
final class Log {

    static final boolean DEBUG = false;

    private static long lastTrace;

    private Log() {
    }

    static boolean traceEnabled() {
        if (!DEBUG) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastTrace < 100) {
            return false;
        }
        lastTrace = now;
        return true;
    }

    static void trace(String msg) {
        android.util.Log.d("BSTrace", msg);
    }
}
