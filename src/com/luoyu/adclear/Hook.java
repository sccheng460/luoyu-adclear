package com.luoyu.adclear;

import com.luoyu.adclear.rules.RuleRegistry;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** 经典 API 入口 */
public class Hook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (lp == null || lp.packageName == null) return;
        AppRule rule = RuleRegistry.forPackage(lp.packageName);
        if (rule == null) return;
        android.content.Context appCtx = android.app.AndroidAppHelper.currentApplication();
        if (!Config.isEnabledInHook(appCtx, lp.packageName)) {
            Logger.log(rule.displayName() + " 开关已关闭，跳过");
            return;
        }
        RuleContext ctx = new RuleContext(lp.classLoader, lp.packageName, lp.processName);
        Logger.log("载入 " + rule.displayName() + " 规则，进程=" + lp.processName);
        try {
            rule.apply(ctx);
            Logger.log(rule.displayName() + " 规则应用完成");
        } catch (Throwable t) {
            Logger.log(rule.displayName() + " 规则执行失败: " + t);
        }
    }
}
