package com.dsh.timqqlogin;

import android.content.ComponentName;
import android.content.Intent;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 钩 OpenSDK 真正发起授权的入口。
 *
 * BaseApi 里发起 SSO 一共四个方法（Assit / Assist 两种拼写都有），它们都会拿到
 * 一个指向 QQ 的 Intent，再包进游戏自己的 AssistActivity 转发。在参数上把它换成 TIM，
 * 后续无论怎么包装、转发多少次，最终目标都是 TIM。
 */
final class AssistHooks {

    private static final String[] METHODS = {
            "startAssitActivity",
            "startAssistActivity",
    };

    private static boolean installed;
    private static int hits;

    private AssistHooks() {}

    static void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        int n = 0;
        try {
            Class<?> base = Class.forName("com.tencent.connect.common.BaseApi", false, cl);
            for (String name : METHODS) {
                XposedBridge.hookAllMethods(base, name, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            rewriteArg(p);
                        } catch (Throwable t) {
                            Log.w("assist rewrite failed: " + t);
                        }
                    }
                });
                n++;
            }
            Log.i("assist hooks installed = " + n);
        } catch (Throwable t) {
            Log.w("assist hooks failed: " + t);
        }
    }

    private static void rewriteArg(XC_MethodHook.MethodHookParam p) {
        Config.refresh(false);
        if (!Config.forceSso) return;
        if (p.args == null) return;

        for (int i = 0; i < p.args.length; i++) {
            Object a = p.args[i];
            if (!(a instanceof Intent)) continue;
            Intent it = (Intent) a;
            if (hits++ < 20) Log.row("ASSIST " + p.method.getName() + " | " + Dump.one(it));

            ComponentName cn = it.getComponent();
            boolean toQQ = (cn != null && MainHook.QQ.equals(cn.getPackageName()))
                    || MainHook.QQ.equals(it.getPackage());
            if (!toQQ) return;
            if (!IntentBridge.exportedActivity(
                    new ComponentName(MainHook.TIM, "com.tencent.open.agent.AgentActivity"))) {
                Log.w("TIM AgentActivity not exported");
                return;
            }
            it.setClassName(MainHook.TIM, "com.tencent.open.agent.AgentActivity");
            if (hits < 20) Log.i("assist intent -> TIM");
            return;
        }
    }
}
