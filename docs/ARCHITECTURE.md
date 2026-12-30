# 部署架构与实现说明

## 技术路线

~~~mermaid
flowchart LR
    A[ModelScope / Hugging Face] -->|0.8B / 2B / 4B × Q4_0 / Q4_K_M / Q8_0| B[GenieX ModelManager]
    C[D:\Code\_model_path] -->|ADB push 到独立目录| D[手机应用外部目录]
    D -->|HubSource.LOCALFS| B
    B --> E[LlmWrapper / VlmWrapper + llama.cpp]
    E --> F[Hexagon NPU]
    E --> G[流式 Token + ProfilingData]
~~~

## 为什么选 GenieX + GGUF

- 高通 AI Hub Models 的 Qwen3.5 Small 系列使用 unsloth 的 GGUF 仓库和 geniex_llamacpp 运行时。
- GenieX Android SDK 直接提供 llama.cpp GGUF 运行时，不需要应用侧编写 JNI/C++。
- AAR 自带 arm64-v8a 原生库，Gradle 侧仅需声明 dependency。
- 应用固定使用 Hexagon NPU（compute_unit=npu），用户可在统一的下拉框中选择模型系列和量化规格。

## 推理链路

模型清单集中在 ModelCatalog.kt，统一定义 Qwen3.5-0.8B、Qwen3.5-2B、Qwen3.5-4B 的 Q4_0 / Q4_K_M / Q8_0 共 9 个规格，并把所选规格 ID 保存到 SharedPreferences。

1. GenieXSdk.getInstance().init(applicationContext) 注册 llama_cpp / qairt 插件并初始化模型管理器。
2. 模型来源：
   - 远程：ModelPullInput(model_name=模型仓库, precision=所选量化, hub=MODELSCOPE)。三个仓库分别为 unsloth/Qwen3.5-0.8B-GGUF、unsloth/Qwen3.5-2B-GGUF、unsloth/Qwen3.5-4B-GGUF。
   - 本地：ModelPullInput(model_name=本地缓存键, precision=所选量化, hub=LOCALFS, local_path=该规格独立的应用外部目录)。每个“模型 + 量化”拥有自己的 localModelKey 和 localFolderName。
3. ModelManagerWrapper.getPaths(key) 取得候选 model_path、model_dir、tokenizer_path、runtime_id 与 mmproj_path。
4. 同一仓库的多个量化文件会共存于同一远程缓存目录，因此 resolveModelFile 会按 ModelSpec.expectedFileName 检查并定位所选量化对应的准确 GGUF；加载时把该绝对路径直接传入 LlmCreateInput / VlmCreateInput，不采用可能指向其它量化的 getPaths().model_path。
5. 初始加载始终使用 LlmWrapper 构造文本模型，避免在启动阶段同时加载 mmproj；发现视觉投影时只保存路径，后续按需加载。
   - nCtx = 2048
   - nThreads = 8、nThreadsBatch = 8
   - nBatch = 512、nUBatch = 256、nSeqMax = 1
   - nGpuLayers = -1
   - runtime_id = getPaths().runtime_id（通常为 llama_cpp）
   - compute_unit = npu
6. 用户添加图片时，先取走并销毁当前 LlmWrapper，等待 dmabuf 回收并重新检查可用内存，再以 VlmWrapper 加载同一权重和 mmproj；视觉模型加载失败时会重建文本模型，保留文字对话能力。
7. 每轮把历史消息交给 applyChatTemplate，再把模板化后的 formattedText 交给 generateStreamFlow；Token 回调更新界面，Completed 返回 ProfilingData。

## 状态与缓存

- 下载按钮同时负责下载、本地准备、加载和卸载四种状态；进度条在按钮内部复用。
- checkSelectedModel 检查远程仓库、本地导入缓存和外部目录中是否存在当前规格的准确 GGUF。同一仓库已有其它量化时，不会被误判为当前量化已下载。
- 下载完成后再次用 resolveModelFile 校验目标文件，避免把“仓库存在”误判为“当前量化存在”。
- 删除当前模型时对 activeModelKey、所属远程仓库键和当前规格本地键逐一调用 ModelManagerWrapper.remove，并清理当前规格本地目录。由于 GenieX 远程缓存以仓库为单位，删除也会清除该模型系列在本机远程缓存中的其它量化版本；信息页提示文案已说明这一点。
- 模型文件由 GenieX 管理，应用切换模型或量化前先释放旧 wrapper 并清空会话。
- 启动 SDK 初始化和切换规格只检查缓存并显示“加载模型”，不自动加载，避免进程被系统终止后反复进入加载循环。
- 加载前按模型/投影体积和固定余量估算所需内存，并通过 ActivityManager.MemoryInfo 检查 availMem/lowMemory；释放旧 wrapper 后最多等待约 0.9 秒观察 dmabuf 回收，内存不足会直接拒绝加载并保留模型缓存。
- native 模型句柄创建和销毁使用 NonCancellable + Dispatchers.IO；Activity 在加载期间销毁时，若 native 创建随后完成会立即销毁新句柄，防止 5 GiB 级 dmabuf 泄漏。
- 卸载由 isReleasingModel 锁定，并在 destroy 完成后才重新启用加载按钮，避免旧句柄尚未释放时叠加新模型分配。
- SharedPreferences 使用 load_in_progress_model_id 记录加载中状态；进程被系统杀死后，下次启动会提示上次加载中断并保持手动加载。
- AndroidManifest 为 MainActivity 设置 launchMode=singleTask，避免同一任务出现多个 MainActivity 同时持有模型内存。

## 关键配置

- 采样参数位于 MainActivity.kt 的 sendPrompt()。
- 上下文、批大小与线程数位于 MainActivity.kt 的 buildModelConfig()；native 句柄生命周期与内存预检位于 loadModel()、switchToVisionForPendingImage()、unloadModel()。
- 模型列表、仓库 ID、量化规格、期望文件名、本地缓存键与目录位于 ModelCatalog.kt。
- 模型下载源固定为 ModelScope；D 盘脚本仍支持 ModelScope / HuggingFace 两种来源。

## 离线语音输入

- VoiceInputEngine.kt 负责 AudioRecord 16 kHz 单声道 PCM16 采集、Silero VAD 语音段提取和 SenseVoiceSmall int8 识别；模型文件位于应用外部目录 models/voice-input。
- 语音模型按语音模式加载和释放，加载前执行可用内存预检；native 识别器与 VAD 的创建、识别和释放都在 Dispatchers.IO 上执行。
- 松开录音后若识别到有效文字，直接调用 sendPromptInternal(promptOverride) 作为用户消息发送并生成回答；语音模式保持不变，识别结果为空时不发送。
- 语音模式隐藏输入框与发送按钮但保留“＋”图片按钮；生成回答期间允许切回文字模式使用“停止”。

## 安全与稳定性

- AndroidManifest 声明网络、定位、麦克风与 WAKE_LOCK 权限，没有外部存储和相机权限；定位仅用于补充本地天气/地点上下文，语音音频只在内存中处理，不写入文件或上传。
- 本地模型从应用自己的外部文件目录读取，不依赖广泛存储权限。
- 生成中的流式文本只保存在内存；应用退出后清空。
