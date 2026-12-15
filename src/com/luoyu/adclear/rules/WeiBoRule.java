package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.Iterator;
import java.util.List;

/**
 * 微博 com.sina.weibo 16.11.3（样本 16.12.1）—— 信息流广告帖过滤
 *
 * 16.12.1 APK 实测（证据见 intake ANALYSIS.md）：21 dex 明文无加固，
 * 包内无第三方广告 SDK 类（穿山甲/优量汇/快手等全 0 类，截图「来自
 * 穿山甲」是服务端中介来源标注），广告为微博自有系统
 * com.sina.weibo.mobileads + com.sina.weibo.ad，关键类未混淆。
 *
 * 4.50 真机实测：开屏闸门（AdSdk.hasFlashAd/isReady、FlashAd.isReady
 * 强制 false）+ initFlashAd/FlashAd 展示拦截后微博卡白屏进程被杀，
 * 取消作用域恢复正常。4.51 起去掉全部开屏 hook 与 SdkAdBlocker
 * 通用挂载（loadClass/生命周期监听一并撤），只留信息流过滤，
 * 开屏广告残留可接受，保启动优先。
 *
 * 信息流：广告帖是服务端塞进 timeline 的 Status（is_ad/adInfo，
 * Status.isAd()），非客户端请求插入，在数据模型入口过滤：
 * MBlogListBaseObject.setStatuses/setTrends、CardMblogList.setMblogList
 * setter 过滤 + getStatuses/getStatusesCopy/getTrends/getMblogList
 * 返回列表原地过滤（Gson 直写字段也覆盖）。只删广告帖，不动正常帖
 * 与分页游标。不碰会员/付费/激励。
 */
public class WeiBoRule implements AppRule {

    public static final String PKG = "com.sina.weibo";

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
        // 只留信息流广告帖过滤，不碰开屏（4.50 真机白屏）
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

        ctx.log("微博：信息流广告帖过滤已挂载（开屏不拦保启动）");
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
}
