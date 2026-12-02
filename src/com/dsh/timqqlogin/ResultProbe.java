package com.dsh.timqqlogin;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 抓授权回执：QQ 登录失败时，最终都会回到 onActivityResult（或带 key_response 的 Intent）。
 * 这里把 resultCode / action / extras 原样记下来，errorcode 和 msg 就能直接看到。
 */
final class ResultProbe {

    private static boolean installed;

    private ResultProbe() {}

    static void install() {
        if (installed) return;
        installed = true;
        try {
            XposedBridge.hookAllMethods(Activity.class, "onActivityResult", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        onResult(p);
                    } catch (Throwable ignored) {
                    }
                }
            });
            Log.i("result probe installed");
        } catch (Throwable t) {
            Log.w("result probe failed: " + t);
        }
    }

    private static void onResult(XC_MethodHook.MethodHookParam p) {
        Config.refresh(false);
        if (!Config.fileLog) return;
        if (!(p.thisObject instanceof Activity)) return;

        int requestCode = -1;
        int resultCode = -1;
        Intent data = null;
        if (p.args != null) {
            for (Object a : p.args) {
                if (a instanceof Integer) {
                    if (requestCode == -1) requestCode = (Integer) a;
                    else resultCode = (Integer) a;
                } else if (a instanceof Intent) {
                    data = (Intent) a;
                }
            }
        }
        if (data == null) return;
        if (!interesting(data)) return;

        Activity act = (Activity) p.thisObject;
        Log.row("AAR " + act.getClass().getSimpleName()
                + " req=" + requestCode + " res=" + resultCode
                + " | " + Dump.one(data));
    }

    /** 只记和授权有关的回执，避免把游戏里其它 startActivityForResult 全刷进来。 */
    private static boolean interesting(Intent data) {
        try {
            String action = data.getAction();
            if (action != null && action.toLowerCase().contains("tencent")) return true;
            Bundle b = data.getExtras();
            if (b == null) return false;
            Set<String> keys = b.keySet();
            for (String k : keys) {
                if (k == null) continue;
                String low = k.toLowerCase();
                if (low.contains("response") || low.contains("error") || low.contains("sso")
                        || low.contains("tencent") || low.contains("qq")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
