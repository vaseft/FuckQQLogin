package com.dsh.timqqlogin;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/** /sdcard/FuckQQLogin/config.properties，改完不用重启游戏（10 秒检查一次）。 */
final class Config {

    static final File DIR = new File("/sdcard/FuckQQLogin");
    static final File FILE = new File(DIR, "config.properties");

    /** 强制 SSO：关掉的话 OpenSDK 会退回网页登录，用于判断是不是 TIM 的协议接不上。 */
    static volatile boolean forceSso = true;

    /** 把回执/授权过程写文件，方便直接取出来发人。 */
    static volatile boolean fileLog = true;

    /** 兜底：把 QQ 彻底藏起来，让 OpenSDK 退回网页登录（QQ 账号+密码）。 */
    static volatile boolean hideQq = false;

    private static volatile long loadedMtime = -1;
    private static volatile long lastCheck = 0;

    private Config() {}

    static void load() {
        if (!DIR.exists()) DIR.mkdirs();
        refresh(true);
    }

    static void refresh(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastCheck < 10000L) return;
        lastCheck = now;
        try {
            if (!FILE.exists()) {
                if (force) writeDefault();
                return;
            }
            long m = FILE.lastModified();
            if (!force && m == loadedMtime) return;
            loadedMtime = m;
            Properties p = new Properties();
            FileInputStream in = new FileInputStream(FILE);
            try {
                p.load(in);
            } finally {
                in.close();
            }
            forceSso = bool(p, "force_sso", true);
            fileLog = bool(p, "file_log", true);
            hideQq = bool(p, "hide_qq", false);
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    private static boolean bool(Properties p, String k, boolean def) {
        String v = p.getProperty(k);
        if (v == null) return def;
        v = v.trim();
        return "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v);
    }

    private static void writeDefault() {
        try {
            Properties p = new Properties();
            p.setProperty("force_sso", "true");
            p.setProperty("file_log", "true");
            p.setProperty("hide_qq", "false");
            FileOutputStream out = new FileOutputStream(FILE);
            try {
                p.store(out, "force_sso=true 强制走 TIM 授权；改了发现登录失败，可设 false 让 OpenSDK 退回网页登录\n"
                        + "file_log=true 把授权回执写到 /sdcard/FuckQQLogin/sso.log\n"
                        + "hide_qq=true 彻底隐藏 QQ，OpenSDK 会退回网页登录（TIM SSO 实在不通时用）");
            } finally {
                out.close();
            }
            loadedMtime = FILE.lastModified();
        } catch (Throwable t) {
            Log.e(t);
        }
    }
}
