package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 探针：dump "Fuck for VIP"（me.neko.fckvip）的规则表
 *
 * 目的：那个模块把所有包名/类名都加密了（自定义解密函数 + 字符串表索引），
 *      静态分析拿不到，所以直接在它运行时解密后拦截。
 *
 * 原理：
 *   Hook_Impl.<clinit> 里往 hookMethods Map 塞 (包名, 规则) 对，
 *   在 Map.put 之后把 key 全部打印出来，就能看到它支持哪些 App。
 */
public class FvProbeRule implements AppRule {

    public static final String PKG = "me.neko.fckvip";

    private static final String HOOK_IMPL = "me.neko.fckvip.hook.impl.Hook_Impl";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "FuckForVIP探针";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        Class<?> clz = ctx.findClassOrNull(HOOK_IMPL);
        if (clz == null) {
            ctx.log("探针：找不到 Hook_Impl");
            return;
        }

        // hookMethods 是静态 Map，clinit 执行完后 dump 全部 key
        ctx.after(HOOK_IMPL, "<clinit>", new RuleContext.AfterBody() {
            @Override
            public void run(XC_MethodHook.MethodHookParam param) {
                dumpMap(ctx);
            }
        });

        // 兜底：clinit 可能已经跑过了
        dumpMap(ctx);

        ctx.log("探针：已挂载");
    }

    private void dumpMap(RuleContext ctx) {
        try {
            Class<?> clz = ctx.findClassOrNull(HOOK_IMPL);
            if (clz == null) {
                return;
            }
            java.lang.reflect.Field f = clz.getDeclaredField("hookMethods");
            f.setAccessible(true);
            Object map = f.get(null);
            if (!(map instanceof java.util.Map)) {
                ctx.log("探针：hookMethods 不是 Map");
                return;
            }
            java.util.Map<?, ?> m = (java.util.Map<?, ?>) map;
            ctx.log("========== FuckForVIP 支持的 App 共 " + m.size() + " 个 ==========");
            for (Object k : m.keySet()) {
                ctx.log("APP: " + k);
                if (k instanceof String && ((String) k).contains("douban")) {
                    ctx.log("★ 豆瓣包名: " + k);
                }
            }
        } catch (Throwable t) {
            ctx.log("探针：dump 失败 " + t);
        }
    }
}
