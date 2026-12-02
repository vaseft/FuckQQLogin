package com.dsh.timqqlogin;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * SDK 层兜底：把「QQ 是否安装 / 版本够不够 / 能不能 SSO」这些结论直接钉成 true。
 *
 * 为什么要这一层：PackageManager 伪装在多数游戏里够用，但 MSDK（腾讯手游统一 SDK）
 * 会用自己的 isAppInstalled，OpenSDK 还有 isSupportSSOLogin / isAgentActivityExist /
 * compareQQVersion 等一串旁路判断。任何一条走不通，游戏就显示「未安装 QQ / 去下载」。
 * 这里按 类名+方法名 挂钩，类不存在就静默跳过，不影响其它游戏。
 */
final class SdkSpoof {

    /** 直接返回 true 的布尔方法。 */
    private static final String[][] BOOL_TRUE = {
            {"com.tencent.open.utils.SystemUtils", "isQQInstalled"},
            {"com.tencent.open.utils.SystemUtils", "isAgentActivityExist"},
            {"com.tencent.open.utils.SystemUtils", "isTargetActivityExist"},
            {"com.tencent.open.utils.SystemUtils", "compareQQVersion"},
            {"com.tencent.open.utils.SystemUtils", "isQQBranchInstalled"},
            {"com.tencent.tauth.Tencent", "isQQInstalled"},
            {"com.tencent.tauth.Tencent", "isSupportSSOLogin", "sso"},
            {"com.tencent.tauth.Tencent", "checkActivityAvailable"},
            {"com.tencent.mobileqq.openpay.api.a", "isMobileQQInstalled"},
            {"com.tencent.mobileqq.openpay.api.a", "isMobileQQSupportApi"},
    };

    /** isAppInstalled(String)：只对 QQ/TIM 包名答 true。 */
    private static final String[][] APP_INSTALLED = {
            {"com.itop.gcloud.msdk.tools.MSDKDeviceInfo", "isAppInstalled"},
            {"com.itop.gcloud.msdk.api.tools.MSDKTools", "isAppInstalled"},
            {"com.itop.gcloud.msdk.pixui.core.tools.CommonTools", "isAppInstalled"},
            {"com.itop.gcloud.msdk.pixui.webview.JsProcessor", "isAppInstalled"},
            {"com.ihoc.mgpa.toolkit.util.DeviceUtil", "isAppInstalled"},
    };

    /** 版本号查询：QQ 被问就答 9.3.90 / 17090。 */
    private static final String[][] VERSION = {
            {"com.tencent.open.utils.SystemUtils", "getAppVersionName"},
            {"com.tencent.tauth.Tencent", "queryQQAppVersion"},
            {"com.tencent.open.utils.SystemUtils", "getAppVersion"},
    };

    private static final String FAKE_VERSION_NAME = "9.3.90";
    private static final int FAKE_VERSION_CODE = 17090;

    private static boolean installed;
    private static int hits;

    private SdkSpoof() {}

    static void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        int ok = 0;
        for (String[] pair : BOOL_TRUE) {
            if (pair.length > 2 && "sso".equals(pair[2]) && !Config.forceSso) continue;
            ok += hookBool(cl, pair[0], pair[1]);
        }
        for (String[] pair : APP_INSTALLED) ok += hookAppInstalled(cl, pair[0], pair[1]);
        for (String[] pair : VERSION) ok += hookVersion(cl, pair[0], pair[1]);
        ok += hookWebLoginFlag(cl);
        Log.i("sdk spoof hooks = " + ok);
    }

    /**
     * OpenConfig 里有个服务端开关 C_LoginWeb：为 true 时 AuthAgent 直接跳过 SSO 走网页登录，
     * 表现就是「QQ 渠道登录失败」且完全没有启动 QQ 的痕迹。这里强制它 false。
     */
    private static int hookWebLoginFlag(ClassLoader cl) {
        try {
            Class<?> c = Class.forName("com.tencent.open.utils.OpenConfig", false, cl);
            XposedBridge.hookAllMethods(c, "getBoolean", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    String key = firstString(p.args);
                    if (!"C_LoginWeb".equals(key)) return;
                    Object r = p.getResult();
                    if (Boolean.TRUE.equals(r)) {
                        p.setResult(Boolean.FALSE);
                        Log.i("force C_LoginWeb=false (走 SSO)");
                    }
                }
            });
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String firstString(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof String) return (String) a;
        }
        return null;
    }

    private static int hookBool(ClassLoader cl, String cls, final String method) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            XposedBridge.hookAllMethods(c, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Config.refresh(false);
                    if (Config.hideQq && "isQQInstalled".equals(method)) {
                        p.setResult(Boolean.FALSE);
                        return;
                    }
                    if (p.getResult() instanceof Boolean && (Boolean) p.getResult()) return;
                    p.setResult(Boolean.TRUE);
                    if (hits++ < 20) {
                        Log.i("spoof " + method + " -> true");
                        if ("isAgentActivityExist".equals(method) && hits < 6) Log.row("CALLER " + caller());
                    }
                }
            });
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int hookAppInstalled(ClassLoader cl, String cls, final String method) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            XposedBridge.hookAllMethods(c, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!asksForQQ(p.args)) return;
                    p.setResult(Boolean.TRUE);
                    if (hits++ < 20) Log.i("spoof " + method + "(QQ) -> true");
                }
            });
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int hookVersion(ClassLoader cl, String cls, final String method) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            XposedBridge.hookAllMethods(c, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!asksForQQ(p.args)) return;
                    Object r = p.getResult();
                    if (hits++ < 20) Log.i("spoof " + method + " -> " + FAKE_VERSION_NAME);
                    if (r instanceof String) {
                        p.setResult(FAKE_VERSION_NAME);
                    } else if (r instanceof Integer) {
                        p.setResult(FAKE_VERSION_CODE);
                    } else if (r instanceof Long) {
                        p.setResult((long) FAKE_VERSION_CODE);
                    }
                }
            });
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String caller() {
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder();
            for (int i = 2; i < Math.min(st.length, 7); i++) {
                sb.append(st[i].getClassName()).append('#').append(st[i].getMethodName()).append(" < ");
            }
            return sb.toString();
        } catch (Throwable t) {
            return "?";
        }
    }

    /** 参数里是否出现了 com.tencent.mobileqq / com.tencent.tim。 */
    private static boolean asksForQQ(Object[] args) {
        if (args == null) return false;
        for (Object a : args) {
            if (!(a instanceof String)) continue;
            String s = (String) a;
            if (MainHook.QQ.equals(s) || MainHook.TIM.equals(s)) return true;
        }
        return false;
    }

    /** 供排查：把已安装的类名列表打出来，方便按游戏版本补。 */
    static void dumpCandidates(ClassLoader cl) {
        String[] probe = {
                "com.tencent.open.utils.SystemUtils",
                "com.tencent.tauth.Tencent",
                "com.itop.gcloud.msdk.tools.MSDKDeviceInfo",
                "com.itop.gcloud.msdk.api.tools.MSDKTools",
                "com.tencent.mobileqq.openpay.api.a",
        };
        for (String n : probe) {
            try {
                Class.forName(n, false, cl);
                Log.i("class present: " + n);
            } catch (Throwable t) {
                Log.i("class missing: " + n);
            }
        }
    }
}
