package com.luoyu.adclear;

import android.util.Log;

import io.github.libxposed.api.XposedInterface;

/**
 * 统一日志双写：android.util.Log（logcat，tag LuoyuAdClear）
 * + XposedModule.log（LSPosed 管理器日志）。
 *
 * 4.50 真机反馈：懂球帝闪退/微博白屏时 logcat 里一条 LuoyuAdClear
 * 都没有，无从定位。可能原因：目标进程 native 崩溃前 logcat 缓冲
 * 未刷出、ROM 对第三方 logcat 做过滤、或 grep 时机/缓冲轮转错过。
 * 双写后 LSPosed 日志里至少能看到模块载入与规则应用记录。
 */
public final class Logger {

    public static final String TAG = "LuoyuAdClear";

    private static volatile XposedInterface module;

    private Logger() {
    }

    /** Hook.onModuleLoaded 时登记模块实例，供 module.log 双写 */
    public static void attachModule(XposedInterface m) {
        module = m;
    }

    public static void log(String msg) {
        try {
            Log.i(TAG, msg);
        } catch (Throwable ignore) {
        }
        XposedInterface m = module;
        if (m != null) {
            try {
                m.log(Log.INFO, TAG, msg);
            } catch (Throwable ignore) {
            }
        }
    }
}
