package com.dsh.timqqlogin;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * TIM 代 QQ 登录。
 *
 * 目标进程：腾讯系游戏 / 任何走 QQ OpenSDK 登录的第三方 App。
 * 做法：在框架层让目标进程以为 com.tencent.mobileqq 已安装，
 *      并把所有指向 QQ 的 Intent 改道到 com.tencent.tim。
 *
 * 不注入 QQ / TIM 自身，避免自己改自己。
 */
public final class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "TIMQQLogin";

    static volatile String PKG;
    static final String QQ = "com.tencent.mobileqq";
    static final String TIM = "com.tencent.tim";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (lp == null || lp.packageName == null) return;
        final String pkg = lp.packageName;
        PKG = pkg;

        // 不碰 QQ / TIM 自己，也不碰系统与 zygote 之外的框架进程
        if (QQ.equals(pkg) || TIM.equals(pkg) || "com.dsh.timqqlogin".equals(pkg)) return;
        if (pkg.startsWith("android") || pkg.startsWith("com.android.")
                || pkg.startsWith("com.google.") || pkg.startsWith("com.qualcomm.")) return;

        try {
            Log.i("inject -> " + pkg + " (" + lp.processName + ")");
            Config.load();
            PkgSpoof.install();
            IntentBridge.install();
            SdkSpoof.install(lp.classLoader);
            IntentSpoof.install(lp.classLoader);
            AssistHooks.install(lp.classLoader);
            AuthProbe.install(lp.classLoader);
            ResultProbe.install();
            if (Log.DEBUG) {
                IntentBridge.dumpTimOpenSdk();
                SdkSpoof.dumpCandidates(lp.classLoader);
            }
        } catch (Throwable t) {
            Log.e(t);
        }
    }
}
