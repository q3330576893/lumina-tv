# V6-T17：prebuilt native 移植可行性调研

评估日期：2026-11-27（Asia/Shanghai）。所有网络时间以 UTC 保留；本报告仅调研。

## 结论

**可以复用别人的预编译内核，但本次没有找到可在当前 Kotlin/JNI 和行为契约不变时直接替换的产物；`can_swap_directly = NO`。** 这不是“Android 的 FFmpeg/libmpv 天生不能跨项目使用”的结论。可复用的有完整 libmpv AAR、原生 libmpv JAR 和音频 FFmpeg 扩展，但复用层级不同。依据如下各项源代码、发布元数据和本地产物静态检查。

关键阻点：17 个入口不只是方法数量，类名、JVM descriptor、实例句柄、7 个回调和生命周期都要一致；现有 libplayer 还直接依赖 shared FFmpeg。Findroid 1.1.0 更改 END_FILE 分发，是只改包名也不能保留行为的具体例子。 [E005](#e005) [E177](#e177)

**不把所有候选归为 GPL。** Media Kit 有关闭 GPL 的 default/full 配方，put.io 有声明为 LGPL 的音频扩展；但前者改变渲染与库拆分，后者不是视频内核。所有许可证均区分 wrapper、构建脚本、声明的 native 和尚未核实的依赖闭包。 [E092](#e092) [E135](#e135) [E041](#e041)

## 1. 方法与边界

先完成本地 JNI/ELF 核对，再开展候选查询。没有下载任何候选 native/AAR/APK，没有构建、执行 native、改 src/Gradle/依赖/版本、启动子代理、commit/push 或发布。只读取已存在 `.temp/ref/libmpv-1.0.4.aar` 及已存在发布 APK；新增证据位于 `.temp/T17-*`。仅 sources.jar 被联网下载，五份均核实没有 `.so/.a/.aar/.apk` 成员。

使用 `reverse-engineer-anything` 的观察/推断/未知分层方法；本会话未提供 REA 工具、PATH 无 readelf/objdump，故按工单许可使用 Python 标准库解析 ELF32/64 section header、SHT_DYNSYM 和 SHT_DYNAMIC。另用本机 JDK 17 `javap -s -p` 独立核对 JVM descriptors（只反汇编类文件，不编译）。所有静态结果均未冒充运行时验证。

联网证据均保存原始响应体、请求 URL、HTTP 状态、SHA-256、开始/结束 UTC 时间。超时没有 HTTP 响应时状态为 null，绝不写成 404；GitHub 403 与 VideoLAN 401 原样保留。`network-evidence.json` 是本次抓取，`reused-T15B-network.json` 是保留原抓取时间的 T15B 引用，文末索引可逐条定位。

## 2. JNI 契约（第一步结果）

### 2.1 精确本地身份与搜索边界

- 当前 AAR：`org.jellycine.mpv:libmpv:1.0.4`，SHA-256 `22c7e16003f59a03fd430063eb78036eb8cfb1844f9eb900387ee72c5fe7ce76`。
- 应用 `app/src/main` Kotlin 自有 `external fun` 声明为 **0**；控制器通过 `import org.jellycine.mpv.MPVLib` 使用 AAR 中的 **17** 个 native 声明。不能只搜 app 后错误得出“没有 JNI”。搜索命令/结果见 `.temp/T17-evidence/local-source-evidence.json`。
- 依赖候选源码路径：`.temp/T15B-evidence/wrapper/libmpv-android-920dd825f245d3b86fb964c7115948bf5b502b4b/libmpv/src/main/java/org/jellycine/mpv/MPVLib.kt`。它有完整声明，但其与 binary 的确切来源关系仍未知；下表以**实际 AAR classes.jar** 的 ACC_NATIVE/JVM descriptors 为准。
- 实际 Java 类：`org.jellycine.mpv.MPVLib`，17 方法全部为非 static 的 private final native；加载顺序为 `mpv` → `player`。`javap-current.txt` 与解析器的 17 个 descriptor 一致。
- 现有发布 APK 中 arm64 与 armv7 的 libplayer SHA 与 AAR 一致；app Gradle 当前只打包这两个 ABI。AAR 本身另含 x86/x86_64。

### 2.2 完整方法与导出的一一对应

下列方法的所属类全部为 **`org.jellycine.mpv.MPVLib`**。`Long/Int/Double/Boolean` 无问号者为 primitive；`Int? / Double? / Boolean?` 的返回值为 boxed Java 对象；`Unit` 为 void。参数中 `MPVLib` 为该类，`Context` 为 `android.content.Context`，`Surface` 为 `android.view.Surface`，`String` 为 `java.lang.String`。所有四 ABI 均一一匹配，missing=0、extra Java_ exports=0。

| Kotlin 方法签名（含全部参数/返回类型） | 实际 JVM descriptor | ELF 动态导出 |
|---|---|---|
| `nativeCreate(thiz: MPVLib, appctx: Context): Long` | `(Lorg/jellycine/mpv/MPVLib;Landroid/content/Context;)J` | `Java_org_jellycine_mpv_MPVLib_nativeCreate` |
| `nativeInit(instance: Long): Unit` | `(J)V` | `Java_org_jellycine_mpv_MPVLib_nativeInit` |
| `nativeDestroy(instance: Long): Unit` | `(J)V` | `Java_org_jellycine_mpv_MPVLib_nativeDestroy` |
| `nativeAttachSurface(instance: Long, surface: Surface): Unit` | `(JLandroid/view/Surface;)V` | `Java_org_jellycine_mpv_MPVLib_nativeAttachSurface` |
| `nativeDetachSurface(instance: Long): Unit` | `(J)V` | `Java_org_jellycine_mpv_MPVLib_nativeDetachSurface` |
| `nativeSetSurfaceDataSpace(instance: Long, dataSpace: Int): Unit` | `(JI)V` | `Java_org_jellycine_mpv_MPVLib_nativeSetSurfaceDataSpace` |
| `nativeCommand(instance: Long, cmd: Array<String>): Unit` | `(J[Ljava/lang/String;)V` | `Java_org_jellycine_mpv_MPVLib_nativeCommand` |
| `nativeSetOptionString(instance: Long, name: String, value: String): Int` | `(JLjava/lang/String;Ljava/lang/String;)I` | `Java_org_jellycine_mpv_MPVLib_nativeSetOptionString` |
| `nativeGetPropertyInt(instance: Long, property: String): Int?` | `(JLjava/lang/String;)Ljava/lang/Integer;` | `Java_org_jellycine_mpv_MPVLib_nativeGetPropertyInt` |
| `nativeSetPropertyInt(instance: Long, property: String, value: Int): Unit` | `(JLjava/lang/String;I)V` | `Java_org_jellycine_mpv_MPVLib_nativeSetPropertyInt` |
| `nativeGetPropertyDouble(instance: Long, property: String): Double?` | `(JLjava/lang/String;)Ljava/lang/Double;` | `Java_org_jellycine_mpv_MPVLib_nativeGetPropertyDouble` |
| `nativeSetPropertyDouble(instance: Long, property: String, value: Double): Unit` | `(JLjava/lang/String;D)V` | `Java_org_jellycine_mpv_MPVLib_nativeSetPropertyDouble` |
| `nativeGetPropertyBoolean(instance: Long, property: String): Boolean?` | `(JLjava/lang/String;)Ljava/lang/Boolean;` | `Java_org_jellycine_mpv_MPVLib_nativeGetPropertyBoolean` |
| `nativeSetPropertyBoolean(instance: Long, property: String, value: Boolean): Unit` | `(JLjava/lang/String;Z)V` | `Java_org_jellycine_mpv_MPVLib_nativeSetPropertyBoolean` |
| `nativeGetPropertyString(instance: Long, property: String): String?` | `(JLjava/lang/String;)Ljava/lang/String;` | `Java_org_jellycine_mpv_MPVLib_nativeGetPropertyString` |
| `nativeSetPropertyString(instance: Long, property: String, value: String): Unit` | `(JLjava/lang/String;Ljava/lang/String;)V` | `Java_org_jellycine_mpv_MPVLib_nativeSetPropertyString` |
| `nativeObserveProperty(instance: Long, property: String, format: Int): Unit` | `(JLjava/lang/String;I)V` | `Java_org_jellycine_mpv_MPVLib_nativeObserveProperty` |

**`match=true` 的边界：** 本单证实的是实际 class native 方法与 ELF 动态导出名称的双向集合匹配，并用 javap 核对 JVM 类型；`Java_*` 短名不编码 C 参数类型，不能仅由符号表证明 C 实现无错，更不是候选替换的运行时兼容认证。

| ABI | libplayer.so SHA-256 | Java_ 导出 / native 方法 |
|---|---|---|
| arm64-v8a | `230c09d329ffe55214e9a4032ff7c3bb8723daec1ed5f2dabf72e1db7f3ba11f` | 17 / 17，名称集合一致 |
| armeabi-v7a | `45cd86cb5c9ded56cc0a7a4cd99fa1c007973590a21957454d4b49a2e5091c0c` | 17 / 17，名称集合一致 |
| x86 | `9baeb8e843b934b532c86e49f70bb90e2bbb6b2a38a75577d1383a6df884737c` | 17 / 17，名称集合一致 |
| x86_64 | `1a3f6f6e3fe6d11b8bca509cbfd40da9471454d2b67bb16f855eebffc0c722c4` | 17 / 17，名称集合一致 |

### 2.3 loader、DT_NEEDED 与全部未定义符号

四 ABI 的 libplayer `DT_NEEDED` 相同：

```text
libmpv.so
libavcodec.so
liblog.so
libandroid.so
libm.so
libc++_shared.so
libdl.so
libc.so
```

其中 `libmpv.so`、`libavcodec.so`、`libc++_shared.so` 是应用 bundle 中需匹配的库；其余是 Android 系统库。**libplayer 不是只依赖 mpv**。实际 `libavcodec.so` 四 ABI 均导出两个所需 av_jni 符号（详见 `current-ffmpeg-linkage.json`）。`av_jni_set_android_app_ctx` 不是本单凭名字认定的私有补丁：上游 FFmpeg n8.1.2 公共头文件已有该接口；n6.0 没有。 [E151](#e151) [E160](#e160)

以下 15 个 `mpv_*` 为四 ABI 相同的 C API 未定义符号，必须由兼容的 libmpv 提供：

```text
mpv_create
mpv_request_log_messages
mpv_initialize
mpv_wakeup
mpv_terminate_destroy
mpv_command
mpv_set_option
mpv_error_string
mpv_set_option_string
mpv_get_property
mpv_free
mpv_set_property
mpv_observe_property
mpv_wait_event
mpv_event_name
```

FFmpeg 直接导入（两项）：

```text
av_jni_set_java_vm
av_jni_set_android_app_ctx
```

arm64 的**全部**未定义 dynsym 名称如下（x86_64 同集合；x86 把 `_Znwm` 换成 `_Znwj`；armv7 同样替换该符号，并增加 `__stack_chk_guard`；见原始 JSON）：

```text
__cxa_finalize
__cxa_atexit
__register_atfork
_Znwm
setlocale
av_jni_set_java_vm
av_jni_set_android_app_ctx
mpv_create
mpv_request_log_messages
_ZdlPv
mpv_initialize
pthread_create
pthread_setname_np
mpv_wakeup
pthread_join
mpv_terminate_destroy
__android_log_print
memset
mpv_command
__stack_chk_fail
mpv_set_option
mpv_error_string
dlsym
ANativeWindow_fromSurface
ANativeWindow_release
_ZNSt6__ndk111__call_onceERVmPvPFvS2_E
mpv_set_option_string
mpv_get_property
mpv_free
mpv_set_property
mpv_observe_property
mpv_wait_event
mpv_event_name
```

还需递归满足 libmpv 的动态依赖。本地产物的 `DT_NEEDED` 为：`libm.so`, `libz.so`, `libavcodec.so`, `libavfilter.so`, `libavformat.so`, `libavutil.so`, `libdl.so`, `libvulkan.so`, `libc++_shared.so`, `libswresample.so`, `libswscale.so`, `libandroid.so`, `libavdevice.so`, `libOpenSLES.so`, `libEGL.so`, `libc.so`。只满足 15 个 mpv 函数名称并不代表 FFmpeg 结构体、symbol version、C++ 运行库、API level、ELF 装载和功能等价。

### 2.4 非 JNI 自定义符号与反向回调

libplayer 除 Java_ 外的 21 个可见动态导出如下；它们是缓存变量和 C++ helper，并不是另一个可替代 mpv C API 的稳定协议：

```text
mpv_MPVLib_eventProperty_Sb
_ZN7_JNIEnv9NewObjectEP7_jclassP10_jmethodIDz
mpv_MPVLib_eventProperty_Sl
mpv_MPVLib
mpv_MPVLib_eventProperty_Sd
mpv_MPVLib_event
_ZN7_JNIEnv14CallVoidMethodEP8_jobjectP10_jmethodIDz
java_Integer_init
mpv_MPVLib_eventProperty_S
mpv_MPVLib_eventProperty_SS
mpv_MPVLib_logMessage_SiS
_Z18init_methods_cacheP7_JNIEnv
java_Double_init
_Z12event_threadPv
_Z15acquire_jni_envP7_JavaVMPP7_JNIEnv
java_Double
java_Boolean
java_Boolean_init
_Z3dieP7_JNIEnvPKc
_Z20throw_java_exceptionP7_JNIEnvPKc
java_Integer
```

已对该 AAR 四 ABI 的其余所有 `.so` 检索这些非 JNI 导出的未定义引用，未发现消费者（`player-custom-symbol-consumers.json`）；应用源码也未发现 JNA/JNR/自有 native 直调。这一负向结论只限已检查的应用源码与本 AAR。与此同时，libplayer 内部确实直接调用上述 15 个 mpv C API 与两个 FFmpeg C API。

现有 binary 中的类/方法/descriptor 字符串与实际 class 一致；候选 C++ `GetMethodID` 展示了以下 Java 反向回调，替代封装必须保持当前回调行为：

| 类 | Java 回调及 JVM descriptor |
|---|---|
| `org.jellycine.mpv.MPVLib` | eventProperty(String):Unit `(Ljava/lang/String;)V` |
| `org.jellycine.mpv.MPVLib` | eventProperty(String,Boolean):Unit `(Ljava/lang/String;Z)V` |
| `org.jellycine.mpv.MPVLib` | eventProperty(String,Long):Unit `(Ljava/lang/String;J)V` |
| `org.jellycine.mpv.MPVLib` | eventProperty(String,Double):Unit `(Ljava/lang/String;D)V` |
| `org.jellycine.mpv.MPVLib` | eventProperty(String,String):Unit `(Ljava/lang/String;Ljava/lang/String;)V` |
| `org.jellycine.mpv.MPVLib` | event(Int):Unit `(I)V` |
| `org.jellycine.mpv.MPVLib` | logMessage(String,Int,String):Unit `(Ljava/lang/String;ILjava/lang/String;)V` |

还要保留 Integer(I)、Double(D)、Boolean(Z) 的构造/装箱语义、nullable getter、每实例 handle、Surface 引用生命周期，以及事件线程挂接/唤醒/退出与销毁的顺序。关于运行行为，候选 C++ 源码仅作为设计线索；确切 binary 行为未反编译/执行认证。

### 2.5 替换契约表

| 层级 | 新产物必须满足的符号/行为 | 只满足名字为何不够 |
|---|---|---|
| Java ↔ JNI | 同一 org.jellycine.mpv.MPVLib 类、上表 17 descriptor 和 Java_ 导出，非 static 实例方法 | 改 package、方法名或 nativeCreate 对象类型即可破坏绑定；不能仅重命名 so。 |
| 返回类型 | primitive J/I/D/Z、boxed nullable Integer/Double/Boolean、nullable String 与 void 保持 | Int? 不是 jint，JNI ABI 不同。 |
| 反向回调 | 上表 7 个回调在当前对象上可调用；维持 event(7) END_FILE、属性及日志语义 | Findroid 1.1.0 新的 eventEndFile 不能直接送到当前类。 |
| 实例和生命周期 | create 返回每实例 Long；init/command/observe/destroy 使用正确句柄；唤醒并退出事件线程后释放 | 不能把 wrapper 的 MPVInstance* 当作任意库的 mpv_handle*，也不能改成全局单例。 |
| Surface/HDR 钩子 | attach/detach Surface；nativeSetSurfaceDataSpace(J,I) 存在并维持既有容错 | 候选源码使用运行时 dlsym 查找 ANativeWindow_setBuffersDataSpace，缺 API 时应保持回退；不能把该可选查找写成 DT_NEEDED。 |
| mpv C 层 | 列全的 15 个 mpv_*，兼容 API/结构体/枚举/格式/所有权/事件 | 链接成功不等于 C API 或功能语义等价。 |
| FFmpeg 层 | libavcodec.so 的两个 av_jni_* 及与 libmpv 匹配的一整套 av*/sw* 库 | Media Kit 把 FFmpeg 静态并入 mpv，不能满足现有 player 的 shared libavcodec 依赖；不能只补两个同名假函数。 |
| Android/ELF/C++ | 相同 ABI、需要的 SONAME/装载顺序、NDK/C++ runtime/系统 API 与递归闭包 | libc++_shared 同名不同 ABI/版本也可能失败；本单没做候选 ELF/API/16KB 页实测。 |
| ABI 覆盖 | 至少保持当前打包 arm64-v8a 与 armeabi-v7a；其他 ABI 需跟随实际发布要求 | arm64-only 定制包不能当作现有两 ABI bundle 等价替换。 |
| 播放器能力 | 现有 app 使用 vo=gpu、gpu-context=android、tone-mapping、hdr-compute-peak、mediacodec/copy、GLSL、TLS 验证、audio-spdif、字幕/seek/track 属性 | 在本地控制器中确实设置这些选项；声明接受/decoder 存在不等于视频输出、直通或 TLS 行为符合要求。 |
| 源码和许可 | 匹配具体预编译版本的源树/依赖/补丁/构建参数/许可证与 NOTICE | 有 AAR 或空 sources.jar 不能单独解决当前 Corresponding Source 门禁；wrapper MIT 不能覆盖 native GPL。 |

## 3. 候选逐项评估

判定口径：`DROP-IN`＝在当前 Kotlin/JNI、bundle 结构和行为不改的情况下有证据可替换；`ADAPT`＝可作为完整内核/来源路线继续做封装或播放器适配；`UNUSABLE`＝不能承担这次 mpv 替代用途，或该来源的必要可信性未建立。`UNUSABLE` 不等于包本身无任何用途。未下载候选 native，候选接口比较来自版本化源码/真实 sources.jar，候选 ELF 和硬件表现另记未知。

### 3.1 mpv-android 官方应用与内置 buildscripts

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://github.com/mpv-android/mpv-android |
| 发布物形态 / 精确坐标 | 无官方 Android AAR 坐标；发布 APK |
| 最近更新 / 版本 | 最新已发布 2026-09-17，发布于 2026-09-17；仓库 pushed_at=2026-11-24。 [E002](#e002) [E001](#e001) |
| 许可证与依据 | 仓库 LICENSE 为 MIT，限其 Android/JNI/脚本；FFmpeg 发布脚本启用 GPL 与 version3，不能把整套 native 标为 MIT。 [E055](#e055) [E060](#e060) |
| 源码 / tag / sources / CI | 存在 2026-09-17 tag，源码树 HTTP 200；release notes 列出 FFmpeg 094a2f8a2a5e7fa64736e067de224ce28fdf5979、mpv 0b7ed670f7c353dd3dd4f8ae0fc788a181a15aa6 和依赖。无 AAR sources.jar；源代码在仓库。成功 run 45482560222（2026-11-24），job 138759275205 的 Download or build deps、Build 均成功；这是后续主线 CI，不冒充该 release 的原始构建证明。 [E030](#e030) [E002](#e002) [E127](#e127) |
| JNI 契约差异 | 不一致：is.xyz.mpv.MPVLib 是单例 object；create(Context):Unit、init():Unit 等不传每实例 Long；当前是 org.jellycine.mpv.MPVLib.nativeCreate(MPVLib,Context):Long 及每实例句柄；官方另有 grabThumbnail，缺当前 nativeSetSurfaceDataSpace。相同库名 player 不提供命名或参数兼容。 [E057](#e057) [E058](#e058) |
| 编译配置 / GPL | FFmpeg 开启 mediacodec/dav1d/mbedtls/jni、shared、GPL/version3；mpv 依赖 libplacebo，libplacebo 构建禁用 Vulkan。release 列出 libplacebo commit 3330a515d62139259c26239014f286e233bd3a5c；不是从当前主线版本推断 release。 [E060](#e060) [E062](#e062) [E158](#e158) [E002](#e002) |
| ABI | release assets 明确有 arm64-v8a、armeabi-v7a、x86、x86_64 及 universal APK；不是 AAR 覆盖证明。 [E002](#e002) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | 源码存在 AudioTrack 和 SPDIF 路径；但该 release FFmpeg 脚本禁用 muxers 后仅恢复 mov/matroska/mpegts，未恢复 spdif。故 AC3/EAC3/DTS/TrueHD 直通均不能标为可用。DV/HDR 未获得该 APK 端到端支持证据；libplacebo 本身不是证明。 [E174](#e174) [E175](#e175) [E060](#e060) |
| 判定 | **ADAPT**：可借用其公开构建方案和绑定依赖的来源思路，但官方 README 明言不是可导入 AAR；JNI 单例模型、包名、参数和 Surface 行为需适配。不能直接拿 APK 当依赖。 [E056](#e056) |

### 3.2 Findroid 上游 libmpv Android AAR

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/ |
| 发布物形态 / 精确坐标 | dev.jdtech.mpv:libmpv:1.1.0；https://github.com/jarnedemeulemeester/libmpv-android |
| 最近更新 / 版本 | 1.1.0，GitHub release 2026-11-15T17:20:13Z，Maven POM Last-Modified 2026-11-15T17:25:18Z；主线 2026-11-21 有更新。 [E043](#e043) [E110](#e110) [E005](#e005) [E004](#e004) |
| 许可证与依据 | POM 明示 GPL-3.0-or-later；仓库 LICENSE 的 MIT 适用于封装源码，README 也明确整个 AAR native 的有效许可为 GPL-3.0-or-later。不是 LGPL 发行。 [E110](#e110) [E121](#e121) [E065](#e065) [E071](#e071) |
| 源码 / tag / sources / CI | v1.1.0 tag 可读取，tag 页 currentOid=85a2445098b7cba99576c2963b1417b17b4debdd；源码有 Kotlin/C++/构建脚本。Maven sources.jar 实测 261 字节，仅 META-INF，无代码，Gradle 明确 SourcesJar.Empty()。成功 run 44903453432（2026-11-21），job 136843994257 的 Apply patches、Build 成功；最近一条 run 44903481470 是 failure，不能说 CI 从未失败。该成功 run 的 commit 不是 tag commit，未证明 release AAR 的确切构建来源。 [E031](#e031) [E176](#e176) [E111](#e111) [E128](#e128) [E006](#e006) [E075](#e075) |
| JNI 契约差异 | 不一致：dev.jdtech.mpv 包名；nativeCreate 的显式参数类型也是该包的 MPVLib。17 个 native 声明中，缺当前 nativeSetSurfaceDataSpace，多 nativeRequestLogMessages。1.1.0 将 END_FILE 从 event(7) 改为 eventEndFile(reason,error)，当前类没有该回调，当前控制器依赖 event(7)，不能仅改 import。 [E067](#e067) [E068](#e068) [E070](#e070) [E177](#e177) [E005](#e005) |
| 编译配置 / GPL | tag README/release 明示 mpv 0.42.0、FFmpeg 9.0.2、dav1d 1.5.4、mbedtls 3.6.7、libplacebo 7.387.0；FFmpeg 脚本启用 mediacodec/dav1d/mbedtls/jni，shared，GPL/version3，禁用 muxers/encoders/devices/filters；libplacebo 脚本 Vulkan=disabled。depinfo 原始文件多次抓取失败，版本在这里以 tag README/release 为依据。 [E121](#e121) [E005](#e005) [E157](#e157) [E071](#e071) |
| ABI | build.sh 枚举 armv7l/arm64/x86/x86_64，映射 armeabi-v7a/arm64-v8a/x86/x86_64；minSdk 26。未下载 AAR，实际四 ABI 成员待后续验证。 [E074](#e074) [E075](#e075) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | AC3/EAC3/DTS/TrueHD 直通未知：不能由 decoder 或 audio-spdif 选项推断，脚本禁用全部 muxers 尤须核查 spdif。DV/HDR 端到端未知；没有当前自定义 dataspace JNI，不能假定保留当前 HDR 行为。 [E071](#e071) [E070](#e070) |
| 判定 | **ADAPT**：本次最值得继续验证的 libmpv AAR 路线：有真实公开源码树和成功 native CI，但必须适配 JNI/回调/Surface，获取并验证 release 对应源码和整套 native；仍是 GPL。 |

### 3.3 Maven Central 的 libmpv 同源再发布

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/ |
| 发布物形态 / 精确坐标 | io.github.706412584:libmpv:1.0.0；POM 指向 https://github.com/jarnedemeulemeester/libmpv-android |
| 最近更新 / 版本 | 1.0.0；metadata lastUpdated=2026-09-07T09:35:30Z。这是仓库 metadata 时间，不冒充源代码提交日期。 [E025](#e025) |
| 许可证与依据 | POM 声称 LGPL-2.1-or-later + MIT，但其指向的原版 v1.0.0 FFmpeg 脚本启用 GPL/version3。存在许可声明与构建配方冲突；不能仅凭再发布 POM 判为 LGPL。 [E112](#e112) [E141](#e141) |
| 源码 / tag / sources / CI | sources.jar 620 字节，只有 META-INF、manifest、NOTICE.txt，无代码；无独立构建仓库、tag 或 CI run 绑定。POM 声称未修改再发布 Findroid 上游 v1.0.0。Maven AAR SHA-256 文本和上游 release asset digest 均为 df146592480fc8418415a06b1f1a1d6318b0088e21f52254b0e9a82b61ca8fa2；这是两个发布元数据摘要一致，未下载二进制独立复核，不证明其构建 commit。 [E038](#e038) [E112](#e112) [E145](#e145) [E005](#e005) |
| JNI 契约差异 | 若其未修改再发布声明真实，属于 dev.jdtech.mpv.MPVLib 1.0.0 的 16-method 契约：包名及 nativeCreate 参数类型不同，缺 nativeSetSurfaceDataSpace；不是 org.jellycine.mpv 1.0.4。没有取得候选 ELF，因此实际导出未验证。 [E142](#e142) [E112](#e112) |
| 编译配置 / GPL | 仅能条件复用其声称原版 v1.0.0 的脚本：mediacodec/dav1d/mbedtls/jni、GPL/version3、shared；原版依赖 libplacebo。实际再发布包的 configure 与 LGPL 声明均未独立证实。 [E141](#e141) [E112](#e112) |
| ABI | 再发布方没有独立 ABI 构建证明；上游配方为四 ABI，但本包实际 ABI 未验证。 |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | AC3/EAC3/DTS/TrueHD 直通、DV、HDR 均未证实；不能把相同公布摘要提升为功能验证。 |
| 判定 | **UNUSABLE**：作为本项目可直接采用的可信替代来源不可用：许可冲突未解、sources 无代码、无独立来源链；即便真为原包再发布，兼容的也是 Findroid 1.0.0，不是当前 JellyCine。不是断言文件损坏。 |

### 3.4 weiyongzenqi 定制 libmpv AAR

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://github.com/weiyongzenqi/libmpv-android/releases/tag/custom-r10 |
| 发布物形态 / 精确坐标 | GitHub release libmpv-release.aar；无本单验证的独立 Maven 坐标 |
| 最近更新 / 版本 | custom-r10，2026-08-08T19:07:14Z；仓库 pushed_at 同日。 [E017](#e017) [E016](#e016) |
| 许可证与依据 | 仓库 LICENSE 为 MIT；原 FFmpeg 脚本启用 GPL/version3。定制脚本换成 OpenSSL 但不关闭 GPL/version3；因此不能因 wrapper LICENSE 或沿用 POM 就称整个 native 为 MIT/LGPL。 [E081](#e081) [E084](#e084) [E088](#e088) |
| 源码 / tag / sources / CI | custom-r10 源码树可读，版本源树 5458f8ebe4d47ff3209501e89f0e5fb16c7fd19d；成功 run 31273091109（2026-08-08），job 93142246755 的 custom patches、upstream patches、Build arm64、Verify Vulkan linkage、Verify AAudio support、Create Release 都成功，run head_sha 与该源树标识一致。未取得 release 二进制构建证明或 sources.jar；Gradle 为 SourcesJar.Empty()，但仓库有 Kotlin/C++/补丁脚本。 [E035](#e035) [E129](#e129) [E018](#e018) [E089](#e089) |
| JNI 契约差异 | 不一致：dev.jdtech.mpv 包的 16 个 native 方法，缺 nativeSetSurfaceDataSpace；nativeCreate 的对象类型不同。定制 Vulkan/AAudio 不是当前 JNI 契约兼容证明。 [E083](#e083) |
| 编译配置 / GPL | release 声明 FFmpeg 8.1.2/mpv 0.41.0；定制 workflow 先应用脚本，再构建：mediacodec、dav1d 保留，TLS 从 mbedtls 换 OpenSSL，libplacebo Vulkan enabled，并检查 Vulkan linkage/AAudio。必须看变换后的配方，不能误读未应用补丁的 ffmpeg.sh 为最终 mbedtls。GPL/version3 保留。 [E017](#e017) [E129](#e129) [E088](#e088) [E087](#e087) |
| ABI | 此 custom-r10 workflow 只构建 arm64-v8a；定制脚本还写入 arm64 abiFilters。与当前应用同时打包 arm64-v8a/armeabi-v7a 不等价。 [E087](#e087) [E088](#e088) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | Vulkan 和 AAudio 存在 CI 静态检查证据；这不证明 HDR 输出、DV、或 AC3/EAC3/DTS/TrueHD 直通。release/脚本中的 HDR 宣称未附本单可核验的设备记录，均保留未知。 [E129](#e129) [E017](#e017) |
| 判定 | **ADAPT**：有比当前来源更完整的公开 native CI，但需适配包名/Surface/JNI、TLS 和 ABI；Vulkan/AAudio 及源包可得不能单独解除来源和功能门禁。 |

### 3.5 Media Kit libmpv Android video builds

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://github.com/media-kit/libmpv-android-video-build/releases/tag/v1.1.11 |
| 发布物形态 / 精确坐标 | 按 flavor/ABI 分发原生 JAR，例如 default-arm64-v8a.jar、full-arm64-v8a.jar；不是包含当前 Java wrapper 的 AAR |
| 最近更新 / 版本 | v1.1.11，2026-01-27T16:08:18Z。 [E020](#e020) |
| 许可证与依据 | LICENSE 把构建仓库 default/full 代码列为 MIT，把 encoders-gpl 列为 GPL-3.0-or-later；不能据此把 native libmpv 标 MIT。default/full 的 FFmpeg 关闭 GPL、nonfree，但启用 version3，按 FFmpeg 许可规则指向 LGPL-3.0-or-later；mpv 配方 -Dgpl=false。完整 native 依赖许可及对应源包仍待核实。encoders-gpl 明确开启 GPL/version3/libx264。 [E090](#e090) [E135](#e135) [E136](#e136) [E137](#e137) [E092](#e092) [E154](#e154) |
| 源码 / tag / sources / CI | v1.1.11 源码树可读；depinfo 指定 FFmpeg 6.0、mpv revision 78d43740f52db817d98bcf24fb30a76ab6fa13ff。成功 run 21402652522（2026-01-27），head_sha 与 tag 处源码 API 返回的标识同为 1ecf5100ec0f75e1d0630f48851b85769c92eed2；job 61617771963 为 success，但 jobs API 没给 step 列表，不能伪称已逐 step 核验。workflow 包含三 flavor 构建。无 Maven sources.jar，仓库是真实脚本；下载依赖脚本超时、mpv Copyright 两个 URL 未取得，完整来源链未完成。 [E036](#e036) [E021](#e021) [E130](#e130) [E093](#e093) [E097](#e097) |
| JNI 契约差异 | 不一致：bundle 脚本只装入各 ABI libmpv.so；没有 org.jellycine 的 libplayer.so/Kotlin wrapper，也不提供当前 DT_NEEDED 所需的独立 libavcodec.so。FFmpeg 6.0 jni.h 只有 Java VM 接口，没有当前需要的 av_jni_set_android_app_ctx。不能保留当前 player 后仅换这一个 so。 [E094](#e094) [E135](#e135) [E160](#e160) |
| 编译配置 / GPL | default/full：FFmpeg static、mediacodec/dav1d/mbedtls；mpv -Dlibplacebo=disabled、-Dvulkan=disabled、-Dlua=disabled、-Dgpl=false。default 是精简 decoder 白名单；full 开启全部 decoder。encoders-gpl 增加 GPL/x264。与当前 shared FFmpeg + libplacebo 链显著不同。 [E135](#e135) [E136](#e136) [E137](#e137) [E092](#e092) |
| ABI | 发布资产覆盖 arm64-v8a、armeabi-v7a、x86、x86_64，每个 flavor 分 ABI JAR；只查看 release 元数据，没有下载。 [E020](#e020) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | default 明确列 AC3/EAC3/DTS decoder，但未列 truehd/mlp decoder；full 则全部 decoder。两者禁用 muxers；decoder/truehd demuxer 均不能证明直通。AC3/EAC3/DTS/TrueHD 直通均未证实。DV/HDR 端到端未知；关闭 libplacebo 使现有渲染/色调映射能力不能假定等价。 [E135](#e135) [E136](#e136) [E092](#e092) |
| 判定 | **ADAPT**：存在非 GPL 构建意向且已发布的 libmpv 内核路线，故不能说所有别人产物都是 GPL；但需新 JNI/FFI 适配并重新评估渲染、codec、来源和 LGPL 要求，绝非当前 bundle 的 drop-in。 |

### 3.6 VideoLAN LibVLC Android（换内核对照）

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/ |
| 发布物形态 / 精确坐标 | 精确坐标 org.videolan.android:libvlc-all:3.7.8；Java 包 org.videolan.libvlc；源码 https://code.videolan.org/videolan/libvlcjni |
| 最近更新 / 版本 | 本单评估最新稳定 3.7.8，POM Last-Modified 2026-11-23T14:11:07Z；metadata latest/release 是预览 4.0.0-eap29，其 POM 为 2026-07-08T09:38:04Z。版本排序 latest 不等于时间上最后更新；未混用预览与稳定配置。 [E022](#e022) [E044](#e044) [E184](#e184) |
| 许可证与依据 | 3.7.8 POM 为 LGPL-2.1，绑定层 COPYING.LIB 为 LGPL 2.1；但本次不能证明整个 libvlc-all 的有效许可只有 LGPL：tag 的编译脚本 AVLC_CONTRIB_LICENSE 默认 g（GPLv3 contrib），只有显式 l/a 才添加 --disable-gpl；CI 配方未显示覆盖该默认值，实际日志接口 HTTP 401。记录冲突/待核项，不据此直接判定整个包 GPL 或纯 LGPL。 [E044](#e044) [E181](#e181) [E161](#e161) [E178](#e178) [E170](#e170) [E171](#e171) |
| 源码 / tag / sources / CI | 真实 sources.jar 75491 字节，49 项，含 org.videolan.libvlc Java API，无完整 VLC/contrib C/C++；真实发布 tag 位于 vlc-android 的 libvlc-3.7.8，而非 libvlcjni 的 3.7.8（后者确实 404、tags 列表为空）。tag commit 2ddfc41b3fbb07c29a79d08db0f14f73f663e18e 固定 JNI 0c32e70aff29b01a67f5c734f9f7fd72070bbe7b，进而固定 VLC 84177b2273abc5c4300234e6e18b55a4d2dd5a03。发布 pipeline 754008 成功，四 ABI build jobs 2994757–2994760 与 publish_libs 2994761 全部 success。 [E045](#e045) [E114](#e114) [E113](#e113) [E147](#e147) [E161](#e161) [E173](#e173) [E149](#e149) [E163](#e163) |
| JNI 契约差异 | 完全不同：org.videolan.libvlc.LibVLC/MediaPlayer 等调用 nativeNew/nativeRelease 等，加载 vlc 与 vlcjni；不实现 org.jellycine.mpv.MPVLib 的 17 个入口，也没有 mpv C API。依据实际 sources.jar，不是按产品名推断。 [E045](#e045) |
| 编译配置 / GPL | 固定 VLC 源码有 MediaCodec；JNI 编译配方 contrib 开启 libplacebo。dav1d/mbedtls 及最终 FFmpeg configure 没有取得完整构建记录，记 UNKNOWN，不将未在单个脚本找到视为禁用。GPL contrib 选择须进一步核实。 [E180](#e180) [E178](#e178) [E171](#e171) |
| ABI | libvlc-3.7.8 发布 pipeline 对 arm64、armv7、x86、x86_64 的四个 native job 均成功；未下载 AAR 核验成员。 [E163](#e163) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | 固定 VLC AudioTrack 源码有 AC3、EAC3、DTS、TrueHD/IEC61937 输出分支，并有 Java setAudioDigitalOutputEnabled 接口；这只证明代码路径，实际支持取决于编码能力、Android API 与设备，未作本机端到端承诺。DV、HDR 的该版本完整支持未证实。 [E179](#e179) [E045](#e045) |
| 判定 | **ADAPT**：这是完整播放器内核的替代，需重做播放控制、事件、轨道、字幕、Surface 与诊断映射；无法用于 native 文件级替换。若目标是降低 GPL 约束，须先解决该预编译 bundle 的 contrib 许可核验。 |

### 3.7 AndroidX Media3 官方 FFmpeg decoder 模块

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://github.com/androidx/media/tree/1.12.0-rc01/libraries/decoder_ffmpeg |
| 发布物形态 / 精确坐标 | 官方源码模块 decoder_ffmpeg；没有 Google Maven 的官方预编译 FFmpeg 扩展 AAR |
| 最近更新 / 版本 | GitHub /releases/latest 本次重定向到 1.12.0-rc01，发布时间 2026-11-25T12:29:39Z；同时核查了被下游采用的 1.11.1（2026-09-11）。未把后者当作当前最新。 [E183](#e183) [E167](#e167) |
| 许可证与依据 | Media3/JNI wrapper LICENSE 为 Apache-2.0；README 明确外部 FFmpeg 单独许可。默认脚本不启用 GPL/version3，实际 FFmpeg 许可由所选源码及配置决定；Apache-2.0 不能覆盖 FFmpeg。 [E047](#e047) [E185](#e185) [E186](#e186) [E154](#e154) |
| 源码 / tag / sources / CI | 1.12.0-rc01 源码 tag 及 JNI/build/readme 均 HTTP 200。该模块 README 明确要求本地依赖源码并手工构建 FFmpeg，不在 Google Maven 提供；因此无官方预编译包的 sources.jar 或发布 run id 可验证。本次没有证实一个为此模块完整构建 FFmpeg 的官方 CI run，记 UNKNOWN，不拿整个 Media3 的一般 CI 代替。 [E185](#e185) [E186](#e186) [E187](#e187) |
| JNI 契约差异 | JNI 是 Java_androidx_media3_decoder_ffmpeg_FfmpegLibrary_* 和 FfmpegAudioDecoder_*；不是 mpv wrapper，不提供 libplayer 或 mpv_* API。1.12.0-rc01 的 ExperimentalFfmpegVideoRenderer 仍标注尚未实现，不能因类名推断为完整视频播放器。 [E187](#e187) [E188](#e188) |
| 编译配置 / GPL | build_ffmpeg.sh 使用 --disable-everything、static FFmpeg，仅按参数启用 decoders；没有启用 mediacodec/dav1d/mbedtls/libplacebo，且关闭 avformat/avdevice/swscale/avfilter/vulkan。这是音频解码扩展，不是当前 shared mpv bundle。 [E186](#e186) |
| ABI | 构建配方列 armeabi-v7a、arm64-v8a、x86、x86_64；这不是现成官方 native 的发布覆盖证明。 [E186](#e186) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | 扩展提供 PCM 音频解码，不能把 AC3/EAC3/DTS/TrueHD decoder 当作其压缩音频直通实现。Media3 其他 renderer 的 passthrough 与本扩展分开；该扩展不提供可替代 mpv 的 DV/HDR 视频链。 [E185](#e185) [E187](#e187) [E188](#e188) |
| 判定 | **UNUSABLE**：不能作为此次“现成 native、不自行构建”的 mpv 替代：官方没有该预编译 AAR，且模块本身不含 mpv 播放内核。 |

### 3.8 Jellyfin 预编译 Media3 FFmpeg 扩展

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/1.9.0+1/ |
| 发布物形态 / 精确坐标 | org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1；https://github.com/jellyfin/jellyfin-androidx-media |
| 最近更新 / 版本 | Maven/GitHub 最新发布 1.9.0+1，2025-12-29；仓库主线更新至 2026-11-25，不能以旧发布日判断维护已停止。 [E023](#e023) [E011](#e011) [E010](#e010) |
| 许可证与依据 | 发布 POM 明确 GNU GPL v3.0，仓库 LICENSE 为 GPLv3。不能拿 AndroidX 上游 wrapper Apache-2.0 替代此发行许可。 [E039](#e039) [E099](#e099) |
| 源码 / tag / sources / CI | v1.9.0+1 tag 存在，tree 固定 FFmpeg submodule 37c90f55d8b6c3948c79449b04755527b4ae1351、Media3 7cc1056f840ce226598d3b990d4a6f7cd17e2831。sources.jar 18731 字节，含真实 Java/JNI/build 脚本，但排除 FFmpeg 目录，不是完整 FFmpeg 源包。成功 run 43562009130（2026-11-14），job 132347556666 的 Build ffmpeg、Build extension and publish library locally 成功；不冒充 2025 发布的来源绑定。 [E033](#e033) [E040](#e040) [E131](#e131) [E101](#e101) |
| JNI 契约差异 | 实际 sources.jar 的入口是 androidx.media3.decoder.ffmpeg.FfmpegLibrary/FfmpegAudioDecoder，产物为 ffmpeg JNI 解码库；既不实现当前 17 个 mpv JNI，也不提供完整 libmpv。 [E040](#e040) |
| 编译配置 / GPL | 发布 build.sh 启用 flac/alac/pcm_mulaw/pcm_alaw/mp3/aac/ac3/eac3/dca/mlp/truehd；精确 Media3 子模块脚本使用 static、disable-everything 等。mediacodec/dav1d/mbedtls/libplacebo 不是此音频扩展构建项。POM/仓库为 GPLv3，不因脚本本身没有 --enable-gpl 就推翻发行许可。 [E100](#e100) [E169](#e169) [E039](#e039) |
| ABI | 精确子模块脚本列 arm64-v8a、armeabi-v7a、x86、x86_64；minSdk 23。 [E169](#e169) [E011](#e011) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | AC3/EAC3/DTS/TrueHD 软件解码有显式 decoder 白名单；FfmpegAudioRenderer 输出 AUDIO_RAW/PCM，非压缩音频直通；DV/HDR 视频链不由本扩展提供，Experimental 视频类尚未实现。 [E040](#e040) [E100](#e100) |
| 判定 | **UNUSABLE**：作为 libmpv/native bundle 替代不可用；可供另一个 Media3 音频路径集成，且当前工程已依赖同族 1.6.1+2，换它不会替换 libplayer/libmpv，也不会解除 GPL。 |

### 3.9 put.io 的 LGPL Media3 FFmpeg 预编译扩展

| 字段 | 调研结果 |
|---|---|
| 坐标 / 仓库 | https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/ |
| 发布物形态 / 精确坐标 | io.put:media3-ffmpeg-decoder:1.11.1+2；https://github.com/putdotio/media3-ffmpeg-decoder |
| 最近更新 / 版本 | 1.11.1+2；Maven POM Last-Modified 2026-11-26T11:35:34Z，metadata lastUpdated=2026-11-26T11:38:06Z；GitHub releases 列表为空，但存在版本 tag 和 Maven 发行，不能误判未发布。 [E026](#e026) [E041](#e041) [E014](#e014) [E168](#e168) |
| 许可证与依据 | POM 明确 Apache-2.0 AND LGPL-2.1-or-later：Java/JNI wrapper Apache，静态链接 FFmpeg 的 libffmpegJNI 部分 LGPL。NOTICE 明确去掉 GPL AC3 NEON 源并使用 C 实现；不是所有开启 AC3 的预编译都必定 GPL。这里报告发布声明和源码检查，不宣告已独立验证候选 binary 的完整合规。 [E041](#e041) [E103](#e103) [E104](#e104) |
| 源码 / tag / sources / CI | v1.11.1+2 tag 页 currentOid=283b3e9ff4d8d1b29071feb5537070ba7253ca5e，与成功 run 45810032566（2026-11-26）的 head_sha 一致；job 139876191235 Verify repository、Publish to Maven Central 成功，另一个 Verify AAR job 在该 run 是 skipped，不能把 skipped 写成通过。真实 sources.jar 12225 字节，仅 Java；Maven 目录另列 ffmpeg-source.tar.xz，NOTICE/package 脚本声明包含 FFmpeg、补丁、JNI、构建脚本与 BUILD.txt。未下载该源归档核验内容，更未下载 AAR。 [E168](#e168) [E015](#e015) [E132](#e132) [E042](#e042) [E146](#e146) [E104](#e104) [E107](#e107) |
| JNI 契约差异 | 不兼容：真实 sources.jar 是 androidx.media3.decoder.ffmpeg 的音频解码 JNI；不提供 org.jellycine 的 17 入口或 mpv_*。Media3 依赖版本 1.11.1，与当前工程 1.7.1 不同。 [E042](#e042) [E041](#e041) |
| 编译配置 / GPL | FFmpeg 来源固定于 submodule 3a0867c2bfda4a4d4309ca1a8cbdc6175e67f587；使用 Media3 的 static 音频 decoder 配方，不开启 GPL/nonfree/version3。mediacodec/dav1d/mbedtls/libplacebo 不在该扩展配方中；AC3/EAC3 的 arm64 GPL 汇编被移除。NOTICE 比仅看 wrapper LICENSE 更完整。 [E034](#e034) [E049](#e049) [E104](#e104) [E106](#e106) |
| ABI | Gradle 和 README 均声明 arm64-v8a、armeabi-v7a、x86、x86_64，minSdk 26；发布 AAR 成员未独立下载核对。 [E109](#e109) [E105](#e105) [E139](#e139) |
| AC3/EAC3/DTS/TrueHD 直通、DV、HDR | decoder 列表显式含 ac3/eac3/dca/mlp/truehd，支持意图是软件解码到 PCM；并非该扩展提供 AC3/EAC3/DTS/TrueHD 压缩直通。DV/HDR 视频链不由此提供，真实 sources 中的 Experimental 视频类尚未实现。 [E042](#e042) [E139](#e139) |
| 判定 | **UNUSABLE**：作为完整 mpv 替代不可用；是“现成 FFmpeg 可以用于特定音频解码用途”的正面例子，可另单评估 Media3 音频 fallback 的 LGPL 路线，但不能解决当前 mpv JNI/视频/Surface 契约。 |

### 3.10 Jellyfin 生态 / Findroid 实际使用方案

Findroid 稳定版 **v1.2.0（2026-10-25）** 的版本化 `libs.versions.toml` 声明 `libmpv=1.0.0`、`org.jellyfin.media3:media3-ffmpeg-decoder=1.9.0+1`；其 MPVPlayer 源码 import `dev.jdtech.mpv.MPVLib`，默认 videoOutput=`gpu-next`，是播放器适配后使用 AAR，不是把别人的 native 当作通用 JNI。该客户端的 LICENSE 为 GPLv3。客户端发布 APK，不是另一套兼容 org.jellycine 的 AAR；上游 libmpv 的最新 1.1.0 不应倒推为 Findroid v1.2.0 当时用的版本。 [E008](#e008) [E156](#e156) [E124](#e124) [E079](#e079)

Findroid 最近 Build 成功 run 45263055521（2026-11-23），但这是客户端构建成功；它不能代替其 native AAR 的构建证明。native 项目 CI 已在 3.2 单独记录。 [E009](#e009) [E128](#e128)

### 3.11 Maven Central / JitPack 检索边界

Maven 搜索 API 分别以 `libmpv`、`mpv-android`、`mpv` 查询。前者首次超时，重试 HTTP 200；索引返回的 `dev.jdtech.mpv` 最新仅 0.4.1，直接 Maven metadata 已是 1.1.0。因此索引陈旧，不能据索引版本判定项目停更；本报告候选版本优先采用直接仓库 metadata。`mpv-android` 返回 numFound=0，`mpv` 另含不相关 GWT 包，均非全网不存在的证明。另直接核对了 JellyCine、再发布包和 Media3 各坐标。 [E027](#e027) [E120](#e120) [E028](#e028) [E029](#e029) [E043](#e043) [E025](#e025) [E024](#e024)

JitPack 对三个关键词的 `/api/search` 响应均 HTTP 200、内容 `{}`；此端点没有提供可验证的完整索引语义，不能据此声称搜索完所有 JitPack 库。具体 `com.github.jarnedemeulemeester:libmpv-android:v1.1.0` 的只读 build status 返回 `status=none`、空 commit/buildUrl；响应里的 private=true 也不能推翻 GitHub 公共仓库事实。故不把该猜测坐标列为已可用产物。未请求其 artifact/POM 地址，避免 JitPack 自动触发构建。 [E117](#e117) [E118](#e118) [E119](#e119) [E116](#e116)

## 4. 音视频能力证据矩阵

`未知`＝未获得该版本产物的端到端证据；`源码路径`＝固定版本源码有实现，但未认证候选二进制和设备；`PCM`＝扩展解码为 PCM，不是该扩展提供压缩音频直通；`非视频内核` 不否认宿主 Media3 其他组件可播放 HDR。 [E179](#e179) [E042](#e042) [E040](#e040) [E185](#e185)

| 候选 | AC3 直通 | EAC3 直通 | DTS 直通 | TrueHD 直通 | DV | HDR |
|---|---|---|---|---|---|---|
| 官方 mpv-android | 未知 | 未知 | 未知 | 未知 | 未知 | 未知 |
| Findroid libmpv | 未知 | 未知 | 未知 | 未知 | 未知 | 未知 |
| Maven 再发布 | 未知 | 未知 | 未知 | 未知 | 未知 | 未知 |
| weiyongzenqi custom-r10 | 未知 | 未知 | 未知 | 未知 | 未知 | 未知 |
| Media Kit default/full | 未知 | 未知 | 未知 | 未知 | 未知 | 未知 |
| LibVLC 3.7.8 | 源码路径，设备未测 | 源码路径，设备未测 | 源码路径，设备未测 | 源码路径，设备未测 | 未知 | 未知 |
| Media3 官方扩展 | PCM 解码用途 | PCM 解码用途 | PCM 解码用途 | PCM 解码用途 | 非视频内核 | 非视频内核 |
| Jellyfin Media3 扩展 | PCM 解码用途 | PCM 解码用途 | PCM 解码用途 | PCM 解码用途 | 非视频内核 | 非视频内核 |
| put.io Media3 扩展 | PCM 解码用途 | PCM 解码用途 | PCM 解码用途 | PCM 解码用途 | 非视频内核 | 非视频内核 |

关键配置风险：mpv 的固定源码通过 libavformat `spdif` muxer 做 IEC61937 封装；多个候选却使用 `--disable-muxers`，官方配方恢复的 muxer 也不含 spdif。由此可证明“需要额外核查完整 passthrough 链路”，但本单不执行候选 native，因此不把源码配方风险冒充所有发布包在所有设备必然失败的结论。相同道理，AV1 decoder/dav1d 不证明 HDR/DV，Vulkan 或 AAudio 符号不证明 HDR/直通，ffmpeg decoder 白名单不证明 AudioTrack 编码直出。 [E174](#e174) [E060](#e060) [E071](#e071) [E135](#e135)

## 5. 为什么不能直接用，哪里又可以用

1. **完整 AAR 替换**：当前应用用 org.jellycine 类；官方是 is.xyz 单例，Findroid/fork 是 dev.jdtech 每实例类。类名与 descriptor 不同；Findroid 最新又改变 END_FILE 回调。16/17 个方法的数量相近不是兼容。依据 2.2、3.1、3.2、3.4。
2. **保留现有 libplayer，只换 libmpv**：有条件可研究，不是原则上不可能；必须整套满足 15 个 mpv API、两个 FFmpeg JNI API、shared libavcodec/C++/全部递归依赖和 Android 渲染行为。Media Kit 的仅 libmpv+static FFmpeg 不满足当前 shared 链；保留来源未绑定的旧 player 也不解决它的源码问题。依据 2.3、2.5、3.5。
3. **只借 FFmpeg 扩展**：Media3 预编译适合音频解码；缺 mpv 核心、Surface 和播放器事件，不能承担当前 libplayer/libmpv 替代。Jellyfin 发行仍 GPL；put.io 提供不同的 LGPL 音频路线，但需要宿主 Media3 适配。依据 3.7–3.9。
4. **来源和许可证**：Findroid 有源码、tag 和成功 native CI，显著优于“完全找不到能成功的公开构建”；然而空 sources.jar 与发布 binary/source 绑定仍要补。再发布坐标没有消除这一点；LibVLC 的 LGPL API/POM 也不能自动认证所有 contrib。依据 3.2、3.3、3.6。
5. **确实发现了同源再发布线索**：再发布包公布摘要等于 Findroid v1.0.0 release asset 的摘要；若后续验证原字节一致，它是相对于 Findroid 原包的再分发。它与当前 JellyCine 1.0.4 AAR 的 SHA、JNI 类和方法契约不是同一对象，不能据此声称本项目可 drop-in。 [E145](#e145) [E005](#e005) [E112](#e112)

推荐：若接受 GPL，另单优先验证 dev.jdtech.mpv:libmpv:1.1.0 完整 bundle 的来源，再适配 END_FILE/Surface/JNI。若要求非 GPL，另单核验 Media Kit 的渲染取舍或 LibVLC 全部 contrib 许可；put.io 只作为 Media3 音频 fallback 候选。本单不实施替换。

## 6. 未解决项与明确未做项

- 遵守禁区未下载候选 AAR/APK/.so，候选实际 ELF 导出、DT_NEEDED、configure 和包成员均未独立验证；源码差异已足以排除已查 wrapper 的直接兼容。

- 当前 JellyCine 1.0.4 的二进制到对应源码绑定仍未解决；T15/T15B 的 source_gate=BLOCKED 原样保留。

- Findroid libmpv 1.1.0 sources.jar 为空；有公开源码和成功 native CI，但尚未证明 release AAR 来自所查 tag/成功 run 的确切构建。

- 再发布 io.github.706412584 的 LGPL POM 与所指原版 GPL 配方冲突，且 sources.jar 无代码；仅公布摘要一致，不是本项目兼容或源码证明。

- LibVLC POM/JNI 为 LGPL，但发布配方 contrib 默认允许 GPL；实际构建日志 HTTP 401，完整 bundle 许可与依赖配置未闭环。

- Media Kit 的完整 mpv 源码许可/下载脚本来源链部分超时或 404；脚本可证明的配置意图不等于已验明整个 native 包的许可证。

- GitHub tag-ref API 两次 HTTP 403（限流）；用公开 tag HTML 补证，原 403 仍保留。Findroid depinfo 仍未取到，版本依据 tag README/release；完整超时/404/401/403 记录见证据索引。

- JitPack 关键词端点返回 {}，不具备完整索引可验证性；具体 v1.1.0 build status=none，未触发任何 JitPack 构建，不能声称存在已成功构建的该坐标，也不能声称全站没有其他产物。

- AC3/EAC3/DTS/TrueHD 端到端直通、DV 各 profile、HDR10/HLG/色调映射、TLS/字幕/Surface 生命周期等均未作设备验证；未知不是不支持，也不是已支持。

本单没有改变 `docs/native-sources.json` 原有 `source_gate`、T15/T15B 结论或版本；只追加 `alternatives_T17`。成功 CI 仅表示读取到了公开成功记录，不是本单执行构建；release asset digest 仅从发布元数据读取，没有下载 native 来独立计算。 [E190](#e190) [E191](#e191) [E192](#e192) [E195](#e195) [E199](#e199)

## 7. 证据文件和复核入口

| 文件 | 内容 |
|---|---|
| `.temp/T17-evidence/jni-contract.json` | 实际 AAR JVM classfile、四 ABI libplayer 全 dynsym/导出/未定义符号、libmpv 依赖 |
| `.temp/T17-evidence/javap-current.txt` | 独立 JVM descriptor 复核 |
| `.temp/T17-evidence/current-ffmpeg-linkage.json` | 实际 FFmpeg av_jni 导出和 configure 串 |
| `.temp/T17-evidence/player-custom-symbol-consumers.json` | 本 AAR 其他 so 对自定义非 JNI 导出的消费者检索 |
| `.temp/T17-evidence/local-source-evidence.json` | 应用源码搜索、文件 SHA、现有 APK libplayer 对照 |
| `.temp/T17-evidence/candidate-jni-comparison.json` | 四个公开 wrapper 的 native 方法差集，仅源码比较 |
| `.temp/T17-evidence/source-jar-inventories.json` | 五个来源 JAR 的完整成员和 SHA；均无 native |
| `.temp/T17-evidence/candidate-assessment.json` | 九个候选的完整结构化评估 |
| `.temp/T17-evidence/network-evidence.json` | 本次逐请求的 URL/状态/SHA/UTC/正文路径 |
| `.temp/T17-evidence/reused-T15B-network.json` | 保留原始时间的 T15B 网络证据 |
| `.temp/T17-evidence/result.json` | 按工单 schema 的最终 stdout JSON |
| `.temp/T17-evidence/scope-verification.json` | 最终文件白名单及原 JSON 不变性复核（写后单独生成） |

### 网络证据索引

下表 SHA-256 是**实际 HTTP 响应体**的 SHA，不是其 JSON/HTML 中列出的 native 资产 digest。超时无响应体记 `—`。所有抓取均为 GET，只读 metadata/text/source；复用 T15B 项保留旧时间和正文路径。精确原始错误和正文请查同编号 manifest；最终 URL 与请求 URL 不同时一并保留。

| ID | 请求 URL（→ 最终 URL） | HTTP | 响应体 SHA-256 / 错误 | 抓取结束 UTC |
|---|---|---|---|---|
| <a id="e001"></a>E001 / `official-repo` | [https://api.github.com/repos/mpv-android/mpv-android](https://api.github.com/repos/mpv-android/mpv-android) | 200 | `5b977da764228a06555c90e1314603495c170f79e4ea83e28d881dc978a1262a` | 2026-11-27T01:06:12.949099+00:00 |
| <a id="e002"></a>E002 / `official-releases` | [https://api.github.com/repos/mpv-android/mpv-android/releases?per_page=10](https://api.github.com/repos/mpv-android/mpv-android/releases?per_page=10) | 200 | `306efd27b7b27ade6ff654570697215706c850456b83edbd407798e27cfb31f5` | 2026-11-27T01:06:13.538869+00:00 |
| <a id="e003"></a>E003 / `official-runs` | [https://api.github.com/repos/mpv-android/mpv-android/actions/runs?per_page=10](https://api.github.com/repos/mpv-android/mpv-android/actions/runs?per_page=10) | 200 | `b6c8b389a66fd6f0a06aa9c08b048e9066dad1acfc150890002a2bd9c6c8ee69` | 2026-11-27T01:06:13.735918+00:00 |
| <a id="e004"></a>E004 / `findlib-repo` | [https://api.github.com/repos/jarnedemeulemeester/libmpv-android](https://api.github.com/repos/jarnedemeulemeester/libmpv-android) | 200 | `3989f315af79ac425fed32460c5a8d97b190796458863512884e84f6a2701e42` | 2026-11-27T01:06:13.264410+00:00 |
| <a id="e005"></a>E005 / `findlib-releases` | [https://api.github.com/repos/jarnedemeulemeester/libmpv-android/releases?per_page=10](https://api.github.com/repos/jarnedemeulemeester/libmpv-android/releases?per_page=10) | 200 | `24351c8de1ee41ae1ae0d13b6270117a73872e15e32d207ddd7810a152298cf4` | 2026-11-27T01:06:13.040438+00:00 |
| <a id="e006"></a>E006 / `findlib-runs` | [https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs?per_page=10](https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs?per_page=10) | 200 | `febe8399ec5c16613565f3c1721a7429767e34b81529846037b643b1e3d686c9` | 2026-11-27T01:06:13.478536+00:00 |
| <a id="e007"></a>E007 / `findroid-repo` | [https://api.github.com/repos/jarnedemeulemeester/findroid](https://api.github.com/repos/jarnedemeulemeester/findroid) | 200 | `cc58b0839f208d05f9a5a60ce70de78b64bfb7b6ea40defab29484fbfc780324` | 2026-11-27T01:06:12.891498+00:00 |
| <a id="e008"></a>E008 / `findroid-releases` | [https://api.github.com/repos/jarnedemeulemeester/findroid/releases?per_page=10](https://api.github.com/repos/jarnedemeulemeester/findroid/releases?per_page=10) | 200 | `a8418369ab7976103f15abfcb4d8772fe167a3a52a500e029cf6310c689c4fb0` | 2026-11-27T01:06:14.038657+00:00 |
| <a id="e009"></a>E009 / `findroid-runs` | [https://api.github.com/repos/jarnedemeulemeester/findroid/actions/runs?per_page=10](https://api.github.com/repos/jarnedemeulemeester/findroid/actions/runs?per_page=10) | 200 | `841b56bbc0410a76b9c34b678f5ae7bb4cce90ddd6919d42a76b9264d8008885` | 2026-11-27T01:06:14.730975+00:00 |
| <a id="e010"></a>E010 / `jellymedia-repo` | [https://api.github.com/repos/jellyfin/jellyfin-androidx-media](https://api.github.com/repos/jellyfin/jellyfin-androidx-media) | 200 | `87febfd1588bdbed853a9ca658413e4841f504784ea75deb81211d0009223ff2` | 2026-11-27T01:06:13.981494+00:00 |
| <a id="e011"></a>E011 / `jellymedia-releases` | [https://api.github.com/repos/jellyfin/jellyfin-androidx-media/releases?per_page=10](https://api.github.com/repos/jellyfin/jellyfin-androidx-media/releases?per_page=10) | 200 | `0ce24996c2cd7e3e2d90302aa922e67897b7b733161536ed54037326ed09a6a9` | 2026-11-27T01:06:13.911922+00:00 |
| <a id="e012"></a>E012 / `jellymedia-runs` | [https://api.github.com/repos/jellyfin/jellyfin-androidx-media/actions/runs?per_page=10](https://api.github.com/repos/jellyfin/jellyfin-androidx-media/actions/runs?per_page=10) | 200 | `20851f498e429789ddcada06796d0e29c982ba27112184b7be1324fa0d23a1a7` | 2026-11-27T01:06:14.786412+00:00 |
| <a id="e013"></a>E013 / `putmedia-repo` | [https://api.github.com/repos/putdotio/media3-ffmpeg-decoder](https://api.github.com/repos/putdotio/media3-ffmpeg-decoder) | 200 | `528813c0dc7d6f764cfb0ab9dde6e5c5eddd54bbcb7b126df9874990a0d77509` | 2026-11-27T01:06:14.272033+00:00 |
| <a id="e014"></a>E014 / `putmedia-releases` | [https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/releases?per_page=10](https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/releases?per_page=10) | 200 | `4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945` | 2026-11-27T01:06:14.212829+00:00 |
| <a id="e015"></a>E015 / `putmedia-runs` | [https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/actions/runs?per_page=10](https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/actions/runs?per_page=10) | 200 | `7614abd93687e981bed6e39d7d540c1cb35a4382e8d38bd8153d2aae6e4de468` | 2026-11-27T01:06:15.257927+00:00 |
| <a id="e016"></a>E016 / `weilib-repo` | [https://api.github.com/repos/weiyongzenqi/libmpv-android](https://api.github.com/repos/weiyongzenqi/libmpv-android) | 200 | `0288d1afeb46a720200d7e0624eee829c23e5b08fdd73783838494c4198af26a` | 2026-11-27T01:06:14.841166+00:00 |
| <a id="e017"></a>E017 / `weilib-releases` | [https://api.github.com/repos/weiyongzenqi/libmpv-android/releases?per_page=10](https://api.github.com/repos/weiyongzenqi/libmpv-android/releases?per_page=10) | 200 | `7c952545d5605676f2abf618ef8f87e19afeb449facce6adc60fdccf5227a617` | 2026-11-27T01:06:14.890459+00:00 |
| <a id="e018"></a>E018 / `weilib-runs` | [https://api.github.com/repos/weiyongzenqi/libmpv-android/actions/runs?per_page=10](https://api.github.com/repos/weiyongzenqi/libmpv-android/actions/runs?per_page=10) | 200 | `b1d935bc9056150005ffdd3d7ce1f8073ff4e781168c5e6a6fabe79eb147435b` | 2026-11-27T01:06:15.303311+00:00 |
| <a id="e019"></a>E019 / `mediakit-repo` | [https://api.github.com/repos/media-kit/libmpv-android-video-build](https://api.github.com/repos/media-kit/libmpv-android-video-build) | 200 | `7322a9aaccd9e857478d6e69203fd77e1fb89589f765efabd3ebeb5ed991f7f9` | 2026-11-27T01:06:15.201044+00:00 |
| <a id="e020"></a>E020 / `mediakit-releases` | [https://api.github.com/repos/media-kit/libmpv-android-video-build/releases?per_page=10](https://api.github.com/repos/media-kit/libmpv-android-video-build/releases?per_page=10) | 200 | `4b05e243af28e7dc5266d18ad2dd1ee3d9f8d1ece742fc62b33e9901a008b67d` | 2026-11-27T01:06:16.391015+00:00 |
| <a id="e021"></a>E021 / `mediakit-runs` | [https://api.github.com/repos/media-kit/libmpv-android-video-build/actions/runs?per_page=10](https://api.github.com/repos/media-kit/libmpv-android-video-build/actions/runs?per_page=10) | 200 | `44bea834ff9ab2a39208f562c3e5ad95cc0120365e274d5f39a5861da9581bba` | 2026-11-27T01:06:16.149462+00:00 |
| <a id="e022"></a>E022 / `vlc-meta` | [https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/maven-metadata.xml](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/maven-metadata.xml) | 200 | `e3d689f34adbec20c3c7769e000a45f3250e79af720cff9fa424a3927f1ed897` | 2026-11-27T01:06:16.861329+00:00 |
| <a id="e023"></a>E023 / `jelly-meta` | [https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/maven-metadata.xml](https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/maven-metadata.xml) | 200 | `c6e8865ffca072ce7c54cc9f6e13a3f8b81373846207383c1bf73b40ee185414` | 2026-11-27T01:06:16.857408+00:00 |
| <a id="e024"></a>E024 / `jellycine-meta` | [https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/maven-metadata.xml](https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/maven-metadata.xml) | 200 | `4726f8704a3a4f590a70f0c386ce3b4c994010b6851ed447cca90b109e74da25` | 2026-11-27T01:06:17.029103+00:00 |
| <a id="e025"></a>E025 / `redis-meta` | [https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/maven-metadata.xml](https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/maven-metadata.xml) | 200 | `3a8388e7b2baf640281172178b876f752db51b68c24156645b6e887a3a44b478` | 2026-11-27T01:06:26.256807+00:00 |
| <a id="e026"></a>E026 / `put-meta` | [https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/maven-metadata.xml](https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/maven-metadata.xml) | 200 | `566e9706c4b99b357408f0436926e86f0abd75f5f396e920e146d850d6c1d437` | 2026-11-27T01:06:16.246560+00:00 |
| <a id="e027"></a>E027 / `central-search-libmpv` | [https://search.maven.org/solrsearch/select?q=libmpv&rows=100&wt=json](https://search.maven.org/solrsearch/select?q=libmpv&rows=100&wt=json) | null（未获响应） | TimeoutError: The read operation timed out；TimeoutError: The read operation timed out | 2026-11-27T01:06:51.001321+00:00 |
| <a id="e028"></a>E028 / `central-search-mpv-android` | [https://search.maven.org/solrsearch/select?q=mpv-android&rows=100&wt=json](https://search.maven.org/solrsearch/select?q=mpv-android&rows=100&wt=json) | 200 | `951822f3b98ae076a4749573a1e6739a82fc99ba24d869682248136cddcfe8df` | 2026-11-27T01:06:17.529051+00:00 |
| <a id="e029"></a>E029 / `central-search-mpv` | [https://search.maven.org/solrsearch/select?q=mpv&rows=100&wt=json](https://search.maven.org/solrsearch/select?q=mpv&rows=100&wt=json) | 200 | `2b16a4082fbf22bc2085e5246d5470bd5fd794bd7f791cd43fb199e21c944651` | 2026-11-27T01:06:17.373709+00:00 |
| <a id="e030"></a>E030 / `official-tree` | [https://api.github.com/repos/mpv-android/mpv-android/git/trees/2026-09-17?recursive=1](https://api.github.com/repos/mpv-android/mpv-android/git/trees/2026-09-17?recursive=1) | 200 | `1a840bfe729a379b1f8a33fe5d9bd460099332fa12334b7064a6488d954d5406` | 2026-11-27T01:07:39.307148+00:00 |
| <a id="e031"></a>E031 / `findlib-tree` | [https://api.github.com/repos/jarnedemeulemeester/libmpv-android/git/trees/v1.1.0?recursive=1](https://api.github.com/repos/jarnedemeulemeester/libmpv-android/git/trees/v1.1.0?recursive=1) | 200 | `3a137d0c794034368952d6e023d0846c46d5b0388c254cc64ddd4788902dec96` | 2026-11-27T01:07:39.155168+00:00 |
| <a id="e032"></a>E032 / `findroid-tree` | [https://api.github.com/repos/jarnedemeulemeester/findroid/git/trees/v1.2.0?recursive=1](https://api.github.com/repos/jarnedemeulemeester/findroid/git/trees/v1.2.0?recursive=1) | 200 | `5d82198abff2fa0b67c2a351070c9ea998051980b8d8775cdbc2085e03b8e009` | 2026-11-27T01:07:39.578631+00:00 |
| <a id="e033"></a>E033 / `jellymedia-tree` | [https://api.github.com/repos/jellyfin/jellyfin-androidx-media/git/trees/v1.9.0+1?recursive=1](https://api.github.com/repos/jellyfin/jellyfin-androidx-media/git/trees/v1.9.0+1?recursive=1) | 200 | `50cacc0ae81fba27bdd55ce1882760e6b19edddb29bf5e5d2dbe204fdbfce919` | 2026-11-27T01:07:39.014450+00:00 |
| <a id="e034"></a>E034 / `putmedia-tree` | [https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/git/trees/main?recursive=1](https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/git/trees/main?recursive=1) | 200 | `933e935df39f713a8b7665a42567507f3f06cdcaf110b5fbfa8f03176c1d52e0` | 2026-11-27T01:07:39.095489+00:00 |
| <a id="e035"></a>E035 / `weilib-tree` | [https://api.github.com/repos/weiyongzenqi/libmpv-android/git/trees/custom-r10?recursive=1](https://api.github.com/repos/weiyongzenqi/libmpv-android/git/trees/custom-r10?recursive=1) | 200 | `4d4a20f409d98fc9f2bd8300b74105a02f95e480a807541c99be194309525d89` | 2026-11-27T01:07:39.263429+00:00 |
| <a id="e036"></a>E036 / `mediakit-tree` | [https://api.github.com/repos/media-kit/libmpv-android-video-build/git/trees/v1.1.11?recursive=1](https://api.github.com/repos/media-kit/libmpv-android-video-build/git/trees/v1.1.11?recursive=1) | 200 | `d6b066a80bf38cdb7442004f5831babd9318e1f5a7777a87f70f34a85bc9178f` | 2026-11-27T01:07:39.200031+00:00 |
| <a id="e037"></a>E037 / `redis-pom` | [https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0.pom](https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0.pom) | null（未获响应） | URLError: <urlopen error _ssl.c:1015: The handshake operation timed out>；URLError: <urlopen error _ssl.c:1015: The handshake operation timed out> | 2026-11-27T01:08:14.624626+00:00 |
| <a id="e038"></a>E038 / `redis-sources` | [https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0-sources.jar](https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0-sources.jar) | 200 | `1ede8a85a3a1e2fe6d49871e409bd356d39b0626e762b69d03ea03c70b1ce834` | 2026-11-27T01:07:41.718244+00:00 |
| <a id="e039"></a>E039 / `jellymedia-pom` | [https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/1.9.0+1/media3-ffmpeg-decoder-1.9.0+1.pom](https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/1.9.0+1/media3-ffmpeg-decoder-1.9.0+1.pom) | 200 | `b6e0da47b95716e304f34ed72be46068a3c6adef69a4e0901053045a682eedfd` | 2026-11-27T01:07:42.534410+00:00 |
| <a id="e040"></a>E040 / `jellymedia-sources` | [https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/1.9.0+1/media3-ffmpeg-decoder-1.9.0+1-sources.jar](https://repo.maven.apache.org/maven2/org/jellyfin/media3/media3-ffmpeg-decoder/1.9.0+1/media3-ffmpeg-decoder-1.9.0+1-sources.jar) | 200 | `1985f070e13a9adeee9ed48c5d7dd9c14f4d1b6bf0dbcf75adad28b730c72810` | 2026-11-27T01:07:47.012240+00:00 |
| <a id="e041"></a>E041 / `putmedia-pom` | [https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/media3-ffmpeg-decoder-1.11.1+2.pom](https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/media3-ffmpeg-decoder-1.11.1+2.pom) | 200 | `456c776b484142bdf1941347b1d06b5e5029280d35106a53f32b113cb3504f38` | 2026-11-27T01:07:40.251006+00:00 |
| <a id="e042"></a>E042 / `putmedia-sources` | [https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/media3-ffmpeg-decoder-1.11.1+2-sources.jar](https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/media3-ffmpeg-decoder-1.11.1+2-sources.jar) | 200 | `9cbb286842a6bcc772b8782989131bea1f9ebf0b2a27ab012f1dd73143654656` | 2026-11-27T01:07:40.197308+00:00 |
| <a id="e043"></a>E043 / `findlib-meta` | [https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/maven-metadata.xml](https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/maven-metadata.xml) | 200 | `6a25fb8e34c89f8fee7b698a71596c4109f4a6d55a515112e640140b35cf812e` | 2026-11-27T01:07:40.311629+00:00 |
| <a id="e044"></a>E044 / `vlc-pom` | [https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/libvlc-all-3.7.8.pom](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/libvlc-all-3.7.8.pom) | 200 | `3c8a2aa53a935b603e9c19fdef78356cd4fcb8b76d440517cd5f44e9ce375595` | 2026-11-27T01:07:40.545527+00:00 |
| <a id="e045"></a>E045 / `vlc-sources` | [https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/libvlc-all-3.7.8-sources.jar](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/libvlc-all-3.7.8-sources.jar) | 200 | `be3cc8d3f8f6db59d7ae050dd4fc818290ceee1416512253f1e5a0ac06071809` | 2026-11-27T01:07:43.704684+00:00 |
| <a id="e046"></a>E046 / `media3-readme` | [https://raw.githubusercontent.com/androidx/media/1.11.1/README.md](https://raw.githubusercontent.com/androidx/media/1.11.1/README.md) | 200 | `591ae2fdcaa8174d1c3609c1bf26e397f420b4baecf5f6e79f7c2acd4fece970` | 2026-11-27T01:07:40.865389+00:00 |
| <a id="e047"></a>E047 / `media3-license` | [https://raw.githubusercontent.com/androidx/media/1.11.1/LICENSE](https://raw.githubusercontent.com/androidx/media/1.11.1/LICENSE) | 200 | `cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30` | 2026-11-27T01:07:41.767314+00:00 |
| <a id="e048"></a>E048 / `media3-ffmpeg-readme` | [https://raw.githubusercontent.com/androidx/media/1.11.1/libraries/decoder_ffmpeg/README.md](https://raw.githubusercontent.com/androidx/media/1.11.1/libraries/decoder_ffmpeg/README.md) | 200 | `514900f4b5bbd881d1f349cce84ab121cdf3a3cf09ff4ac8203d4a85bf99d4eb` | 2026-11-27T01:07:41.001084+00:00 |
| <a id="e049"></a>E049 / `media3-ffmpeg-build` | [https://raw.githubusercontent.com/androidx/media/1.11.1/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh](https://raw.githubusercontent.com/androidx/media/1.11.1/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh) | 200 | `337c88b9240b67e290c361a59c39cb2812c5bfeb5c04833b5f63b227d07c9dc2` | 2026-11-27T01:08:02.355524+00:00 |
| <a id="e050"></a>E050 / `media3-ffmpeg-jni` | [https://raw.githubusercontent.com/androidx/media/1.11.1/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc](https://raw.githubusercontent.com/androidx/media/1.11.1/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc) | 200 | `68e6919f91cf810a86ee44ca8d045e60df2e45b31a75ed2985b8100043e4ad4b` | 2026-11-27T01:07:41.532719+00:00 |
| <a id="e051"></a>E051 / `vlc-source-index` | [https://code.videolan.org/videolan/vlc-android/-/tags](https://code.videolan.org/videolan/vlc-android/-/tags) | 200 | `ee1b31ed4f5077728207fc9e1c05fe2ea84ec924da0639f1d62b6bc29d09050b` | 2026-11-27T01:07:45.266030+00:00 |
| <a id="e052"></a>E052 / `vlc-github-tree` | [https://api.github.com/repos/videolan/vlc-android/git/trees/master?recursive=1](https://api.github.com/repos/videolan/vlc-android/git/trees/master?recursive=1) | 200 | `b7e9794ba3d6f9195db9c83b7f0b7574d55b6cb05485f560dc0a8a60e1670788` | 2026-11-27T01:07:43.358368+00:00 |
| <a id="e053"></a>E053 / `vlc-gitlab-pipelines` | [https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/pipelines?status=success&per_page=3](https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/pipelines?status=success&per_page=3) | 200 | `9502db5cb7b64708cc9243dcd4379bf0b8a7c61ddaf9539eaeaee0bfa4bcdd3a` | 2026-11-27T01:07:42.802901+00:00 |
| <a id="e054"></a>E054 / `buildscripts-tree` | [https://api.github.com/repos/mpv-android/buildscripts/git/trees/master?recursive=1](https://api.github.com/repos/mpv-android/buildscripts/git/trees/master?recursive=1) | 200 | `de2e26e0a8815af2b6ac610959704de7b2ea9da7fde5299609cbd26d001a542e` | 2026-11-27T01:07:43.351972+00:00 |
| <a id="e055"></a>E055 / `official-raw-LICENSE` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/LICENSE](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/LICENSE) | 200 | `a618084dcea6a9a555571ffc1c7dd828eb40c20c8287dc3c3cbf5831ce72c506` | 2026-11-27T01:09:52.262897+00:00 |
| <a id="e056"></a>E056 / `official-raw-README_md` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/README.md](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/README.md) | 200 | `f3d3b65df75ce4f64714ac59c17836a68f36700db6dbeef226a0a16c051ca8f9` | 2026-11-27T01:09:52.396000+00:00 |
| <a id="e057"></a>E057 / `official-raw-app__src__main__java__is__xyz__mpv__MPVLib_kt` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/app/src/main/java/is/xyz/mpv/MPVLib.kt](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/app/src/main/java/is/xyz/mpv/MPVLib.kt) | 200 | `bcc2e35e50e15597e0106b4851357907328e3bf331b41c1fd58bb75906bfaa97` | 2026-11-27T01:09:52.302363+00:00 |
| <a id="e058"></a>E058 / `official-raw-app__src__main__jni__jni_utils_h` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/app/src/main/jni/jni_utils.h](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/app/src/main/jni/jni_utils.h) | 200 | `8bb5b9c597ae0e3a0e3480bff12b91c1c32ab6aed1b54e08df8fa027d1944903` | 2026-11-27T01:09:52.222290+00:00 |
| <a id="e059"></a>E059 / `official-raw-app__src__main__jni__main_cpp` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/app/src/main/jni/main.cpp](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/app/src/main/jni/main.cpp) | 200 | `265d72935e35b0cdfc82d7b80768e0d039531a46d2ab2d434f1ca1a189578f03` | 2026-11-27T01:10:13.209688+00:00 |
| <a id="e060"></a>E060 / `official-raw-buildscripts__scripts__ffmpeg_sh` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/scripts/ffmpeg.sh](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/scripts/ffmpeg.sh) | 200 | `3d6693d3ef359437ca54cabaadb973901a95198d4d917a4438d8bf285af3f6fe` | 2026-11-27T01:09:52.335674+00:00 |
| <a id="e061"></a>E061 / `official-raw-buildscripts__scripts__mpv_sh` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/scripts/mpv.sh](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/scripts/mpv.sh) | 200 | `043338c15fbbd79e505a7f96c3436fc6ba16f81e4cbd41351742e2d65f632853` | 2026-11-27T01:10:13.252655+00:00 |
| <a id="e062"></a>E062 / `official-raw-buildscripts__include__depinfo_sh` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/include/depinfo.sh](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/include/depinfo.sh) | 200 | `fb1fce0b17b0b1335e9b5b08a85053e0f7dbaeb8c4129c118ac11b9a64da24db` | 2026-11-27T01:09:52.640797+00:00 |
| <a id="e063"></a>E063 / `official-raw-_github__workflows__build_yml` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/.github/workflows/build.yml](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/.github/workflows/build.yml) | 200 | `f6d5e783f7209024b0919e540363c8681bcf93fbe0d3fb0d574c8131b8c7e9ee` | 2026-11-27T01:09:53.119390+00:00 |
| <a id="e064"></a>E064 / `official-raw-buildscripts__buildall_sh` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/buildall.sh](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/buildall.sh) | 200 | `4cf0d6cc6e106c3f235ab9fa0227b4ee4bf8788d3c66b086f8a626e72ccf85b7` | 2026-11-27T01:09:52.842822+00:00 |
| <a id="e065"></a>E065 / `findlib-raw-LICENSE` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/LICENSE](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/LICENSE) | 200 | `a618084dcea6a9a555571ffc1c7dd828eb40c20c8287dc3c3cbf5831ce72c506` | 2026-11-27T01:09:53.286038+00:00 |
| <a id="e066"></a>E066 / `findlib-raw-README_md` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/README.md](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/README.md) | null（未获响应） | ConnectionResetError: [WinError 10054] 远程主机强迫关闭了一个现有的连接。；ConnectionResetError: [WinError 10054] 远程主机强迫关闭了一个现有的连接。 | 2026-11-27T01:10:53.785557+00:00 |
| <a id="e067"></a>E067 / `findlib-raw-libmpv__src__main__java__dev__jdtech__mpv__MPVLib_kt` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/java/dev/jdtech/mpv/MPVLib.kt](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/java/dev/jdtech/mpv/MPVLib.kt) | 200 | `aeb04f55573a0e42f3fa2a6fefb59469c70b7ef531fd14d6bd1305e11d02414d` | 2026-11-27T01:09:53.388746+00:00 |
| <a id="e068"></a>E068 / `findlib-raw-libmpv__src__main__cpp__jni_utils_h` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/cpp/jni_utils.h](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/cpp/jni_utils.h) | 200 | `b172199a6d6b550a1933886a53353bfb36da60e35a95f3834d6b75422b9c20a9` | 2026-11-27T01:09:53.175292+00:00 |
| <a id="e069"></a>E069 / `findlib-raw-libmpv__src__main__cpp__main_cpp` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/cpp/main.cpp](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/cpp/main.cpp) | 200 | `b3849287b84c939ec31d011b3fa86c5c7bd3569aef10f674a4855c6494c4d3d5` | 2026-11-27T01:09:53.342987+00:00 |
| <a id="e070"></a>E070 / `findlib-raw-libmpv__src__main__cpp__render_cpp` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/cpp/render.cpp](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/src/main/cpp/render.cpp) | 200 | `2f3c432c920419521b9ca06a5c1f667ec8823be42f1634946490d2e4c71d9f3e` | 2026-11-27T01:09:53.606238+00:00 |
| <a id="e071"></a>E071 / `findlib-raw-buildscripts__scripts__ffmpeg_sh` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/scripts/ffmpeg.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/scripts/ffmpeg.sh) | 200 | `2a779ba8c78ea74009558803d1ce485e615e705ebfd46c2e7f0c892b7525e6f2` | 2026-11-27T01:09:53.736587+00:00 |
| <a id="e072"></a>E072 / `findlib-raw-buildscripts__scripts__mpv_sh` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/scripts/mpv.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/scripts/mpv.sh) | 200 | `ac87498218445215b85cb537e559d7c0b97b580a02918e1bbab91c3db3ed35e9` | 2026-11-27T01:09:53.792548+00:00 |
| <a id="e073"></a>E073 / `findlib-raw-buildscripts__include__depinfo_sh` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/include/depinfo.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/include/depinfo.sh) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:10:56.445956+00:00 |
| <a id="e074"></a>E074 / `findlib-raw-buildscripts__build_sh` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/build.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/build.sh) | 200 | `9e4e39f856fb1524bc839fb703797d578032c306158fcede8d448d50ad261d32` | 2026-11-27T01:09:53.871954+00:00 |
| <a id="e075"></a>E075 / `findlib-raw-libmpv__build_gradle_kts` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/build.gradle.kts](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv/build.gradle.kts) | 200 | `e3ec4ac2e801741486a935da3899447715448ed056815e73236af8c010a5b698` | 2026-11-27T01:09:54.061491+00:00 |
| <a id="e076"></a>E076 / `findlib-raw-_github__workflows__build_yaml` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/.github/workflows/build.yaml](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/.github/workflows/build.yaml) | 200 | `b38a13109cecabb4797185208147a278410ccbe1e97e23006fb88db03ed9c6cd` | 2026-11-27T01:09:54.347421+00:00 |
| <a id="e077"></a>E077 / `findlib-raw-_github__workflows__publish_yaml` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/.github/workflows/publish.yaml](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/.github/workflows/publish.yaml) | 200 | `f9b3c6ebd664a1f47f35ef5e099ddeaaa0e92803798d52d00cad56fd041c86ba` | 2026-11-27T01:09:54.299752+00:00 |
| <a id="e078"></a>E078 / `findroid-raw-LICENSE` | [https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/LICENSE](https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/LICENSE) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:10:56.947949+00:00 |
| <a id="e079"></a>E079 / `findroid-raw-gradle__libs_versions_toml` | [https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/gradle/libs.versions.toml](https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/gradle/libs.versions.toml) | 200 | `f344cb08b23cadf80451a9ab50331e22184e2b53774b28c0cf917c560e4696a8` | 2026-11-27T01:09:54.540352+00:00 |
| <a id="e080"></a>E080 / `findroid-raw-player__local__src__main__java__dev__jdtech__jellyfin__player__local__mpv__MPVPlayer_kt` | [https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/player/local/src/main/java/dev/jdtech/jellyfin/player/local/mpv/MPVPlayer.kt](https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/player/local/src/main/java/dev/jdtech/jellyfin/player/local/mpv/MPVPlayer.kt) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:10:57.396681+00:00 |
| <a id="e081"></a>E081 / `weilib-raw-LICENSE` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/LICENSE](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/LICENSE) | 200 | `a618084dcea6a9a555571ffc1c7dd828eb40c20c8287dc3c3cbf5831ce72c506` | 2026-11-27T01:09:54.864040+00:00 |
| <a id="e082"></a>E082 / `weilib-raw-README_md` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/README.md](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/README.md) | 200 | `a1613755e7a957a8d60b85b3e6c05a843c14951a620b6b574eb4d005b7bd7839` | 2026-11-27T01:09:55.017047+00:00 |
| <a id="e083"></a>E083 / `weilib-raw-libmpv__src__main__java__dev__jdtech__mpv__MPVLib_kt` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/libmpv/src/main/java/dev/jdtech/mpv/MPVLib.kt](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/libmpv/src/main/java/dev/jdtech/mpv/MPVLib.kt) | 200 | `89592a86417c3a827964f067f1b1edafd4a02c5a77d6a8b520ad2baf690d1dd7` | 2026-11-27T01:09:55.353508+00:00 |
| <a id="e084"></a>E084 / `weilib-raw-buildscripts__scripts__ffmpeg_sh` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/buildscripts/scripts/ffmpeg.sh](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/buildscripts/scripts/ffmpeg.sh) | 200 | `2a779ba8c78ea74009558803d1ce485e615e705ebfd46c2e7f0c892b7525e6f2` | 2026-11-27T01:09:55.484933+00:00 |
| <a id="e085"></a>E085 / `weilib-raw-buildscripts__scripts__mpv_sh` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/buildscripts/scripts/mpv.sh](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/buildscripts/scripts/mpv.sh) | 200 | `6619d5143ca2e054fcb0066365ab81f068450c7b6f5789cfbbfbba6ec54e0007` | 2026-11-27T01:09:56.038844+00:00 |
| <a id="e086"></a>E086 / `weilib-raw-buildscripts__include__depinfo_sh` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/buildscripts/include/depinfo.sh](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/buildscripts/include/depinfo.sh) | 200 | `428cd64f7567ee338f2f5f064502a6261fc816af36933210a055ebc64e8f5335` | 2026-11-27T01:09:55.932834+00:00 |
| <a id="e087"></a>E087 / `weilib-raw-_github__workflows__build-custom_yaml` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/.github/workflows/build-custom.yaml](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/.github/workflows/build-custom.yaml) | 200 | `0768fe33c7642fb15b7bc8352f7be7e136591981a4abb331e8a41f83cb192e7f` | 2026-11-27T01:09:56.453663+00:00 |
| <a id="e088"></a>E088 / `weilib-raw-scripts__apply-custom-patches_sh` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/scripts/apply-custom-patches.sh](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/scripts/apply-custom-patches.sh) | 200 | `0b34ed95d6f32a5be3f4ffb0379ec3e997483e1ad9ac2406e15f9ed42dbfe584` | 2026-11-27T01:09:56.598303+00:00 |
| <a id="e089"></a>E089 / `weilib-raw-libmpv__build_gradle_kts` | [https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/libmpv/build.gradle.kts](https://raw.githubusercontent.com/weiyongzenqi/libmpv-android/custom-r10/libmpv/build.gradle.kts) | 200 | `c97f50e6608150f65e9bc1a10698df0c19ab9c05f846eaa3be16066b34efedc1` | 2026-11-27T01:09:56.942115+00:00 |
| <a id="e090"></a>E090 / `mediakit-raw-LICENSE` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/LICENSE](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/LICENSE) | 200 | `8f25da1621b9e063833aaae0d4a28c6b83c3e70176aad0fae5e4893e219ae799` | 2026-11-27T01:09:57.539668+00:00 |
| <a id="e091"></a>E091 / `mediakit-raw-buildscripts__build_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/build.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/build.sh) | 200 | `b63326ce85fa2362d66650391545b356c0a63f6fd2c6a1373a138032d543f4c6` | 2026-11-27T01:09:57.434600+00:00 |
| <a id="e092"></a>E092 / `mediakit-raw-buildscripts__scripts__mpv_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/scripts/mpv.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/scripts/mpv.sh) | 200 | `313a43236bce351c146b7ab715c5011e39cc83340d48d69bf3042d4c21c9e6b1` | 2026-11-27T01:09:57.896047+00:00 |
| <a id="e093"></a>E093 / `mediakit-raw-buildscripts__include__depinfo_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/include/depinfo.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/include/depinfo.sh) | 200 | `f537bfc7fcf988213164c935267139b49b510bcbeb8dfe8985a19eacbe1890cf` | 2026-11-27T01:09:59.159032+00:00 |
| <a id="e094"></a>E094 / `mediakit-raw-buildscripts__bundle_default_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/bundle_default.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/bundle_default.sh) | 200 | `5859bd4e2a5f5a39a7aa6c0549d2cf3883c09ebc04ca5f0ff545172ed2ac0cb5` | 2026-11-27T01:09:58.386302+00:00 |
| <a id="e095"></a>E095 / `mediakit-raw-buildscripts__bundle_full_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/bundle_full.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/bundle_full.sh) | 200 | `6f233041390b864746ccafa21f0932089bdc26aac04041ef39f2f279549779de` | 2026-11-27T01:09:58.844754+00:00 |
| <a id="e096"></a>E096 / `mediakit-raw-buildscripts__bundle_encoders-gpl_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/bundle_encoders-gpl.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/bundle_encoders-gpl.sh) | 200 | `cd77ab7c7c32e23739f6e02ce6fc12c9c457362da2e4c4f3f1156bfa1d1849e9` | 2026-11-27T01:09:59.996819+00:00 |
| <a id="e097"></a>E097 / `mediakit-raw-_github__workflows__build_yaml` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/.github/workflows/build.yaml](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/.github/workflows/build.yaml) | 200 | `0c58ca8360da8ab125e5d5a1fea634cae647aad56f5b1bed0f8e98c755faf49d` | 2026-11-27T01:09:59.656467+00:00 |
| <a id="e098"></a>E098 / `mediakit-raw-buildscripts__patches__mpv__mpv_lavc_set_java_vm_patch` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/patches/mpv/mpv_lavc_set_java_vm.patch](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/patches/mpv/mpv_lavc_set_java_vm.patch) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:11:02.709970+00:00 |
| <a id="e099"></a>E099 / `jellymedia-raw-LICENSE` | [https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/LICENSE](https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/LICENSE) | 200 | `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986` | 2026-11-27T01:10:00.533121+00:00 |
| <a id="e100"></a>E100 / `jellymedia-raw-build_sh` | [https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/build.sh](https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/build.sh) | 200 | `835aa43e9c1cd6f9cd155546373084630c1301470607da5ef8ca7d21c1cd7c60` | 2026-11-27T01:10:01.046387+00:00 |
| <a id="e101"></a>E101 / `jellymedia-raw-media3-ffmpeg-decoder__build_gradle_kts` | [https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/media3-ffmpeg-decoder/build.gradle.kts](https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/media3-ffmpeg-decoder/build.gradle.kts) | 200 | `8d56664558636b1683279e4ecbef0ee7c1fe89e884d69f81fcb974ea919f8021` | 2026-11-27T01:10:01.524394+00:00 |
| <a id="e102"></a>E102 / `jellymedia-raw-_github__workflows__extension-build_yaml` | [https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/.github/workflows/extension-build.yaml](https://raw.githubusercontent.com/jellyfin/jellyfin-androidx-media/v1.9.0+1/.github/workflows/extension-build.yaml) | 200 | `96a6d7205200c6ce41964f543aa8ee273b24cde8fad8c4a6309b62ab157b3bf6` | 2026-11-27T01:10:02.112074+00:00 |
| <a id="e103"></a>E103 / `putmedia-raw-LICENSE` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/LICENSE](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/LICENSE) | 200 | `cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30` | 2026-11-27T01:10:02.775652+00:00 |
| <a id="e104"></a>E104 / `putmedia-raw-NOTICE` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/NOTICE](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/NOTICE) | 200 | `fd06dffb2b0c054c6f948d68192119ded34895582d25b41c2ac8bef66cbbaf37` | 2026-11-27T01:10:03.259330+00:00 |
| <a id="e105"></a>E105 / `putmedia-raw-README_md` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/README.md](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/README.md) | 200 | `2866f20a0f5cb8591ae80b4246bc67ee1350c3ff23d61905d7a5971201428312` | 2026-11-27T01:10:03.764848+00:00 |
| <a id="e106"></a>E106 / `putmedia-raw-scripts__build-ffmpeg_sh` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/scripts/build-ffmpeg.sh](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/scripts/build-ffmpeg.sh) | 200 | `a4386c7c0619839c2288cdbb3f82cb580f8158d78438071ead14f79147336102` | 2026-11-27T01:10:04.342836+00:00 |
| <a id="e107"></a>E107 / `putmedia-raw-scripts__package-ffmpeg-source_sh` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/scripts/package-ffmpeg-source.sh](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/scripts/package-ffmpeg-source.sh) | 200 | `2779ee796a1c01f8cd6ea8750945ae0d543557972ea27cb3ca53b095797c394d` | 2026-11-27T01:10:04.838399+00:00 |
| <a id="e108"></a>E108 / `putmedia-raw-_github__workflows__ci_yml` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/.github/workflows/ci.yml](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/.github/workflows/ci.yml) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:11:07.914735+00:00 |
| <a id="e109"></a>E109 / `putmedia-raw-build_gradle_kts` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/build.gradle.kts](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/build.gradle.kts) | 200 | `85118e796b2482bf8967988519782cab9e9e80dc221ad12c83f677d37fbde1bd` | 2026-11-27T01:10:13.812897+00:00 |
| <a id="e110"></a>E110 / `findlib-pom` | [https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.pom](https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.pom) | 200 | `954278bd1abbaeb0c0a50d9c96e7d16a149bf5dc335bc0727e5aadfe4ebb7e5d` | 2026-11-27T01:10:18.082891+00:00 |
| <a id="e111"></a>E111 / `findlib-sources` | [https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0-sources.jar](https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0-sources.jar) | 200 | `c6deada2fac53b8ea6523dbda77597b128006674616f140f04df23264c6d1aa3` | 2026-11-27T01:10:14.764461+00:00 |
| <a id="e112"></a>E112 / `redis-pom-retry` | [https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0.pom](https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0.pom) | 200 | `eed513cc866684a3d9c5b7e1ca80095b5ef7e322631f8780dd9f7a0e39b51258` | 2026-11-27T01:10:15.815655+00:00 |
| <a id="e113"></a>E113 / `vlcjni-tags` | [https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/repository/tags?per_page=10](https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/repository/tags?per_page=10) | 200 | `4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945` | 2026-11-27T01:10:17.027834+00:00 |
| <a id="e114"></a>E114 / `vlcjni-tree` | [https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/repository/tree?recursive=true&per_page=100&ref=3.7.8](https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/repository/tree?recursive=true&per_page=100&ref=3.7.8) | 404 | `d4a900f18511fa3a254c6a5e1f6ff51038d85800577efcb9a93d68d79459d610` | 2026-11-27T01:10:18.143204+00:00 |
| <a id="e115"></a>E115 / `vlcjni-pipelines` | [https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/pipelines?status=success&per_page=3](https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/pipelines?status=success&per_page=3) | 200 | `df5e72b3654477da952202cd7cd23676f0e001ec50ec647751a132a6bd362b63` | 2026-11-27T01:10:19.254740+00:00 |
| <a id="e116"></a>E116 / `jitpack-findlib-status` | [https://jitpack.io/api/builds/com.github.jarnedemeulemeester/libmpv-android/v1.1.0](https://jitpack.io/api/builds/com.github.jarnedemeulemeester/libmpv-android/v1.1.0) | 200 | `68d7084d4f5af16e438603735da7dce79da12dec850b37193c08e4080f239c72` | 2026-11-27T01:10:19.317597+00:00 |
| <a id="e117"></a>E117 / `jitpack-search-libmpv` | [https://jitpack.io/api/search?q=libmpv](https://jitpack.io/api/search?q=libmpv) | 200 | `44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a` | 2026-11-27T01:10:20.373739+00:00 |
| <a id="e118"></a>E118 / `jitpack-search-mpv-android` | [https://jitpack.io/api/search?q=mpv-android](https://jitpack.io/api/search?q=mpv-android) | 200 | `44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a` | 2026-11-27T01:10:20.470405+00:00 |
| <a id="e119"></a>E119 / `jitpack-search-mpv` | [https://jitpack.io/api/search?q=mpv](https://jitpack.io/api/search?q=mpv) | 200 | `44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a` | 2026-11-27T01:10:21.326944+00:00 |
| <a id="e120"></a>E120 / `central-search-libmpv-retry` | [https://search.maven.org/solrsearch/select?q=libmpv&rows=100&wt=json](https://search.maven.org/solrsearch/select?q=libmpv&rows=100&wt=json) | 200 | `954edfe9f638cb95c1d11ef1544f1696fecc14012134c119e12d8d92e1cd2ef3` | 2026-11-27T01:12:20.228140+00:00 |
| <a id="e121"></a>E121 / `findlib-raw-README_md-retry` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/README.md](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/README.md) | 200 | `c8bd6f975000db7c5ef58c002486f497cbc52b21f245b0c5d82d4a1d63785071` | 2026-11-27T01:12:18.304785+00:00 |
| <a id="e122"></a>E122 / `findlib-raw-buildscripts__include__depinfo_sh-retry` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/include/depinfo.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/include/depinfo.sh) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:20.897557+00:00 |
| <a id="e123"></a>E123 / `findroid-raw-LICENSE-retry` | [https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/LICENSE](https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/LICENSE) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:20.908783+00:00 |
| <a id="e124"></a>E124 / `findroid-raw-player__local__src__main__java__dev__jdtech__jellyfin__player__local__mpv__MPVPlayer_kt-retry` | [https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/player/local/src/main/java/dev/jdtech/jellyfin/player/local/mpv/MPVPlayer.kt](https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/player/local/src/main/java/dev/jdtech/jellyfin/player/local/mpv/MPVPlayer.kt) | 200 | `f1596bd52de30cb5952e3cb13054e469f82e5288492e10060ff81cafb9986f09` | 2026-11-27T01:12:18.411115+00:00 |
| <a id="e125"></a>E125 / `mediakit-raw-buildscripts__patches__mpv__mpv_lavc_set_java_vm_patch-retry` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/patches/mpv/mpv_lavc_set_java_vm.patch](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/patches/mpv/mpv_lavc_set_java_vm.patch) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:20.874388+00:00 |
| <a id="e126"></a>E126 / `putmedia-raw-_github__workflows__ci_yml-retry` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/.github/workflows/ci.yml](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/.github/workflows/ci.yml) | 200 | `245935fa5e16c49505351a08d3b27bff3387633d9dcebf255c2c2076be78a6e7` | 2026-11-27T01:12:18.814336+00:00 |
| <a id="e127"></a>E127 / `official-successful-jobs` | [https://api.github.com/repos/mpv-android/mpv-android/actions/runs/45482560222/jobs?per_page=100](https://api.github.com/repos/mpv-android/mpv-android/actions/runs/45482560222/jobs?per_page=100) | 200 | `678d60f9447f8426464a318a4157f268c4b50258506667e3c9a327f230447a14` | 2026-11-27T01:12:18.648160+00:00 |
| <a id="e128"></a>E128 / `findlib-successful-jobs` | [https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs/44903453432/jobs?per_page=100](https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs/44903453432/jobs?per_page=100) | 200 | `6b5d0cccbc44b92f021b8f31a0635d333042c771eefe4e8ed507f30806ef5ad3` | 2026-11-27T01:12:19.161161+00:00 |
| <a id="e129"></a>E129 / `weilib-successful-jobs` | [https://api.github.com/repos/weiyongzenqi/libmpv-android/actions/runs/31273091109/jobs?per_page=100](https://api.github.com/repos/weiyongzenqi/libmpv-android/actions/runs/31273091109/jobs?per_page=100) | 200 | `a5e6ada14a50b551228e07b62837bee35843f21e6aac8817a35d36705915d27b` | 2026-11-27T01:12:19.431421+00:00 |
| <a id="e130"></a>E130 / `mediakit-successful-jobs` | [https://api.github.com/repos/media-kit/libmpv-android-video-build/actions/runs/21402652522/jobs?per_page=100](https://api.github.com/repos/media-kit/libmpv-android-video-build/actions/runs/21402652522/jobs?per_page=100) | 200 | `56172089f780760a88a1dab97d1ba0fe9141293ea7f156966002be7e81a55538` | 2026-11-27T01:12:19.571179+00:00 |
| <a id="e131"></a>E131 / `jellymedia-successful-jobs` | [https://api.github.com/repos/jellyfin/jellyfin-androidx-media/actions/runs/43562009130/jobs?per_page=100](https://api.github.com/repos/jellyfin/jellyfin-androidx-media/actions/runs/43562009130/jobs?per_page=100) | 200 | `aacddd13841a996d7ade6441c05d2c00b07359741224767d10740c540fd39a28` | 2026-11-27T01:12:19.744581+00:00 |
| <a id="e132"></a>E132 / `putmedia-successful-jobs` | [https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/actions/runs/45810032566/jobs?per_page=100](https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/actions/runs/45810032566/jobs?per_page=100) | 200 | `5798de4a8cfdefc19bb17bf09926f98197d38f9ef97940d5df1720d0db51b4ca` | 2026-11-27T01:12:20.185806+00:00 |
| <a id="e133"></a>E133 / `findlib-tag-ref` | [https://api.github.com/repos/jarnedemeulemeester/libmpv-android/git/ref/tags/v1.1.0](https://api.github.com/repos/jarnedemeulemeester/libmpv-android/git/ref/tags/v1.1.0) | 403 | `b8880fe992d5acb643847afe52b04970c53425e58e4d7d4bbd0be9349e992c3e` | 2026-11-27T01:12:19.929393+00:00 |
| <a id="e134"></a>E134 / `putmedia-tag-ref` | [https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/git/ref/tags/v1.11.1+2](https://api.github.com/repos/putdotio/media3-ffmpeg-decoder/git/ref/tags/v1.11.1+2) | 403 | `b8880fe992d5acb643847afe52b04970c53425e58e4d7d4bbd0be9349e992c3e` | 2026-11-27T01:12:20.036859+00:00 |
| <a id="e135"></a>E135 / `mediakit-raw-buildscripts__flavors__default_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/flavors/default.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/flavors/default.sh) | 200 | `661b3744adcd2861ecb956f64ea0c90f80c581ef1ae137cea99fd92b9bee2dfc` | 2026-11-27T01:12:20.528877+00:00 |
| <a id="e136"></a>E136 / `mediakit-raw-buildscripts__flavors__full_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/flavors/full.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/flavors/full.sh) | 200 | `a3b3ba803083a64618d667bae6ff80b295d1eb4901bf3e38ef92ede40050ac3e` | 2026-11-27T01:12:20.425970+00:00 |
| <a id="e137"></a>E137 / `mediakit-raw-buildscripts__flavors__encoders-gpl_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/flavors/encoders-gpl.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/flavors/encoders-gpl.sh) | 200 | `afbc9250d9319e99d814feaf40e23c18b23f997521ec0a92de99e459366df665` | 2026-11-27T01:12:21.553385+00:00 |
| <a id="e138"></a>E138 / `mediakit-raw-buildscripts__include__download-deps_sh` | [https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/include/download-deps.sh](https://raw.githubusercontent.com/media-kit/libmpv-android-video-build/v1.1.11/buildscripts/include/download-deps.sh) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:23.279536+00:00 |
| <a id="e139"></a>E139 / `putmedia-raw-gradle_properties` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/gradle.properties](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/gradle.properties) | 200 | `23a4716951c04d01a1936034a38c9f7dcdd7e169e785538c8b1342a4e999df82` | 2026-11-27T01:12:20.776862+00:00 |
| <a id="e140"></a>E140 / `putmedia-raw-_gitmodules` | [https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/.gitmodules](https://raw.githubusercontent.com/putdotio/media3-ffmpeg-decoder/283b3e9ff4d8d1b29071feb5537070ba7253ca5e/.gitmodules) | 200 | `7a4091cf48bbd090ebe6f0547dfee9936e52cb94523926e3089e3de3697dca73` | 2026-11-27T01:12:21.003271+00:00 |
| <a id="e141"></a>E141 / `findlib-v1-raw-buildscripts__scripts__ffmpeg_sh` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.0.0/buildscripts/scripts/ffmpeg.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.0.0/buildscripts/scripts/ffmpeg.sh) | 200 | `2a779ba8c78ea74009558803d1ce485e615e705ebfd46c2e7f0c892b7525e6f2` | 2026-11-27T01:12:21.058447+00:00 |
| <a id="e142"></a>E142 / `findlib-v1-raw-libmpv__src__main__java__dev__jdtech__mpv__MPVLib_kt` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.0.0/libmpv/src/main/java/dev/jdtech/mpv/MPVLib.kt](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.0.0/libmpv/src/main/java/dev/jdtech/mpv/MPVLib.kt) | 200 | `21100b6a28a42106609aa3c45ebe719f144796d62a105c104b5fdda9b8c60475` | 2026-11-27T01:12:21.240253+00:00 |
| <a id="e143"></a>E143 / `findlib-raw-buildscripts__scripts__libplacebo_sh` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/scripts/libplacebo.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/v1.1.0/buildscripts/scripts/libplacebo.sh) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:24.070808+00:00 |
| <a id="e144"></a>E144 / `official-raw-buildscripts__scripts__libplacebo_sh` | [https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/scripts/libplacebo.sh](https://raw.githubusercontent.com/mpv-android/mpv-android/2026-09-17/buildscripts/scripts/libplacebo.sh) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:24.117239+00:00 |
| <a id="e145"></a>E145 / `redis-aar-hash` | [https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0.aar.sha256](https://repo.maven.apache.org/maven2/io/github/706412584/libmpv/1.0.0/libmpv-1.0.0.aar.sha256) | 200 | `37f256fe74f9cdf206531f575085bda4a9128592b3d8ac50cb620f411403d3c6` | 2026-11-27T01:12:22.278797+00:00 |
| <a id="e146"></a>E146 / `putmedia-maven-index` | [https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/](https://repo.maven.apache.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/) | 200 | `e5ab5454750a5280676a94f7b5ee41adb0e7d4d28d7d617cdfe7bb12ec04f714` | 2026-11-27T01:12:22.330531+00:00 |
| <a id="e147"></a>E147 / `vlc-tag` | [https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/repository/tags/libvlc-3.7.8](https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/repository/tags/libvlc-3.7.8) | 200 | `6987ba10129549aa14e334c280bd3ac9b346a53938c5d531beb7dcf79bdc9159` | 2026-11-27T01:12:24.436190+00:00 |
| <a id="e148"></a>E148 / `vlc-release-tree` | [https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/repository/tree?ref=libvlc-3.7.8&per_page=100](https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/repository/tree?ref=libvlc-3.7.8&per_page=100) | 200 | `d1a0893b16eed1f6b391ee6a50ac5ac0ba7aa42414a9df3d13a42ea8a9343e77` | 2026-11-27T01:12:23.378841+00:00 |
| <a id="e149"></a>E149 / `vlc-release-pipelines` | [https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/pipelines?ref=libvlc-3.7.8&per_page=5](https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/pipelines?ref=libvlc-3.7.8&per_page=5) | 200 | `fd234dc444bbd41bcc19a781fdca0486fe97aeb980286dbb796731fab07ed3be` | 2026-11-27T01:12:24.475729+00:00 |
| <a id="e150"></a>E150 / `vlcjni-current-tree` | [https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/repository/tree?recursive=true&per_page=100](https://code.videolan.org/api/v4/projects/videolan%2Flibvlcjni/repository/tree?recursive=true&per_page=100) | 200 | `1e7c7ef6e4fa3398a8990b0c523de8ceca95a96344e9610eefa1973ec0669a65` | 2026-11-27T01:12:26.037854+00:00 |
| <a id="e151"></a>E151 / `ffmpeg-n8-jni` | [https://raw.githubusercontent.com/FFmpeg/FFmpeg/n8.1.2/libavcodec/jni.h](https://raw.githubusercontent.com/FFmpeg/FFmpeg/n8.1.2/libavcodec/jni.h) | 200 | `f98405ffb7ba26665cde92daef33bc4371c91aa6c85b522b36864ed289600ebc` | 2026-11-27T01:12:25.078305+00:00 |
| <a id="e152"></a>E152 / `ffmpeg-n9-jni` | [https://raw.githubusercontent.com/FFmpeg/FFmpeg/n9.0.1/libavcodec/jni.h](https://raw.githubusercontent.com/FFmpeg/FFmpeg/n9.0.1/libavcodec/jni.h) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:28.127276+00:00 |
| <a id="e153"></a>E153 / `mpv-license` | [https://raw.githubusercontent.com/mpv-player/mpv/78d43740f52db817d98bcf24fb30a76ab6fa13ff/Copyright](https://raw.githubusercontent.com/mpv-player/mpv/78d43740f52db817d98bcf24fb30a76ab6fa13ff/Copyright) | null（未获响应） | URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。>；URLError: <urlopen error [WinError 10060] 由于连接方在一段时间后没有正确答复或连接的主机没有反应，连接尝试失败。> | 2026-11-27T01:13:29.084396+00:00 |
| <a id="e154"></a>E154 / `ffmpeg-license` | [https://ffmpeg.org/legal.html](https://ffmpeg.org/legal.html) | 200 | `0c0f84b347baa5edb55ad594cb9b8dc3a6ae47b652131ff4533a16b3773e89df` | 2026-11-27T01:13:21.674274+00:00 |
| <a id="e155"></a>E155 / `findlib-depinfo-alt` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/refs/tags/v1.1.0/buildscripts/include/depinfo.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/refs/tags/v1.1.0/buildscripts/include/depinfo.sh) | null（未获响应） | ConnectionResetError: [WinError 10054] 远程主机强迫关闭了一个现有的连接。；ConnectionResetError: [WinError 10054] 远程主机强迫关闭了一个现有的连接。 | 2026-11-27T01:15:07.126356+00:00 |
| <a id="e156"></a>E156 / `findroid-license-alt` | [https://raw.githubusercontent.com/jarnedemeulemeester/findroid/refs/tags/v1.2.0/LICENSE](https://raw.githubusercontent.com/jarnedemeulemeester/findroid/refs/tags/v1.2.0/LICENSE) | 200 | `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986` | 2026-11-27T01:14:48.315331+00:00 |
| <a id="e157"></a>E157 / `findlib-placebo-alt` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/refs/tags/v1.1.0/buildscripts/scripts/libplacebo.sh](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/refs/tags/v1.1.0/buildscripts/scripts/libplacebo.sh) | 200 | `4ab6e0fad71539ee8880a380b90bd53a7f8f4e3076156b5638c93f416b7a6892` | 2026-11-27T01:14:49.301270+00:00 |
| <a id="e158"></a>E158 / `official-placebo-alt` | [https://raw.githubusercontent.com/mpv-android/mpv-android/refs/tags/2026-09-17/buildscripts/scripts/libplacebo.sh](https://raw.githubusercontent.com/mpv-android/mpv-android/refs/tags/2026-09-17/buildscripts/scripts/libplacebo.sh) | 200 | `7cd7f3a6c9f7da6176be5bfc0c6d3c0be39ea5582919f3b6dd2ddb82a6342953` | 2026-11-27T01:14:48.224607+00:00 |
| <a id="e159"></a>E159 / `mediakit-mpv-license-alt` | [https://raw.githubusercontent.com/media-kit/mpv/78d43740f52db817d98bcf24fb30a76ab6fa13ff/Copyright](https://raw.githubusercontent.com/media-kit/mpv/78d43740f52db817d98bcf24fb30a76ab6fa13ff/Copyright) | 404 | `d5558cd419c8d46bdc958064cb97f963d1ea793866414c025906ec15033512ed` | 2026-11-27T01:14:48.180385+00:00 |
| <a id="e160"></a>E160 / `ffmpeg-n6-jni` | [https://raw.githubusercontent.com/FFmpeg/FFmpeg/n6.0/libavcodec/jni.h](https://raw.githubusercontent.com/FFmpeg/FFmpeg/n6.0/libavcodec/jni.h) | 200 | `18ca8eae5bce081b4eef1b1f61a62aefed1d4e6e3cde41487c81fb96ee709e51` | 2026-11-27T01:14:48.270687+00:00 |
| <a id="e161"></a>E161 / `vlc-release-compile` | [https://code.videolan.org/videolan/vlc-android/-/raw/libvlc-3.7.8/buildsystem/compile.sh](https://code.videolan.org/videolan/vlc-android/-/raw/libvlc-3.7.8/buildsystem/compile.sh) | 200 | `63051ced420361045a9b1a7ff6300b93fcba510b70e655b9c3228c9c415962c0` | 2026-11-27T01:14:49.876754+00:00 |
| <a id="e162"></a>E162 / `vlc-release-buildgradle` | [https://code.videolan.org/videolan/vlc-android/-/raw/libvlc-3.7.8/build.gradle](https://code.videolan.org/videolan/vlc-android/-/raw/libvlc-3.7.8/build.gradle) | 200 | `65337739a84838e5b01a1458bce0223b0c36ff8108427bdfda7ba6163639b8fb` | 2026-11-27T01:14:49.150668+00:00 |
| <a id="e163"></a>E163 / `vlc-release-jobs` | [https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/pipelines/754008/jobs?per_page=100](https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/pipelines/754008/jobs?per_page=100) | 200 | `395b35addaf8ed12448f0e8a797bf47e0909fa14c9a37203b58181521ecde4db` | 2026-11-27T01:14:51.044667+00:00 |
| <a id="e164"></a>E164 / `vlcjni-current-readme` | [https://code.videolan.org/videolan/libvlcjni/-/raw/master/README.md](https://code.videolan.org/videolan/libvlcjni/-/raw/master/README.md) | 200 | `2bf641345c7c0d940f605b44bd276feed9616fccfc1792c3a6e236de74ea5e5e` | 2026-11-27T01:14:49.346664+00:00 |
| <a id="e165"></a>E165 / `vlcjni-current-build` | [https://code.videolan.org/videolan/libvlcjni/-/raw/master/buildsystem/compile-libvlc.sh](https://code.videolan.org/videolan/libvlcjni/-/raw/master/buildsystem/compile-libvlc.sh) | 200 | `f5a48dd640baa5b0c6b5a8f9b6c93ec54d18db0de7f6fe96c6b19c41e0094bee` | 2026-11-27T01:14:49.423848+00:00 |
| <a id="e166"></a>E166 / `vlcjni-lgpl` | [https://code.videolan.org/videolan/libvlcjni/-/raw/master/libvlc/COPYING.LIB](https://code.videolan.org/videolan/libvlcjni/-/raw/master/libvlc/COPYING.LIB) | 200 | `dc626520dcd53a22f727af3ee42c770e56c97a64fe3adb063799d8ab032fe551` | 2026-11-27T01:14:49.644242+00:00 |
| <a id="e167"></a>E167 / `media3-release-page` | [https://github.com/androidx/media/releases/tag/1.11.1](https://github.com/androidx/media/releases/tag/1.11.1) | 200 | `226379dcf02e841947a73cce7c093eb4bff522f0f7da9ed04e25a82cc84ae056` | 2026-11-27T01:14:50.951866+00:00 |
| <a id="e168"></a>E168 / `putmedia-tag-page` | [https://github.com/putdotio/media3-ffmpeg-decoder/tree/v1.11.1%2B2](https://github.com/putdotio/media3-ffmpeg-decoder/tree/v1.11.1%2B2) | 200 | `06c424c837c461a82ce53bd8c0ca536a5eff4502fd11dd368800cea05bccf462` | 2026-11-27T01:14:50.999989+00:00 |
| <a id="e169"></a>E169 / `jellymedia-ffmpeg-build-pinned` | [https://raw.githubusercontent.com/androidx/media/7cc1056f840ce226598d3b990d4a6f7cd17e2831/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh](https://raw.githubusercontent.com/androidx/media/7cc1056f840ce226598d3b990d4a6f7cd17e2831/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh) | 200 | `337c88b9240b67e290c361a59c39cb2812c5bfeb5c04833b5f63b227d07c9dc2` | 2026-11-27T01:14:49.835974+00:00 |
| <a id="e170"></a>E170 / `vlc-release-ci` | [https://code.videolan.org/videolan/vlc-android/-/raw/libvlc-3.7.8/buildsystem/gitlab/.gitlab-ci.yml](https://code.videolan.org/videolan/vlc-android/-/raw/libvlc-3.7.8/buildsystem/gitlab/.gitlab-ci.yml) | 200 | `00727b4f780b4b3029863ea5b67e1f8faa110d3cf44f0cbcc72ec6aacf4facc7` | 2026-11-27T01:16:23.721125+00:00 |
| <a id="e171"></a>E171 / `vlc-arm64-build-log` | [https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/jobs/2994757/trace](https://code.videolan.org/api/v4/projects/videolan%2Fvlc-android/jobs/2994757/trace) | 401 | `51542f5c4584eb471dd661ca8245b813e7aed5ac9d1cbefdc7b60a8743d443bf` | 2026-11-27T01:16:22.158552+00:00 |
| <a id="e172"></a>E172 / `vlcjni-pinned-build` | [https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/build-libvlc.sh](https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/build-libvlc.sh) | 404 | `49ee175d7ade4499567e449712c3a4550ce2c14e65d5b5d1e0fea5577eabdde4` | 2026-11-27T01:16:22.849477+00:00 |
| <a id="e173"></a>E173 / `vlcjni-pinned-get-vlc` | [https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/get-vlc.sh](https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/get-vlc.sh) | 200 | `0a9ff86b44e2f6e28e0110385709bab96e24b6be7531a40c99705b575cd0e6bc` | 2026-11-27T01:16:22.368327+00:00 |
| <a id="e174"></a>E174 / `official-mpv-spdif` | [https://raw.githubusercontent.com/mpv-player/mpv/0b7ed670f7c353dd3dd4f8ae0fc788a181a15aa6/audio/decode/ad_spdif.c](https://raw.githubusercontent.com/mpv-player/mpv/0b7ed670f7c353dd3dd4f8ae0fc788a181a15aa6/audio/decode/ad_spdif.c) | 200 | `275391837387e491f176923d3d914336c259696b94a48df85ee00e59043db6ed` | 2026-11-27T01:16:22.083045+00:00 |
| <a id="e175"></a>E175 / `official-mpv-audiotrack` | [https://raw.githubusercontent.com/mpv-player/mpv/0b7ed670f7c353dd3dd4f8ae0fc788a181a15aa6/audio/out/ao_audiotrack.c](https://raw.githubusercontent.com/mpv-player/mpv/0b7ed670f7c353dd3dd4f8ae0fc788a181a15aa6/audio/out/ao_audiotrack.c) | 200 | `6f6c1b9314c7c856986e8dc8c04ba26087ff947ceb3076653958a9e96a350d48` | 2026-11-27T01:16:43.376126+00:00 |
| <a id="e176"></a>E176 / `findlib-tag-page` | [https://github.com/jarnedemeulemeester/libmpv-android/tree/v1.1.0](https://github.com/jarnedemeulemeester/libmpv-android/tree/v1.1.0) | 200 | `3af77bed99f83196666ef70916a99a7ac1a6020c3fc7e95a8cccba8875598d54` | 2026-11-27T01:16:23.652018+00:00 |
| <a id="e177"></a>E177 / `findlib-event` | [https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/refs/tags/v1.1.0/libmpv/src/main/cpp/event.cpp](https://raw.githubusercontent.com/jarnedemeulemeester/libmpv-android/refs/tags/v1.1.0/libmpv/src/main/cpp/event.cpp) | 200 | `bb25757209f436a49bebf51a02f8a37457b3ba17b05f9123eb70e53c38a25a98` | 2026-11-27T01:16:21.626781+00:00 |
| <a id="e178"></a>E178 / `vlcjni-pinned-compile` | [https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/compile-libvlc.sh](https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/compile-libvlc.sh) | 200 | `1bc42f0320ed9ca43fd467b8eaeae6f6a26334da95c4b41a39b3ae730032ed92` | 2026-11-27T01:18:26.389995+00:00 |
| <a id="e179"></a>E179 / `vlc-core-audiotrack` | [https://code.videolan.org/videolan/vlc/-/raw/84177b2273abc5c4300234e6e18b55a4d2dd5a03/modules/audio_output/audiotrack.c](https://code.videolan.org/videolan/vlc/-/raw/84177b2273abc5c4300234e6e18b55a4d2dd5a03/modules/audio_output/audiotrack.c) | 200 | `84bb989637bf619f47c69bcbe9aebfafacd2cf9cd2c00523bcd3810986267f6d` | 2026-11-27T01:18:26.867366+00:00 |
| <a id="e180"></a>E180 / `vlc-core-mediacodec` | [https://code.videolan.org/videolan/vlc/-/raw/84177b2273abc5c4300234e6e18b55a4d2dd5a03/modules/codec/omxil/mediacodec.c](https://code.videolan.org/videolan/vlc/-/raw/84177b2273abc5c4300234e6e18b55a4d2dd5a03/modules/codec/omxil/mediacodec.c) | 200 | `346f5e6cf68f177d6d11671d0ef427713c0ae64edc52a9cb6a4046848b05e845` | 2026-11-27T01:18:27.608720+00:00 |
| <a id="e181"></a>E181 / `vlcjni-pinned-license` | [https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/libvlc/COPYING.LIB](https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/libvlc/COPYING.LIB) | 200 | `dc626520dcd53a22f727af3ee42c770e56c97a64fe3adb063799d8ab032fe551` | 2026-11-27T01:18:27.456404+00:00 |
| <a id="e182"></a>E182 / `vlcjni-pinned-build-config` | [https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/configure.sh](https://code.videolan.org/videolan/libvlcjni/-/raw/0c32e70aff29b01a67f5c734f9f7fd72070bbe7b/buildsystem/configure.sh) | 404 | `49ee175d7ade4499567e449712c3a4550ce2c14e65d5b5d1e0fea5577eabdde4` | 2026-11-27T01:18:25.976714+00:00 |
| <a id="e183"></a>E183 / `media3-latest` | [https://github.com/androidx/media/releases/latest](https://github.com/androidx/media/releases/latest) → [https://github.com/androidx/media/releases/tag/1.12.0-rc01](https://github.com/androidx/media/releases/tag/1.12.0-rc01) | 200 | `619a9e5350ed303493da07dc461595272d7ff1630c9d6b4607f32491e1ae055f` | 2026-11-27T01:19:46.304645+00:00 |
| <a id="e184"></a>E184 / `vlc-eap-pom` | [https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/4.0.0-eap29/libvlc-all-4.0.0-eap29.pom](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/4.0.0-eap29/libvlc-all-4.0.0-eap29.pom) | 200 | `8fd693c01182de34911ece2626fd3420364b9d5ea2b4fdaa7551219c45a2047f` | 2026-11-27T01:19:46.256661+00:00 |
| <a id="e185"></a>E185 / `media3-latest-readme` | [https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/README.md](https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/README.md) | 200 | `514900f4b5bbd881d1f349cce84ab121cdf3a3cf09ff4ac8203d4a85bf99d4eb` | 2026-11-27T01:21:01.012251+00:00 |
| <a id="e186"></a>E186 / `media3-latest-build` | [https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh](https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/src/main/jni/build_ffmpeg.sh) | 200 | `337c88b9240b67e290c361a59c39cb2812c5bfeb5c04833b5f63b227d07c9dc2` | 2026-11-27T01:20:19.472430+00:00 |
| <a id="e187"></a>E187 / `media3-latest-jni` | [https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc](https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc) | 200 | `68e6919f91cf810a86ee44ca8d045e60df2e45b31a75ed2985b8100043e4ad4b` | 2026-11-27T01:20:22.079685+00:00 |
| <a id="e188"></a>E188 / `media3-latest-video` | [https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/ExperimentalFfmpegVideoRenderer.java](https://raw.githubusercontent.com/androidx/media/1.12.0-rc01/libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/ExperimentalFfmpegVideoRenderer.java) | 200 | `543a21e2b12f044b2e9a2379bf3096d0b66d491c7970927b1dc6e717ac93ad82` | 2026-11-27T01:21:01.974623+00:00 |
| <a id="e189"></a>E189 / `T15B-wrapper-commit` | [https://api.github.com/repos/sureshfizzy/libmpv-android/commits/920dd825f245d3b86fb964c7115948bf5b502b4b](https://api.github.com/repos/sureshfizzy/libmpv-android/commits/920dd825f245d3b86fb964c7115948bf5b502b4b) | 200 | `d08480c159b4549bdb0a4d1bf97225b85a3321eb9c1fc710180c96a2792dc194` | 2026-11-27T00:10:43.181375+00:00 |
| <a id="e190"></a>E190 / `T15B-wrapper-v1.0.4-ref` | [https://api.github.com/repos/sureshfizzy/libmpv-android/git/ref/tags/v1.0.4](https://api.github.com/repos/sureshfizzy/libmpv-android/git/ref/tags/v1.0.4) | 404 | `e2e3c64edab172132f77ce89a0e8c190db1cd30936a096344f45893bd5b75f8a`；HTTP Error 404: Not Found | 2026-11-27T00:10:42.906439+00:00 |
| <a id="e191"></a>E191 / `T15B-wrapper-1.0.4-ref` | [https://api.github.com/repos/sureshfizzy/libmpv-android/git/ref/tags/1.0.4](https://api.github.com/repos/sureshfizzy/libmpv-android/git/ref/tags/1.0.4) | 404 | `e2e3c64edab172132f77ce89a0e8c190db1cd30936a096344f45893bd5b75f8a`；HTTP Error 404: Not Found | 2026-11-27T00:10:43.564032+00:00 |
| <a id="e192"></a>E192 / `T15B-wrapper-release-v1.0.4` | [https://api.github.com/repos/sureshfizzy/libmpv-android/releases/tags/v1.0.4](https://api.github.com/repos/sureshfizzy/libmpv-android/releases/tags/v1.0.4) | 404 | `010563d2cfb8f1e87f700936ce59ee3a33364da46e3db41b0049227918ece74d`；HTTP Error 404: Not Found | 2026-11-27T00:10:43.609042+00:00 |
| <a id="e193"></a>E193 / `T15B-maven-pom` | [https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/1.0.4/libmpv-1.0.4.pom](https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/1.0.4/libmpv-1.0.4.pom) | 200 | `80462a87fc1182902c6e70dba6ca3486d58d5fb3b357db92d687e85b14e82a7a` | 2026-11-27T00:10:44.015837+00:00 |
| <a id="e194"></a>E194 / `T15B-maven-module` | [https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/1.0.4/libmpv-1.0.4.module](https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/1.0.4/libmpv-1.0.4.module) | 200 | `ec4afce87d18475bedc4539227a5505af398f156e10760cb343706112861c663` | 2026-11-27T00:10:45.901774+00:00 |
| <a id="e195"></a>E195 / `T15B-maven-sources` | [https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/1.0.4/libmpv-1.0.4-sources.jar](https://repo.maven.apache.org/maven2/org/jellycine/mpv/libmpv/1.0.4/libmpv-1.0.4-sources.jar) | 200 | `c6deada2fac53b8ea6523dbda77597b128006674616f140f04df23264c6d1aa3` | 2026-11-27T00:10:44.227882+00:00 |
| <a id="e196"></a>E196 / `T15B-wrapper-ffmpeg` | [https://raw.githubusercontent.com/sureshfizzy/libmpv-android/920dd825f245d3b86fb964c7115948bf5b502b4b/buildscripts/scripts/ffmpeg.sh](https://raw.githubusercontent.com/sureshfizzy/libmpv-android/920dd825f245d3b86fb964c7115948bf5b502b4b/buildscripts/scripts/ffmpeg.sh) | 200 | `277d6da3e8b0714e0e574b8beb3906eb31af6b12e5e76193b2190ba6a85d9107` | 2026-11-27T00:10:44.427344+00:00 |
| <a id="e197"></a>E197 / `T15B-wrapper-actions-runs` | [https://api.github.com/repos/sureshfizzy/libmpv-android/actions/runs?per_page=100](https://api.github.com/repos/sureshfizzy/libmpv-android/actions/runs?per_page=100) | 200 | `d8362a5c5ee0f038e62f0295406e77a8f762a23e5adf8b7918ac0111c7564292` | 2026-11-27T00:11:38.983764+00:00 |
| <a id="e198"></a>E198 / `T15B-wrapper-libplacebo` | [https://raw.githubusercontent.com/sureshfizzy/libmpv-android/920dd825f245d3b86fb964c7115948bf5b502b4b/buildscripts/scripts/libplacebo.sh](https://raw.githubusercontent.com/sureshfizzy/libmpv-android/920dd825f245d3b86fb964c7115948bf5b502b4b/buildscripts/scripts/libplacebo.sh) | 200 | `7810b77b757dcfb10a0829d3beeee51f808bb6ebd7d05b3f0595cf979a2daaa2` | 2026-11-27T00:14:37.804043+00:00 |
| <a id="e199"></a>E199 / `T15B-wrapper-run-jobs` | [https://api.github.com/repos/sureshfizzy/libmpv-android/actions/runs/33256129384/jobs](https://api.github.com/repos/sureshfizzy/libmpv-android/actions/runs/33256129384/jobs) | 200 | `6f8be1a12c6c835baea3120a1f2cb2dc2047f3d2606e418487317bac6d227be4` | 2026-11-27T00:14:39.159364+00:00 |
| <a id="e200"></a>E200 / `T15B-wrapper-run-log` | [https://api.github.com/repos/sureshfizzy/libmpv-android/actions/runs/33256129384/logs](https://api.github.com/repos/sureshfizzy/libmpv-android/actions/runs/33256129384/logs) | 403 | `96b7561a85d7bfec4c176a9080c43c901cf2c1ba2c5d7de6cb07fceb2815cd91`；HTTP Error 403: Forbidden | 2026-11-27T00:15:56.957243+00:00 |


## T17B: dev.jdtech.mpv

评估日期：2026-11-27（Asia/Shanghai）。本节是 T17 的增量二进制验证，原 T17 文字完整保留。本单只下载/解包/静态解析并追加文档，未替换依赖、修改 src/Gradle/版本、执行 app 构建、启动子代理、commit/push 或发布。方法采用 `reverse-engineer-anything` 的观察/推断/未知分层；会话无 REA 工具和命令，使用 Python 标准库 ELF/JVM 解析与本机 JDK 17 javap，所有证据均为普通工具输出，不冒称 REA Evidence。

**结论：ADAPT，不能只换坐标。** 候选确为 **class + Companion + nullable instance create**，不是官方 mpv-android 的 singleton/object 模型；这是本次正向确认。包名、END_FILE 通道、Surface/dataspace 扩展和 minCompileSdk 均有硬差异。实际四 ABI 各 17 个 JNI 导出，与当前符号逐字匹配 **0/17**；只在纸面映射包名之后，共同方法 **16/17**，缺 `nativeSetSurfaceDataSpace`，多 `nativeRequestLogMessages`。这些是接口/产物比较，不是“两个产物来自同一源码提交”的证明；当前 jellycine 对应源码仍不可得。 [B02](#t17b-b02) [B03](#t17b-b03) [B04](#t17b-b04) [B07](#t17b-b07)

### T17B.1 下载、身份与 HTTP 记录

- 确切坐标：`dev.jdtech.mpv:libmpv:1.1.0`。下载地址：`https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.aar`。GET 200，**51,550,729 bytes**（49.16 MiB），无凭证，低于 200,000,000 bytes；未发生 AAR 体积/凭证 BLOCKED。下载原字节保留为 `.temp/T17B-evidence/candidate-aar.body`，该文件确为 ZIP/AAR，扩展名来自证据采集器。 [B01](#t17b-b01)
- 实测 AAR SHA-256：`20fd972e70d8e73bf8900d911f3ae0eeae354606baeb0fe58caa1a6380e196aa`。与 Central `.module` 的两个 variant 的 size/SHA-256、GitHub release asset 的 digest 三方一致；Central `.aar.sha1` 也独立吻合。`.aar.sha256` 路径实际 404，未将其当作校验来源。 [B01](#t17b-b01) [B05](#t17b-b05)
- 当前基准 AAR：`.temp/ref/libmpv-1.0.4.aar`，SHA-256 `22c7e16003f59a03fd430063eb78036eb8cfb1844f9eb900387ee72c5fe7ce76`；本次重新解包和 javap，哈希与 T17 一致。 [B02](#t17b-b02)

下表覆盖本单每次实际 HTTP 尝试；HEAD 的 0 bytes 指未读取响应体。HTTP 状态与读取错误分列：`central-module` 已收到 **200** 响应头，但读体超时；重试获得完整 2250-byte 正文。GitHub 若干首次请求返回 403 限流，带具体查询参数的后续 tag-run/jobs/release 请求获得 200；没有覆盖或抹去原失败。JitPack API 的 HTTP 200 正文是 `status=Error`，不是构建成功。 [B01](#t17b-b01)

| 证据 ID | 方法 | HTTP | 完整响应体 bytes | URL | 错误/阻点 |
|---|---|---:|---:|---|---|
| `central-exact` | GET | 200 | 1976 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.pom` | — |
| `central-variant-flat` | GET | 404 | 554 | `https://repo.maven.apache.org/maven2/dev/jdtech/libmpv/1.1.0/libmpv-1.1.0.pom` | — |
| `central-variant-github` | GET | 404 | 554 | `https://repo.maven.apache.org/maven2/io/github/jarnedemeulemeester/libmpv/1.1.0/libmpv-1.1.0.pom` | — |
| `central-variant-jitpack-group` | GET | 404 | 554 | `https://repo.maven.apache.org/maven2/com/github/jarnedemeulemeester/libmpv/1.1.0/libmpv-1.1.0.pom` | — |
| `central-aar-head` | HEAD | 200 | 0 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.aar` | — |
| `central-directory` | GET | 200 | 3452 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/` | — |
| `central-metadata` | GET | 200 | 730 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/maven-metadata.xml` | — |
| `central-sources` | GET | 200 | 261 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0-sources.jar` | — |
| `jitpack-exact` | GET | 401 | — | `https://jitpack.io/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.pom` | credentials required; no credentials supplied |
| `jitpack-vtag` | GET | 404 | 0 | `https://jitpack.io/com/github/jarnedemeulemeester/libmpv-android/v1.1.0/libmpv-android-v1.1.0.pom` | — |
| `jitpack-baretag` | GET | 404 | 0 | `https://jitpack.io/com/github/jarnedemeulemeester/libmpv-android/1.1.0/libmpv-android-1.1.0.pom` | — |
| `github-repo` | GET | 403 | 279 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android` | — |
| `github-findroid` | GET | 403 | 279 | `https://api.github.com/repos/jarnedemeulemeester/findroid` | — |
| `github-tag` | GET | 403 | 279 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/git/ref/tags/v1.1.0` | — |
| `github-release` | GET | 403 | 279 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/releases/tags/v1.1.0` | — |
| `candidate-aar` | GET | 200 | 51550729 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.aar` | — |
| `candidate-aar-published-sha256` | GET | 404 | 554 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.aar.sha256` | — |
| `candidate-tag-source-zip` | GET | 200 | 84197 | `https://codeload.github.com/jarnedemeulemeester/libmpv-android/zip/refs/tags/v1.1.0` | — |
| `github-tag-page` | GET | 200 | 225758 | `https://github.com/jarnedemeulemeester/libmpv-android/tree/v1.1.0` | — |
| `github-release-page` | GET | 200 | 153045 | `https://github.com/jarnedemeulemeester/libmpv-android/releases/tag/v1.1.0` | — |
| `github-runs` | GET | 403 | 279 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs?per_page=10` | — |
| `github-success-jobs` | GET | 403 | 279 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs/44903453432/jobs?per_page=100` | — |
| `findroid-dependency-source` | GET | 200 | 7729 | `https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/gradle/libs.versions.toml` | — |
| `findroid-readme` | GET | 200 | 4390 | `https://raw.githubusercontent.com/jarnedemeulemeester/findroid/v1.2.0/README.md` | — |
| `jitpack-build-status` | GET | 200 | 344 | `https://jitpack.io/api/builds/com.github.jarnedemeulemeester/libmpv-android/v1.1.0` | — |
| `central-module` | GET | 200 | — | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.module` | TimeoutError: The read operation timed out |
| `central-module-retry` | GET | 200 | 2250 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.module` | — |
| `central-aar-sha1` | GET | 200 | 40 | `https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/libmpv-1.1.0.aar.sha1` | — |
| `github-success-run-page` | GET | 200 | 154143 | `https://github.com/jarnedemeulemeester/libmpv-android/actions/runs/44903453432` | — |
| `github-tag-commit-runs` | GET | 200 | 27765 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs?head_sha=85a2445098b7cba99576c2963b1417b17b4debdd&per_page=20` | — |
| `github-release-expanded-assets` | GET | 200 | 8574 | `https://github.com/jarnedemeulemeester/libmpv-android/releases/expanded_assets/v1.1.0` | — |
| `github-tag-publish-jobs` | GET | 200 | 3314 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs/43738239634/jobs?per_page=100` | — |
| `github-tag-build-jobs` | GET | 200 | 3190 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/actions/runs/43738216849/jobs?per_page=100` | — |
| `github-release-query` | GET | 200 | 5705 | `https://api.github.com/repos/jarnedemeulemeester/libmpv-android/releases/tags/v1.1.0?per_page=1` | — |

### T17B.2 AAR 实际 ABI / so 清单

AAR 实际含 **arm64-v8a、armeabi-v7a、x86、x86_64** 四 ABI，每 ABI 10 个 `.so`，共 40 个。下表为解压后原始字节数，不是 ZIP 压缩大小；全部成员的路径/大小/SHA-256、每个 ELF 的 SONAME/DT_NEEDED/导入导出均保留在 `candidate-analysis.json`。 [B02](#t17b-b02)

| so | arm64-v8a | armeabi-v7a | x86 | x86_64 |
|---|---:|---:|---:|---:|
| `libavcodec.so` | 12,103,320 | 11,557,212 | 14,550,188 | 16,207,112 |
| `libavdevice.so` | 9,232 | 7,100 | 8,396 | 9,248 |
| `libavfilter.so` | 138,296 | 119,076 | 152,436 | 148,984 |
| `libavformat.so` | 3,027,512 | 2,766,896 | 3,339,268 | 3,090,824 |
| `libavutil.so` | 734,528 | 649,836 | 774,632 | 884,504 |
| `libc++_shared.so` | 1,423,696 | 994,772 | 1,321,224 | 1,390,752 |
| `libmpv.so` | 8,590,312 | 7,767,772 | 8,484,272 | 8,775,792 |
| `libplayer.so` | 19,888 | 13,968 | 16,152 | 18,928 |
| `libswresample.so` | 96,760 | 89,908 | 117,052 | 137,960 |
| `libswscale.so` | 1,232,744 | 831,580 | 1,427,688 | 1,676,536 |

| ABI | libplayer.so SHA-256 | JNI 导出数 | 逐字匹配 / 映射包名后匹配 |
|---|---|---:|---|
| arm64-v8a | `2b8b2704b47c44d8cced6c7c5ebdac8888aa0a49668429610f54b785fca3885f` | 17 | 0 / 16 |
| armeabi-v7a | `b00360cc3eb89b3de6d140b216d2954f47d7cd9a6c3e487867922df16474c70a` | 17 | 0 / 16 |
| x86 | `2b744aa41d492b6660896a1c82771d8da5746c4bfd4bdd06f93dfe55164d91a5` | 17 | 0 / 16 |
| x86_64 | `1273c5e06906f647497559f84fb814e62479dc8647b5b8c4518cabaef69212c2` | 17 | 0 / 16 |

### T17B.3 完整 MPVLib 声明与逐项契约

以下为实际 AAR `classes.jar` 的 **全部 11 个 class 的完整 javap 声明及 descriptor**，包括 MPVLib、Companion、EventObserver/LogObserver、DefaultImpls、MpvFormat/MpvEvent/MpvLogLevel、MpvEndFileReason/MpvError 和编译器合成成员；不是从 README 抄出的伪接口。原始命令：`C:/BuildTools/jdk-17.0.13+11/bin/javap.exe -p -s -constants -classpath .temp/T17B-evidence/candidate-unpacked/classes.jar <该 jar 的全部 class>`。另存 `-p -s -c -v` 全量输出校验字节码与注解。 [B03](#t17b-b03)

```text
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$Companion {
  private dev.jdtech.mpv.MPVLib$Companion();
    descriptor: ()V

  public final dev.jdtech.mpv.MPVLib create(android.content.Context);
    descriptor: (Landroid/content/Context;)Ldev/jdtech/mpv/MPVLib;

  public dev.jdtech.mpv.MPVLib$Companion(kotlin.jvm.internal.DefaultConstructorMarker);
    descriptor: (Lkotlin/jvm/internal/DefaultConstructorMarker;)V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$EventObserver$DefaultImpls {
  public static void event(dev.jdtech.mpv.MPVLib$EventObserver, int);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;I)V

  public static void eventEndFile(dev.jdtech.mpv.MPVLib$EventObserver, int, int);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;II)V

  public static void eventProperty(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;)V

  public static void eventProperty(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, long);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;J)V

  public static void eventProperty(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, double);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;D)V

  public static void eventProperty(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, boolean);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;Z)V

  public static void eventProperty(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, java.lang.String);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;Ljava/lang/String;)V
}
Compiled from "MPVLib.kt"
public interface dev.jdtech.mpv.MPVLib$EventObserver {
  public default void event(int);
    descriptor: (I)V

  public default void eventEndFile(int, int);
    descriptor: (II)V

  public default void eventProperty(java.lang.String);
    descriptor: (Ljava/lang/String;)V

  public default void eventProperty(java.lang.String, long);
    descriptor: (Ljava/lang/String;J)V

  public default void eventProperty(java.lang.String, double);
    descriptor: (Ljava/lang/String;D)V

  public default void eventProperty(java.lang.String, boolean);
    descriptor: (Ljava/lang/String;Z)V

  public default void eventProperty(java.lang.String, java.lang.String);
    descriptor: (Ljava/lang/String;Ljava/lang/String;)V

  public static void access$event$jd(dev.jdtech.mpv.MPVLib$EventObserver, int);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;I)V

  public static void access$eventEndFile$jd(dev.jdtech.mpv.MPVLib$EventObserver, int, int);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;II)V

  public static void access$eventProperty$jd(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;)V

  public static void access$eventProperty$jd(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, long);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;J)V

  public static void access$eventProperty$jd(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, double);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;D)V

  public static void access$eventProperty$jd(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, boolean);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;Z)V

  public static void access$eventProperty$jd(dev.jdtech.mpv.MPVLib$EventObserver, java.lang.String, java.lang.String);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;Ljava/lang/String;Ljava/lang/String;)V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$LogObserver$DefaultImpls {
  public static void logMessage(dev.jdtech.mpv.MPVLib$LogObserver, java.lang.String, int, java.lang.String);
    descriptor: (Ldev/jdtech/mpv/MPVLib$LogObserver;Ljava/lang/String;ILjava/lang/String;)V
}
Compiled from "MPVLib.kt"
public interface dev.jdtech.mpv.MPVLib$LogObserver {
  public default void logMessage(java.lang.String, int, java.lang.String);
    descriptor: (Ljava/lang/String;ILjava/lang/String;)V

  public static void access$logMessage$jd(dev.jdtech.mpv.MPVLib$LogObserver, java.lang.String, int, java.lang.String);
    descriptor: (Ldev/jdtech/mpv/MPVLib$LogObserver;Ljava/lang/String;ILjava/lang/String;)V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$MpvEndFileReason {
  public static final dev.jdtech.mpv.MPVLib$MpvEndFileReason INSTANCE;
    descriptor: Ldev/jdtech/mpv/MPVLib$MpvEndFileReason;
  public static final int MPV_END_FILE_REASON_EOF = 0;
    descriptor: I
  public static final int MPV_END_FILE_REASON_STOP = 2;
    descriptor: I
  public static final int MPV_END_FILE_REASON_QUIT = 3;
    descriptor: I
  public static final int MPV_END_FILE_REASON_ERROR = 4;
    descriptor: I
  public static final int MPV_END_FILE_REASON_REDIRECT = 5;
    descriptor: I
  private dev.jdtech.mpv.MPVLib$MpvEndFileReason();
    descriptor: ()V

  static {};
    descriptor: ()V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$MpvError {
  public static final dev.jdtech.mpv.MPVLib$MpvError INSTANCE;
    descriptor: Ldev/jdtech/mpv/MPVLib$MpvError;
  public static final int MPV_ERROR_SUCCESS = 0;
    descriptor: I
  public static final int MPV_ERROR_EVENT_QUEUE_FULL = -1;
    descriptor: I
  public static final int MPV_ERROR_NOMEM = -2;
    descriptor: I
  public static final int MPV_ERROR_UNINITIALIZED = -3;
    descriptor: I
  public static final int MPV_ERROR_INVALID_PARAMETER = -4;
    descriptor: I
  public static final int MPV_ERROR_OPTION_NOT_FOUND = -5;
    descriptor: I
  public static final int MPV_ERROR_OPTION_FORMAT = -6;
    descriptor: I
  public static final int MPV_ERROR_OPTION_ERROR = -7;
    descriptor: I
  public static final int MPV_ERROR_PROPERTY_NOT_FOUND = -8;
    descriptor: I
  public static final int MPV_ERROR_PROPERTY_FORMAT = -9;
    descriptor: I
  public static final int MPV_ERROR_PROPERTY_UNAVAILABLE = -10;
    descriptor: I
  public static final int MPV_ERROR_PROPERTY_ERROR = -11;
    descriptor: I
  public static final int MPV_ERROR_COMMAND = -12;
    descriptor: I
  public static final int MPV_ERROR_LOADING_FAILED = -13;
    descriptor: I
  public static final int MPV_ERROR_AO_INIT_FAILED = -14;
    descriptor: I
  public static final int MPV_ERROR_VO_INIT_FAILED = -15;
    descriptor: I
  public static final int MPV_ERROR_NOTHING_TO_PLAY = -16;
    descriptor: I
  public static final int MPV_ERROR_UNKNOWN_FORMAT = -17;
    descriptor: I
  public static final int MPV_ERROR_UNSUPPORTED = -18;
    descriptor: I
  public static final int MPV_ERROR_NOT_IMPLEMENTED = -19;
    descriptor: I
  public static final int MPV_ERROR_GENERIC = -20;
    descriptor: I
  private dev.jdtech.mpv.MPVLib$MpvError();
    descriptor: ()V

  static {};
    descriptor: ()V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$MpvEvent {
  public static final dev.jdtech.mpv.MPVLib$MpvEvent INSTANCE;
    descriptor: Ldev/jdtech/mpv/MPVLib$MpvEvent;
  public static final int MPV_EVENT_NONE = 0;
    descriptor: I
  public static final int MPV_EVENT_SHUTDOWN = 1;
    descriptor: I
  public static final int MPV_EVENT_LOG_MESSAGE = 2;
    descriptor: I
  public static final int MPV_EVENT_GET_PROPERTY_REPLY = 3;
    descriptor: I
  public static final int MPV_EVENT_SET_PROPERTY_REPLY = 4;
    descriptor: I
  public static final int MPV_EVENT_COMMAND_REPLY = 5;
    descriptor: I
  public static final int MPV_EVENT_START_FILE = 6;
    descriptor: I
  public static final int MPV_EVENT_END_FILE = 7;
    descriptor: I
  public static final int MPV_EVENT_FILE_LOADED = 8;
    descriptor: I
  public static final int MPV_EVENT_IDLE = 11;
    descriptor: I
  public static final int MPV_EVENT_TICK = 14;
    descriptor: I
  public static final int MPV_EVENT_CLIENT_MESSAGE = 16;
    descriptor: I
  public static final int MPV_EVENT_VIDEO_RECONFIG = 17;
    descriptor: I
  public static final int MPV_EVENT_AUDIO_RECONFIG = 18;
    descriptor: I
  public static final int MPV_EVENT_SEEK = 20;
    descriptor: I
  public static final int MPV_EVENT_PLAYBACK_RESTART = 21;
    descriptor: I
  public static final int MPV_EVENT_PROPERTY_CHANGE = 22;
    descriptor: I
  public static final int MPV_EVENT_QUEUE_OVERFLOW = 24;
    descriptor: I
  public static final int MPV_EVENT_HOOK = 25;
    descriptor: I
  private dev.jdtech.mpv.MPVLib$MpvEvent();
    descriptor: ()V

  public static void getMPV_EVENT_IDLE$annotations();
    descriptor: ()V

  public static void getMPV_EVENT_TICK$annotations();
    descriptor: ()V

  static {};
    descriptor: ()V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$MpvFormat {
  public static final dev.jdtech.mpv.MPVLib$MpvFormat INSTANCE;
    descriptor: Ldev/jdtech/mpv/MPVLib$MpvFormat;
  public static final int MPV_FORMAT_NONE = 0;
    descriptor: I
  public static final int MPV_FORMAT_STRING = 1;
    descriptor: I
  public static final int MPV_FORMAT_OSD_STRING = 2;
    descriptor: I
  public static final int MPV_FORMAT_FLAG = 3;
    descriptor: I
  public static final int MPV_FORMAT_INT64 = 4;
    descriptor: I
  public static final int MPV_FORMAT_DOUBLE = 5;
    descriptor: I
  public static final int MPV_FORMAT_NODE = 6;
    descriptor: I
  public static final int MPV_FORMAT_NODE_ARRAY = 7;
    descriptor: I
  public static final int MPV_FORMAT_NODE_MAP = 8;
    descriptor: I
  public static final int MPV_FORMAT_BYTE_ARRAY = 9;
    descriptor: I
  private dev.jdtech.mpv.MPVLib$MpvFormat();
    descriptor: ()V

  static {};
    descriptor: ()V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib$MpvLogLevel {
  public static final dev.jdtech.mpv.MPVLib$MpvLogLevel INSTANCE;
    descriptor: Ldev/jdtech/mpv/MPVLib$MpvLogLevel;
  public static final int MPV_LOG_LEVEL_NONE = 0;
    descriptor: I
  public static final int MPV_LOG_LEVEL_FATAL = 10;
    descriptor: I
  public static final int MPV_LOG_LEVEL_ERROR = 20;
    descriptor: I
  public static final int MPV_LOG_LEVEL_WARN = 30;
    descriptor: I
  public static final int MPV_LOG_LEVEL_INFO = 40;
    descriptor: I
  public static final int MPV_LOG_LEVEL_V = 50;
    descriptor: I
  public static final int MPV_LOG_LEVEL_DEBUG = 60;
    descriptor: I
  public static final int MPV_LOG_LEVEL_TRACE = 70;
    descriptor: I
  private dev.jdtech.mpv.MPVLib$MpvLogLevel();
    descriptor: ()V

  static {};
    descriptor: ()V
}
Compiled from "MPVLib.kt"
public final class dev.jdtech.mpv.MPVLib {
  public static final dev.jdtech.mpv.MPVLib$Companion Companion;
    descriptor: Ldev/jdtech/mpv/MPVLib$Companion;
  private long nativeInstance;
    descriptor: J
  private final java.util.List<dev.jdtech.mpv.MPVLib$EventObserver> observers;
    descriptor: Ljava/util/List;
  private final java.util.List<dev.jdtech.mpv.MPVLib$LogObserver> logObservers;
    descriptor: Ljava/util/List;
  private dev.jdtech.mpv.MPVLib(long);
    descriptor: (J)V

  private final void checkCreated();
    descriptor: ()V

  private final native long nativeCreate(dev.jdtech.mpv.MPVLib, android.content.Context);
    descriptor: (Ldev/jdtech/mpv/MPVLib;Landroid/content/Context;)J

  public final void init();
    descriptor: ()V

  private final native void nativeInit(long);
    descriptor: (J)V

  public final void destroy();
    descriptor: ()V

  private final native void nativeDestroy(long);
    descriptor: (J)V

  public final void attachSurface(android.view.Surface);
    descriptor: (Landroid/view/Surface;)V

  private final native void nativeAttachSurface(long, android.view.Surface);
    descriptor: (JLandroid/view/Surface;)V

  public final void detachSurface();
    descriptor: ()V

  private final native void nativeDetachSurface(long);
    descriptor: (J)V

  public final void command(java.lang.String[]);
    descriptor: ([Ljava/lang/String;)V

  private final native void nativeCommand(long, java.lang.String[]);
    descriptor: (J[Ljava/lang/String;)V

  public final int requestLogMessages(java.lang.String);
    descriptor: (Ljava/lang/String;)I

  private final native int nativeRequestLogMessages(long, java.lang.String);
    descriptor: (JLjava/lang/String;)I

  public final int setOptionString(java.lang.String, java.lang.String);
    descriptor: (Ljava/lang/String;Ljava/lang/String;)I

  private final native int nativeSetOptionString(long, java.lang.String, java.lang.String);
    descriptor: (JLjava/lang/String;Ljava/lang/String;)I

  public final java.lang.Integer getPropertyInt(java.lang.String);
    descriptor: (Ljava/lang/String;)Ljava/lang/Integer;

  private final native java.lang.Integer nativeGetPropertyInt(long, java.lang.String);
    descriptor: (JLjava/lang/String;)Ljava/lang/Integer;

  public final void setPropertyInt(java.lang.String, int);
    descriptor: (Ljava/lang/String;I)V

  private final native void nativeSetPropertyInt(long, java.lang.String, int);
    descriptor: (JLjava/lang/String;I)V

  public final java.lang.Double getPropertyDouble(java.lang.String);
    descriptor: (Ljava/lang/String;)Ljava/lang/Double;

  private final native java.lang.Double nativeGetPropertyDouble(long, java.lang.String);
    descriptor: (JLjava/lang/String;)Ljava/lang/Double;

  public final void setPropertyDouble(java.lang.String, double);
    descriptor: (Ljava/lang/String;D)V

  private final native void nativeSetPropertyDouble(long, java.lang.String, double);
    descriptor: (JLjava/lang/String;D)V

  public final java.lang.Boolean getPropertyBoolean(java.lang.String);
    descriptor: (Ljava/lang/String;)Ljava/lang/Boolean;

  private final native java.lang.Boolean nativeGetPropertyBoolean(long, java.lang.String);
    descriptor: (JLjava/lang/String;)Ljava/lang/Boolean;

  public final void setPropertyBoolean(java.lang.String, boolean);
    descriptor: (Ljava/lang/String;Z)V

  private final native void nativeSetPropertyBoolean(long, java.lang.String, boolean);
    descriptor: (JLjava/lang/String;Z)V

  public final java.lang.String getPropertyString(java.lang.String);
    descriptor: (Ljava/lang/String;)Ljava/lang/String;

  private final native java.lang.String nativeGetPropertyString(long, java.lang.String);
    descriptor: (JLjava/lang/String;)Ljava/lang/String;

  public final void setPropertyString(java.lang.String, java.lang.String);
    descriptor: (Ljava/lang/String;Ljava/lang/String;)V

  private final native void nativeSetPropertyString(long, java.lang.String, java.lang.String);
    descriptor: (JLjava/lang/String;Ljava/lang/String;)V

  public final void observeProperty(java.lang.String, int);
    descriptor: (Ljava/lang/String;I)V

  private final native void nativeObserveProperty(long, java.lang.String, int);
    descriptor: (JLjava/lang/String;I)V

  public final void addObserver(dev.jdtech.mpv.MPVLib$EventObserver);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;)V

  public final void removeObserver(dev.jdtech.mpv.MPVLib$EventObserver);
    descriptor: (Ldev/jdtech/mpv/MPVLib$EventObserver;)V

  public final void event(int);
    descriptor: (I)V

  public final void eventEndFile(int, int);
    descriptor: (II)V

  public final void eventProperty(java.lang.String);
    descriptor: (Ljava/lang/String;)V

  public final void eventProperty(java.lang.String, long);
    descriptor: (Ljava/lang/String;J)V

  public final void eventProperty(java.lang.String, double);
    descriptor: (Ljava/lang/String;D)V

  public final void eventProperty(java.lang.String, boolean);
    descriptor: (Ljava/lang/String;Z)V

  public final void eventProperty(java.lang.String, java.lang.String);
    descriptor: (Ljava/lang/String;Ljava/lang/String;)V

  public final void addLogObserver(dev.jdtech.mpv.MPVLib$LogObserver);
    descriptor: (Ldev/jdtech/mpv/MPVLib$LogObserver;)V

  public final void removeLogObserver(dev.jdtech.mpv.MPVLib$LogObserver);
    descriptor: (Ldev/jdtech/mpv/MPVLib$LogObserver;)V

  public final void logMessage(java.lang.String, int, java.lang.String);
    descriptor: (Ljava/lang/String;ILjava/lang/String;)V

  public static final dev.jdtech.mpv.MPVLib create(android.content.Context);
    descriptor: (Landroid/content/Context;)Ldev/jdtech/mpv/MPVLib;

  public dev.jdtech.mpv.MPVLib(long, kotlin.jvm.internal.DefaultConstructorMarker);
    descriptor: (JLkotlin/jvm/internal/DefaultConstructorMarker;)V

  public static final long access$nativeCreate(dev.jdtech.mpv.MPVLib, dev.jdtech.mpv.MPVLib, android.content.Context);
    descriptor: (Ldev/jdtech/mpv/MPVLib;Ldev/jdtech/mpv/MPVLib;Landroid/content/Context;)J

  public static final void access$setNativeInstance$p(dev.jdtech.mpv.MPVLib, long);
    descriptor: (Ldev/jdtech/mpv/MPVLib;J)V

  static {};
    descriptor: ()V
}
```

`create` descriptor 返回类引用本身不能证明 Kotlin nullable；verbose 输出的 `org.jetbrains.annotations.Nullable` 和 Companion 字节码中的 `ptr == 0L → aconst_null; areturn` 才是硬证据。MPVLib 没有自身 `INSTANCE`，有 `Companion`、私有 `(J)V` 构造和每实例 `nativeInstance:J`；嵌套常量容器的 `INSTANCE` 不能误判为整个 MPVLib 是 object。两包的 destroy 字节码均先检查非零再销毁、置零，不应错误地将幂等 destroy 描述为当前包缺失的能力。 [B03](#t17b-b03)

| 必比契约 | 判定 | 证据及差异 |
|---|---|---|
| 1. class + Companion；create(Context): MPVLib?；按实例持有 | **一致（模型）** | 新包仍创建/返回实例，保留 `val engine = MPVLib.create(ctx) ?: error(...)` 写法；所属类型改为 dev.jdtech.mpv，属于包名差异。B02/B03 |
| 2. ERROR / EOF / STOP / UNKNOWN 结束语义 | **差异（更直接的 reason API）** | 新增 EventObserver.eventEndFile(II)V、MpvEndFileReason(EOF=0,STOP=2,QUIT=3,ERROR=4,REDIRECT=5) 和 MpvError；没有 native UNKNOWN 常量，要在应用映射。当前 AAR 仅 event(I)V；MpvEndKind 本来定义在 app 的 MpvEndFilePolicy.kt，以日志/位置/时长推断，不是当前 AAR 的 native reason enum。B03/B06/B07 |
| 3. JNI 前缀/17 入口 | **差异 + 缺失** | Java_dev_jdtech_mpv_MPVLib_native*，17 个；逐字 0 个相同，映射包名后 16 个相同，缺 dataspace，多 requestLogMessages；nativeCreate 显式对象 descriptor 也改包名。B02/B04 |
| 4. player → mpv/avcodec/c++ shared 依赖 | **一致（主要打包形态），部分依赖有差异** | 候选 libplayer 仍直接依赖 libmpv/libavcodec/libc++_shared；候选不直接 DT_NEEDED libandroid，且其 libmpv 无 libvulkan 依赖；递归系统依赖仍包含 libandroid。不能解释为“没有 Android Surface”。B04/B08 |
| 5. Kotlin native / observer / 常量容器 | **部分一致** | 共同 16 native descriptor 除 nativeCreate 的对象包名外相同；EventObserver 新增专属 end-file 默认方法，旧观察/日志方法仍在；三个既有常量容器的字段/值保持。dataspace 公共方法也缺失。B02/B03/B04 |
| 附加：Android 构建门槛 | **差异（硬阻点）** | 候选 AAR minCompileSdk=37，当前 AAR=36，app compileSdk=36；两包 minSdk 都是26，不能混淆 minSdk 与 minCompileSdk。B02/B07 |

### T17B.4 JNI 逐个映射

原包完整前缀 `Java_org_jellycine_mpv_MPVLib_`；候选完整前缀 `Java_dev_jdtech_mpv_MPVLib_`。**每一行完整导出名都不同**。下表“对应”只讨论去除包名前缀后的方法和 JVM descriptor；不意味着可保留旧 org.jellycine 类去加载新 so。动态符号短名不编码完整 C 参数类型，不能仅凭名字认证所有 JNI C 类型/运行语义。 [B04](#t17b-b04)

| 方法 / 导出后缀 | 当前 descriptor | 候选 descriptor | 纸面包名映射后 |
|---|---|---|---|
| `nativeAttachSurface` | `(JLandroid/view/Surface;)V` | `(JLandroid/view/Surface;)V` | 一致 |
| `nativeCommand` | `(J[Ljava/lang/String;)V` | `(J[Ljava/lang/String;)V` | 一致 |
| `nativeCreate` | `(Lorg/jellycine/mpv/MPVLib;Landroid/content/Context;)J` | `(Ldev/jdtech/mpv/MPVLib;Landroid/content/Context;)J` | 一致但对象类型改包名 |
| `nativeDestroy` | `(J)V` | `(J)V` | 一致 |
| `nativeDetachSurface` | `(J)V` | `(J)V` | 一致 |
| `nativeGetPropertyBoolean` | `(JLjava/lang/String;)Ljava/lang/Boolean;` | `(JLjava/lang/String;)Ljava/lang/Boolean;` | 一致 |
| `nativeGetPropertyDouble` | `(JLjava/lang/String;)Ljava/lang/Double;` | `(JLjava/lang/String;)Ljava/lang/Double;` | 一致 |
| `nativeGetPropertyInt` | `(JLjava/lang/String;)Ljava/lang/Integer;` | `(JLjava/lang/String;)Ljava/lang/Integer;` | 一致 |
| `nativeGetPropertyString` | `(JLjava/lang/String;)Ljava/lang/String;` | `(JLjava/lang/String;)Ljava/lang/String;` | 一致 |
| `nativeInit` | `(J)V` | `(J)V` | 一致 |
| `nativeObserveProperty` | `(JLjava/lang/String;I)V` | `(JLjava/lang/String;I)V` | 一致 |
| `nativeRequestLogMessages` | `—` | `(JLjava/lang/String;)I` | 候选新增 |
| `nativeSetOptionString` | `(JLjava/lang/String;Ljava/lang/String;)I` | `(JLjava/lang/String;Ljava/lang/String;)I` | 一致 |
| `nativeSetPropertyBoolean` | `(JLjava/lang/String;Z)V` | `(JLjava/lang/String;Z)V` | 一致 |
| `nativeSetPropertyDouble` | `(JLjava/lang/String;D)V` | `(JLjava/lang/String;D)V` | 一致 |
| `nativeSetPropertyInt` | `(JLjava/lang/String;I)V` | `(JLjava/lang/String;I)V` | 一致 |
| `nativeSetPropertyString` | `(JLjava/lang/String;Ljava/lang/String;)V` | `(JLjava/lang/String;Ljava/lang/String;)V` | 一致 |
| `nativeSetSurfaceDataSpace` | `(JI)V` | `—` | 候选缺失 |

`player-symbol-tables.json` 保留两个 AAR 四 ABI 的完整 SHT_DYNSYM 行（绑定、可见性、节索引、虚拟地址、大小）、ELF 架构与 DT_NEEDED；candidate-analysis 另保留全部导入/导出。两个包的 Java native 集合均各自与本包 JNI 导出双向匹配。候选还导出 `mpv_MPVLib_eventEndFile` 缓存变量，实际 ELF 中有 `dev/jdtech/mpv/MPVLib`、`eventEndFile`、`(II)V` 字符串。 [B04](#t17b-b04)

### T17B.5 DT_NEEDED 和现有打包可满足的边界

四 ABI 候选 libplayer 的直接 DT_NEEDED 完全相同：

```text
libmpv.so
libavcodec.so
liblog.so
libm.so
libc++_shared.so
libdl.so
libc.so
```

当前 libplayer 比这份列表多 `libandroid.so`。候选所有库的完整递归依赖如下（四 ABI 集合相同），每个依赖均定位到本 AAR 同 ABI 文件或 Android 系统库，**未发现缺失 SONAME**。这证明现有 AAR/JNI 打包形态可以覆盖依赖文件集合；不证明当前 compileSdk 能消费该 AAR。 [B08](#t17b-b08)

| 来源 so | DT_NEEDED |
|---|---|
| `libavcodec.so` | `libswresample.so`, `libavutil.so`, `libm.so`, `libz.so`, `libandroid.so`, `libmediandk.so`, `libdl.so`, `libc.so` |
| `libavdevice.so` | `libavformat.so`, `libavutil.so`, `libc.so` |
| `libavfilter.so` | `libavutil.so`, `libc.so` |
| `libavformat.so` | `libavcodec.so`, `libavutil.so`, `libm.so`, `libz.so`, `libc.so` |
| `libavutil.so` | `libm.so`, `libandroid.so`, `libdl.so`, `libc.so` |
| `libc++_shared.so` | `libc.so`, `libm.so`, `libdl.so` |
| `libmpv.so` | `libm.so`, `libz.so`, `libdl.so`, `libavcodec.so`, `libavfilter.so`, `libavformat.so`, `libavutil.so`, `libc++_shared.so`, `libswresample.so`, `libswscale.so`, `libandroid.so`, `libavdevice.so`, `libOpenSLES.so`, `libEGL.so`, `libc.so` |
| `libplayer.so` | `libmpv.so`, `libavcodec.so`, `liblog.so`, `libm.so`, `libc++_shared.so`, `libdl.so`, `libc.so` |
| `libswresample.so` | `libavutil.so`, `libm.so`, `libc.so` |
| `libswscale.so` | `libavutil.so`, `libm.so`, `libc.so` |

- 当前 `abiFilters` 已覆盖候选实际提供的 arm64-v8a/armeabi-v7a；minSdk=26 也匹配。现有 `useLegacyPackaging=true` 不要求改产物结构；仍需在未来集成中检查打包实际结果，本单未构建。 [B02](#t17b-b02) [B07](#t17b-b07)
- player 导入的 15 个 mpv_* 和 2 个 av_jni_* 均在候选对应 libmpv/libavcodec 的动态导出中实际存在。必须将候选 **整套** wrapper/player/mpv/FFmpeg 一起评估，不能只把当前 libplayer 或 libavcodec 留下混用。提供者逐符号记录在 dependency-closure.json。 [B08](#t17b-b08)
- `pickFirsts += "**/libc++_shared.so"` 已存在，但不是 C++ ABI 兼容证明。候选依赖的 7 个、可在其 bundled C++ runtime 中定位的动态符号名，也都见于当前 AAR runtime；本单没有证明 symbol version/对象布局/最终 pickFirst 选中的 runtime/所有第三方依赖兼容。候选 arm64 runtime 为 1,423,696 bytes，当前为 1,374,336 bytes，不能视为同一文件。 [B02](#t17b-b02) [B07](#t17b-b07) [B08](#t17b-b08)
- 系统库分类和 DT_NEEDED 闭包属于静态装载前提检查；没有执行设备 loader、16KB 页、硬解、HDR、TLS 或直通测试。Vulkan 缺依赖也不能推出所有 HDR 功能都缺失，但不能声称与当前 Vulkan 路径等价。 [B08](#t17b-b08) [B09](#t17b-b09)

### T17B.6 发布者、源码、tag、CI、许可证

**发布者来源已建立到公开上游发布链。** Central POM 的 developer 是 Jarne Demeulemeester（id `jarnedemeulemeester`），SCM/项目 URL 指向 `https://github.com/jarnedemeulemeester/libmpv-android`。下载到的 v1.1.0 源码 `libmpv/build.gradle.kts` 同时定义该坐标、相同 POM 字段和 publishToMavenCentral；Findroid v1.2.0 的官方依赖目录也使用 `dev.jdtech.mpv:libmpv`，但钉的是 **1.0.0**，不能说该 Findroid 版本已经使用 1.1.0。仓库/坐标/发布元数据互证支持“Findroid 作者上游发行”，不声称另做了个人身份或 GPG 信任认证。 [B01](#t17b-b01) [B05](#t17b-b05) [B06](#t17b-b06)

| 来源检查 | 实测 | 证据 |
|---|---|---|
| sources.jar 非空代码 | **NO**：文件261 bytes，仅 META-INF/ 与25-byte MANIFEST.MF；0个源码文件。tag Gradle 明写 SourcesJar.Empty()。 | B02/B05/B06 |
| 对应仓库 tag | **YES**：v1.1.0，commit `85a2445098b7cba99576c2963b1417b17b4debdd`；tag HTML currentOid 与下载 ZIP comment 一致；ZIP SHA-256 `4dba6e30a6dec19566839b03b1816c1c2d90b4b89c9e370d7631a1a9a0f9c524`。ZIP有实际 Kotlin/JNI/C++、depinfo、下载/构建/发布脚本，不只是空仓库。 | B01/B05/B06 |
| tag commit CI | **YES**：Build run43738216849/job132885423087、Publish run43738239634/job132885494416 均 success，head_sha 与 tag commit 相同。Publish job 的 Build、Publish、Create release 步骤逐项 success（2026-11-15）。这次不是拿后续 main 成功 run 代替 tag CI。 | B05 |
| Central 与官方 release 是否同一产物 | **YES（摘要证据）**：实测哈希与 Central module、GitHub v1.1.0 的 libmpv-release.aar digest 完全相同；release published_at=2026-11-15T17:20:13Z，asset uploader=github-actions[bot]。没有额外下载第二份 AAR，也未做可复现重建。 | B01/B05 |
| 完整第三方 native 对应源码闭包 | **未全量核验**：tag archive 提供版本/下载配方，包括 FFmpeg n9.0.2、mpv v0.42.0、dav1d1.5.4、mbedtls3.6.7；本单未下载全部第三方源树和子模块、未重建，不能宣布 GPL 对应源码义务已全部完成。 | B06 |

**许可：AAR/native 是 GPL-3.0-or-later；封装仓库代码是 MIT。** POM、tag README 的 Licensing 段与实际 FFmpeg 配置相互一致：binary 内有 `--enable-gpl --enable-version3` 和 `libavcodec license: GPL version 3 or later`；不能因根 LICENSE 为 MIT 就将整个 AAR 标成 MIT。当前 jellycine binary 同样包含 GPL/version3 字符串和 GPLv3-or-later 库许可，不宜只比较其 POM 的 wrapper 声明。本单是许可证据核对，不是完整发行合规审计。 [B01](#t17b-b01) [B06](#t17b-b06) [B09](#t17b-b09)

### T17B.7 二进制 FFmpeg configure 比较

使用 Python 从 `.so` 原字节提取连续可打印字符串，筛出 `--enable-`/`--disable-`（等价于 strings/grep -a 的目标，未执行库）。不是把源码脚本当成实际构建结果。全部 ABI、全部 FFmpeg so 的原始配置留在 candidate-analysis/current-analysis；下面展示 arm64 原串。 [B09](#t17b-b09)

候选：

```text
--target-os=android --enable-cross-compile --cross-prefix=aarch64-linux-android- --cc=aarch64-linux-android26-clang --arch=aarch64 --cpu=armv8-a --pkg-config=pkg-config --nm=llvm-nm --extra-cflags='-I/home/runner/work/libmpv-android/libmpv-android/buildscripts/prefix/arm64-v8a/include ' --extra-ldflags=-L/home/runner/work/libmpv-android/libmpv-android/buildscripts/prefix/arm64-v8a/lib --enable-jni --enable-mediacodec --enable-mbedtls --enable-libdav1d --enable-libxml2 --disable-vulkan --disable-static --enable-shared --enable-gpl --enable-version3 --disable-stripping --disable-doc --disable-programs --disable-muxers --disable-encoders --disable-devices --disable-filters --disable-v4l2-m2m
```

当前 jellycine：

```text
--target-os=android --enable-cross-compile --cross-prefix=aarch64-linux-android- --cc=aarch64-linux-android26-clang --arch=aarch64 --cpu=armv8-a --pkg-config=pkg-config --nm=llvm-nm --extra-cflags='-I/home/suresh/MyFiles/libmpv/buildscripts/prefix/arm64-v8a/include ' --extra-ldflags=-L/home/suresh/MyFiles/libmpv/buildscripts/prefix/arm64-v8a/lib --enable-jni --enable-mediacodec --enable-mbedtls --enable-libdav1d --enable-libxml2 --disable-static --enable-shared --enable-gpl --enable-version3 --disable-stripping --disable-doc --disable-programs --disable-muxers --disable-encoders --disable-devices --disable-filters --disable-v4l2-m2m
```

| 项目 | 当前 jellycine 1.0.4 | dev.jdtech 1.1.0 | 判定 |
|---|---|---|---|
| FFmpeg 内嵌版本字符串 | n9.0.1 | n9.0.2 | 差异 |
| mediacodec / jni | --enable-mediacodec / --enable-jni | 相同 | 一致 |
| dav1d | --enable-libdav1d | 相同 | 一致；不代表库版本或输出逐位一致 |
| mbedtls | --enable-mbedtls | 相同 | 一致；不代表握手/证书行为经过测试 |
| filters | --disable-filters | 相同 | 一致 |
| muxers | --disable-muxers | 相同 | 一致；未证明 spdif muxer/音频直通可用 |
| shared / static | --enable-shared / --disable-static | 相同 | 一致 |
| GPL / version3 | 都启用 | 都启用 | 一致 |
| Vulkan | 未显式 --disable-vulkan，libmpv DT_NEEDED 有 libvulkan | 显式 --disable-vulkan，libmpv 无 libvulkan；tag libplacebo -Dvulkan=disabled | 差异；未声称当前 FFmpeg 一定启用 Vulkan |
| 编译路径 / 产物 | /home/suresh/MyFiles/libmpv/... | /home/runner/work/libmpv-android/libmpv-android/... | 差异；不是同一构建串 |

四 ABI 的 enable/disable 参数集合差分均为：候选额外 **`--disable-vulkan`**，当前独有为空；其余目标开关一致。路径、FFmpeg 版本和实际 so 哈希不同，所以 `ffmpeg_flags_match=PARTIAL`，不能写“完全相同/同源已证明”。 [B02](#t17b-b02) [B09](#t17b-b09)

### T17B.8 ADAPT 必须修改的位置与 endKind 保留方案（仅列方案，本单未实施）

按直接消费候选完整 AAR 的方案，核心生产 Kotlin 最少涉及 **2 个文件**，控制器含 import、观察器入口、终止处理三个位置；实际发行还必须更新 **第3个 Kotlin 文件**中的许可/来源说明。此外有 compileSdk 构建适配，以及在严格保留 dataspace 契约时的 native 工作。这是按现有源码定位的改动面，不是已实现 diff，未虚构精确 LOC。 [B07](#t17b-b07)

1. app/src/main/java/com/lumina/tv/player/MpvPlayerController.kt:13,162-182,1235-1301：更换 MPVLib import；新增 eventEndFile(reason,error)，在当前 NativeLoad 上快照并入队；终止处理保留一次性、代际隔离、ERROR/EOF/STOP/UNKNOWN，修正 ERROR/EOF 分支的非空假设。create 返回实例，无需改为单例。

2. app/src/main/java/com/lumina/tv/player/MpvEndFilePolicy.kt:6-12,59-71：增加原生 reason/error 证据和映射；STOP 优先，0→EOF、2→STOP、4→ERROR，QUIT/REDIRECT/未知按中性策略保留 UNKNOWN；日志仍细分 HTTP/CERT_INVALID/DECODING，不把所有 native ERROR 误归解码失败。

3. 完整保留17项原JNI/Surface契约时：候选缺 setSurfaceDataSpace/nativeSetSurfaceDataSpace，必须补上 wrapper+native 实现或另行提供经验证的 Surface/HDR 路径；仅改 Kotlin 无法恢复此入口。当前 app/src/main 未调用它。

4. 候选 AAR minCompileSdk=37，当前 app/build.gradle.kts:18 compileSdk=36；未来集成需要构建工具/compileSdk适配，本单未修改也未构建。

5. app/src/main/java/com/lumina/tv/ui/screens/settings/SettingsAbout.kt:65：若实际采纳并发行，更新当前 JellyCine 坐标、版本、源链接和许可说明为 Findroid v1.1.0/GPL-3.0-or-later，并完成对应源码/NOTICE核验。

**END_FILE 的关键接线证据：** tag `event.cpp` 在 `case MPV_EVENT_END_FILE` 取 `mpv_event_end_file`，调用 `sendEventEndFileToJava(reason,error)` 后 break，不进入默认 `sendEventToJava(event_id)`；`jni_utils.cpp` 缓存 `eventEndFile(II)V`；实际 AAR 的 bytecode 把该方法分发到 EventObserver 的同名方法，ELF 中有对应缓存符号/字符串。release notes 也明确 event() 不再接收 END_FILE。仅改 import 会让现有 controller 的 event(7) 分支收不到该终止通知。前半段分发路径以已与 release 关联的 tag 源码为依据，实际 native 未执行/全量反编译；本单没有把静态证据说成设备行为实测。 [B03](#t17b-b03) [B04](#t17b-b04) [B05](#t17b-b05) [B06](#t17b-b06)

**endKind 四态可保留，但不能零改动保留。** 建议把原生 reason/error 与已有不可变 evidence 一起在 callback 入口捕获，仍在拥有该 NativeLoad 的队列处理、仍遵守 active identity 和只终止一次。已标记的主动 stop 优先 STOP；reason0→EOF，reason2→STOP，reason4→ERROR；QUIT 若能确认应用主动退出可映射 STOP，否则中性 UNKNOWN；REDIRECT/未知值不冒充 EOF/ERROR，保留 UNKNOWN。UNKNOWN 是应用的保守状态，不是候选提供的某个枚举值。该方案保证四态决策界面能保留，具体策略还需未来回归验证。 [B03](#t17b-b03) [B06](#t17b-b06) [B07](#t17b-b07)

两个必须随 reason 接入同时处理的现有假设：controller:1283 的 ERROR 分支 `checkNotNull(evidence.failureKind)` 只在当前日志分类路径下成立；新的 native ERROR 即使没有可识别日志也必须有一般失败处理（例如保留 native errorCode，采用 LOAD 或专门 Native 类型，不能一律 DECODING）。controller:1288/1290 的 EOF 分支对 position/duration 两次 checkNotNull，也不能对所有 native EOF 成立；应只更新可用的缓存进度并安全发出 ended/terminal，不能让直播/无时长文件崩溃。 [B07](#t17b-b07)

PlayerScreen.kt:2202 的 `state.ended` 连播入口，以及 :1235/:3469/:3550 的 mpvEndAllowsRecovery 与 :2432 的终止后新建 load 规则，可以继续消费原四态/ended 契约，无需仅为新包重写 UI；这是基于维持上述输出契约的适配方案，非已通过的回归结果。未来至少要回归 B17Checks.kt 的终止证据/队列/seek 防复活检查、T03 退休路径和 T06NextEpisodeChecks.kt 的自然 EOF 连播门槛；本单没有修改或执行这些 Kotlin 测试。 [B07](#t17b-b07)

**dataspace 不能用假 Kotlin 空实现“补齐”。** 当前 app/src/main 的有界检索没有 setSurfaceDataSpace 调用，只有 controller 一个 org.jellycine MPVLib import，因此无需删除一个不存在的调用；但若要求保留题设完整17入口/Surface能力，必须另开 native/wrapper 工作，候选1.1.0原包本身不满足。不存在“只改import就保持全部契约”的证据。 [B04](#t17b-b04) [B07](#t17b-b07)

### T17B.9 证据索引、限制与最终判定

以下路径均相对仓库根目录。HTTP 每条记录有 URL、方法、原始 HTTP 状态、headers、开始/结束 UTC、响应体 SHA-256 和正文路径；先前 T17 缓存如需参照单独保留于 reused-T17-network.json，**本节发布链结论已有本次成功请求支持，不依赖旧 main CI 代替 tag CI**。所有下载/解析脚本及输出仅在 `.temp/T17B-*`。

<a id="t17b-b01"></a>

**B01** — `.temp/T17B-evidence/` 下 network-evidence.json + 每项同名 .http.json/.body；含候选POM/下载/HTTP失败记录。

<a id="t17b-b02"></a>

**B02** — `.temp/T17B-evidence/` 下 candidate-analysis.json、current-analysis.json、sources-jar-inventory.json；AAR成员/哈希/ELF与JVM解析。

<a id="t17b-b03"></a>

**B03** — `.temp/T17B-evidence/` 下 javap-candidate-declarations.txt、javap-current-declarations.txt、两个 javap-*-verbose.txt。

<a id="t17b-b04"></a>

**B04** — `.temp/T17B-evidence/` 下 player-symbol-tables.json、contract-comparison.json；四ABI dynsym及逐native descriptor映射。

<a id="t17b-b05"></a>

**B05** — `.temp/T17B-evidence/` 下 source-provenance.json；central-module-retry.body、github-release-query.body、github-release-expanded-assets.body、github-tag-commit-runs.body、github-tag-publish-jobs.body、github-tag-build-jobs.body。

<a id="t17b-b06"></a>

**B06** — `.temp/T17B-evidence/` 下 tag-source-inventory.json、candidate-tag-source-zip.body、tag-source/libmpv-android-1.1.0/：MPVLib.kt、event.cpp、jni_utils.cpp、README、LICENSE、depinfo.sh、download-deps.sh、ffmpeg.sh、libplacebo.sh、build.gradle.kts、publish.yaml。

<a id="t17b-b07"></a>

**B07** — `.temp/T17B-evidence/` 下 local-source-evidence.json；现有控制器/结束策略/UI/许可说明/Gradle的SHA-256与带行号片段、全app主源码有界rg结果。

<a id="t17b-b08"></a>

**B08** — `.temp/T17B-evidence/` 下 dependency-closure.json；所有40个so的递归SONAME边、player所需mpv/av_jni提供者与C++名字检查。

<a id="t17b-b09"></a>

**B09** — `.temp/T17B-evidence/` 下 ffmpeg-configuration-comparison.json；两AAR四ABI实际二进制原configure串、enable/disable差分、版本与许可字符串。

<a id="t17b-b10"></a>

**B10** — `.temp/T17B-evidence/` 下 baseline.json、original-native-alternatives.md、verification.json（最终校验生成）；result.json、tool-provenance.json。

**静态判定 ADAPT 已完成；本单获取/解析没有剩余 BLOCKED（JSON blocked=[]）。** 初次403/401/404和超时全部保留在上表；Central下载与tag/source/CI均有成功路径。source_available=YES仅表示存在可下载并与成功tag发布关联的wrapper/JNI/构建配方；sources.jar无代码、完整第三方native对应源码未全量核验、无可复现构建或设备功能测试，均不能偷换成门禁已通过。题设所问“与当前 jellycine 契约是否完全同源/可只换坐标”的答案是：**已实测不是同一兼容契约，不能 DROP-IN；源码祖先/同一提交关系未证明；有源码且能保留四态结束语义的适配路线，因此不是 UNUSABLE。** [B02](#t17b-b02) [B04](#t17b-b04) [B05](#t17b-b05) [B06](#t17b-b06) [B07](#t17b-b07)
