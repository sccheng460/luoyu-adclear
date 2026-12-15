package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

/**
 * 【已停用 4.52】懂球帝 com.dongqiudi.news 8.8.0 —— 去开屏 + 首页弹窗广告
 *
 * 4.51 真机收窄到只留下游 SDK 通用拦截仍闪退，判定爱加密加固反注入
 * （中国移动先例）。4.52 起 RuleRegistry 注销、scope.list 移除，
 * 撤规则保可用；本文件保留备查，不要重新注册。
 *
 * 2026-12-13 曾按用户要求移除，2026-12-15 用户重新下载要用，重新接入。
 * 8.8.0 官方包同版实测（证据见 intake ANALYSIS.md）：爱加密加固
 * （appComponentFactory=s.h.e.l.l.A，壳 dex 13.7KB + ijiami.dat 43MB），
 * 业务类静态不可见，走 SDK 层拦截。聚合层 ToBid/WindMill（manifest
 * 61 个 windmill stub Activity），下游穿山甲 / 优量汇 / 快手 / 百度
 * （manifest 组件实测）；AnyThink/TradPlus/倍孜/美数/UBIX/华为广告无痕迹。
 *
 * 策略（4.51 收窄保启动）：只走 SdkAdBlocker 下游通用拦截
 * （穿山甲实现类发现、优量汇、快手 AdLoader、百度 mobads）+
 * WindMill 插屏/原生/Banner，爱加密壳类后到靠 attach + loadClass +
 * 生命周期懒安装覆盖。
 *
 * 4.48 通用拦 WindMill 开屏卡白屏，4.49 改捕获 setSplashAdListener
 * 定向回调失败，4.50 真机实测开屏 native segfault 闪退
 * （BaseSplashActivity，取消作用域恢复正常）。4.51 起去掉 WindMill
 * 开屏捕获式拦截全套（setSplashAdListener/WMSplashAd hook），
 * 开屏广告可能残留，保启动优先，凭日志再迭代。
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
        // false = 不挂 WindMill 开屏捕获式拦截（4.50 真机 segfault）
        SdkAdBlocker.apply(ctx, false);
        ctx.log("懂球帝：下游 SDK 广告加载已拦截"
                + "（穿山甲 / 优量汇 / 快手 / 百度 + WindMill 插屏/原生/Banner，"
                + "WindMill 开屏不拦保启动）");
    }
}
