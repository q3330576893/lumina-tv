# LuminaTV 1.24.53（194）双 ABI 发布清单

**BLOCKED，2026-12-29。** 发布负责人须在下次发布前完成以下人工核对与审批。来源证明、许可交付和重链接验证仍有缺口。T15 的 1.24.19（163）夹具及旧 `native-sources.*` 保留为历史记录。

## 比对范围

[机器清单](native-release-1.24.53.json)列出 APK、三个 AAR 及其 POM 的 SHA-256。每条 `entries` 的 `sha256` 为两个 APK 内解压后相同的库摘要，`inputSha256` 为右列输入的独立计算值。

- 已留存的 `LuminaTV-1.24.53-all.apk` 与 `ci-app-release.apk` 整包摘要一致。Build Tools 35.0.0 的 apksigner 验签通过，证书 SHA-256 为 `a2a7bee2c441ef764258601c258c9f6550c34824a59ed0893f388676b013cb7d`，与留存的 CI signed-check 报告相符。
- 未签名包来自本仓库 `6ee567b` 的离线 `:app:packageRelease`。aapt 对两包均读出 `com.lumina.tv`、194、1.24.53。两包生成时间及代码基线不同，本次只核对 native 内容。签名包的完整构建输入未独立复现。
- 两包均恰有 arm64-v8a、armeabi-v7a 各五个库，十项与仓库或本次 Gradle 缓存的 AAR 输入逐字节摘要相符。未用本地旧版 APK 作为基线。

## 每库依据和待补证据

| 两个 ABI 共用的库名 | 版本、来源与构建信息 | 许可依据及缺口 |
| --- | --- | --- |
| liberika_capi.so | [Erika Android C ABI v0.3.9](../third_party/erika/README.md)，[清单](../third_party/erika/MANIFEST.txt)记录 `ef9916e9b9e8c3cd1df00d83ec0dd5a796d9ec20`，lgpl 配置，FFmpeg 8.1.2 使用 `--disable-gpl --enable-version3` | [MPL-2.0](../third_party/erika/LICENSE) 及[静态依赖、字体、模型与重链接指引](../third_party/erika/THIRD_PARTY_NOTICES.md)，复用[随包许可](../third_party/erika/licenses/)。原发布 ZIP、各目标完整构建记录及替换 FFmpeg、FriBidi、SoundTouch 的重链接验证待补 |
| libc++_shared.so | 同一 Erika 包随附，Gradle 使用 pickFirst，已与两个 jniLibs 输入核对 | [LLVM 上游](https://github.com/llvm/llvm-project/blob/main/libcxx/LICENSE.TXT) Apache-2.0 WITH LLVM-exception。实际 NDK、revision、选项和对应 NOTICE 待查 |
| libffmpegJNI.so | [org.jellyfin.media3:media3-ffmpeg-decoder:1.6.1+2](https://github.com/jellyfin/jellyfin-androidx-media/tree/414d3fca8321b4875a5272f852a2abebe24b1bfe)，与 Erika 内嵌 FFmpeg 分列 | POM 声明 GPL-3.0。[根声明](../THIRD-PARTY-NOTICES.md)列出两个子模块候选提交。需补对应源码、补丁、工具链、实际 FFmpeg 配置与静态依赖声明 |
| libjnidispatch.so | [net.java.dev.jna:jna:5.14.0@aar](https://github.com/java-native-access/jna/tree/5.14.0)，Android dispatch | POM 声明 LGPL-2.1-or-later 或 Apache-2.0。待确认所选许可、libffi 来源和声明、实际提交、编译选项与补丁 |
| libandroidx.graphics.path.so | [androidx.graphics:graphics-path:1.0.1](https://cs.android.com/androidx/platform/frameworks/support/+/androidx-main:graphics/graphics-path/)，传递 AAR | POM 声明 Apache-2.0。待补 native 提交、工具链、选项、内含代码及对应 NOTICE |

## 放行步骤

1. 构建负责人在候选提交上分别留存 unsigned 和 signed 的 APK、校验报告、依赖输入与构建记录。对每包用 aapt 确认版本，用 ZIP 目录枚举所有 .so，按路径排序，逐一计算解压内容 SHA-256，对照机器清单和输入文件。拒绝缺失、重复、多余或漂移的路径，按 ABI 和库名记录差异，变更须重新审查。验签和证书固定另按[现有脚本](../scripts/check_release_artifact.py)执行。
2. 组件维护者逐库补齐上表证据，检查源码可获取性、替换与重链接步骤。合规审核人复核对应源码、适用许可、版权、NOTICE 和接收方交付方式，尤其要检查 Gradle 排除 META-INF 许可资源后的随包材料。记录证据位置、审核人和结论。
3. 设置页维护者与审核人逐项核对 [SettingsAbout.kt](../app/src/main/java/com/lumina/tv/ui/screens/settings/SettingsAbout.kt) 和根声明。当前设置页 11 项中有 Jellyfin 和 libc++，AndroidX 仅提示另核 native path，缺 Erika 和 JNA。根声明历史表仍含 mpv，本版依据为本页。放行前补齐并复核展示与交付材料。
4. 发布负责人在创建发布标签前核对上述记录并签批，签名产物复核后方可公开。[工作流](../.github/workflows/build-and-release.yml) 的 release 环境和结构校验未强制执行本清单，签名检查后会自动公开草稿。须先落实公开前的拦截和复核安排，缺证或未审批时保持 BLOCKED。现有检查通过不构成法律结论。
