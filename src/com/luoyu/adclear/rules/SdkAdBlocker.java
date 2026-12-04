package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * SDK 层通用广告拦截。
 *
 * 适用场景：应用自身做了加固（酷安=网易易盾，菜鸟=爱加密），
 * 业务代码无法静态分析，但第三方广告 SDK 的类名是公开的、不会混淆，
 * 因此直接在 SDK 的加载入口上拦截。
 */
final class SdkAdBlocker {

    /** 穿山甲 */
    private static final String TT_AD_NATIVE = "com.bytedance.sdk.openadsdk.TTAdNative";
    private static final String TT_AD_SDK = "com.bytedance.sdk.openadsdk.TTAdSdk";

    /** Sigmob */
    private static final String SG_SPLASH = "com.sigmob.windad.splash.WindSplashAd";
    private static final String SG_NATIVE = "com.sigmob.windad.nativead.WindNativeAd";
    private static final String SG_INTERSTITIAL = "com.sigmob.windad.interstitial.WindInterstitialAd";
    private static final String SG_REWARD = "com.sigmob.windad.rewardVideo.WindRewardVideoAd";

    /** 优量汇 */
    private static final String GDT_SPLASH = "com.qq.e.ads.splash.SplashAD";
    private static final String GDT_NATIVE = "com.qq.e.ads.nativ.NativeUnifiedAD";

    private SdkAdBlocker() {
    }

    static void apply(RuleContext ctx) {
        // ---- 穿山甲：所有广告加载入口 ----
        for (String m : new String[]{
                "loadSplashAd", "loadFeedAd", "loadNativeAd", "loadExpressFeedAd",
                "loadDrawFeedAd", "loadFullScreenVideoAd", "loadRewardVideoAd",
                "loadInteractionExpressAd", "loadStream", "loadNativeExpressAd"}) {
            ctx.block(TT_AD_NATIVE, m);
        }
        // 初始化直接跳过：SDK 未初始化时后续 load 全部失败，从源头掐断
        // 不拦 init：部分应用在 SDK 未初始化时会 NPE

        // ---- Sigmob ----
        for (String cls : new String[]{SG_SPLASH, SG_NATIVE, SG_INTERSTITIAL, SG_REWARD}) {
            ctx.block(cls, "loadAd");
            ctx.block(cls, "loadAdWithSlotId");
            ctx.block(cls, "load");
        }

        // ---- 优量汇 ----
        ctx.block(GDT_SPLASH, "loadFullScreenAD");
        ctx.block(GDT_NATIVE, "loadData");
    }
}
