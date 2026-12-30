# 部署与开发环境说明

## 1. 已准备好的开发环境

| 组件 | 位置 / 版本 | 用途 |
| --- | --- | --- |
| Android Studio | D:\software\Android\android-studio，2026.1.1 | 打开工程、Gradle Sync、运行调试 |
| JetBrains Runtime | D:\software\Android\android-studio\jbr，OpenJDK 21.0.10 | Gradle 与 Java 工具链 |
| Android SDK | C:\Users\63016\AppData\Local\Android\Sdk | 编译 Android 应用 |
| Android 平台 | android-36、android-36.1 | compileSdk / targetSdk 36 |
| Build Tools | 36.0.0、36.1.0、37.0.0 | aapt2、打包资源 |
| Platform Tools | SDK 内 platform-tools\adb.exe | 设备调试与模型推送 |
| Gradle Wrapper | 9.1.0（腾讯镜像配置） | 项目构建 |
| Android Gradle Plugin | 9.0.1 | Android 构建插件 |
| Kotlin | 2.3.20（应用编译），Android Studio 内置 kotlinc 2.3.10 | Kotlin 编译器 |
| GenieX Android SDK | com.qualcomm.qti:geniex-android:0.13.0，本地 AAR 已校验 | 端侧推理运行时 |
| 模型目录 | D:\Code\_model_path | 存放 GGUF，统一放 D 盘 |
| 项目目录 | D:\Code\ModelForPhone（项目名 edge_ai） | Android 工程 |

NDK/CMake 不需要参与应用构建：GenieX AAR 已包含 arm64-v8a 原生库，应用侧无需编写 C/C++。

## 2. 设备调试准备

连接已开启开发者选项和 USB 调试的 Android 设备，然后运行：

~~~powershell
.\scripts\adb.ps1 devices -l
~~~

输出中的序列号、产品名、型号和代号均由当前连接设备返回，例如：

~~~text
<serial>    device product:<product> model:<model> device:<device>
~~~

首次连接或更换电脑时，按以下步骤完成授权：

1. 在“设置 → 关于手机”中连续点击版本号或构建号开启开发者模式；不同系统的入口名称可能不同。
2. 在“开发者选项”中打开“USB 调试”；如需通过 ADB 安装 APK，同时打开设备提供的“USB 安装”或“监控 ADB 安装应用”等选项。
3. 连接数据线并选择“传输文件”，在设备弹窗中勾选“始终允许”并允许 USB 调试。
4. 运行 .\scripts\check-env.ps1。脚本会从当前设备读取设备名称、型号、代号、制造商、SoC、Android 版本和 ABI，不会预设具体机型或芯片。

## 3. 首次构建 APK

~~~powershell
cd D:\Code\ModelForPhone
. .\scripts\env.ps1
.\scripts\build-apk.ps1
.\scripts\build-apk.ps1 -Release
~~~

默认构建输出调试包 dist\edge_ai-debug.apk；正式发布使用 -Release：release 构型不可调试，启用 R8 压缩混淆，并输出到 dist\edge_ai-release.apk。app/build.gradle.kts 会优先使用已校验的 app/libs/geniex-android-0.13.0.aar（95,441,574 字节）；若该文件不存在或大小不匹配，则回退从 Maven Central/阿里云镜像解析 com.qualcomm.qti:geniex-android:0.13.0。首次构建仍需要 Gradle 插件和 kotlinx-coroutines-android 依赖。构建产物位于：

~~~text
调试：dist\edge_ai-debug.apk（Gradle 原始产物：app\build\outputs\apk\debug\edge_ai-debug.apk）
正式：dist\edge_ai-release.apk（Gradle 原始产物：app\build\outputs\apk\release\edge_ai-release.apk）
~~~

也可以在 Android Studio 中打开：

~~~powershell
.\scripts\open-android-studio.ps1
~~~

等待 Gradle Sync 完成后点击 Run。

## 4. 安装并启动

~~~powershell
.\scripts\deploy-apk.ps1 -Apk .\dist\edge_ai-release.apk
~~~

也可以直接安装已经打包好的调试测试包 dist\edge_ai-debug.apk：

~~~powershell
.\scripts\deploy-apk.ps1 -Apk .\dist\edge_ai-debug.apk
~~~

脚本执行 adb install -r -t 并启动包名 com.modelforphone.qwen35 的主界面。如果系统首次通过 ADB 安装时限制安装，请在开发者选项中允许“USB 安装”，并在设备弹窗中确认。

## 5. 获取模型到 D:\Code\_model_path

项目支持三个模型系列，每个系列提供三种量化规格，共 9 个选项，均可在 App 的模型下拉框中切换：

- Qwen3.5-0.8B：unsloth/Qwen3.5-0.8B-GGUF，支持 Q4_0、Q4_K_M、Q8_0。
- Qwen3.5-2B：unsloth/Qwen3.5-2B-GGUF，支持 Q4_0、Q4_K_M、Q8_0。
- Qwen3.5-4B：unsloth/Qwen3.5-4B-GGUF，支持 Q4_0、Q4_K_M、Q8_0。

ModelScope 上存在同名仓库和相同文件，因此脚本默认使用国内可访问的 ModelScope：

~~~powershell
.\scripts\download-model.ps1 -Model 0.8B -Quant Q4_0
.\scripts\download-model.ps1 -Model 2B -Quant Q4_K_M
.\scripts\download-model.ps1 -Model 4B -Quant Q8_0
.\scripts\download-model.ps1 -Model All -Quant All
.\scripts\download-model.ps1 -Model 2B -Quant Q4_K_M -WithVision
~~~

-Model 支持 0.8B / 2B / 4B / All，-Quant 支持 Q4_0 / Q4_K_M / Q8_0 / All，默认 Q4_0。脚本会下载并尽可能校验大小与 SHA-256：

| 模型 | 量化 | 文件 | 大小 | SHA-256 |
| --- | --- | --- | --- | --- |
| 0.8B | Q4_0 | Qwen3.5-0.8B-Q4_0.gguf | 507,154,688 字节（约 484 MiB） | 444406ddd926550c724ec18d5120a9d40ded44908a063b0e66e9a7e5464c652c |
| 0.8B | Q4_K_M | Qwen3.5-0.8B-Q4_K_M.gguf | 532,517,120 字节（约 508 MiB） | bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517 |
| 0.8B | Q8_0 | Qwen3.5-0.8B-Q8_0.gguf | 811,843,840 字节（约 774 MiB） | 0ad885ffd4bb022fc4f0d33a3308fa108ef8613159d3b3a67e23abca056b7a6c |
| 2B | Q4_0 | Qwen3.5-2B-Q4_0.gguf | 约 1.13 GiB | 脚本暂不固定 |
| 2B | Q4_K_M | Qwen3.5-2B-Q4_K_M.gguf | 1,280,835,840 字节（约 1.19 GiB） | aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223 |
| 2B | Q8_0 | Qwen3.5-2B-Q8_0.gguf | 2,012,012,800 字节（约 1.87 GiB） | 1b04acba824817554f4ce23639bc8495ff70453b8fcb047900c731521021f2c1 |
| 4B | Q4_0 | Qwen3.5-4B-Q4_0.gguf | 2,583,221,408 字节（约 2.41 GiB） | 298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb |
| 4B | Q4_K_M | Qwen3.5-4B-Q4_K_M.gguf | 2,740,937,888 字节（约 2.55 GiB） | 00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4 |
| 4B | Q8_0 | Qwen3.5-4B-Q8_0.gguf | 4,482,403,488 字节（约 4.17 GiB） | 10cc391b403021dd11c614679d2fd92f611c3681d29e29651b717316965d61e1 |

说明：

- 可选视觉投影：0.8B mmproj-F16.gguf 为 204,987,232 字节；2B 约 637 MiB；4B mmproj-F16.gguf 为 672,423,616 字节。加 -WithVision 时会把 2B/4B 投影文件分别保存为 mmproj-F16-2B.gguf / mmproj-F16-4B.gguf。
- 在 App 内直接下载时会由 GenieX 拉取所选量化主文件及该仓库的视觉投影；同一仓库的多个量化文件会共存，按文件名和 precision 区分。
- 不希望电脑下载时，可在 App 模型下拉框中选中模型系列和量化规格，再点击“下载模型”，所有权重由手机端管理。

## 6. 离线模式：推送并导入本地模型

先确保 APK 已安装并至少启动过一次，使应用创建外部模型目录：

~~~powershell
.\scripts\deploy-apk.ps1
.\scripts\push-model.ps1 -Model 0.8B -Quant Q4_0
.\scripts\push-model.ps1 -Model 2B -Quant Q4_K_M
.\scripts\push-model.ps1 -Model 4B -Quant Q8_0
.\scripts\push-model.ps1 -Model All -Quant All
~~~

脚本按“模型系列 + 量化规格”路由到各自目录：

~~~text
0.8B Q4_0   -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-local/
0.8B Q4_K_M -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-0.8b-q4_k_m/
0.8B Q8_0   -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-0.8b-q8_0/
2B Q4_0     -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-2b-q4_0/
2B Q4_K_M   -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-2b-q4_k_m/
2B Q8_0     -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-2b-q8_0/
4B Q4_0     -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-4b-local/
4B Q4_K_M   -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-4b-q4_k_m/
4B Q8_0     -> /sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-4b-q8_0/
~~~

之后在手机 App 的模型下拉框中选中同一模型系列与量化规格，点击合并后的“下载模型”。若手机目录内已有推送的 GGUF，应用会调用 GenieX ModelManagerWrapper，以 HubSource.LOCALFS 将对应目录准备到 SDK 缓存并显示进度，无需联网；完成后按钮变为“加载模型”。页面不再提供独立的“本地导入”按钮。

注意：

- 每个目录中的主模型文件名必须与所选规格一致，例如 Qwen3.5-2B-Q4_K_M.gguf。
- 不要把不同模型系列或不同量化文件混放到同一个手机目录；push-model.ps1 会自动分流。
- mmproj 是 F16 视觉投影，可选择下载。存在 mmproj 时可走 VlmWrapper 图片输入，没有 mmproj 时仍可用 LlmWrapper 文本对话。

## 7. 首次运行与测试

1. 启动 App，等待 GenieX 初始化；状态条会显示当前模型系列与量化规格。
2. 在模型下拉框中选择 Qwen3.5-0.8B / 2B / 4B 以及 Q4_0 / Q4_K_M / Q8_0。
3. 应用启动和切换规格时不会自动加载；目标规格已下载或已准备时按钮显示“加载模型”，未就绪时显示“下载模型”。下载/准备时按钮显示“下载中”和进度条，完成后变为“加载模型”；加载期间复用同一条进度条，成功后变为“卸载模型”，卸载释放期间显示“卸载中”。
4. 加载完成后输入“用三句话解释端侧大模型。”并发送。
5. 底部性能信息会显示解码速度、首字延迟、预填充速度、生成 token 数与停止原因。

4B 或 Q8_0 规格占用内存较多，加载前建议关闭大型游戏和其他高内存应用；如果可用内存低于加载预检阈值，应用会拒绝启动加载，避免被系统 lowmemorykiller 终止。首次加载只加载文本模型；选择图片时释放文本模型并等待 dmabuf 回收，再加载视觉投影。

## 8. 离线语音输入

语音输入使用 sherpa-onnx v2.0.4、SenseVoiceSmall int8 与 Silero VAD，不上传音频。模型放在 D 盘并推送到手机：

~~~powershell
.\scripts\download-voice-model.ps1
.\scripts\push-voice-model.ps1
~~~

脚本会在 `D:\Code\_model_path\voice-input` 准备 `model.int8.onnx`、`tokens.txt`、`silero_vad.onnx`，并推送到 `/sdcard/Android/data/com.modelforphone.qwen35/files/models/voice-input/`。

使用流程：

1. 先加载 Qwen 对话模型并授予麦克风权限。
2. 点击输入栏左侧麦克风图标进入语音模式，按住“说话”开始录音，松开后直接发送识别文字并生成回答。
3. 语音模式保留“＋”图片按钮；点击左侧键盘图标返回文字输入。
4. 生成回答期间再次按住不会重复录音；可点击键盘图标回到文字模式并使用“停止”。

## 9. 日志与排障

~~~powershell
.\scripts\logcat.ps1 -Clear
~~~

常见问题：

- adb devices 为空：检查 USB 调试、USB 安装、数据线与 RSA 授权。
- Gradle 下载依赖失败：确保终端能访问阿里云 Maven 镜像或 Maven Central，并重跑 build-apk.ps1。
- 模型下载失败：确认手机可访问 ModelScope；脚本下载失败时重新运行，curl 会尝试断点续传；Q8_0 与 4B 当前仓库占用空间明显更大，请确认剩余存储空间。
- 合并按钮没有进入本地准备：确认已安装并启动过 App，再重跑 push-model.ps1 -Model <系列> -Quant <量化>；检查手机目录内文件名是否与所选规格一致。
- 加载失败或内存不足：先卸载模型、关闭其他重负载应用，或选择更低量化版本。当前 ModelConfig 已采用 nCtx=2048、nBatch=512、nUBatch=256；预检日志可用 adb logcat -s EdgeAI:I 查看 required/available。
- 切换规格后没有加载：确认目标量化已下载或已导入；同一仓库中的其它量化不会被视为当前量化已就绪。
- 语音输入提示模型未准备：运行 `scripts\push-voice-model.ps1`，确认手机目录中同时存在 model.int8.onnx、tokens.txt 和 silero_vad.onnx；重新进入语音模式会重新检查模型。
- 语音识别为空或无法开始录音：确认麦克风权限已授予、对话模型已加载，且没有其他应用占用麦克风；录音时靠近手机清晰说话。
