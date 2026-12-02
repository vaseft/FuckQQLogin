package com.dsh.timqqlogin;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;

/** 统一日志：LSPosed 日志 + 可选落盘 /sdcard/FuckQQLogin/sso.log。 */
final class Log {

    static final boolean DEBUG = true;

    private static final int LIMIT = 60;
    private static final long FILE_MAX = 512 * 1024L;
    private static final Object LOCK = new Object();
    private static final SimpleDateFormat FMT = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);

    private static int count = 0;
    private static long windowStart = 0;

    private Log() {}

    static void i(String msg) {
        if (!DEBUG) return;
        long now = System.currentTimeMillis();
        if (now - windowStart > 60_000L) {
            windowStart = now;
            count = 0;
        }
        if (++count > LIMIT) return;
        XposedBridge.log(MainHook.TAG + ": " + msg);
        file(msg);
    }

    static void w(String msg) {
        XposedBridge.log(MainHook.TAG + " [warn]: " + msg);
        file("[warn] " + msg);
    }

    static void e(Throwable t) {
        XposedBridge.log(MainHook.TAG + " [err]");
        XposedBridge.log(t);
        file("[err] " + t);
    }

    /** 只写文件，不进 logcat——授权回执可能很长。 */
    static void row(String msg) {
        file(msg);
    }

    private static void file(String msg) {
        if (!Config.fileLog) return;
        synchronized (LOCK) {
            try {
                if (!Config.DIR.exists()) Config.DIR.mkdirs();
                File f = new File(Config.DIR, "sso.log");
                if (f.length() > FILE_MAX) {
                    File old = new File(Config.DIR, "sso.log.1");
                    if (old.exists()) old.delete();
                    f.renameTo(old);
                }
                FileWriter w = new FileWriter(f, true);
                try {
                    w.write(FMT.format(new Date()) + " " + msg + "\n");
                } finally {
                    w.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
