package com.dsh.timqqlogin;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.util.HashMap;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 把 QQ OpenSDK 发起的 SSO 意图改道到 TIM。
 *
 * 已核实：TIM 的 com.tencent.open.agent.AgentActivity 与 QQ 同名、exported=true，
 * mqqopensdkapi 由 com.tencent.mobileqq.activity.JumpActivity 处理，所以类名可以原样搬。
 *
 * 注意 Activity 和 Service 必须分开处理：把 Activity 塞进 bindService 会让游戏直接崩。
 */
final class IntentBridge {

    /** Activity 意图。 */
    private static final int K_ACTIVITY = 0;
    /** Service 意图：只接受 TIM 里真实存在且 exported 的同名 Service，不兜底。 */
    private static final int K_SERVICE = 1;
    /** 广播：只有显式指向 QQ 且 TIM 里有同名 receiver 时才改道。 */
    private static final int K_BROADCAST = 2;

    /** 就算装了 QQ 也强制走 TIM。 */
    private static final boolean FORCE_TIM = true;

    private static final String TIM_JUMP = "com.tencent.mobileqq.activity.JumpActivity";
    private static final String TIM_AGENT = "com.tencent.open.agent.AgentActivity";

    private static final String[] LOGIN_FALLBACK = {TIM_AGENT, TIM_JUMP};

    private static final Map<String, ComponentName> CACHE = new HashMap<>();
    private static Boolean timInstalled;
    private static int logged;
    private static int traced;

    private IntentBridge() {}

    static void install() {
        try {
            Class<?> ctx = Class.forName("android.app.ContextImpl");
            hookIntent(ctx, "startActivity", K_ACTIVITY);
            hookIntent(ctx, "startActivityForResult", K_ACTIVITY);
            hookIntent(ctx, "startService", K_SERVICE);
            hookIntent(ctx, "startForegroundService", K_SERVICE);
            hookIntent(ctx, "bindService", K_SERVICE);
            hookIntent(ctx, "sendBroadcast", K_BROADCAST);
            hookIntent(ctx, "sendOrderedBroadcast", K_BROADCAST);
            // Activity 直接调的 public 入口，补上更保险
            hookIntent(Activity.class, "startActivity", K_ACTIVITY);
            hookIntent(Activity.class, "startActivityForResult", K_ACTIVITY);
        } catch (Throwable t) {
            Log.e(t);
        }
        try {
            hookIntent(Class.forName("android.app.Instrumentation"), "execStartActivity", K_ACTIVITY);
        } catch (Throwable t) {
            Log.w("Instrumentation hook failed: " + t);
        }
        // 极速登录/扫码会把回跳意图装进 PendingIntent
        try {
            Class<?> pi = Class.forName("android.app.PendingIntent");
            hookIntent(pi, "getActivity", K_ACTIVITY);
            hookIntent(pi, "getService", K_SERVICE);
            hookIntent(pi, "getForegroundService", K_SERVICE);
        } catch (Throwable t) {
            Log.w("PendingIntent hook failed: " + t);
        }
    }

    private static void hookIntent(Class<?> owner, final String name, final int kind) {
        try {
            XposedBridge.hookAllMethods(owner, name, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    Sys.rememberContext(p.thisObject);
                    if (p.args == null) return;
                    for (int i = 0; i < p.args.length; i++) {
                        Object a = p.args[i];
                        if (!(a instanceof Intent)) continue;
                        Intent src = (Intent) a;
                        if (traced < 200) {
                            traced++;
                            Log.i("TRACE " + name + " | " + Dump.one(src));
                        }
                        if (!targetsQQ(src)) {
                            if (looksQQ(src)) Log.row("SKIP " + name + " | " + Dump.one(src));
                            return;
                        }
                        // 换成副本，避免污染调用方后续对同一个 Intent 的判断
                        Intent work = new Intent(src);
                        if (redirect(work, kind)) {
                            p.args[i] = work;
                            if (logged++ < 10) {
                                Log.row("REQ " + name + " | " + Dump.one(src));
                                Log.i(name + " -> " + work.getComponent());
                            }
                        }
                        return;
                    }
                }
            });
        } catch (Throwable t) {
            Log.w("hook " + name + " failed: " + t);
        }
    }

    // ------------------------------------------------------------- redirect

    private static boolean targetsQQ(Intent it) {
        ComponentName cn = it.getComponent();
        if (cn != null && MainHook.QQ.equals(cn.getPackageName())) return true;
        if (MainHook.QQ.equals(it.getPackage())) return true;
        return FORCE_TIM && isQQScheme(it);
    }

    /** 看着像 QQ 相关但其实没命中改写条件——用来抓漏网路径。 */
    private static boolean looksQQ(Intent it) {
        try {
            ComponentName cn = it.getComponent();
            String blob = (cn == null ? "" : cn.flattenToString())
                    + ' ' + it.getAction() + ' ' + it.getPackage();
            String low = blob.toLowerCase();
            return low.contains("qq") || low.contains("tencent");
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isQQScheme(Intent it) {
        Uri d = it.getData();
        if (d == null) return false;
        String s = d.getScheme();
        return "mqqopensdkapi".equals(s) || "mqqapi".equals(s) || "mqq".equals(s);
    }

    private static boolean redirect(Intent it, int kind) {
        if (!timInstalled()) return false;
        try {
            ComponentName cn = it.getComponent();
            if (cn != null && MainHook.QQ.equals(cn.getPackageName())) {
                ComponentName mapped = map(cn.getClassName(), kind);
                if (mapped == null) {
                    Log.w("TIM has no " + (kind == K_SERVICE ? "service" : "activity")
                            + " for " + cn.getClassName());
                    return false;
                }
                it.setComponent(mapped);
                return true;
            }
            if (MainHook.QQ.equals(it.getPackage())) {
                ComponentName mapped = pick(it, kind);
                if (kind == K_BROADCAST && mapped == null) return false;
                if (mapped != null) {
                    it.setComponent(mapped);
                    return true;
                }
                if (kind == K_SERVICE) return false;
                it.setPackage(MainHook.TIM);
                return true;
            }
            if (kind == K_ACTIVITY && FORCE_TIM && isQQScheme(it)) {
                ComponentName mapped = pick(it, kind);
                if (mapped != null) {
                    it.setComponent(mapped);
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.e(t);
        }
        return false;
    }

    /** QQ 的组件类名 -> TIM 的同名组件（Activity 才做登录入口兜底）。 */
    private static ComponentName map(String qqClass, int kind) {
        if (kind == K_BROADCAST) {
            ComponentName same = new ComponentName(MainHook.TIM, qqClass);
            return exportedReceiver(same) ? same : null;
        }
        String key = kind + ":" + qqClass;
        if (CACHE.containsKey(key)) return CACHE.get(key);

        ComponentName out = null;
        ComponentName same = new ComponentName(MainHook.TIM, qqClass);
        if (kind == K_SERVICE) {
            if (exportedService(same)) out = same;
        } else {
            if (exportedActivity(same)) {
                out = same;
            } else if (looksLikeLogin(qqClass)) {
                out = firstExisting(LOGIN_FALLBACK);
            }
        }
        CACHE.put(key, out);
        return out;
    }

    private static ComponentName pick(Intent it, int kind) {
        if (kind == K_SERVICE) return null;
        Uri d = it.getData();
        String s = d == null ? null : d.getScheme();
        if (s != null) {
            ComponentName cn = new ComponentName(MainHook.TIM, TIM_JUMP);
            if (exportedActivity(cn)) return cn;
        }
        return firstExisting(LOGIN_FALLBACK);
    }

    private static ComponentName firstExisting(String[] candidates) {
        for (String c : candidates) {
            ComponentName cn = new ComponentName(MainHook.TIM, c);
            if (exportedActivity(cn)) return cn;
        }
        return null;
    }

    private static boolean looksLikeLogin(String cls) {
        String lower = cls.toLowerCase();
        return lower.contains("agent") || lower.contains("auth") || lower.contains("login");
    }

    // -------------------------------------------------------------- probes

    private static boolean timInstalled() {
        // 只缓存 true：早期调用时 PackageManager 可能还没被捕获，缓存 false 会把改道永久关掉
        if (Boolean.TRUE.equals(timInstalled)) return true;
        if (Sys.pm() == null) return false;
        if (Sys.packageInfo(MainHook.TIM, 0) == null) return false;
        timInstalled = Boolean.TRUE;
        Log.i("TIM installed = true");
        return true;
    }

    static boolean exportedActivity(ComponentName cn) {
        PackageManager pm = Sys.pm();
        if (pm == null) return false;
        try {
            ActivityInfo ai = pm.getActivityInfo(cn, 0);
            return ai != null && ai.exported;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean exportedReceiver(ComponentName cn) {
        PackageManager pm = Sys.pm();
        if (pm == null) return false;
        try {
            android.content.pm.ActivityInfo ai = pm.getReceiverInfo(cn, 0);
            return ai != null && ai.exported;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean exportedService(ComponentName cn) {
        PackageManager pm = Sys.pm();
        if (pm == null) return false;
        try {
            android.content.pm.ServiceInfo si = pm.getServiceInfo(cn, 0);
            return si != null && si.exported;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 把 TIM 里 open SDK 相关入口打到 LSPosed 日志，便于按游戏版本调。 */
    static void dumpTimOpenSdk() {
        try {
            PackageInfo pi = Sys.packageInfo(MainHook.TIM, PackageManager.GET_ACTIVITIES);
            if (pi == null || pi.activities == null) return;
            int n = 0;
            for (ActivityInfo ai : pi.activities) {
                if (ai.name == null || !ai.name.contains("open.agent")) continue;
                Log.i("TIM entry " + ai.name + " exported=" + ai.exported);
                if (++n >= 12) break;
            }
        } catch (Throwable t) {
            Log.w("dump failed: " + t);
        }
    }
}
