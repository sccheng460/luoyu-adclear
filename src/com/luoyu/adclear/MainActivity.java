package com.luoyu.adclear;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * AdPass —— 主界面（落雨和念念共创，原落雨去广告）
 * 4.45 改版：居中头图 + 状态卡 + 支持的应用卡片列表。
 * 功能不变：打开自动检查更新横幅、逐应用开关、安装版本显示。
 */
public class MainActivity extends Activity {

    private static final int BG = 0xFFF3F7F4;        // 浅灰绿底
    private static final int CARD = 0xFFFFFFFF;
    private static final int TEXT = 0xFF17352B;
    private static final int SUB = 0xFF71857B;
    private static final int FAINT = 0xFFA7B8AF;     // 未安装灰显
    private static final int ACCENT = 0xFF0D9488;    // 青绿
    private static final int ACCENT_DARK = 0xFF0B7A6E;
    private static final int MINT = 0xFFE1F3EA;      // 状态卡 / 胶囊浅底
    private static final int DIVIDER = 0xFFE7F0EA;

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
        root.setPadding(dp(20), dp(36), dp(20), dp(28));
        scroll.addView(root);

        root.addView(buildHeader());
        root.addView(buildStatusCard());

        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(bannerBox);

        root.addView(buildSectionRow());

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);

        root.addView(buildFooter());
        return scroll;
    }

    /** 顶部居中：图标 + 应用名 + 副标题 + 版本胶囊 */
    private View buildHeader() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView icon = new ImageView(this);
        try {
            icon.setImageDrawable(getPackageManager()
                    .getApplicationIcon(getPackageName()));
        } catch (Throwable ignore) {
        }
        head.addView(icon, new LinearLayout.LayoutParams(dp(84), dp(84)));

        TextView name = text("AdPass", 32, TEXT, true);
        name.setPadding(0, dp(14), 0, 0);
        head.addView(name);

        TextView sub = text("落雨和念念共创 · 去广告模块", 14, SUB, false);
        sub.setPadding(0, dp(6), 0, 0);
        head.addView(sub);

        TextView pill = text("v" + versionName(), 13, ACCENT_DARK, true);
        pill.setBackground(round(MINT, dp(999)));
        pill.setPadding(dp(14), dp(5), dp(14), dp(5));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.topMargin = dp(12);
        head.addView(pill, pillLp);
        return head;
    }

    /**
     * 状态卡：只写可验证事实。模块进程内检测不到 LSPosed 是否已加载
     * （无远程服务绑定），不伪造「运行正常」；已接入数来自规则注册表，
     * 本机安装数来自 PackageManager，推荐作用域由 scope.list 静态声明。
     */
    private View buildStatusCard() {
        int installed = 0;
        for (AppEntry e : all) {
            if (e.installed) installed++;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(round(MINT, dp(20)));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(28);
        card.setLayoutParams(lp);

        TextView check = text("✓", 16, 0xFFFFFFFF, true);
        check.setGravity(Gravity.CENTER);
        check.setBackground(round(ACCENT, dp(999)));
        LinearLayout.LayoutParams checkLp =
                new LinearLayout.LayoutParams(dp(30), dp(30));
        checkLp.rightMargin = dp(14);
        card.addView(check, checkLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text("已接入 " + all.size() + " 个应用", 17, TEXT, true));
        TextView sub = text("本机已安装 " + installed
                + " 个 · 推荐作用域已配置，LSPosed 勾选后生效", 13, SUB, false);
        sub.setPadding(0, dp(4), 0, 0);
        sub.setLineSpacing(dp(3), 1f);
        texts.addView(sub);
        card.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return card;
    }

    private View buildSectionRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(26), dp(4), dp(12));

        row.addView(text("支持的应用", 18, TEXT, true),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tag = text("APPS", 12, FAINT, true);
        if (Build.VERSION.SDK_INT >= 21) tag.setLetterSpacing(0.25f);
        row.addView(tag);
        return row;
    }

    private View buildFooter() {
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setGravity(Gravity.CENTER_HORIZONTAL);
        foot.setPadding(0, dp(16), 0, 0);

        TextView tip = text("在 LSPosed 中启用并勾选作用域后，"
                + "强制停止目标应用再打开即可生效", 12, SUB, false);
        tip.setGravity(Gravity.CENTER);
        tip.setLineSpacing(dp(4), 1f);
        foot.addView(tip);

        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER);
        links.setPadding(0, dp(14), 0, 0);

        links.addView(footerButton("检查更新", new View.OnClickListener() {
            public void onClick(View v) {
                checkUpdate(true);
            }
        }));
        View gap = new View(this);
        links.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
        links.addView(footerButton("打开 LSPosed", new View.OnClickListener() {
            public void onClick(View v) {
                openLsposed();
            }
        }));
        foot.addView(links);
        return foot;
    }

    private View footerButton(String label, View.OnClickListener click) {
        TextView b = text(label, 14, ACCENT_DARK, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(MINT, dp(999)));
        b.setPadding(dp(20), dp(10), dp(20), dp(10));
        b.setOnClickListener(click);
        return b;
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
        lp.topMargin = dp(14);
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
        final boolean enabled = e.installed
                && Config.isEnabled(this, e.packageName);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, dp(20)));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(2));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(buildAppIcon(e));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(text(e.displayName, 17,
                e.installed ? TEXT : SUB, true));
        TextView ver = text(e.installed
                        ? "  " + e.installedVersion
                        : "  未安装",
                13, e.installed ? ACCENT : FAINT, e.installed);
        nameRow.addView(ver);
        texts.addView(nameRow);

        TextView pkg = text(e.packageName, 12,
                e.installed ? SUB : FAINT, false);
        pkg.setPadding(0, dp(3), 0, 0);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(pkg);

        TextView summary = text(summaryOf(e), 13,
                e.installed ? ACCENT_DARK : FAINT, false);
        summary.setPadding(0, dp(5), 0, 0);
        summary.setLineSpacing(dp(3), 1f);
        summary.setMaxLines(2);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(summary);

        top.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        top.addView(buildStateButton(e, enabled));
        card.addView(top);

        if (open) {
            View line = new View(this);
            line.setBackgroundColor(DIVIDER);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            lineLp.topMargin = dp(14);
            card.addView(line, lineLp);

            TextView detail = text(e.detail, 13, SUB, false);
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
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    /** 已安装用应用真实图标；未安装用首字圆形徽标灰显 */
    private View buildAppIcon(AppEntry e) {
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(dp(52), dp(52));
        lp.rightMargin = dp(14);
        if (e.installed && e.icon != null) {
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(e.icon);
            icon.setLayoutParams(lp);
            return icon;
        }
        String first = e.displayName.length() > 0
                ? e.displayName.substring(0, 1) : "?";
        TextView badge = text(first, 20, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        // 未安装压暗一档，与灰显文字呼应
        badge.setBackground(round(0xFFDCEEE4, dp(16)));
        badge.setTextColor(0xFF5F7A6D);
        badge.setLayoutParams(lp);
        return badge;
    }

    /**
     * 右侧状态按钮：已安装可点切换启用/停用（原 Switch 功能），
     * 未安装灰显不可点。
     */
    private View buildStateButton(final AppEntry e, final boolean enabled) {
        String label = !e.installed ? "未安装" : enabled ? "已启用" : "已停用";
        TextView b = text(label, 14,
                enabled ? 0xFFFFFFFF : e.installed ? ACCENT_DARK : FAINT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(enabled ? ACCENT : MINT, dp(999)));
        b.setPadding(dp(16), dp(9), dp(16), dp(9));
        b.setMinWidth(dp(76));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        b.setLayoutParams(lp);
        if (e.installed) {
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Config.setEnabled(MainActivity.this, e.packageName, !enabled);
                    Toast.makeText(MainActivity.this,
                            e.displayName + (!enabled ? " 已启用" : " 已停用")
                                    + "，重启该应用生效",
                            Toast.LENGTH_SHORT).show();
                    fillList();
                }
            });
        }
        return b;
    }

    /** 卡片说明行：取 detail 首行 */
    private String summaryOf(AppEntry e) {
        String d = e.detail == null ? "" : e.detail;
        int nl = d.indexOf('\n');
        return nl >= 0 ? d.substring(0, nl) : d;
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
            return "4.45";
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
