package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.RuleContext;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;


/**
 * SDK 层通用广告拦截。
 *
 * 适用场景：应用自身做了加固（酷安=网易易盾，菜鸟/懂球帝=爱加密），
 * 业务代码无法静态分析，但第三方广告 SDK 的类名是公开的、不会混淆，
 * 因此直接在 SDK 的加载入口上拦截。
 *
 * 4.22 酷安 16.7.1 复盘（APK 实测）：
 * 1. 聚合层漏拦——酷安实际走 AnyThink/TopOn（com.anythink，2347 类，
 *    含 toutiao/gdt/adx/myoffer 等 network adapter）+ 穿山甲 GroMore
 *    （CoolapkGMCustomSplashLoader / CoolapkTOCustomSplashAdapter）
 *    + 小米 Mimo（com.miui.zeus.mimo）+ TT/GDT/XM 自渲染 loader。
 *    旧版只拦下游穿山甲/优量汇，AnyThink 自有网络（adx/myoffer/
 *    directly）与 Mimo 的广告根本不经过被拦入口。Sigmob 在酷安里
 *    只有字符串引用、无类定义，旧规则对它等于空拦。
 * 2. 加固壳时序——易盾壳 dex 只有 30 个 class_defs，真实代码在
 *    MyApplication.attachBaseContext 解密后才进 ClassLoader；
 *    handleLoadPackage 时 findClass 全部失败且旧代码静默返回，
 *    连穿山甲/优量汇的拦截都可能没装上。
 *
 * 对策：立即尝试 + Application.attach 后用 app loader 重试 +
 * ClassLoader.loadClass 懒安装（目标类一被加载就补 hook，
 * 插件 loader 里的类也覆盖），并登记已安装项防重复 hook。
 */
final class SdkAdBlocker {

    /** 目标类 -> 要拦的加载方法（hookAllMethods 覆盖全部重载） */
    private static final Map<String, String[]> TARGETS = new LinkedHashMap<>();

    static {
        // ---- 穿山甲（含 GroMore 聚合的下游入口）----
        TARGETS.put("com.bytedance.sdk.openadsdk.TTAdNative", new String[]{
                "loadSplashAd", "loadFeedAd", "loadNativeAd", "loadExpressFeedAd",
                "loadDrawFeedAd", "loadFullScreenVideoAd", "loadRewardVideoAd",
                "loadInteractionExpressAd", "loadStream", "loadNativeExpressAd",
                "loadBannerExpressAd"});

        // ---- AnyThink / TopOn 聚合 ----
        TARGETS.put("com.anythink.splashad.api.ATSplashAd", new String[]{"loadAd"});
        TARGETS.put("com.anythink.nativead.api.ATNative", new String[]{"makeAdRequest"});
        TARGETS.put("com.anythink.banner.api.ATBannerView", new String[]{"loadAd"});
        TARGETS.put("com.anythink.interstitial.api.ATInterstitial", new String[]{"load"});
        TARGETS.put("com.anythink.rewardvideo.api.ATRewardVideoAd", new String[]{"load"});

        // ---- 优量汇（开屏/原生/模板/插屏/横幅/激励）----
        TARGETS.put("com.qq.e.ads.splash.SplashAD", new String[]{"loadFullScreenAD"});
        TARGETS.put("com.qq.e.ads.nativ.NativeUnifiedAD", new String[]{"loadData"});
        TARGETS.put("com.qq.e.ads.nativ.NativeExpressAD", new String[]{"loadData"});
        TARGETS.put("com.qq.e.ads.interstitial2.UnifiedInterstitialAD", new String[]{"loadAD"});
        TARGETS.put("com.qq.e.ads.banner2.UnifiedBannerView", new String[]{"loadAD"});
        TARGETS.put("com.qq.e.ads.rewardvideo.RewardVideoAD", new String[]{"loadAD"});

        // ---- 小米 Mimo ----
        for (String cls : new String[]{
                "com.miui.zeus.mimo.sdk.SplashAd",
                "com.miui.zeus.mimo.sdk.FeedAd",
                "com.miui.zeus.mimo.sdk.BannerAd",
                "com.miui.zeus.mimo.sdk.InterstitialAd",
                "com.miui.zeus.mimo.sdk.NativeAd",
                "com.miui.zeus.mimo.sdk.RewardVideoAd",
                "com.miui.zeus.mimo.sdk.TemplateAd"}) {
            TARGETS.put(cls, new String[]{"loadAd", "load"});
        }

        // ---- Sigmob（酷安无此类，菜鸟/懂球帝保留）----
        for (String cls : new String[]{
                "com.sigmob.windad.splash.WindSplashAd",
                "com.sigmob.windad.nativead.WindNativeAd",
                "com.sigmob.windad.interstitial.WindInterstitialAd",
                "com.sigmob.windad.rewardVideo.WindRewardVideoAd"}) {
            TARGETS.put(cls, new String[]{"loadAd", "loadAdWithSlotId", "load"});
        }
        // ---- 倍孜 BeiZi（铁路12306 5.9.6.8 实测唯一广告 SDK）----
        // SplashAd 构造即加载、无 loadAd，拦 showAd 兜底并回调失败走跳过；
        // NewSplashAd/SplashUnifiedAd 走 loadAd。v2 命名空间为新版 SDK
        // 在 manifest 里的 activity 包名，公开 API 类一并覆盖、缺失自动跳过。
        for (String cls : new String[]{
                "com.beizi.ad.SplashAd",
                "com.beizi.ad.v2.SplashAd"}) {
            TARGETS.put(cls, new String[]{"showAd"});
        }
        for (String cls : new String[]{
                "com.beizi.ad.NewSplashAd",
                "com.beizi.ad.SplashUnifiedAd",
                "com.beizi.ad.v2.NewSplashAd",
                "com.beizi.ad.v2.SplashUnifiedAd",
                "com.beizi.ad.InterstitialAd",
                "com.beizi.ad.NativeAd",
                "com.beizi.ad.BannerAdView",
                "com.beizi.ad.NewRewardVideoAd",
                "com.beizi.ad.UnifiedCustomAd"}) {
            TARGETS.put(cls, new String[]{"loadAd"});
        }
        // ---- 美数 MeiShu（菜鸟 8.11 实测 1731 类，SDK 竞价 dsp 之一）----
        // Loader 构造时传监听器，loadAd 无参/带 token，失败回调
        // onAdError(AdErrorInfo) 由 RuleContext 传 null 触发。
        for (String cls : new String[]{
                "com.meishu.sdk.core.ad.splash.SplashAdLoader",
                "com.meishu.sdk.core.ad.banner.BannerAdLoader",
                "com.meishu.sdk.core.ad.interstitial.InterstitialAdLoader",
                "com.meishu.sdk.core.ad.reward.RewardVideoLoader",
                "com.meishu.sdk.core.ad.recycler.RecyclerMixAdLoader",
                "com.meishu.sdk.core.ad.draw.DrawAdLoader",
                "com.meishu.sdk.core.ad.fullscreenvideo.FullScreenVideoAdLoader",
                "com.meishu.sdk.core.ad.paster.PasterAdLoader"}) {
            TARGETS.put(cls, new String[]{"loadAd", "loadAndShow"});
        }

        // ---- 优酷/泛钛 FanTi insightvision（菜鸟 YK 渠道，733 类）----
        // token 渲染型：createAdFromToken 返回 null 后调用方判空抛异常，
        // 被其 try/catch 转 onLoadFail 走跳过（菜鸟 YKSplashManager 实测）。
        TARGETS.put("com.insightvision.openadsdk.template.rendering.splash.SplashExpressAd",
                new String[]{"createAdFromToken"});

        // ---- TradPlus 聚合（AppShare 5.1.5 实测 1501 类）----
        // 应用层入口 TPSplash/TPNative/TPBanner/TPInterstitial，
        // 下游 AnyThink/穿山甲/优量汇/快手经其调度；失败回调
        // onAdLoadFailed 由 RuleContext 触发 mAdListener 字段。
        // 不拦 TPReward 激励（积分任务相关）。
        for (String cls : new String[]{
                "com.tradplus.ads.open.splash.TPSplash",
                "com.tradplus.ads.open.nativead.TPNative",
                "com.tradplus.ads.open.nativead.TPNativeSplash",
                "com.tradplus.ads.open.nativead.TPNativeBanner",
                "com.tradplus.ads.open.banner.TPBanner",
                "com.tradplus.ads.open.interstitial.TPInterstitial"}) {
            TARGETS.put(cls, new String[]{"loadAd", "showAd"});
        }

        // ---- ToBid / WindMill 聚合（懂球帝 8.8.0 实测 61 个 stub Activity）----
        // 开屏 WMSplashAd 不进通用表：4.48 通用拦截后懂球帝卡白屏，
        // 监听器经 setSplashAdListener 存字段、字段扫描没打到失败回调，
        // 开屏页干等。4.49 改 registerWindMillSplash 捕获监听器定向回调，
        // 但 4.50 真机懂球帝开屏 native segfault 闪退，4.51 起懂球帝
        // 关闭捕获式拦截保启动（apply(ctx,false)），开屏可能残留。
        // 激励 WMRewardAd 不拦。
        TARGETS.put("com.windmill.sdk.interstitial.WMInterstitialAd", new String[]{
                "loadAd", "showAd"});
        TARGETS.put("com.windmill.sdk.natives.WMNativeAd", new String[]{"loadAd"});
        TARGETS.put("com.windmill.sdk.banner.WMBannerView", new String[]{"loadAd"});

        // ---- 快手联盟（懂球帝 8.8.0 manifest kwad 组件实测）----
        // 统一加载入口 AdLoader.loadAd；不拦 KsAdSDK.init（初始化教训）。
        TARGETS.put("com.kwad.sdk.api.AdLoader", new String[]{"loadAd"});

        // ---- 百度联盟（懂球帝 8.8.0 manifest mobads 组件实测）----
        // 只拦开屏/原生/插屏，激励 AdRewardVideo 不拦。
        for (String cls : new String[]{
                "com.baidu.mobads.sdk.api.AdSplash",
                "com.baidu.mobads.sdk.api.AdNative",
                "com.baidu.mobads.sdk.api.AdInterstitial"}) {
            TARGETS.put(cls, new String[]{"loadAd"});
        }

        // ---- 京东联盟 JAD（Soul 6.45.0 实测 1245 类，开屏 JD 广告）----
        // 公开 API 类未混淆：JADSplash/JADNative/JADInterstitial/
        // JADBanner 均 loadAd(listener)，监听器失败回调
        // onLoadFailure(int,String)；preloadAd 无参拦缓存预加载，
        // 防缓存物料绕过 loadAd 直接展示。Soul 4.40 只拦穿山甲/
        // 优量汇，开屏与信息流 JD 原生全漏（4.54 真机截图实锤）。
        // 不拦 JADYunSdk 初始化。
        for (String cls : new String[]{
                "com.jd.ad.sdk.splash.JADSplash",
                "com.jd.ad.sdk.interstitial.JADInterstitial",
                "com.jd.ad.sdk.banner.JADBanner"}) {
            TARGETS.put(cls, new String[]{"loadAd", "preloadAd"});
        }
        TARGETS.put("com.jd.ad.sdk.nativead.JADNative",
                new String[]{"loadAd"});

        // UBIX（菜鸟 844 类）manager 全是接口，实现类混淆，
        // 走下方工厂实现类发现，不进 TARGETS。
        // 不拦各 SDK 的 init：未初始化时部分应用会 NPE，拦加载入口足够
    }

    /** 已成功安装的 "类名#方法@loader"，带 loader 区分插件里的同名类副本 */
    private static final Set<String> INSTALLED =
            Collections.synchronizedSet(new HashSet<String>());
    private static volatile boolean watcherInstalled;
    private static volatile boolean attachHooked;
    private static volatile boolean lifecycleHooked;
    private static volatile boolean ttDiscoveryHooked;
    private static volatile boolean ubixDiscoveryHooked;
    private static final java.util.concurrent.atomic.AtomicInteger retryCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final ThreadLocal<Boolean> installing = new ThreadLocal<>();

    private SdkAdBlocker() {
    }

    /**
     * 是否挂 WindMill 开屏捕获式拦截。单进程只跑一条规则，静态标志即可。
     * 懂球帝 4.50 真机开屏 native segfault，4.51 起该 App 关闭此项保启动，
     * 只留下游 SDK 与 WindMill 插屏/原生/Banner 通用拦截。
     */
    private static volatile boolean windMillSplashEnabled = true;

    static void apply(final RuleContext ctx) {
        apply(ctx, true);
    }

    static void apply(final RuleContext ctx, boolean windMillSplash) {
        windMillSplashEnabled = windMillSplash;
        installAll(ctx);
        registerLoadClassWatcher(ctx);
        registerAttachRetry(ctx);
        registerLifecycleRetry(ctx);
    }

    private static String keyOf(String cls, String method, ClassLoader loader) {
        return cls + "#" + method + "@" + System.identityHashCode(loader);
    }

    private static int totalTargets() {
        int total = 0;
        for (String[] ms : TARGETS.values()) total += ms.length;
        return total;
    }

    private static void installAll(RuleContext ctx) {
        if (Boolean.TRUE.equals(installing.get())) return;
        installing.set(Boolean.TRUE);
        try {
            for (Map.Entry<String, String[]> e : TARGETS.entrySet()) {
                for (String m : e.getValue()) {
                    String key = keyOf(e.getKey(), m, ctx.classLoader);
                    if (INSTALLED.contains(key)) {
                        continue;
                    }
                    if (ctx.block(e.getKey(), m)) {
                        INSTALLED.add(key);
                    }
                }
            }
            registerTtImplDiscovery(ctx);
            registerUbixImplDiscovery(ctx);
            if (windMillSplashEnabled) {
                registerWindMillSplash(ctx);
            }
            ctx.log("SdkAdBlocker: 已安装 " + INSTALLED.size() + "/" + totalTargets()
                    + " 个加载拦截（进程=" + ctx.processName + "）");
        } finally {
            installing.set(Boolean.FALSE);
        }
    }

    /** WMSplashAd 实例 -> setSplashAdListener 捕获的监听器 */
    private static final Map<Object, Object> WM_SPLASH_LISTENERS =
            Collections.synchronizedMap(new java.util.WeakHashMap<Object, Object>());
    private static volatile Object wmLastSplashListener;
    private static volatile boolean wmSplashHooked;

    /**
     * WindMill 开屏专用拦截（懂球帝 4.48 白屏修复）。
     * 通用拦截只拦加载、靠字段扫描找监听器回调失败，监听器存内部
     * delegate 时扫不到，开屏页等不到回调卡白屏。改为：hook
     * setSplashAdListener 捕获监听器，拦 load/show 时主线程异步
     * （模拟 SDK 异步回调，避免 onCreate 内同步 finish 重入）定向
     * 触发 onSplashAdFailToLoad / onSplashAdFailToPresent 走原生
     * 跳主页分支；捕获不到时回退字段扫描。
     */
    private static void registerWindMillSplash(final RuleContext ctx) {
        if (wmSplashHooked) return;
        Class<?> clz = ctx.findClassOrNull("com.windmill.sdk.splash.WMSplashAd");
        if (clz == null) return;
        try {
            ctx.hookAllBefore(clz, "setSplashAdListener",
                    new RuleContext.BeforeBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            if (param.args != null && param.args.length > 0
                                    && param.args[0] != null) {
                                WM_SPLASH_LISTENERS.put(param.thisObject,
                                        param.args[0]);
                                wmLastSplashListener = param.args[0];
                            }
                        }
                    });
            String[] methods = {"loadAdAndShow", "loadAdOnly",
                    "loadWaterfall", "showAd"};
            boolean any = false;
            for (final String method : methods) {
                String key = keyOf(clz.getName(), method, clz.getClassLoader());
                if (INSTALLED.contains(key)) continue;
                if (ctx.hookAllReplace(clz, method, new RuleContext.Body() {
                    @Override
                    public Object run(final RuleContext.Param param) {
                        ctx.log("WMSplashAd." + method + "() blocked");
                        final Object listener = WM_SPLASH_LISTENERS
                                .get(param.thisObject);
                        final Object target = listener != null
                                ? listener : wmLastSplashListener;
                        final String[] names = "showAd".equals(method)
                                ? new String[]{"onSplashAdFailToPresent",
                                        "onSplashAdFailToLoad"}
                                : new String[]{"onSplashAdFailToLoad",
                                        "onSplashAdFailToPresent"};
                        new android.os.Handler(android.os.Looper.getMainLooper())
                                .post(new Runnable() {
                                    @Override
                                    public void run() {
                                        boolean ok = target != null
                                                && ctx.invokeFailCallback(
                                                        target, names);
                                        if (!ok) ok = ctx.notifyLoadError(param);
                                        ctx.log("WMSplashAd 失败回调"
                                                + (ok ? "已触发" : "未触发"));
                                    }
                                });
                        return null;
                    }
                })) {
                    INSTALLED.add(key);
                    any = true;
                }
            }
            if (any) {
                wmSplashHooked = true;
                ctx.log("SdkAdBlocker: WindMill 开屏捕获式拦截已挂载");
            }
        } catch (Throwable t) {
            ctx.log("SdkAdBlocker: WindMill 开屏挂载失败 " + t);
        }
    }

    /**
     * 穿山甲 TTAdNative/TTAdManager 都是接口，hook 接口方法拦不住实现类
     * （实现类在 byazt 混淆层/插件里，类名不可知）。运行时发现：
     * TTAdSdk.getAdManager() 返回值类 -> createAdNative() 返回值类，
     * 对实现类逐个 hook 加载方法。
     */
    private static void registerTtImplDiscovery(final RuleContext ctx) {
        if (ttDiscoveryHooked) return;
        Class<?> sdk = ctx.findClassOrNull("com.bytedance.sdk.openadsdk.TTAdSdk");
        if (sdk == null) return;
        try {
            boolean hooked = ctx.hookAllAfter(
                    sdk, "getAdManager", new RuleContext.AfterBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            Object manager = param.getResult();
                            if (manager == null) return;
                            hookTtManager(ctx, manager.getClass());
                        }
                    });
            if (hooked) {
                ttDiscoveryHooked = true;
                ctx.log("SdkAdBlocker: 穿山甲实现类发现已挂载");
            }
        } catch (Throwable t) {
            ctx.log("SdkAdBlocker: 穿山甲实现类发现挂载失败 " + t);
        }
    }

    private static void hookTtManager(final RuleContext ctx, Class<?> managerClass) {
        String key = "ttmanager@" + managerClass.getName()
                + "@" + System.identityHashCode(managerClass.getClassLoader());
        synchronized (INSTALLED) {
            if (INSTALLED.contains(key)) return;
            INSTALLED.add(key);
        }
        try {
            ctx.hookAllAfter(managerClass, "createAdNative", new RuleContext.AfterBody() {
                @Override
                public void run(RuleContext.Param param) {
                    Object native_ = param.getResult();
                    if (native_ == null) return;
                    Class<?> impl = native_.getClass();
                    String[] methods = TARGETS.get(
                            "com.bytedance.sdk.openadsdk.TTAdNative");
                    int done = 0;
                    for (String m : methods) {
                        String k = keyOf(impl.getName(), m, impl.getClassLoader());
                        if (!INSTALLED.contains(k) && ctx.block(impl, m)) {
                            INSTALLED.add(k);
                            done++;
                        }
                    }
                    if (done > 0) {
                        ctx.log("SdkAdBlocker: 穿山甲实现类 " + impl.getName()
                                + " 已拦截 " + done + " 个加载方法");
                    }
                }
            });
            ctx.log("SdkAdBlocker: 穿山甲 Manager 实现类 " + managerClass.getName());
        } catch (Throwable t) {
            ctx.log("SdkAdBlocker: 穿山甲 Manager hook 失败 " + t);
        }
    }

    /**
     * UBIX manager 全是接口（UBiXSplashManager 等），实现类混淆。
     * 运行时发现：UBiXAdManager.create* 工厂返回值类即实现类，
     * 对其逐个 hook load* 加载方法，失败回调 onAdLoadFailed(AdError)
     * 由 RuleContext 传 null 触发（菜鸟侧实现 @Nullable 判空）。
     */
    private static void registerUbixImplDiscovery(final RuleContext ctx) {
        if (ubixDiscoveryHooked) return;
        Class<?> factory = ctx.findClassOrNull(
                "com.ubix.ssp.open.manager.UBiXAdManager");
        if (factory == null) return;
        String[] creators = {"createSpreadAd", "createBannerAd",
                "createInterstitialAd", "createNativeAd",
                "createNativeExpressAd", "createRewardVideoAd"};
        boolean any = false;
        for (String creator : creators) {
            try {
                if (ctx.hookAllAfter(factory, creator,
                        new RuleContext.AfterBody() {
                            @Override
                            public void run(RuleContext.Param param) {
                                Object impl = param.getResult();
                                if (impl == null) return;
                                hookUbixImpl(ctx, impl.getClass());
                            }
                        })) {
                    any = true;
                }
            } catch (Throwable ignore) {
            }
        }
        if (any) {
            ubixDiscoveryHooked = true;
            ctx.log("SdkAdBlocker: UBIX 实现类发现已挂载");
        }
    }

    private static void hookUbixImpl(final RuleContext ctx, Class<?> impl) {
        String[] methods = {"loadAd", "loadSplashAd", "loadBiddingAd",
                "loadBannerAd", "loadInterstitialAd", "loadNativeAd",
                "loadNativeExpressAd", "loadRewardVideoAd"};
        int done = 0;
        for (String m : methods) {
            String k = keyOf(impl.getName(), m, impl.getClassLoader());
            if (!INSTALLED.contains(k) && ctx.block(impl, m)) {
                INSTALLED.add(k);
                done++;
            }
        }
        if (done > 0) {
            ctx.log("SdkAdBlocker: UBIX 实现类 " + impl.getName()
                    + " 已拦截 " + done + " 个加载方法");
        }
    }

    /**
     * 壳解密后、开屏页创建前再装一遍：Application.onCreate 与
     * Activity.onCreate 的 before 时机用该组件的 classloader 重试。
     * ClassLoader.loadClass 监听覆盖不了 ART 字节码直引的类加载，
     * 这条才是加固应用的可靠时机（SplashAdActivity.onCreate 里
     * super.onCreate 之后才发起广告加载）。
     */
    private static void registerLifecycleRetry(final RuleContext ctx) {
        if (lifecycleHooked) return;
        lifecycleHooked = true;
        RuleContext.BeforeBody retry = new RuleContext.BeforeBody() {
            @Override
            public void run(RuleContext.Param param) {
                try {
                    if (retryCount.incrementAndGet() > 60) return;
                    Object self = param.thisObject;
                    ClassLoader loader = self != null
                            ? self.getClass().getClassLoader() : ctx.classLoader;
                    if (loader != null) {
                        installAll(ctx.withClassLoader(loader));
                    }
                } catch (Throwable ignore) {
                }
            }
        };
        try {
            ctx.hookAllBefore(android.app.Application.class, "onCreate", retry);
            ctx.hookAllBefore(android.app.Activity.class, "onCreate", retry);
        } catch (Throwable t) {
            lifecycleHooked = false;
            ctx.log("SdkAdBlocker: 生命周期重试挂载失败 " + t);
        }
    }

    /** 目标类被任何 ClassLoader 加载时立刻补 hook，解决加固壳/插件 loader 时序 */
    private static void registerLoadClassWatcher(final RuleContext ctx) {
        if (watcherInstalled) {
            return;
        }
        watcherInstalled = true;
        try {
            ctx.hookAllAfter(ClassLoader.class, "loadClass", new RuleContext.AfterBody() {
                @Override
                public void run(RuleContext.Param param) {
                    try {
                        if (!(param.args[0] instanceof String)
                                || !(param.getResult() instanceof Class)) {
                            return;
                        }
                        String name = (String) param.args[0];
                        if (windMillSplashEnabled
                                && "com.windmill.sdk.splash.WMSplashAd".equals(name)
                                && param.getResult() instanceof Class) {
                            registerWindMillSplash(ctx.withClassLoader(
                                    ((Class<?>) param.getResult())
                                            .getClassLoader()));
                            return;
                        }
                        String[] methods = TARGETS.get(name);
                        if (methods == null) {
                            return;
                        }
                        Class<?> clz = (Class<?>) param.getResult();
                        for (String m : methods) {
                            String key = keyOf(name, m, clz.getClassLoader());
                            if (!INSTALLED.contains(key) && ctx.block(clz, m)) {
                                INSTALLED.add(key);
                                ctx.log("SdkAdBlocker: 懒安装 " + name + "#" + m);
                            }
                        }
                    } catch (Throwable ignore) {
                    }
                }
            });
        } catch (Throwable t) {
            watcherInstalled = false;
            ctx.log("SdkAdBlocker: loadClass 监听安装失败 " + t);
        }
    }

    /** 壳解密完成（Application.attach）后用 app 的 loader 再装一遍 */
    private static void registerAttachRetry(final RuleContext ctx) {
        if (attachHooked) {
            return;
        }
        attachHooked = true;
        boolean ok = ctx.after("android.app.Application", "attach",
                new RuleContext.AfterBody() {
                    @Override
                    public void run(RuleContext.Param param) {
                        try {
                            Context appCtx = (Context) param.args[0];
                            installAll(ctx.withClassLoader(appCtx.getClassLoader()));
                        } catch (Throwable ignore) {
                        }
                    }
                });
        if (!ok) {
            attachHooked = false;
        }
    }
}
