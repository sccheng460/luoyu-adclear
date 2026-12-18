package com.luoyu.adclear.rules;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Soul cn.soulapp.android 6.41.0（样本 6.45.0）—— 去开屏 + 广场信息流广告帖
 *
 * 6.45.0 APK 实测（证据见 intake ANALYSIS.md）：17 个 dex 明文、无加固壳；
 * 自有聚合层 cn.soulapp.android.ad，loader 接口 SoulExpressAdLoader/
 * SoulUnifiedNativeAdLoader/SoulRenderSplashAdLoader 实现
 * IAdLoader.loadAds()，实现类混淆（lb/e、ob/d、pb/d）、跨版本类名
 * 不可靠，不硬编码。下游实测：穿山甲 383 类、优量汇 176 类、
 * 京东联盟 JAD 1245 类（com.jd.ad.sdk，公开 API 未混淆）。
 * 荣耀 adsdk 只是转化工具、华为/荣耀只有 OAID、极光只有标识与
 * 推送内部类，均非广告源。
 *
 * 4.54 补京东联盟后真机仍有广告。深挖（4.55）确认还有一整条
 * 自有广告链绕过三家 SDK：soulad 直客（soulad.ad.load.SplashAd/
 * ExpressAd/UnifiedAd 接口 + Api*AdRequestListener，Soul 自有 API
 * 下发物料自渲染）+ 离线缓存（core.loader.cache.CacheAdService/
 * OfflineAdFactory，开屏预加载图 splashPreloadImgSourceDisable
 * 实验开关实锤）。只拦下游 SDK，聚合竞价里直客/缓存赢了照样出。
 *
 * 4.55 改打聚合总闸：所有 loader（开屏 ob/d、模板 lb/e、原生
 * pb/d、激励 nb/h）最终都汇到未混淆的
 * core.requseter.AdRequester 的请求入口
 * (ReqInfo, SoulAdRequestListener, ColdTimingAdRequestListener)
 * （6.45.0 方法名 e0 已混淆，跨版本不可靠，故按参数签名特征
 * 运行时定位，不写死方法名）。拦下后主线程异步回调监听器
 * onAdFailed(int,String)（接口方法名稳定）走原生无广告分支：
 * 开屏跳过、信息流不插帖。激励 loader 独有
 * SoulRewardVideoAdLoader/SoulAdRewardLoaderListener 接口，
 * 监听器带 Reward 接口的一律放行，不碰激励任务。
 *
 * 下游 SdkAdBlocker（穿山甲/优量汇/京东联盟）保留作第二层，
 * 防聚合外直调 SDK。广告帖 ViewHolder 折叠保留作第三层，
 * 防缓存物料直显；onBind 后立即折叠 + post/postDelayed 复折，
 * 防异步图片加载/回收复用把高度撑回来。
 *
 * 不拦 SDK 初始化（携程闪退教训），不碰聊天/匹配/激励。
 */
public class SoulRule implements AppRule {

    public static final String PKG = "cn.soulapp.android";

    private static final String AD_REQUESTER =
            "cn.soulapp.android.ad.core.requseter.AdRequester";

    private static final String[] AD_HOLDERS = {
            "cn.soulapp.android.component.square.main.ad.AdPostViewHolder",
            "cn.soulapp.android.component.square.main.ad.AdExpressViewHolder"};

    private final AtomicBoolean gateInstalled = new AtomicBoolean(false);
    private final AtomicInteger gateRetries = new AtomicInteger();

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "Soul";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        installGate(ctx);
        registerGateRetry(ctx);
        int holders = 0;
        for (String holder : AD_HOLDERS) {
            RuleContext.AfterBody fold = new RuleContext.AfterBody() {
                @Override
                public void run(RuleContext.Param param) {
                    hideItemView(ctx, param.thisObject);
                }
            };
            boolean ok = ctx.after(holder, "onBind", fold);
            // AdPostViewHolder 异步刷新走 updateView，可能把折叠撑回来
            ctx.after(holder, "updateView", fold);
            if (ok) holders++;
        }
        ctx.log("Soul：聚合总闸" + (gateInstalled.get() ? "已挂" : "待重试")
                + " + SDK 层拦截（穿山甲 / 优量汇 / 京东联盟）"
                + "，广告帖兜底隐藏 " + holders + "/" + AD_HOLDERS.length);
    }

    /**
     * 聚合总闸：按签名特征定位 AdRequester 请求入口。
     * 方法名已混淆（6.45.0 为 e0），参数类型名未混淆：
     * (…ad.bean.ReqInfo, …listener.SoulAdRequestListener,
     *  …listener.ColdTimingAdRequestListener) 且返回 void，
     * 全类唯一。找不到时回退写死 e0 全重载。
     */
    private void installGate(final RuleContext ctx) {
        if (gateInstalled.get()) return;
        Class<?> clz = ctx.findClassOrNull(AD_REQUESTER);
        if (clz == null) return;
        RuleContext.BeforeBody gate = new RuleContext.BeforeBody() {
            @Override
            public void run(RuleContext.Param param) {
                Object reqInfo = param.args != null && param.args.length > 0
                        ? param.args[0] : null;
                final Object listener = param.args != null
                        && param.args.length > 1 ? param.args[1] : null;
                if (isRewardListener(listener)) {
                    ctx.log("Soul：激励请求放行（"
                            + listener.getClass().getName() + "）");
                    return;
                }
                param.setResult(null);
                ctx.log("Soul：聚合请求已拦 adType=" + adTypeOf(ctx, reqInfo)
                        + " listener=" + (listener == null ? "null"
                        : listener.getClass().getName()));
                if (listener != null) {
                    // 模拟 SDK 异步失败回调，避免 onCreate 内同步重入
                    new Handler(Looper.getMainLooper()).post(new Runnable() {
                        @Override
                        public void run() {
                            boolean ok = ctx.invokeFailCallback(
                                    listener, "onAdFailed");
                            ctx.log("Soul：onAdFailed 回调"
                                    + (ok ? "已触发" : "未触发"));
                        }
                    });
                }
            }
        };
        for (Method m : clz.getDeclaredMethods()) {
            Class<?>[] pt = m.getParameterTypes();
            if (pt.length != 3 || m.getReturnType() != void.class) continue;
            if (!pt[0].getName().endsWith(".ad.bean.ReqInfo")) continue;
            if (!pt[1].getName().endsWith("SoulAdRequestListener")) continue;
            if (!pt[2].getName().endsWith("ColdTimingAdRequestListener")) {
                continue;
            }
            if (ctx.hookBeforeExact(AD_REQUESTER, m.getName(), pt, gate)) {
                gateInstalled.set(true);
                ctx.log("Soul：聚合总闸已挂 AdRequester." + m.getName()
                        + "(ReqInfo,SoulAdRequestListener,"
                        + "ColdTimingAdRequestListener)");
                return;
            }
        }
        // 签名特征没命中（版本差异）时回退 6.45.0 实测方法名
        if (ctx.hookAllBefore(clz, "e0", gate)) {
            gateInstalled.set(true);
            ctx.log("Soul：聚合总闸已挂（回退方法名 e0）");
        }
    }

    /** 类未加载时在 Application/Activity onCreate 前重试挂总闸 */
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
                installGate(loader != null
                        ? ctx.withClassLoader(loader) : ctx);
            }
        };
        try {
            ctx.hookAllBefore(android.app.Application.class, "onCreate", retry);
            ctx.hookAllBefore(android.app.Activity.class, "onCreate", retry);
        } catch (Throwable t) {
            ctx.log("Soul：总闸重试挂载失败 " + t);
        }
    }

    /** 激励 loader 独有 Reward 接口（类名/接口名未混淆），带即放行 */
    private static boolean isRewardListener(Object listener) {
        if (listener == null) return false;
        for (Class<?> c = listener.getClass(); c != null && c != Object.class;
             c = c.getSuperclass()) {
            if (c.getName().contains("Reward")) return true;
            for (Class<?> i : c.getInterfaces()) {
                if (i.getName().contains("Reward")) return true;
            }
        }
        return false;
    }

    private static Object adTypeOf(RuleContext ctx, Object reqInfo) {
        if (reqInfo == null) return "?";
        Object v = ctx.call(reqInfo, "getAdType");
        return v != null ? v : "?";
    }

    /** 折叠广告帖 itemView（RecyclerView.ViewHolder.itemView） */
    private static void hideItemView(final RuleContext ctx, Object holder) {
        if (holder == null) return;
        try {
            Object itemView = null;
            for (Class<?> c = holder.getClass(); c != null && c != Object.class;
                 c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("itemView");
                    f.setAccessible(true);
                    itemView = f.get(holder);
                    break;
                } catch (NoSuchFieldException ignore) {
                }
            }
            if (!(itemView instanceof View)) return;
            final View v = (View) itemView;
            fold(v);
            // 异步图片加载/回收复用可能恢复高度与可见性，复折两次
            v.post(new Runnable() {
                @Override
                public void run() {
                    fold(v);
                }
            });
            v.postDelayed(new Runnable() {
                @Override
                public void run() {
                    fold(v);
                }
            }, 500);
        } catch (Throwable t) {
            ctx.log("Soul：广告帖兜底隐藏失败 " + t);
        }
    }

    private static void fold(View v) {
        v.setVisibility(View.GONE);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height != 0) {
            lp.height = 0;
            v.setLayoutParams(lp);
        }
    }
}
