package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;

import java.util.ArrayList;
import java.util.List;

/**
 * 规则注册表 —— 新 App 只需要在这里加一行。
 */
public final class RuleRegistry {

    private static final List<AppRule> RULES = new ArrayList<>();

    static {
        // ===== 已接入(作用域内)=====
        RULES.add(new LeiSuRule());
        RULES.add(new FengChaoRule());
        RULES.add(new CtripRule());      // ctrip.android.view  携程旅行（自研 adlib，Presenter 入口拦截）
        RULES.add(new CoolApkRule());
        RULES.add(new CainiaoRule());
        RULES.add(new TieLu12306Rule()); // com.MobileTicket 铁路12306（梆加固，倍孜 SDK 层拦截）
        RULES.add(new FanQieRule());     // com.dragon.read 番茄免费小说（阅读页底部横幅，不碰金币激励）
        RULES.add(new AppShareRule());   // info.muge.appshare AppShare（TradPlus 开屏/原生卡，不碰激励）
        RULES.add(new SoulRule());       // cn.soulapp.android Soul（广场信息流广告，穿山甲/优量汇 SDK 层拦截）
        RULES.add(new BaiDuWangPanRule()); // com.baidu.netdisk 百度网盘（开屏决策闸门 + SDK 层拦截）
        RULES.add(new WangYiYouXiangRule()); // com.netease.mail 网易邮箱大师（易盾加固，AnyThink/穿山甲/优量汇 SDK 层拦截）
        RULES.add(new WeiBoRule());      // com.sina.weibo 微博（信息流广告帖多信号过滤，开屏不拦保启动）
        // RULES.add(new DongQiuDiRule()); // 懂球帝已停用（4.51 真机仍闪退，爱加密反注入，撤规则保可用，源码保留不注册）
        // RULES.add(new ZhongGuoYiDongRule()); // 中国移动已停用（2026-12-13 反注入进程自杀闪退，用户放弃，源码保留不注册）
        // RULES.add(new Mu3icRule());   // com.robb3n.mu3ic    Mu3ic
        RULES.add(new DoubanRule());
        RULES.add(new HongGuoRule());
        RULES.add(new XiaoHongShuRule()); // com.xingin.xhs 小红书（保存图片不加帖子水印，不绕付费不碰账号）     // com.phoenix.read 红果免费短剧（信息流 FeedDrawAdManager 窄拦截，不碰激励/金币）      // com.douban.frodo 豆瓣（易盾加固，AdDataManager 总闸签名拦截+SDK 层+跳过键兜底）

        // ===== 待接入示例（复制 LeiSuRule 改包名与方法名后打开）=====
        // RULES.add(new BiliRule());
        // RULES.add(new ZhihuRule());
    }

    private RuleRegistry() {
    }

    public static List<AppRule> all() {
        return RULES;
    }

    /** 按包名找规则，没有返回 null */
    public static AppRule forPackage(String packageName) {
        if (packageName == null) {
            return null;
        }
        for (AppRule r : RULES) {
            if (packageName.equals(r.packageName())) {
                return r;
            }
        }
        return null;
    }

    /** 所有受支持的包名，写进模块说明和 LSPosed 作用域提示 */
    public static String[] supportedPackages() {
        String[] out = new String[RULES.size()];
        for (int i = 0; i < RULES.size(); i++) {
            out[i] = RULES.get(i).packageName();
        }
        return out;
    }
}
