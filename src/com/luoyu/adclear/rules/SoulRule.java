package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * Soul cn.soulapp.android 6.41.0（样本 6.45.0）—— 去广场信息流广告帖
 *
 * 6.45.0 APK 实测（证据见 intake ANALYSIS.md）：17 个 dex 明文、无加固壳；
 * 自有聚合层 cn.soulapp.android.ad（2423 类），loader 接口
 * SoulExpressAdLoader/SoulUnifiedNativeAdLoader 实现 IAdLoader.loadAds()，
 * 实现类混淆、跨版本类名不可靠，不硬编码。下游实测只有穿山甲
 * （383 类，含 TTAdNative）与优量汇（176 类，含 NativeExpressAD），
 * 广场广告位在 component/square/main/ad 的 AdExpressViewHolder/
 * AdPostViewHolder。
 *
 * 策略：SdkAdBlocker 通用拦截下游加载入口（穿山甲实现类运行时发现
 * 拦 loadFeedAd/loadExpressFeedAd 等，优量汇拦 loadData），失败回调
 * 走无广告分支，信息流不插广告帖。不拦 SDK 初始化（携程闪退教训），
 * 不硬删信息流数据（易崩），不碰聊天/匹配业务。
 */
public class SoulRule implements AppRule {

    public static final String PKG = "cn.soulapp.android";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "Soul";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        ctx.log("Soul：SDK 层信息流/开屏广告加载已拦截（穿山甲 / 优量汇）");
    }
}
