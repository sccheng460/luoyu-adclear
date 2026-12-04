package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 菜鸟 com.cainiao.wireless 8.11.1105 —— 去广告
 *
 * 应用被爱加密加固（libijiami_cainiao.so），业务代码无法静态定位，
 * 走 SDK 层拦截：穿山甲 + Sigmob（+ 优量汇，若存在）。
 */
public class CainiaoRule implements AppRule {

    public static final String PKG = "com.cainiao.wireless";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "菜鸟";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        ctx.log("菜鸟：SDK 层广告加载已拦截（穿山甲 / Sigmob / 优量汇）");
    }
}
