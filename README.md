# edge_ai（Android 端侧部署）

项目名为 **edge_ai**，Android 应用显示名为 **Edge AI**。本项目将 **Qwen3.5-0.8B、Qwen3.5-2B 与 Qwen3.5-4B** 部署到 Android 设备，并在主页模型下拉框中按“模型系列 + 量化规格”切换。每个模型系列提供 **Q4_0、Q4_K_M、Q8_0** 三种 GGUF 量化版本。应用采用 Android 原生 Kotlin + 高通 **GenieX Android SDK 0.13.0**，推理固定使用 Hexagon NPU（llama.cpp）。

当前工程已经包含：

- 可运行的 Android 应用源码与界面：模型/量化下拉框（3 个系列 × 3 种量化）、精简模型控制卡、单按钮状态流（“下载模型”→“下载中”及进度条→“加载模型”→“加载中”→“卸载模型”→“卸载中”）、信息页删除当前模型、流式对话气泡、发送/停止切换、性能统计、会话历史、语音/文字输入切换；键盘弹出时自动收起顶部控制卡。
- 离线语音输入：sherpa-onnx v2.0.4 + SenseVoiceSmall int8 + Silero VAD，纯端侧识别中文、粤语、英语、日语和韩语；按住聊天栏左侧的语音按钮说话，松开后直接发送识别文字并生成回答。语音模式下保留“＋”图片按钮，切回键盘后恢复文字输入。
- 模型下载源：App 远程下载固定使用 **ModelScope**；D 盘下载脚本支持 -Source ModelScope 或 HuggingFace。
- 离线部署链路：权重统一保存到 D 盘目录 **D:\Code\_model_path**，再按模型系列和量化规格通过 ADB 推送到手机独立目录并由应用导入 GenieX 缓存。
- 开发与部署脚本：环境检查、APK 构建、设备安装、模型下载（支持 -Model 与 -Quant）、模型推送、日志查看和部署引导。
- 开发工具配置：Android Studio 2026.1.1、JBR 21、Android SDK 36、Gradle 9.1.0、AGP 9.0.1、Kotlin 2.3.20。

## 设备信息

设备名称、型号、代号、制造商、SoC、系统版本、系统构建、安全补丁、内核版本、屏幕分辨率、CPU 核心/ABI、内存与存储空间均由应用在运行时从当前设备读取，并显示在“信息”页。项目源码、资源和文档不固定具体设备名称、型号、代号、SoC、系统版本、容量或 ADB 序列号。

运行要求：

- Android 8.0（API 27）及以上；
- arm64-v8a；
- 设备具备 GenieX 支持的 NPU 运行时环境，具体支持情况以官方平台列表和当前设备实际返回为准。

## 快速开始

在普通 Windows 终端中执行：

~~~powershell
cd D:\Code\ModelForPhone
. .\scripts\env.ps1
.\scripts\check-env.ps1
~~~

首次构建需要联网从 Maven 仓库下载 GenieX Android AAR 及其依赖：

~~~powershell
.\scripts\build-apk.ps1 -Release
.\scripts\deploy-apk.ps1 -Apk .\dist\edge_ai-release.apk
~~~

调试包输出为 dist\edge_ai-debug.apk，正式包输出为 dist\edge_ai-release.apk：release 构型不可调试，启用 R8 压缩混淆，并使用项目稳定签名以支持覆盖升级。

模型有两种使用方式。

方式 A：手机 App 直接下载（最简单）

1. 打开手机上的 Edge AI（包名 com.modelforphone.qwen35）。
2. 在主页下拉框中选择模型系列与量化规格，例如 Qwen3.5-2B · Q4_K_M 或 Qwen3.5-4B · Q8_0。
3. 点击右侧“下载模型”，按钮变为“下载中”并在按钮底部显示进度条；完成后自动变为“加载模型”。首次下载某个模型仓库时，GenieX 还会拉取该系列的视觉投影文件。
4. 点击“加载模型”，加载期间复用同一条进度条；加载完成后按钮变为“卸载模型”，输入问题并发送。首次加载只加载文本模型，选择图片时再释放文本模型并加载视觉投影；切换模型或量化规格时会释放当前模型并检查目标规格状态。

方式 B：模型放 D 盘，离线推送到手机（不占 C 盘）

~~~powershell
.\scripts\download-model.ps1 -Model 0.8B -Quant Q4_0
.\scripts\download-model.ps1 -Model 2B -Quant Q4_K_M
.\scripts\download-model.ps1 -Model 4B -Quant Q8_0
.\scripts\download-model.ps1 -Model All -Quant All
.\scripts\push-model.ps1 -Model 2B -Quant Q4_K_M
.\scripts\push-model.ps1 -Model All -Quant All
~~~

- download-model.ps1 的 -Model 支持 0.8B / 2B / 4B / All，-Quant 支持 Q4_0 / Q4_K_M / Q8_0 / All，默认 Q4_0。
- push-model.ps1 会按“模型系列 + 量化规格”推送到独立目录，避免不同模型或不同量化权重混放。
- 加 -WithVision 可同时下载对应模型仓库的 mmproj-F16.gguf。
- 推送后在 App 下拉框中选中同一模型系列与量化规格，点击“下载模型”；应用会通过 HubSource.LOCALFS 完成本地准备并显示进度，随后按钮变为“加载模型”。页面不再提供独立的“本地导入”按钮。

也可以一条命令串联构建、安装、下载和推送：

~~~powershell
.\scripts\bootstrap-device.ps1 -Source ModelScope -Model 2B -Quant Q4_K_M
~~~

## 离线语音输入

语音模型不打包进 APK，统一放在 D 盘 `D:\Code\_model_path\voice-input`，再推送到手机应用外部目录：

~~~powershell
.\scripts\download-voice-model.ps1
.\scripts\push-voice-model.ps1
~~~

- 需要的三个文件为 `model.int8.onnx`、`tokens.txt`、`silero_vad.onnx`；`download-voice-model.ps1` 会从官方 GitHub Release 下载并解压 SenseVoiceSmall int8 与 Silero VAD，支持 `-ProxyPrefix` 指定下载前缀。
- `push-voice-model.ps1` 会推送到 `/sdcard/Android/data/com.modelforphone.qwen35/files/models/voice-input/`。
- 使用前需要先加载 Qwen 对话模型并授予麦克风权限。点击输入栏左侧麦克风图标进入语音模式，按住“说话”开始录音，松开后自动识别并直接发送；识别为空时不会发送。
- 语音模式左侧按钮切换为键盘图标，点击可返回文字模式；语音模式保留“＋”图片按钮，可先选图片再说出与图片相关的问题。
- 语音识别完成后保持语音模式，等待模型回答完成即可继续按住说下一句；生成回答期间可点击键盘图标切回文字模式并使用“停止”。
- 语音模型缺失、麦克风权限未授予或可用内存不足时，界面会显示状态提示，不会崩溃。语音引擎在进入语音模式时加载、退出时释放，避免长期占用内存。

## 模型与量化规格

每个系列均基于 unsloth 的 GGUF 仓库，支持标准 Q4_0、Q4_K_M、Q8_0 三种量化：

| 模型 | 量化 | 权重文件 | 近似大小 | SHA-256 |
| --- | --- | --- | --- | --- |
| Qwen3.5-0.8B | Q4_0 | Qwen3.5-0.8B-Q4_0.gguf | 484 MiB | 444406ddd926550c724ec18d5120a9d40ded44908a063b0e66e9a7e5464c652c |
| Qwen3.5-0.8B | Q4_K_M | Qwen3.5-0.8B-Q4_K_M.gguf | 508 MiB | bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517 |
| Qwen3.5-0.8B | Q8_0 | Qwen3.5-0.8B-Q8_0.gguf | 774 MiB | 0ad885ffd4bb022fc4f0d33a3308fa108ef8613159d3b3a67e23abca056b7a6c |
| Qwen3.5-2B | Q4_0 | Qwen3.5-2B-Q4_0.gguf | 约 1.13 GiB | 尚未在脚本中固定 |
| Qwen3.5-2B | Q4_K_M | Qwen3.5-2B-Q4_K_M.gguf | 1.19 GiB | aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223 |
| Qwen3.5-2B | Q8_0 | Qwen3.5-2B-Q8_0.gguf | 1.87 GiB | 1b04acba824817554f4ce23639bc8495ff70453b8fcb047900c731521021f2c1 |
| Qwen3.5-4B | Q4_0 | Qwen3.5-4B-Q4_0.gguf | 2.41 GiB | 298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb |
| Qwen3.5-4B | Q4_K_M | Qwen3.5-4B-Q4_K_M.gguf | 2.55 GiB | 00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4 |
| Qwen3.5-4B | Q8_0 | Qwen3.5-4B-Q8_0.gguf | 4.17 GiB | 10cc391b403021dd11c614679d2fd92f611c3681d29e29651b717316965d61e1 |

- 同一模型仓库的多个量化文件由 GenieX 写入同一仓库缓存目录；应用加载时会按所选规格的准确文件名定位 GGUF，避免 getPaths() 返回同仓库中另一个量化版本。
- 视觉投影 mmproj-F16 随模型仓库共享：0.8B 约 195 MiB，2B 约 637 MiB，4B 约 641 MiB。初始加载固定走 LlmWrapper 文本模型；添加图片时释放文本模型，等待内存回收后再加载 VlmWrapper，失败时自动恢复文本模型。
- 默认上下文：2048 tokens；nBatch=512、nUBatch=256；最大输出：2048 tokens；线程数：8；推理算力固定为 Hexagon NPU。
- 采样参数位于 MainActivity.kt 的 sendPrompt()；推理统一使用所选量化版本。
- 量化规格越高，内存占用越大。加载前会按权重体积检查可用内存并阻止高风险启动，卸载时串行等待 native 句柄销毁；应用启动和切换模型时不再自动加载，避免被系统终止后反复重试。4B 或 Q8_0 配置建议关闭其他后台应用后再加载。

## 目录说明

| 路径 | 说明 |
| --- | --- |
| app/src/main/java/com/modelforphone/qwen35/ModelCatalog.kt | 0.8B / 2B / 4B × Q4_0 / Q4_K_M / Q8_0 模型目录、远程键、本地缓存键与目录 |
| app/src/main/java/com/modelforphone/qwen35/MainActivity.kt | 主页：模型/量化下拉框、精简控制卡、聊天区与准确量化文件定位 |
| app/src/main/java/com/modelforphone/qwen35/VoiceInputEngine.kt | 离线语音输入引擎：AudioRecord 录音、Silero VAD 分段、SenseVoice 识别 |
| app/src/main/java/com/modelforphone/qwen35/InfoActivity.kt | 右上角版本徽标进入的信息页 |
| app/src/main/res | 界面、主题、图标资源 |
| app/build.gradle.kts | Android 构建；优先使用本地 AAR，缺失时回退 Maven |
| keystore/ | 开发调试签名，保证手动包与 Gradle 调试包可覆盖升级 |
| scripts/ | 环境检查、构建、安装、模型下载/推送、离线语音模型下载/推送脚本 |
| docs/ | 部署步骤、架构说明、设备检查与官方资料 |
| AGENTS.md | 连接手机、构建安装、推送模型的自动化操作约定 |
| D:\Code\_model_path | D 盘模型目录，默认存放 GGUF 权重；voice-input 子目录存放语音模型 |

## 当前验证状态

已经完成：

- GenieX Android AAR 0.13.0：已放到 app/libs/geniex-android-0.13.0.aar，大小 95,441,574 字节，SHA-1 与 Maven Central 一致。
- aapt2 资源编译与链接：通过（Android API 36）。
- Kotlin 编译：通过（使用真实 GenieX 0.13.0 classes.jar）。
- APK 打包、zipalign、v2/v3 签名与校验：通过；正式包为 dist/edge_ai-release.apk（106,387,297 字节，SHA-256 A0E029C5E4A44A477BED6A3F781EB2CF93A27EBB00B1C85429A55708100BAA4D），不可调试并经过 R8 压缩混淆。
- 正式包覆盖安装：通过；保留原有模型缓存。MainActivity 使用 singleTask，避免同一任务出现多个 Activity 同时占用模型内存。
- 正式包 R8 兼容性：通过；kotlin.Pair 保留，真机文字问答与图片识图均正常完成，无 SIGABRT。
- 内存稳定性修复：通过；启动不自动加载，加载前做可用内存预检，卸载与重新加载串行释放 native 句柄，加载协程对 Activity 销毁做 NonCancellable 清理，避免 dmabuf 泄漏。
- 真机推理验证：0.8B 与 4B Q4_0 的下载、加载、文字对话、图片输入、卸载和重新加载流程已跑通；实际速度与内存占用随设备和系统不同，以当前设备的信息页、性能数据和系统日志为准。
- 离线语音输入验证：SenseVoiceSmall int8 + Silero VAD 模型与 sherpa-onnx 原生库已打包进 arm64-v8a APK；debug 包真机完成语音模式加载、按住录音、松开直接发送识别文字并生成回答，语音模式下保持“＋”按钮；release 包完成覆盖安装、JNI 保留与语音引擎加载回归。
- 模型切换与持久化：通过；旧版 qwen35-0.8b / qwen35-4b 选择会继续映射到对应 Q4_0 规格。
- 设备信息页：设备名称、型号、代号、制造商、SoC、系统构建、内核、分辨率、内存与存储均由运行时从当前设备读取，不再包含具体型号映射或固定系统品牌。
- Qwen3.5-2B 与各系列 Q4_K_M / Q8_0 选项：已完成目录、下载参数、本地目录隔离、准确文件定位和编译打包支持；尚未在真机上下载全部量化进行推理实测。

构建与运行说明见 [docs/SETUP.md](docs/SETUP.md)，设备检查说明见 [docs/DEVICE_CHECK.md](docs/DEVICE_CHECK.md)。
