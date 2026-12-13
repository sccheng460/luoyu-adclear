package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 菜鸟 com.cainiao.wireless 8.11.11.105 —— 去开屏广告
 *
 * 4.33 复盘（8.11.1207 样本静态分析，证据见 intake EVIDENCE.md）：
 * 旧规则只拦穿山甲/优量汇加载，但开屏是三路并行 + 缓存预览：
 * 1. RTB/ADX + 阿里妈妈素材自渲染（淘宝摇一摇开屏多出自此，
 *    不经过任何第三方 SDK 加载入口）；
 * 2. SDK 直连竞价五家：穿山甲/优量汇（旧已拦）+ 美数/UBIX/优酷泛钛
 *    （旧未拦，4.33 已补进 SdkAdBlocker）；
 * 3. SplashAdsPreviewManager 上次预下载的缓存开屏，命中直接跳
 *    AdsActivity，绕过全部决策。
 * Sigmob 在包内无类，旧规则对它等于空拦。
 *
 * 专项拦截（签名匹配，不依赖混淆方法名，跨小版本更稳）：
 * - AdSplashProcessor 收三路结果的方法
 *   (boolean,int,boolean,SplashAdsDTO[,boolean])：强制 hasAds=false、
 *   dto=null，三路全报空，走原生「没有广告可以展示 -> 进首页」分支；
 * - SplashAdsPreviewManager 的 boolean(Activity,boolean) /
 *   boolean(Activity,SplashAdsPreviewDTO,boolean)：强制 false，
 *   回落正常流程（再被上一条报空）；
 * - AdsActivity.onCreate 后调用原生 goHomePage() 兜底
 *   （热启动直达广告页等漏网路径）。
 * 不拦任何 SDK 初始化/Context 注入（携程闪退教训）。
 */
public class CainiaoRule implements AppRule {

    public static final String PKG = "com.cainiao.wireless";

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
        return "菜鸟";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        install(ctx);
        registerRetry(ctx);
        ctx.log("菜鸟：SDK 层 + 开屏决策层拦截已装（穿山甲/优量汇/美数/UBIX/泛钛 + RTB/妈妈报空 + 缓存预览禁用）");
    }

    private static String keyOf(Class<?> clz, String what) {
        return clz.getName() + "#" + what + "@"
                + System.identityHashCode(clz.getClassLoader());
    }

    private static void install(RuleContext ctx) {
        installProcessor(ctx);
        installPreview(ctx);
        installAdsActivity(ctx);
    }

    /** AdSplashProcessor 三路结果入口：强制报空 */
    private static void installProcessor(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull(
                "com.cainiao.wireless.homepage.view.splash.AdSplashProcessor");
        if (clz == null) return;
        Set<String> names = new HashSet<>();
        for (Method m : clz.getDeclaredMethods()) {
            Class<?>[] pt = m.getParameterTypes();
            if (m.getReturnType() != void.class) continue;
            if (pt.length != 4 && pt.length != 5) continue;
            if (pt[0] != boolean.class || pt[1] != int.class
                    || pt[2] != boolean.class) continue;
            if (!pt[3].getName().endsWith("SplashAdsDTO")) continue;
            if (pt.length == 5 && pt[4] != boolean.class) continue;
            names.add(m.getName());
        }
        for (String name : names) {
            String key = keyOf(clz, "processor:" + name);
            if (INSTALLED.contains(key)) continue;
            boolean ok = ctx.hookAllBefore(clz, name,
                    new RuleContext.BeforeBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            Object[] a = param.args;
                            if (a == null || a.length < 4) return;
                            if (!(a[1] instanceof Integer)
                                    || !(a[2] instanceof Boolean)) return;
                            if (Boolean.TRUE.equals(a[2]) || a[3] != null) {
                                ctx.log("菜鸟开屏 channel=" + a[1]
                                        + " 强制报空");
                            }
                            a[2] = Boolean.FALSE;
                            a[3] = null;
                        }
                    });
            if (ok) {
                INSTALLED.add(key);
                ctx.log("菜鸟：AdSplashProcessor." + name + " 已拦截");
            }
        }
    }

    /** SplashAdsPreviewManager 缓存开屏：强制不展示 */
    private static void installPreview(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull(
                "com.cainiao.wireless.homepage.splash.preview.SplashAdsPreviewManager");
        if (clz == null) return;
        Set<String> names = new HashSet<>();
        for (Method m : clz.getDeclaredMethods()) {
            Class<?>[] pt = m.getParameterTypes();
            if (m.getReturnType() != boolean.class) continue;
            boolean two = pt.length == 2
                    && pt[0].getName().equals("android.app.Activity")
                    && pt[1] == boolean.class;
            boolean three = pt.length == 3
                    && pt[0].getName().equals("android.app.Activity")
                    && pt[1].getName().endsWith("SplashAdsPreviewDTO")
                    && pt[2] == boolean.class;
            if (two || three) names.add(m.getName());
        }
        for (String name : names) {
            String key = keyOf(clz, "preview:" + name);
            if (INSTALLED.contains(key)) continue;
            boolean ok = ctx.hookAllBefore(clz, name,
                    new RuleContext.BeforeBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            Object[] a = param.args;
                            if (a == null) return;
                            boolean two = a.length == 2
                                    && a[1] instanceof Boolean;
                            boolean three = a.length == 3
                                    && a[2] instanceof Boolean;
                            if (!two && !three) return;
                            ctx.log("菜鸟缓存预览开屏已禁用");
                            param.setResult(Boolean.FALSE);
                        }
                    });
            if (ok) {
                INSTALLED.add(key);
                ctx.log("菜鸟：SplashAdsPreviewManager." + name + " 已拦截");
            }
        }
    }

    /** AdsActivity 兜底：创建后立刻走原生 goHomePage */
    private static void installAdsActivity(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull(
                "com.cainiao.wireless.homepage.view.activity.AdsActivity");
        if (clz == null) return;
        String key = keyOf(clz, "adsActivity:onCreate");
        if (INSTALLED.contains(key)) return;
        boolean ok = ctx.hookAllAfter(clz, "onCreate",
                new RuleContext.AfterBody() {
                    @Override
                    public void run(RuleContext.Param param) {
                        ctx.log("菜鸟 AdsActivity 已启动，goHomePage 跳过");
                        ctx.call(param.thisObject, "goHomePage");
                    }
                });
        if (ok) {
            INSTALLED.add(key);
            ctx.log("菜鸟：AdsActivity 兜底已拦截");
        }
    }

    /** 壳/插件 loader 时序：attach 与 Activity.onCreate 前重试安装 */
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
            ctx.log("菜鸟：重试挂载失败 " + t);
        }
    }
}
