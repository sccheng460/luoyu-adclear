package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 红果免费短剧 com.phoenix.read 7.4.9.32（74932）—— 去短剧信息流穿插广告
 *
 * 同版样本 APK 实测（应用宝，MD5 与页面标注一致，证据见 intake
 * ANALYSIS.md）：28 个 dex 明文、无第三方壳，字节自有广告
 * （com.bytedance.android.ad + com.dragon.read.ad，与番茄同代码基），
 * 无穿山甲公开入口（TTAdNative/loadDrawFeedAd 均为 0），
 * 故不用 SdkAdBlocker 全量拦截（会连激励/金币任务一起拦）。
 *
 * 短剧信息流广告链（类名未混淆）：ad/feeddraw/FeedDrawAdManager
 * 管理广告队列——offer$ad_impl_hongguoRelease(IFeedDrawAd) 物料入队，
 * getAd() 取一条 IFeedDrawAd 插入信息流（原生无物料时即返回 null，
 * 类内 isEmpty() 判空实锤）。保守窄拦截两点：offer 拦下不入队，
 * getAd 强制 null 走原生无广告分支，信息流只剩短剧。
 *
 * 不拦任何 SDK 初始化，不动播放器/任务栈，不碰激励/金币任务，
 * 不伪造免广权益（shortseries/privilege 免广权益查询不碰）。
 * 字节系反注入风险：只挂两个未混淆方法，逐层 try/catch，
 * 类后到时 attach/Activity.onCreate 前有界重试。
 */
public class HongGuoRule implements AppRule {

    public static final String PKG = "com.phoenix.read";

    private static final String MANAGER =
            "com.dragon.read.ad.feeddraw.FeedDrawAdManager";

    private static final Set<String> INSTALLED =
            Collections.synchronizedSet(new HashSet<String>());
    private static volatile boolean retryHooked;
    private static final AtomicInteger retryCount = new AtomicInteger();

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "红果免费短剧";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        install(ctx);
        registerRetry(ctx);
        ctx.log("红果免费短剧：信息流广告拦截已装（FeedDrawAdManager getAd->null + offer 拦入队，不碰激励/金币）");
    }

    private static void install(RuleContext ctx) {
        try {
            String key = MANAGER + "#getAd@"
                    + System.identityHashCode(ctx.classLoader);
            if (!INSTALLED.contains(key)
                    && ctx.forceReturn(MANAGER, "getAd", null)) {
                INSTALLED.add(key);
                ctx.log("红果拦截已安装 " + MANAGER + ".getAd -> null");
            }
        } catch (Throwable ignore) {
        }
        try {
            String key = MANAGER + "#offer@"
                    + System.identityHashCode(ctx.classLoader);
            if (!INSTALLED.contains(key)
                    && ctx.block(MANAGER, "offer$ad_impl_hongguoRelease")) {
                INSTALLED.add(key);
                ctx.log("红果拦截已安装 " + MANAGER
                        + ".offer$ad_impl_hongguoRelease");
            }
        } catch (Throwable ignore) {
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
        } catch (Throwable ignore) {
        }
    }
}
