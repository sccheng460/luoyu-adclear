package com.luoyu.adclear;

import com.luoyu.adclear.rules.RuleRegistry;

import io.github.libxposed.api.XposedModule;

/** libxposed 现代 API 入口（API 102），由 META-INF/xposed/java_init.list 声明 */
public class Hook extends XposedModule {

    private String processName;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
        Logger.log("模块已载入，进程=" + processName
                + "，框架=" + getFrameworkName() + " " + getFrameworkVersion()
                + "，API=" + getApiVersion());
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (pkg == null) return;
        AppRule rule = RuleRegistry.forPackage(pkg);
        if (rule == null) return;
        if (!Config.isEnabledInHook(null, pkg)) {
            Logger.log(rule.displayName() + " 开关已关闭，跳过");
            return;
        }
        RuleContext ctx = new RuleContext(this, param.getClassLoader(), pkg, processName);
        Logger.log("载入 " + rule.displayName() + " 规则，进程=" + processName);
        try {
            rule.apply(ctx);
            Logger.log(rule.displayName() + " 规则应用完成");
        } catch (Throwable t) {
            Logger.log(rule.displayName() + " 规则执行失败: " + t);
        }
    }
}
