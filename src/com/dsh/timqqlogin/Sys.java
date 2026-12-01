package com.dsh.timqqlogin;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/**
 * 系统 PackageManager 取用点。
 *
 * 优先用 hook 时拿到的真实实例（param.thisObject），这样不依赖 ActivityThread 的隐藏 API；
 * 拿不到才退回反射。
 */
final class Sys {

    private static PackageManager cached;

    private Sys() {}

    static void remember(Object o) {
        if (cached == null && o instanceof PackageManager) {
            cached = (PackageManager) o;
        }
    }

    static void rememberContext(Object o) {
        if (cached != null || !(o instanceof Context)) return;
        try {
            PackageManager pm = ((Context) o).getPackageManager();
            if (pm != null) cached = pm;
        } catch (Throwable ignored) {
        }
    }

    static PackageManager pm() {
        if (cached != null) return cached;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            Object ctx = at.getMethod("getSystemContext").invoke(thread);
            if (ctx instanceof Context) {
                cached = ((Context) ctx).getPackageManager();
                return cached;
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                cached = ((Context) app).getPackageManager();
                return cached;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static PackageInfo packageInfo(String pkg, int flags) {
        PackageManager pm = pm();
        if (pm == null) return null;
        try {
            return pm.getPackageInfo(pkg, flags);
        } catch (Throwable t) {
            return null;
        }
    }

    static ApplicationInfo applicationInfo(String pkg, int flags) {
        PackageManager pm = pm();
        if (pm == null) return null;
        try {
            return pm.getApplicationInfo(pkg, flags);
        } catch (Throwable t) {
            return null;
        }
    }
}
