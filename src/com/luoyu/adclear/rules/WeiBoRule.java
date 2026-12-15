package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;

/**
 * 微博 com.sina.weibo 16.11.3（样本 16.12.1）—— 去开屏 + 信息流广告帖
 *
 * 16.12.1 APK 实测（证据见 intake ANALYSIS.md）：21 dex 明文无加固，
 * 包内无第三方广告 SDK 类（穿山甲/优量汇/快手等全 0 类，截图「来自
 * 穿山甲」是服务端中介来源标注），广告为微博自有系统
 * com.sina.weibo.mobileads + com.sina.weibo.ad，关键类未混淆。
 *
 * 开屏：AdSdk.hasFlashAd/isReady 闸门强制 false；initFlashAd 拦截并
 * 捕获 Builder 里的 AdListener 异步回调 onFailedToReceiveAd 走原生
 * 无广告分支（懂球帝白屏教训：定向回调 + 主线程异步防同步重入）；
 * FlashAd 缓存展示入口 loadAndShowAd/showFromLoadManager 拦截并
 * 回调 onDismissScreen，loadAdWithLoadManager 返回 false。
 * 不拦 WBAdSdk.init（携程闪退教训）。
 *
 * 信息流：广告帖是服务端塞进 timeline 的 Status（is_ad/adInfo，
 * Status.isAd()），非客户端请求插入，在数据模型入口过滤：
 * MBlogListBaseObject.setStatuses/setTrends、CardMblogList.setMblogList
 * setter 过滤 + getStatuses/getStatusesCopy/getTrends/getMblogList
 * 返回列表原地过滤（Gson 直写字段也覆盖）。只删广告帖，不动正常帖
 * 与分页游标。不碰会员/付费/激励。
 *
 * SdkAdBlocker 一并挂载，兜底 Wbox 动态 bundle 下发的第三方 SDK。
 */
public class WeiBoRule implements AppRule {

    public static final String PKG = "com.sina.weibo";

    private static final String AD_SDK =
            "com.sina.weibo.mobileads.controller.AdSdk";
    private static final String FLASH_AD =
            "com.sina.weibo.mobileads.view.FlashAd";
    private static final String LIST_BASE =
            "com.sina.weibo.models.MBlogListBaseObject";
    private static final String CARD_LIST =
            "com.sina.weibo.models.CardMblogList";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "微博";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);

        // ---- 开屏闸门 ----
        ctx.forceReturn(AD_SDK, "hasFlashAd", Boolean.FALSE);
        ctx.forceReturn(AD_SDK, "isReady", Boolean.FALSE);
        ctx.forceReturn(FLASH_AD, "isReady", Boolean.FALSE);

        // ---- 开屏加载入口：捕获监听器回调失败 ----
        ctx.hook(AD_SDK, "initFlashAd", new RuleContext.Body() {
            @Override
            public Object run(RuleContext.Param param) {
                ctx.log("AdSdk.initFlashAd() blocked");
                Object listener = null;
                if (param.args != null && param.args.length > 0) {
                    listener = ctx.getField(param.args[0], "adListener");
                }
                postFail(ctx, listener);
                return null;
            }
        });

        // ---- 缓存物料展示入口（番茄教训：只拦请求不够）----
        RuleContext.Body dismiss = new RuleContext.Body() {
            @Override
            public Object run(RuleContext.Param param) {
                ctx.log("FlashAd 缓存开屏展示已拦截");
                postDismiss(ctx, ctx.getField(param.thisObject, "listener"));
                return null;
            }
        };
        ctx.hook(FLASH_AD, "loadAndShowAd", dismiss);
        ctx.hook(FLASH_AD, "showFromLoadManager", dismiss);
        ctx.forceReturn(FLASH_AD, "loadAdWithLoadManager", Boolean.FALSE);

        // ---- 信息流广告帖过滤 ----
        ctx.filterList(LIST_BASE, "setStatuses");
        ctx.filterList(LIST_BASE, "setTrends");
        ctx.filterList(CARD_LIST, "setMblogList");
        RuleContext.AfterBody filterResult = new RuleContext.AfterBody() {
            @Override
            public void run(RuleContext.Param param) {
                if (param.getResult() instanceof List) {
                    filterAds(ctx, (List<?>) param.getResult());
                }
            }
        };
        ctx.after(LIST_BASE, "getStatuses", filterResult);
        ctx.after(LIST_BASE, "getStatusesCopy", filterResult);
        ctx.after(LIST_BASE, "getTrends", filterResult);
        ctx.after(CARD_LIST, "getMblogList", filterResult);

        ctx.log("微博：开屏闸门/加载/缓存展示已拦截，信息流广告帖已过滤");
    }

    /** 原地移除 isAd()==true 的 Status/PageCardInfo */
    private static void filterAds(RuleContext ctx, List<?> list) {
        int removed = 0;
        try {
            Iterator<?> it = list.iterator();
            while (it.hasNext()) {
                Object item = it.next();
                if (item == null) continue;
                String cn = item.getClass().getName();
                if (!cn.endsWith(".Status") && !cn.endsWith("PageCardInfo")) {
                    continue;
                }
                Object r = ctx.call(item, "isAd");
                if (r instanceof Boolean && (Boolean) r) {
                    it.remove();
                    removed++;
                }
            }
        } catch (Throwable ignore) {
            // 不可变列表等异常不影响正常信息流
        }
        if (removed > 0) {
            ctx.log("微博信息流过滤广告帖 " + removed);
        }
    }

    /** 主线程异步回调 onFailedToReceiveAd(null,null)，失败回退 onDismissScreen */
    private static void postFail(final RuleContext ctx, final Object listener) {
        if (listener == null) {
            ctx.log("微博开屏失败回调未找到监听器");
            return;
        }
        new android.os.Handler(android.os.Looper.getMainLooper())
                .post(new Runnable() {
                    @Override
                    public void run() {
                        boolean ok = invoke(listener, "onFailedToReceiveAd",
                                new Object[]{null, null});
                        if (!ok) {
                            ok = invoke(listener, "onDismissScreen",
                                    new Object[]{null, Boolean.FALSE});
                        }
                        ctx.log("微博开屏失败回调" + (ok ? "已触发" : "未触发"));
                    }
                });
    }

    private static void postDismiss(final RuleContext ctx, final Object listener) {
        if (listener == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper())
                .post(new Runnable() {
                    @Override
                    public void run() {
                        boolean ok = invoke(listener, "onDismissScreen",
                                new Object[]{null, Boolean.FALSE});
                        ctx.log("微博开屏关闭回调" + (ok ? "已触发" : "未触发"));
                    }
                });
    }

    /** 按名字+参数个数反射调用（declared 方法走父类链，匿名监听器可达） */
    private static boolean invoke(Object target, String name, Object[] args) {
        for (Class<?> c = target.getClass(); c != null && c != Object.class;
             c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!name.equals(m.getName())
                        || m.getParameterTypes().length != args.length) {
                    continue;
                }
                try {
                    m.setAccessible(true);
                    m.invoke(target, args);
                    return true;
                } catch (Throwable ignore) {
                    return false;
                }
            }
        }
        return false;
    }
}
