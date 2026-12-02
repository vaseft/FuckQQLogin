package com.dsh.timqqlogin;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Parcel;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 让目标进程认为 com.tencent.mobileqq 已安装。
 *
 * 关键点：不能把 TIM 的 PackageInfo/ApplicationInfo 原地改名（那是进程内缓存的共享对象），
 * 先用 Parcel 深拷贝一份再改包名，避免污染其它查询。
 */
final class PkgSpoof {

    /** QQ 9.3.90 的 versionCode；TIM 只有 4050，很多 SDK 会判「QQ 版本过低」。 */
    private static final int FAKE_VERSION_CODE = 17090;
    private static final String FAKE_VERSION_NAME = "9.3.90";

    private PkgSpoof() {}

    static void install() {
        Class<?> apm;
        try {
            apm = Class.forName("android.app.ApplicationPackageManager");
        } catch (Throwable t) {
            Log.e(t);
            return;
        }

        hook(apm, "getPackageInfo", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onPackageInfo(p);
            }
        });
        hook(apm, "getApplicationInfo", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onApplicationInfo(p);
            }
        });
        hook(apm, "getActivityInfo", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onActivityInfo(p);
            }
        });
        hook(apm, "getPackageUid", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onPackageUid(p);
            }
        });
        hook(apm, "getInstalledPackages", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onInstalledPackages(p);
            }
        });
        hook(apm, "getInstalledApplications", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onInstalledApplications(p);
            }
        });
        hook(apm, "resolveActivity", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onResolveActivity(p);
            }
        });
        hook(apm, "queryIntentActivities", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                onQueryIntentActivities(p);
            }
        });
    }

    // ---------------------------------------------------------------- hooks

    private static void onPackageInfo(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        if (!asksForQQ(p)) return;
        if (Config.hideQq) {
            p.setResult(null);
            return;
        }
        PackageInfo tim = (PackageInfo) invokeForTim(p);
        if (tim == null) return;
        PackageInfo fake = clonePkg(tim);
        if (fake == null) return;
        fake.packageName = MainHook.QQ;
        applyVersion(fake);
        if (fake.applicationInfo != null) {
            fake.applicationInfo.packageName = MainHook.QQ;
            // sourceDir / nativeLibraryDir 仍指向 TIM，这没问题：
            // 真要加载资源时读到的就是 TIM 的包。
        }
        p.setResult(fake);
        Log.i("fake getPackageInfo(QQ) via TIM " + FAKE_VERSION_NAME);
    }

    private static void onApplicationInfo(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        if (!asksForQQ(p)) return;
        if (Config.hideQq) {
            p.setResult(null);
            return;
        }
        Object tim = invokeForTim(p);
        if (!(tim instanceof ApplicationInfo)) return;
        ApplicationInfo fake = cloneApp((ApplicationInfo) tim);
        if (fake == null) return;
        fake.packageName = MainHook.QQ;
        p.setResult(fake);
    }

    private static void onActivityInfo(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        Object a0 = arg0(p);
        if (!(a0 instanceof ComponentName)) return;
        ComponentName cn = (ComponentName) a0;
        if (!MainHook.QQ.equals(cn.getPackageName())) return;

        Object tim = invokeReplacing(p, new ComponentName(MainHook.TIM, cn.getClassName()));
        if (!(tim instanceof ActivityInfo)) return;
        ActivityInfo fake = cloneActivity((ActivityInfo) tim);
        if (fake == null) return;
        fake.packageName = MainHook.QQ;
        if (fake.applicationInfo != null) fake.applicationInfo.packageName = MainHook.QQ;
        p.setResult(fake);
    }

    /** 有的 SDK 用 getPackageUid 判安装：QQ 不存在时回 TIM 的 uid。 */
    private static void onPackageUid(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        if (!asksForQQ(p)) return;
        Object r = p.getResult();
        if (r instanceof Integer && (Integer) r > 0) return;
        android.content.pm.ApplicationInfo tim = Sys.applicationInfo(MainHook.TIM, 0);
        if (tim != null) p.setResult(tim.uid);
    }

    @SuppressWarnings("unchecked")
    private static void onInstalledPackages(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        Object r = p.getResult();
        if (!(r instanceof List)) return;
        List<Object> list = (List<Object>) r;
        for (Object o : list) {
            if (o instanceof PackageInfo && MainHook.QQ.equals(((PackageInfo) o).packageName)) return;
        }
        PackageInfo fake = fakePackage();
        if (fake == null) return;
        List<Object> out = new ArrayList<>(list);
        out.add(fake);
        p.setResult(out);
        Log.i("add QQ to getInstalledPackages");
    }

    @SuppressWarnings("unchecked")
    private static void onInstalledApplications(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        Object r = p.getResult();
        if (!(r instanceof List)) return;
        List<Object> list = (List<Object>) r;
        for (Object o : list) {
            if (o instanceof ApplicationInfo && MainHook.QQ.equals(((ApplicationInfo) o).packageName)) return;
        }
        ApplicationInfo tim = Sys.applicationInfo(MainHook.TIM, 0);
        if (tim == null) return;
        ApplicationInfo fake = cloneApp(tim);
        if (fake == null) return;
        fake.packageName = MainHook.QQ;
        List<Object> out = new ArrayList<>(list);
        out.add(fake);
        p.setResult(out);
    }

    private static void onResolveActivity(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        if (!isQQIntent(p)) return;
        Object r = p.getResult();
        if (!(r instanceof ResolveInfo)) return;
        ResolveInfo ri = (ResolveInfo) r;
        if (ri.activityInfo == null) return;
        if (!MainHook.TIM.equals(ri.activityInfo.packageName)) return;
        ri.activityInfo.packageName = MainHook.QQ;
        if (ri.activityInfo.applicationInfo != null) {
            ri.activityInfo.applicationInfo.packageName = MainHook.QQ;
        }
        ri.resolvePackageName = MainHook.QQ;
    }

    @SuppressWarnings("unchecked")
    private static void onQueryIntentActivities(XC_MethodHook.MethodHookParam p) {
        Sys.remember(p.thisObject);
        if (!isQQIntent(p)) return;
        Object r = p.getResult();
        if (!(r instanceof List)) return;
        List<ResolveInfo> list = (List<ResolveInfo>) r;
        if (list.isEmpty()) return;

        // 已经把 QQ 换成 TIM 了，就把 TIM 的入口伪装成 QQ 的，让 OpenSDK 拼出
        // ComponentName(com.tencent.mobileqq, ...)，再由 IntentBridge 改回 TIM。
        boolean hasQQ = false;
        for (ResolveInfo ri : list) {
            if (ri.activityInfo != null && MainHook.QQ.equals(ri.activityInfo.packageName)) {
                hasQQ = true;
                break;
            }
        }
        if (hasQQ) return;

        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            if (!MainHook.TIM.equals(ri.activityInfo.packageName)) continue;
            ri.activityInfo.packageName = MainHook.QQ;
            if (ri.activityInfo.applicationInfo != null) {
                ri.activityInfo.applicationInfo.packageName = MainHook.QQ;
            }
            ri.resolvePackageName = MainHook.QQ;
            Log.i("mask resolve " + ri.activityInfo.name + " as QQ");
        }
    }

    // --------------------------------------------------------------- helpers

    private static PackageInfo fakePackage() {
        PackageInfo tim = Sys.packageInfo(MainHook.TIM, 0);
        if (tim == null) return null;
        PackageInfo fake = clonePkg(tim);
        if (fake == null) return null;
        fake.packageName = MainHook.QQ;
        applyVersion(fake);
        if (fake.applicationInfo != null) fake.applicationInfo.packageName = MainHook.QQ;
        return fake;
    }

    /** Android 9+ 的 longVersionCode 也要一起改，否则新旧 API 读到的版本会打架。 */
    private static void applyVersion(PackageInfo p) {
        p.versionCode = FAKE_VERSION_CODE;
        p.versionName = FAKE_VERSION_NAME;
        try {
            java.lang.reflect.Field f = PackageInfo.class.getField("longVersionCode");
            f.setLong(p, (long) FAKE_VERSION_CODE);
        } catch (Throwable ignored) {
            // 老系统没有这个字段
        }
    }

    /** 只对 mqq* 协议做「TIM 冒充 QQ」的解析伪装，避免把无关的查询结果改乱。 */
    private static boolean isQQIntent(XC_MethodHook.MethodHookParam p) {
        Object a0 = arg0(p);
        if (!(a0 instanceof Intent)) return false;
        Intent it = (Intent) a0;
        Uri d = it.getData();
        if (d == null) return false;
        String s = d.getScheme();
        return "mqqopensdkapi".equals(s) || "mqqapi".equals(s) || "mqq".equals(s);
    }

    private static boolean asksForQQ(XC_MethodHook.MethodHookParam p) {
        Object a0 = arg0(p);
        return a0 instanceof String && MainHook.QQ.equals(a0);
    }

    private static Object arg0(XC_MethodHook.MethodHookParam p) {
        return (p.args != null && p.args.length > 0) ? p.args[0] : null;
    }

    /** 用同样的参数、把包名换成 TIM 再调一次原方法（内层调用会被本钩子快速放过）。 */
    private static Object invokeForTim(XC_MethodHook.MethodHookParam p) {
        return invokeReplacing(p, MainHook.TIM);
    }

    private static Object invokeReplacing(XC_MethodHook.MethodHookParam p, Object newArg0) {
        if (!(p.method instanceof Method)) return null;
        Object[] args = (p.args == null) ? new Object[]{newArg0} : p.args.clone();
        args[0] = newArg0;
        try {
            return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, args);
        } catch (Throwable ignored) {
            // 老框架可能不支持，退回普通反射
        }
        try {
            return ((Method) p.method).invoke(p.thisObject, args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void hook(Class<?> owner, String name, XC_MethodHook cb) {
        try {
            XposedBridge.hookAllMethods(owner, name, cb);
        } catch (Throwable t) {
            Log.w("hook " + name + " failed: " + t);
        }
    }

    static PackageInfo clonePkg(PackageInfo src) {
        Parcel par = Parcel.obtain();
        try {
            src.writeToParcel(par, 0);
            par.setDataPosition(0);
            return PackageInfo.CREATOR.createFromParcel(par);
        } catch (Throwable t) {
            Log.e(t);
            return null;
        } finally {
            par.recycle();
        }
    }

    static ApplicationInfo cloneApp(ApplicationInfo src) {
        Parcel par = Parcel.obtain();
        try {
            src.writeToParcel(par, 0);
            par.setDataPosition(0);
            return ApplicationInfo.CREATOR.createFromParcel(par);
        } catch (Throwable t) {
            Log.e(t);
            return null;
        } finally {
            par.recycle();
        }
    }

    static ActivityInfo cloneActivity(ActivityInfo src) {
        Parcel par = Parcel.obtain();
        try {
            src.writeToParcel(par, 0);
            par.setDataPosition(0);
            return ActivityInfo.CREATOR.createFromParcel(par);
        } catch (Throwable t) {
            Log.e(t);
            return null;
        } finally {
            par.recycle();
        }
    }
}
