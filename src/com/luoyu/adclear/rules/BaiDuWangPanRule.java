package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 百度网盘 com.baidu.netdisk 13.36.7（样本 13.38.5）—— 去开屏广告
 *
 * 13.38.5 APK 实测（证据见 intake ANALYSIS.md）：44 个 dex 明文、
 * 无第三方加固壳；自有广告层 com.baidu.netdisk.advertise 类名未混淆，
 * 开屏页 advertise/ui/SplashAdActivity，下游竞价多路（穿山甲/优量汇/
 * 百青藤/美数/Oct/UbiX/VLion/XZ/Mars/Nonstandard 自渲染）。
 * 开屏决策闸门（dexdump 实测）：
 * SplashManager.isShowSplash(Activity)Z 冷启动是否展示、
 * AdvertiseHotStartManager.isNeedToShow(J)Z 热启动是否展示、
 * SplashManager.startShowColdSplashAd(..., IAdFinishListener) 展示入口，
 * 完成回调 IAdFinishListener.onAdFinish()。
 *
 * 策略：决策闸门强制 false 走原生不展示分支；展示入口替换为直接
 * 回调 onAdFinish 兜底（已进开屏页也不等广告）；SdkAdBlocker 通用
 * 拦截下游加载入口。不拦 SDK 初始化（携程闪退教训），不碰会员/
 * 限速/文件传输业务。
 */
public class BaiDuWangPanRule implements AppRule {

    public static final String PKG = "com.baidu.netdisk";

    /** 决策闸门：强制 false，走原生「不展示开屏」分支 */
    private static final String[][] FALSE_TARGETS = {
            {"com.baidu.netdisk.advertise.splash.SplashManager",
                    "isShowSplash"},
            {"com.baidu.netdisk.advertise.AdvertiseHotStartManager",
                    "isNeedToShow"},
    };

    private static final String SPLASH_MANAGER =
            "com.baidu.netdisk.advertise.splash.SplashManager";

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
        return "百度网盘";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        install(ctx);
        registerRetry(ctx);
        ctx.log("百度网盘：开屏决策闸门 + 展示入口兜底 + SDK 层拦截已装");
    }

    private static void install(final RuleContext ctx) {
        for (String[] t : FALSE_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.forceReturn(t[0], t[1], Boolean.FALSE)) {
                INSTALLED.add(key);
                ctx.log("百度网盘开屏拦截已安装 " + t[0] + "." + t[1]
                        + " -> false");
            }
        }
        String key = SPLASH_MANAGER + "#startShowColdSplashAd@"
                + System.identityHashCode(ctx.classLoader);
        if (!INSTALLED.contains(key)) {
            Class<?> clz = ctx.findClassOrNull(SPLASH_MANAGER);
            if (clz != null && ctx.hookAllReplace(clz,
                    "startShowColdSplashAd", new RuleContext.Body() {
                        @Override
                        public Object run(RuleContext.Param param) {
                            ctx.log("百度网盘 startShowColdSplashAd 已拦，"
                                    + "直接回调 onAdFinish");
                            // 末参 IAdFinishListener：回调完成走原生进首页
                            if (param.args != null) {
                                for (Object arg : param.args) {
                                    if (arg == null) continue;
                                    try {
                                        Method m = arg.getClass()
                                                .getMethod("onAdFinish");
                                        m.setAccessible(true);
                                        m.invoke(arg);
                                        break;
                                    } catch (Throwable ignore) {
                                    }
                                }
                            }
                            return null;
                        }
                    })) {
                INSTALLED.add(key);
                ctx.log("百度网盘开屏拦截已安装 " + SPLASH_MANAGER
                        + ".startShowColdSplashAd");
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
            ctx.log("百度网盘：重试挂载失败 " + t);
        }
    }
}
