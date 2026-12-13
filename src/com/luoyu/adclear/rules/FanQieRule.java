package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 番茄免费小说 com.dragon.read 7.4.7.32（74732）—— 去阅读页底部横幅
 *
 * 4.38 APK 实测（同版本样本，证据见 intake ANALYSIS.md）：
 * 26 个 dex 明文、无第三方壳；字节自有广告（com.bytedance.android.ad /
 * reader_ad / tomato.reader_banner + com.dragon.read.ad.banner），
 * 无穿山甲公开入口（TTAdNative/loadBannerExpressAd 均为 0）。
 * 阅读页底部横幅链路（类名未混淆）：
 * ReaderBannerRequestManager.requestBannerIfNeed 请求 ->
 * ReaderBannerDisplayStrategy.checkCanShowBanner 展示决策 ->
 * BaseBannerView.setAdModel 渲染。
 *
 * 只拦底部横幅：不用 SdkAdBlocker 全量拦截（它会连金币激励视频
 * 一起拦，用户明确要求不动金币任务逻辑）；不拦任何 SDK 初始化
 * （携程闪退教训），不碰阅读/书架/金币业务。
 */
public class FanQieRule implements AppRule {

    public static final String PKG = "com.dragon.read";

    /** 请求入口：void，拦掉即不发横幅请求 */
    private static final String[][] BLOCK_TARGETS = {
            {"com.dragon.read.ad.banner.manager.ReaderBannerRequestManager",
                    "requestBannerIfNeed"},
            {"com.dragon.read.ad.banner.manager.ReaderNaturalFlowBannerRequestManager",
                    "requestReaderNaturalFlowBannerIfNeed"},
            // 展示兜底：横幅 View 不再接收广告模型
            {"com.dragon.read.ad.banner.ui.BaseBannerView", "setAdModel"},
            {"com.bytedance.reader_ad.banner_ad.ui.BaseBannerView", "setAdModel"},
    };

    /** 决策/配置闸门：强制 false，走原生「不可展示/不可请求」分支 */
    private static final String[][] FALSE_TARGETS = {
            {"com.dragon.read.ad.banner.manager.ReaderBannerDisplayStrategy",
                    "checkCanShowBanner"},
            {"com.dragon.read.ad.banner.manager.BannerAdConfigUtil",
                    "canRequestBanner"},
            {"com.dragon.read.ad.banner.manager.BannerAdConfigUtil",
                    "enableBanner"},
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
        return "番茄免费小说";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        install(ctx);
        registerRetry(ctx);
        ctx.log("番茄免费小说：阅读页底部横幅拦截已装（请求/展示决策/渲染三层，不碰金币激励）");
    }

    private static void install(RuleContext ctx) {
        for (String[] t : BLOCK_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.block(t[0], t[1])) {
                INSTALLED.add(key);
                ctx.log("番茄横幅拦截已安装 " + t[0] + "." + t[1]);
            }
        }
        for (String[] t : FALSE_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.forceReturn(t[0], t[1], Boolean.FALSE)) {
                INSTALLED.add(key);
                ctx.log("番茄横幅拦截已安装 " + t[0] + "." + t[1] + " -> false");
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
            ctx.log("番茄免费小说：重试挂载失败 " + t);
        }
    }
}
