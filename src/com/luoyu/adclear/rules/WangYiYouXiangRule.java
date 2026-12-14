package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 网易邮箱大师 com.netease.mail 7.27.2 —— 去开屏广告
 *
 * 7.27.2 同版 APK 实测（证据见 intake ANALYSIS.md）：网易易盾加固
 * （com.netease.nis.wrapper.MyApplication，壳 dex 仅 30 个
 * class_defs），业务类不可静态定位。自有广告层 mailad
 * （com.netease.mail.ad.launch.ui.SplashAdActivity +
 * biz.main.SplashActivity），下游聚合 AnyThink/TopOn
 * （ATMixSplashActivity、anythink_myoffer_splash_ad 资源）+
 * 穿山甲 Stub Activity + 优量汇（qq.e 组件、gdt fileprovider）；
 * 快手/Sigmob/倍孜/TradPlus/百度 mobads 均无痕迹。
 *
 * 策略：SdkAdBlocker 通用拦截 SDK 加载入口（AnyThink
 * ATSplashAd.loadAd、穿山甲实现类发现、优量汇
 * SplashAD.loadFullScreenAD），易盾壳类后到靠 attach +
 * ClassLoader.loadClass 懒安装覆盖（酷安同壳先例），失败回调
 * 走原生无广告/跳过分支。不拦 SDK 初始化（携程闪退教训），
 * 不动任务栈（雷速教训），不碰邮件业务与会员逻辑。
 */
public class WangYiYouXiangRule implements AppRule {

    public static final String PKG = "com.netease.mail";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "网易邮箱大师";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        ctx.log("网易邮箱大师：SDK 层开屏广告加载已拦截"
                + "（AnyThink / 穿山甲 / 优量汇）");
    }
}
