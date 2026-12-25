package com.luoyu.adclear;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.content.pm.PackageInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * AdPass —— 主界面（落雨和念念共创，原落雨去广告）
 * 4.74 对照 ViPass 首页收紧布局比例（标题/状态卡/统计卡/列表行/导航更紧凑，
 * 导航图标实心、统计图标彩色），规则不动。
 * 4.73 应用详情页（ViPass 风格）+ 页面风格三档（MIUIX/Material 3 Expressive/COUI）+ 小红书去水印。
 * 4.72 主题设置：莫奈动态取色（Android 12+ 系统色，低版本回退预设）、
 * 浅色/深色/跟随系统、强调色预设、界面缩放，全界面走主题变量重绘，
 * 设置持久化 SharedPreferences（luoyu_theme）。
 * 4.71 按 ViPass 1.4.2 实测参数微调（Miuix 风格：底色/绿卡色/间距/导航高度）。
 * 4.70 修底部导航对齐（四等分、图标文字显式居中、顶部分隔线）。
 * 4.69 改版：ViPass 风格——大标题+副标题、绿色状态大卡（右侧对勾圆环装饰）、
 * 双统计小卡、分组白卡列表、底部导航四页（首页/应用/拓展/设置）。
 * 数据全真：适配数来自规则注册表、已启用/本机安装来自 Config 与 PackageManager；
 * 模块进程内检测不到 LSPosed 是否已激活，状态卡不伪造「已激活」。
 * 功能不变：打开自动检查更新横幅、逐应用开关、安装版本显示。
 */
public class MainActivity extends Activity {

    // ---- 主题（4.72）：全部色值运行时由 loadTheme() 计算 ----
    private static final String THEME_PREFS = "luoyu_theme";
    private static final String[] MODE_NAMES = {"跟随系统", "浅色", "深色"};
    private static final String[] ACCENT_NAMES =
            {"绿", "蓝", "紫", "橙", "粉", "青"};
    private static final int[] ACCENT_PRESETS = {
            0xFF2FA84F, 0xFF2F7DE1, 0xFF7B5CD6,
            0xFFE07B24, 0xFFE14B7A, 0xFF0E9594};
    private static final String[] SCALE_NAMES = {"小", "标准", "大", "特大"};
    // 4.73 页面风格三档（近似实现，不抄 ViPass 代码）
    private static final String[] STYLE_NAMES =
            {"MIUIX", "Material 3 Expressive", "COUI"};
    private static final float[] SCALE_VALUES = {0.9f, 1.0f, 1.1f, 1.2f};

    private int themeMode;      // 0 跟随系统 / 1 浅色 / 2 深色
    private boolean monet;      // 莫奈动态取色
    private int accentIdx;
    private int scaleIdx;
    private int styleIdx; // 0 MIUIX / 1 Material3 / 2 COUI
    private boolean dark;
    private float uiScale = 1f;

    private int cBg, cCard, cText, cSub, cFaint, cAccent, cAccentDark;
    private int cAccentBg, cAccentBg2, cPillBg, cDivider, cNavOff;
    private int cNavDivider, cOnAccent, cStatusSub, cRing, cAccentSoft;

    private static final int TAB_HOME = 0;
    private static final int TAB_APPS = 1;
    private static final int TAB_EXTRA = 2;
    private static final int TAB_SETTINGS = 3;

    private List<AppEntry> all;
    private FrameLayout pageBox;
    private LinearLayout navBox;
    private LinearLayout listBox;
    private LinearLayout bannerBox;
    private int tab = TAB_HOME;
    private int expanded = -1;
    private int detailIndex = -1;

    // 更新横幅状态（跨页保留，切回首页重绘）
    private String updVersion;
    private String updUrl;
    private long updSize;
    private boolean updReady;
    private boolean updFailed;
    private String bannerLabel;
    private boolean bannerClickable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        all = AppEntry.load(this);
        loadTheme();
        styleBars();
        setContentView(buildRoot());
        showTab(TAB_HOME);
        checkUpdate(false);
    }

    private void styleBars() {
        Window w = getWindow();
        w.setStatusBarColor(cBg);
        w.setNavigationBarColor(cCard);
        int flags = 0;
        if (!dark && Build.VERSION.SDK_INT >= 23) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (!dark && Build.VERSION.SDK_INT >= 26) {
            flags |= 0x10; // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR（旧 android.jar 无此常量）
        }
        w.getDecorView().setSystemUiVisibility(flags);
    }

    // ------------------------------------------------------------- 骨架

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg);
        root.setFitsSystemWindows(true);

        pageBox = new FrameLayout(this);
        root.addView(pageBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部导航：顶部分隔线 + 四等分格；root fitsSystemWindows
        // 已把系统导航栏安全区垫在外层，navBox 再留底部内边距。
        LinearLayout navWrap = new LinearLayout(this);
        navWrap.setOrientation(LinearLayout.VERTICAL);
        navWrap.setBackgroundColor(cCard);

        View divider = new View(this);
        divider.setBackgroundColor(cNavDivider);
        navWrap.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        navBox = new LinearLayout(this);
        navBox.setOrientation(LinearLayout.HORIZONTAL);
        navBox.setWeightSum(4f);
        navBox.setBackgroundColor(cCard);
        // 左右不留边距，四格才是真正的屏幕四等分
        navBox.setPadding(0, dp(6), 0, dp(8));
        if (styleIdx == 2) {
            // COUI：悬浮圆角导航条
            navWrap.setBackgroundColor(cBg);
            divider.setVisibility(View.GONE);
            navBox.setBackground(round(cCard, dp(28)));
            LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            navLp.setMargins(dp(14), dp(4), dp(14), dp(10));
            navWrap.addView(navBox, navLp);
            root.addView(navWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            return root;
        }
        navWrap.addView(navBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(navWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private void showTab(int t) {
        tab = t;
        pageBox.removeAllViews();
        listBox = null;
        bannerBox = null;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        scroll.setClipChildren(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setPadding(dp(16), dp(16), dp(16), dp(20));
        scroll.addView(page);
        pageBox.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        switch (t) {
            case TAB_APPS:
                buildAppsPage(page);
                break;
            case TAB_EXTRA:
                buildExtraPage(page);
                break;
            case TAB_SETTINGS:
                buildSettingsPage(page);
                break;
            default:
                buildHomePage(page);
                break;
        }
        buildNav();
    }

    private void buildNav() {
        navBox.removeAllViews();
        String[] labels = {"首页", "应用", "拓展", "设置"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean sel = tab == i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            item.setPadding(0, dp(2), 0, 0);
            item.setMinimumHeight(dp(52));
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(labels[i]);
            if (styleIdx == 1 && sel) {
                // Material 3：选中项胶囊指示器
                item.setBackground(round(cPillBg, dp(999)));
            }

            // 图标与文字都显式居中，不靠父容器 gravity 兜底
            // （4.69 真机上标签贴格子左侧、与图标错位）
            NavIcon icon = new NavIcon(this, i, sel ? cText : cNavOff,
                    styleIdx == 1 && sel ? cPillBg : cCard);
            LinearLayout.LayoutParams iconLp =
                    new LinearLayout.LayoutParams(dp(24), dp(24));
            iconLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(icon, iconLp);

            TextView label = text(labels[i], 11, sel ? cText : cNavOff, sel);
            label.setGravity(Gravity.CENTER);
            label.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            label.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            label.setPadding(0, dp(2), 0, 0);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(label, labelLp);

            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (tab != idx) showTab(idx);
                }
            });
            // 宽度 0 + weight 1 + weightSum 4：四格严格等宽
            navBox.addView(item, new LinearLayout.LayoutParams(0, dp(56), 1f));
        }
    }

    /** 大标题 + 副标题（左对齐） */
    private void addTitle(LinearLayout page, String title, String sub) {
        page.addView(text(title, 34, cText, true));
        TextView s = text(sub, 13, cSub, false);
        s.setPadding(dp(1), dp(2), 0, 0);
        page.addView(s);
    }

    private void addGroupTitle(LinearLayout page, String title) {
        int size = styleIdx == 1 ? 13 : 14;
        int color = styleIdx == 1 ? cAccentDark : cSub;
        TextView t = text(title, size, color, styleIdx == 1);
        t.setPadding(dp(4), dp(18), dp(4), dp(8));
        page.addView(t);
    }

    // ------------------------------------------------------------- 首页

    private void buildHomePage(LinearLayout page) {
        addTitle(page, "AdPass", "简洁、可靠的去广告模块");
        page.addView(buildStatusCard());
        page.addView(buildStatRow());

        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(bannerBox);
        if (bannerLabel != null) renderBanner();

        addGroupTitle(page, "模块信息");
        LinearLayout group = groupCard();
        group.addView(infoRow("接口版本", "102", false));
        group.addView(infoRow("推荐作用域", String.valueOf(all.size()), true));
        group.addView(infoRow("本机已安装", installedCount() + " 个适配应用", true));
        group.addView(infoRow("自动更新", "打开自动检查", true));
        page.addView(group);

        TextView tip = text("在 LSPosed 中启用并勾选作用域后，"
                + "强制停止目标应用再打开即可生效", 12, cSub, false);
        tip.setGravity(Gravity.CENTER);
        tip.setLineSpacing(dp(4), 1f);
        tip.setPadding(dp(12), dp(16), dp(12), 0);
        page.addView(tip);
    }

    /**
     * 绿色状态大卡：右侧大对勾圆环装饰。
     * 只写可验证事实——规则注册表、真实版本号、框架 API；
     * 检测不到 LSPosed 激活状态，不写「已激活」。
     */
    private View buildStatusCard() {
        FrameLayout card = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{cAccentBg, cAccentBg2});
        bg.setCornerRadius(cardR());
        card.setBackground(bg);
        card.setClipChildren(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        card.setLayoutParams(lp);

        CheckRing ring = new CheckRing(this, cRing);
        FrameLayout.LayoutParams ringLp = new FrameLayout.LayoutParams(
                dp(160), dp(160), Gravity.RIGHT | Gravity.BOTTOM);
        ringLp.rightMargin = -dp(80);
        ringLp.bottomMargin = -dp(72);
        card.addView(ring, ringLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(18), dp(14), dp(18), dp(14));
        texts.addView(text("规则就绪", 24, cText, true));
        TextView ver = text("版本：" + versionName()
                + " (" + versionCode() + ")", 14, cStatusSub, false);
        ver.setPadding(0, dp(4), 0, 0);
        texts.addView(ver);
        TextView frame = text("LSPosed · API 102", 14, cStatusSub, false);
        frame.setPadding(0, dp(1), 0, 0);
        texts.addView(frame);
        card.addView(texts, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    /** 双统计小卡：适配应用数 / 已启用数（真数据） */
    private View buildStatRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        row.setLayoutParams(lp);

        row.addView(statCard("适配应用", all.size()),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
        row.addView(statCard("已启用", enabledCount()),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private View statCard(String label, int value) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(cCard, cardR()));
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(1));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = text("≡", 14, cAccent, true);
        dot.setPadding(0, 0, dp(6), 0);
        head.addView(dot);
        head.addView(text(label, 13, cSub, false));
        card.addView(head);

        TextView num = text(String.valueOf(value), 28, cText, true);
        num.setPadding(0, dp(4), 0, 0);
        card.addView(num);
        return card;
    }

    // ------------------------------------------------------------- 应用页

    private void buildAppsPage(LinearLayout page) {
        addTitle(page, "应用", "已适配 " + all.size()
                + " 个 · 本机已安装 " + installedCount() + " 个");
        addGroupTitle(page, "支持的应用");
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(listBox);
        fillList();
    }

    private void fillList() {
        if (listBox == null) return;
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
        card.setBackground(round(cCard, cardR()));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(buildAppIcon(e));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(text(e.displayName, 16,
                e.installed ? cText : cSub, true));
        TextView ver = text(e.installed
                        ? "  " + e.installedVersion
                        : "  未安装",
                13, e.installed ? cAccentDark : cFaint, e.installed);
        nameRow.addView(ver);
        texts.addView(nameRow);

        TextView pkg = text(e.packageName, 12,
                e.installed ? cSub : cFaint, false);
        pkg.setPadding(0, dp(3), 0, 0);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(pkg);

        TextView summary = text(summaryOf(e), 13,
                e.installed ? cAccentDark : cFaint, false);
        summary.setPadding(0, dp(3), 0, 0);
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
            line.setBackgroundColor(cDivider);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            lineLp.topMargin = dp(10);
            card.addView(line, lineLp);

            TextView detail = text(e.detail, 13, cSub, false);
            detail.setLineSpacing(dp(4), 1f);
            detail.setPadding(0, dp(8), 0, dp(2));
            card.addView(detail);
        }

        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showDetail(index);
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);
        return card;
    }

    /** 已安装用应用真实图标；未安装用首字圆形徽标灰显 */
    private View buildAppIcon(AppEntry e) {
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(dp(46), dp(46));
        lp.rightMargin = dp(12);
        if (e.installed && e.icon != null) {
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(e.icon);
            icon.setLayoutParams(lp);
            return icon;
        }
        String first = e.displayName.length() > 0
                ? e.displayName.substring(0, 1) : "?";
        TextView badge = text(first, 18, cAccentDark, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(round(cPillBg, dp(14)));
        badge.setLayoutParams(lp);
        return badge;
    }

    /**
     * 右侧状态按钮：已安装可点切换启用/停用，
     * 未安装灰显不可点。
     */
    private View buildStateButton(final AppEntry e, final boolean enabled) {
        String label = !e.installed ? "未安装" : enabled ? "已启用" : "已停用";
        TextView b = text(label, 13,
                enabled ? cOnAccent : e.installed ? cAccentDark : cFaint, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(enabled ? cAccent : cPillBg, dp(999)));
        b.setPadding(dp(14), dp(7), dp(14), dp(7));
        b.setMinWidth(dp(68));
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

    // ------------------------------------------------------------- 应用详情

    @Override
    public void onBackPressed() {
        if (detailIndex >= 0) {
            detailIndex = -1;
            showTab(TAB_APPS);
        } else {
            super.onBackPressed();
        }
    }

    /** ViPass 截图风格详情：返回圆钮+标题、应用卡、启用开关卡、功能说明卡 */
    private void showDetail(final int index) {
        detailIndex = index;
        final AppEntry e = all.get(index);
        final boolean enabled = e.installed
                && Config.isEnabled(this, e.packageName);
        pageBox.removeAllViews();
        listBox = null;
        bannerBox = null;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(16), dp(16), dp(20));
        scroll.addView(page);
        pageBox.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("\u2190", 18, cText, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(cCard, dp(999)));
        back.setContentDescription("返回");
        LinearLayout.LayoutParams backLp =
                new LinearLayout.LayoutParams(dp(42), dp(42));
        backLp.rightMargin = dp(12);
        back.setLayoutParams(backLp);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                detailIndex = -1;
                showTab(TAB_APPS);
            }
        });
        head.addView(back);
        head.addView(text("应用详情", 24, cText, true));
        page.addView(head);

        // 应用卡
        LinearLayout appCard = new LinearLayout(this);
        appCard.setOrientation(LinearLayout.HORIZONTAL);
        appCard.setGravity(Gravity.CENTER_VERTICAL);
        appCard.setBackground(round(cCard, cardR()));
        appCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        if (Build.VERSION.SDK_INT >= 21) appCard.setElevation(dp(1));
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = dp(16);
        appCard.setLayoutParams(acLp);
        appCard.addView(buildAppIcon(e));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(e.displayName, 20,
                e.installed ? cText : cSub, true));
        TextView pkg = text(e.packageName, 13, cSub, false);
        pkg.setPadding(0, dp(3), 0, 0);
        texts.addView(pkg);
        TextView ver = text(e.installed ? e.installedVersion : "未安装",
                13, cSub, false);
        ver.setPadding(0, dp(2), 0, 0);
        texts.addView(ver);
        appCard.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(appCard);

        // 启用模块开关卡
        LinearLayout swCard = new LinearLayout(this);
        swCard.setOrientation(LinearLayout.HORIZONTAL);
        swCard.setGravity(Gravity.CENTER_VERTICAL);
        swCard.setBackground(round(cCard, cardR()));
        swCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        if (Build.VERSION.SDK_INT >= 21) swCard.setElevation(dp(1));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(10);
        swCard.setLayoutParams(swLp);
        NavIcon puzzle = new NavIcon(this, TAB_EXTRA, cAccentDark, cPillBg);
        puzzle.setBackground(round(cPillBg, dp(14)));
        puzzle.setPadding(dp(9), dp(9), dp(9), dp(9));
        LinearLayout.LayoutParams pzLp =
                new LinearLayout.LayoutParams(dp(44), dp(44));
        pzLp.rightMargin = dp(12);
        puzzle.setLayoutParams(pzLp);
        swCard.addView(puzzle);
        LinearLayout swTexts = new LinearLayout(this);
        swTexts.setOrientation(LinearLayout.VERTICAL);
        swTexts.addView(text("启用模块", 16, cText, false));
        TextView swSub = text("修改后请重新打开目标应用", 13, cSub, false);
        swSub.setPadding(0, dp(3), 0, 0);
        swTexts.addView(swSub);
        swCard.addView(swTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swCard.addView(buildSwitch(enabled, e.installed,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        if (!e.installed) return;
                        Config.setEnabled(MainActivity.this,
                                e.packageName, !enabled);
                        Toast.makeText(MainActivity.this,
                                e.displayName + (!enabled ? " 已启用" : " 已停用")
                                        + "，重启该应用生效",
                                Toast.LENGTH_SHORT).show();
                        showDetail(index);
                    }
                }));
        page.addView(swCard);

        // 功能说明
        addGroupTitle(page, "功能说明");
        LinearLayout descCard = new LinearLayout(this);
        descCard.setOrientation(LinearLayout.VERTICAL);
        descCard.setBackground(round(cCard, cardR()));
        descCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        if (Build.VERSION.SDK_INT >= 21) descCard.setElevation(dp(1));
        TextView desc = text(e.detail, 14, cText, false);
        desc.setLineSpacing(dp(5), 1f);
        descCard.addView(desc);
        page.addView(descCard);
        buildNav();
    }

    /** 开关：Material3 大胶囊带勾/叉，COUI 小一号，MIUIX 标准 */
    private View buildSwitch(boolean on, boolean clickable,
                             View.OnClickListener click) {
        int w = styleIdx == 1 ? 60 : styleIdx == 2 ? 50 : 54;
        int h = styleIdx == 1 ? 36 : styleIdx == 2 ? 28 : 32;
        FrameLayout track = new FrameLayout(this);
        track.setBackground(round(on ? cAccent
                : blend(cSub, cBg, 0.55f), dp(999)));
        track.setAlpha(clickable ? 1f : 0.45f);
        track.setContentDescription(on ? "已启用" : "已停用");
        TextView thumb = text(styleIdx == 1 ? (on ? "\u2713" : "\u2715") : "",
                15, on ? cAccentDark : cSub, true);
        thumb.setGravity(Gravity.CENTER);
        thumb.setBackground(round(0xFFFFFFFF, dp(999)));
        int ts = h - 6;
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                dp(ts), dp(ts),
                (on ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        tLp.leftMargin = dp(3);
        tLp.rightMargin = dp(3);
        track.addView(thumb, tLp);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(dp(w), dp(h));
        lp.leftMargin = dp(12);
        track.setLayoutParams(lp);
        if (clickable) track.setOnClickListener(click);
        return track;
    }

    // ------------------------------------------------------------- 拓展页

    private void buildExtraPage(LinearLayout page) {
        addTitle(page, "拓展", "更新与关于");

        addGroupTitle(page, "更新");
        LinearLayout upd = groupCard();
        upd.addView(actionRow("检查更新", "当前 v" + versionName(), false,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        showTab(TAB_HOME);
                        checkUpdate(true);
                    }
                }));
        upd.addView(infoRow("更新方式", "打开自动检查 · 镜像优先", true));
        page.addView(upd);

        addGroupTitle(page, "关于");
        LinearLayout about = groupCard();
        about.addView(infoRow("AdPass", "v" + versionName()
                + " (" + versionCode() + ")", false));
        about.addView(infoRow("共创", "落雨和念念", true));
        about.addView(infoRow("原则", "只去广告 · 保启动优先", true));
        about.addView(infoRow("包名", getPackageName(), true));
        page.addView(about);
    }

    // ------------------------------------------------------------- 设置页

    private void buildSettingsPage(LinearLayout page) {
        addTitle(page, "设置", "模块与框架");

        addGroupTitle(page, "主题");
        LinearLayout theme = groupCard();
        theme.addView(actionRow("页面风格", STYLE_NAMES[styleIdx], false,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        styleIdx = (styleIdx + 1) % STYLE_NAMES.length;
                        saveTheme();
                        applyTheme();
                    }
                }));
        theme.addView(actionRow("主题模式", MODE_NAMES[themeMode], true,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        themeMode = (themeMode + 1) % MODE_NAMES.length;
                        saveTheme();
                        applyTheme();
                    }
                }));
        theme.addView(actionRow("莫奈取色",
                monet ? (Build.VERSION.SDK_INT >= 31 ? "开 · 跟随壁纸" : "开 · 系统不支持")
                        : "关", true,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        monet = !monet;
                        saveTheme();
                        applyTheme();
                        if (monet && Build.VERSION.SDK_INT < 31) {
                            Toast.makeText(MainActivity.this,
                                    "Android 12 以下无动态色，已回退预设色",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
        theme.addView(buildAccentRow());
        theme.addView(actionRow("界面缩放", SCALE_NAMES[scaleIdx], true,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        scaleIdx = (scaleIdx + 1) % SCALE_NAMES.length;
                        saveTheme();
                        applyTheme();
                    }
                }));
        page.addView(theme);

        addGroupTitle(page, "框架");
        LinearLayout frame = groupCard();
        frame.addView(actionRow("打开 LSPosed", "勾选作用域", false,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        openLsposed();
                    }
                }));
        frame.addView(infoRow("接口版本", "102", true));
        frame.addView(infoRow("推荐作用域", all.size() + " 个应用", true));
        page.addView(frame);

        addGroupTitle(page, "通用");
        LinearLayout general = groupCard();
        general.addView(infoRow("自动更新", "打开自动检查", false));
        general.addView(actionRow("检查更新", "当前 v" + versionName(), true,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        showTab(TAB_HOME);
                        checkUpdate(true);
                    }
                }));
        page.addView(general);

        TextView tip = text("逐应用启用/停用在「应用」页操作，"
                + "重启目标应用后生效", 12, cSub, false);
        tip.setGravity(Gravity.CENTER);
        tip.setLineSpacing(dp(4), 1f);
        tip.setPadding(dp(12), dp(16), dp(12), 0);
        page.addView(tip);
    }

    // ------------------------------------------------------------- 分组列表

    private LinearLayout groupCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(cCard, cardR()));
        card.setPadding(dp(16), dp(2), dp(16), dp(2));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(1));
        return card;
    }

    /** 图标圆点 + 标签 + 右值；divider=true 时上方加分隔线 */
    private View infoRow(String label, String value, boolean divider) {
        return row(label, value, divider, null);
    }

    private View actionRow(String label, String value, boolean divider,
                           View.OnClickListener click) {
        return row(label, value, divider, click);
    }

    private View row(String label, String value, boolean divider,
                     View.OnClickListener click) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (divider) {
            View line = new View(this);
            line.setBackgroundColor(cDivider);
            wrap.addView(line, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        }

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(13), 0, dp(13));

        RowIcon icon = new RowIcon(this, label, blend(cText, cSub, 0.35f));
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(dp(22), dp(22));
        iconLp.rightMargin = dp(12);
        r.addView(icon, iconLp);

        r.addView(text(label, 15, cText, false),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = text(value, 14, cSub, false);
        v.setGravity(Gravity.RIGHT);
        r.addView(v);
        if (click != null) {
            TextView arrow = text("›", 16, cFaint, false);
            arrow.setPadding(dp(8), 0, 0, 0);
            r.addView(arrow);
            r.setOnClickListener(click);
        }
        wrap.addView(r);
        return wrap;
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
                    bannerLabel = null;
                    if (bannerBox != null) bannerBox.removeAllViews();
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
        bannerLabel = label;
        bannerClickable = clickable;
        if (bannerBox != null) renderBanner();
    }

    private void renderBanner() {
        bannerBox.removeAllViews();
        TextView banner = text(bannerLabel, 14, cOnAccent, true);
        banner.setGravity(Gravity.CENTER);
        banner.setBackground(round(bannerClickable ? cAccent : cAccentSoft, dp(16)));
        banner.setPadding(dp(14), dp(11), dp(14), dp(11));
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
        lp.topMargin = dp(10);
        bannerBox.addView(banner, lp);
    }


    // ------------------------------------------------------------- 主题

    private SharedPreferences themePrefs() {
        return getSharedPreferences(THEME_PREFS, MODE_PRIVATE);
    }

    private void saveTheme() {
        themePrefs().edit()
                .putInt("mode", themeMode)
                .putBoolean("monet", monet)
                .putInt("accent", accentIdx)
                .putInt("scale", scaleIdx)
                .putInt("style", styleIdx)
                .apply();
    }

    /** 主题变更后整页重绘（保留当前页与更新横幅状态） */
    private void applyTheme() {
        loadTheme();
        styleBars();
        setContentView(buildRoot());
        showTab(tab);
    }

    private void loadTheme() {
        SharedPreferences sp = themePrefs();
        themeMode = clamp(sp.getInt("mode", 0), MODE_NAMES.length);
        monet = sp.getBoolean("monet", false);
        accentIdx = clamp(sp.getInt("accent", 0), ACCENT_PRESETS.length);
        scaleIdx = clamp(sp.getInt("scale", 1), SCALE_VALUES.length);
        styleIdx = clamp(sp.getInt("style", 0), STYLE_NAMES.length);
        uiScale = SCALE_VALUES[scaleIdx];

        boolean sysDark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        dark = themeMode == 2 || (themeMode == 0 && sysDark);

        int accent = ACCENT_PRESETS[accentIdx];
        if (monet && Build.VERSION.SDK_INT >= 31) {
            // 莫奈动态色：系统按壁纸生成的色板（反射取 id，低版本编译也安全）
            accent = sysColor(dark ? "system_accent1_200" : "system_accent1_600",
                    accent);
        }
        if (dark) {
            cBg = monet ? sysColor("system_neutral1_900", 0xFF101214) : 0xFF101214;
            cCard = monet ? sysColor("system_neutral1_800", 0xFF1C1F23) : 0xFF1C1F23;
            cText = 0xFFF2F4F5;
            cSub = 0xFFA7ADB5;
            cFaint = 0xFF6E757D;
            cDivider = 0xFF2A2E33;
            cNavDivider = 0xFF262A2F;
            cNavOff = 0xFF9AA1A9;
            cAccent = monet ? accent : blend(accent, 0xFFFFFFFF, 0.28f);
            cAccentDark = blend(cAccent, 0xFFFFFFFF, 0.22f);
            cAccentBg = blend(cAccent, cBg, 0.72f);
            cAccentBg2 = blend(cAccent, cBg, 0.62f);
            cPillBg = blend(cAccent, cCard, 0.78f);
            cStatusSub = blend(cAccent, 0xFFFFFFFF, 0.55f);
        } else {
            cBg = monet ? sysColor("system_neutral1_50", 0xFFF7F7F7) : 0xFFF7F7F7;
            cCard = monet ? sysColor("system_neutral1_10", 0xFFFFFFFF) : 0xFFFFFFFF;
            cText = 0xFF000000;
            cSub = 0xFF999999;
            cFaint = 0xFFB9BEC6;
            cDivider = 0xFFEFF0F2;
            cNavDivider = 0xFFE3E6EA;
            cNavOff = 0xFF8C8C8C;
            cAccent = accent;
            cAccentDark = blend(accent, 0xFF000000, 0.22f);
            cAccentBg = blend(accent, 0xFFFFFFFF, 0.82f);
            cAccentBg2 = blend(accent, 0xFFFFFFFF, 0.74f);
            cPillBg = blend(accent, 0xFFFFFFFF, 0.88f);
            cStatusSub = blend(accent, 0xFF000000, 0.55f);
        }
        cAccentSoft = blend(cAccent, cBg, 0.35f);
        cRing = (cAccent & 0x00FFFFFF) | 0x55000000;
        cOnAccent = luminance(cAccent) > 0.55f ? 0xFF1A1D20 : 0xFFFFFFFF;
        if (styleIdx == 1 && !dark) {
            // Material 3 Expressive：莫奈紫调浅底（未开莫奈时默认紫强调）
            if (!monet && accentIdx == 0) {
                cAccent = 0xFF6750A4;
                cAccentDark = 0xFF4F378B;
                cOnAccent = 0xFFFFFFFF;
                cPillBg = blend(cAccent, 0xFFFFFFFF, 0.86f);
                cAccentBg = blend(cAccent, 0xFFFFFFFF, 0.84f);
                cAccentBg2 = blend(cAccent, 0xFFFFFFFF, 0.76f);
                cRing = (cAccent & 0x00FFFFFF) | 0x55000000;
            }
            cBg = blend(cAccent, 0xFFFFFFFF, 0.94f);
            cDivider = blend(cAccent, 0xFFFFFFFF, 0.88f);
        } else if (styleIdx == 2 && !dark) {
            // COUI：ColorOS 浅灰底、卡片更收敛
            cBg = 0xFFF2F2F4;
            cDivider = 0xFFE8E8EB;
        }
    }

    private int clamp(int v, int n) {
        return v < 0 || v >= n ? 0 : v;
    }

    /** Android 12+ 系统动态色；取不到回退 fallback */
    private int sysColor(String name, int fallback) {
        try {
            int id = getResources().getIdentifier(name, "color", "android");
            if (id != 0) return getResources().getColor(id);
        } catch (Throwable ignore) {
        }
        return fallback;
    }

    /** a 向 b 混合 t（0..1），结果不透明 */
    private static int blend(int a, int b, float t) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    private static float luminance(int c) {
        return (0.299f * Color.red(c) + 0.587f * Color.green(c)
                + 0.114f * Color.blue(c)) / 255f;
    }

    /** 强调色预设色点行；莫奈开时点色点即关莫奈改用预设 */
    private View buildAccentRow() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        View line = new View(this);
        line.setBackgroundColor(cDivider);
        wrap.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(11), 0, dp(11));
        RowIcon icon = new RowIcon(this, "主题", blend(cText, cSub, 0.35f));
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(dp(22), dp(22));
        iconLp.rightMargin = dp(12);
        r.addView(icon, iconLp);
        r.addView(text("强调色", 15, cText, false),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        for (int i = 0; i < ACCENT_PRESETS.length; i++) {
            final int idx = i;
            View dot = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(dark ? blend(ACCENT_PRESETS[i], 0xFFFFFFFF, 0.28f)
                    : ACCENT_PRESETS[i]);
            if (!monet && idx == accentIdx) {
                d.setStroke(Math.max(2, dp(2)), cText);
            }
            dot.setBackground(d);
            dot.setContentDescription("强调色" + ACCENT_NAMES[i]);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(dp(26), dp(26));
            lp.leftMargin = dp(8);
            dot.setLayoutParams(lp);
            dot.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    accentIdx = idx;
                    monet = false;
                    saveTheme();
                    applyTheme();
                }
            });
            r.addView(dot);
        }
        wrap.addView(r);
        return wrap;
    }

    // ------------------------------------------------------------- 计数

    private int installedCount() {
        int n = 0;
        for (AppEntry e : all) {
            if (e.installed) n++;
        }
        return n;
    }

    private int enabledCount() {
        int n = 0;
        for (AppEntry e : all) {
            if (e.installed && Config.isEnabled(this, e.packageName)) n++;
        }
        return n;
    }

    // ------------------------------------------------------------- 工具

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size * uiScale);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** 页面风格决定卡片圆角：MIUIX 20 / Material3 24 / COUI 14 */
    private int cardR() {
        return dp(styleIdx == 1 ? 24 : styleIdx == 2 ? 14 : 20);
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
            return "4.74";
        }
    }

    private int versionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionCode;
        } catch (Throwable t) {
            return 86;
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
        return (int) (v * uiScale * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------- 装饰与图标

    /** 状态大卡右侧大对勾圆环（半透明深绿描边，溢出卡片右缘） */
    private static class CheckRing extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CheckRing(Context ctx, int color) {
            super(ctx);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            paint.setStrokeWidth(r * 0.14f);
            c.drawCircle(cx, cy, r * 0.88f, paint);
            Path check = new Path();
            check.moveTo(cx - r * 0.42f, cy + r * 0.02f);
            check.lineTo(cx - r * 0.12f, cy + r * 0.34f);
            check.lineTo(cx + r * 0.46f, cy - r * 0.36f);
            c.drawPath(check, paint);
        }
    }

    /** 底部导航实心图标：首页房子 / 应用四宫格 / 拓展拼图块 / 设置齿轮 */
    private static class NavIcon extends View {
        private final int kind;
        private final int color;
        private final int hole;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        NavIcon(Context ctx, int kind, int color, int hole) {
            super(ctx);
            this.kind = kind;
            this.color = color;
            this.hole = hole;
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float u = Math.min(w, h) / 24f;
            Path p = new Path();
            switch (kind) {
                case TAB_APPS: // 四宫格实心圆角块
                    paint.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(4 * u, 4 * u, 10.5f * u, 10.5f * u,
                            2 * u, 2 * u, paint);
                    c.drawRoundRect(13.5f * u, 4 * u, 20 * u, 10.5f * u,
                            2 * u, 2 * u, paint);
                    c.drawRoundRect(4 * u, 13.5f * u, 10.5f * u, 20 * u,
                            2 * u, 2 * u, paint);
                    c.drawRoundRect(13.5f * u, 13.5f * u, 20 * u, 20 * u,
                            2 * u, 2 * u, paint);
                    return;
                case TAB_EXTRA: // 拼图块实心（方块+凸起圆钮）
                    p.moveTo(5 * u, 20 * u);
                    p.lineTo(5 * u, 9 * u);
                    p.lineTo(9 * u, 9 * u);
                    p.arcTo(9 * u, 4.5f * u, 15 * u, 10.5f * u, 180, 180, false);
                    p.lineTo(19 * u, 9 * u);
                    p.lineTo(19 * u, 20 * u);
                    p.close();
                    break;
                case TAB_SETTINGS: // 齿轮实心：粗齿+实心盘+中心孔
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3.4f * u);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI / 4 * i;
                        float x1 = 12 * u + (float) Math.cos(a) * 5.2f * u;
                        float y1 = 12 * u + (float) Math.sin(a) * 5.2f * u;
                        float x2 = 12 * u + (float) Math.cos(a) * 8.4f * u;
                        float y2 = 12 * u + (float) Math.sin(a) * 8.4f * u;
                        c.drawLine(x1, y1, x2, y2, paint);
                    }
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(12 * u, 12 * u, 6 * u, paint);
                    paint.setColor(hole);
                    c.drawCircle(12 * u, 12 * u, 2.6f * u, paint);
                    paint.setColor(color);
                    return;
                default: // 首页房子实心，门洞用底色挖出
                    p.moveTo(12 * u, 3.5f * u);
                    p.lineTo(20.5f * u, 11 * u);
                    p.lineTo(18.5f * u, 11 * u);
                    p.lineTo(18.5f * u, 20 * u);
                    p.lineTo(5.5f * u, 20 * u);
                    p.lineTo(5.5f * u, 11 * u);
                    p.lineTo(3.5f * u, 11 * u);
                    p.close();
                    c.drawPath(p, paint);
                    paint.setColor(hole);
                    c.drawRoundRect(10 * u, 14 * u, 14 * u, 20 * u,
                            1.6f * u, 1.6f * u, paint);
                    paint.setColor(color);
                    return;
            }
            c.drawPath(p, paint);
        }
    }

    /** 分组列表行图标：按标签画简单线条图形 */
    private static class RowIcon extends View {
        private final String label;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RowIcon(Context ctx, String label, int color) {
            super(ctx);
            this.label = label;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float u = Math.min(w, h) / 24f;
            paint.setStrokeWidth(1.5f * u);
            Path p = new Path();
            if (label.contains("更新")) { // 循环箭头
                p.arcTo(5 * u, 5 * u, 19 * u, 19 * u, -60, 300, false);
                p.moveTo(19.5f * u, 4 * u);
                p.lineTo(19 * u, 9 * u);
                p.lineTo(14 * u, 8.5f * u);
            } else if (label.contains("作用域") || label.contains("已安装")) {
                // 列表
                for (int i = 0; i < 3; i++) {
                    float y = (7 + i * 5) * u;
                    c.drawLine(9 * u, y, 20 * u, y, paint);
                    c.drawCircle(5 * u, y, 0.9f * u, paint);
                }
                return;
            } else if (label.contains("LSPosed") || label.contains("接口")) {
                // 框架方块
                p.moveTo(5 * u, 5 * u);
                p.lineTo(19 * u, 5 * u);
                p.lineTo(19 * u, 19 * u);
                p.lineTo(5 * u, 19 * u);
                p.close();
                p.moveTo(5 * u, 10 * u);
                p.lineTo(19 * u, 10 * u);
            } else if (label.contains("共创") || label.contains("原则")) {
                // 对勾圆
                c.drawCircle(12 * u, 12 * u, 8 * u, paint);
                p.moveTo(8.5f * u, 12.5f * u);
                p.lineTo(11 * u, 15 * u);
                p.lineTo(15.5f * u, 9.5f * u);
            } else { // 信息圆
                c.drawCircle(12 * u, 12 * u, 8 * u, paint);
                p.moveTo(12 * u, 11 * u);
                p.lineTo(12 * u, 16 * u);
                c.drawPoint(12 * u, 8 * u, paint);
            }
            c.drawPath(p, paint);
        }
    }
}
