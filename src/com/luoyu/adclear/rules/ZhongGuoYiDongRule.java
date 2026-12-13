package com.luoyu.adclear.rules;

// 已停用（2026-12-13）：中国移动带反注入，模块注入后进程自杀闪退
// （exit_self signal 9），用户决定放弃该 App。本类保留源码但不在
// RuleRegistry 注册、不在 scope.list 推荐作用域，模块不再注入它。

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 中国移动 com.greenpoint.android.mc10086.activity 12.5.9（125902）—— 去开屏广告
 *
 * 梆加固（SecNeo，com.secneo.apkwrapper.AW，壳 dex 仅 21KB），
 * 业务代码无法静态定位。
 *
 * 4.36 APK 实测：manifest 无任何第三方广告 SDK 痕迹（穿山甲/优量汇/
 * AnyThink/Sigmob/倍孜/美数/UBIX/泛钛/Mimo 均为 0），开屏是自营运营
 * 推广（StartPageActivity 拉自有素材展示，右上角「N 跳过」倒计时，
 * 资源 activity_splash / tvAdvertisement 佐证），没有 SDK 加载入口可拦。
 *
 * 策略：
 * 1. SdkAdBlocker 通用拦截兜底（个别版本混入第三方 SDK 时照拦，
 *    类缺失自动跳过）；
 * 2. 自动跳过：启动页 onResume 后延迟重试找可见的「跳过」按钮并点击，
 *    走应用原生跳过分支进首页。不 finish Activity、不改启动链
 *    （携程教训），不碰登录/缴费/话费业务；
 * 3. 诊断日志：首次进启动页枚举其 advert/splash 相关方法/字段名，
 *    自动跳过失效时凭日志定位真实入口迭代。
 */
public class ZhongGuoYiDongRule implements AppRule {

    public static final String PKG = "com.greenpoint.android.mc10086.activity";

    private static final String[] START_PAGES = {
            "com.mc10086.cmcc.base.StartPageActivity",
            "com.mc10086.cmcc.base.WelcomeActivity",
            "com.mc10086.cmcc.base.GuideActivity",
    };

    /** 已成功点过跳过的 Activity 实例，防重复点击 */
    private static final Set<Object> SKIPPED =
            Collections.synchronizedSet(
                    Collections.newSetFromMap(new WeakHashMap<Object, Boolean>()));
    private static volatile boolean hooked;
    private static volatile boolean diagLogged;

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "中国移动";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        installAutoSkip(ctx);
        ctx.log("中国移动：SDK 层兜底 + 启动页自动跳过已装");
    }

    private static boolean isStartPage(String className) {
        for (String p : START_PAGES) {
            if (p.equals(className)) return true;
        }
        return false;
    }

    private static void installAutoSkip(final RuleContext ctx) {
        if (hooked) return;
        boolean ok = ctx.hookAllAfter(Activity.class, "onResume",
                new RuleContext.AfterBody() {
                    @Override
                    public void run(RuleContext.Param param) {
                        Object self = param.thisObject;
                        if (!(self instanceof Activity)) return;
                        if (!isStartPage(self.getClass().getName())) return;
                        final Activity act = (Activity) self;
                        if (SKIPPED.contains(act)) return;
                        logDiagnostics(ctx, act);
                        scheduleSkip(ctx, act, 0);
                    }
                });
        if (ok) {
            hooked = true;
        } else {
            ctx.log("中国移动：自动跳过挂载失败");
        }
    }

    /** 延迟重试：广告素材可能晚于 onResume 才渲染出跳过按钮 */
    private static void scheduleSkip(final RuleContext ctx, final Activity act,
                                     final int attempt) {
        if (attempt > 8 || SKIPPED.contains(act)) return;
        try {
            View decor = act.getWindow().getDecorView();
            decor.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (act.isFinishing() || SKIPPED.contains(act)) return;
                        View skip = findSkipView(act.getWindow().getDecorView());
                        if (skip != null && clickSkip(skip)) {
                            SKIPPED.add(act);
                            ctx.log("中国移动：开屏自动跳过已点击（第 "
                                    + (attempt + 1) + " 次尝试）");
                            return;
                        }
                    } catch (Throwable ignore) {
                    }
                    scheduleSkip(ctx, act, attempt + 1);
                }
            }, attempt == 0 ? 250 : 500);
        } catch (Throwable ignore) {
        }
    }

    /** 遍历视图树找可见的「跳过」文本（「2 跳过」「跳过广告」等） */
    private static View findSkipView(View root) {
        if (root == null || root.getVisibility() != View.VISIBLE) return null;
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && text.toString().contains("跳过")) {
                return root;
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findSkipView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** 点跳过文本本身或其可点击父级（倒计时按钮常把点击挂在父容器） */
    private static boolean clickSkip(View skip) {
        View v = skip;
        for (int i = 0; i < 4 && v != null; i++) {
            if (v.isClickable() && v.performClick()) return true;
            Object parent = v.getParent();
            v = parent instanceof View ? (View) parent : null;
        }
        return skip.performClick();
    }

    /** 首次进启动页打诊断日志：advert/splash 相关成员名，失效时定位用 */
    private static void logDiagnostics(RuleContext ctx, Activity act) {
        if (diagLogged) return;
        diagLogged = true;
        try {
            StringBuilder sb = new StringBuilder();
            for (Class<?> c = act.getClass(); c != null
                    && !c.getName().startsWith("android."); c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    String n = m.getName().toLowerCase();
                    if (n.contains("advert") || n.contains("splash")
                            || n.contains("skip")) {
                        sb.append(c.getSimpleName()).append('.')
                                .append(m.getName()).append("() ");
                    }
                }
                for (Field f : c.getDeclaredFields()) {
                    String n = f.getName().toLowerCase();
                    if (n.contains("advert") || n.contains("splash")
                            || n.contains("skip")) {
                        sb.append(c.getSimpleName()).append('.')
                                .append(f.getName()).append(' ');
                    }
                }
            }
            ctx.log("中国移动启动页诊断 " + act.getClass().getName()
                    + " advert/splash/skip 成员: "
                    + (sb.length() == 0 ? "无" : sb.toString().trim()));
        } catch (Throwable t) {
            ctx.log("中国移动启动页诊断失败 " + t);
        }
    }
}
