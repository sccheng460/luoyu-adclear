package com.luoyu.adclear.rules;

import android.app.Activity;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 携程旅行 ctrip.android.view —— 去开屏广告（8.97.4 / versionCode 2133 逆向）
 *
 * 链路（静态分析确认）：
 *   CtripSplashActivity 只是启动页：prepareSplashAd() 负责发推进消息
 *   （goNextStep → handler 0x10005 → nextStep → 首页，Intent 带 home_needShowAd=true）。
 *   历史粗拦截拦 prepareSplashAd 会卡死启动，故本版绝不碰启动链。
 *   开屏广告实际在首页请求：
 *     HomeSplashAdBusPresenter.requestAdView()
 *       → Bus.asyncCallData("adsdk/displaySplashAd")
 *       → ctrip.android.adlib（携程自研广告层，无第三方广告 SDK）
 *         门面 xa.a 的 D/f/h/g/C 加载展示入口
 *         管理器 ctrip.android.adlib.nativead.manager.t.t0(...) 展示入口
 *     无广告/超时分支：adsdk/cancelSplash + Presenter.onNoAd()（原生跳过）
 *
 * 策略：只拦广告请求/展示入口，立即走原生 onNoAd() 无广告分支；
 * 不拦业务启动、隐私、权限、订票支付任何路径，不改静态开关。
 * Robust/PatchProxy 存在，hook 作用于方法本身，不依赖内部实现。
 */
public class CtripRule implements AppRule {

    public static final String PKG = "ctrip.android.view";

    private static final String SPLASH_PRESENTER =
            "ctrip.android.publicproduct.home.business.ad.splash.HomeSplashAdBusPresenter";
    private static final String AD_MANAGER = "ctrip.android.adlib.nativead.manager.t";
    private static final String AD_FACADE = "xa.a";

    private static final Set<String> INSTALLED = new HashSet<>();
    private static final AtomicInteger RETRIES = new AtomicInteger();

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "携程旅行";
    }

    @Override
    public void apply(final RuleContext ctx) {
        int n = install(ctx);
        ctx.log("携程开屏拦截已安装 " + n + " 处（Presenter/adlib 入口，不碰启动链）");
        // 携程动态 dex/分包加载，类可能后到：Activity onCreate 时有界重试补装
        try {
            ctx.hookAllBefore(Activity.class, "onCreate", new RuleContext.BeforeBody() {
                @Override
                public void run(RuleContext.Param param) {
                    try {
                        if (RETRIES.incrementAndGet() > 30) return;
                        Object self = param.thisObject;
                        ClassLoader loader = self != null
                                ? self.getClass().getClassLoader() : ctx.classLoader;
                        if (loader != null) install(ctx.withClassLoader(loader));
                    } catch (Throwable ignore) {
                    }
                }
            });
        } catch (Throwable t) {
            ctx.log("携程重试挂载失败 " + t);
        }
    }

    private int install(final RuleContext ctx) {
        int count = 0;

        // 1) 首页开屏请求入口：替换为原生无广告分支 onNoAd()
        if (mark(SPLASH_PRESENTER, "requestAdView")) {
            boolean ok = ctx.hook(SPLASH_PRESENTER, "requestAdView", new RuleContext.Body() {
                @Override
                public Object run(RuleContext.Param param) {
                    ctx.log("携程开屏 requestAdView 已拦，走 onNoAd()");
                    ctx.call(param.thisObject, "onNoAd");
                    return null;
                }
            });
            if (ok) count++; else unmark(SPLASH_PRESENTER, "requestAdView");
        }

        // 2) 防御：广告若已返回，成功回调也不展示，转无广告分支
        if (mark(SPLASH_PRESENTER, "onGetAdViewSuccess")) {
            boolean ok = ctx.hook(SPLASH_PRESENTER, "onGetAdViewSuccess", new RuleContext.Body() {
                @Override
                public Object run(RuleContext.Param param) {
                    ctx.log("携程开屏 onGetAdViewSuccess 已拦，走 onNoAd()");
                    ctx.call(param.thisObject, "onNoAd");
                    return null;
                }
            });
            if (ok) count++; else unmark(SPLASH_PRESENTER, "onGetAdViewSuccess");
        }

        // 3) adlib 门面加载/展示入口（static，block 会通知监听器加载失败）
        for (String m : new String[]{"D", "f", "h", "g", "C"}) {
            if (mark(AD_FACADE, m)) {
                if (ctx.block(AD_FACADE, m)) count++; else unmark(AD_FACADE, m);
            }
        }

        // 4) adlib 管理器展示入口 t0（只拦展示，不拦单字母生命周期方法）
        if (mark(AD_MANAGER, "t0")) {
            if (ctx.block(AD_MANAGER, "t0")) count++; else unmark(AD_MANAGER, "t0");
        }

        return count;
    }

    private static synchronized boolean mark(String cls, String method) {
        return INSTALLED.add(cls + "#" + method);
    }

    private static synchronized void unmark(String cls, String method) {
        INSTALLED.remove(cls + "#" + method);
    }
}
