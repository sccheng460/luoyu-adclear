package com.luoyu.adclear;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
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
 * 应用内自动更新：打开 AdPass 静默查 GitHub Release latest，发现新版
 * 自动用系统 DownloadManager 下载，下载完成自动拉起系统安装器
 * （系统安装确认那一下无法免）。同一版本不重复下载、不重复自动拉起，
 * 之后靠横幅点击安装。纯 framework API，无第三方依赖。
 */
public final class UpdateChecker {

    private static final String API =
            "https://api.github.com/repos/sccheng460/luoyu-adclear/releases/tags/latest";
    private static final Pattern ASSET =
            Pattern.compile("^luoyu-adclear-([0-9]+(?:\\.[0-9]+)*)\\.apk$");
    private static final String PREFS = "adpass_update";

    public interface Callback {
        /** error 非空表示检查失败；hasUpdate 时 version/url/size 有效。主线程回调。 */
        void onResult(boolean hasUpdate, String version, String url,
                      long size, String error);
    }

    /** 横幅状态回调（主线程）：text 为横幅文案，ready 表示可点击安装。 */
    public interface StateListener {
        void onState(String text, boolean ready, boolean failed);
    }

    private UpdateChecker() {
    }

    // ------------------------------------------------------------- 检查

    public static void check(final Activity activity, final Callback cb) {
        final String current = currentVersion(activity);
        new Thread(new Runnable() {
            public void run() {
                String version = null, url = null, error = null;
                long size = 0;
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
                                size = a.optLong("size", 0);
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
                final long s = size;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        cb.onResult(has, v, u, s, e);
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

    // ------------------------------------------------------------- 自动下载

    private static StateListener listener;
    private static String activeVersion;
    private static long activeId = -1;
    private static boolean receiverOn;
    private static final Handler handler = new Handler(Looper.getMainLooper());

    /**
     * 发现新版后自动下载：已有同版本完整包直接复用；同版本下载中则
     * 接上进度；否则新开下载。下载完成自动拉起安装器（同版本只自动
     * 拉起一次）。force=true 为横幅手动重试，忽略已拉起记录。
     */
    public static void autoDownload(final Activity activity, final String url,
                                    final String version, final long size,
                                    boolean force, StateListener l) {
        final Context app = activity.getApplicationContext();
        listener = l;
        activeVersion = version;

        File apk = apkFile(app, version);
        if (isUsable(app, apk, version, size)) {
            onReady(app, version, force);
            return;
        }

        SharedPreferences sp = prefs(app);
        long savedId = sp.getLong("dl_id", -1);
        if (version.equals(sp.getString("dl_version", null)) && savedId >= 0
                && isDownloading(app, savedId)) {
            activeId = savedId;
            emit("发现新版 " + version + " · 下载中…", false, false);
            ensureReceiver(app);
            poll(activity);
            return;
        }

        if (apk.exists()) apk.delete();
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
        req.setTitle("AdPass " + version);
        req.setDescription("正在下载更新");
        req.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setMimeType("application/vnd.android.package-archive");
        req.setDestinationInExternalFilesDir(app,
                Environment.DIRECTORY_DOWNLOADS, apk.getName());

        final DownloadManager dm = (DownloadManager)
                app.getSystemService(Context.DOWNLOAD_SERVICE);
        try {
            activeId = dm.enqueue(req);
        } catch (Throwable t) {
            emit("新版 " + version + " 下载启动失败 · 点击重试", false, true);
            return;
        }
        sp.edit().putString("dl_version", version)
                .putLong("dl_id", activeId).apply();
        emit("发现新版 " + version + " · 下载中…", false, false);
        ensureReceiver(app);
        poll(activity);
    }

    /** 横幅点击：已下载好则拉起安装；失败状态由界面重新走 autoDownload。 */
    public static boolean installIfReady(Activity activity, String version,
                                         long size) {
        Context app = activity.getApplicationContext();
        File apk = apkFile(app, version);
        if (!isUsable(app, apk, version, size)) return false;
        install(app, apk);
        return true;
    }

    private static void onReady(Context app, String version, boolean force) {
        emit("新版 " + version + " 已下载 · 点击安装", true, false);
        SharedPreferences sp = prefs(app);
        if (force || !version.equals(sp.getString("auto_launched", null))) {
            sp.edit().putString("auto_launched", version).apply();
            install(app, apkFile(app, version));
        }
    }

    private static void ensureReceiver(final Context app) {
        if (receiverOn) return;
        receiverOn = true;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            public void onReceive(Context ctx, Intent intent) {
                if (intent.getLongExtra(
                        DownloadManager.EXTRA_DOWNLOAD_ID, -1) != activeId) return;
                onDownloadDone(app);
            }
        };
        register(app, receiver,
                new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
    }

    private static void onDownloadDone(Context app) {
        String version = activeVersion;
        if (version == null) return;
        int status = queryStatus(app, activeId);
        if (status != DownloadManager.STATUS_SUCCESSFUL) {
            emit("新版 " + version + " 下载失败 · 点击重试", false, true);
            return;
        }
        File apk = apkFile(app, version);
        if (!apk.exists() || apk.length() == 0) {
            emit("新版 " + version + " 下载文件异常 · 点击重试", false, true);
            return;
        }
        prefs(app).edit().remove("dl_version").remove("dl_id").apply();
        onReady(app, version, false);
    }

    /** 轮询下载进度刷横幅；下载结束或界面销毁即停。 */
    private static void poll(final Activity activity) {
        handler.postDelayed(new Runnable() {
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                Context app = activity.getApplicationContext();
                DownloadManager dm = (DownloadManager)
                        app.getSystemService(Context.DOWNLOAD_SERVICE);
                Cursor cur = null;
                try {
                    cur = dm.query(new DownloadManager.Query()
                            .setFilterById(activeId));
                    if (cur == null || !cur.moveToFirst()) return;
                    int status = cur.getInt(cur.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_STATUS));
                    if (status == DownloadManager.STATUS_SUCCESSFUL
                            || status == DownloadManager.STATUS_FAILED) {
                        return; // 完成广播会处理
                    }
                    long done = cur.getLong(cur.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    long total = cur.getLong(cur.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    if (total > 0 && activeVersion != null) {
                        emit("发现新版 " + activeVersion + " · 下载中 "
                                + (done * 100 / total) + "%", false, false);
                    }
                } catch (Throwable ignore) {
                } finally {
                    if (cur != null) cur.close();
                }
                poll(activity);
            }
        }, 800);
    }

    private static boolean isDownloading(Context app, long id) {
        int s = queryStatus(app, id);
        return s == DownloadManager.STATUS_RUNNING
                || s == DownloadManager.STATUS_PENDING
                || s == DownloadManager.STATUS_PAUSED;
    }

    private static int queryStatus(Context app, long id) {
        DownloadManager dm = (DownloadManager)
                app.getSystemService(Context.DOWNLOAD_SERVICE);
        Cursor cur = null;
        try {
            cur = dm.query(new DownloadManager.Query().setFilterById(id));
            if (cur != null && cur.moveToFirst()) {
                return cur.getInt(cur.getColumnIndexOrThrow(
                        DownloadManager.COLUMN_STATUS));
            }
        } catch (Throwable ignore) {
        } finally {
            if (cur != null) cur.close();
        }
        return -1;
    }

    /** 已下载包校验：文件在、大小对得上（有预期大小时）、包内版本号一致。 */
    private static boolean isUsable(Context app, File apk, String version,
                                    long size) {
        if (!apk.exists() || apk.length() == 0) return false;
        if (size > 0 && apk.length() != size) return false;
        try {
            PackageInfo pi = app.getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            return pi != null && version.equals(pi.versionName)
                    && app.getPackageName().equals(pi.packageName);
        } catch (Throwable t) {
            return false;
        }
    }

    private static File apkFile(Context app, String version) {
        File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        return new File(dir, "AdPass-" + version + ".apk");
    }

    private static SharedPreferences prefs(Context app) {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void emit(final String text, final boolean ready,
                             final boolean failed) {
        final StateListener l = listener;
        if (l == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            l.onState(text, ready, failed);
        } else {
            handler.post(new Runnable() {
                public void run() {
                    l.onState(text, ready, failed);
                }
            });
        }
    }

    // ------------------------------------------------------------- 安装

    private static void install(Context app, File apk) {
        if (!canInstall(app)) {
            Toast.makeText(app, "请先允许 AdPass 安装应用，再点横幅安装",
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
