package com.luoyu.adclear;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/**
 * 模块配置。
 *
 * 2.7 起不再使用 XSharedPreferences（LSPosed 已废弃）。
 * UI 侧：写自己进程的 SharedPreferences。
 * Hook 侧：通过 ConfigProvider 查询（ContentProvider，官方推荐替代方案）。
 */
public final class Config {

    public static final String PREFS_NAME = "luoyu_config";

    private Config() {
    }

    public static String keyOf(String packageName) {
        return "enable:" + packageName;
    }

    // ------------------------------------------------------------------ UI 侧

    public static boolean isEnabled(Context ctx, String packageName) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return sp.getBoolean(keyOf(packageName), true);
        } catch (Throwable t) {
            return true;
        }
    }

    public static void setEnabled(Context ctx, String packageName, boolean enabled) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putBoolean(keyOf(packageName), enabled).apply();
        } catch (Throwable ignore) {
        }
    }

    // ---------------------------------------------------------------- Hook 侧

    /** 目标进程内调用：查询模块 APK 暴露的 ContentProvider，失败按开启处理 */
    public static boolean isEnabledInHook(Context ctx, String packageName) {
        // 4.7：不再通过 ContentProvider 查询（exported provider 会导致 LSPosed 管理器崩溃）
        return true;
    }
}
