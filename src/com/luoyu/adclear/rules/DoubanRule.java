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
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 豆瓣 com.douban.frodo —— 去开屏广告（4.58 接入，4.61 保守回退）
 *
 * 用户 7.137.0 开屏广告（每日福利，跳过4）。样本 7.139.0
 * （versionCode 368，应用宝 CDN，MD5 与下载页一致）实测：
 * 网易易盾加固（Application=com.netease.nis.wrapper.MyApplication，
 * SplashActivity/SplashAdFragment 类体抽取、运行期解密），20 个 dex。
 *
 * 旧规则（4.17 写、一直未注册）为什么不能直接启用：
 * ① 聚合门面 f33.q 与开屏控制 kua.f/c 是混淆名，7.139.0 已
 *    重映射：f33 只剩 Map 字段 + a/b(String)，kua 变成
 *    SlideMenuView 的 Runnable，旧钩子全落空、还可能误伤。
 * ② 第三方 SDK 只列了穿山甲/优量汇/华为，漏了京东联盟
 *    （com.jd.ad.sdk 在包，JADSplash/JADNative 均有定义）。
 *
 * 现行链（静态确认）：开屏请求最终汇到未混淆的
 * com.douban.ad.AdDataManager 两个入口（类名/监听器接口名稳定）：
 *   H(Map, DoubanRequestAdListener, List)  广告请求提交
 *   W(Map, DoubanSplashBidListener)        开屏竞价
 * 明文 dex 内 H/W 调用点仅 classes7 内部 2 处，外部调用方在
 * 易盾抽取的 SplashAdFragment 等类里——正说明打总闸比追调用方稳。
 * 监听器接口实测：DoubanSplashBidListener.j()（无广告）/
 * d(SplashBid)；DoubanRequestAdListener.a(DoubanAds,int,int) /
 * q(DoubanAds,int) / f(long,DoubanAds)。
 *
 * 4.61 保守回退（保启动第一）：4.59 展示层拦后卡开屏，
 * 4.60 加 6 秒 finish 兜底后用户报用着用着自动退出——
 * 嫌疑排序：① finish 兜底误判（时序/类名）把正常页面关掉；
 * ② 跳过键多档重复点击误触；③ 全局 onResume 含 Splash
 * 类名识别误伤其它页面。故撤展示层、撤 finish、撤 SDK 层，
 * 只留总闸请求拦截+无广告回调+确切开屏页跳过键只点一次。
 * 宁可缓存开屏广告回来，也不能闪退/卡死/自动退出。
 * 易盾壳时序：总闸未挂上时 Application/Activity onCreate 前重试。
 */
public class DoubanRule implements AppRule {

    public static final String PKG = "com.douban.frodo";

    private static final String AD_DATA_MANAGER = "com.douban.ad.AdDataManager";
    private static final String BID_LISTENER =
            "com.douban.ad.DoubanSplashBidListener";
    private static final String REQUEST_LISTENER =
            "com.douban.ad.DoubanRequestAdListener";
    private static final String[] SPLASH_ACTIVITIES = {
            "com.douban.frodo.activity.SplashActivity",
            "com.douban.frodo.splash.SplashActivityHot"};

    private static final long[] SKIP_CLICK_STAGES =
            {200L, 500L, 1000L, 1800L, 3000L};

    private final AtomicBoolean gateInstalled = new AtomicBoolean(false);
    private final AtomicInteger gateRetries = new AtomicInteger();
    private final java.util.Map<Activity, Boolean> skipClicked =
            Collections.synchronizedMap(new WeakHashMap<Activity, Boolean>());

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "豆瓣";
    }

    @Override
    public void apply(final RuleContext ctx) {
        installGate(ctx);
        registerGateRetry(ctx);
        // 4.59: 易盾抽取的 SplashActivity 类在注入时不可见，4.58 按类名
        // 直挂 onResume 全落空（日志跳过键兜底 0/2）。改挂全局
        // Activity.onResume，运行时按类名识别开屏页再点跳过键。
        boolean skip = installGlobalSkipClick(ctx);
        ctx.log("豆瓣：保守版 总闸" + (gateInstalled.get() ? "已挂" : "待重试")
                + " + 跳过键(确切开屏页只点一次)" + (skip ? "已挂" : "失败")
                + "，无展示层/finish/SDK层");
    }

    // ---------------------------------------------------------- 聚合总闸

    /**
     * 按签名特征定位 AdDataManager 请求入口：
     * void 返回、参数含 Map、且含开屏竞价/广告请求监听器接口。
     * 7.139.0 实测命中 H(Map,DoubanRequestAdListener,List) 与
     * W(Map,DoubanSplashBidListener) 两处，全类无其它同特征方法。
     */
    private void installGate(final RuleContext ctx) {
        if (gateInstalled.get()) return;
        Class<?> clz;
        try {
            clz = ctx.findClassOrNull(AD_DATA_MANAGER);
        } catch (Throwable t) {
            return;
        }
        if (clz == null) return;
        int n = 0;
        Method[] methods;
        try {
            methods = clz.getDeclaredMethods();
        } catch (Throwable t) {
            ctx.log("豆瓣：枚举 AdDataManager 方法失败已跳过 " + t);
            return;
        }
        for (final Method m : methods) {
            if (m.getReturnType() != void.class) continue;
            if (Modifier.isAbstract(m.getModifiers())
                    || Modifier.isNative(m.getModifiers())) continue;
            Class<?>[] pt = m.getParameterTypes();
            boolean hasMap = false;
            boolean hasListener = false;
            for (Class<?> p : pt) {
                if (Map.class.isAssignableFrom(p)) hasMap = true;
                String pn = p.getName();
                if (BID_LISTENER.equals(pn) || REQUEST_LISTENER.equals(pn)) {
                    hasListener = true;
                }
            }
            if (!hasMap || !hasListener) continue;
            boolean ok = ctx.hookBeforeExact(AD_DATA_MANAGER, m.getName(), pt,
                    new RuleContext.BeforeBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            param.setResult(null);
                            ctx.log("豆瓣：拦下广告请求 AdDataManager."
                                    + m.getName());
                            notifyNoAdAsync(ctx, param.args);
                        }
                    });
            if (ok) {
                n++;
                ctx.log("豆瓣：总闸已挂 AdDataManager." + m.getName());
            }
        }
        if (n > 0) gateInstalled.set(true);
    }

    /** 易盾壳解密后类才可见时，在 Application/Activity onCreate 前重试 */
    private void registerGateRetry(final RuleContext ctx) {
        if (gateInstalled.get()) return;
        RuleContext.BeforeBody retry = new RuleContext.BeforeBody() {
            @Override
            public void run(RuleContext.Param param) {
                if (gateInstalled.get()) return;
                if (gateRetries.incrementAndGet() > 30) return;
                Object self = param.thisObject;
                ClassLoader loader = self != null
                        ? self.getClass().getClassLoader() : ctx.classLoader;
                RuleContext c = loader != null
                        ? ctx.withClassLoader(loader) : ctx;
                installGate(c);
            }
        };
        try {
            ctx.hookAllBefore(android.app.Application.class, "onCreate", retry);
            ctx.hookAllBefore(android.app.Activity.class, "onCreate", retry);
        } catch (Throwable t) {
            ctx.log("豆瓣：总闸重试挂载失败 " + t);
        }
    }

    /**
     * 主线程异步回调无广告，避免加载调用未返回时同步重入。
     * 竞价监听 j()；请求监听 a(null,0,0)，失败退 q(null,0)。
     */
    private void notifyNoAdAsync(final RuleContext ctx, Object[] args) {
        if (args == null) return;
        for (final Object arg : args) {
            if (arg == null) continue;
            final boolean bid = isInstance(arg, BID_LISTENER);
            final boolean req = !bid && isInstance(arg, REQUEST_LISTENER);
            if (!bid && !req) continue;
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    boolean ok;
                    if (bid) {
                        ok = invoke(arg, "j");
                        ctx.log("豆瓣：竞价 listener.j() 无广告回调"
                                + (ok ? "已触发" : "未触发"));
                    } else {
                        ok = invoke(arg, "a", null, 0, 0);
                        if (!ok) ok = invoke(arg, "q", null, 0);
                        ctx.log("豆瓣：请求 listener 无广告回调"
                                + (ok ? "已触发" : "未触发"));
                    }
                }
            });
        }
    }

    private static boolean invoke(Object target, String name, Object... args) {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!name.equals(m.getName())) continue;
                if (m.getParameterTypes().length != args.length) continue;
                try {
                    m.setAccessible(true);
                    m.invoke(target, args);
                    return true;
                } catch (Throwable t) {
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean isInstance(Object o, String className) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            if (className.equals(c.getName())) return true;
            for (Class<?> itf : c.getInterfaces()) {
                if (className.equals(itf.getName())) return true;
                for (Class<?> parent : itf.getInterfaces()) {
                    if (className.equals(parent.getName())) return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------ 点原生跳过键

    private boolean installGlobalSkipClick(final RuleContext ctx) {
        try {
            return ctx.hookAllAfter(android.app.Activity.class, "onResume",
                    new RuleContext.AfterBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            try {
                                Activity a = (Activity) param.thisObject;
                                String cn = a.getClass().getName();
                                boolean splash = false;
                                for (String s : SPLASH_ACTIVITIES) {
                                    if (s.equals(cn)) splash = true;
                                }
                                // 4.61: 只认确切开屏 Activity，含 Splash
                                // 的其它页面一律不碰，防误伤自动退出
                                if (splash) {
                                    scheduleSkipClick(ctx, a);
                                }
                            } catch (Throwable ignore) {
                            }
                        }
                    });
        } catch (Throwable t) {
            ctx.log("豆瓣：跳过键全局挂载异常已吞 " + t);
            return false;
        }
    }

    private void scheduleSkipClick(final RuleContext ctx,
                                   final Activity activity) {
        for (final long delay : SKIP_CLICK_STAGES) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        View root = activity.getWindow() != null
                                ? activity.getWindow().getDecorView() : null;
                        if (root == null) return;
                        View skip = findSkipView(root, 0);
                        if (skip == null) return;
                        // 4.61: 每 Activity 只点一次，防多档重复点击误触
                        if (Boolean.TRUE.equals(skipClicked.get(activity))) {
                            return;
                        }
                        skipClicked.put(activity, Boolean.TRUE);
                        boolean clicked = skip.performClick();
                        ctx.log("豆瓣：已点原生跳过键(" + delay
                                + "ms) clicked=" + clicked);
                    } catch (Throwable t) {
                        ctx.log("豆瓣：点跳过键异常已吞 " + t);
                    }
                }
            }, delay);
        }
    }

    /**
     * 跳过键查找：遍历所有 View 类型，文本或 contentDescription
     * 包含「跳过」（去空格后，如「跳过 4」）即候选；自身不可点
     * 则向上找可点祖先（限 4 层），都不可点也返回自身试 performClick。
     */
    private static View findSkipView(View view, int depth) {
        if (view == null || depth > 16) return null;
        if (view.getVisibility() != View.VISIBLE) return null;
        String text = null;
        if (view instanceof TextView) {
            CharSequence t = ((TextView) view).getText();
            if (t != null) text = t.toString();
        }
        if (text == null && view.getContentDescription() != null) {
            text = view.getContentDescription().toString();
        }
        if (text != null && text.replace(" ", "").contains("跳过")) {
            View v = view;
            for (int i = 0; i < 4 && v != null; i++) {
                if (v.isClickable()) return v;
                v = v.getParent() instanceof View
                        ? (View) v.getParent() : null;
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
}
