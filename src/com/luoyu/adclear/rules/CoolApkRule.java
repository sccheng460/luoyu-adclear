package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 酷安 com.coolapk.market 16.7.1（2611091）—— 去广告
 *
 * 网易易盾加固（Application=com.netease.nis.wrapper.MyApplication，
 * 壳 dex 仅 30 个 class_defs），业务代码无法静态定位，走 SDK 层拦截。
 *
 * 4.22 APK 实测广告链路：AnyThink/TopOn 聚合（toutiao/gdt/adx/
 * myoffer/csj/mobrain adapter）+ 穿山甲 GroMore + 小米 Mimo +
 * TT/GDT/XM 自渲染（view/ad/scope/*SelfDrawAdLoader、SplashAdLoader）。
 * Sigmob 无类定义。拦截覆盖与加固壳时序对策见 SdkAdBlocker。
 */
public class CoolApkRule implements AppRule {

    public static final String PKG = "com.coolapk.market";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "酷安";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        ctx.log("酷安：SDK 层广告加载拦截已启用（AnyThink/穿山甲/优量汇/Mimo，含壳后懒安装）");
    }
}
