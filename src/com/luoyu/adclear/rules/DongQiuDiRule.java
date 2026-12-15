package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 懂球帝 com.dongqiudi.news 8.8.0 —— 去开屏 + 首页弹窗广告
 *
 * 2026-12-13 曾按用户要求移除，2026-12-15 用户重新下载要用，重新接入。
 * 8.8.0 官方包同版实测（证据见 intake ANALYSIS.md）：爱加密加固
 * （appComponentFactory=s.h.e.l.l.A，壳 dex 13.7KB + ijiami.dat 43MB），
 * 业务类静态不可见，走 SDK 层拦截。聚合层 ToBid/WindMill（manifest
 * 61 个 windmill stub Activity），下游穿山甲 / 优量汇 / 快手 / 百度
 * （manifest 组件实测）；AnyThink/TradPlus/倍孜/美数/UBIX/华为广告无痕迹。
 *
 * 策略：SdkAdBlocker 通用拦截聚合层与下游加载入口（WindMill 开屏
 * loadAdAndShow/loadAdOnly + showAd 拦缓存成行、插屏/原生/Banner、
 * 穿山甲实现类发现、优量汇、快手 AdLoader、百度 mobads），爱加密壳
 * 类后到靠 attach + loadClass + 生命周期懒安装覆盖，失败回调
 * onSplashAdFailToLoad(WindMillError,String) 走原生跳过分支。
 *
 * 与 8.7.5 旧规则的差异：不再拦 KsAdSDK.init（不拦初始化，携程
 * 闪退教训）；去掉 Instrumentation/Activity 类名模式拦截（开屏在
 * BaseSplashActivity 容器内、弹窗是 Dialog，均不经 Activity 启动，
 * 且模式会误伤正常页、有动任务栈风险，雷速教训）；华为广告 SDK
 * 8.8.0 已无组件，不再空拦。不碰会员/付费。
 *
 * 首页弹窗若为自有运营弹窗（非 SDK 物料），静态不可见、本规则
 * 拦不住，届时凭日志再迭代。
 */
public class DongQiuDiRule implements AppRule {

    public static final String PKG = "com.dongqiudi.news";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "懂球帝";
    }

    @Override
    public void apply(RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        ctx.log("懂球帝：SDK 层开屏/弹窗广告加载已拦截"
                + "（WindMill 聚合 / 穿山甲 / 优量汇 / 快手 / 百度）");
    }
}
