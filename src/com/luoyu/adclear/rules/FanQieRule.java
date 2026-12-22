package com.luoyu.adclear.rules;

import android.content.Context;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 番茄免费小说 com.dragon.read 7.4.7.32（74732）—— 去阅读页底部横幅 + 正文内嵌卡
 *
 * 4.38 APK 实测（同版本样本，证据见 intake ANALYSIS.md）：
 * 26 个 dex 明文、无第三方壳；字节自有广告（com.bytedance.android.ad /
 * reader_ad / tomato.reader_banner + com.dragon.read.ad.banner），
 * 无穿山甲公开入口（TTAdNative/loadBannerExpressAd 均为 0）。
 * 阅读页底部横幅链路（类名未混淆）：
 * ReaderBannerRequestManager.requestBannerIfNeed 请求 ->
 * ReaderBannerDisplayStrategy.checkCanShowBanner 展示决策 ->
 * BaseBannerView.setAdModel 渲染。
 *
 * 正文内嵌卡（4.46，用户截图漫剧推广视频卡插在段落间）：
 * 阅读流动态广告链 dynamicrequest/facade——
 * ReadFlowDynamicRequestFacade 请求触发（c=tryReadFlowDynamicRequest、
 * a=tryRequestBackup 兜底、b=tryReadFlowPreciseRequesstByRerank 精准请求，
 * 日志字符串实测）-> ReadFlowAdDynamicInsertFacade.d=tryAddReadFlowAd
 * 插入触发（内含短剧卡检查「[插入检查][存在短剧卡]isExistAd()」）
 * -> ReadFlowOneStopAdLine/NaturalFlowDynamicLine 渲染。
 * 拦请求三入口 + 插入触发，isExistValidAd 强制 false 走「广告失效
 * 不符合插入条件」原生分支；不硬删正文数据结构，防分页错乱。
 * 免广权益检查 b/c（hasNoAdPrivilege 等）不碰，不伪造会员权益。
 * 整页/翻页插屏（4.46 补充，用户截图 AI 互动剧整页）：同一阅读流
 * 物料以整页 FrontAdLine 呈现，旧链路请求在
 * reader/ad/ReaderAdManager.A=prepareReadFlowAtCache（日志实测，
 * 「[动态请求] 走新逻辑，这里不再发起请求」区分新旧两路），
 * canLoadAd 为阅读广告加载闸门。拦 A + canLoadAd 强制 false，
 * 新旧两路都无物料，getAdLine 走无缓存不创建 line 分支正常翻页；
 * 4.46 后用户截图内嵌卡仍出现：请求拦了，缓存/预加载物料仍经
 * updateReadFlow(e) 插入、经 getAdLine(n) 自然流构造广告行。
 * 4.47 补构造层：block e + 请求分发 d + 位置优化，getAdLine 与
 * getOneStopAdModel 强制 null（n 内只构造四类广告行、原生无缓存/
 * 会员分支即返回 null，章前金币激励走 l/k 独立配置链，不受影响）。
 *
 * 4.66（7.4.9.32 样本，用户截图正文内嵌视频卡「播放全集」仍在）：
 * 旧钩子在新版全部存在且签名未变，卡是另一条新链——短剧段落插入
 * （component/shortvideo，字符串「播放全集」实测在 paragraph/s，
 * 不走 OneStop 广告行）：ua5/a=ShortSeriesParagraphInsertProcessor
 * 的 a(processor/a) 段落处理构造 paragraph/s、s0 两类卡；
 * qa5/c.a(bookId) 读 SP「series_para_disabled_%s」为禁用开关
 * （true=禁用，调用方 qa5/d.e、qa5/i.e 请求禁用判定 + ua5/a.a）。
 * 三层：block ua5/a.a（按参数签名核对）、qa5/c.a 强制 true 走
 * 原生禁用分支、Mini 小卡 ReadFlowVerticalMiniAdHelper.a 强制
 * null + enableVerticalMiniCardMode 强制 false（未混淆类名，
 * MiniAdLine 唯一构造方，FrontAdLine 只是 OneStop/Mini 行的
 * 父类、无金币行，章前金币走 coinreward 独立链）。
 * 同时撤 canLoadAd 强制 false：7.4.9.32 调用图实测其唯一调用方
 * 是 ReaderAdManager.l 章前金币激励配置请求，旧闸门连带金币
 * 且对广告无作用。
 *
 * 只拦横幅与阅读流内嵌卡：不用 SdkAdBlocker 全量拦截（它会连金币激励视频
 * 一起拦，用户明确要求不动金币任务逻辑）；不拦任何 SDK 初始化
 * （携程闪退教训），不碰阅读/书架/金币业务。
 */
public class FanQieRule implements AppRule {

    public static final String PKG = "com.dragon.read";

    /** 请求入口：void，拦掉即不发横幅请求 */
    private static final String[][] BLOCK_TARGETS = {
            {"com.dragon.read.ad.banner.manager.ReaderBannerRequestManager",
                    "requestBannerIfNeed"},
            {"com.dragon.read.ad.banner.manager.ReaderNaturalFlowBannerRequestManager",
                    "requestReaderNaturalFlowBannerIfNeed"},
            // 展示兜底：横幅 View 不再接收广告模型
            {"com.dragon.read.ad.banner.ui.BaseBannerView", "setAdModel"},
            {"com.bytedance.reader_ad.banner_ad.ui.BaseBannerView", "setAdModel"},
            // 正文内嵌卡：阅读流动态请求三入口（void，拦掉不发请求）
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowDynamicRequestFacade",
                    "c"},
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowDynamicRequestFacade",
                    "a"},
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowDynamicRequestFacade",
                    "b"},
            // 正文内嵌卡：动态插入触发 tryAddReadFlowAd（void）
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowAdDynamicInsertFacade",
                    "d"},
            // 整页广告旧链路：阅读流物料缓存请求 prepareReadFlowAtCache（void）
            {"com.dragon.read.reader.ad.ReaderAdManager", "A"},
            // 4.47 补漏：updateReadFlow 展示插入（预加载/缓存物料由此进正文，
            // 4.46 只拦请求与 d 触发，缓存卡仍可经 e 插入，void）
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowAdDynamicInsertFacade",
                    "e"},
            // 4.47 补漏：动态请求实际分发入口 d（外部直调，绕过 a/b/c，void）
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowDynamicRequestFacade",
                    "d"},
            // 4.47 补漏：上下翻页模式广告位置优化（void）
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowDynamicRequestFacade",
                    "tryOptimizeUpdownModePosition"},
    };

    /** 构造层闸门：强制 null，走原生无缓存/免广告分支（4.47） */
    private static final String[][] NULL_TARGETS = {
            // getAdLine：自然流广告行构造（只构造 OfflineDefault/BrandOriginSplash/
            // NaturalFlowDynamic/ReadFlowOneStop 四类广告行，无金币激励行；
            // 会员/缓存为空时原生即返回 null）。缓存物料不再成行。
            {"com.dragon.read.reader.ad.ReaderAdManager", "n"},
            // 待插入物料模型：原生无缓存状态即为 null
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowAdDynamicInsertFacade",
                    "getOneStopAdModel"},
    };

    /** 决策/配置闸门：强制 false，走原生「不可展示/不可请求」分支 */
    private static final String[][] FALSE_TARGETS = {
            {"com.dragon.read.ad.banner.manager.ReaderBannerDisplayStrategy",
                    "checkCanShowBanner"},
            {"com.dragon.read.ad.banner.manager.BannerAdConfigUtil",
                    "canRequestBanner"},
            {"com.dragon.read.ad.banner.manager.BannerAdConfigUtil",
                    "enableBanner"},
            // 正文内嵌卡：无有效广告，走原生不插入分支
            {"com.dragon.read.ad.dynamicrequest.facade.ReadFlowAdDynamicInsertFacade",
                    "isExistValidAd"},
            // 4.66 Mini 小卡开关（未混淆）：上下模式小卡模式关闭，
            // 调用方全是广告插入/请求链（拦截器 b/c、请求定时器等）
            {"com.dragon.read.reader.ad.readflow.ReadFlowVerticalMiniAdHelper",
                    "enableVerticalMiniCardMode"},
            // 注意：ReaderAdManager.canLoadAd 不再强制 false——
            // 7.4.9.32 唯一调用方是章前金币激励配置 l，连带金币。
    };

    /** 4.66 Mini 小卡构造层：强制 null，走原生无数据不插入分支 */
    private static final String[][] NULL_TARGETS_466 = {
            {"com.dragon.read.reader.ad.readflow.ReadFlowVerticalMiniAdHelper",
                    "a"},
    };

    private static final java.util.concurrent.atomic.AtomicInteger paraBlockCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger paraDisableCount =
            new java.util.concurrent.atomic.AtomicInteger();

    private static final Set<String> INSTALLED =
            Collections.synchronizedSet(new HashSet<String>());
    private static volatile boolean retryHooked;
    private static final java.util.concurrent.atomic.AtomicInteger retryCount =
            new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "番茄免费小说";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        install(ctx);
        registerRetry(ctx);
        ctx.log("番茄免费小说：阅读页底部横幅+正文内嵌卡+整页广告拦截已装（请求/插入/展示决策，不碰金币激励）");
    }

    private static void install(RuleContext ctx) {
        for (String[] t : BLOCK_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.block(t[0], t[1])) {
                INSTALLED.add(key);
                ctx.log("番茄拦截已安装 " + t[0] + "." + t[1]);
            }
        }
        for (String[] t : NULL_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.forceReturn(t[0], t[1], null)) {
                INSTALLED.add(key);
                ctx.log("番茄拦截已安装 " + t[0] + "." + t[1] + " -> null");
            }
        }
        for (String[] t : FALSE_TARGETS) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.forceReturn(t[0], t[1], Boolean.FALSE)) {
                INSTALLED.add(key);
                ctx.log("番茄拦截已安装 " + t[0] + "." + t[1] + " -> false");
            }
        }
        for (String[] t : NULL_TARGETS_466) {
            String key = t[0] + "#" + t[1] + "@"
                    + System.identityHashCode(ctx.classLoader);
            if (INSTALLED.contains(key)) continue;
            if (ctx.forceReturn(t[0], t[1], null)) {
                INSTALLED.add(key);
                ctx.log("番茄拦截已安装 " + t[0] + "." + t[1] + " -> null");
            }
        }
        installShortSeriesPara(ctx);
    }

    /**
     * 4.66 短剧段落插入卡（混淆类名，7.4.9.32 样本绑定，签名核对防误伤）：
     * ua5/a.a(parserlevel.processor.a) void 段落处理——构造 paragraph
     * 卡的唯一入口，拦下即不插入；qa5/c.a(String) boolean 禁用开关
     * （SP series_para_disabled_%s，true=禁用）强制 true 走原生
     * 「disabled, disable request」分支。类/签名对不上自动跳过，
     * 其余层仍在。计数日志供真机核对命中。
     */
    private static void installShortSeriesPara(final RuleContext ctx) {
        String key1 = "ua5.a#a@" + System.identityHashCode(ctx.classLoader);
        if (!INSTALLED.contains(key1)) {
            try {
                Class<?> clz = ctx.findClassOrNull("ua5.a");
                if (clz != null) {
                    for (java.lang.reflect.Method m : clz.getDeclaredMethods()) {
                        if (!"a".equals(m.getName())
                                || m.getReturnType() != Void.TYPE
                                || m.getParameterTypes().length != 1
                                || !m.getParameterTypes()[0].getName()
                                        .contains("parserlevel.processor")) {
                            continue;
                        }
                        if (ctx.hookMethod(m, new RuleContext.Body() {
                            @Override
                            public Object run(RuleContext.Param param) {
                                int n = paraBlockCount.incrementAndGet();
                                if (n <= 5 || n % 20 == 0) {
                                    ctx.log("番茄短剧段落卡插入已拦 count=" + n);
                                }
                                return null;
                            }
                        })) {
                            INSTALLED.add(key1);
                            ctx.log("番茄拦截已安装 ua5.a.a 短剧段落插入");
                        }
                    }
                }
            } catch (Throwable t) {
                ctx.log("番茄短剧段落插入拦截安装失败 " + t);
            }
        }
        String key2 = "qa5.c#a@" + System.identityHashCode(ctx.classLoader);
        if (!INSTALLED.contains(key2)) {
            try {
                Class<?> clz = ctx.findClassOrNull("qa5.c");
                if (clz != null) {
                    for (java.lang.reflect.Method m : clz.getDeclaredMethods()) {
                        if (!"a".equals(m.getName())
                                || m.getReturnType() != Boolean.TYPE
                                || m.getParameterTypes().length != 1
                                || m.getParameterTypes()[0] != String.class) {
                            continue;
                        }
                        if (ctx.hookMethod(m, new RuleContext.Body() {
                            @Override
                            public Object run(RuleContext.Param param) {
                                int n = paraDisableCount.incrementAndGet();
                                if (n <= 5 || n % 20 == 0) {
                                    ctx.log("番茄短剧段落卡禁用开关已置 count=" + n);
                                }
                                return Boolean.TRUE;
                            }
                        })) {
                            INSTALLED.add(key2);
                            ctx.log("番茄拦截已安装 qa5.c.a -> true");
                        }
                    }
                }
            } catch (Throwable t) {
                ctx.log("番茄短剧段落卡禁用开关安装失败 " + t);
            }
        }
    }

    /** 类后到时序：attach 与 Activity.onCreate 前重试安装（有界） */
    private static void registerRetry(final RuleContext ctx) {
        if (retryHooked) return;
        retryHooked = true;
        try {
            ctx.after("android.app.Application", "attach",
                    new RuleContext.AfterBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            try {
                                Context appCtx = (Context) param.args[0];
                                install(ctx.withClassLoader(
                                        appCtx.getClassLoader()));
                            } catch (Throwable ignore) {
                            }
                        }
                    });
            ctx.hookAllBefore(android.app.Activity.class, "onCreate",
                    new RuleContext.BeforeBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            try {
                                if (retryCount.incrementAndGet() > 60) return;
                                Object self = param.thisObject;
                                ClassLoader loader = self != null
                                        ? self.getClass().getClassLoader()
                                        : ctx.classLoader;
                                if (loader != null) {
                                    install(ctx.withClassLoader(loader));
                                }
                            } catch (Throwable ignore) {
                            }
                        }
                    });
        } catch (Throwable t) {
            retryHooked = false;
            ctx.log("番茄免费小说：重试挂载失败 " + t);
        }
    }
}
