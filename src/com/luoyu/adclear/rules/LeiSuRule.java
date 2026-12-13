package com.luoyu.adclear.rules;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 雷速体育 com.leisu.sports 11.2.2 —— 去广告规则
 *
 * 链路（11.2.2 同版包重新逆向，classes9/11 明文 dex）：
 *   SplashAdFragment.m1 → SplashAdHelper.G(int) 组竞价配置
 *     → H(List) 分发各 provider 加载（穿山甲/TopOn/优量汇/美数…）
 *     → o() 竞价结果处理 → h0(MultipleAdObject) 渲染展示
 *   MainFragment.K2(int) → ScreenAdHelper.E() 插屏入口
 *     （E 内先 w() 清理旧状态，再分发 provider；n() 为竞价结果）
 *   DetailAdHelper.i0(MultipleAdObject) 详情页原生广告卡片挂载
 *
 * 旧版 bug（用户实测：看球中途退出去再进不去，要划掉后台重开）：
 *   旧规则拦 o() 竞价结果后固定延时 1.2s 无条件调 n1() 跳过，
 *   用户在这 1.2s 内退后台时，n1() 在暂停状态 finish 启动页并跳转，
 *   任务栈被弄空但进程还活着，再点图标只回到空任务。
 *   另外旧规则还拦了 ScreenAdHelper 的 w() 清理、n() 结果处理等
 *   状态机方法，单字母方法名全拦容易误伤。
 *
 * 本版收窄：
 *   - 开屏只拦加载入口 G(int)，竞价根本不发起；h0 渲染兜底保留。
 *     o()/m0 结果与收尾回调全部放行，不动状态机。
 *   - 跳过走原生 n1()，但加守卫：同一 Activity 只跳一次；
 *     只有 Activity 未 finishing/destroyed 且 Fragment 已 resumed
 *     才执行，退后台时有界重试等它回来，绝不在暂停状态跳转。
 *   - 插屏只拦入口 E()；w() 清理、n() 结果、provider 加载
 *     o/q/s 全部放行（E 不进，它们自然不会被调用）；
 *     MainFragment.K2 不再拦（它只是转调 E）。
 *   - 绝不用 finish() 代替原生“跳过”；绝不清空 provider 列表。
 */
public class LeiSuRule implements AppRule {

    public static final String PKG = "com.leisu.sports";

    private static final String SPLASH_HELPER = "com.leisu.sports.ad.helper.SplashAdHelper";
    private static final String SCREEN_HELPER = "com.leisu.sports.ad.helper.ScreenAdHelper";
    private static final String DETAIL_HELPER = "com.leisu.sports.ad.helper.DetailAdHelper";

    /** 跳过开屏延时，太快会赶在初始化前跳转 */
    private static final long SKIP_DELAY_MS = 1200L;
    /** 退后台/未 resumed 时的重试间隔与上限（有界，不无限挂着） */
    private static final long SKIP_RETRY_MS = 500L;
    private static final int SKIP_MAX_TRIES = 40;

    /** 已安排/已执行跳过的启动页，防重复 n1() 把主页也 finish 掉 */
    private static final Set<Activity> SKIP_SCHEDULED =
            Collections.synchronizedSet(
                    Collections.newSetFromMap(new WeakHashMap<Activity, Boolean>()));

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
        // 开屏加载入口：组竞价配置并分发 provider，拦在这里广告根本不加载。
        // 旧版拦的是 o() 竞价结果，广告已经加载完才处理，状态机更脆。
        ctx.hook(SPLASH_HELPER, "G", new RuleContext.Body() {
            @Override
            public Object run(RuleContext.Param param) {
                ctx.log("开屏广告加载入口已拦截");
                scheduleSkip(ctx, param.thisObject);
                return null;
            }
        });

        // 渲染兜底：万一有缓存广告绕过加载直接展示，h0 返回 false 不渲染。
        ctx.block(SPLASH_HELPER, "h0");
    }

    /**
     * 走原生 n1() 跳过分支：内部会标记广告结束、切 MainFragment、最后 finish 启动页。
     * 守卫：同一 Activity 只安排一次；执行时必须处于 resumed 状态，
     * 用户退后台就等他回来再跳，绝不在暂停状态 finish/跳转（旧版 bug）。
     */
    private void scheduleSkip(final RuleContext ctx, Object helper) {
        Object act = ctx.getField(helper, "a");
        if (!(act instanceof Activity)) {
            ctx.log("跳过开屏：拿不到 Activity，放弃");
            return;
        }
        final Activity activity = (Activity) act;
        if (!SKIP_SCHEDULED.add(activity)) {
            return;
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(new Runnable() {
            private int tries;

            @Override
            public void run() {
                try {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        return;
                    }
                    if (!activity.getClass().getName().endsWith("SplashActivity")) {
                        return;
                    }
                    Object frag = findSplashFragment(ctx, activity);
                    Object resumed = frag == null ? null : ctx.call(frag, "isResumed");
                    if (!Boolean.TRUE.equals(resumed)) {
                        // 还在后台/未恢复：等用户回来再跳，不在暂停状态动任务栈
                        if (++tries <= SKIP_MAX_TRIES) {
                            handler.postDelayed(this, SKIP_RETRY_MS);
                        } else {
                            ctx.log("跳过开屏：长时间未恢复，放弃");
                        }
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
        // 只断插屏入口 E()：它先清理旧状态再分发 provider 加载。
        // w() 清理、n() 竞价结果、o/q/s provider 加载全部放行，
        // 避免旧状态残留导致热启动卡住；E 不进，它们自然不会被调用。
        ctx.block(SCREEN_HELPER, "E");
    }

    // ------------------------------------------------------------- 详情广告

    private void hookDetail(RuleContext ctx) {
        // i0(MultipleAdObject) 是原生广告卡片挂载入口
        ctx.forceReturn(DETAIL_HELPER, "i0", Boolean.FALSE);
    }
}
