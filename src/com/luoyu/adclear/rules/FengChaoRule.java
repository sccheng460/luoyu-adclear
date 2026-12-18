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
 * 丰巢管家 com.fcbox.hivebox —— 去开屏广告（4.57 保守修复）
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

    /** 窄拦截范围：只剩两个开屏加载管理类 */
    private static final String[] AD_CLASSES = {
            "com.fcbox.hivebox.business.advert.AppAdSdkManager",
            "com.fcbox.hivebox.business.splashad.AdSplashManagerV2"};

    /** 参数标记收窄到开屏专属实体，去掉 AdConfigBean 等通用名 */
    private static final String[] PARAM_MARKERS = {
            "SplashAdClient", "SplashParam"};

    /** 未混淆加载名（仅 void 非 suspend 时拦） */
    private static final String[] LOAD_NAMES = {
            "loadSplashAd", "safeLoadAd", "loadAds",
            "loadSplashAdInner", "loadAndSelectAdClient",
            "requestHotSplashAd", "showSplashAd"};

    private static final long[] SKIP_CLICK_STAGES = {800L, 2000L, 3500L};

    private final AtomicBoolean installed = new AtomicBoolean(false);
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
                + " + 点原生跳过键 + 横幅过滤（4.57 保启动）");
    }

    private void install(final RuleContext ctx) {
        if (installed.get()) return;
        int hooks = 0;
        try {
            hooks += installLoadBlocks(ctx);
        } catch (Throwable t) {
            ctx.log("丰巢：加载拦截安装异常已吞 " + t);
        }
        try {
            hooks += installSkipClick(ctx);
        } catch (Throwable t) {
            ctx.log("丰巢：跳过键安装异常已吞 " + t);
        }
        if (hooks > 0) {
            installed.set(true);
            ctx.log("丰巢：拦截安装完成，共 " + hooks + " 个钩子");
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
        } catch (Throwable t) {
            ctx.log("丰巢：重试挂载失败 " + t);
        }
    }

    // ------------------------------------------------------ 窄加载拦截

    private int installLoadBlocks(final RuleContext ctx) {
        int hooks = 0;
        for (String className : AD_CLASSES) {
            Class<?> clz = ctx.findClassOrNull(className);
            if (clz == null) continue;
            Method[] methods;
            try {
                methods = clz.getDeclaredMethods();
            } catch (Throwable t) {
                ctx.log("丰巢：枚举方法失败已跳过 " + className + " " + t);
                continue;
            }
            for (Method m : methods) {
                if (!isLoadEntry(m)) continue;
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
        }
        if (hooks > 0) ctx.log("丰巢：窄拦截 " + hooks + " 个加载入口");
        return hooks;
    }

    /**
     * 加载入口判定（保守版）：非抽象/非 native、非 suspend、
     * 只拦 void（boolean 多为状态查询，误伤面大），且参数含
     * 开屏实体类型或方法名是未混淆加载名。
     */
    private static boolean isLoadEntry(Method m) {
        int mod = m.getModifiers();
        if (Modifier.isAbstract(mod) || Modifier.isNative(mod)) return false;
        if (m.getReturnType() != void.class) return false;
        boolean marker = false;
        for (Class<?> p : m.getParameterTypes()) {
            String n = p.getName();
            if (n.endsWith("Continuation")) return false;
            for (String mk : PARAM_MARKERS) {
                if (n.contains(mk)) marker = true;
            }
        }
        if (marker) return true;
        for (String name : LOAD_NAMES) {
            if (name.equals(m.getName())) return true;
        }
        return false;
    }

    // ------------------------------------------------------ 点原生跳过键

    private int installSkipClick(final RuleContext ctx) {
        if (ctx.after(SPLASH_ACTIVITY, "onResume", new RuleContext.AfterBody() {
            @Override
            public void run(RuleContext.Param param) {
                try {
                    scheduleSkipClick(ctx, (Activity) param.thisObject);
                } catch (Throwable ignore) {
                }
            }
        })) return 1;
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
                        if (skip == null) return;
                        skipClicked.put(activity, Boolean.TRUE);
                        boolean clicked = skip.performClick();
                        ctx.log("丰巢：已点原生跳过键(" + delay + "ms) clicked="
                                + clicked);
                    } catch (Throwable t) {
                        ctx.log("丰巢：点跳过键异常已吞 " + t);
                    }
                }
            }, delay);
        }
    }

    /** 找文本恰为「跳过」或「跳过+数字」的可见 TextView，限深度防环 */
    private static View findSkipView(View view, int depth) {
        if (view == null || depth > 12) return null;
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null && isSkipText(text.toString().trim())) {
                // 优先点可点击的自身或父级，点不动再退回 TextView
                if (view.isClickable()) return view;
                View parent = view.getParent() instanceof View
                        ? (View) view.getParent() : null;
                if (parent != null && parent.isClickable()) return parent;
                return view;
            }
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
        if ("跳过".equals(s)) return true;
        if (s.startsWith("跳过") && s.length() <= 6) {
            for (int i = 2; i < s.length(); i++) {
                char c = s.charAt(i);
                if (!Character.isDigit(c) && c != 's' && c != 'S') return false;
            }
            return true;
        }
        return false;
    }
}
