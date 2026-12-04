package com.luoyu.adclear.rules;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import de.robv.android.xposed.XC_MethodHook;


/**
 * 丰巢管家 com.fcbox.hivebox —— 去广告规则
 *
 * 链路（从 5.99.0 逆向得到）：
 *   business.splashad.SplashActivity      开屏页
 *     └─ AppAdvertModel                   广告数据（服务端下发）
 *     └─ AppAdSdkManager.l()              聚合 SDK 竞价加载（穿山甲/GDT/Kwad…）
 *     └─ e0()                             无广告 → 跳主页（原生路径，安全）
 *   business.advert.splash.SplashFragment 开屏广告展示层
 *   business.main.observer.MainPopupObserver  主页弹窗 / 插屏广告
 *   business.advert.home.PopupAdWindow     首页弹窗广告窗口
 *   business.home.AdViewModel.E()          首页 Banner 广告请求
 *
 * 原则：只断“广告请求 + 广告窗口创建”，不破坏启动流程；
 *      跳主页优先复用其原生 e0()，而不是直接 finish。
 */
public class FengChaoRule implements AppRule {

    public static final String PKG = "com.fcbox.hivebox";

    private static final String SPLASH_ACTIVITY = "com.fcbox.hivebox.business.splashad.SplashActivity";
    private static final String SPLASH_FRAGMENT = "com.fcbox.hivebox.business.advert.splash.SplashFragment";
    private static final String AD_SDK_MANAGER = "com.fcbox.hivebox.business.advert.AppAdSdkManager";
    private static final String AD_VERT_MODEL = "com.fcbox.hivebox.business.splashad.AppAdvertModel";
    private static final String POPUP_OBSERVER = "com.fcbox.hivebox.business.main.observer.MainPopupObserver";
    private static final String POPUP_WINDOW = "com.fcbox.hivebox.business.advert.home.PopupAdWindow";
    private static final String HOME_AD_VM = "com.fcbox.hivebox.business.home.AdViewModel";
    private static final String BANNER_CTRL = "com.fcbox.hivebox.business.home.banner.HomeBannerAdController";
    private static final String HOME_FRAGMENT = "com.fcbox.hivebox.business.home.HomeFragment";
    private static final String XBANNER = "com.stx.xhb.androidx.XBanner";
    private static final String AD_BEAN = "com.fcbox.hivebox.business.home.entity.AdBean";
    private static final String SENSOR_HOOK = "com.fcbox.hivebox.business.advert.hook.HookSensorMonitor";

    /** 跳过开屏延时：太短会赶在主流程初始化前跳转 */
    /** 多段跳过：广告页刚出现就顶掉，而不是等它播完 */
    private static final long[] SKIP_STAGES = {120L, 500L, 1500L};

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "丰巢管家";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        hookSplash(ctx);
        hookPopup(ctx);
        hookBanner(ctx);
        hookShake(ctx);
    }

    // -------------------------------------------------------------- 开屏

    private void hookSplash(final RuleContext ctx) {
        // ① 聚合 SDK 的三个加载入口全部断掉：
        //    l(List, listener, timeout, callback)  = 开屏竞价加载
        //    n(SplashAdClient, ...)                = 单个客户端加载
        //    m(InterstitialAdClient, ...)          = 插屏加载
        ctx.block(AD_SDK_MANAGER, "l");
        ctx.block(AD_SDK_MANAGER, "n");
        ctx.block(AD_SDK_MANAGER, "m");
        // 初始化也不做，省掉 SDK 启动开销
        ctx.block(AD_SDK_MANAGER, "h");
        ctx.block(AD_SDK_MANAGER, "i");
        // k(String) 查询某 SDK 是否初始化成功；恒 false 后竞价层会跳过所有渠道
        ctx.forceReturn(AD_SDK_MANAGER, "k", Boolean.FALSE);

        // ② 服务端广告数据残留清掉，避免“有广告位没内容”的空白页
        ctx.block(AD_VERT_MODEL, "A");      // 请求开屏广告数据
        ctx.block(AD_VERT_MODEL, "J");      // 拉取广告配置

        // ③ 开屏展示 Fragment 的对外入口直接返回，不再创建广告 View
        ctx.block(SPLASH_FRAGMENT, "getLayoutId");

        // ④ 开屏页：onCreate 正常执行完，再延时走原生 e0()（无广告 → 进主页 → finish）
        ctx.after(SPLASH_ACTIVITY, "onCreate", new RuleContext.AfterBody() {
            @Override
            public void run(XC_MethodHook.MethodHookParam param) {
                scheduleSkip(ctx, (Activity) param.thisObject);
            }
        });
        // onResume 也补一刀：从后台回前台时如果又拉起广告页，同样顶掉
        ctx.after(SPLASH_ACTIVITY, "onResume", new RuleContext.AfterBody() {
            @Override
            public void run(XC_MethodHook.MethodHookParam param) {
                scheduleSkip(ctx, (Activity) param.thisObject);
            }
        });
    }

    /** 多段延时调用 SplashActivity.e0()：原生「无广告 → 进主页 → finish」路径 */
    private void scheduleSkip(final RuleContext ctx, final Activity activity) {
        for (final long delay : SKIP_STAGES) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activity.isFinishing()) {
                            return;
                        }
                        ctx.call(activity, "e0");
                        ctx.log("开屏跳过尝试(" + delay + "ms)");
                    } catch (Throwable t) {
                        ctx.log("跳过开屏失败: " + t);
                    }
                }
            }, delay);
        }
    }

    // -------------------------------------------------------- 主页弹窗广告

    private void hookPopup(RuleContext ctx) {
        // 弹窗窗口不给创建
        ctx.block(POPUP_WINDOW, "b");     // 显示弹窗
        ctx.block(POPUP_WINDOW, "f");     // 展示广告内容
        ctx.block(POPUP_WINDOW, "k");     // 关闭/销毁

        // 观察者里所有“弹广告”的入口
        ctx.block(POPUP_OBSERVER, "R");   // 展示弹窗广告（DspAdBean）
        ctx.block(POPUP_OBSERVER, "F");   // 插屏结果处理
        ctx.block(POPUP_OBSERVER, "E");   // 弹窗调度
        ctx.block(POPUP_OBSERVER, "M");   // 弹窗队列推进
        ctx.block(POPUP_OBSERVER, "N");
        ctx.block(POPUP_OBSERVER, "O");
        ctx.block(POPUP_OBSERVER, "S");
        ctx.block(POPUP_OBSERVER, "X");
        ctx.block(POPUP_OBSERVER, "Z");
        ctx.block(POPUP_OBSERVER, "b0");
        ctx.block(POPUP_OBSERVER, "c0");
    }

    // -------------------------------------------------------- 首页 Banner

    private void hookBanner(RuleContext ctx) {
        // ---- 数据层：不让 Banner 广告数据产生 ----
        // E(AppCompatActivity) = 请求 getBannerAdvert 接口
        ctx.block(HOME_AD_VM, "E");
        // K(...) 解析 banner 数据
        ctx.block(HOME_AD_VM, "K");
        ctx.block(HOME_AD_VM, "H");
        // bannerData 返回空列表（不是 null，避免观察者 NPE）
        ctx.forceReturn(HOME_AD_VM, "F", new java.util.ArrayList<Object>());

        // ---- 渲染层：首页顶部那条横幅真正的渲染入口 ----
        // HomeBannerAdController.J(List, adapter) 收到广告列表后渲染到 XBanner
        ctx.block(BANNER_CTRL, "J");
        // R() = 真正调用 XBanner.setBannerData 渲染
        ctx.block(BANNER_CTRL, "R");
        // S() = 渲染后的收尾（点击/曝光上报）
        ctx.block(BANNER_CTRL, "S");
        // P() = 真实广告就绪后移除兜底图，广告没了就不该走
        ctx.block(BANNER_CTRL, "P");
        // 轮播定时器
        ctx.block(BANNER_CTRL, "N");
        ctx.block(BANNER_CTRL, "O");

        // HomeFragment.n0(AdBean) = 单个广告条目落到首页
        ctx.block(HOME_FRAGMENT, "n0");

        // ---- 控件层兜底：所有来源最终都要走 XBanner.setBannerData ----
        // 过滤掉列表里的广告条目后再交给原方法，避免整页空白
        for (String name : new String[]{"setBannerData", "setData"}) {
            ctx.filterList(XBANNER, name);
        }
        // 广告条目本身：isDspAd / isYoYoAd 恒 false，业务判断会把它们当普通内容跳过
        ctx.forceReturn(AD_BEAN, "isDspAd", Boolean.FALSE);
        ctx.forceReturn(AD_BEAN, "isYoYoAd", Boolean.FALSE);
        ctx.forceReturn(AD_BEAN, "isAd", Boolean.FALSE);
    }

    // -------------------------------------------------------- 摇一摇跳转

    private void hookShake(RuleContext ctx) {
        // 开屏/主页的摇一摇传感器监听，关闭后不会误触跳转广告落地页
        ctx.forceReturn(SENSOR_HOOK, "a", Boolean.FALSE);
    }
}
