package com.luoyu.adclear;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 落雨去广告 —— 主界面
 * 版式参照 ViPass：状态卡 + 统计卡 + 框架信息 + 设备信息 + 底部导航
 */
public class MainActivity extends Activity {

    private static final int BG = 0xFF0B0B0D;
    private static final int CARD = 0xFF1B1B1F;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int SUB = 0xFF8E8E93;
    private static final int ACCENT = 0xFF34C759;
    private static final int BLUE = 0xFF7FC4FF;

    private final List<AppEntry> all = new ArrayList<>();
    private LinearLayout content;
    private LinearLayout navBar;
    private int tab = 0;          // 0 首页 1 应用 2 设置
    private int expanded = -1;
    private int installedCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        all.addAll(AppEntry.load(this));
        installedCount = countInstalled();
        setContentView(buildRoot());
        switchTab(0);
    }

    // ------------------------------------------------------------- 骨架

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        scLp.weight = 1;
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(28), dp(18), dp(24));
        scroll.addView(content);
        root.addView(scroll, scLp);

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(0xFF141417);
        navBar.setPadding(0, dp(10), 0, dp(12));
        root.addView(navBar);

        return root;
    }

    private void switchTab(int index) {
        tab = index;
        expanded = -1;
        content.removeAllViews();
        navBar.removeAllViews();
        if (tab == 0) {
            buildHome();
        } else if (tab == 1) {
            buildApps("");
        } else {
            buildSettings();
        }
        buildNav();
    }

    private void buildNav() {
        String[] names = {"首页", "应用", "设置"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            TextView ic = new TextView(this);
            ic.setText(i == 0 ? "⌂" : i == 1 ? "▦" : "⚙");
            ic.setTextSize(19);
            ic.setGravity(Gravity.CENTER);
            ic.setTextColor(tab == i ? BLUE : 0xFF6E6E73);
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(11);
            tv.setGravity(Gravity.CENTER);
            tv.setTextColor(tab == i ? BLUE : 0xFF6E6E73);
            item.addView(ic);
            item.addView(tv);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    switchTab(idx);
                }
            });
            navBar.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    // ------------------------------------------------------------- 首页

    private void buildHome() {
        addTitle("落雨去广告", "简洁、可靠的模块管理");

        // 状态卡
        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setBackground(gradient(0xFF123D24, 0xFF0E2B1A, dp(20)));
        status.setPadding(dp(20), dp(18), dp(20), dp(18));

        FrameLayout wrap = new FrameLayout(this);
        TextView big = new TextView(this);
        big.setText("已启用");
        big.setTextColor(ACCENT);
        big.setTextSize(26);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        wrap.addView(big);

        TextView mark = new TextView(this);
        mark.setText("✓");
        mark.setTextSize(64);
        mark.setTextColor(0x3334C759);
        FrameLayout.LayoutParams mLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        wrap.addView(mark, mLp);
        status.addView(wrap);

        TextView ver = new TextView(this);
        ver.setText("版本：" + versionName() + "  ·  LSPosed");
        ver.setTextColor(0xFFA8D8B9);
        ver.setTextSize(13);
        ver.setPadding(0, dp(4), 0, 0);
        status.addView(ver);
        addCardView(status);

        // 两个统计卡
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statCard("适配应用", String.valueOf(all.size())),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        gap.leftMargin = dp(10);
        stats.addView(statCard("本机应用", String.valueOf(installedCount)), gap);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(10);
        stLp.bottomMargin = dp(6);
        content.addView(stats, stLp);

        // 框架信息
        addSection("框架信息");
        LinearLayout fw = infoCard();
        addRow(fw, "ⓘ", "接口版本", "82 · legacy");
        addRow(fw, "≡", "作用域", String.valueOf(all.size()));
        addRow(fw, "▣", "配置通道", "Provider");
        addRow(fw, "◈", "模块版本", versionName());
        fw.getChildAt(fw.getChildCount() - 1).setBackgroundColor(Color.TRANSPARENT);
        content.addView(fw);

        // 设备信息
        addSection("设备信息");
        LinearLayout dev = infoCard();
        addRow(dev, "◷", "安卓版本", Build.VERSION.RELEASE + " · API " + Build.VERSION.SDK_INT);
        addRow(dev, "▤", "系统", Build.MANUFACTURER + " " + Build.MODEL);
        content.addView(dev);
    }

    // ------------------------------------------------------------- 应用页

    private void buildApps(String keyword) {
        addTitle("应用", "选择要拦截广告的应用");

        EditText search = new EditText(this);
        search.setHint("搜索应用");
        search.setHintTextColor(0xFF5A5A60);
        search.setText(keyword);
        search.setTextColor(TEXT);
        search.setTextSize(15);
        search.setSingleLine();
        search.setBackground(round(CARD, dp(14)));
        search.setPadding(dp(18), dp(10), dp(18), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
                expanded = -1;
                renderApps(s.toString().trim());
            }

            public void afterTextChanged(Editable s) {
            }
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(12);
        content.addView(search, sLp);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list);
        fillApps(list, keyword);

        // 搜索框改动时只重绘列表
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
                fillApps(list, s.toString().trim());
            }

            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void renderApps(String kw) {
        content.removeAllViews();
        buildApps(kw);
    }

    private void fillApps(LinearLayout list, String keyword) {
        list.removeAllViews();
        String kw = keyword == null ? "" : keyword.toLowerCase();
        int shown = 0;
        for (int i = 0; i < all.size(); i++) {
            AppEntry e = all.get(i);
            if (!kw.isEmpty()
                    && !e.displayName.toLowerCase().contains(kw)
                    && !e.packageName.toLowerCase().contains(kw)) {
                continue;
            }
            list.addView(buildAppCard(i, e));
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText("没有匹配的应用");
            empty.setTextColor(0xFF6A6A70);
            empty.setTextSize(13);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(40), 0, 0);
            list.addView(empty);
        }
    }

    private View buildAppCard(final int index, final AppEntry e) {
        boolean open = index == expanded;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(open ? 0xFF232328 : CARD, dp(18)));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        if (e.icon != null) {
            icon.setImageDrawable(e.icon);
        } else {
            GradientDrawable ph = new GradientDrawable();
            ph.setColor(0xFF2A2A2E);
            ph.setCornerRadius(dp(10));
            icon.setImageDrawable(ph);
        }
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        iconLp.rightMargin = dp(14);
        top.addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(e.displayName);
        name.setTextColor(TEXT);
        name.setTextSize(16);
        TextView pkg = new TextView(this);
        pkg.setText(e.packageName + (e.installed ? "" : "（未安装）"));
        pkg.setTextColor(SUB);
        pkg.setTextSize(12);
        texts.addView(name);
        texts.addView(pkg);
        top.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(e.installed && Config.isEnabled(this, e.packageName));
        sw.setEnabled(e.installed);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Config.setEnabled(MainActivity.this, e.packageName, on);
                Toast.makeText(MainActivity.this,
                        e.displayName + (on ? " 已启用" : " 已停用") + "，重启该应用生效",
                        Toast.LENGTH_SHORT).show();
            }
        });
        top.addView(sw);

        top.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                expanded = (expanded == index) ? -1 : index;
                renderApps("");
            }
        });
        card.addView(top);

        if (open) {
            TextView detail = new TextView(this);
            detail.setText(e.detail);
            detail.setTextColor(0xFFB6B6BC);
            detail.setTextSize(13);
            detail.setLineSpacing(dp(4), 1f);
            detail.setPadding(0, dp(12), 0, dp(4));
            card.addView(detail);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    // ------------------------------------------------------------- 设置页

    private void buildSettings() {
        addTitle("设置", "模块信息与帮助");

        addSection("作用域");
        LinearLayout scope = infoCard();
        TextView tip = new TextView(this);
        tip.setText("模块声明了 xposedscope，安装时 LSPosed 会自动勾选支持的应用。"
                + "若某应用未勾选，点下方按钮去作用域页面确认。");
        tip.setTextColor(0xFF9BA7B0);
        tip.setTextSize(12);
        tip.setLineSpacing(dp(4), 1f);
        tip.setPadding(dp(16), dp(6), dp(16), dp(14));
        scope.addView(tip);
        addRow(scope, "↗", "打开 LSPosed", "点击跳转", new View.OnClickListener() {
            public void onClick(View v) {
                openLsposed();
            }
        });
        content.addView(scope);

        addSection("支持的模块");
        LinearLayout rules = infoCard();
        for (AppEntry e : all) {
            addRow(rules, "•", e.displayName, e.installed ? "已支持" : "未安装");
        }
        content.addView(rules);

        addSection("说明");
        LinearLayout about = infoCard();
        TextView a = new TextView(this);
        a.setText("多 App 合一的去广告模块。规则通过拦截广告 SDK 加载入口实现，"
                + "不修改应用本身，不影响登录与支付。\n\n"
                + "启用后请强制停止目标应用再打开，规则才会重新加载。");
        a.setTextColor(0xFFB0B0B6);
        a.setTextSize(13);
        a.setLineSpacing(dp(5), 1f);
        a.setPadding(dp(16), dp(14), dp(16), dp(16));
        about.addView(a);
        content.addView(about);
    }

    // ------------------------------------------------------------- 组件

    private void addTitle(String title, String sub) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(30);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(SUB);
        s.setTextSize(13);
        s.setPadding(0, dp(4), 0, dp(18));
        content.addView(s);
    }

    private void addSection(String name) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextColor(0xFF7A7A80);
        t.setTextSize(12);
        t.setPadding(dp(4), dp(16), 0, dp(8));
        content.addView(t);
    }

    private void addCardView(View v) {
        content.addView(v);
    }

    private View statCard(String label, String value) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, dp(18)));
        c.setPadding(dp(18), dp(14), dp(18), dp(14));

        TextView l = new TextView(this);
        l.setText("≡  " + label);
        l.setTextColor(SUB);
        l.setTextSize(12);
        c.addView(l);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(TEXT);
        v.setTextSize(28);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(6), 0, 0);
        c.addView(v);
        return c;
    }

    private LinearLayout infoCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, dp(18)));
        c.setPadding(dp(2), dp(4), dp(2), dp(4));
        return c;
    }

    private void addRow(LinearLayout parent, String icon, String key, String value) {
        addRow(parent, icon, key, value, null);
    }

    private void addRow(LinearLayout parent, String icon, String key,
                        String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView i = new TextView(this);
        i.setText(icon);
        i.setTextColor(0xFF8E8E93);
        i.setTextSize(15);
        i.setWidth(dp(28));
        row.addView(i);

        TextView k = new TextView(this);
        k.setText(key);
        k.setTextColor(TEXT);
        k.setTextSize(15);
        row.addView(k, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(SUB);
        v.setTextSize(14);
        row.addView(v);

        if (click != null) {
            row.setOnClickListener(click);
        }
        parent.addView(row);
    }

    // ------------------------------------------------------------- 数据

    private String versionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName;
        } catch (Throwable t) {
            return "3.1";
        }
    }

    private int countInstalled() {
        try {
            return getPackageManager().getInstalledPackages(0).size();
        } catch (Throwable t) {
            return 0;
        }
    }

    private void openLsposed() {
        String[] pkgs = {"org.lsposed.manager", "com.sukisu.ultra", "io.github.vvb2060.magisk"};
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

    // ------------------------------------------------------------- 工具

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private GradientDrawable gradient(int from, int to, int radius) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        d.setCornerRadius(radius);
        return d;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
