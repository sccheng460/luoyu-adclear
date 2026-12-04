package com.luoyu.adclear.rules;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import de.robv.android.xposed.XC_MethodHook;

import java.util.List;


/**
 * 雷速体育 com.leisu.sports —— 去广告规则
 *
 * 链路（来自 11.2.2 逆向）：
 *   SplashActivity → SplashAdFragment → SplashAdHelper(竞价) → 穿山甲/TopOn/优量汇...
 *   MainFragment.K2() → ScreenAdHelper(插屏)
 *   DetailAdHelper.i0() → 详情页原生广告卡片
 *
 * 设计原则：只断“广告请求”，不破坏页面状态机。
 *   - 绝不用 finish() 代替原生“跳过”，否则会无主页可进 → 闪退
 *   - 绝不清空 AdManager 的 provider 列表，否则 r(int) 返 0 走异常分支 → 闪退
 */
public class LeiSuRule implements AppRule {

    public static final String PKG = "com.leisu.sports";

    private static final String SPLASH_HELPER = "com.leisu.sports.ad.helper.SplashAdHelper";
    private static final String SPLASH_FRAGMENT = "com.leisu.sports.ui.splash.SplashAdFragment";
    private static final String SCREEN_HELPER = "com.leisu.sports.ad.helper.ScreenAdHelper";
    private static final String DETAIL_HELPER = "com.leisu.sports.ad.helper.DetailAdHelper";
    private static final String MAIN_FRAGMENT = "com.leisu.sports.ui.main.MainFragment";

    /** 跳过开屏延时，太快会赶在初始化前跳转 */
    private static final long SKIP_DELAY_MS = 1200L;

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "雷速体育";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        hookSplash(ctx);
        hookScreen(ctx);
        hookDetail(ctx);
    }

    // ------------------------------------------------------------- 开屏

    private void hookSplash(final RuleContext ctx) {
        // 唯一的开屏加载入口：不再向任何 provider 竞价
        ctx.hook(SPLASH_HELPER, "o", new RuleContext.Body() {
            @Override
            public Object run(XC_MethodHook.MethodHookParam param) {
                ctx.log("开屏广告请求已拦截");
                scheduleSkip(ctx, param.thisObject);
                return null;
            }
        });

        // 竞价完成后的收尾回调，同样不做事
        ctx.doNothing(SPLASH_HELPER, "m0");
        ctx.block(SPLASH_HELPER, "h0");
    }

    /**
     * 走原生 n1() 跳过分支：内部会标记广告结束、切 MainFragment、最后 finish 启动页。
     * 这条路径和用户手点“跳过”完全一致，不会出现无主页可进的闪退。
     */
    private void scheduleSkip(final RuleContext ctx, Object helper) {
        Object act = ctx.getField(helper, "a");
        if (!(act instanceof Activity)) {
            ctx.log("跳过开屏：拿不到 Activity，放弃");
            return;
        }
        final Activity activity = (Activity) act;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!activity.getClass().getName().endsWith("SplashActivity")) {
                        return;
                    }
                    Object frag = findSplashFragment(ctx, activity);
                    if (frag == null) {
                        ctx.log("跳过开屏：未找到 SplashAdFragment");
                        return;
                    }
                    ctx.call(frag, "n1");
                    ctx.log("已跳过开屏，进入主页");
                } catch (Throwable t) {
                    ctx.log("跳过开屏失败: " + t);
                }
            }
        }, SKIP_DELAY_MS);
    }

    private Object findSplashFragment(RuleContext ctx, Activity activity) {
        Object fm = ctx.call(activity, "getSupportFragmentManager");
        if (fm == null) {
            return null;
        }
        Object frags = ctx.call(fm, "getFragments");
        if (frags instanceof List) {
            for (Object f : (List<?>) frags) {
                if (f != null && f.getClass().getName().endsWith("SplashAdFragment")) {
                    return f;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------- 插屏

    private void hookScreen(RuleContext ctx) {
        // 只断加载入口，不动展示与回调，保持原有状态机
        String[] loaders = {"E", "o", "q", "s", "n", "w"};
        for (String m : loaders) {
            ctx.block(SCREEN_HELPER, m);
        }
        // 不再创建插屏 helper 实例
        ctx.doNothing(MAIN_FRAGMENT, "K2");
    }

    // ------------------------------------------------------------- 详情广告

    private void hookDetail(RuleContext ctx) {
        // i0(MultipleAdObject) 是原生广告卡片挂载入口
        ctx.forceReturn(DETAIL_HELPER, "i0", Boolean.FALSE);
    }
}
