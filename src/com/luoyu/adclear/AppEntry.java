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
            return "开屏广告 · 竞价 SDK 全部断开\n"
                 + "首页弹窗 · PopupAdWindow 不创建\n"
                 + "摇一摇误触跳转\n"
                 + "首页横幅：走 XBanner 列表过滤\n"
                 + "跳过方式：原生 e0() 三段兜底";
        }
        if ("ctrip.android.view".equals(pkg)) {
            return "开屏广告 · 首页 Presenter 请求入口已断\n"
                 + "只拦 Presenter 入口，不碰 adlib 初始化\n"
                 + "跳过方式：走原生 onNoAd() 无广告分支\n"
                 + "不碰启动链与订票支付业务";
        }
        if ("com.douban.frodo".equals(pkg)) {
            return "开屏广告 · f33.q 聚合入口已断（立即回无广告）\n"
                 + "开屏竞价 · AdDataManager.W 竞价旁路\n"
                 + "开屏控制 · kua.f/c 兜底不展示\n"
                 + "第三方 SDK · 穿山甲/优量汇/华为加载拦截\n"
                 + "跳过方式：走应用自身 noSplash 分支进主页";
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
            return "广场信息流广告帖 · 穿山甲/优量汇加载入口已断\n"
                 + "失败回调走无广告分支，信息流不插广告\n"
                 + "只拦广告，不碰聊天/匹配";
        }
        if ("com.baidu.netdisk".equals(pkg)) {
            return "开屏广告 · 决策闸门 isShowSplash 强制不展示\n"
                 + "热启动开屏一并关，展示入口回调完成兜底\n"
                 + "只拦广告，不碰会员/限速/文件传输";
        }
        if ("com.dongqiudi.news".equals(pkg)) {
            return "开屏/首页弹窗广告 · WindMill 聚合加载入口已断\n"
                 + "下游穿山甲/优量汇/快手/百度一并拦截，缓存物料不展示\n"
                 + "爱加密加固走 SDK 层拦截，不碰会员与比赛业务";
        }
        if ("com.sina.weibo".equals(pkg)) {
            return "开屏广告 · hasFlashAd 闸门强制不展示，加载入口已断\n"
                 + "信息流广告帖 · 数据入口过滤 isAd 广告帖\n"
                 + "自有 mobileads 系统拦截，不碰会员/付费";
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
