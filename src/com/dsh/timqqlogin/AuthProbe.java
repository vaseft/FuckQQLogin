package com.dsh.timqqlogin;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 分支探针：把 OpenSDK 登录的每一步都留痕，用来判断它到底走没走 SSO。
 *
 *   Tencent.login()            —— 游戏真的发起 QQ 登录了吗
 *   AuthAgent.doLogin()        —— 进到授权流程，返回码直接说明结果
 *   AuthDialog / TDialog       —— 说明退回了网页授权（=没走 TIM）
 *   getAgentActivityIntent()   —— 说明拼了 SSO 目标 Intent
 */
final class AuthProbe {

    private static boolean installed;

    private AuthProbe() {}

    static void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        hook(cl, "com.tencent.tauth.Tencent", "login", 0);
        hook(cl, "com.tencent.connect.auth.AuthAgent", "doLogin", 1);
        hook(cl, "com.tencent.connect.auth.AuthAgent", "reAuth", 1);
        hook(cl, "com.tencent.open.auth.AuthDialog", "<init>", 0);
        hook(cl, "com.tencent.open.auth.TDialog", "<init>", 0);
        hook(cl, "com.tencent.connect.common.BaseApi", "getAgentActivityIntent", 0);
        hook(cl, "com.tencent.connect.common.BaseApi", "startAssitActivity", 0);
        Log.i("auth probe installed");
    }

    /** retMode: 0=void，1=返回 int 的话打出来 */
    private static void hook(ClassLoader cl, String cls, final String method, final int retMode) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            XposedBridge.hookAllMethods(c, method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    Log.row("CALL " + method + "(" + (p.args == null ? 0 : p.args.length) + ")");
                }

                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (retMode == 1) {
                        Object r = p.getResult();
                        Log.row("RET  " + method + " = " + r);
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }
}
