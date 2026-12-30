# AGENTS.md

本文件记录在本项目中连接 Android 设备、构建与推送 APK、部署 Qwen3.5-0.8B / 2B / 4B 多量化 GGUF 模型的操作约定。后续自动化代理或开发者修改项目时，应先阅读本文件。

## 项目速览

- 项目目录：D:\Code\ModelForPhone
- 项目名：edge_ai（Gradle rootProject.name；Android 界面显示名仍为 Edge AI）
- 应用包名：com.modelforphone.qwen35
- 主界面：com.modelforphone.qwen35.MainActivity（模型控制台：模型下拉框、其右侧合并的下载/加载/卸载操作按钮、状态反馈）
- 信息页：com.modelforphone.qwen35.InfoActivity（由主页右上角版本徽标打开，exported=false）
- 推理 SDK：com.qualcomm.qti:geniex-android:0.13.0
- 离线语音输入：sherpa-onnx v2.0.4 + SenseVoiceSmall int8 + Silero VAD；运行时位于 app/src/main/jniLibs/arm64-v8a 与 app/src/main/java/com/k2fsa/sherpa/onnx，模型位于 D:\Code\_model_path\voice-input
- 本地 AAR：app/libs/geniex-android-0.13.0.aar（95,441,574 字节，SHA-1 b645dc0fb71885a8dec5aa64f8740d1744989022）
- 模型系列：unsloth/Qwen3.5-0.8B-GGUF、unsloth/Qwen3.5-2B-GGUF、unsloth/Qwen3.5-4B-GGUF
- 量化规格：每个模型系列均提供 Q4_0、Q4_K_M、Q8_0 三种 GGUF 量化版本
- 模型选择：主页模型下拉框按“模型系列 + 量化规格”列出 9 个选项，选择会持久化保存；旧的 0.8B/4B Q4_0 选择保持兼容
- 模型权重目录：D:\Code\_model_path（位于 D 盘；不要把模型缓存放到 C 盘）
- 正式发布包：dist\edge_ai-release.apk（release、不可调试、R8 压缩混淆、v2/v3 签名）
- 调试测试包：dist\edge_ai-debug.apk
- APK 命名规则：所有构建产物统一命名为 edge_ai-<buildType>.apk（如 edge_ai-debug.apk、edge_ai-release.apk），不再生成 app-debug.apk 或 qwen35-mobile-debug.apk。
- 项目签名：keystore\qwen35-debug.keystore（storePassword/keyPassword 均为 android，alias 为 androiddebugkey）；debug 与 release 共用同一稳定签名，支持覆盖升级并保留模型缓存
- 主要文档：README.md、docs\SETUP.md、docs\ARCHITECTURE.md、docs\DEVICE_CHECK.md、docs\SOURCES.md

## Android 设备与连接方式

设备名称、型号、代号、制造商、SoC、系统版本、ABI、内存和存储等信息均由应用和检查脚本在运行时从当前设备读取，不在源码、脚本或文档中固定。不要在代码、资源或文档中写死具体设备名称、型号、代号、SoC、系统版本、容量或 ADB 序列号；需要指定设备时，先从 adb devices 解析序列号，或使用 <serial> 占位符。

首次连接或更换电脑时，在 Android 设备上完成：

1. 设置 → 关于手机 → 连续点击版本号或构建号，开启开发者模式（不同系统的入口名称可能不同）。
2. 在“开发者选项”中打开“USB 调试”；如设备提供“USB 安装”或“监控 ADB 安装应用”，也按需开启。
3. 用支持数据传输的 Type-C 线连接电脑，USB 用途选择“传输文件”。
4. 设备弹出“允许 USB 调试吗？”时勾选“始终允许”并允许。
5. 安装 APK 时若设备询问是否允许通过 USB 安装应用，点允许。

检查连接：

~~~powershell
cd D:\Code\ModelForPhone
. .\scripts\env.ps1
.\scripts\check-env.ps1
.\scripts\adb.ps1 devices -l
~~~

正常输出应包含当前设备自己的序列号及 product/model/device 字段，例如：

~~~text
<serial>    device product:<product> model:<model> device:<device>
~~~

## ADB 包装脚本

始终优先使用 .\scripts\adb.ps1，而不是直接调用 PATH 中任意 adb：

~~~powershell
.\scripts\adb.ps1 devices -l
.\scripts\adb.ps1 -s <serial> shell getprop ro.soc.model
~~~

其中 <serial> 使用 adb devices 返回的当前设备序列号。该脚本会：

- 自动设置 JAVA_HOME 与 ANDROID_HOME；
- 使用 SDK platform-tools 中的 adb.exe；
- 普通环境直接调用 adb；
- 若受限 Windows 环境无法解析 .android 配置目录（日志出现 Cannot mkdir '\.android'），会把工作区 .adb-proxy 临时映射为盘符并在映射目录执行 adb。

注意：

- .adb-proxy 与 .android 已被 .gitignore 忽略。
- 不要在测试期间删除 .adb-proxy\.android 中的 adbkey，否则手机需要重新确认新的 ADB 公钥。
- 如果 ADB 异常，先运行 .\scripts\adb.ps1 kill-server，再运行 .\scripts\adb.ps1 start-server。

## 设备连接与安装排障

### INSTALL_FAILED_USER_RESTRICTED: Install canceled by user

原因：设备系统未允许通过 USB 安装应用。处理：

1. 在开发者选项中打开“USB 安装”；如有“USB 调试（安全设置）”“监控 ADB 安装应用”，也按现场需要开启并允许。
2. 重新插拔数据线。
3. 重试安装，并在手机弹窗点允许。

### 签名校验失败或更新安装失败

- 调试包必须使用与已安装版本相同的签名。本项目固定使用 keystore\qwen35-debug.keystore，app/build.gradle.kts 的 debug 与 release buildType 均绑定到该文件。
- 当前 dist\edge_ai-release.apk 与 dist\edge_ai-debug.apk 使用同一签名，因此 adb install -r 可覆盖升级并保留已下载模型。
- 若误用了不同的 debug.keystore，先确认是否可接受卸载；卸载会清空应用私有目录中的模型缓存。
- 若增量安装偶发失败，手机解锁并确认屏幕亮起后重试，或改用：
  .\scripts\adb.ps1 -s <serial> install --no-incremental -r -t D:\Code\ModelForPhone\dist\edge_ai-release.apk

### 无法用 adb shell input tap 自动点击

部分设备系统默认拦截 shell 注入输入事件（INJECT_EVENTS / SecurityException）。解决方式：

- 优先请用户在手机上操作；
- 或在开发者选项打开“USB 调试（安全设置）”后再使用 adb shell input；
- 不要为了测试把 InfoActivity 改成 exported=true；它应保持 exported=false，正常入口是主页右上角版本徽标。

### 无法通过 am start 启动 InfoActivity

这是预期行为。InfoActivity 是 exported=false 的内部页面，adb shell 的 uid 2000 无权直接启动。验证信息页时，请让用户点击主页右上角版本徽标，再通过 uiautomator dump 检查页面。

### 锁屏或熄屏导致模型加载变慢

应用在 MainActivity 前台持有 FLAG_KEEP_SCREEN_ON。若手机仍被手动锁屏或按电源键熄屏，native 模型加载可能被系统降速，曾出现加载等待几十秒。测试时保持手机解锁并停留在应用前台。

## 构建 APK

### 标准 Gradle 构建

~~~powershell
cd D:\Code\ModelForPhone
. .\scripts\env.ps1
.\scripts\build-apk.ps1
.\scripts\build-apk.ps1 -Release
~~~

默认构建输出 dist\edge_ai-debug.apk；正式发布构建使用 -Release，开启 R8 压缩混淆、isDebuggable=false，并输出 dist\edge_ai-release.apk。两者均来自 app\build\outputs\apk\<variant>\edge_ai-<variant>.apk。

说明：

- 工具链：Android Studio 2026.1.1 + JBR 21 + Android SDK 36 + Gradle 9.1.0 + AGP 9.0.1 + Kotlin 2.3.20。
- app/build.gradle.kts 优先使用本地 app/libs/geniex-android-0.13.0.aar；若本地 AAR 不存在或大小不匹配，则回退 Maven Central/阿里云镜像坐标 com.qualcomm.qti:geniex-android:0.13.0。
- 首次 Gradle 同步仍需要能访问 Gradle 插件、kotlinx-coroutines-android 等依赖的仓库。
- 可在 Android Studio 中打开工程：.\scripts\open-android-studio.ps1

### 无 Gradle 的离线打包思路（受限网络环境）

本次已使用真实 AAR 手动完成可安装 APK，步骤是：

1. aapt2 compile app\src\main\res
2. 为 AndroidManifest.xml 注入 package="com.modelforphone.qwen35" 后，用 aapt2 link 生成 resources.apk 与 R.java
3. 用 Android Studio 自带 kotlinc 编译 app\src\main\java 下全部 Kotlin 源文件（含 VoiceInputEngine.kt 和 com.k2fsa.sherpa.onnx，classpath 含 android.jar、AAR 内 classes.jar、kotlinx-coroutines-core/android）
4. javac 编译 R.java → jar 合并应用类与 R 类
5. debug 用 d8 生成 classes.dex；release 用 R8 结合 app\proguard-rules.pro 执行压缩、优化与混淆
6. 以 resources.apk 为基础加入 classes*.dex、AAR 的 jni\arm64-v8a\*.so 和 app\src\main\jniLibs\arm64-v8a\*.so；debug 使用 --debug-mode，release 不使用
7. zipalign -p 4，再用 apksigner 与 keystore\qwen35-debug.keystore 签名；debug 输出 dist\edge_ai-debug.apk，release 输出 dist\edge_ai-release.apk

临时构建区 _manual 已加入 .gitignore，不属于项目源码；长期构建优先使用 Gradle 或 Android Studio，必要时可按上述步骤重新手动打包。

## 安装、覆盖升级与启动

安装并启动：

~~~powershell
.\scripts\deploy-apk.ps1 -Apk .\dist\edge_ai-release.apk
~~~

仅安装不启动（例如手机锁屏或暂时不准备测试模型）：

~~~powershell
.\scripts\adb.ps1 -s <serial> install -r -t D:\Code\ModelForPhone\dist\edge_ai-release.apk
~~~

启动主界面：

~~~powershell
.\scripts\adb.ps1 -s <serial> shell am start -n com.modelforphone.qwen35/.MainActivity
~~~

强制停止：

~~~powershell
.\scripts\adb.ps1 -s <serial> shell am force-stop com.modelforphone.qwen35
~~~

覆盖安装会保留应用数据与 GenieX 模型缓存。卸载（adb uninstall com.modelforphone.qwen35）会清除应用私有模型缓存，只有确实需要重装或签名冲突时才这样做。

## 模型下载与 D 盘离线推送

### 方式 A：手机 App 直接下载

打开 App，在主页模型下拉框中选定模型系列与量化规格（Qwen3.5-0.8B / 2B / 4B × Q4_0 / Q4_K_M / Q8_0），再点击右侧的“下载模型”（远程下载源固定为 ModelScope）。点击后按钮显示“下载中”并使用按钮底部进度条；下载完成后按钮自动变为“加载模型”，加载期间显示“加载中”，加载成功后变为“卸载模型”。下载由 GenieX ModelManager 在设备端完成并写入应用私有目录。

- 0.8B：Q4_0 约 484 MiB；Q4_K_M 约 508 MiB；Q8_0 约 774 MiB。
- 2B：Q4_0 约 1.13 GiB；Q4_K_M 约 1.19 GiB；Q8_0 约 1.87 GiB。
- 4B：Q4_0 约 2.41 GiB；Q4_K_M 约 2.55 GiB；Q8_0 约 4.17 GiB。GenieX 拉取 4B 仓库时还会同时下载可选视觉投影 mmproj-F16.gguf（672,423,616 字节，约 641 MiB）；首次下载 Q4_0 时进度总量约 3104.8 MiB（约 3.03 GiB）。
- 同一模型仓库的多个量化文件由 GenieX 写入同一仓库缓存目录，按文件名与 precision 区分；应用加载时会定位所选量化对应的准确 GGUF，不依赖 getPaths() 返回哪种量化的 model_path。

### 方式 B：先下载到 D:\Code\_model_path，再推送到手机

~~~powershell
.\scripts\download-model.ps1 -Model 0.8B -Quant Q4_0
.\scripts\download-model.ps1 -Model 2B -Quant Q4_K_M
.\scripts\download-model.ps1 -Model 4B -Quant Q8_0
.\scripts\download-model.ps1 -Model All -Quant All       # 下载三个模型系列的全部量化版本
.\scripts\download-model.ps1 -Model 2B -Quant Q4_K_M -WithVision
.\scripts\push-model.ps1 -Model 2B -Quant Q4_K_M
.\scripts\push-model.ps1 -Model All -Quant All
~~~

- download-model.ps1 默认使用 ModelScope，也支持 -Source HuggingFace；-Quant 默认 Q4_0，可选 Q4_0 / Q4_K_M / Q8_0 / All。
- 模型主文件统一直接放在 D:\Code\_model_path 根目录，不占 C 盘。
- push-model.ps1 会按“模型系列 + 量化规格”把文件推送到独立目录，不要把不同模型或不同量化文件混放：
  - 0.8B Q4_0：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-local/
  - 0.8B Q4_K_M：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-0.8b-q4_k_m/
  - 0.8B Q8_0：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-0.8b-q8_0/
  - 2B Q4_0：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-2b-q4_0/
  - 2B Q4_K_M：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-2b-q4_k_m/
  - 2B Q8_0：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-2b-q8_0/
  - 4B Q4_0：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-4b-local/
  - 4B Q4_K_M：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-4b-q4_k_m/
  - 4B Q8_0：/sdcard/Android/data/com.modelforphone.qwen35/files/models/qwen35-4b-q8_0/
- 推送前应用应至少启动过一次以创建外部目录；随后在 App 的模型下拉框中选中同一模型系列和量化规格。页面已取消独立的“本地导入”按钮：若该量化尚未缓存但手机目录中已有推送的 GGUF，点击合并后的“下载模型”会自动通过 HubSource.LOCALFS 准备到 GenieX 缓存并显示进度；完成后按钮变为“加载模型”。推理使用所选量化版本；有 mmproj 时可启用 VlmWrapper 图片输入，无 mmproj 时仍可用 LlmWrapper 文本对话。

量化文件信息（unsloth 仓库）：

| 模型 | 量化 | 文件 | 大小 | SHA-256 |
| --- | --- | --- | --- | --- |
| 0.8B | Q4_0 | Qwen3.5-0.8B-Q4_0.gguf | 507,154,688 字节（约 484 MiB） | 444406ddd926550c724ec18d5120a9d40ded44908a063b0e66e9a7e5464c652c |
| 0.8B | Q4_K_M | Qwen3.5-0.8B-Q4_K_M.gguf | 532,517,120 字节（约 508 MiB） | bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517 |
| 0.8B | Q8_0 | Qwen3.5-0.8B-Q8_0.gguf | 811,843,840 字节（约 774 MiB） | 0ad885ffd4bb022fc4f0d33a3308fa108ef8613159d3b3a67e23abca056b7a6c |
| 2B | Q4_0 | Qwen3.5-2B-Q4_0.gguf | 约 1.13 GiB | 上游文件可下载；脚本暂不固定 SHA-256 |
| 2B | Q4_K_M | Qwen3.5-2B-Q4_K_M.gguf | 1,280,835,840 字节（约 1.19 GiB） | aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223 |
| 2B | Q8_0 | Qwen3.5-2B-Q8_0.gguf | 2,012,012,800 字节（约 1.87 GiB） | 1b04acba824817554f4ce23639bc8495ff70453b8fcb047900c731521021f2c1 |
| 4B | Q4_0 | Qwen3.5-4B-Q4_0.gguf | 2,583,221,408 字节（约 2.41 GiB） | 298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb |
| 4B | Q4_K_M | Qwen3.5-4B-Q4_K_M.gguf | 2,740,937,888 字节（约 2.55 GiB） | 00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4 |
| 4B | Q8_0 | Qwen3.5-4B-Q8_0.gguf | 4,482,403,488 字节（约 4.17 GiB） | 10cc391b403021dd11c614679d2fd92f611c3681d29e29651b717316965d61e1 |

可选视觉投影：

- 0.8B mmproj-F16.gguf：204,987,232 字节；SHA-256 56e4c6cfe73b0c82e3e82bc518d7591997e61d81f723fc41a586f4fa69ea2453
- 2B mmproj-F16-2B.gguf（远程文件名 mmproj-F16.gguf）：约 637 MiB，脚本按需下载
- 4B mmproj-F16-4B.gguf（远程文件名 mmproj-F16.gguf）：672,423,616 字节；SHA-256 cd88edcf8d031894960bb0c9c5b9b7e1fea6ebee02b9f7ce925a00d12891f864

## 应用状态与调试

主页状态逻辑：

- ModelCatalog.kt 统一定义三个模型系列（0.8B / 2B / 4B）× 三种量化（Q4_0 / Q4_K_M / Q8_0），共 9 个 ModelSpec；每个规格拥有唯一 id、expectedFileName、localModelKey 和 localFolderName。
- 远程缓存键为 unsloth/Qwen3.5-0.8B-GGUF、unsloth/Qwen3.5-2B-GGUF、unsloth/Qwen3.5-4B-GGUF；同一仓库下不同量化由 precision 与文件名区分。本地缓存键和目录按模型系列与量化分别隔离，旧的 0.8B/4B Q4_0 本地键与目录保持兼容。
- 选中的规格 ID 保存在 SharedPreferences：qwen_model_prefs / selected_model_id；旧值 qwen35-0.8b / qwen35-4b 分别映射到对应 Q4_0。
- 启动时 GenieXSdk 初始化，checkSelectedModel 先通过 ModelManagerWrapper.getPaths 取候选路径，再用 resolveModelFile 检查所选规格的 expectedFileName 是否真实存在，避免把同一仓库中的其它量化误判为已下载。
- 启动和切换模型只检查缓存状态，不自动加载；有缓存时合并按钮显示“加载模型”，用户手动点击后再加载，避免系统终止后形成重复加载循环。
- MainActivity 使用 launchMode=singleTask，防止同一任务出现多个 Activity 同时持有模型内存。切换模型时先释放旧 wrapper、清空会话，再切换选中项并检查目标模型状态。
- isDownloading 显式标志管理下载/本地准备 UI 忙碌状态；不要改回 downloadJob?.isActive 作为 UI 状态，协程 finally 执行时自身仍 isActive=true，会导致按钮和输入永久锁死。
- 初始加载固定使用 LlmWrapper + llama_cpp，ModelConfig 为 nCtx=2048、nThreads=8、nThreadsBatch=8、nBatch=512、nUBatch=256、nSeqMax=1、nGpuLayers=-1；上下文和最大输出从 ModelSpec 读取。加载前会用 resolveModelFile 定位所选量化文件，并把准确的 model_path 传入 LlmCreateInput / VlmCreateInput，避免 getPaths() 返回同仓库中另一种量化。
- 视觉投影按需加载：只有用户选择图片后才释放 LlmWrapper、等待 dmabuf 回收并检查可用内存，再创建 VlmWrapper；视觉加载失败或预检不足时恢复文本模型。不要再改回启动时直接加载 VlmWrapper。
- 加载前通过 ActivityManager.MemoryInfo 检查 availMem/lowMemory，并按模型与投影体积估算所需内存；释放旧 wrapper 后最多等待约 0.9 秒观察 dmabuf 回收。内存不足时拒绝启动加载并保留模型缓存，不要强行调用 native create。
- native 模型创建与销毁必须串行并使用 NonCancellable + Dispatchers.IO；Activity 在加载期间销毁时，创建返回后要立即 destroy 新句柄。unloadModel 使用 isReleasingModel / “卸载中” 锁定重载，destroy 完成前不要允许再次加载。
- SharedPreferences 写入 load_in_progress_model_id；进程被系统杀死后，下次启动显示上次加载中断提示，并保持手动加载。
- 主页顶部是精简模型控制卡（模型下拉框、其右侧的单个合并操作按钮、状态），不再显示“模型选择”标签；推理固定使用 NPU、远程下载源固定为 ModelScope；下方保留聊天气泡与输入栏，生成时“发送”按钮切换为“停止”。
- 合并操作按钮只保留一套 View：btn_model_action / tv_model_action / pb_model_action。未缓存时显示“下载模型”，点击后显示“下载中”（有进度时附带百分比）并显示按钮底部进度条；完成后变“加载模型”，点击后显示“加载中”并复用同一条进度条，加载成功后变“卸载模型”，释放 native 句柄期间显示“卸载中”。不要再增加独立“本地导入”或第二个下载按钮。
- transferProgressPercent 保存当前传输百分比，pb_model_action 在下载/检测/加载状态间复用；本地已推送 GGUF 时，同一按钮通过 HubSource.LOCALFS 走准备流程。
- 键盘弹出时通过 WindowInsets.Type.ime() 把输入栏顶到键盘上方，同时隐藏顶部标题条和 panel_controls，只保留聊天区与输入栏；键盘收起后恢复显示。
- 输入栏左侧语音/文字切换按钮在文字模式显示麦克风、语音模式显示键盘；语音模式下保留“＋”图片按钮，输入框和发送按钮隐藏，显示“按住 说话”。
- 语音输入需要 RECORD_AUDIO 权限和当前对话模型已加载；按住期间用 AudioRecord 采集 16 kHz 单声道 PCM16，Silero VAD 提取语音段，SenseVoiceSmall int8 在端侧识别。松开后直接作为用户消息发送并生成回答，语音模式保持不变；识别为空或模型未加载时不发送。
- 语音模型固定放在应用外部目录 models/voice-input，文件名必须为 model.int8.onnx、tokens.txt、silero_vad.onnx。先用 scripts\download-voice-model.ps1 下载到 D:\Code\_model_path\voice-input，再用 scripts\push-voice-model.ps1 推送；缺少模型时 App 显示提示而不崩溃。
- VoiceInputEngine 的 native 引擎按语音模式生命周期加载和释放，加载前检查可用内存；语音引擎加载或识别期间禁止切换输入模式，生成回答期间允许从语音模式切回文字模式以使用“停止”。
- InfoActivity 由主页右上角版本徽标进入，展示当前选中模型、软件版本、GenieX/模型参数，以及当前设备名称、型号、代号、制造商、SoC、系统构建、内核、分辨率、内存与存储。设备与平台信息必须通过 Build、系统属性和运行时 API 从当前设备读取，不要按具体型号映射市场名称或固定显示某个系统品牌。
- InfoActivity 的“当前状态”卡片在所选量化已缓存时显示“删除当前模型”；模型使用中时按钮禁用。确认后通过 ActivityResult（REQUEST_MODEL_INFO=4103）返回主页，主页先销毁 VLM/LLM wrapper、清空会话，再对 activeModelKey、所属远程仓库键和当前规格本地键逐一调用 ModelManagerWrapper.remove，并清理当前量化对应的本地 GGUF 目录，成功后 modelDownloaded=false、合并按钮恢复“下载模型”。由于 GenieX 以仓库为单位管理远程缓存，删除会清空该模型系列在本机远程缓存中的全部量化；提示文案已明确说明。删除过程由 isDeletingModel 锁定，期间禁用切换、下载、加载和信息入口。

查看 GenieX 日志：

~~~powershell
.\scripts\adb.ps1 -s <serial> logcat -d -v time -s GenieXSdk:V
~~~

抓取当前界面文本（无需 root）：

~~~powershell
.\scripts\adb.ps1 -s <serial> shell uiautomator dump /sdcard/window.xml
.\scripts\adb.ps1 -s <serial> pull /sdcard/window.xml .\window.xml
~~~

截屏：

~~~powershell
.\scripts\adb.ps1 -s <serial> shell screencap -p /sdcard/screen.png
.\scripts\adb.ps1 -s <serial> pull /sdcard/screen.png .\screen.png
~~~

确认设备关键属性：

~~~powershell
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.marketname
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.model
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.device
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.manufacturer
.\scripts\adb.ps1 -s <serial> shell getprop ro.soc.manufacturer
.\scripts\adb.ps1 -s <serial> shell getprop ro.soc.model
.\scripts\adb.ps1 -s <serial> shell getprop ro.build.version.release
.\scripts\adb.ps1 -s <serial> shell getprop ro.build.version.sdk
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.cpu.abi
~~~

## 代码与资源约束

- 保持 native Android View + Kotlin，不引入 Compose/Material 等额外 UI 依赖，确保离线手动打包仍可行。
- UI 主题、卡片、按钮、Spinner 样式位于 app\src\main\res；主页布局为 activity_main.xml，信息页为 activity_info.xml。
- AndroidManifest.xml 必须保留三项 uses-native-library（libadsprpc.so、libcdsprpc.so、libOpenCL.so），否则 Android 12+ 上 GenieX 原生库访问可能失败。
- GenieX 插件从 nativeLibraryDir 按固定文件名加载（libgeniex_plugin_llama_cpp.so、libgeniex_plugin_qairt.so），不要裁剪或改名 AAR 内 arm64-v8a 库。
- 语音输入依赖 app\src\main\jniLibs\arm64-v8a\libonnxruntime.so、libsherpa-onnx-jni.so 与 com.k2fsa.sherpa.onnx Kotlin/Java API；不要移除这些文件。
- 模型权重统一放 D:\Code\_model_path；不要把模型放到 C 盘用户目录。
- 本项目文件编码约定：XML / Kotlin / Markdown 使用 UTF-8（无 BOM）；.ps1 使用 UTF-8（含 BOM，兼容 Windows PowerShell 5.1）。
- release 启用 R8 时，app\proguard-rules.pro 必须保留 com.geniex.sdk.**、com.k2fsa.sherpa.onnx.**、MainActivity、InfoActivity、CaptureFileProvider 以及 kotlin.Pair。GenieX 的 libnpu_jni.so 会在 Vlm.extractMediaPaths 中通过 JNI FindClass("kotlin/Pair") 取媒体路径；若 R8 移除 kotlin.Pair，文字和识图发送都会触发 JNI SIGABRT；移除 sherpa 类或 native 方法会导致语音引擎初始化失败。
