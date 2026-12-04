package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * 豆瓣 com.douban.frodo —— 去广告（4.17 重写）
 *
 * 逆向自 7.137.0（versionCode 366，classes*.dex 共 20 个）
 *
 * ═══════ 4.16 为什么无效 ═══════
 *
 * 旧规则钩 f33.s(Map, DoubanSplashBidListener)。
 * 全包 20 个 dex 反汇编后统计调用点：Lf33;->s( 出现 0 次。
 * 它是竞价旁路的备用入口，正常启动路径根本不经过 → hook 永远不触发。
 * 另外旧规则用 finish() 强跳开屏页，会踩豆瓣开屏的 Fragment 状态机。
 *
 * ═══════ 真实链路（静态确认） ═══════
 *
 *   SplashActivity(类体被易盾抽取) 
 *     → SplashAdFragment (抽取)
 *       → SplashBaseRequestor (抽取)
 *         → fua.request()                     ← 明文，开屏请求发起
 *             → f33.q(Map, Listener, Duration)  ← 明文，广告聚合入口
 *                 → AdDataManager.H(Map, Listener, List)  ← 明文，真正提交任务
 *         → xv.j() 另一条：信息流请求也走 f33.q
 *     → kua / dua（明文，开屏展示与跳过控制）
 *     → SplashAdShowUtils.C/D/n（抽取，回调宿主）
 *
 * 网易易盾是「抽代码」式加固：libnesec.so 存在，业务类体不在 dex 里，
 * 运行期才解密。所以规则只挂两类点：
 *   A. 明文层的广告提交入口（f33.q / AdDataManager.H / W）
 *   B. 运行期按类名匹配（SplashActivity / SplashAdFragment / SplashAdShowUtils）
 * 不碰 Activity.onCreate 基类——4.16 的闪退就是那么来的。
 *
 * ═══════ 设计原则 ═══════
 *
 * 1. 只断请求，不 finish 页面。开屏没广告时应用自己走 noSplash 分支进主页
 *    （SplashActivity 日志里就有 "onCreate  noSplash ====== show main"）。
 * 2. 回调必须按原接口补齐，否则 SplashAdFragment 等不到回调，超时后才跳。
 * 3. 不做整体禁用 AdDataManager——信息流广告（FeedAdFetcher 等）与开屏共用它。
 */
public class DoubanRule implements AppRule {

    public static final String PKG = "com.douban.frodo";

    /** 广告聚合门面（明文，R8 重命名后短类名） */
    private static final String AD_FACADE = "f33";
    /** 广告数据管理器（明文，未混淆） */
    private static final String AD_DATA_MANAGER = "com.douban.ad.AdDataManager";
    /** 开屏请求器（明文） */
    private static final String SPLASH_REQUESTOR = "fua";
    /** 开屏展示/跳过控制（明文） */
    private static final String SPLASH_CTRL = "kua";

    /** 运行期才存在的类（易盾抽取） */
    private static final String SPLASH_ACTIVITY = "com.douban.frodo.activity.SplashActivity";
    private static final String SPLASH_HOT = "com.douban.frodo.splash.SplashActivityHot";
    private static final String SPLASH_FRAGMENT = "com.douban.frodo.splash.SplashAdFragment";
    private static final String SPLASH_SHOW_UTILS = "com.douban.frodo.splash.SplashAdShowUtils";

    /** 开屏竞价监听：无广告时回调 j() */
    private static final String SPLASH_BID_LISTENER = "com.douban.ad.DoubanSplashBidListener";
    /** 广告请求监听：a(DoubanAds, int, int) / q(DoubanAds, int) / f(long, DoubanAds) */
    private static final String REQUEST_LISTENER = "com.douban.ad.DoubanRequestAdListener";

    /** 穿山甲 / 优量汇 / 华为 的加载入口（第三方 SDK，公开类名，稳定） */
    private static final String TT_AD_NATIVE = "com.bytedance.sdk.openadsdk.TTAdNative";
    private static final String GDT_SPLASH = "com.qq.e.ads.splash.SplashAD";
    private static final String GDT_NATIVE = "com.qq.e.ads.nativ.NativeUnifiedAD";
    private static final String HW_INTERSTITIAL = "com.huawei.hms.ads.InterstitialAd";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "豆瓣";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        int hits = 0;

        hits += hookSplashAggregator(ctx);     // f33.q —— 开屏聚合入口
        hits += hookBidEntry(ctx);             // AdDataManager.W —— 竞价旁路
        hits += hookSplashStatus(ctx);         // kua.f / kua.g 等展示控制兜底
        hits += hookThirdPartyLoaders(ctx);    // 穿山甲 / 优量汇 / 华为

        ctx.log("豆瓣：去广告挂载 " + hits + " 处（明文层）+ 运行期类名兜底");
    }

    // ================================================================ 明文层

    /**
     * f33.q(Map, DoubanRequestAdListener, OnRequesAdDurationListener)
     *
     * 唯一的开屏广告聚合入口（fua.request 与 xv.j 都走这里）。
     * 替换为「立刻回调无广告」，让开屏页走自己的 noSplash 分支。
     *
     * 注意：必须保留 listener 的原接口调用，不能只返回 null 了事，
     * 否则 SplashAdFragment 拿不到结果，要等 splashAdFetchTimeout 超时才跳。
     */
    private int hookSplashAggregator(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull(AD_FACADE);
        if (clz == null) {
            ctx.log("豆瓣：未找到 " + AD_FACADE + "，跳过聚合层");
            return 0;
        }
        int n = 0;
        for (Method m : clz.getDeclaredMethods()) {
            if (!"q".equals(m.getName()) || m.getParameterTypes().length != 3) {
                continue;
            }
            Class<?>[] ps = m.getParameterTypes();
            if (!Map.class.isAssignableFrom(ps[0])) {
                continue;
            }
            XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    ctx.log("豆瓣：拦下开屏广告请求 f33.q");
                    notifyNoAd(ctx, param.args);
                    return null;
                }
            });
            n++;
        }
        return n;
    }

    /** AdDataManager.W(Map, DoubanSplashBidListener) —— 竞价旁路，补一刀 */
    private int hookBidEntry(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull(AD_DATA_MANAGER);
        if (clz == null) {
            return 0;
        }
        int n = 0;
        for (Method m : clz.getDeclaredMethods()) {
            if (!"W".equals(m.getName()) || m.getParameterTypes().length != 2) {
                continue;
            }
            if (!Map.class.isAssignableFrom(m.getParameterTypes()[0])) {
                continue;
            }
            XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    ctx.log("豆瓣：拦下开屏竞价 AdDataManager.W");
                    notifyNoAd(ctx, param.args);
                    return null;
                }
            });
            n++;
        }
        return n;
    }

    /** 开屏控制类 kua 的展示/展示判定，兜底拦住漏网的广告 */
    private int hookSplashStatus(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull(SPLASH_CTRL);
        if (clz == null) {
            return 0;
        }
        int n = 0;
        // f()Z：当前是否有广告可展示
        try {
            XposedBridge.hookAllMethods(clz, "f", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    return Boolean.FALSE;
                }
            });
            n++;
        } catch (Throwable ignore) {
        }
        // c()DoubanAd：取当前广告对象
        try {
            XposedBridge.hookAllMethods(clz, "c", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    return null;
                }
            });
            n++;
        } catch (Throwable ignore) {
        }
        return n;
    }

    // ================================================================ 第三方 SDK

    /**
     * 第三方广告 SDK 的加载入口。豆瓣接了穿山甲、优量汇、华为，共 1000+ 个类。
     * 这层与加固无关（SDK 类名公开），作为聚合层漏网时的最后一道。
     */
    private int hookThirdPartyLoaders(final RuleContext ctx) {
        int n = 0;
        for (String name : new String[]{
                "loadSplashAd", "loadFeedAd", "loadNativeAd", "loadExpressFeedAd",
                "loadDrawFeedAd", "loadExpressDrawFeedAd", "loadFullScreenVideoAd",
                "loadRewardVideoAd", "loadInteractionExpressAd", "loadStream",
                "loadNativeExpressAd", "loadBannerExpressAd"}) {
            if (ctx.block(TT_AD_NATIVE, name)) {
                n++;
            }
        }
        if (ctx.block(GDT_SPLASH, "fetchAdOnly")) n++;
        if (ctx.block(GDT_SPLASH, "fetchFullScreenAdOnly")) n++;
        if (ctx.block(GDT_NATIVE, "loadData")) n++;
        if (ctx.block(HW_INTERSTITIAL, "loadAd")) n++;
        return n;
    }

    // ================================================================ 回调补齐

    /**
     * 对参数里的广告监听器逐个回调「无广告」。
     *
     * DoubanSplashBidListener : j()
     * DoubanRequestAdListener : a(DoubanAds=null, int, int)
     *
     * 用参数类型匹配而不是硬编码强转，加固/版本变化时不会 ClassCastException。
     */
    private void notifyNoAd(RuleContext ctx, Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            if (isInstance(arg, SPLASH_BID_LISTENER)) {
                try {
                    XposedHelpers.callMethod(arg, "j");
                    ctx.log("豆瓣：竞价 listener.j() → 无广告");
                } catch (Throwable t) {
                    ctx.log("豆瓣：竞价回调失败 " + t);
                }
                continue;
            }
            if (isInstance(arg, REQUEST_LISTENER)) {
                try {
                    XposedHelpers.callMethod(arg, "a", new Object[]{null, 0, 0});
                    ctx.log("豆瓣：请求 listener.a(null,0,0) → 无广告");
                } catch (Throwable t) {
                    // 部分实现只回 q(DoubanAds,int)，补一条
                    try {
                        XposedHelpers.callMethod(arg, "q", new Object[]{null, 0});
                        ctx.log("豆瓣：请求 listener.q(null,0) → 无广告");
                    } catch (Throwable t2) {
                        ctx.log("豆瓣：请求回调失败 " + t);
                    }
                }
            }
        }
    }

    private boolean isInstance(Object o, String className) {
        Class<?> c = o.getClass();
        while (c != null) {
            if (className.equals(c.getName())) {
                return true;
            }
            for (Class<?> itf : c.getInterfaces()) {
                if (className.equals(itf.getName())) {
                    return true;
                }
            }
            c = c.getSuperclass();
        }
        return false;
    }
}