# Lumina TV

面向客厅大屏的 Emby 客户端，Kotlin + Jetpack Compose，遥控器优先。
目标只有一个：**内容播得出来、界面看得清、失败说得明白**。

当前版本 **v1.24.21**（versionCode 165）· Android 8.0+（minSdk 26）

---

## 能力

| 模块 | 说明 |
| --- | --- |
| 双内核播放 | Media3 / mpv 协作，卡住时有界恢复：先保位重载 → 换片源 → 回落 mpv，每步有预算、必终止 |
| 失败归因 | 按 renderer / MIME / AudioSink / 协议分流；证据不足标 `UNKNOWN`，不猜成音频故障 |
| 音频直通 | 按编码、声道、采样率与当前输出设备判定；设备变化重算并提示，UI 标注「设备报告」 |
| 诊断 | 一键导出诊断包，含异常链、HTTP 状态与耗时、请求头指纹、解码器、时间线；缺字段自报不完整 |
| 浏览 | 首页全幅剧照 + 标题 Logo + 缩略图行；媒体库大分区 + 合集拼贴 + 海报行；搜索/详情四态分离 |
| 交互 | 方向键全路径显式定义；焦点 3dp 描边 + 1.04 缩放，不带动邻项 |
| 外观 | 四层材质（画布/内容/浮层/弹窗）；效果三档 FULL / REDUCED / OFF，OFF 为实体不透明 |

浏览页**不使用模糊玻璃**；系统模糊仅在 Android 12+ 且档位允许时启用，低版本走等效半透明层叠。

## 技术栈

Media3 ExoPlayer 1.7.1 · Jellyfin FFmpeg decoder 1.6.1+2 · `dev.jdtech.mpv:libmpv:1.0.0`（Maven 坐标，非 mpv 上游版本号）· Haze 1.5.0

## 构建

```bash
./gradlew :app:verifyOffline :app:assembleDebug          # 日常验证
./gradlew -PreleaseSigning=false :app:assembleRelease    # 未签名 Release（非发布指令）
```

不需要 `local.properties`、签名库或服务端密钥，SDK 可用 `ANDROID_HOME` 指定。
发布签名仅在 `-PreleaseSigning=true` 时启用，且要求 `LUMINA_KEYSTORE_PATH` / `LUMINA_STORE_PASSWORD` / `LUMINA_KEY_ALIAS` / `LUMINA_KEY_PASSWORD` 全部可用；缺失即失败，不回退 Debug 签名。

## 文档

- [更新记录](CHANGELOG.md)
- [native 依赖来源](docs/native-sources.md) · [第三方许可](THIRD-PARTY-NOTICES.md)
- [设备验收清单](docs/device-acceptance.md)

## 已知限制

- **设备验收未闭环**：离线构建与 JVM 检查不代表真机 codec / 功放 / HDR / 遥控器 / 大字号通过
- **native 来源部分闭环**：上游 tag、构建脚本、源码归档可追溯，完整对应源码交付（含静态依赖 revision/patch 与 NOTICE）仍未完成，不宣称完全合规
- **转码流时间线**：已区分播放器位置与内容位置并做观测校准，无法确认时保留 `timelineUnverified`；直放/remux/转码仍需真机样片覆盖
- **音频直通状态**：以设备报告为准，UI 显示「设备报告」不代表功放点亮

## 许可

见 [LICENSE](LICENSE) 与 [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)。本项目不提供媒体托管能力，需配合自建 Emby 服务端使用。
