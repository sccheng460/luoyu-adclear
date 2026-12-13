package com.luoyu.adclear;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * AdPass —— 主界面（落雨和念念共创，原落雨去广告）
 * 单页浅色版：标题 + 状态一行 + 适配应用列表，不再分 Tab。
 */
public class MainActivity extends Activity {

    private static final int BG = 0xFFEAF7F0;       // 浅薄荷底
    private static final int CARD = 0xFFFFFFFF;
    private static final int TEXT = 0xFF17352B;
    private static final int SUB = 0xFF6B7F76;
    private static final int ACCENT = 0xFF0D9488;   // 青绿
    private static final int PINK = 0xFFEC4899;
    private static final int DIVIDER = 0xFFE3EFE8;

    private List<AppEntry> all;
    private LinearLayout listBox;
    private LinearLayout bannerBox;
    private int expanded = -1;

    // 更新横幅状态
    private String updVersion;
    private String updUrl;
    private long updSize;
    private boolean updReady;
    private boolean updFailed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        all = AppEntry.load(this);
        styleBars();
        setContentView(buildRoot());
        fillList();
        checkUpdate(false);
    }

    private void styleBars() {
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 23) {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    // ------------------------------------------------------------- 骨架

    private View buildRoot() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFitsSystemWindows(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(28));
        scroll.addView(root);

        root.addView(buildHeader());

        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(bannerBox);

        TextView section = text("适配应用", 13, SUB, false);
        section.setPadding(dp(4), dp(22), 0, dp(10));
        root.addView(section);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);

        root.addView(buildFooter());
        return scroll;
    }

    private View buildHeader() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        try {
            icon.setImageDrawable(getPackageManager()
                    .getApplicationIcon(getPackageName()));
        } catch (Throwable ignore) {
        }
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(dp(56), dp(56));
        iconLp.rightMargin = dp(14);
        head.addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text("AdPass", 28, TEXT, true));

        int installed = 0;
        for (AppEntry e : all) {
            if (e.installed) installed++;
        }
        TextView sub = text("版本 " + versionName() + " · 已适配 " + all.size()
                + " 个应用，本机 " + installed + " 个", 13, SUB, false);
        sub.setPadding(0, dp(3), 0, 0);
        texts.addView(sub);
        head.addView(texts);
        return head;
    }

    private View buildFooter() {
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setGravity(Gravity.CENTER_HORIZONTAL);
        foot.setPadding(0, dp(18), 0, 0);

        TextView tip = text("在 LSPosed 中启用并勾选作用域后，"
                + "强制停止目标应用再打开即可生效", 12, SUB, false);
        tip.setGravity(Gravity.CENTER);
        tip.setLineSpacing(dp(4), 1f);
        foot.addView(tip);

        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER);

        TextView update = text("检查更新", 14, ACCENT, true);
        update.setPadding(dp(16), dp(12), dp(16), dp(8));
        update.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                checkUpdate(true);
            }
        });
        links.addView(update);

        TextView link = text("打开 LSPosed", 14, ACCENT, true);
        link.setPadding(dp(16), dp(12), dp(16), dp(8));
        link.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openLsposed();
            }
        });
        links.addView(link);
        foot.addView(links);
        return foot;
    }

    // ------------------------------------------------------------- 更新

    /** 打开即自动检查：有新版自动下载，下完自动弹安装确认；失败静默。 */
    private void checkUpdate(final boolean manual) {
        showBanner("正在检查更新…", false);
        UpdateChecker.check(this, new UpdateChecker.Callback() {
            public void onResult(boolean hasUpdate, String version,
                                 String url, long size, String error) {
                if (hasUpdate) {
                    updVersion = version;
                    updUrl = url;
                    updSize = size;
                    updReady = false;
                    updFailed = false;
                    UpdateChecker.autoDownload(MainActivity.this, url,
                            version, size, false, stateListener);
                } else {
                    bannerBox.removeAllViews();
                    if (manual) {
                        Toast.makeText(MainActivity.this,
                                error != null ? error : "已是最新版本",
                                Toast.LENGTH_LONG).show();
                    }
                }
            }
        });
    }

    private final UpdateChecker.StateListener stateListener =
            new UpdateChecker.StateListener() {
                public void onState(String text, boolean ready,
                                    boolean failed) {
                    updReady = ready;
                    updFailed = failed;
                    showBanner(text, ready || failed);
                }
            };

    private void showBanner(String label, boolean clickable) {
        bannerBox.removeAllViews();
        TextView banner = text(label, 15, 0xFFFFFFFF, true);
        banner.setGravity(Gravity.CENTER);
        banner.setBackground(round(clickable ? ACCENT : 0xFF5FB3A6, dp(16)));
        banner.setPadding(dp(16), dp(14), dp(16), dp(14));
        banner.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (updVersion == null) return;
                if (updReady) {
                    if (!UpdateChecker.installIfReady(
                            MainActivity.this, updVersion, updSize)) {
                        updReady = false;
                        UpdateChecker.autoDownload(MainActivity.this, updUrl,
                                updVersion, updSize, true, stateListener);
                    }
                } else if (updFailed) {
                    updFailed = false;
                    UpdateChecker.autoDownload(MainActivity.this, updUrl,
                            updVersion, updSize, true, stateListener);
                } else {
                    Toast.makeText(MainActivity.this, "正在下载，稍等一下",
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        bannerBox.addView(banner, lp);
    }

    // ------------------------------------------------------------- 应用列表

    private void fillList() {
        listBox.removeAllViews();
        for (int i = 0; i < all.size(); i++) {
            listBox.addView(buildAppCard(i, all.get(i)));
        }
    }

    private View buildAppCard(final int index, final AppEntry e) {
        final boolean open = index == expanded;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, dp(18)));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        if (e.icon != null) {
            icon.setImageDrawable(e.icon);
        } else {
            icon.setImageDrawable(round(0xFFDCEEE4, dp(10)));
        }
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(dp(44), dp(44));
        iconLp.rightMargin = dp(14);
        top.addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(e.displayName, 16, TEXT, false));
        TextView pkg = text(e.installed
                        ? "已安装 " + e.installedVersion
                        : "未安装",
                12, e.installed ? SUB : PINK, false);
        pkg.setPadding(0, dp(2), 0, 0);
        texts.addView(pkg);
        top.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(e.installed && Config.isEnabled(this, e.packageName));
        sw.setEnabled(e.installed);
        tintSwitch(sw);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                Config.setEnabled(MainActivity.this, e.packageName, on);
                Toast.makeText(MainActivity.this,
                        e.displayName + (on ? " 已启用" : " 已停用") + "，重启该应用生效",
                        Toast.LENGTH_SHORT).show();
            }
        });
        top.addView(sw);
        card.addView(top);

        if (open) {
            View line = new View(this);
            line.setBackgroundColor(DIVIDER);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            lineLp.topMargin = dp(12);
            card.addView(line, lineLp);

            TextView detail = text(e.packageName + "\n" + e.detail, 13, SUB, false);
            detail.setLineSpacing(dp(4), 1f);
            detail.setPadding(0, dp(10), 0, dp(2));
            card.addView(detail);
        }

        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                expanded = open ? -1 : index;
                fillList();
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private void tintSwitch(Switch sw) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states,
                new int[]{ACCENT, 0xFFB9CFC4}));
        sw.setTrackTintList(new ColorStateList(states,
                new int[]{0xFF99E5D6, 0xFFDCEEE4}));
    }

    // ------------------------------------------------------------- 工具

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private String versionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName;
        } catch (Throwable t) {
            return "4.28";
        }
    }

    private void openLsposed() {
        String[] pkgs = {"org.lsposed.manager", "com.sukisu.ultra",
                "io.github.vvb2060.magisk"};
        for (String p : pkgs) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(p);
                if (i != null) {
                    startActivity(i);
                    return;
                }
            } catch (Throwable ignore) {
            }
        }
        Toast.makeText(this, "未找到 LSPosed 管理器", Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
