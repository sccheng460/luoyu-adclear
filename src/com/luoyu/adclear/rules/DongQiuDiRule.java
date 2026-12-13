package com.luoyu.adclear.rules;

import android.app.Instrumentation;
import android.content.Intent;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;


/**
 * 【已停用 2026-12-13】用户不要懂球帝了：RuleRegistry 不再注册、
 * scope.list 已移除，本文件仅保留源码不引用不生效。
 *
 * 懂球帝 com.dongqiudi.news 8.7.5 —— 去广告
 *
 * 应用被爱加密加固（assets/ijiami.dat + s/h/e/l/l 壳），业务代码静态不可见，
 * 走 SDK 层拦截。manifest 证据：自研 tobid 聚合（打点 dab.dongqiudi.com）
 * + 穿山甲 / 优量汇 / Sigmob / 快手 / 百度 / 华为 / 美数 / 豆盟 / 八戒 /
 * UBiX / 章鱼 / 倍孜 / 易分发 / JD 等十几家下游 SDK。
 *
 * 4.20 升级：加载类名靠猜不可靠，新增「广告 Activity 模式拦截」——
 * 在 Instrumentation 层按类名模式掐掉一切广告页启动，不依赖任何 SDK 类名。
 */
public class DongQiuDiRule implements AppRule {

    public static final String PKG = "com.dongqiudi.news";

    /** 广告 Activity 类名特征（小写匹配） */
    private static final String[] AD_PATTERNS = {
            "adsdk", "openadsdk", "mobads", "advlib", "adloader",
            "adactivity", "adwebview", "adbrowser", "addetail", "admedia",
            "addialog", "adlanding", "adinterstitial", "adreward", "adsplash",
            "adnative", "adweb", "windad", "umlad", "jadweb", "splashad",
            "rewardvideoad", "nativead", "nativepage", "byazt", "ubix",
            "octopus", "beizi", "meishu", "leyou", "qumeng", "sigmob",
            "windmill", "jd.ad", "dyydroid", "gdt", "qq.e.ads",
            "kwad.sdk.api.proxy", "huawei.openalliance.ad",
            "interstitialad", "incentead", "ppnativ", "pplash",
    };

    /** 应用自身设置页：误伤白名单（这些不是广告页） */
    private static final String[] WHITELIST = {
            "customadsactivity",   // CustomAdsSettingActivity：广告设置页，保留
    };

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "懂球帝";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        // ---- 穿山甲 / 优量汇 / Sigmob：复用通用拦截器 ----
        SdkAdBlocker.apply(ctx);

        // ---- 快手联盟（统一入口 AdLoader.loadAd + SDK 初始化）----
        ctx.block("com.kwad.sdk.api.AdLoader", "loadAd");
        ctx.block("com.kwad.sdk.api.KsAdSDK", "init");

        // ---- 百度联盟 ----
        for (String cls : new String[]{
                "com.baidu.mobads.sdk.api.AdRewardVideo",
                "com.baidu.mobads.sdk.api.AdSplash",
                "com.baidu.mobads.sdk.api.AdNative",
                "com.baidu.mobads.sdk.api.AdInterstitial",
                "com.baidu.mobads.sdk.api.AdWebView"}) {
            ctx.block(cls, "loadAd");
        }

        // ---- 华为开放联盟 ----
        for (String m : new String[]{
                "loadBannerAd", "loadInterstitialAd", "loadRewardVideoAd",
                "loadSplashAd", "loadNativeAd", "loadDrawAd"}) {
            ctx.block("com.huawei.openalliance.ad.api.HwOpenAdSdk", m);
        }

        // ---- 万能兜底：Instrumentation 层掐掉一切广告 Activity 启动 ----
        hookAdActivityLaunch(ctx);

        ctx.log("懂球帝：SDK 层拦截（穿山甲/优量汇/Sigmob/快手/百度/华为）+ 广告 Activity 模式拦截已启用");
    }

    /** 在 Activity 启动源头按类名模式拦截广告页，不依赖 SDK 类名 */
    private static void hookAdActivityLaunch(RuleContext ctx) {
        // 应用进程内的 Instrumentation：execStartActivity 是所有 Activity 启动的必经之路
        ctx.hookBeforeExact(
                "android.app.Instrumentation",
                "execStartActivity",
                new Class<?>[]{
                        android.app.Activity.class,
                        android.os.IBinder.class,
                        android.content.Intent.class,
                        android.os.Bundle.class},
                new RuleContext.BeforeBody() {
                    @Override
                    public void run(RuleContext.Param param) {
                        Intent intent = (Intent) param.args[2];
                        if (intent == null) {
                            return;
                        }
                        android.content.ComponentName comp = intent.getComponent();
                        if (comp == null) {
                            return;
                        }
                        String cls = comp.getClassName().toLowerCase();
                        if (isAdActivity(cls)) {
                            ctx.log("懂球帝：拦截广告页启动 -> " + comp.getClassName());
                            param.setResult(null);
                        }
                    }
                });

        // 部分路径走 Activity.startActivity(Intent) 直接分发
        ctx.hookBeforeExact(
                "android.app.Activity",
                "startActivity",
                new Class<?>[]{android.content.Intent.class},
                new RuleContext.BeforeBody() {
                    @Override
                    public void run(RuleContext.Param param) {
                        Intent intent = (Intent) param.args[0];
                        if (intent == null) {
                            return;
                        }
                        android.content.ComponentName comp = intent.getComponent();
                        if (comp == null) {
                            return;
                        }
                        String cls = comp.getClassName().toLowerCase();
                        if (isAdActivity(cls)) {
                            ctx.log("懂球帝：拦截广告页启动 -> " + comp.getClassName());
                            param.setResult(null);
                        }
                    }
                });
    }

    private static boolean isAdActivity(String cls) {
        for (String w : WHITELIST) {
            if (cls.contains(w)) {
                return false;
            }
        }
        for (String p : AD_PATTERNS) {
            if (cls.contains(p)) {
                return true;
            }
        }
        return false;
    }
}
