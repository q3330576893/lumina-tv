# LuminaTV 终极实施工单 v7（合并定稿）

> **本文件是唯一执行依据。** 它合并了两份材料，逐票对齐，不删条目、不合并歧义：
> - **材料 A**：`LuminaTV-AppleTV玻璃UI与播放内核-最终AI实施工单.md`（693 行，架构级方案：视觉系统 / LOGIN / SET / BROWSE / PLAY-01..10 / CI / 设备矩阵 / 回滚 / 文件范围 / 完成定义）
> - **材料 B**：`docs/device-findings-2026-11-27.md`（v1.24.20 真机实测 11 项 + 3 个诊断包炸出的缺陷 + 截图与诊断包证据）
>
> 合并原则：**材料 A 定架构与纪律，材料 B 定事实与优先级**。两者冲突时以实测证据为准（见 §3）。

---

## 0. 基线与执行纪律

### 0.1 基线（实施前必须重新核对，不得沿用本文数值）
- HEAD：`295f792`（`ci: 产物校验脚本对齐新 native 契约（包名 + 16 项 JNI）`）
- 版本：`versionName=1.24.20` / `versionCode=164`
- Android：`minSdk=26`、`targetSdk=35`、`compileSdk=36`、JVM 17
- 依赖：Media3 1.7.1、Jellyfin Media3 FFmpeg decoder 1.6.1+2、`dev.jdtech.mpv:libmpv:1.0.0`、Haze 1.5.0
- native 静态事实：mpv v0.41.0 / FFmpeg n8.1（**静态字符串证据，不等于设备播放能力**）
- 工作树：tracked 无未提交差异；存在既有未跟踪文件（`app/src/androidTest/`、`docs/native-alternatives.md`、多份审阅 md），**不得清理或覆盖**

### 0.2 执行纪律（违反任一条即为无效交付）
1. 开工前重读 HEAD、`git status`、目标文件哈希；工作树已有修改一律视为他人工作，**不覆盖、不清理、不 reset、不批量格式化**。
2. **先写纯逻辑测试和可控夹具，再改生产逻辑。** 需要 TV/音响/Surface/codec/HDR/字体/D-pad 的项必须进设备验收表。
3. 不授权修改范围外代码。每票必须列：修改文件、测试文件、验证命令、未验收设备项、回滚点。
4. 保留既有：账号 scope、请求 generation、`PlaybackLoadCoordinator`、retirement fence、缓存 revision、取消传播、轨道身份、`OriginAuthPolicy`、`ProgressQueue`、诊断脱敏、T/B/E/P 系列检查。
5. **不引入第三播放内核**；不把 Apple TV / Flutter / 桌面端实现直接复制进 Kotlin；不以"加大缓存""全局加模糊"当性能方案。
6. 没有证据时显示 `Unknown` / `未确认` / `设备待验`。**文件标签、codec 名、Maven 坐标、静态 configure 字符串都不能单独证明设备输出。**
7. 每阶段完成保留可回滚点；不把不相关 UI/播放器/构建改造混进一个不可回退的大提交。
8. **不得为了让测试通过而放宽断言**；不得关闭依赖校验；不得 `-dontobfuscate`。
9. 每票若无法安全实现：**停下报告**，不得静默降级。
10. 环境：`JAVA_HOME=C:/BuildTools/jdk-17.0.13+11`，Gradle=`C:/BuildTools/gradle-8.11.1/bin/gradle.bat`，参数 `--offline --no-daemon --console=plain --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2048m -Pkotlin.compiler.execution.strategy=in-process`

---

## 1. 证据等级（沿用材料 A §2.1，全票适用）

| 等级 | 含义 | 可否直接开票 |
|---|---|---|
| **A** | 当前工作树源码直接读到 | 可开票，但实施前须重定位行号 |
| **B** | 当前测试源码/构建配置接线直接读到 | 只证明夹具存在，不证明运行通过 |
| **C** | 官方文档或产品页明确说明 | 只能作设计/能力边界 |
| **D** | 静态风险或设计建议 | 需测试/截图/设备/性能数据才能升格为缺陷 |

### 1.1 不得误报为已完成（材料 A §2.2 全量保留）
- `docs/device-acceptance.md` 仍写明设备项未验收、ADB 为空、无 connectedAndroidTest 结果；音频/HDR/DV/真实 decoder/Surface 退休/双内核连播/D-pad/TalkBack/大字体/玻璃性能**不能写成 PASS**。
- `verifyOffline`、源码字符串守卫、Compose runtime 测试、HTTP/TLS 夹具**都不是**实机 codec/功放/Surface/字体裁切/TalkBack 通过证据。
- Media3 1.7.1 的版本证据有边界，**不要无条件升级**；本文固定 1.7.1。
- `dev.jdtech.mpv:libmpv:1.0.0` 的 wrapper 源码/tag/构建脚本比旧供应方可追溯，但**静态依赖 revision、patch、NOTICE、完整对应源码交付仍 BLOCKED**（见 `docs/native-sources.md`）。
- 资料中的 tvOS/Infuse/VidHub/Kodi/Jellyfin 功能只能作借鉴，**不能据此声称 Android/当前设备等价支持**。

---

## 2. 当前代码已有保护（禁止重复造票）

材料 A §3 的 10 条全部保留，逐条为开工前必读：

1. Media3 外部加载会 stop/clear → 等 decoder/native 退休 → 取 load permit → commit → setMediaSource/prepare；旧 generation callback 有门控。
2. mpv 字幕 JNI 与 native destroy 走串行 retirement；Surface 回调在退休前后有 load 检查；软解 fallback 会等原 load 销毁并重新抓最新 Surface。
3. `AudioOutputSnapshot.kt` 当前为有效 Kotlin（139 行）；快照按 账号/媒体/片源/音轨/引擎/route revision/generation 绑定；未知输出不伪装成 PCM 或已点亮功放。
4. Media3 soft 音频路径已接实际 sink/renderers factory（不是只改菜单）；mpv 按音频模式与设备 caps 生成 `audio-spdif` 候选。
5. watchdog 使用播放器相对坐标 + 时间线校准 + load identity；position/duration 未知时不伪造片尾；Progress/Stop 用同一 timeline sample。
6. seek 不能用命令值伪造观察位置；EOF seek 用新 load/Restore 语义；字幕/音轨记忆按 source/inventory/track identity 匹配。
7. 外置字幕有大小/时间/VTT 验证边界；字幕失败降级为空轨，不把视频源升级为致命错误。
8. 登录已有二维码配对、最近服务器、探测预算、尝试代次、生命周期取消；设置实际用 `SettingsScreen` 内私有 category rail（**七类不是六类**）。
9. 首页已有账号/类型/小时稳定性、媒体库状态、曝光与部分 request generation 保护。
10. CI 已有 unsigned Release、signed Release、证书指纹、APK SHA-256、版本/tag 约束、R8 mapping 与 artifact 步骤；最新 HEAD 已补 Linux AAPT2 校验条目。

> **补充（材料 B 实测确认）**：v1.24.20 的 CI 已**真实跑通**（run 45989085046 success），签名包已发布（`v1.24.20`，证书 `a2a7bee2…`）。这是材料 A 写作时尚未发生的事实，可升格为已验证。

---

## 3. 冲突裁决（材料 A vs 材料 B）

| # | 冲突点 | 材料 A 立场 | 材料 B 实测 | **裁决** |
|---|---|---|---|---|
| C-1 | **空密码登录** | LOGIN-01 写"不要假设所有 Emby 账号都必须非空密码；**先用纯逻辑夹具确定**允许的服务器行为"（视为待定） | 用户实测：部分服务器账号无密码，留空即可登录；当前被强制拦截 | **以实测为准：必须支持空密码。** 不再"确定规则"，直接实现 + 补断言 |
| C-2 | **玻璃效果强度** | §12 批次 D 要求"仅在设备证据达标后才启用 FULL glass"；§4.3 允许 focus 1.02–1.04 缩放 | ⑥ 实测：焦点移动整屏卡顿、海报抖动（当前效果已造成卡顿） | **先降级再谈升级**：在 ⑥ 修复前，不得新增任何 blur/缩放；⑥ 修完后按 EffectTier 重评 FULL 是否允许 |
| C-3 | **诊断能力** | PLAY-10 只写"诊断事实层"要求展示字段 | 实测：异常类名被 R8 混淆成 `A0`、httpStatus 为 null、decoderName 为 null、native 版本恒 `UNKNOWN` | **材料 B 优先**：诊断采集能力必须先修（批次 0），否则 PLAY-10 的"事实层"是空壳 |
| C-4 | **播放失败归因** | PLAY-01/02/03 从结构上修 permit/watchdog/错误分流 | 实测：首次播放必失败，`failurePhase=连接`、`httpStatus=null` | **两条线合并为一张票**（PLAY-01+02+03+B④），但**必须先有可读异常**才能定位，故依赖批次 0 |
| C-5 | **搜索页** | BROWSE-P1 §7.2 只讲输入焦点与分页完整性 | 实测：⑦ 片名被裁且要聚焦才显示；⑧ chips 双层重影 | **先修可见缺陷（⑦⑧），再谈焦点与分页重构**；否则重构会掩盖 bug |
| C-6 | **主页** | BROWSE-P1 §7.1 给的是原则（初始焦点、Hero 抽样、行类型） | ⑨ 用户要求具体布局：左大标题 + 右海报 + 下方一排缩略图，**去掉继续观看** | **合并为一张设计票**：以 ⑨ 的布局为验收目标，以 §7.1 的原则为约束 |
| C-7 | **音频直通** | PLAY-08 要求"设备报告/已配置/未确认"三种语义分开 | 实测：`audioSupport.passthrough=[]`、`maxChannels=2`，按钮可点但无效 | **合并**：先修探测（A6），再按 PLAY-08 的三态语义改 UI |

---

## 4. 合并后的批次结构（执行顺序即依赖顺序）

```
批次 0  诊断能力（解锁一切排障）        ← 必须最先，无依赖
   ├─ 0.1 诊断包权限 0660（B②）
   ├─ 0.2 诊断包可排障改造（B-A0）★核心
   ├─ 0.3 异常类名可读（B-A4，被 0.2 覆盖）
   └─ 0.4 native 版本上报修复（B-A5）

批次 1  播放正确性（P0，结构性 + 实测④） ← 依赖批次 0 的异常可读
   ├─ 1.1 PLAY-01 mpv 内部软解重取 permit
   ├─ 1.2 PLAY-02 watchdog 记账与 path 排除分离
   ├─ 1.3 PLAY-03 视频/音频错误分流
   ├─ 1.4 B④ 首次播放必失败（与 1.1–1.3 合并定位）
   ├─ 1.5 B① 空密码登录（LOGIN-01 子项，独立可发）
   └─ 1.6 B⑩ 音轨提示永不消失

批次 2  可见缺陷与卡顿（P1，先修 bug 再重构） ← 依赖批次 1 的错误分流（避免误判）
   ├─ 2.1 B⑥ 焦点移动整屏卡顿 + 海报抖动
   ├─ 2.2 B③ 手机整体卡顿（先测量）
   ├─ 2.3 B⑤ 海报片名区色块
   ├─ 2.4 B⑦ 搜索片名被裁
   ├─ 2.5 B⑧ 搜索页双层重影
   ├─ 2.6 B⑪ 详情页版本选择动画卡顿
   └─ 2.7 B-A6 音频直通能力探测（与 PLAY-08 三态语义合并）

批次 3  语义与状态机（P1） ← 依赖批次 2 的焦点模型稳定
   ├─ 3.1 LOGIN-02 连接流程状态机
   ├─ 3.2 LOGIN-03 登录影院级视觉
   ├─ 3.3 SET-01 语义化控件
   ├─ 3.4 SET-02 焦点契约
   ├─ 3.5 SET-03 材质与文本
   ├─ 3.6 SET-04 作用域与生效时机
   ├─ 3.7 PLAY-04 READY 无首帧状态机
   ├─ 3.8 PLAY-05 next episode 预热可复位
   ├─ 3.9 PLAY-06 buffer plan 与 source factory 对齐
   └─ 3.10 PLAY-07 音频 focus 与诊断 IO

批次 4  内容体验与视觉（P1/P2） ← 依赖批次 3 的 token 与焦点契约
   ├─ 4.1 B⑨ + BROWSE-P1§7.1 首页 Hero 改版（设计票，先出方案）
   ├─ 4.2 BROWSE-P1§7.2 搜索焦点与分页完整性
   ├─ 4.3 BROWSE-P1§7.3 详情主操作拆行与四态
   └─ 4.4 视觉系统落地（§5 四层材质 / EffectTier / TV token）

批次 5  能力、输出与诊断事实层（P1，设备门禁）
   ├─ 5.1 PLAY-08 能力/输出/Surface/HDR/DV 三态语义
   ├─ 5.2 PLAY-09 时间线/seek/字幕/进度一致性
   └─ 5.3 PLAY-10 诊断事实层（依赖 0.2 的采集能力）

批次 6  发布门禁（P0 release gate）
   ├─ 6.1 §9.1 新增测试接入 verifyOffline
   ├─ 6.2 §9.2 CI 与文档一致性（版本/坐标/来源/NOTICE）
   └─ 6.3 native 来源 BLOCKED 项收口

批次 7  设备验收（P0 release gate）
   └─ 7.1 §10 设备矩阵 99 项按编号逐项取证
```

### 4.1 每批完成判据
| 批次 | 判据 | 可否独立发版 |
|---|---|---|
| 0 | 诊断包能给出可读异常 + 完整 HTTP/decoder 事实 + 自检缺失清单 | ✅ 可（修的是诊断，不动播放语义） |
| 1 | 纯逻辑测试全绿；④ 有可复现定位与修复证据 | ✅ 可（P0 修复，建议单独发版观察） |
| 2 | 各项有机制说明 + 至少一处可测证据；③ 有测量数据 | ✅ 可 |
| 3 | 每票测试先绿；无既有测试回归 | ✅ 可（分批） |
| 4 | 布局方案经用户确认后实施；D-pad/大字号可用 | ⚠️ 需用户确认设计 |
| 5 | 仅设备证据达标项可启用；其余保持 Unknown | ❌ 需设备 |
| 6 | CI 全绿 + 文档一致 | ✅ 随发版 |
| 7 | 逐项 PASS/FAIL/BLOCKED，不得整包 PASS | ❌ 需设备 |
