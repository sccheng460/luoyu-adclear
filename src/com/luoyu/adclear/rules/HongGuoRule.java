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
 * 字节系反注入风险：只挂未混淆方法，逐层 try/catch，
 * 类后到时 attach/Activity.onCreate 前有界重试。
 *
 * 4.63（真机仍漏 + 倒计时锁滑）：样本调用图实测 getAd 全包
 * 无调用方，FeedDraw 是未启用新链；真链是 OneStop 短剧广告
 * （request/a 请求、rerank 重排插入、ShortSeriesAdOneStopView
 * 渲染），请求由 ExperimentUtil.A0() 读
 * ShortSeriesAdConfig.shortVideoAdEnable 把关（调用方 5 处
 * 全是广告请求/适配器）。故三层：A0 强制 false 断请求；
 * 两份 ShortSeriesAdConfig 构造后关 shortVideoAdEnable/
 * enableSeriesRerank 并把 shortVideoAdForceWatchTime 清零；
 * 广告视图 getForceTime 强制 0 解除倒计时锁滑（只解锁滑，
 * 不伪造奖励/金币到账，激励链 InspireTail 不碰）。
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
        ctx.log("红果免费短剧：信息流广告拦截已装（请求总闸A0=false + 配置关停 + 锁滑清零 + FeedDraw窄拦，不碰激励/金币）");
    }

    private static void install(RuleContext ctx) {
        installGateAndConfig(ctx);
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

    private static final String[] CONFIG_CLASSES = {
            "com.dragon.read.base.ssconfig.model.ShortSeriesAdConfig",
            "com.bytedance.tomato.onestop.config.model.ShortSeriesAdConfig",
    };
    private static final String[] FORCE_TIME_VIEWS = {
            "com.dragon.read.ad.onestop.shortseries.ui.ShortSeriesAdOneStopView",
            "com.dragon.read.ad.onestop.shortseries.native.AbsNativeSeriesAdOneStopView",
            "com.dragon.read.ad.onestop.serieslandscape.ui.SeriesLandscapeAdOneStopView",
    };
    private static final AtomicInteger configMutated = new AtomicInteger();

    private static void installGateAndConfig(final RuleContext ctx) {
        // 请求总闸：ExperimentUtil.A0() 读 shortVideoAdEnable，
        // 调用方全是短剧广告请求/适配器，强制 false 断请求
        try {
            String key = "ExperimentUtil.A0@"
                    + System.identityHashCode(ctx.classLoader);
            if (!INSTALLED.contains(key) && ctx.forceReturn(
                    "com.dragon.read.reader.ad.experiment.ExperimentUtil",
                    "A0", Boolean.FALSE)) {
                INSTALLED.add(key);
                ctx.log("红果拦截已安装 ExperimentUtil.A0 -> false（断短剧广告请求）");
            }
        } catch (Throwable ignore) {
        }
        // 配置关停 + 强制观看清零（构造后改字段，序列化走构造亦覆盖）
        for (final String cfg : CONFIG_CLASSES) {
            try {
                String key = cfg + "#ctor@"
                        + System.identityHashCode(ctx.classLoader);
                if (INSTALLED.contains(key)) continue;
                Class<?> clz = ctx.findClassOrNull(cfg);
                if (clz == null) continue;
                if (ctx.hookAllConstructorsAfter(clz,
                        new RuleContext.AfterBody() {
                            @Override
                            public void run(RuleContext.Param param) {
                                int n = mutateConfig(param.thisObject);
                                if (n > 0) {
                                    ctx.log("红果配置已关停 " + cfg
                                            + " 改字段 " + n
                                            + " 累计 " + configMutated.incrementAndGet());
                                }
                            }
                        })) {
                    INSTALLED.add(key);
                    ctx.log("红果拦截已安装 " + cfg + " 构造后关停");
                }
            } catch (Throwable ignore) {
            }
        }
        // 倒计时锁滑解除：广告视图 getForceTime 强制 0
        for (String view : FORCE_TIME_VIEWS) {
            try {
                String key = view + "#getForceTime@"
                        + System.identityHashCode(ctx.classLoader);
                if (!INSTALLED.contains(key)
                        && ctx.forceReturn(view, "getForceTime", 0L)) {
                    INSTALLED.add(key);
                    ctx.log("红果锁滑已解除 " + view + ".getForceTime -> 0");
                }
            } catch (Throwable ignore) {
            }
        }
    }

    private static int mutateConfig(Object cfg) {
        if (cfg == null) return 0;
        int n = 0;
        n += setField(cfg, "shortVideoAdEnable", Boolean.FALSE);
        n += setField(cfg, "enableSeriesRerank", Boolean.FALSE);
        n += setField(cfg, "shortVideoAdForceWatchTime", 0);
        n += setField(cfg, "shortVideoForceWatchAdGap", 0);
        return n;
    }

    private static int setField(Object obj, String name, Object value) {
        try {
            java.lang.reflect.Field f = null;
            for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
                try { f = c.getDeclaredField(name); break; }
                catch (NoSuchFieldException ignore) { }
            }
            if (f == null) return 0;
            f.setAccessible(true);
            Object old = f.get(obj);
            if (value.equals(old)) return 0;
            f.set(obj, value);
            return 1;
        } catch (Throwable ignore) {
            return 0;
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
