package com.luoyu.adclear.rules;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import de.robv.android.xposed.XC_MethodHook;


/**
 * 携程旅行 ctrip.android.view —— 去广告规则
 *
 * 逆向自 8.97.4（versionCode 2133，9 个 dex，8 万多个类）
 * 注意：携程全量接了美团 Robust 热修（PatchProxy），方法体开头都有一层 proxy 判断，
 *      所以 hook 必须作用在方法本身，不能依赖方法内部的实现细节。
 *
 * 链路：
 *   ctrip.business.splash.CtripSplashActivity   启动页
 *     ├─ prepareSplashAd()   准备开屏广告
 *     └─ goNextStep()/nextStep()  推进到主页（无广告走这里）
 *
 *   ctrip.android.publicproduct.home.business.ad.splash
 *     └─ HomeSplashAdBusPresenter.requestAdView()
 *           → Bus.asyncCallData("adsdk/displaySplashAd")  ← 开屏广告统一入口
 *
 *   ctrip.android.adlib.nativead.manager.t       广告 SDK 总管理器
 *     └─ t0(Context, tb.g, yb.l, boolean)          ← 真正展示广告
 *           ← 调用方 xa.a
 *
 *   ctrip.android.publicproduct.home.business.ad.dialog.HomeAdDialogManager   首页弹窗广告
 *   ctrip.android.publicproduct.home.business.flowview.business.item.adsdk
 *     ├─ HomeFlowAdSdkManager    信息流广告加载
 *     └─ HomeFlowAdSdkWidget     信息流广告卡片渲染
 */
public class CtripRule implements AppRule {

    public static final String PKG = "ctrip.android.view";

    // 启动页
    private static final String SPLASH_ACTIVITY = "ctrip.business.splash.CtripSplashActivity";
    // 首页开屏广告 Presenter
    private static final String SPLASH_PRESENTER =
            "ctrip.android.publicproduct.home.business.ad.splash.HomeSplashAdBusPresenter";
    // 广告 SDK 总管理器（混淆名 t）
    private static final String AD_MANAGER = "ctrip.android.adlib.nativead.manager.t";
    // 广告 SDK 门面（混淆名 xa.a）
    private static final String AD_FACADE = "xa.a";
    // 首页弹窗广告
    private static final String AD_DIALOG =
            "ctrip.android.publicproduct.home.business.ad.dialog.HomeAdDialogManager";
    // 信息流广告
    private static final String FLOW_AD_MANAGER =
            "ctrip.android.publicproduct.home.business.flowview.business.item.adsdk.HomeFlowAdSdkManager";
    private static final String FLOW_AD_WIDGET =
            "ctrip.android.publicproduct.home.business.flowview.business.item.adsdk.HomeFlowAdSdkWidget";

    /** 跳过开屏延时，携程启动链路较重，给足时间避免主页未就绪 */
    private static final long SKIP_DELAY_MS = 800L;

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "携程旅行";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        // 2.6 稳定模式：暂时不注入携程。
        // 携程使用 Robust PatchProxy + 多层异步启动链路，粗粒度替换会导致启动失败。
        // 保留规则注册和自动作用域，待单独定位可安全的展示层入口后再恢复拦截。
        ctx.log("携程规则已进入稳定模式：暂不执行 hook，优先保证正常启动");
    }

    // ------------------------------------------------------------- 开屏广告

    private void hookSplashAd(final RuleContext ctx) {
        // 首页开屏广告请求入口：直接返回，不走 adsdk/displaySplashAd
        ctx.block(SPLASH_PRESENTER, "requestAdView");

        // 启动页：prepareSplashAd 是广告准备流程，拦掉后走原生 goNextStep
        ctx.block(SPLASH_ACTIVITY, "prepareSplashAd");

        // onCreate 正常执行完，延时走原生 goNextStep()（推进到主页）
        ctx.after(SPLASH_ACTIVITY, "onCreate", new RuleContext.AfterBody() {
            @Override
            public void run(XC_MethodHook.MethodHookParam param) {
                scheduleSkip(ctx, (Activity) param.thisObject);
            }
        });
    }

    /** 延时调用 CtripSplashActivity.goNextStep()：原生“无广告 → 主页”路径 */
    private void scheduleSkip(final RuleContext ctx, final Activity activity) {
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (activity.isFinishing()) {
                        return;
                    }
                    ctx.call(activity, "goNextStep");
                    ctx.log("开屏已跳过，走原生 goNextStep()");
                } catch (Throwable t) {
                    ctx.log("跳过开屏失败: " + t);
                }
            }
        }, SKIP_DELAY_MS);
    }

    // --------------------------------------------------------- 广告 SDK 层

    private void hookAdSdk(RuleContext ctx) {
        // t 是广告展示总管理器，t0 是唯一展示入口
        ctx.block(AD_MANAGER, "t0");
        // K0 / a / c / d / f / h / g0 是各类型广告的生命周期入口
        ctx.block(AD_MANAGER, "K0");
        ctx.block(AD_MANAGER, "a");
        ctx.block(AD_MANAGER, "c");
        ctx.block(AD_MANAGER, "d");
        ctx.block(AD_MANAGER, "f");
        ctx.block(AD_MANAGER, "h");
        ctx.block(AD_MANAGER, "g0");

        // 门面类 xa.a 里的广告加载调用（都是 static）
        ctx.block(AD_FACADE, "D");   // (Context, tb.g, yb.c) 加载广告
        ctx.block(AD_FACADE, "f");   // (Context, tb.f, yb.c) 加载并展示
        ctx.block(AD_FACADE, "h");   // (Context, tb.h)   加载
        ctx.block(AD_FACADE, "g");   // (tb.g) 展示
    }

    // ----------------------------------------------------------- 弹窗广告

    private void hookDialogAd(RuleContext ctx) {
        // HomeAdDialogManager 负责首页活动/广告弹窗
        ctx.block(AD_DIALOG, "a");   // 拉取弹窗数据
        ctx.block(AD_DIALOG, "h");   // 展示弹窗
        ctx.block(AD_DIALOG, "f");   // 弹窗回调
        ctx.forceReturn(AD_DIALOG, "g", Boolean.FALSE);  // 是否允许弹窗
    }

    // --------------------------------------------------------- 信息流广告

    private void hookFlowAd(RuleContext ctx) {
        // 信息流广告加载与渲染
        ctx.block(FLOW_AD_MANAGER, "h");   // 获取广告 View
        // Widget 的布局/测量：直接给 0 高度，卡片不占位
        ctx.block(FLOW_AD_WIDGET, "onMeasure");
    }
}
