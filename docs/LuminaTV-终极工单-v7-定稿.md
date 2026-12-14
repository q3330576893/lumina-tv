# LuminaTV 终极实施工单 v7（定稿）

> **唯一执行依据。** 合并来源：
> - **M1**：`LuminaTV-AppleTV玻璃UI与播放内核-最终AI实施工单.md`（692 行，架构级）
> - **F**：`docs/device-findings-2026-11-27.md`（实测事实）
> - **D**：`.temp/V6-T25-ORDER-DRAFT.md`（草案）
> - **T26 对账**：Codex 逐字读完三份材料 + 实际打开 3 个诊断目录与 7 张截图后的裁决
>
> 裁决原则：**M1 定架构与纪律，F 定事实与优先级，冲突以实测为准。**
> 计数：M1 有 **18 个正式叶子票**；F 有 **16 个去重项**（11 项用户反馈 + 3 项诊断缺陷 + 2 项额外观察）；合并后 **11 个依赖批次 M00–M10**。

---

## 0. 基线与纪律

### 0.1 基线（开工前必须重核）
- HEAD `295f792`；版本 `1.24.20 / 164`
- `minSdk=26 / targetSdk=35 / compileSdk=36`，JVM 17
- 依赖：Media3 1.7.1、Jellyfin Media3 FFmpeg decoder 1.6.1+2、`dev.jdtech.mpv:libmpv:1.0.0`、Haze 1.5.0
- native 静态事实：mpv v0.41.0 / FFmpeg n8.1（**静态字符串，不等于设备能力**）
- 工作树：tracked 无差异；36 个未跟踪文件保留，**不得清理或覆盖**

### 0.2 纪律（违反任一即无效）
1. 开工前重读 HEAD、`git status`、目标文件哈希；他人工作不覆盖、不清理、不 reset。
2. **先写纯逻辑测试与夹具，再改生产逻辑。**
3. 每票列：修改文件、测试文件、验证命令、未验收设备项、回滚点。
4. 保留：账号 scope、generation、`PlaybackLoadCoordinator`、retirement fence、缓存 revision、取消传播、轨道身份、`OriginAuthPolicy`、`ProgressQueue`、诊断脱敏、T/B/E/P 检查。
5. 不引入第三内核；不照搬 Apple/Flutter 实现；不以"加大缓存/全局模糊"当性能方案。
6. 无证据显示 `Unknown` / `未确认` / `设备待验`。
7. 每阶段留回滚点；不混无关改造进不可回退的大提交。
8. 不得放宽断言、不得关闭依赖校验、不得 `-dontobfuscate`。
9. 无法安全实现 → **停下报告**，不静默降级。
10. 环境：`JAVA_HOME=C:/BuildTools/jdk-17.0.13+11`，Gradle=`C:/BuildTools/gradle-8.11.1/bin/gradle.bat`，`--offline --no-daemon --console=plain --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2048m -Pkotlin.compiler.execution.strategy=in-process`

---

## 1. 证据等级与不得误报

**等级**：A=源码直读 / B=测试与配置接线 / C=官方文档 / D=静态风险。

**不得写成 PASS**（M1 §2.2 全量保留）：
- `docs/device-acceptance.md` 设备项未验收、ADB 为空、无 connectedAndroidTest 结果
- `verifyOffline`、字符串守卫、HTTP/TLS 夹具 **≠** 实机 codec/功放/Surface/字体/TalkBack 证据
- Media3 固定 1.7.1，不无条件升级
- native 来源：wrapper 可追溯，但**静态依赖 revision/patch/NOTICE/完整对应源码仍 BLOCKED**
- 竞品/官方资料只作借鉴，不证明本机能力

---

## 2. 已有保护（禁止重复造票）

M1 §3 的 10 条全部保留（Media3 加载时序、mpv 串行 retirement、`AudioOutputSnapshot` 绑定、Media3 soft 音频真接线、watchdog 时间线、seek 不伪造、字幕降级、登录配对、首页稳定性、CI 已配）。

**已升级为已验证**（M1 写作时尚未发生）：v1.24.20 的 CI 真实跑通（run 45989085046 success），签名包已发布（证书 `a2a7bee2…`，APK SHA `8e528593…`）。

---

## 3. 关键证据升级（T26 实际打开诊断包挖出，D 升为 A/B）

| # | 新证据 | 出处 | 影响 |
|---|---|---|---|
| E-1 | **3 个诊断包全部来自 Redmi 手机**（`23013RK75C / mondrian / SDK34`） | 三份 `meta.json` | 电视反馈**无诊断证据**；M02 必须补电视样本，不得混称 |
| E-2 | **`Skipped 2747 frames`**、**`Davey! duration=18760ms`** | P643 `app.log:514,523` | ③ 卡顿有硬数据；M02 以此为基线 |
| E-3 | 主线程采样落在 资源/XML、LayoutInflater、混淆调用链 | P643 `app.log:560–604` | ③ 根因方向：**布局膨胀与资源解析**，不只是玻璃 |
| E-4 | `watchdog → pathFailed → 新 load → 路径耗尽` | P643 `app.log:81–84`、`pages.txt:1–8`、P212 `app.log:115–118` | ④ 有直接实证；`PlaybackPathFailures.kt:40–42` 排除同路径 → **恢复机制自己把路走死** |
| E-5 | 本地 mapping 有 `EmbyException -> q3.A0` | 本地 R8 mapping | `"A0"` 坐实为 EmbyException；但**缺与设备 APK SHA 绑定**，不能凭本地 mapping 宣布完成 |
| E-6 | 诊断包混合历史日志 + 当前 load + 上次会话 | 三包交叉 | M00 必须给每条事实加**来源标记**（本次/历史/上次会话） |
| E-7 | 最初为何 stall 仍 UNKNOWN | 现有日志 | ④ 的 S1 必须复现首个 stall，不能只让最终报错消失 |

---

## 4. 冲突裁决（20 条，全部决策点）

| # | 冲突 | 裁决 |
|---|---|---|
| C-01 | 空密码：M1 待定 vs F 实测 | **以实测为准，支持空密码**；M1"先确定规则"作废 |
| C-02 | 玻璃强度：M1 允许 FULL vs F 实测卡顿 | **先降级再谈升级**；M05 前不得新增 blur/缩放 |
| C-03 | 诊断粒度：M1 PLAY-10 粗 vs F 字段级 | **F 优先**，M00 先建采集能力 |
| C-04 | 播放失败：M1 结构性 vs F 现象 | **合并为 STARTUP-P0**（S1–S4） |
| C-05 | 搜索页：M1 焦点/分页 vs F 裁切/重影 | **先修可见缺陷（M04），再重构（M09）** |
| C-06 | 首页：M1 原则 vs F 具体布局 | **合并 `HOME-DESIGN-01`** |
| C-07 | 音频直通：M1 三态 vs F 探测为空 | 先修探测（M00/A6），再改 UI（M08） |
| C-08 | M1 §12 原批次顺序 | **删除**，改用 M00–M10 |
| C-09 | M1 回滚 vs 本单禁止 commit | 保留回滚**设计**，执行时由负责人建回退点 |
| C-10 | M1 需补 instrumentation 依赖 vs F 禁止改依赖 | **保持 BLOCKED**，不擅自扩范围 |
| C-11 | M1 文档版本一致 vs F 禁止改版本 | 只改**描述**不改版本号 |
| C-12 | M1 focus 缩放 1.02–1.04 vs F 抖动 | 允许 1.04，但**禁止同时动 padding/size/shadow** |
| C-13 | ⑥ 焦点抖动 vs SET-02 焦点契约 | 不同缺陷：⑥ 是渲染性能（M04），SET-02 是焦点恢复（M06） |
| C-14 | PLAY-01 与 ④ | 现包未证明触发 mpv 内部重试 → 并入但标"结构性风险，非现包实证" |
| C-15 | PLAY-04 与 ④ | 现包未证明进入 READY 无帧 → 保留 M07，不当既定事实 |
| C-16 | ⑤ 色块 vs 视觉契约 | M04 最小改动先修，M05 再统一材质 |
| C-17 | ⑨ 首页 vs BROWSE §7.1 | 合并 `HOME-DESIGN-01`；设计可在 M02 后启动，实施依赖 M04/M05 |
| C-18 | ③ 卡顿 vs M1 性能原则 | M02 先测量（E-2 已给基线），M04 修 UI 根因，M05 统一样式 |
| C-19 | TMDB 8s 超时 vs 搜索体验 | 归 M04"必要解耦"子项，不扩大为网络层重构 |
| C-20 | F 曾称"继续观看不需要"后撤回 | **以撤回为准**：保留继续观看，改为参考样式 |

---

## 5. 批次总览（11 批）

```
M00 诊断解锁
 ├─ M01 确定性小修
 └─ M02 复现与性能基线（空密码复现需先有 M01）
      ├─ M03 STARTUP-P0 ─→ M07 有限恢复 ─→ M08 输出/时间线/事实层
      └─ M04 UI 回归修复 ─→ M05 视觉基础统一 ─→ M06 登录与设置完整性
                                                  └─ M09 内容体验与首页设计
所有交付分别进入 M10 设备与发布总门禁
```

| 批次 | 包含 | 前置 | 完成判据 | 可独立发版 |
|---|---|---|---|---|
| **M00** | ②/A1；D:A0；A4；A5；A6 原始探测；PLAY-07 IO 有界；来源标记 E-6；产物身份绑定 | 源码与产物身份冻结 | 诊断包能给出可读异常 + HTTP/decoder 事实 + 缺失自检 + 来源标记；adb 可 pull | ✅ |
| **M01** | ①/A2 空密码（含 LOGIN-01 子项）；⑩/A3 提示生命周期 | M00 | 空密码真实可登；提示能自动消失 | ✅ |
| **M02** | ③/C1；④/C2 复现；⑥/⑪ 性能采集；TMDB 时序；电视样本；A6 输入 | M00；必要时 M01 | 带设备/APK SHA 的帧时间与首播复现记录 | ❌（测量批） |
| **M03** | ④/C2 + PLAY-01/02/03 → `STARTUP-P0` | M00 + M02 首播样本 | S1–S4 全绿；首次同路 watchdog 真 reload | ✅ |
| **M04** | ⑤/B1、⑥/B5、⑦/B2、⑧/B3、⑪/B4；③ 被确认的 UI 根因；TMDB 解耦 | M02；最小材质/焦点规则冻结 | 五项缺陷各有根因说明 + 改后证据 | ✅ |
| **M05** | 四层材质、EffectTier、TV token、reduced motion、`ink/oled` 迁移基础 | M04 稳定；M02 基线 | FULL/REDUCED/OFF 行为一致，OFF 为实体 | ✅ |
| **M06** | LOGIN-01 余项、LOGIN-02/03、SET-01/02/03/04、七分类 IA | M01、M05 | 状态机、label/error/busy、D-pad/TalkBack 可用 | ✅（分批） |
| **M07** | PLAY-04/05/06 + FirstFrame/Prewarm/BufferFactory checks | M03 | 首帧有限收敛；预热可复位；factory 真接线 | ✅ |
| **M08** | PLAY-07 余项、PLAY-08/09、PLAY-10 余项；A5 读回；A6 能力 UI | M03；首帧部分依赖 M07 | 三态语义分离；时间线一致；事实层可用 | ❌ 需设备 |
| **M09** | BROWSE-P1 余项；⑨/D1 → `HOME-DESIGN-01`；版本信息层级；字幕预览 | 设计可 M02 后启动；实施依赖 M04/M05 | 布局经用户确认 + D-pad/大字号可用 | ⚠️ 需确认设计 |
| **M10** | M1 §9/§10/§12-D/§15；99 项矩阵；Release/签名/来源/NOTICE/文档一致 | 各批次 | 每项 PASS/FAIL/BLOCKED，不得整包 PASS | ❌ 需设备 |

---

## 6. 逐批详细票

### M00 诊断解锁（最高优先，解锁一切排障）

#### M00-1 诊断包权限 0660（②/A1）
- 位置：`diag/DiagExporter.kt:179-210` `writeArchive()`
- 现状：`out.outputStream()` 直接建文件，umask=0077 → 0600；adb pull `Permission denied`
- 要求：写完后 `Os.chmod(path, 0660)`（或 `setReadable/setWritable(true,false)`）；`diag/` 目录可遍历
- 禁止：MODE_WORLD_READABLE、改写到公开目录、跳过 `LogRedactor`
- 失败处理：权限设置失败不得让导出失败，记 `permissions=unknown`
- 断言：`Os.stat(file).st_mode and 0x1FF == 0o660`；zip 可解；脱敏仍生效；FileProvider 分享仍可用

#### M00-2 诊断可排障改造（D:A0，本单核心）
- 实证缺陷：`exceptionType:"A0"`、`httpStatus:null`、`decoderName:null`、`mpvHttpHeaders:null`
- 新增 `playback-failure.json`，**必须**含：
  1. **异常链**：每层 class（可读名）+ message + cause + 前 8 个栈帧
  2. **media3**：`errorCode` + `errorCodeName` + `rendererName` + `mediaPeriodId`
  3. **HTTP**：url（主机+端口+路径保留，token/api_key 脱敏）、status、contentType、**redirectChain**（每跳 status+host）、attempts、**timings**（dns/connect/tls/firstByte/total）
  4. **请求头**：只记名字 + 长度 + 值指纹（如 `X-Emby-Token(len=32, sha8=ab12cd34)`）
  5. **解码器**：name、mime、hardwareAccelerated、initResult、**fallbackHistory**
  6. **音频**：探测原始返回值（API 名 + 返回内容）+ 最终路径
  7. **时间线**：`load_started` 到失败各阶段 ms，与 sessionId/generation/loadIdentity 对齐
  8. **环境**：native 版本、ABI、HDR 能力、引擎与选择原因
  9. **来源标记（E-6）**：每条事实标 `current` / `historical` / `lastSession`
- **自检**：缺字段写入 `diagnostics-gap.json`；UI 明示"本次诊断包不完整：缺 N 项"
- 约束：类名/状态码/URL 主机/错误码**不得**被脱敏或混淆掉；token/密码/cookie 永不出现
- 断言：构造"本地不可达端口"+"HTTP 404"两种失败，字段齐全且 token 已脱敏

#### M00-3 异常类名可读（A4，与 M00-2 合并实施）
- `-keepnames class * extends java.lang.Exception`（仅诊断相关），或改用白名单映射
- 禁止 `-dontobfuscate`；体积增量须报告
- 断言：release APK 里 `exception.class` 非 `A0`；并**把 mapping 与 APK SHA 绑定记录**（E-5）

#### M00-4 native 版本上报（A5）
- 实证：`engine.native.{mpv-version,ffmpeg-version} = UNKNOWN`
- 修到能真实读回（`mpv-version` 属性或 JNI 方法）；区分"未初始化"与"读取失败"
- 断言：取值为 `v0.41.0` / `n8.1` 形态

#### M00-5 直通能力原始探测（A6 前半）
- 实证：`audioSupport:{maxChannels:2, passthrough:[]}`
- 记录探测输入（API 名 + 原始返回），确认 Android 14 上是否失效
- 不改音轨选择语义；UI 侧改动留给 M08

#### M00-6 诊断 IO 有界（PLAY-07 前半）
- logcat 读取与 process destroy 必须有端到端 deadline；单 in-flight；超时关流
- 不得先读 EOF 再计时

---

### M01 确定性小修

#### M01-1 空密码登录（①/A2）
- 位置：`LoginScreen.kt:728-744`；`submit()`（283 行）只校验 host/user
- 要求：密码可为空；地址/用户名必填；401 仍提示"账号或密码错误"
- 断言：「空密码通过」+「地址/用户名缺失仍拦」

#### M01-2 音轨提示生命周期（⑩/A3）
- 位置：`PlayerScreen.kt:4866` 直接赋值，无清除路径
- 要求：改用 `showTimelineNotice()`（958-965，4s + identity 判断）；用户选定明确音轨后立即清除
- 断言：「到期清除」「选轨后立即清除」「旧定时器不误清新提示」

---

### M02 复现与性能基线（测量批，不改产品逻辑）

- ③：用 E-2 基线（2747 掉帧 / 18.76s Davey）在**手机与电视**分别采集：页面级帧时间、最长帧、卡顿操作序列
- ④：按 S1 复现首个 stall，记录 `load_started → BUFFERING → stall → pathFailed → 新 load → 耗尽` 全链
- ⑥/⑪：焦点移动与弹层动画的帧时间（是否触发重组/重测量）
- TMDB：8s 超时对搜索的影响量化
- **必须产出**：设备型号 + APK SHA + mapping 绑定 + 原始 trace 路径

---

### M03 `STARTUP-P0：首次播放失败、物理 load 所有权与有界恢复`

四子项，缺一不可：
- **S1 原始故障**：复现④，定位首个 BUFFERING stall（不能只让最终报错消失）
- **S2 PLAY-02**：失败观察不立即剥夺首次同路重试；证明第二个 load 真进入准备（E-4 已证当前会排除同路径）
- **S3 PLAY-03**：按 renderer/MIME/AudioSink/协议分流；`audioSupport=UNSUPPORTED` 不得覆盖 video failure；UNKNOWN 不伪装成音频错误
- **S4 PLAY-01**：mpv 内部物理 retry 重新取得并回传 permit；取消/retirement failure/旧 Surface 均不可越权（标注：结构性风险，非现包实证）

验收：`P0PermitChecks` + `P0RendererRoutingChecks` 全绿；首次同路 watchdog 真 reload；路径不被提前排除。

---

### M04 UI 回归修复（先修 bug，不动大结构）

| 票 | 位置/现象 | 要求 |
|---|---|---|
| M04-1 ⑤ 片名色块 | `Components.kt:431 PosterCard`；截图 `05-*` | 片名区透明/渐变遮罩、与海报同宽；焦点态不得变实心 accent |
| M04-2 ⑥ 焦点抖动 | 截图 `06-*` | 定位是否全网格共享焦点状态；焦点动画只用 `graphicsLayer`，**不得改 padding/size**；邻项不得跟随移动 |
| M04-3 ⑦ 搜索裁切 | 截图 `07-*` | 片名常显、卡片高度容纳海报+片名、不裁切 |
| M04-4 ⑧ 双层重影 | 截图 `08-*` | 定位是否玻璃被画两次（背景+前景/offset）；修成单层；不得直接关玻璃 |
| M04-5 ⑪ 版本选择动画 | `DetailScreen.kt:1836` 起弹层 | 先说明实际实现，再只动 transform 不动 layout |
| M04-6 TMDB 解耦 | `net.json` 8s 超时 | 搜索不被 TMDB 阻塞（超时更短或异步补全），不重构网络层 |

---

### M05 视觉基础统一

- 四层材质契约（Canvas / Content / Floating / Overlay）
- `EffectTier`：FULL / REDUCED / OFF；OFF 必须实体 surface，无 blur/反射/高光/idle 动画
- TV token：安全边距、焦点 gutter、圆角、行高、运动时长
- reduced motion：取消漂移/轮播位移/大尺度缩放
- `ink/oled` 主题 key 迁移基础
- **冻结数值（M04 起即生效）**：
  - 焦点态**只允许** `border 3dp 白` + `scale 1.04`；**禁止** shadow/glow/elevation
  - 焦点动画 120–150ms，单属性 `Animatable`
  - 卡片圆角 12dp、间距 12dp、缩略图 16:9
  - 文字：片名 15sp/500，年份 12sp/400 `#9AA3B2`，行标签 13sp 灰
  - 浏览页**禁用玻璃**（仅浮层/弹层保留）

---

### M06 登录与设置完整性

- **LOGIN-01 余项**：持久 label、supporting text、`isError`、Password 键盘、IME Next/Done、contentDescription/stateDescription
- **LOGIN-02 状态机**：`Idle → Probing → Authenticating → PairPending/Connected → Error/Cancelled`；统一手动/最近服务器/配对的成功定义
- **LOGIN-03 视觉**：统一 ThemeRuntime/EffectTier；960×540 不压缩表单；窄屏上下结构
- **SET-01 语义化控件**：ToggleRow 整行 `toggleable` + checked/stateDescription；ChoiceRow 暴露当前值/候选数；disabled 暴露原因
- **SET-02 焦点契约**：`category+rowKey+itemIdentity+expansionState+accountScope`；展开/收起/删除/Back 均恢复；20 次快速切换不抢焦点
- **SET-03 材质与文本**：rail 轻浮层、内容组弱 tint、弹层最强分离；标题+两行说明；长 URL/IPv6 进弹层
- **SET-04 作用域**：每设置声明默认值/保存范围/是否即时生效/是否需新 load；浮层与设置页同源
- 七分类 IA 重排（账号与服务器 / 外观与玻璃 / 首页 / 播放 / 字幕与音轨 / 播放器与兼容性 / 关于与诊断）

---

### M07 有限恢复与资源计划

- **PLAY-04**：`WaitingSurface → RebindSurface → RecreateOnce → AlternatePath → Terminal` 五态；audio-only 排除；每 item/session 一次同参重建 + 一次备选
- **PLAY-05**：预热类型化状态 `Idle/Lookup/Found/NoNext/RetryableFailure/Cancelled`；所有退出路径复位；NoNext 才作墓碑
- **PLAY-06**：metadata→buffer tier→实际 source factory/extractor 对齐；不给 remember key 乱加 source 导致 decoder 重叠
- 测试：`P1FirstFrameChecks` / `P1PrewarmChecks` / `P1BufferFactoryChecks`

---

### M08 输出、时间线及诊断事实收口

- **PLAY-07 余项**：audio focus 夹具（transient loss ×2 → gain、用户 pause 插入、duck→gain）；HDMI/eARC/USB/蓝牙热插拔设备验收
- **PLAY-08**：能力表分五层（文件标签 / Media3 capability / mpv configured / 实际 audio-out params / 功放可观测）；`PASSTHROUGH`/PCM/offload/软解不得混为"直通"；SurfaceView 优先；Anime4K 仅在能力允许时启用
- **PLAY-09**：`LoadIdentity + TimelineCalibration` 全引擎共享；未知 offset/duration 关闭片尾推断；STRM/HLS/direct/transcode/resume/seek 分别记录
- **PLAY-10 余项**：诊断事实层按身份绑定、脱敏、有界；普通用户一句可行动说明，高级面板给全字段

---

### M09 内容体验与首页设计

#### `HOME-DESIGN-01`（⑨ + BROWSE §7.1 合并，用户已确认照参考 App）

**布局（三层叠加）**
1. **全幅背景**：Emby `BackdropImageTags` 铺满首屏，`Crop` 裁切，主体落右侧 1/3
2. **左侧渐变压暗**：三段 `0.92 → 0.55 → 0`，覆盖宽度约 40%
3. **内容层**：顶栏（压在图上，底部半透明）→ 标题块 → 底部缩略图行

**标题块**
- **优先 `clearlogo`**（Emby `Logo` 图片类型）；无 Logo 退化为文字 28–32sp/500
- 元信息一行：`类型/类型 · 年份-年份 · ★评分`
- 简介两行，超出省略

**缩略图行**
- 16:9、圆角 12dp、间距 12dp，一屏 6 个半（第 7 个露角暗示可滚）
- 焦点项：白 3dp 描边 + scale 1.04 + **内部进度条** + **"继续播放"小标签**（深底白字，圆角 4dp）
- 行标签"继续观看"在**缩略图下方**，13sp 灰
- **交互（按参考推断，若不符请指出）**：焦点移到缩略图 → Hero 切换为该片；OK → 继续播放；菜单键 → 详情

**媒体库页（用户确认照参考）**
- 大分区标题（28–32sp/500）："媒体库"、"电视-华语"等
- collection 卡：**多海报拼贴**（3–4 张叠），下方标签
- 片库行：竖版海报 + 片名（15sp）+ 年份（12sp 灰）；焦点项片名变白、其余灰

**约束**
- 不改数据层语义；复用现有 Home 数据
- 效果档位（API<31/低内存/无图）必须有静态回退
- 先出方案（结构/焦点模型/数据来源/降级），**确认后**再改代码

#### M09 其余
- BROWSE §7.2 搜索：输入不被抢焦点、分页预算提示、历史项删除落邻项
- BROWSE §7.3 详情：主操作拆行、四态分离（Loading/Empty/NotFound/Error）、未知时长不画确定比例
- 版本/片源选择器信息层级
- 字幕预览（依赖 PLAY-09）

---

### M10 设备与发布总门禁

- M1 §9.1 测试接入 `verifyOffline`（不另造绕开生产 wiring 的 fake）
- M1 §9.2：真实 `verifyOffline` + unsigned `assembleRelease`；版本/tag/APK SHA/证书绑定；文档一致（README/CHANGELOG/native-sources/NOTICE）
- native 来源 BLOCKED 项继续收口（revision/patch/NOTICE/源码归档）
- instrumentation：无设备/依赖时保持 BLOCKED
- M1 §10 设备矩阵 99 项逐项取证；每项只能 `PASS/FAIL/BLOCKED/inconclusive/未验收`

---

## 7. 文件范围（M1 §13 保留，实施时每票只改 in-scope）

**UI/视觉**：`Theme.kt`、`Motion.kt`、`GlassSurface.kt`、`Components.kt`、`DetailHeroParallax.kt`、`LoginScreen.kt`、`SettingsScreen.kt`、`SettingsTokens.kt`、`SettingsRows.kt`、`SettingsBackend.kt`、`SettingsAccount.kt`、`SettingsAppearance.kt`、`HomeScreen.kt`、`SearchScreen.kt`、`DetailScreen.kt`

**播放/数据**：`PlayerScreen.kt`、`MpvPlayerController.kt`、`LoadScopedIo.kt`、`PlaybackLoadCoordinator.kt`、`PlaybackPathFailures.kt`、`PlaybackRecoveryBudget.kt`、`PlaybackWatchdog.kt`、`PlaybackWatchdogPolicy.kt`、`MpvAudioFocusController.kt`、`MpvAudioDiagnostics.kt`、`AudioOutputSnapshot.kt`、`AudioOutputRenderersFactory.kt`、`AudioCapabilities.kt`、`TimelineCalibration.kt`、`PlaybackTrackIntent.kt`、`MediaSourceStrategy.kt`、`EmbyClient.kt`

**诊断**：`diag/DiagExporter.kt`、`diag/AppLog.kt`、`diag/NetLog.kt`、`diag/CrashStore.kt`、`diag/ProcessCrashHandler.kt`、`ui/components/DiagExportDialog.kt`

**测试/工程**：`app/src/test/java/com/lumina/tv/` 相关 checks；`app/build.gradle.kts`；`.github/workflows/build-and-release.yml`；`gradle/verification-metadata.xml`；`docs/*`；`README.md`；`CHANGELOG.md`；`THIRD-PARTY-NOTICES.md`

---

## 8. 完成定义（M1 §15 保留 + 本单增补）

1. M00：诊断包能定位失败（可读异常 + HTTP + decoder + 自检 + 来源标记），adb 可 pull
2. M01：空密码可登；提示能消失
3. M03：S1–S4 全绿；首次同路重试真发生
4. M04：五项缺陷各有根因 + 改后证据；③ 有设备帧数据
5. M05/M06/M09：FULL/REDUCED/OFF 行为一致；D-pad/TalkBack/大字号可用；首页布局经用户确认
6. M07/M08：恢复有界、无重试环、无 decoder 重叠；三态音频语义不混
7. M10：Release/签名/来源/文档一致；99 项逐项状态，不得整包 PASS
8. 每批有回滚点、变更清单、测试命令、未测项、剩余风险

**禁止的质量指标**：玻璃更重、缓存更大、codec 标签更多。
**要求的表现**：远距离可读、遥控可预测、失败可解释、切核不重叠、输出证据可信。

---

## 9. 待用户确认（3 项，已给默认答案）

| # | 问题 | 默认（无异议即执行） |
|---|---|---|
| Q-1 | 首页缩略图动作 | 焦点切换 Hero → OK 继续播放 → 菜单键进详情 |
| Q-2 | 首页大图策略 | 优先 backdrop 全幅；无 backdrop 用海报放大 + 更强压暗；clearlogo 优先于文字 |
| Q-3 | 是否扩范围补 instrumentation 依赖 / native 来源 | **不扩**，保持 BLOCKED，另开工单 |
