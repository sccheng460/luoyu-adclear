package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * AppShare info.muge.appshare 5.1.5 —— 去开屏 + 详情页广告卡
 *
 * 4.39 APK 实测（同版本样本 dex，证据见 intake ANALYSIS.md）：
 * 无加固壳，业务类明文；广告聚合为 TradPlus，应用代码实测调用
 * TPSplash.loadAd/showAd（开屏）、TPNative.loadAd/showAd（详情页
 * 原生广告卡）、TPBanner.loadAd；下游 AnyThink/穿山甲/优量汇/快手
 * 均经 TradPlus 调度，拦聚合层入口即可。
 *
 * 只拦开屏/原生/横幅/插屏：不拦 TPReward 激励（积分下载相关），
 * 不拦 SDK 初始化（携程闪退教训）。失败回调 onAdLoadFailed 由
 * RuleContext 触发监听器字段（mAdListener），走原生无广告分支。
 */
public class AppShareRule implements AppRule {

    public static final String PKG = "info.muge.appshare";

    private static final String[][] BLOCK_TARGETS = {
            {"com.tradplus.ads.open.splash.TPSplash", "loadAd"},
            {"com.tradplus.ads.open.splash.TPSplash", "showAd"},
            {"com.tradplus.ads.open.nativead.TPNative", "loadAd"},
            {"com.tradplus.ads.open.nativead.TPNative", "showAd"},
            {"com.tradplus.ads.open.nativead.TPNativeSplash", "loadAd"},
            {"com.tradplus.ads.open.nativead.TPNativeBanner", "loadAd"},
            {"com.tradplus.ads.open.banner.TPBanner", "loadAd"},
            {"com.tradplus.ads.open.banner.TPBanner", "showAd"},
            {"com.tradplus.ads.open.interstitial.TPInterstitial", "loadAd"},
            {"com.tradplus.ads.open.interstitial.TPInterstitial", "showAd"},
    };

    private static final Set<String> INSTALLED =
            Collections.synchronizedSet(new HashSet<String>());
    private static volatile boolean retryHooked;
    private static final java.util.concurrent.atomic.AtomicInteger retryCount =
            new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "AppShare";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        install(ctx);
        registerRetry(ctx);
        ctx.log("AppShare：TradPlus 开屏/原生/横幅/插屏拦截已装（不碰激励与初始化）");
    }

    private static void install(RuleContext ctx) {
        for (String[] t : BLOCK_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.block(t[0], t[1])) {
                INSTALLED.add(key);
                ctx.log("AppShare 广告拦截已安装 " + t[0] + "." + t[1]);
            }
        }
    }

    /** 类后到时序：attach 与 Activity.onCreate 前重试安装（有界） */
    private static void registerRetry(final RuleContext ctx) {
        if (retryHooked) return;
        retryHooked = true;
        try {
            ctx.after("android.app.Application", "attach",
                    new RuleContext.AfterBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            try {
                                Context appCtx = (Context) param.args[0];
                                install(ctx.withClassLoader(
                                        appCtx.getClassLoader()));
                            } catch (Throwable ignore) {
                            }
                        }
                    });
            ctx.hookAllBefore(android.app.Activity.class, "onCreate",
                    new RuleContext.BeforeBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            try {
                                if (retryCount.incrementAndGet() > 60) return;
                                Object self = param.thisObject;
                                ClassLoader loader = self != null
                                        ? self.getClass().getClassLoader()
                                        : ctx.classLoader;
                                if (loader != null) {
                                    install(ctx.withClassLoader(loader));
                                }
                            } catch (Throwable ignore) {
                            }
                        }
                    });
        } catch (Throwable t) {
            retryHooked = false;
            ctx.log("AppShare：重试挂载失败 " + t);
        }
    }
}
