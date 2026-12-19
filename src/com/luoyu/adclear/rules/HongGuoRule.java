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
 *
 * 4.64（整体解包深挖，游戏试玩广告仍漏）：28 dex 全量清单
 * （证据 intake ANALYSIS.md）确认短剧中插有多条 provider 链
 * 并行——单列 m93/l、横版 o83/k、推荐流 e83/a、剧情触点
 * ha3/l、TopView n83/c/d，素材含 playable 游戏试玩；只断
 * A0 一道闸不够。故多层：①ExperimentUtil 六开关全关
 * （A0 短剧/N 重排/q 多集流/z 推荐流/k 横版重排/z0 横版）；
 * ②九份广告配置构造后+AdAbSettingsHelper 取用后通用关停
 * （enable 前缀与 Enable 后缀置 false，强制观看/最短观看清零，间隔/
 * 起始位拉满，免广权益字段不碰）；③插入层拦三 provider
 * 插入入口；④渲染层广告视图构造后隐藏兜底；⑤锁滑
 * getForceTime 全视图清零 + OneStopAdModel.forcedViewingTime
 * 清零。激励/金币/播放器/免广权益查询仍不碰。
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
        ctx.log("红果免费短剧：多层拦截已装（六开关全关 + 九配置关停 + 插入拦 + 渲染隐藏 + 锁滑清零 + FeedDraw窄拦，不碰激励/金币）");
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
            "com.dragon.read.base.ssconfig.model.SeriesAdConfig",
            "com.dragon.read.base.ssconfig.model.RecommendSeriesAdConfig",
            "com.dragon.read.base.ssconfig.model.CommentSeriesAdConfig",
            "com.dragon.read.base.ssconfig.model.VideoFeedAdConfig",
            "com.dragon.read.base.ssconfig.model.StoryAdConfig",
            "com.dragon.read.base.ssconfig.model.ShortSeriesLandscapeInsertAdConfig",
            "com.bytedance.tomato.onestop.config.model.ShortSeriesAdConfig",
            "com.bytedance.tomato.onestop.config.model.SeriesAdConfig",
            "com.bytedance.tomato.onestop.config.model.ShortSeriesLandscapeInsertAdConfig",
    };
    private static final String[] FORCE_TIME_VIEWS = {
            "com.dragon.read.ad.onestop.shortseries.ui.ShortSeriesAdOneStopView",
            "com.dragon.read.ad.onestop.shortseries.native.AbsNativeSeriesAdOneStopView",
            "com.dragon.read.ad.onestop.serieslandscape.ui.SeriesLandscapeAdOneStopView",
            "com.dragon.read.ad.onestop.serieslandscape.ui.b",
    };
    private static final String[] AD_VIEWS = {
            "com.dragon.read.ad.onestop.shortseries.ui.ShortSeriesAdOneStopView",
            "com.dragon.read.ad.onestop.shortseries.native.AbsNativeSeriesAdOneStopView",
            "com.dragon.read.ad.onestop.serieslandscape.ui.SeriesLandscapeAdOneStopView",
            "com.dragon.read.ad.onestop.serieslandscape.ui.b",
            "com.dragon.read.ad.seriestopview.view.RecommendTopViewNativeView",
    };
    // ExperimentUtil 开关：A0 短剧中插 / N 重排 / q 多集流 /
    // z 推荐流 / k 横版重排 / z0 横版插入（调用方全广告链实测）
    private static final String[] GATES = {"A0", "N", "q", "z", "k", "z0"};
    private static final AtomicInteger configMutated = new AtomicInteger();
    private static final AtomicInteger insertBlocked = new AtomicInteger();
    private static final AtomicInteger viewHidden = new AtomicInteger();

    private static void installGateAndConfig(final RuleContext ctx) {
        for (String gate : GATES) {
            try {
                String key = "ExperimentUtil." + gate + "@"
                        + System.identityHashCode(ctx.classLoader);
                if (!INSTALLED.contains(key) && ctx.forceReturn(
                        "com.dragon.read.reader.ad.experiment.ExperimentUtil",
                        gate, Boolean.FALSE)) {
                    INSTALLED.add(key);
                    ctx.log("红果开关已关 ExperimentUtil." + gate + " -> false");
                }
            } catch (Throwable ignore) {
            }
        }
        // 配置关停：构造后改字段（序列化走构造亦覆盖）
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
        // 配置取用后关停：单例可能在 hook 前已构造/被反射填字段，
        // AdAbSettingsHelper 取用时再改一遍（B 推荐/D 剧集/
        // q 评论/getCommonAdConfig 内嵌短剧配置）
        try {
            Class<?> helper = ctx.findClassOrNull(
                    "com.dragon.read.component.biz.impl.absettings.AdAbSettingsHelper");
            if (helper != null) {
                for (final String getter : new String[]{"B", "D", "q", "getCommonAdConfig"}) {
                    String key = "AdAbSettingsHelper." + getter + "@"
                            + System.identityHashCode(ctx.classLoader);
                    if (INSTALLED.contains(key)) continue;
                    if (ctx.hookAllAfter(helper, getter,
                            new RuleContext.AfterBody() {
                                @Override
                                public void run(RuleContext.Param param) {
                                    try {
                                        Object cfg = param.getResult();
                                        if (cfg == null) return;
                                        int n = mutateConfig(cfg);
                                        Object nested = getFieldObj(cfg, "shortSeriesAdConfig");
                                        if (nested != null) n += mutateConfig(nested);
                                        if (n > 0) {
                                            ctx.log("红果配置取用后关停 " + getter
                                                    + " 改字段 " + n);
                                        }
                                    } catch (Throwable ignore) {
                                    }
                                }
                            })) {
                        INSTALLED.add(key);
                        ctx.log("红果拦截已安装 AdAbSettingsHelper." + getter + " 取用后关停");
                    }
                }
            }
        } catch (Throwable ignore) {
        }
        // 插入层：三 provider 插入入口拦下（单列/推荐流/剧情触点，
        // 混淆类名与样本同版实测，类不在则跳过）
        String[][] inserts = {
                {"m93.l", "a0"},
                {"e83.a", "b"},
                {"ha3.l", "d"},
        };
        for (String[] ins : inserts) {
            try {
                String key = ins[0] + "#" + ins[1] + "@"
                        + System.identityHashCode(ctx.classLoader);
                if (INSTALLED.contains(key)) continue;
                Class<?> clz = ctx.findClassOrNull(ins[0]);
                if (clz == null) continue;
                if (ctx.hookAllReplace(clz, ins[1], new RuleContext.Body() {
                    @Override
                    public Object run(RuleContext.Param param) {
                        ctx.log("红果插入已拦 累计 "
                                + insertBlocked.incrementAndGet());
                        return null;
                    }
                })) {
                    INSTALLED.add(key);
                    ctx.log("红果拦截已安装 插入层 " + ins[0] + "." + ins[1]);
                }
            } catch (Throwable ignore) {
            }
        }
        // 渲染层兜底：广告视图构造后隐藏（锁滑已清零可上滑离开）
        for (final String view : AD_VIEWS) {
            try {
                String key = view + "#hide@"
                        + System.identityHashCode(ctx.classLoader);
                if (INSTALLED.contains(key)) continue;
                Class<?> clz = ctx.findClassOrNull(view);
                if (clz == null) continue;
                if (ctx.hookAllConstructorsAfter(clz,
                        new RuleContext.AfterBody() {
                            @Override
                            public void run(RuleContext.Param param) {
                                try {
                                    Object v = param.thisObject;
                                    v.getClass().getMethod("setVisibility", int.class)
                                            .invoke(v, 8); // View.GONE
                                    ctx.log("红果广告视图已隐藏 " + view
                                            + " 累计 " + viewHidden.incrementAndGet());
                                } catch (Throwable ignore) {
                                }
                            }
                        })) {
                    INSTALLED.add(key);
                    ctx.log("红果拦截已安装 渲染隐藏 " + view);
                }
            } catch (Throwable ignore) {
            }
        }
        // OneStopAdModel 强制观看清零
        try {
            String model = "com.bytedance.tomato.onestop.base.model.OneStopAdModel";
            String key = model + "#ctor@"
                    + System.identityHashCode(ctx.classLoader);
            if (!INSTALLED.contains(key)) {
                Class<?> clz = ctx.findClassOrNull(model);
                if (clz != null && ctx.hookAllConstructorsAfter(clz,
                        new RuleContext.AfterBody() {
                            @Override
                            public void run(RuleContext.Param param) {
                                setField(param.thisObject, "forcedViewingTime", 0);
                            }
                        })) {
                    INSTALLED.add(key);
                    ctx.log("红果拦截已安装 OneStopAdModel.forcedViewingTime -> 0");
                }
            }
        } catch (Throwable ignore) {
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

    private static Object getFieldObj(Object obj, String name) {
        try {
            for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(obj);
                } catch (NoSuchFieldException ignore) {
                }
            }
        } catch (Throwable ignore) {
        }
        return null;
    }

    /**
     * 通用配置关停：enable 开关置 false（免广权益/豁免/隐藏类
     * 字段不碰，免得把免广路径关掉）；强制/最短观看清零；
     * 广告间隔与起始位拉满；豁免/新用户保护时长拉满。
     */
    private static int mutateConfig(Object cfg) {
        if (cfg == null) return 0;
        int n = 0;
        try {
            for (Class<?> c = cfg.getClass(); c != null
                    && c != Object.class; c = c.getSuperclass()) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    try {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                        String name = f.getName();
                        String low = name.toLowerCase();
                        Class<?> t = f.getType();
                        if (t == boolean.class) {
                            if (!(low.startsWith("enable") || low.endsWith("enable")
                                    || low.endsWith("switch"))) continue;
                            if (low.contains("noad") || low.contains("privilege")
                                    || low.contains("exempt") || low.contains("hide")
                                    || low.contains("shield") || low.contains("security")) continue;
                            n += setField(cfg, name, Boolean.FALSE);
                        } else if (t == int.class || t == long.class) {
                            Object zero = t == int.class ? (Object) 0 : (Object) 0L;
                            Object big = t == int.class ? (Object) 99999 : (Object) 99999L;
                            if (low.contains("forcewatch") || low.contains("forcetime")
                                    || low.contains("minwatch")) {
                                n += setField(cfg, name, zero);
                            } else if (low.contains("adgap") || low.contains("itemgap")
                                    || low.contains("startpos")
                                    || low.contains("exemptadtime")
                                    || low.contains("newuserprotect")) {
                                n += setField(cfg, name, big);
                            }
                        }
                    } catch (Throwable ignore) {
                    }
                }
            }
        } catch (Throwable ignore) {
        }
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
