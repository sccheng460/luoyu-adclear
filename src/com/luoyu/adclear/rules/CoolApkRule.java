package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 酷安 com.coolapk.market 16.7.1 —— 去广告
 *
 * 应用本身被网易易盾加固（libNetHTProtect.so），业务代码无法静态定位，
 * 因此走 SDK 层拦截：穿山甲 + Sigmob 的加载入口。
 * 加固壳解密后运行的代码不受影响，SDK 类名固定，拦截稳定。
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
        ctx.log("酷安：SDK 层广告加载已拦截（穿山甲 / Sigmob）");
    }
}
