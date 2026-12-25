package com.luoyu.adclear.rules;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 丰巢管家 com.fcbox.hivebox —— 去开屏广告（4.68 修安装时序与入口判定）
 *
 * 4.56 装后用户反馈丰巢打不开闪退。4.56 三层里最可能肇事的：
 * ① SplashFragment.onCreateView 返回 null + block onViewCreated：
 *    Kotlin viewBinding lateinit 多半在 onCreateView 初始化，观察者
 *    在 onStart 访问 binding 即 UninitializedPropertyAccess 闪退；
 *    且 block() 还会 notifyLoadError 扫 Fragment 字段乱调 onError。
 * ② SplashActivity 400ms 兜底直跳 MainActivity：跳过隐私/登录/
 *    初始化路由，MainActivity 缺前置状态可直接崩。
 * ③ 签名特征面太宽（8 类 × 9 个实体标记 × void/boolean）且同步
 *    notifyLoadError：误伤配置/回调/状态查询方法，或在加载调用
 *    未返回时同步回调失败引发重入、传 null 错误对象被宿主解引用。
 * 另 SdkAdBlocker 会 hook 全局 ClassLoader.loadClass，丰巢无第三
 * 方广告 SDK、梆梆壳解密期没必要背这个面，一并撤掉。
 *
 * 4.57 保启动第一，宁可开屏回来也不能闪退，只留最安全三件：
 * ① 窄拦截：仅 AppAdSdkManager / AdSplashManagerV2 两类中，
 *    未混淆加载名、或参数含 SplashAdClient/SplashParam 的
 *    void 非 suspend 方法，拦下只打日志，绝不回调失败监听器
 *    （无重入、无 null 错误对象）；boolean 方法不拦，防误伤
 *    状态查询。开屏等不到物料走自身倒计时/跳过分支。
 * ② 点原生「跳过」键：SplashActivity onResume 后延时遍历视图
 *    找文本恰为「跳过/跳过N」的 TextView 并 performClick，
 *    走应用自身跳过逻辑，不强制跳主页、不动任务栈；找不到
 *    就什么都不做。每 Activity 只点一次，全程 try/catch。
 * ③ 首页横幅 XBanner 列表过滤（before 钩子，旧有行为）。
 * 撤掉：Fragment 展示层、直跳主页、SdkAdBlocker、AdBean
 * isAd/isDspAd 强制 false（广告 Bean 被当正常内容渲染也有
 * 崩溃面）。壳解密重试保留，但 install 全程 try/catch。
 * 不拦初始化，不碰取件/派件/支付业务。
 */
public class FengChaoRule implements AppRule {

    public static final String PKG = "com.fcbox.hivebox";

    private static final String SPLASH_ACTIVITY =
            "com.fcbox.hivebox.business.splashad.SplashActivity";
    private static final String XBANNER = "com.stx.xhb.androidx.XBanner";

    /** 窄拦截范围：开屏加载管理类 + 热启动预加载 + DSP 直客代理
     *  + 数据源（4.65 在 4.57 两类基础上加一层，仍 void-only
     *  只拦不回调）。SplashActivity 只按确切方法名拦缓存直显
     *  入口 loadPreparedSplashAd，见 installLoadBlocks 特判。 */
    private static final String[] AD_CLASSES = {
            "com.fcbox.hivebox.business.advert.AppAdSdkManager",
            "com.fcbox.hivebox.business.splashad.AdSplashManagerV2",
            "com.fcbox.hivebox.business.advert.splash.SplashAdHotloadObserver",
            "com.fcbox.hivebox.business.splashad.impl.DspSplashAgent",
            "com.fcbox.hivebox.business.advert.splash.SplashDataSourceImpl"};

    /** 参数标记只留开屏专属实体，不含 AdConfigBean 等通用名 */
    private static final String[] PARAM_MARKERS = {
            "SplashAdClient", "SplashParam", "AdSplashParam", "DspAdBean"};

    /** 未混淆加载名（仅 void 非 suspend 时拦） */
    private static final String[] LOAD_NAMES = {
            "loadSplashAd", "safeLoadAd", "loadAds",
            "loadSplashAdInner", "loadAndSelectAdClient",
            "requestHotSplashAd", "showSplashAd", "loadPreparedSplashAd"};

    private static final long[] SKIP_CLICK_STAGES = {300L, 600L, 1000L, 1800L, 3000L, 4500L};

    private final AtomicBoolean installed = new AtomicBoolean(false);
    private final AtomicBoolean loadInstalled = new AtomicBoolean(false);
    private final AtomicBoolean skipInstalled = new AtomicBoolean(false);
    private final AtomicInteger loadBlockCount = new AtomicInteger();
    private final AtomicInteger skipClickCount = new AtomicInteger();
    private final AtomicInteger retries = new AtomicInteger();
    private final java.util.Map<Activity, Boolean> skipClicked =
            Collections.synchronizedMap(new WeakHashMap<Activity, Boolean>());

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
        try {
            install(ctx);
        } catch (Throwable t) {
            ctx.log("丰巢：安装异常已吞 " + t);
        }
        registerRetry(ctx);
        // 首页横幅控件层兜底（库类名/方法名未混淆，跨版本稳定）
        for (String name : new String[]{"setBannerData", "setData"}) {
            try {
                ctx.filterList(XBANNER, name);
            } catch (Throwable ignore) {
            }
        }
        ctx.log("丰巢：保守拦截" + (installed.get() ? "已挂" : "待壳解密重试")
                + " 窄拦截" + loadBlockCount.get() + "入口"
                + " + 点原生跳过键 + 横幅过滤（4.68 保启动）");
    }

    private void install(final RuleContext ctx) {
        if (installed.get()) return;
        // 4.65 修失效点：旧版任一钩子挂上就标记完成，壳解密前
        // 窄拦截没挂上也永不重试。现两层分别记账，都挂上才完成。
        if (!loadInstalled.get()) {
            try {
                int n = installLoadBlocks(ctx);
                if (n > 0) {
                    loadBlockCount.set(n);
                    loadInstalled.set(true);
                }
            } catch (Throwable t) {
                ctx.log("丰巢：加载拦截安装异常已吞 " + t);
            }
        }
        if (!skipInstalled.get()) {
            try {
                if (installSkipClick(ctx) > 0) skipInstalled.set(true);
            } catch (Throwable t) {
                ctx.log("丰巢：跳过键安装异常已吞 " + t);
            }
        }
        if (loadInstalled.get() && skipInstalled.get()) {
            installed.set(true);
            ctx.log("丰巢：拦截安装完成，窄拦截" + loadBlockCount.get()
                    + "入口 + 跳过键已挂");
        }
    }

    /** 壳解密后业务类才可见，生命周期前重试 */
    private void registerRetry(final RuleContext ctx) {
        if (installed.get()) return;
        RuleContext.BeforeBody retry = new RuleContext.BeforeBody() {
            @Override
            public void run(RuleContext.Param param) {
                try {
                    if (installed.get()) return;
                    if (retries.incrementAndGet() > 30) return;
                    Object self = param.thisObject;
                    ClassLoader loader = self != null
                            ? self.getClass().getClassLoader() : ctx.classLoader;
                    install(loader != null ? ctx.withClassLoader(loader) : ctx);
                } catch (Throwable ignore) {
                }
            }
        };
        try {
            ctx.hookAllBefore(android.app.Application.class, "onCreate", retry);
            ctx.hookAllBefore(android.app.Activity.class, "onCreate", retry);
            // onResume 时开屏页已在跑、业务类必已解密可见，是
            // 窄拦截最后的确定挂载点（本轮广告可能已请求，热
            // 启动/下次冷启动生效）；跳过键同点兜底本轮。
            ctx.hookAllBefore(android.app.Activity.class, "onResume", retry);
        } catch (Throwable t) {
            ctx.log("丰巢：重试挂载失败 " + t);
        }
        // 延时有界重试：壳解密时机不确定，生命周期钩子全落空
        // 时靠时间兜底；装上即停，最多三档不常驻轮询。
        for (final long delay : new long[]{800L, 2000L, 4000L}) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!installed.get()) install(ctx);
                    } catch (Throwable ignore) {
                    }
                }
            }, delay);
        }
    }

    // ------------------------------------------------------ 窄加载拦截

    private final AtomicBoolean diagLogged = new AtomicBoolean(false);

    private int installLoadBlocks(final RuleContext ctx) {
        int hooks = 0;
        boolean diag = !diagLogged.get();
        // 缓存物料直显入口：SplashActivity.loadPreparedSplashAd
        // 只按确切名 + void 非 suspend 拦，不碰其它 Activity 方法
        try {
            Class<?> splash = ctx.findClassOrNull(SPLASH_ACTIVITY);
            if (splash != null) {
                for (Method m : splash.getDeclaredMethods()) {
                    if (!"loadPreparedSplashAd".equals(m.getName())) continue;
                    if (!isLoadEntry(m)) continue;
                    if (ctx.hookMethod(m, new RuleContext.Body() {
                        @Override
                        public Object run(RuleContext.Param param) {
                            ctx.log("丰巢：缓存开屏直显已拦 loadPreparedSplashAd");
                            return null;
                        }
                    })) hooks++;
                }
            }
        } catch (Throwable t) {
            ctx.log("丰巢：缓存直显拦截安装异常已吞 " + t);
        }
        for (String className : AD_CLASSES) {
            Class<?> clz = ctx.findClassOrNull(className);
            if (clz == null) {
                if (diag) ctx.log("丰巢诊断：类未找到 " + className);
                continue;
            }
            Method[] methods;
            try {
                methods = clz.getDeclaredMethods();
            } catch (Throwable t) {
                ctx.log("丰巢：枚举方法失败已跳过 " + className + " " + t);
                continue;
            }
            int candidates = 0;
            for (Method m : methods) {
                if (!isLoadEntry(m)) continue;
                candidates++;
                final String desc = className + "." + m.getName();
                if (ctx.hookMethod(m, new RuleContext.Body() {
                    @Override
                    public Object run(RuleContext.Param param) {
                        // 只拦不回调：同步失败回调有重入与 null 错误
                        // 对象解引用风险（4.56 闪退嫌疑），开屏走
                        // 自身倒计时/跳过分支即可
                        ctx.log("丰巢：广告加载已拦 " + desc);
                        return null;
                    }
                })) hooks++;
            }
            if (diag) ctx.log("丰巢诊断：" + className
                    + " 方法" + methods.length + " 候选" + candidates);
        }
        if (diag) diagLogged.set(true);
        if (hooks > 0) ctx.log("丰巢：窄拦截 " + hooks + " 个加载入口");
        return hooks;
    }

    /**
     * 加载入口判定（4.68 修）：4.65 日志实锤窄拦截 0 入口。
     * 根因：丰巢 Kotlin 加载链多为 suspend 函数（带
     * Continuation 参数），旧判定一律拒绝；方法名又已混淆
     * 重映射，未混淆加载名对不上，两条路全堵死。
     * 现判定：参数含开屏实体标记（简单名精确相等，排除
     * ReportSplashParam 等上报参数）即拦，含 suspend——
     * 拦下返回 null，suspend 调用方按无物料/空结果走原生
     * 分支（服务端无广告时同路）。无标记时只拦未混淆加载
     * 名的 void 非 suspend 方法，boolean 状态查询不拦。
     */
    private static boolean isLoadEntry(Method m) {
        int mod = m.getModifiers();
        if (Modifier.isAbstract(mod) || Modifier.isNative(mod)) return false;
        boolean marker = false;
        boolean suspend = false;
        for (Class<?> p : m.getParameterTypes()) {
            String simple = p.getSimpleName();
            if ("Continuation".equals(simple)) suspend = true;
            for (String mk : PARAM_MARKERS) {
                if (mk.equals(simple)) marker = true;
            }
        }
        if (marker) return true;
        if (suspend || m.getReturnType() != void.class) return false;
        for (String name : LOAD_NAMES) {
            if (name.equals(m.getName())) return true;
        }
        return false;
    }

    // ------------------------------------------------------ 点原生跳过键

    private int installSkipClick(final RuleContext ctx) {
        // 全局 Activity.onResume + 运行时确切类名识别：壳解密前
        // SplashActivity 类不可见时直挂会落空（豆瓣同款教训）
        try {
            if (ctx.hookAllAfter(Activity.class, "onResume",
                    new RuleContext.AfterBody() {
                @Override
                public void run(RuleContext.Param param) {
                    try {
                        Object self = param.thisObject;
                        if (self == null) return;
                        if (!SPLASH_ACTIVITY.equals(self.getClass().getName())) return;
                        scheduleSkipClick(ctx, (Activity) self);
                    } catch (Throwable ignore) {
                    }
                }
            })) return 1;
        } catch (Throwable t) {
            ctx.log("丰巢：跳过键挂载异常已吞 " + t);
        }
        return 0;
    }

    private void scheduleSkipClick(final RuleContext ctx, final Activity activity) {
        for (final long delay : SKIP_CLICK_STAGES) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (Boolean.TRUE.equals(skipClicked.get(activity))) return;
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        View root = activity.getWindow() != null
                                ? activity.getWindow().getDecorView() : null;
                        if (root == null) return;
                        View skip = findSkipView(root, 0);
                        if (skip == null) {
                            if (delay == SKIP_CLICK_STAGES[SKIP_CLICK_STAGES.length - 1]) {
                                ctx.log("丰巢：跳过键未找到（末档" + delay
                                        + "ms）累计点中" + skipClickCount.get()
                                        + "次 页内文本: "
                                        + dumpTexts(root, 0, new StringBuilder()));
                            }
                            return;
                        }
                        skipClicked.put(activity, Boolean.TRUE);
                        boolean clicked = skip.performClick();
                        if (clicked) skipClickCount.incrementAndGet();
                        ctx.log("丰巢：已点原生跳过键(" + delay + "ms) clicked="
                                + clicked + " 累计" + skipClickCount.get() + "次");
                    } catch (Throwable t) {
                        ctx.log("丰巢：点跳过键异常已吞 " + t);
                    }
                }
            }, delay);
        }
    }

    /** 找文本/contentDescription 为「跳过/跳过N」的可见 View
     *  （不限 TextView，去空格匹配），限深度防环 */
    private static View findSkipView(View view, int depth) {
        if (view == null || depth > 14) return null;
        if (view.getVisibility() != View.VISIBLE) return null;
        String label = null;
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null) label = text.toString();
        }
        if (label == null && view.getContentDescription() != null) {
            label = view.getContentDescription().toString();
        }
        if (label != null && isSkipText(label.replace(" ", "").trim())) {
            if (view.isClickable()) return view;
            View cur = view;
            for (int i = 0; i < 4; i++) {
                if (!(cur.getParent() instanceof View)) break;
                cur = (View) cur.getParent();
                if (cur.isClickable()) return cur;
            }
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findSkipView(group.getChildAt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isSkipText(String s) {
        // 4.68 放宽：静态包无「跳过」字符串残留，文本可能为
        // 「跳过广告」「5s跳过」「跳过|5」等组合；只在确切
        // 开屏 Activity 内找且只点一次，误伤面可控。
        return s.contains("跳过") && s.length() <= 8;
    }

    /** 跳过键未找到时打一遍开屏页可见文本，凭日志定位真文本 */
    private static String dumpTexts(View view, int depth, StringBuilder sb) {
        if (view == null || depth > 14 || sb.length() > 300) return sb.toString();
        if (view.getVisibility() == View.VISIBLE) {
            CharSequence t = null;
            if (view instanceof TextView) t = ((TextView) view).getText();
            if ((t == null || t.length() == 0)
                    && view.getContentDescription() != null) {
                t = view.getContentDescription();
            }
            if (t != null && t.length() > 0 && t.length() <= 30) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(t);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) {
                dumpTexts(g.getChildAt(i), depth + 1, sb);
            }
        }
        return sb.toString();
    }
}
