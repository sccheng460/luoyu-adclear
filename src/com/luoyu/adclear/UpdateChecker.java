package com.luoyu.adclear;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用内更新：查 GitHub Release latest，有新版用系统 DownloadManager
 * 下载，完成后自动拉起安装界面。纯 framework API，无第三方依赖。
 */
public final class UpdateChecker {

    private static final String API =
            "https://api.github.com/repos/sccheng460/luoyu-adclear/releases/tags/latest";
    private static final Pattern ASSET =
            Pattern.compile("^luoyu-adclear-([0-9]+(?:\\.[0-9]+)*)\\.apk$");

    public interface Callback {
        /** error 非空表示检查失败；hasUpdate 时 version/url 有效。主线程回调。 */
        void onResult(boolean hasUpdate, String version, String url, String error);
    }

    private UpdateChecker() {
    }

    // ------------------------------------------------------------- 检查

    public static void check(final Activity activity, final Callback cb) {
        final String current = currentVersion(activity);
        new Thread(new Runnable() {
            public void run() {
                String version = null, url = null, error = null;
                try {
                    JSONObject rel = new JSONObject(httpGet(API));
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            Matcher m = ASSET.matcher(a.optString("name"));
                            if (m.matches()) {
                                version = m.group(1);
                                url = a.optString("browser_download_url");
                                break;
                            }
                        }
                    }
                    if (version == null || url == null || url.length() == 0) {
                        error = "未找到安装包";
                    }
                } catch (Throwable t) {
                    error = "检查失败，请确认网络（GitHub 可能需要代理）";
                }
                final boolean has = error == null
                        && compareVersion(version, current) > 0;
                final String v = version, u = url, e = error;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        cb.onResult(has, v, u, e);
                    }
                });
            }
        }).start();
    }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "AdPass-UpdateChecker");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        r.close();
        c.disconnect();
        return sb.toString();
    }

    static int compareVersion(String a, String b) {
        String[] pa = a.split("\\."), pb = b.split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? parseInt(pa[i]) : 0;
            int vb = i < pb.length ? parseInt(pb[i]) : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String currentVersion(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "0";
        }
    }

    // ------------------------------------------------------------- 下载安装

    public static void downloadAndInstall(final Activity activity,
                                          String url, String version) {
        final Context app = activity.getApplicationContext();
        final String fileName = "AdPass-" + version + ".apk";
        File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir != null) {
            File old = new File(dir, fileName);
            if (old.exists()) old.delete();
        }

        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
        req.setTitle("AdPass " + version);
        req.setDescription("正在下载更新");
        req.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setMimeType("application/vnd.android.package-archive");
        req.setDestinationInExternalFilesDir(app,
                Environment.DIRECTORY_DOWNLOADS, fileName);

        final DownloadManager dm = (DownloadManager)
                app.getSystemService(Context.DOWNLOAD_SERVICE);
        final long id;
        try {
            id = dm.enqueue(req);
        } catch (Throwable t) {
            Toast.makeText(activity, "下载启动失败", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "开始下载 AdPass " + version,
                Toast.LENGTH_SHORT).show();

        BroadcastReceiver receiver = new BroadcastReceiver() {
            public void onReceive(Context ctx, Intent intent) {
                if (intent.getLongExtra(
                        DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                try {
                    app.unregisterReceiver(this);
                } catch (Throwable ignore) {
                }
                onDownloadDone(app, dm, id, fileName);
            }
        };
        IntentFilter filter =
                new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        register(app, receiver, filter);
    }

    private static void onDownloadDone(Context app, DownloadManager dm,
                                       long id, String fileName) {
        int status = -1;
        Cursor cur = null;
        try {
            cur = dm.query(new DownloadManager.Query().setFilterById(id));
            if (cur != null && cur.moveToFirst()) {
                status = cur.getInt(cur.getColumnIndexOrThrow(
                        DownloadManager.COLUMN_STATUS));
            }
        } catch (Throwable ignore) {
        } finally {
            if (cur != null) cur.close();
        }
        if (status != DownloadManager.STATUS_SUCCESSFUL) {
            Toast.makeText(app, "下载失败，请确认网络后重试",
                    Toast.LENGTH_LONG).show();
            return;
        }
        File apk = new File(app.getExternalFilesDir(
                Environment.DIRECTORY_DOWNLOADS), fileName);
        if (!apk.exists()) {
            Toast.makeText(app, "下载文件不存在，请重试",
                    Toast.LENGTH_LONG).show();
            return;
        }
        install(app, apk);
    }

    private static void install(Context app, File apk) {
        if (!canInstall(app)) {
            Toast.makeText(app, "请先允许 AdPass 安装应用，再点一次更新",
                    Toast.LENGTH_LONG).show();
            try {
                Intent i = new Intent(
                        "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                        Uri.parse("package:" + app.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
            } catch (Throwable ignore) {
            }
            return;
        }
        Uri uri = Uri.parse("content://" + ApkProvider.AUTHORITY
                + "/" + apk.getName());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            app.startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(app, "无法拉起安装界面", Toast.LENGTH_LONG).show();
        }
    }

    /** PackageManager.canRequestPackageInstalls 是 API 26，编译平台 23 用反射。 */
    private static boolean canInstall(Context app) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            Method m = app.getPackageManager().getClass()
                    .getMethod("canRequestPackageInstalls");
            Object r = m.invoke(app.getPackageManager());
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            return true;
        }
    }

    /** Android 13+ 动态注册广播需声明导出标志，编译平台 23 用反射。 */
    private static void register(Context app, BroadcastReceiver receiver,
                                 IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                Method m = Context.class.getMethod("registerReceiver",
                        BroadcastReceiver.class, IntentFilter.class, int.class);
                m.invoke(app, receiver, filter, 2); // RECEIVER_EXPORTED
                return;
            } catch (Throwable ignore) {
            }
        }
        app.registerReceiver(receiver, filter);
    }
}
