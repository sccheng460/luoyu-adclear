package com.luoyu.adclear;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

import com.luoyu.adclear.rules.RuleRegistry;

import java.util.ArrayList;
import java.util.List;

/** 一个受支持 App 的界面数据 */
public class AppEntry {

    public final String packageName;
    public final String displayName;
    public final Drawable icon;
    public final boolean installed;
    /** 本机安装版本号，未安装为 null */
    public final String installedVersion;
    public final String detail;

    private AppEntry(String pkg, String name, Drawable icon, boolean installed,
                     String installedVersion) {
        this.packageName = pkg;
        this.displayName = name;
        this.icon = icon;
        this.installed = installed;
        this.installedVersion = installedVersion;
        this.detail = detailOf(pkg);
    }

    /** 每个应用拦截了哪些广告位，展开卡片时显示 */
    private static String detailOf(String pkg) {
        if ("com.leisu.sports".equals(pkg)) {
            return "开屏广告 · 加载入口已断，不发起竞价\n"
                 + "插屏广告 · ScreenAdHelper 入口已断\n"
                 + "详情页原生广告卡片\n"
                 + "跳过方式：原生 n1()，退后台回来再跳";
        }
        if ("com.fcbox.hivebox".equals(pkg)) {
            return "开屏广告 · 自有聚合加载入口窄拦截\n"
                 + "开屏走原生跳过键，不强制跳主页\n"
                 + "首页横幅：走 XBanner 列表过滤\n"
                 + "不拦初始化，不碰取件派件业务";
        }
        if ("ctrip.android.view".equals(pkg)) {
            return "开屏广告 · 首页 Presenter 请求入口已断\n"
                 + "只拦 Presenter 入口，不碰 adlib 初始化\n"
                 + "跳过方式：走原生 onNoAd() 无广告分支\n"
                 + "不碰启动链与订票支付业务";
        }
        if ("com.douban.frodo".equals(pkg)) {
            return "开屏广告 · AdDataManager 总闸已断（异步回无广告）\n"
                 + "保守版 · 无展示层/finish 兜底，保启动第一\n"
                 + "缓存开屏 · 确切开屏页点原生跳过键（只点一次）\n"
                 + "跳过方式：走应用自身 noSplash 分支进主页";
        }
        if ("com.phoenix.read".equals(pkg)) {
            return "开屏广告 · 配置关停+点原生跳过广告键\n"
                 + "短剧信息流穿插广告 · 六开关全关+九配置关停\n"
                 + "插入拦+渲染隐藏+锁滑清零，可直接上滑\n"
                 + "不碰激励/金币/播放器";
        }
        if ("com.dragon.read".equals(pkg)) {
            return "阅读页底部横幅+正文内嵌卡+整页广告 · 请求/插入入口已断\n"
                 + "展示决策 checkCanShowBanner 强制不可展示\n"
                 + "只拦横幅与内嵌卡，不碰金币激励与阅读书架";
        }
        if ("info.muge.appshare".equals(pkg)) {
            return "开屏广告 · TradPlus TPSplash 入口已断\n"
                 + "详情页广告卡 · TPNative 原生广告已断\n"
                 + "只拦开屏/原生/横幅/插屏，不碰激励与下载";
        }
        if ("cn.soulapp.android".equals(pkg)) {
            return "开屏+广场信息流广告帖 · 聚合总闸已断（含直客/缓存）\n"
                 + "失败回调走无广告分支，信息流不插广告\n"
                 + "只拦广告，不碰聊天/匹配/激励";
        }
        if ("com.baidu.netdisk".equals(pkg)) {
            return "开屏广告 · 决策闸门 isShowSplash 强制不展示\n"
                 + "热启动开屏一并关，展示入口回调完成兜底\n"
                 + "只拦广告，不碰会员/限速/文件传输";
        }
        if ("com.dongqiudi.news".equals(pkg)) {
            return "已停用 · 爱加密反注入致真机闪退，撤规则保可用\n"
                 + "4.52 起移出作用域，不再注入懂球帝";
        }
        if ("com.sina.weibo".equals(pkg)) {
            return "信息流广告帖 · 数据入口多信号过滤（is_ad/adInfo）\n"
                 + "开屏闸门轻量置 false 试行（4.50 全套 hook 白屏已撤）\n"
                 + "不碰会员/付费";
        }
        if ("com.netease.mail".equals(pkg)) {
            return "开屏广告 · AnyThink/穿山甲/优量汇加载入口已断\n"
                 + "易盾加固走 SDK 层拦截，失败回调走跳过分支\n"
                 + "只拦广告，不碰邮件与会员";
        }
        if ("com.coolapk.market".equals(pkg)) {
            return "开屏/信息流广告 · AnyThink/穿山甲/优量汇/Mimo 加载入口已断\n"
                 + "易盾加固走 SDK 层拦截，含壳后懒安装\n"
                 + "失败回调走无广告分支";
        }
        if ("com.cainiao.wireless".equals(pkg)) {
            return "开屏广告 · 三路竞价报空 + 缓存预览禁用\n"
                 + "SDK 层拦截穿山甲/优量汇/美数/UBIX 等\n"
                 + "AdsActivity 兜底直达首页，不碰包裹业务";
        }
        if ("com.MobileTicket".equals(pkg)) {
            return "开屏广告 · 倍孜 BeiZi 加载入口已断\n"
                 + "跳过方式：回调加载失败走正常跳过分支\n"
                 + "只拦广告，不碰登录/购票/支付";
        }
        if ("com.xingin.xhs".equals(pkg)) {
            return "保存图片不添加帖子水印 · 可见水印合成已绕过\n"
                 + "发布存相册水印配置已关，隐形水印嵌入已拦\n"
                 + "只去水印，不绕付费、不碰账号";
        }
        return "已注册规则";
    }

    /** 扫描所有已注册规则，取应用真实名称与图标 */
    public static List<AppEntry> load(Context ctx) {
        List<AppEntry> list = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        for (AppRule rule : RuleRegistry.all()) {
            String pkg = rule.packageName();
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                String ver = null;
                try {
                    PackageInfo pi = pm.getPackageInfo(pkg, 0);
                    ver = pi.versionName;
                } catch (Throwable ignore) {
                }
                list.add(new AppEntry(pkg,
                        pm.getApplicationLabel(ai).toString(),
                        pm.getApplicationIcon(ai), true,
                        ver != null ? ver : ""));
            } catch (Throwable t) {
                // 未安装：仍然列出来，方便用户知道支持哪些
                list.add(new AppEntry(pkg, rule.displayName(), null, false, null));
            }
        }
        return list;
    }
}
