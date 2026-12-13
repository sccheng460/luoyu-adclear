package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 铁路12306 com.MobileTicket 5.9.6.8（280）—— 去开屏广告
 *
 * 梆加固（SecNeo，com.secneo.apkwrapper，壳 dex 仅 5 个 class_defs），
 * 业务代码无法静态定位，走 SDK 层拦截。
 *
 * 4.30 APK 实测：manifest/资源里唯一的第三方广告 SDK 是倍孜 BeiZi
 * （com.beizi.ad.v2.activity.* + beizi_* 资源 + splashClick 素材），
 * 无穿山甲/优量汇/AnyThink/Sigmob/Mimo 组件。开屏链路：
 * WelcomeGuideActivity（启动页）-> 倍孜 SplashAd/NewSplashAd/
 * SplashUnifiedAd 加载展示。拦截点在 SdkAdBlocker 的倍孜段：
 * loadAd 拦截 + 失败回调（onAdFailedToLoad/onAdFailed）走正常跳过，
 * SplashAd 构造即加载，额外拦 showAd 兜底。
 *
 * 12306 风控强：只拦广告 SDK 加载入口，不改业务类，
 * 不碰登录/购票/支付/验证码。
 */
public class TieLu12306Rule implements AppRule {

    public static final String PKG = "com.MobileTicket";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "铁路12306";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        ctx.log("铁路12306：SDK 层广告加载拦截已启用（倍孜 BeiZi 开屏，含壳后懒安装）");
    }
}
