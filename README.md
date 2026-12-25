# AdPass

> 落雨和念念共创的去广告模块。原名「落雨去广告」，4.26 起更名为 AdPass；包名 `com.luoyu.adclear` 与仓库名不变，可覆盖安装。

多 App 合一的去广告 Xposed / LSPosed 模块。一个模块、一个开关面板，按包名分发规则，
每个 App 一套独立的 hook 策略，单条规则异常不影响其它 App。

- 包名：`com.luoyu.adclear`
- 当前版本：**4.74**（versionCode 86），4.74 对照 ViPass 首页收紧布局比例（标题/状态卡/统计卡/列表行/导航更紧凑，导航图标实心、统计图标彩色），规则不动；4.73 应用详情页（ViPass 风格）+ 页面风格三档（MIUIX/Material 3 Expressive/COUI）+ 小红书保存图片去帖子水印；4.72 主题设置（莫奈动态取色/浅深跟随系统/强调色预设/界面缩放），规则不动；4.71 解析 ViPass 1.4.2 布局参数微调界面，规则不动；4.70 修底部导航栏对齐（四等分格、图标文字居中、选中同色加粗、顶部分隔线），规则不动；4.69 界面改版 ViPass 风格
- 运行环境：需要支持 libxposed 现代 API 102 的 LSPosed（4.29 起从旧版 API 82 迁移）
- 架构：libxposed `XposedModule.onPackageReady` 入口 + 规则注册表，模块元数据在 `META-INF/xposed/`

---

## 支持的 App

| App | 包名 | 状态 | 处理方式 |
|---|---|---|---|
| 雷速体育 | `com.leisu.sports` | ✅ 可用 | 开屏 + 插屏 + 详情页原生广告卡片 |
| 丰巢管家 | `com.fcbox.hivebox` | ⚠️ 4.68 修入口判定待真机验证（4.65 日志实锤窄拦截0入口） | 6.1.0 梆梆加固+自有聚合/DSP 直客（无第三方 SDK）；4.57 撤 Fragment 展示层/直跳主页/SDK 层/同步失败回调；4.65 修安装记账失效点（两层分别记账重试）、窄拦截扩到热启动预加载/DSP 代理/数据源 + 缓存直显入口、跳过键全局 onResume 确切类名加固；首页横幅靠 XBanner 列表过滤 |
| 酷安 | `com.coolapk.market` | ✅ 可用 | 易盾加固，走 SDK 层拦截（穿山甲 / Sigmob） |
| 菜鸟 | `com.cainiao.wireless` | ✅ 开屏 | SDK 层拦截（穿山甲 / 优量汇 / 美数 / UBIX / 优酷泛钛）+ 开屏决策层三路报空（RTB / 阿里妈妈自渲染）+ 缓存预览禁用 + AdsActivity 兜底 |
| 铁路12306 | `com.MobileTicket` | ✅ 规则已接入 | 梆加固，倍孜 BeiZi 开屏 SDK 层拦截 |
| 携程旅行 | `ctrip.android.view` | ✅ 开屏 | 自研 adlib，Presenter 请求入口拦 + onNoAd 原生跳过，不碰启动链 |
| 豆瓣 | `com.douban.frodo` | ✅ 规则已接入（4.61 保守回退，待真机验证） | 易盾加固；只留 AdDataManager 总闸（签名特征定位 H/W，异步回无广告）+ 确切开屏页点跳过键只点一次；4.59 展示层卡开屏、4.60 finish 兜底疑似自动退出，均已撤 |
| 红果免费短剧 | `com.phoenix.read` | ✅ 规则已接入（4.67 开屏，待真机验证） | 开屏 SplashAdConfig 关停（priority 置空）+ 确切开屏页点跳过广告键；信息流整体解包多层：ExperimentUtil 六开关全关 + 九份广告配置通用关停 + 三 provider 插入拦 + 广告视图渲染隐藏 + getForceTime/forcedViewingTime 清零解除锁滑，不碰激励/金币/播放器/免广权益 |
| 小红书 | `com.xingin.xhs` | ✅ 规则已接入（4.73，待真机验证） | 保存图片不加帖子水印：可见合成 bp8.j.a 返回原图（签名校验）+ MediaSaveConfig/WaterMarkConfig 配置关 + ToolWatermark/VideoWatermark 隐形嵌入返回失败走原生无水印回退；只去水印，不绕付费、不碰账号 |
| 番茄免费小说 | `com.dragon.read` | ⚠️ 4.66 待真机验证（内嵌视频卡又现） | 阅读页底部横幅 + 正文内嵌卡/整页广告（阅读流动态请求/插入拦截）+ 4.66 短剧段落插入卡三层与 Mini 小卡、撤 canLoadAd 闸门（连带章前金币），不碰金币激励 |
| AppShare | `info.muge.appshare` | ✅ 规则已接入 | TradPlus 聚合开屏/原生广告卡/横幅/插屏拦截，不碰激励 |
| Soul | `cn.soulapp.android` | ✅ 规则已接入 | 开屏+广场信息流广告帖，聚合总闸 AdRequester 签名定位拦截（4.55，含 soulad 直客/离线缓存，激励放行）+ 穿山甲/优量汇/京东联盟 SDK 层 + 广告帖 ViewHolder 兜底隐藏 |
| 百度网盘 | `com.baidu.netdisk` | ✅ 规则已接入 | 开屏决策闸门强制不展示 + SDK 层拦截，不碰会员/限速 |
| 网易邮箱大师 | `com.netease.mail` | ✅ 规则已接入 | 易盾加固，AnyThink/穿山甲/优量汇 SDK 层开屏拦截，不碰邮件/会员 |
| 懂球帝 | `com.dongqiudi.news` | ⏸ 已停用移出作用域 | 爱加密反注入，4.48 白屏/4.50 segfault/4.51 收窄后仍闪退，4.52 撤规则保可用，源码保留 |
| 微博 | `com.sina.weibo` | ⚠️ 收窄保启动 | 只留信息流广告帖数据入口过滤（4.52 改 is_ad/adInfo/mAdObject 多信号判定，isAd() 只判 mblogtype 漏粉丝通广告帖）；4.53 轻量试开屏闸门 hasFlashAd/isReady 置 false（4.50 全套开屏 hook 致真机白屏已撤），不碰会员/付费 |

---

## 安装

```bash
# 1. 装模块（签名一致可直接覆盖升级）
adb install -r luoyu-adclear-4.18.apk

# 2. LSPosed → 模块 → 启用「AdPass」
#    作用域会自动勾选上面 4 个已接入的 App（见 res/values/scope.xml）

# 3. 重启目标 App
adb shell am force-stop com.leisu.sports
```

打开模块 App 可以逐个开关每个目标 App 的规则，面板会列出每个 App 本机安装状态与版本号、被拦截的广告位。打开即自动检查更新：发现新版自动下载（国内镜像优先、失败自动换源回退 GitHub），下载完成自动拉起系统安装确认（同版本不重复下载/拉起，横幅可手动点安装；首次需授权「安装未知应用」）。

---

## 从源码构建

不需要 Android Studio，也不需要 Gradle。只依赖 `javac`、`dx`、`aapt`、`apksigner`。

```bash
./build.sh 4.43 55      # 版本号 versionCode
# 产物：dist/luoyu-adclear-4.43.apk
```

依赖：

```bash
apt-get install -y openjdk-17-jdk-headless android-sdk-build-tools apksigner zipalign
```

`build.sh` 里已经踩过的坑都处理好了：

1. `aapt package` **不会**把 `classes.dex` 打进包，必须 `aapt add -f` 补一次，否则装上是空壳；
2. `aapt package` **必须**带 `-A assets`，否则丢 `assets/xposed_init`，LSPosed 认不出这是模块；
3. 签名证书 `ks.jks`（密码 `android`，别名 `key`）**不能换**，换了无法覆盖安装。

已核对：用本脚本重建 4.18，`classes.dex`、`resources.arsc`、`assets/xposed_init`
与线上 APK 逐字节一致，只有签名块时间戳不同。

## 自动构建（GitHub Actions）

和「落念看球」仓库同一套思路：**push 即自动出 APK**，并发布到 `latest` Release，手机可以直接下载覆盖安装。

- 工作流：`.github/workflows/android-apk.yml`
- 触发：push 到 `main` 且改动命中 `src/`、`res/`、`assets/`、`libs/*.jar`、`AndroidManifest.xml`、`build.sh`、`VERSION`，或手动 `workflow_dispatch`。
- 签名：用固定 keystore（`ANDROID_KEYSTORE_BASE64` secret 注入，别名 `key`、密码 `android`），**证书 SHA-256 与历史版本一致**，可直接覆盖升级。
- 产物：`luoyu-adclear-<版本>.apk`（带版本号）+ `luoyu-adclear.apk`（无版本号稳定链接）+ `SHA256SUMS`。
- 下载：Releases 页 `latest` → `https://github.com/sccheng460/luoyu-adclear/releases/latest`

> 发版流程：改好源码 → 改 `AndroidManifest.xml` 的 `versionName`/`versionCode` 与 `VERSION` → `git push` → Actions 自动构建并更新 Release。

---

## 代码结构

```
src/com/luoyu/adclear/
├── Hook.java              IXposedHookLoadPackage 入口，只按包名分发
├── RuleContext.java       hook 工具箱：block / forceReturn / doNothing /
│                          after / filterList / setStatic
├── AppRule.java           规则接口：packageName / displayName / apply
├── Config.java            开关存储（作用域即开关，不用已废弃的 XSharedPreferences）
├── Logger.java            [LuoyuAdClear] 统一日志
├── MainActivity.java      模块主界面（状态卡 / 统计 / 逐 App 开关）
└── rules/
    ├── RuleRegistry.java  注册表，加 App 只需一行
    ├── LeiSuRule.java     雷速体育
    ├── FengChaoRule.java  丰巢管家
    ├── CtripRule.java     携程（adlib 开屏）
    ├── DoubanRule.java    豆瓣
    ├── Mu3icRule.java     Mu3ic
    ├── CoolApkRule.java   酷安（SDK 层）
    ├── CainiaoRule.java   菜鸟（SDK 层）
    ├── SdkAdBlocker.java  穿山甲 / Sigmob / 优量汇 通用 SDK 拦截
    └── FvProbeRule.java   探针规则
```

### 加一个新 App

1. 新建 `rules/XxxRule.java` 实现 `AppRule`；
2. `RuleRegistry` 里加一行 `RULES.add(new XxxRule());`；
3. `res/values/scope.xml` 的 `luoyu_scope` 数组加包名。

第 2、3 步必须同时改：只改注册表 → LSPosed 列表里有但不加载；
只改 scope.xml → 自动勾了但规则不生效。

---

## 设计原则（重要）

这些是拿闪退换来的结论，写新规则时别重复踩：

1. **绝不用 `finish()` 代替应用自己的「跳过」**。
   雷速第一次闪退就是这么来的：启动页销毁了，但 MainActivity 从未入栈，进程无界面可恢复。
   要用应用原生的跳过方法（雷速 `SplashAdFragment.n1()`、丰巢 `e0()`、携程 `goNextStep()`）。
2. **不要强改广告总控的静态开关或 provider 列表**。
   雷速第二次闪退：清空 `AdManager` 的 provider 列表后 `SplashAdHelper.r(int)` 返回 0，
   走进异常分支。广告请求断在「加载入口」就够了。
3. **`after` hook 优于整体替换**。
   替换 `onCreate` 会跳过父类逻辑，用 `ctx.after` 让原方法跑完再插动作。
4. **返回值按原类型给**。
   `defaultFor()` 处理基本类型拆箱和 Kotlin 非空断言；列表类 getter 返回空集合而不是 `null`。
5. **业务层拦不住就往控件层兜底**。
   丰巢首页横幅的 `HomeBannerAdController.R()` 被多处直接调用，只拦业务方法无效；
   改在 `XBanner.setBannerData` 用 `filterList()` 过滤广告条目才干净。
6. **不要用 `XSharedPreferences`**。LSPosed 已废弃，模块列表会显示黄字警告。
   本模块 2.7 起改为「作用域即开关」，目标进程内不做跨进程配置查询。
7. **`MODE_WORLD_READABLE` 在 targetSdk ≥ N 直接抛 `SecurityException`**，别用来共享配置。
8. **加固 App 不要硬刚业务层**。携程 Robust/PatchProxy、酷安易盾、菜鸟爱加密，
   业务方法体被抽走或首行是 proxy 判断，静态定位不到就退到 SDK 层，类名稳定、拦截可靠。

---

## 验证

```bash
adb logcat -s LuoyuAdClear:I
```

正常加载会看到：

```
载入 雷速体育 规则，进程=com.leisu.sports
雷速体育 规则应用完成
```

排查闪退：

```bash
adb logcat -b crash -d | tail -80
adb logcat -d | grep -A30 "FATAL EXCEPTION" | head -60
```

栈里出现 `com.luoyu.adclear` 说明是规则本身抛异常；出现在目标 App 自己的类里，
说明拦截时机太早，先把对应 `SKIP_DELAY_MS` 调大重试。

---

## 下载

最新版 APK 见 [Releases](../../releases)。二进制归档在私有仓库 `luoyu-adclear-bin`。

## 说明

仅供个人学习与自用设备。所有 hook 都作用在已安装 App 的本地进程内，不改服务端、不绕付费。

## License

MIT，见 [LICENSE](LICENSE)。
