package com.luoyu.adclear.rules;

import android.view.View;
import android.view.ViewGroup;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Field;

/**
 * Soul cn.soulapp.android 6.41.0（样本 6.45.0）—— 去开屏 + 广场信息流广告帖
 *
 * 6.45.0 APK 实测（证据见 intake ANALYSIS.md）：17 个 dex 明文、无加固壳；
 * 自有聚合层 cn.soulapp.android.ad，loader 接口 SoulExpressAdLoader/
 * SoulUnifiedNativeAdLoader/SoulRenderSplashAdLoader 实现
 * IAdLoader.loadAds()，实现类混淆（lb/e、ob/d、pb/d）、跨版本类名
 * 不可靠，不硬编码。下游实测：穿山甲 383 类、优量汇 176 类、
 * 京东联盟 JAD 1245 类（com.jd.ad.sdk，公开 API 未混淆）。
 *
 * 4.40 只拦穿山甲/优量汇，4.54 真机截图实锤两处漏网：开屏 JD 广告
 * （JADSplash）与广场信息流广告帖（JD 原生 JADNative 为最可能来源，
 * 聚合竞价谁赢谁展示，拦两家漏一家等于没拦）。4.54 起 SdkAdBlocker
 * 通用表补京东联盟组（JADSplash/JADNative/JADInterstitial/JADBanner
 * 的 loadAd+preloadAd），失败回调 onLoadFailure(int,String) 已进
 * RuleContext 回调名单，走聚合层无广告分支跳过开屏/不插帖。
 *
 * 兜底：广告帖 ViewHolder（AdPostViewHolder/AdExpressViewHolder，
 * 类名未混淆）onBind 后把 itemView 折叠隐藏——聚合层若走缓存物料
 * 或自有直客绕过 SDK 加载，帖子也露不出来。只动广告帖自己的
 * itemView，不动信息流数据与分页。
 *
 * 不拦 SDK 初始化（携程闪退教训），不碰聊天/匹配/激励。
 */
public class SoulRule implements AppRule {

    public static final String PKG = "cn.soulapp.android";

    private static final String[] AD_HOLDERS = {
            "cn.soulapp.android.component.square.main.ad.AdPostViewHolder",
            "cn.soulapp.android.component.square.main.ad.AdExpressViewHolder"};

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "Soul";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        SdkAdBlocker.apply(ctx);
        int holders = 0;
        for (String holder : AD_HOLDERS) {
            if (ctx.after(holder, "onBind", new RuleContext.AfterBody() {
                @Override
                public void run(RuleContext.Param param) {
                    hideItemView(ctx, param.thisObject);
                }
            })) {
                holders++;
            }
        }
        ctx.log("Soul：SDK 层开屏/信息流广告加载已拦截"
                + "（穿山甲 / 优量汇 / 京东联盟），广告帖兜底隐藏 "
                + holders + "/" + AD_HOLDERS.length);
    }

    /** 折叠广告帖 itemView（RecyclerView.ViewHolder.itemView） */
    private static void hideItemView(RuleContext ctx, Object holder) {
        if (holder == null) return;
        try {
            Object itemView = null;
            for (Class<?> c = holder.getClass(); c != null && c != Object.class;
                 c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("itemView");
                    f.setAccessible(true);
                    itemView = f.get(holder);
                    break;
                } catch (NoSuchFieldException ignore) {
                }
            }
            if (!(itemView instanceof View)) return;
            View v = (View) itemView;
            v.setVisibility(View.GONE);
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height != 0) {
                lp.height = 0;
                v.setLayoutParams(lp);
            }
        } catch (Throwable t) {
            ctx.log("Soul：广告帖兜底隐藏失败 " + t);
        }
    }
}
