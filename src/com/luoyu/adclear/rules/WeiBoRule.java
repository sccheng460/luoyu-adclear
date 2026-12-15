package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 微博 com.sina.weibo 16.11.3（样本 16.12.1）—— 信息流广告帖过滤
 *
 * 16.12.1 APK 实测（证据见 intake ANALYSIS.md）：21 dex 明文无加固，
 * 包内无第三方广告 SDK 类（截图「来自穿山甲」是服务端中介来源标注），
 * 广告为微博自有系统 com.sina.weibo.mobileads + com.sina.weibo.ad。
 *
 * 4.50 真机：开屏 hook 致卡白屏进程被杀，4.51 起去掉全部开屏 hook 与
 * SdkAdBlocker 通用挂载，只留信息流过滤，开屏残留可接受，保启动优先。
 *
 * 4.51 真机：信息流广告帖去不掉。4.52 复核 dex 根因——Status.isAd()
 * 判的是 mblogtype==1（classes3.dex 字节码实测），不是 is_ad；
 * 服务端塞入的粉丝通广告帖靠 is_ad==1 / adInfo / mAdObject 标识，
 * 只判 isAd() 等于没过滤。改多信号判定：is_ad!=0、adInfo 内容非空、
 * mAdObject 非空、isAd() 任一命中即删。
 *
 * 4.53 用户要求再试开屏，轻量单变量：只把 AdSdk.hasFlashAd/
 * AdSdk.isReady/FlashAd.isReady 闸门强制 false（让它以为无缓存
 * 开屏），不拦 initFlashAd、不拦 loadAndShowAd/show、不挂
 * SdkAdBlocker。若 hasFlashAd=false 后仍走 initFlashAd 拉广告
 * 展示，开屏仍会残留，凭日志再定下一步，不擅自加拦截点。
 *
 * 入口签名 dex 实测对得上：MBlogListBaseObject.setStatuses/setTrends
 * (List)V、getStatuses/getStatusesCopy/getTrends()List（getter 直接
 * 返回 statuses/trends 字段原列表，原地过滤有效，classes19 有 63 处
 * getStatuses 调用）；CardMblogList.setMblogList/setGroupItemList(List)V、
 * getMblogList/getGroupItemList()List。setter 换过滤后新列表、
 * getter 原地过滤双覆盖（Gson 直写字段也覆盖）。trends 里的 Trend
 * 卡片再下钻其 cards/mTrendFeeds 列表过滤嵌套广告帖。
 * 只删广告帖，不动正常帖与分页游标。不碰会员/付费/激励。
 */
public class WeiBoRule implements AppRule {

    public static final String PKG = "com.sina.weibo";

    private static final String LIST_BASE =
            "com.sina.weibo.models.MBlogListBaseObject";
    private static final String CARD_LIST =
            "com.sina.weibo.models.CardMblogList";
    private static final String AD_SDK =
            "com.sina.weibo.mobileads.controller.AdSdk";
    private static final String FLASH_AD =
            "com.sina.weibo.mobileads.view.FlashAd";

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
        // 只留信息流广告帖过滤，不碰开屏（4.50 真机白屏）
        RuleContext.BeforeBody filterArg = new RuleContext.BeforeBody() {
            @Override
            public void run(RuleContext.Param param) {
                for (int i = 0; i < param.args.length; i++) {
                    if (param.args[i] instanceof List) {
                        List<?> src = (List<?>) param.args[i];
                        int[] stat = scan(ctx, src);
                        if (stat[1] > 0) {
                            List<Object> kept = new ArrayList<>();
                            for (Object item : src) {
                                if (!isAdPost(ctx, item)) {
                                    filterNested(ctx, item);
                                    kept.add(item);
                                }
                            }
                            param.args[i] = kept;
                        }
                        logStat(ctx, param, stat);
                    }
                }
            }
        };
        hookBefore(ctx, LIST_BASE, "setStatuses", filterArg);
        hookBefore(ctx, LIST_BASE, "setTrends", filterArg);
        hookBefore(ctx, CARD_LIST, "setMblogList", filterArg);
        hookBefore(ctx, CARD_LIST, "setGroupItemList", filterArg);

        RuleContext.AfterBody filterResult = new RuleContext.AfterBody() {
            @Override
            public void run(RuleContext.Param param) {
                if (param.getResult() instanceof List) {
                    List<?> list = (List<?>) param.getResult();
                    int[] stat = filterInPlace(ctx, list);
                    logStat(ctx, param, stat);
                }
            }
        };
        ctx.after(LIST_BASE, "getStatuses", filterResult);
        ctx.after(LIST_BASE, "getStatusesCopy", filterResult);
        ctx.after(LIST_BASE, "getTrends", filterResult);
        ctx.after(CARD_LIST, "getMblogList", filterResult);
        ctx.after(CARD_LIST, "getGroupItemList", filterResult);

        // 4.53 轻量单变量试开屏：只置闸门 false，不拦 initFlashAd/展示
        boolean g1 = ctx.forceReturn(AD_SDK, "hasFlashAd", Boolean.FALSE);
        boolean g2 = ctx.forceReturn(AD_SDK, "isReady", Boolean.FALSE);
        boolean g3 = ctx.forceReturn(FLASH_AD, "isReady", Boolean.FALSE);
        ctx.log("微博开屏闸门 hasFlashAd/isReady 已置 false"
                + "（AdSdk.hasFlashAd=" + g1 + " AdSdk.isReady=" + g2
                + " FlashAd.isReady=" + g3 + "）");

        ctx.log("微博：信息流广告帖过滤已挂载（多信号判定）");
    }

    private static void hookBefore(RuleContext ctx, String className,
                                   String method, RuleContext.BeforeBody body) {
        Class<?> clz = ctx.findClassOrNull(className);
        if (clz != null) ctx.hookAllBefore(clz, method, body);
    }

    private static void logStat(RuleContext ctx, RuleContext.Param param,
                                int[] stat) {
        if (stat[0] > 0) {
            ctx.log("微博信息流 " + param.method.getName()
                    + " 扫描 " + stat[0] + " 过滤广告帖 " + stat[1]);
        }
    }

    /** 统计 {扫描数, 广告数}，含 Trend 嵌套列表 */
    private static int[] scan(RuleContext ctx, List<?> list) {
        int scanned = 0, ads = 0;
        for (Object item : list) {
            if (item == null) continue;
            scanned++;
            if (isAdPost(ctx, item)) {
                ads++;
            } else {
                int[] nested = scanNested(ctx, item);
                scanned += nested[0];
                ads += nested[1];
            }
        }
        return new int[]{scanned, ads};
    }

    /** 原地移除广告帖，返回 {扫描数, 过滤数} */
    private static int[] filterInPlace(RuleContext ctx, List<?> list) {
        int scanned = 0, removed = 0;
        try {
            Iterator<?> it = list.iterator();
            while (it.hasNext()) {
                Object item = it.next();
                if (item == null) continue;
                scanned++;
                if (isAdPost(ctx, item)) {
                    it.remove();
                    removed++;
                } else {
                    int[] nested = filterNested(ctx, item);
                    scanned += nested[0];
                    removed += nested[1];
                }
            }
        } catch (Throwable ignore) {
            // 不可变列表等异常不影响正常信息流
        }
        return new int[]{scanned, removed};
    }

    /** Trend 卡片下钻 cards / mTrendFeeds 嵌套列表（只统计） */
    private static int[] scanNested(RuleContext ctx, Object item) {
        int[] total = new int[2];
        for (List<?> nested : nestedLists(ctx, item)) {
            int[] s = scan(ctx, nested);
            total[0] += s[0];
            total[1] += s[1];
        }
        return total;
    }

    private static int[] filterNested(RuleContext ctx, Object item) {
        int[] total = new int[2];
        for (List<?> nested : nestedLists(ctx, item)) {
            int[] s = filterInPlace(ctx, nested);
            total[0] += s[0];
            total[1] += s[1];
        }
        return total;
    }

    private static List<List<?>> nestedLists(RuleContext ctx, Object item) {
        List<List<?>> out = new ArrayList<>();
        String cn = item.getClass().getName();
        if (!cn.endsWith(".Trend") && !cn.endsWith("PageCardInfo")) return out;
        Object cards = ctx.call(item, "getCards");
        if (cards instanceof List) out.add((List<?>) cards);
        Object feeds = ctx.getField(item, "mTrendFeeds");
        if (feeds instanceof List) out.add((List<?>) feeds);
        return out;
    }

    /**
     * 广告帖多信号判定（4.52 dex 实测）：
     * Status.isAd() 只判 mblogtype==1，粉丝通广告帖靠 is_ad/adInfo/
     * mAdObject 标识，任一命中即广告帖。
     */
    private static boolean isAdPost(RuleContext ctx, Object item) {
        if (item == null) return false;
        String cn = item.getClass().getName();
        boolean isStatus = cn.endsWith(".Status")
                || isSubclassOf(item.getClass(), "com.sina.weibo.models.Status");
        if (!isStatus && !cn.endsWith("PageCardInfo")) return false;
        try {
            Object isAdField = ctx.getField(item, "is_ad");
            if (isAdField instanceof Number
                    && ((Number) isAdField).intValue() != 0) return true;
            Object adInfo = ctx.getField(item, "adInfo");
            if (adInfo != null) {
                Object content = ctx.getField(adInfo, "content");
                if (content instanceof String
                        && !((String) content).trim().isEmpty()
                        && !"{}".equals(((String) content).trim())) {
                    return true;
                }
            }
            if (ctx.getField(item, "mAdObject") != null) return true;
            Object r = ctx.call(item, "isAd");
            return r instanceof Boolean && (Boolean) r;
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static boolean isSubclassOf(Class<?> clz, String superName) {
        for (Class<?> c = clz.getSuperclass(); c != null; c = c.getSuperclass()) {
            if (superName.equals(c.getName())) return true;
        }
        return false;
    }
}
