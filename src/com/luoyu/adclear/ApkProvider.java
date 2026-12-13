package com.luoyu.adclear;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 把下载好的更新 APK 以 content uri 供系统安装器读取，
 * 替代 androidx FileProvider（本项目不引第三方依赖）。
 * 只暴露外部文件目录 Downloads 下的 .apk 文件。
 */
public class ApkProvider extends ContentProvider {

    public static final String AUTHORITY = "com.luoyu.adclear.apkprovider";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || !name.endsWith(".apk")
                || name.contains("/") || name.contains("..")) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        File dir = getContext().getExternalFilesDir(
                Environment.DIRECTORY_DOWNLOADS);
        File apk = new File(dir, name);
        if (!apk.exists()) throw new FileNotFoundException(String.valueOf(uri));
        return ParcelFileDescriptor.open(apk,
                ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
