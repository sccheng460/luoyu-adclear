package com.luoyu.adclear.rules;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 小红书 com.xingin.xhs —— 保存图片不添加帖子水印
 *
 * 样本：应用宝最新版 9.60.1（9601801，192,352,041 字节，
 * MD5 7f6b88f933fa1d2275b98a3814333022 与 CDN 文件名一致；
 * 用户版本 9.59.0，证据见 intake/xiaohongshu-9.59.0/ANALYSIS.md）。
 * 24 dex 明文、无壳（XhsApplication）。
 *
 * 保存水印链（调用图实测）：
 * ① 可见帖子水印：笔记详情保存 AsyncImageGalleryController$l
 *    → pw9/j.c（imageSave start）→ bp8/i（SaveImagesHelper）
 *    → bp8/d.subscribe → bp8/j.c/b 取水印 Bitmap（/mark/*.png）
 *    → bp8/j.a(Bitmap×4,Z,Z) Canvas 合成白底+作者水印。
 *    该签名全包唯一。拦 a 返回首参原图，保存走原图落盘。
 * ② 发布存相册水印：MediaSaveConfig.getDisableWatermark()
 *    （字段 disableWatermark，未混淆）强制 true；
 *    WaterMarkConfig.c()（enable 字段 d 的 getter，drawWaterMark
 *    oj4/j.f、he3/j.f 均先读它）强制 false，构造后字段 d 置 false。
 * ③ 隐形水印：yxa/l（MediaSaveWatermark）→
 *    ToolWatermark.embedImage/embedLiveCover（未混淆）嵌入，
 *    失败时原生走「save without watermark」回退。拦 embed 返回
 *    原生 error() 结果触发该回退，保存功能不受影响。
 * ④ 视频隐形水印：VideoWatermark.f(File,File,String) 返回
 *    失败码结果，调用方 yxa/l.d 失败时保存原视频。
 *
 * 只去水印：不绕付费、不碰账号/登录、不拦初始化、不动保存落盘
 * 本身。bp8.j 为混淆名（9.60.1 样本），装前校验 b/c 签名特征，
 * 对不上自动跳过该层、其余未混淆层照常，日志报各层安装结果。
 * 异常先取消小红书作用域保可用。
 */
public class XiaoHongShuRule implements AppRule {

    private final AtomicInteger composeCount = new AtomicInteger();
    private final AtomicInteger embedCount = new AtomicInteger();
    private boolean composeInstalled;
    private boolean configInstalled;
    private boolean embedInstalled;
    private int retries;

    @Override
    public String packageName() {
        return "com.xingin.xhs";
    }

    @Override
    public String displayName() {
        return "小红书";
    }

    @Override
    public void apply(final RuleContext ctx) {
        install(ctx);
        if (!composeInstalled && retries < 3) {
            retries++;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    install(ctx);
                }
            }, 2000L * retries);
        }
    }

    private void install(RuleContext ctx) {
        try {
            if (!composeInstalled) composeInstalled = installCompose(ctx);
        } catch (Throwable t) {
            ctx.log("小红书可见水印层安装异常: " + t);
        }
        try {
            if (!configInstalled) configInstalled = installConfig(ctx);
        } catch (Throwable t) {
            ctx.log("小红书配置层安装异常: " + t);
        }
        try {
            if (!embedInstalled) embedInstalled = installEmbed(ctx);
        } catch (Throwable t) {
            ctx.log("小红书隐形水印层安装异常: " + t);
        }
        ctx.log("小红书水印拦截安装：可见合成=" + composeInstalled
                + " 配置=" + configInstalled + " 隐形嵌入=" + embedInstalled);
    }

    /** ① 可见水印合成 bp8.j.a 返回原图（签名特征校验防误伤） */
    private boolean installCompose(final RuleContext ctx) {
        Class<?> clz = ctx.findClassOrNull("bp8.j");
        if (clz == null) return false;
        try {
            // 特征：同类须有 b(Context,Z)Bitmap 与 c(Context,String,Z)Bitmap
            clz.getDeclaredMethod("b", android.content.Context.class,
                    boolean.class);
            clz.getDeclaredMethod("c", android.content.Context.class,
                    String.class, boolean.class);
            Method m = clz.getDeclaredMethod("a",
                    Bitmap.class, Bitmap.class, Bitmap.class, Bitmap.class,
                    boolean.class, boolean.class);
            if (m.getReturnType() != Bitmap.class) return false;
            return ctx.hookMethod(m, new RuleContext.Body() {
                @Override
                public Object run(RuleContext.Param param) {
                    int n = composeCount.incrementAndGet();
                    if (n <= 5 || n % 20 == 0) {
                        ctx.log("小红书可见水印合成已绕过 count=" + n);
                    }
                    return param.args != null && param.args.length > 0
                            ? param.args[0] : null;
                }
            });
        } catch (Throwable t) {
            ctx.log("小红书 bp8.j 签名对不上，跳过可见层: " + t);
            return false;
        }
    }

    /** ② 发布存相册配置：disableWatermark=true、WaterMarkConfig 关闭 */
    private boolean installConfig(final RuleContext ctx) {
        boolean any = false;
        any |= ctx.forceReturn(
                "com.xingin.arch.model.note.config.MediaSaveConfig",
                "getDisableWatermark", Boolean.TRUE);
        Class<?> wmc = ctx.findClassOrNull(
                "android.xingin.com.spi.capa.commonedit.config.WaterMarkConfig");
        if (wmc != null) {
            // c() 为 enable 字段 d 的 getter（drawWaterMark 先读它）
            try {
                Method c = wmc.getDeclaredMethod("c");
                if (c.getReturnType() == boolean.class) {
                    any |= ctx.hookMethod(c, new RuleContext.Body() {
                        @Override
                        public Object run(RuleContext.Param param) {
                            return Boolean.FALSE;
                        }
                    });
                }
            } catch (Throwable ignore) {
            }
            any |= ctx.hookAllConstructorsAfter(wmc,
                    new RuleContext.AfterBody() {
                        @Override
                        public void run(RuleContext.Param param) {
                            try {
                                java.lang.reflect.Field f =
                                        param.thisObject.getClass()
                                                .getDeclaredField("d");
                                f.setAccessible(true);
                                if (f.getType() == boolean.class) {
                                    f.setBoolean(param.thisObject, false);
                                }
                            } catch (Throwable ignore) {
                            }
                        }
                    });
        }
        return any;
    }

    /** ③④ 隐形水印嵌入返回失败结果，走原生无水印保存回退 */
    private boolean installEmbed(final RuleContext ctx) {
        boolean any = false;
        Class<?> tw = ctx.findClassOrNull(
                "com.xiaohongshu.toolwatermark.ToolWatermark");
        if (tw != null) {
            for (String name : new String[]{"embedImage", "embedLiveCover"}) {
                any |= ctx.hookAllBefore(tw, name,
                        new RuleContext.BeforeBody() {
                            @Override
                            public void run(RuleContext.Param param) {
                                Object err = makeToolError(ctx);
                                if (err != null) {
                                    int n = embedCount.incrementAndGet();
                                    if (n <= 5 || n % 20 == 0) {
                                        ctx.log("小红书隐形水印嵌入已拦 count=" + n);
                                    }
                                    param.setResult(err);
                                }
                            }
                        });
            }
        }
        Class<?> vw = ctx.findClassOrNull(
                "com.xiaohongshu.toolwatermark.VideoWatermark");
        if (vw != null) {
            try {
                Method f = vw.getDeclaredMethod("f",
                        java.io.File.class, java.io.File.class, String.class);
                any |= ctx.hookMethod(f, new RuleContext.Body() {
                    @Override
                    public Object run(RuleContext.Param param) {
                        Object err = makeVideoError(ctx);
                        if (err != null) {
                            ctx.log("小红书视频水印嵌入已拦");
                        }
                        return err;
                    }
                });
            } catch (Throwable ignore) {
            }
        }
        return any;
    }

    /** ToolWatermark.error(String) 私有静态，原生失败结果 */
    private Object makeToolError(RuleContext ctx) {
        try {
            Class<?> tw = ctx.findClassOrNull(
                    "com.xiaohongshu.toolwatermark.ToolWatermark");
            if (tw == null) return null;
            Method error = tw.getDeclaredMethod("error", String.class);
            error.setAccessible(true);
            return error.invoke(null, "blocked by AdPass");
        } catch (Throwable t) {
            return null;
        }
    }

    /** VideoWatermark$e(int,String,String,a) 失败码结果 */
    private Object makeVideoError(RuleContext ctx) {
        try {
            Class<?> e = ctx.findClassOrNull(
                    "com.xiaohongshu.toolwatermark.VideoWatermark$e");
            if (e == null) return null;
            for (Constructor<?> c : e.getDeclaredConstructors()) {
                Class<?>[] pt = c.getParameterTypes();
                if (pt.length == 4 && pt[0] == int.class) {
                    c.setAccessible(true);
                    return c.newInstance(-1, "blocked by AdPass", "", null);
                }
            }
        } catch (Throwable ignore) {
        }
        return null;
    }
}
