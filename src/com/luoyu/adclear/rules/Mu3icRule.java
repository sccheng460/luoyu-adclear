package com.luoyu.adclear.rules;

import com.luoyu.adclear.AppRule;
import com.luoyu.adclear.RuleContext;

import java.io.File;
import java.io.FileOutputStream;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Mu3ic com.robb3n.mu3ic —— Pro 解锁（授权文件注入方案）
 *
 * ═══════ 逆向结论 ═══════
 *
 * 授权体系（com.robb3n.mu3ic.license）：
 *
 *   LicenseStore (rt5) 把授权状态存成【一组独立小文件】，
 *   目录：/data/data/com.robb3n.mu3ic/files/license/
 *
 *     license/
 *     ├── code          激活码明文
 *     ├── code-suffix   码后缀
 *     ├── credential    凭证
 *     ├── rebindable    "1"/"0" 是否可换绑
 *     ├── checked-at    上次校验时间戳
 *     ├── revoked-at    吊销时间戳
 *     └── codes.json    已购码列表（kotlinx 序列化）
 *
 * 查询结果类型（br9 接口）：
 *   yq9 已激活  ← 我们要的就是它
 *   wq9 本机无 Pro，但有买过的码
 *   zq9 请求太频繁
 *   vq9 连不上服务器
 *   xq9 离线模式
 *
 * ═══════ 破解思路 ═══════
 *
 * 不 hook 任何逻辑方法（p9b.h 有 1228 条指令，改错必崩），
 * 而是在 Application 初始化后，直接把授权文件写进 App 私有目录。
 * App 自己读这些文件时就会认为已激活。
 *
 * 之前三次失败的原因：
 *   4.8/4.9  hook qwa.getValue() → 378 个类共用，全局崩
 *   4.11     只改 g19.a 实例 → 那只管界面刷新，不是权限
 *   4.12     发 mu3ic://pro 深链 → 同样只写界面状态
 */
public class Mu3icRule implements AppRule {

    public static final String PKG = "com.robb3n.mu3ic";

    /** 授权目录（相对 App filesDir） */
    private static final String LICENSE_DIR = "license";

    /** Application 类，用于拿到 Context */
    private static final String APP_CLASS = "com.robb3n.mu3ic.Mu3icApplication";

    /** 伪造的激活码 */
    private static final String FAKE_CODE = "LUOYU-PRO-UNLOCK-2026";
    private static final String FAKE_CREDENTIAL = "luoyu-local-unlock";

    @Override
    public String packageName() {
        return PKG;
    }

    @Override
    public String displayName() {
        return "Mu3ic";
    }

    @Override
    public void apply(final RuleContext ctx) throws Throwable {
        final Class<?> app = ctx.findClassOrNull(APP_CLASS);
        if (app == null) {
            ctx.log("Mu3ic：找不到 Application 类");
            return;
        }

        // Application 初始化完成后写入授权文件
        ctx.after(APP_CLASS, "onCreate", new RuleContext.AfterBody() {
            @Override
            public void run(XC_MethodHook.MethodHookParam param) {
                try {
                    Object appObj = param.thisObject;
                    File filesDir = (File) XposedHelpers.callMethod(appObj, "getFilesDir");
                    if (filesDir != null) {
                        injectLicense(ctx, filesDir);
                    }
                } catch (Throwable t) {
                    ctx.log("Mu3ic：注入失败 " + t);
                }
            }
        });

        ctx.log("Mu3ic：授权文件注入已挂载");
    }

    /** 往 files/license/ 写入激活状态文件 */
    private void injectLicense(RuleContext ctx, File filesDir) {
        File dir = new File(filesDir, LICENSE_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            ctx.log("Mu3ic：无法创建 license 目录");
            return;
        }
        // 已经注过就不重复写，避免每次都触发磁盘写入
        File codeFile = new File(dir, "code");
        if (codeFile.exists()) {
            ctx.log("Mu3ic：授权文件已存在，跳过");
            return;
        }

        write(new File(dir, "code"), FAKE_CODE);
        write(new File(dir, "credential"), FAKE_CREDENTIAL);
        write(new File(dir, "rebindable"), "1");
        write(new File(dir, "checked-at"), String.valueOf(System.currentTimeMillis()));

        ctx.log("Mu3ic：已写入授权文件 → " + dir.getAbsolutePath());
        ctx.log("Mu3ic：code=" + FAKE_CODE);
    }

    private void write(File f, String content) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(content.getBytes("UTF-8"));
            out.flush();
        } catch (Throwable ignore) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignore) {
                }
            }
        }
    }
}
