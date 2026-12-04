package com.luoyu.adclear;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/**
 * 模块配置提供者：把「哪些 App 生效」暴露给目标进程读取。
 *
 * 为什么不用 XSharedPreferences：
 *   LSPosed 已把它标记为废弃（模块列表会提示「使用了已废弃且即将移除的功能」）。
 *   ContentProvider 是官方推荐的替代方案，且不需要 root、不需要跨进程文件权限。
 */
public class ConfigProvider extends ContentProvider {

    public static final String AUTHORITY = "com.luoyu.adclear.config";
    public static final String COLUMN = "enabled";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        String pkg = selection;
        if (pkg == null && selectionArgs != null && selectionArgs.length > 0) {
            pkg = selectionArgs[0];
        }
        MatrixCursor cursor = new MatrixCursor(new String[]{COLUMN});
        if (pkg != null) {
            cursor.addRow(new Object[]{read(getContext(), pkg) ? 1 : 0});
        }
        return cursor;
    }

    static boolean read(Context ctx, String pkg) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    Config.PREFS_NAME, Context.MODE_PRIVATE);
            return sp.getBoolean("enable:" + pkg, true);
        } catch (Throwable t) {
            return true;
        }
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/vnd.com.luoyu.adclear.enabled";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
