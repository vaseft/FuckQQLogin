package com.dsh.timqqlogin;

import de.robv.android.xposed.XposedBridge;

/** 统一日志：写进 LSPosed 日志页，单进程限流避免刷爆。 */
final class Log {

    static final boolean DEBUG = true;

    private static final int LIMIT = 60;
    private static int count = 0;

    private Log() {}

    static void i(String msg) {
        if (!DEBUG) return;
        if (count++ > LIMIT) return;
        XposedBridge.log(MainHook.TAG + ": " + msg);
    }

    static void w(String msg) {
        XposedBridge.log(MainHook.TAG + " [warn]: " + msg);
    }

    static void e(Throwable t) {
        XposedBridge.log(MainHook.TAG + " [err]");
        XposedBridge.log(t);
    }
}
