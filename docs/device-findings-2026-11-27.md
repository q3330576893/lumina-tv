# 2026-11-27 真机实测问题清单（用户反馈 + 证据分析）

> 版本：v1.24.20 (164)。设备：海信 VIDAA（Android 14 / SDK 34，ro.build.type=user，电视）+ 小米手机（Android，型号 mondrian）。
> 本文档由监督方整理，供实施方（Codex）作为工单输入。**所有"已定位"结论都附了代码位置或诊断包证据；未定位的明确标注"待定"。**

---

## 一、证据文件位置

### 诊断包（已解压）
`.temp/diag/` 下三个包（来自用户提供的 `lumina.zip` → 内层 `婆家.zip`）：
- `lumina-diag-environment-3923536304478320581/`
- `lumina-diag-playback-2127559551848247795/`  ← 播放失败那次
- `lumina-diag-playback-6433163850531535436/`  ← 另一次播放失败

### 截图
`.temp/refs/`：
| 文件 | 对应问题 |
|---|---|
| `05-poster-title-colorblock.jpg` | ⑤ 海报下方片名区整块主题色 |
| `06-library-focus-jank.jpg` | ⑥ 媒体库焦点移动、海报抖动 |
| `07-search-poster-clipped.jpg` | ⑦ 搜索结果海报被裁、片名看不见 |
| `08-search-double-layer.jpg` | ⑧ 搜索页 chips 与"你好"双层重影 |
| `09-home-current.jpg` | ⑨ 当前主页（需改版） |
| `09b-home-topnav.jpg` | ⑨ 当前顶部导航 |
| `10-track-notice-persists.jpg` | ⑩ 音轨提示常驻不消 |

---

## 二、问题清单（11 项）

### ① 空密码服务器无法登录
**用户描述**：部分服务器账号没有密码，留空即可登录，现在登不进去。
**已定位**：`app/src/main/java/com/lumina/tv/ui/screens/LoginScreen.kt:728-744`
```kotlin
fun validateAndSubmit() {
    val h = host.isBlank(); val u = user.isBlank(); val p = pass.isBlank()
    hostBad = h; userBad = u; passBad = p
    localError = when { h -> "请填写服务器地址"; u -> "请填写用户名"; p -> "请填写密码"; else -> null }
```
密码被强制非空。同文件 `submit(name, password)`（283 行）只校验 host/user，**两条路径不一致**。

### ② 诊断包 0600，外部取不出（回归，最高优先）
**用户描述**：`/sdcard/Android/data/com.lumina.tv/files/diag/` 下 zip 权限 `-rw-------`，adb pull 报 Permission denied；v2.12 时为 `-rw-rw----`(0660)。
**已定位**：`app/src/main/java/com/lumina/tv/diag/DiagExporter.kt:179-210` `writeArchive()` 用 `out.outputStream()` 直接创建文件，未设权限。Android 应用进程 umask=0077 → 落成 0600。全仓无 `chmod`/`setReadable`（已 `git log -S` 核实，历史 0660 命中是 shader 文件误报）。
**注意**：分享入口（`DiagExportDialog.kt:99-106` FileProvider + ACTION_SEND）与「保存到其他位置…」（SAF）**都存在且可用**，用户走的是 adb 路径，所以没用到。

### ③ 手机整体卡顿（划一下卡一下）
**用户描述**：选影片、进媒体库、返回主页都卡，比前几版更卡，是"最卡顿的一个版本"。
**状态**：**未定位**。用户确认是 UI 层面卡顿（不是视频播放卡）。可能与 ⑤⑥⑧ 同源（玻璃/阴影/焦点特效 + 重组）。
**需要**：Perfetto / `Choreographer` 掉帧统计，或先用 `T12` 的采集方案在手机上跑一次。

### ④ 每次第一次播放都失败
**用户描述**：手机和电视都试了，每次第一次播放都失败，需要切换片源 / 换音轨 / 换内核才能播。
**诊断包证据**（`lumina-diag-playback-2127559551848247795/errors.json`）：
```json
"loadFailure": {"state": "failed", "exceptionType": "A0", "httpStatus": null},
"failurePhase": "连接", "engine": "media3",
"audioSupport": {"maxChannels": 2, "passthrough": []},
"finalReason": "当前片源的播放路径均已失败，请重试或更换片源、音轨"
```
**已确认的三个问题**：
1. **`exceptionType: "A0"` 是 R8 混淆后的类名** → release 包里异常类型完全不可读，诊断价值归零。这是**诊断缺陷**，必须先修（否则 ③④ 永远定位不了）。
2. **`native.mpv-version: UNKNOWN` / `ffmpeg-version: UNKNOWN`** → T20 加的"native 版本上报"实际不工作（读不到），需修。
3. **`audioSupport.passthrough: []`、`maxChannels: 2`** → 手机上报无任何直通能力，"优先直通"点了当然无效。需确认是真实能力（手机确实不支持）还是探测逻辑在 Android 14 上失效。
**待定**：连接阶段失败的真正原因（httpStatus 为 null）。`net.json` 显示 PlaybackInfo 均 200，`app.log` 显示 `final=/Videos/itm_.../stream` + 请求头 `X-Emby-Token`。需要修好 ② 和异常名后可复现定位。
**旁证**：`app.log` 有 `Loaded FfmpegVideoRenderer`（`PlayerScreen.kt:806` `setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)` + `setEnableDecoderFallback(true)`）。需确认视频是否真的落到 FFmpeg 软解（软解 1080p 在手机上会卡，也可能触发超时）。

### ⑤ 海报下片名区整块主题色（色块暴露）
**用户描述**：选中影片时，海报下方片名这一块全是主题色，色块露出来。
**状态**：**未定位到具体代码**。`Components.kt:431 PosterCard(...)` 是入口，截图显示片名区有一整条不透明 accent 色，且比海报宽出一条。需按截图逐帧核对背景/渐变/尺寸。
**参考**：`.temp/refs/05-poster-title-colorblock.jpg`

### ⑥ 焦点移动整屏卡顿、海报抖动（Apple TV 式浮起）
**用户描述**：光标一换、遥控按一下，整个界面卡一下并跟着动；媒体库尤其明显，选中一个影片所有海报跟着抖。
**状态**：**未定位**。高度怀疑：焦点变化触发整个 LazyGrid 重组 / 每个卡片都参与焦点联动动画 / 阴影+缩放+模糊每帧重算。
**参考**：`.temp/refs/06-library-focus-jank.jpg`

### ⑦ 搜索页片名必须聚焦才出，且被裁切
**用户描述**：搜索界面片名直接展示即可，不要聚焦后才出（有 bug，海报太长导致片名看不到，选中也看不到）。
**状态**：截图 `07-search-poster-clipped.jpg` 显示海报卡片高度不足、片名区被裁在可视区外。**未定位具体代码**。

### ⑧ 搜索页双层 UI 重影
**用户描述**：「全部/电影/剧集/收藏/未看」等 chips 都有两层感觉，"你好"（最近搜索）分层最明显，一层偏白一层偏透明。
**状态**：截图 `08-search-double-layer.jpg` 明显可见双层边框/底色错位。高度怀疑玻璃面板被绘制两次（背景 + 前景各一层，或 offset 重复绘制）。**未定位具体代码**。

### ⑨ 主页改版（设计变更，非 bug）
**用户要求**：仿照 `.temp/refs/09-home-current.jpg` 所示的那款 App（别人的 App）：
- **左边**：大标题（剧名/大字号）+ 元信息（类型、年份、评分）+ 简介
- **右边**：大张海报/剧照
- **下方**：一排横向预览缩略图（围成一排）
- **去掉「继续观看」这一行**
**现状**：`09-home-current.jpg` / `09b-home-topnav.jpg` 是当前实现（全屏背景 + 下方继续观看行）。
**要求**：这是**布局重构**，需先出实现方案（结构、数据来源、焦点模型），确认后再改；不得顺手改其他页面。

### ⑩ 音轨提示常驻不消
**用户描述**：播放中点选一条音轨后出现"这条音轨的对应关系不确定，请选择下方播放器音轨"，一直停留，只有退出视频才消失。
**已定位**：`PlayerScreen.kt:4866` 直接赋值
```kotlin
playbackStatusNotice = "这条音轨的对应关系不确定，请选择下方播放器音轨"
```
而同文件已有带自动清除的辅助函数 `showTimelineNotice(message)`（`PlayerScreen.kt:958-965`，4 秒后 `if (playbackStatusNotice == message) playbackStatusNotice = null`）。此处**没走该函数**，所以永不清除。
**参考**：`.temp/refs/10-track-notice-persists.jpg`

### ⑪ 详情页「选择版本」右弹动画不流畅
**用户描述**：详情界面做了选择版本的 UI，点击后往右弹出去的效果不流畅。
**状态**：**未定位**。相关代码：`DetailScreen.kt:1836` 起「多版本选择弹层」，`DetailScreen.kt:1987` 有 `AnimatedVisibility(expandVertically/shrinkVertically, tween(180))`（这是展开区的动画）。"往右弹出"的动画需实施方自行定位并说明其实现（是 `AnimatedContent` / `slideInHorizontally` / 手写 offset 动画？），再决定优化方式。

---

## 三、诊断包揭示的额外缺陷（用户未提，但必须修）

| 缺陷 | 证据 | 影响 |
|---|---|---|
| release 包异常类型被混淆成 `A0` | `errors.json → exceptionType: "A0"` | 所有线上崩溃/播放失败无法定位 |
| native 版本上报恒为 UNKNOWN | `meta.json → engine.native.{mpv-version,ffmpeg-version} = UNKNOWN` | T20 的"版本可见性"实际未生效 |
| 诊断包里 mpv 从未初始化 | `mpvAvailable: not_probed`、`initialization: not_attempted` | 手机全程走 media3；需确认是否符合预期（auto 策略） |
| TMDB 请求 8 秒超时 | `net.json → /3/search/movie, /3/search/tv → InterruptedIOException @8001ms` | 搜索页可能因此更卡 |

---

## 四、实施纪律（每项都必须遵守）

1. 每项修改必须有**真实断言或可复现证据**，禁止"应该可以"。
2. 不得为了让测试通过而放宽断言；不得关闭依赖校验。
3. 不改版本号、不改依赖、不改 workflow（除本工单明确允许）。
4. 每项若无法安全实现，停下并报告，不得静默降级。
5. 全量验证：`:app:verifyOffline`（严格校验）必须 BUILD SUCCESSFUL。
6. 环境：`JAVA_HOME=C:/BuildTools/jdk-17.0.13+11`，Gradle=`C:/BuildTools/gradle-8.11.1/bin/gradle.bat`，参数 `--offline --no-daemon --console=plain --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2048m -Pkotlin.compiler.execution.strategy=in-process`
