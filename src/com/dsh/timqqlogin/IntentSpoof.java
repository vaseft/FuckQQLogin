package com.dsh.timqqlogin;

import android.content.ComponentName;
import android.content.Intent;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 在 OpenSDK 生成 SSO 目标 Intent 的地方直接改成 TIM。
 *
 * 为什么在这里改：BaseApi.startAssitActivity 会把 QQ 的 Intent 塞进游戏自己的
 * AssistActivity 里再转发，拦截"发出"那一步不稳定（v1.0~v1.3 就是这么漏的）。
 * 而 getAgentActivityIntent() 是 SDK 自己拼目标组件的唯一入口，改它的返回值最稳。
 */
final class IntentSpoof {

    private static final String AGENT = "com.tencent.open.agent.AgentActivity";
    private static final String AUTHORITY = "com.tencent.open.agent.AuthorityActivity";

    private static boolean installed;
    private static int rewritten;

    private IntentSpoof() {}

    static void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        try {
            Class<?> base = Class.forName("com.tencent.connect.common.BaseApi", false, cl);
            XposedBridge.hookAllMethods(base, "getAgentActivityIntent", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    rewrite(p, AGENT);
                }
            });
            XposedBridge.hookAllMethods(base, "getTargetActivityIntent", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    rewrite(p, AGENT);
                }
            });
            Log.i("intent spoof installed");
        } catch (Throwable t) {
            Log.w("intent spoof failed: " + t);
        }
    }

    private static void rewrite(XC_MethodHook.MethodHookParam p, String activityClass) {
        try {
            Object r = p.getResult();
            if (!(r instanceof Intent)) return;
            Config.refresh(false);
            if (!Config.forceSso) return;

            Intent it = (Intent) r;
            ComponentName cn = it.getComponent();
            if (cn != null && MainHook.TIM.equals(cn.getPackageName())) return;

            // 只有原本指向 QQ 的才改，别的（微信、QQ 空间等）不动
            boolean toQQ = cn != null && MainHook.QQ.equals(cn.getPackageName());
            if (!toQQ) return;

            if (activityClass.equals(AGENT) && !IntentBridge.exportedActivity(
                    new ComponentName(MainHook.TIM, AGENT))) {
                Log.w("TIM has no exported " + AGENT);
                return;
            }
            it.setClassName(MainHook.TIM, activityClass);
            if (rewritten++ < 10) Log.i("rewrite sdk intent -> " + it.getComponent().flattenToShortString());
        } catch (Throwable t) {
            Log.w("rewrite failed: " + t);
        }
    }
}
