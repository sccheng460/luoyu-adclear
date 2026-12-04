package com.luoyu.adclear;

import android.util.Log;

/** 统一日志：直接走 android.util.Log，不依赖已废弃的 XposedBridge.log */
public final class Logger {

    public static final String TAG = "LuoyuAdClear";

    private Logger() {
    }

    public static void log(String msg) {
        Log.i(TAG, msg);
    }
}
