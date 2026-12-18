package com.luoyu.adclear.rules;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 丰巢管家 com.fcbox.hivebox —— 去开屏广告（4.56 重写）
 *
 * 6.1.0 样本实测（证据 intake/hivebox/ANALYSIS.md）：
 * 梆梆加固（com.Proxy.ShellApplication，classes.dex 只有 41 个壳类，
 * 真实代码加密附在 dex 后，attach 时解密），manifest 与 dex 字符串
 * 均无第三方广告 SDK 类（穿山甲/优量汇/快手/百度/京东/AnyThink
 * 全零），开屏是丰巢自有聚合 + 服务端 DSP 直客自渲染：
 *   SplashActivity（LAUNCHER）
 *     └─ AppAdSdkManager.loadSplashAd / AdSplashManagerV2.loadAds
 *     └─ SplashDataSourceImpl.getSplashAd(V2) 服务端下发物料
 *     └─ SplashAdHotloadObserver 热启动预加载 + 缓存物料直显
 *     └─ SplashFragment/SplashViewModel 展示层
 * 类名未混淆（Kotlin），方法名已混淆重映射。
 *
 * 旧规则（5.99.0）全是单字母混淆名钩子（l/n/m/h/i/k/A/J/e0…），
 * 6.1.0 映射已变：不但失效，还可能误伤同名无关方法，且含拦
 * 初始化（h/i，携程闪退教训）。4.56 全部删除，改三层：
 * ① 签名特征定位：advert/splashad 纯广告类里，参数含广告实体
 *    类型（SplashAdClient/SplashParam/DspAdBean 等未混淆类名）
 *    且返回 void/boolean 的方法即加载入口，拦下并回调失败；
 *    未混淆方法名（loadSplashAd 等）作补充尝试。Kotlin suspend
 *    方法（带 Continuation）不拦，返回 null 会让调用方 NPE。
 * ② SplashFragment 展示层 onCreateView 返回 null，不渲染物料。
 * ③ SplashActivity 兜底跳过：onCreate/onResume 后延时，若仍在
 *    前台未 finishing，显式跳 MainActivity（CLEAR_TOP|SINGLE_TOP
 *    防重复主页）并 finish。每进程只跳一次，防未登录/未同意隐私
 *    被踢回开屏时死循环；paused 时不跳（雷速任务栈教训）。
 * 另挂 SdkAdBlocker 作第二层，防动态下发 SDK。
 * 壳解密时序：apply 时业务类可能未加载，Application/Activity
 * onCreate 前重试安装（同 Soul 总闸）。
 * 不拦任何初始化，不碰取件/派件/支付业务。
 */
public class FengChaoRule implements AppRule {

    public static final String PKG = "com.fcbox.hivebox";

    private static final String SPLASH_ACTIVITY =
            "com.fcbox.hivebox.business.splashad.SplashActivity";
    private static final String MAIN_ACTIVITY =
            "com.fcbox.hivebox.business.main.MainActivity";
    private static final String SPLASH_FRAGMENT =
            "com.fcbox.hivebox.business.advert.splash.SplashFragment";
    private static final String XBANNER = "com.stx.xhb.androidx.XBanner";
    private static final String AD_BEAN =
            "com.fcbox.hivebox.business.home.entity.AdBean";

    /** 纯广告类：签名特征扫描范围 */
    private static final String[] AD_CLASSES = {
            "com.fcbox.hivebox.business.advert.AppAdSdkManager",
            "com.fcbox.hivebox.business.splashad.AdSplashManagerV2",
            "com.fcbox.hivebox.business.advert.splash.SplashDataSourceImpl",
            "com.fcbox.hivebox.business.advert.splash.SplashAdHotloadObserver",
            "com.fcbox.hivebox.business.splashad.AppAdvertModel",
            "com.fcbox.hivebox.business.splashad.impl.DspSplashAgent",
            "com.fcbox.hivebox.business.advert.home.PopupAdWindow",
            "com.fcbox.hivebox.business.advert.home.HomePopupAdViewModel"};

    /** 参数类型含这些未混淆实体名 = 广告加载入口 */
    private static final String[] PARAM_MARKERS = {
            "SplashAdClient", "InterstitialAdClient", "SplashParam",
            "InterstitialParam", "DspAdBean", "SplashResp",
            "AdConfigBean", "SplashClientResult", "InterstitialResult"};

    /** 未混淆方法名补充尝试（仅非 suspend、void/boolean 时拦） */
    private static final String[] LOAD_NAMES = {
            "loadSplashAd", "loadInterstitialAd", "safeLoadAd", "loadAds",
            "loadSplashAdInner", "loadAndSelectAdClient", "getSplashAd",
            "getSplashAdV2", "requestHotSplashAd", "fetchAdSource",
            "showSplashAd", "fetchAd", "fetchInterstitialAd", "getAdData"};

    private static final long[] SKIP_STAGES = {400L, 1200L, 2500L};

    private final AtomicBoolean installed = new AtomicBoolean(false);
    private final AtomicInteger retries = new AtomicInteger();
    private final AtomicBoolean jumpedOnce = new AtomicBoolean(false);
    private final java.util.Map<Activity, Boolean> resumed =
            Collections.synchronizedMap(new WeakHashMap<Activity, Boolean>());

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "丰巢管家";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        install(ctx);
        registerRetry(ctx);
        // 首页横幅控件层兜底（库类名/方法名未混淆，跨版本稳定）
        for (String name : new String[]{"setBannerData", "setData"}) {
            ctx.filterList(XBANNER, name);
        }
        ctx.forceReturn(AD_BEAN, "isDspAd", Boolean.FALSE);
        ctx.forceReturn(AD_BEAN, "isAd", Boolean.FALSE);
        ctx.log("丰巢：开屏拦截" + (installed.get() ? "已挂" : "待壳解密重试")
                + " + SDK 层 + 横幅过滤");
    }

    private void install(final RuleContext ctx) {
        if (installed.get()) return;
        int hooks = 0;
        hooks += installSplashSkip(ctx);
        hooks += installFeatureBlocks(ctx);
        hooks += installFragmentBlock(ctx);
        if (hooks > 0) {
            installed.set(true);
            ctx.log("丰巢：拦截安装完成，共 " + hooks + " 个钩子");
        }
    }

    /** 壳解密后业务类才可见，生命周期前重试 */
    private void registerRetry(final RuleContext ctx) {
        if (installed.get()) return;
        RuleContext.BeforeBody retry = new RuleContext.BeforeBody() {
            @Override
            public void run(RuleContext.Param param) {
                if (installed.get()) return;
                if (retries.incrementAndGet() > 30) return;
                Object self = param.thisObject;
                ClassLoader loader = self != null
                        ? self.getClass().getClassLoader() : ctx.classLoader;
                install(loader != null ? ctx.withClassLoader(loader) : ctx);
            }
        };
        try {
            ctx.hookAllBefore(android.app.Application.class, "onCreate", retry);
            ctx.hookAllBefore(android.app.Activity.class, "onCreate", retry);
        } catch (Throwable t) {
            ctx.log("丰巢：重试挂载失败 " + t);
        }
    }

    // ---------------------------------------------------------- 开屏跳过

    private int installSplashSkip(final RuleContext ctx) {
        int hooks = 0;
        RuleContext.AfterBody onShow = new RuleContext.AfterBody() {
            @Override
            public void run(RuleContext.Param param) {
                Activity a = (Activity) param.thisObject;
                resumed.put(a, Boolean.TRUE);
                scheduleSkip(ctx, a);
            }
        };
        if (ctx.after(SPLASH_ACTIVITY, "onCreate", onShow)) hooks++;
        if (ctx.after(SPLASH_ACTIVITY, "onResume", onShow)) hooks++;
        if (ctx.after(SPLASH_ACTIVITY, "onPause", new RuleContext.AfterBody() {
            @Override
            public void run(RuleContext.Param param) {
                resumed.put((Activity) param.thisObject, Boolean.FALSE);
            }
        })) hooks++;
        return hooks;
    }

    private void scheduleSkip(final RuleContext ctx, final Activity activity) {
        for (final long delay : SKIP_STAGES) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (jumpedOnce.get() || activity.isFinishing()
                                || activity.isDestroyed()) {
                            return;
                        }
                        if (!Boolean.TRUE.equals(resumed.get(activity))) {
                            return; // 已退后台，不动任务栈（雷速教训）
                        }
                        if (!jumpedOnce.compareAndSet(false, true)) return;
                        Intent intent = new Intent();
                        intent.setClassName(PKG, MAIN_ACTIVITY);
                        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        activity.startActivity(intent);
                        activity.finish();
                        ctx.log("丰巢：开屏已跳过进主页(" + delay + "ms)");
                    } catch (Throwable t) {
                        jumpedOnce.set(false);
                        ctx.log("丰巢：开屏跳过失败 " + t);
                    }
                }
            }, delay);
        }
    }

    // ------------------------------------------------------ 签名特征拦截

    private int installFeatureBlocks(final RuleContext ctx) {
        int hooks = 0;
        for (String className : AD_CLASSES) {
            Class<?> clz = ctx.findClassOrNull(className);
            if (clz == null) continue;
            for (Method m : clz.getDeclaredMethods()) {
                if (!isLoadEntry(m)) continue;
                final Method method = m;
                final String desc = className + "." + m.getName();
                if (ctx.hookMethod(method, new RuleContext.Body() {
                    @Override
                    public Object run(RuleContext.Param param) {
                        ctx.log("丰巢：广告加载已拦 " + desc);
                        ctx.notifyLoadError(param);
                        return method.getReturnType() == boolean.class
                                ? Boolean.FALSE : null;
                    }
                })) hooks++;
            }
        }
        if (hooks > 0) ctx.log("丰巢：签名特征拦截 " + hooks + " 个加载入口");
        return hooks;
    }

    /**
     * 加载入口判定：非抽象/非 native、非 suspend（无 Continuation
     * 参数，拦了返回 null 调用方会 NPE）、返回 void/boolean，且
     * 参数含广告实体类型，或方法名是未混淆加载名。
     */
    private static boolean isLoadEntry(Method m) {
        int mod = m.getModifiers();
        if (Modifier.isAbstract(mod) || Modifier.isNative(mod)) return false;
        Class<?> rt = m.getReturnType();
        if (rt != void.class && rt != boolean.class) return false;
        boolean marker = false;
        for (Class<?> p : m.getParameterTypes()) {
            String n = p.getName();
            if (n.endsWith("Continuation")) return false;
            for (String mk : PARAM_MARKERS) {
                if (n.contains(mk)) marker = true;
            }
        }
        if (marker) return true;
        for (String name : LOAD_NAMES) {
            if (name.equals(m.getName())) return true;
        }
        return false;
    }

    // -------------------------------------------------------- 展示层兜底

    private int installFragmentBlock(final RuleContext ctx) {
        int hooks = 0;
        // onCreateView 返回 null = Fragment 无视图，物料不渲染
        if (ctx.hook(SPLASH_FRAGMENT, "onCreateView", new RuleContext.Body() {
            @Override
            public Object run(RuleContext.Param param) {
                ctx.log("丰巢：SplashFragment 展示已拦");
                return null;
            }
        })) hooks++;
        if (ctx.block(SPLASH_FRAGMENT, "onViewCreated")) hooks++;
        return hooks;
    }
}
