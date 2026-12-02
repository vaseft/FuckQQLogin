package com.dsh.timqqlogin;

import android.content.Intent;
import android.os.Bundle;

import java.util.Set;

/** 把 Intent 压成一行可读文本，用来记录授权请求和回执。 */
final class Dump {

    private Dump() {}

    static String one(Intent it) {
        if (it == null) return "null";
        StringBuilder sb = new StringBuilder();
        sb.append("act=").append(it.getAction());
        if (it.getComponent() != null) sb.append(" cmp=").append(it.getComponent().flattenToShortString());
        if (it.getPackage() != null) sb.append(" pkg=").append(it.getPackage());
        if (it.getDataString() != null) sb.append(" data=").append(brief(it.getDataString(), 160));
        try {
            Bundle b = it.getExtras();
            if (b != null && !b.isEmpty()) {
                Set<String> keys = b.keySet();
                int n = 0;
                sb.append(" extras{");
                for (String k : keys) {
                    if (n++ >= 12) {
                        sb.append(" …");
                        break;
                    }
                    Object v;
                    try {
                        v = b.get(k);
                    } catch (Throwable t) {
                        v = "<unreadable>";
                    }
                    sb.append(k).append('=').append(brief(String.valueOf(v), 220)).append(';');
                }
                sb.append('}');
            }
        } catch (Throwable t) {
            sb.append(" extras=<err>");
        }
        return brief(sb.toString(), 1800);
    }

    static String brief(String s, int max) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').replace('\r', ' ');
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
