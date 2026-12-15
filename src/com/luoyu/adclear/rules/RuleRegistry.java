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
        RULES.add(new DongQiuDiRule());
        RULES.add(new WeiBoRule());      // com.sina.weibo 微博（自有 mobileads 开屏闸门+信息流广告帖过滤）  // com.dongqiudi.news 懂球帝（爱加密加固，WindMill 聚合+穿山甲/优量汇/快手/百度 SDK 层拦截，2026-12-15 重新接入）
        // RULES.add(new ZhongGuoYiDongRule()); // 中国移动已停用（2026-12-13 反注入进程自杀闪退，用户放弃，源码保留不注册）
        // RULES.add(new Mu3icRule());   // com.robb3n.mu3ic    Mu3ic
        // RULES.add(new DoubanRule());  // com.douban.frodo    豆瓣

        // ===== 待接入示例（复制 LeiSuRule 改包名与方法名后打开）=====
        // RULES.add(new XhsRule());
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
