package com.modelforphone.qwen35

import android.app.Activity
import android.app.ActivityManager
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.geniex.sdk.GenieXSdk
import com.geniex.sdk.LlmWrapper
import com.geniex.sdk.ModelManagerWrapper
import com.geniex.sdk.VlmWrapper
import com.geniex.sdk.bean.ChatMessage
import com.geniex.sdk.bean.ComputeUnitValue
import com.geniex.sdk.bean.FileProgress
import com.geniex.sdk.bean.GenerationConfig
import com.geniex.sdk.bean.HubSource
import com.geniex.sdk.bean.LlmApplyChatTemplateOutput
import com.geniex.sdk.bean.LlmCreateInput
import com.geniex.sdk.bean.LlmStreamResult
import com.geniex.sdk.bean.ModelConfig
import com.geniex.sdk.bean.ModelPaths
import com.geniex.sdk.bean.ModelPullInput
import com.geniex.sdk.bean.RuntimeIdValue
import com.geniex.sdk.bean.SamplerConfig
import com.geniex.sdk.bean.VlmChatMessage
import com.geniex.sdk.bean.VlmContent
import com.geniex.sdk.bean.VlmCreateInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var panelHeader: View
    private lateinit var panelControls: View
    private lateinit var tvStatus: TextView
    private lateinit var tvMeta: TextView
    private lateinit var spModel: Spinner
    private lateinit var btnInfo: View
    private lateinit var btnModelAction: View
    private lateinit var tvModelAction: TextView
    private lateinit var pbModelAction: ProgressBar
    private lateinit var etPrompt: EditText
    private lateinit var btnClear: Button
    private lateinit var btnSend: Button
    private lateinit var btnAddImage: ImageButton
    private lateinit var imagePreviewBar: View
    private lateinit var ivPendingImage: ImageView
    private lateinit var btnRemoveImage: ImageButton
    private lateinit var scrollChat: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var emptyState: View
    private var activeAssistantBody: TextView? = null

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val history = mutableListOf<ChatEntry>()

    private var vlm: VlmWrapper? = null
    private var llm: LlmWrapper? = null
    private var sdkReady = false
    private var modelDownloaded = false
    private var modelLoaded = false
    private var busyLoading = false
    private var checkingModel = false
    private var isDownloading = false
    private var isDeletingModel = false
    private var isReleasingModel = false
    private var isGenerating = false
    private var assistantBuffer = ""
    private var downloadJob: Job? = null
    private var transferProgressPercent: Int? = null
    private var generateJob: Job? = null
    private val localModelDirs = mutableMapOf<String, File>()
    private var selectedModel: ModelSpec = ModelCatalog.defaultSpec
    private var loadedModelId: String? = null
    private var activeModelKey = ModelCatalog.defaultSpec.remoteModelName
    private var visionReady = false
    private var isPreparingImage = false
    private var pendingImageFile: File? = null
    private var cameraCaptureFile: File? = null
    private var activeModelFilePath: String? = null
    private var activeVisionProjectionPath: String? = null
    private var activeTokenizerPath: String? = null
    private var activeRuntimeId: String? = null
    private var interruptedModelId: String? = null
    @Volatile
    private var activityDestroyed = false

    private data class ChatEntry(
        val role: String,
        val content: String,
        val imagePath: String? = null,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        selectedModel = ModelCatalog.find(prefs.getString(KEY_SELECTED_MODEL, null)) ?: ModelCatalog.defaultSpec
        activeModelKey = selectedModel.remoteModelName
        interruptedModelId = prefs.getString(KEY_LOAD_IN_PROGRESS_MODEL, null)
        if (!interruptedModelId.isNullOrBlank()) {
            prefs.edit().remove(KEY_LOAD_IN_PROGRESS_MODEL).apply()
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        setContentView(R.layout.activity_main)
        applySystemBarInsets()
        bindViews()
        prepareLocalModelDirs()
        setupSpinners()
        setupListeners()

        tvStatus.text = getString(R.string.status_initial)
        tvMeta.text = "准备 " + selectedModel.uiName + " · 约 " + selectedModel.approxSizeLabel
        refreshUi()
        initSdk()
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            root.fitsSystemWindows = true
            return
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            val imeVisible = insets.isVisible(WindowInsets.Type.ime()) && ime.bottom > 0
            val bottomInset = if (imeVisible) max(ime.bottom, bars.bottom) else bars.bottom
            view.setPadding(bars.left, bars.top, bars.right, bottomInset)
            val topPanelsVisibility = if (imeVisible) View.GONE else View.VISIBLE
            panelHeader.visibility = topPanelsVisibility
            panelControls.visibility = topPanelsVisibility
            if (imeVisible) scrollToBottom()
            insets
        }
        root.requestApplyInsets()
    }

    private fun bindViews() {
        panelHeader = findViewById(R.id.panel_header)
        panelControls = findViewById(R.id.panel_controls)
        tvStatus = findViewById(R.id.tv_status)
        tvMeta = findViewById(R.id.tv_meta)
        spModel = findViewById(R.id.sp_model)
        btnInfo = findViewById(R.id.btn_info)
        btnModelAction = findViewById(R.id.btn_model_action)
        tvModelAction = findViewById(R.id.tv_model_action)
        pbModelAction = findViewById(R.id.pb_model_action)
        etPrompt = findViewById(R.id.et_prompt)
        btnClear = findViewById(R.id.btn_clear)
        btnSend = findViewById(R.id.btn_send)
        btnAddImage = findViewById(R.id.btn_add_image)
        imagePreviewBar = findViewById(R.id.image_preview_bar)
        ivPendingImage = findViewById(R.id.iv_pending_image)
        btnRemoveImage = findViewById(R.id.btn_remove_image)
        scrollChat = findViewById(R.id.scroll_chat)
        chatContainer = findViewById(R.id.chat_container)
        emptyState = findViewById(R.id.empty_state)
    }

    private fun setupSpinners() {
        spModel.adapter = spinnerAdapter(ModelCatalog.all.map { it.selectorLabel })
        spModel.setSelection(ModelCatalog.indexOf(selectedModel.id), false)
        spModel.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val target = ModelCatalog.at(position)
                if (target.id != selectedModel.id) switchModel(target)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun switchModel(target: ModelSpec) {
        if (target.id == selectedModel.id) return
        if (busyLoading || isDownloading || isDeletingModel || isReleasingModel || isGenerating || checkingModel) {
            spModel.setSelection(ModelCatalog.indexOf(selectedModel.id), false)
            return
        }
        releaseModelForSwitch()
        selectedModel = target
        activeModelKey = target.remoteModelName
        modelDownloaded = false
        modelLoaded = false
        loadedModelId = null
        transferProgressPercent = null
        saveSelectedModel(target)
        tvStatus.text = "已切换到 " + target.uiName + "，正在检查模型……"
        tvMeta.text = "正在检测远程缓存与手机本地 GGUF"
        refreshUi()
        checkSelectedModel()
    }

    private fun releaseModelForSwitch() {
        clearPendingImage(deleteFile = true, updateUi = false)
        deleteHistoryImages()
        history.clear()
        assistantBuffer = ""
        renderHistory()
        destroyModelWrappersNow()
        clearActiveModelRuntime()
    }

    private fun saveSelectedModel(spec: ModelSpec) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_MODEL, spec.id)
            .apply()
    }

    private fun spinnerAdapter(items: List<String>): ArrayAdapter<String> =
        ArrayAdapter(this, R.layout.spinner_item, items).also { adapter ->
            adapter.setDropDownViewResource(R.layout.spinner_dropdown_item)
        }

    private fun setupListeners() {
        btnInfo.setOnClickListener { openInfoPage() }
        btnModelAction.setOnClickListener { handleModelAction() }
        btnClear.setOnClickListener { clearConversation() }
        btnSend.setOnClickListener {
            if (isGenerating) stopGeneration() else sendPrompt()
        }
        btnAddImage.setOnClickListener { showAttachmentMenu() }
        btnRemoveImage.setOnClickListener { clearPendingImage(deleteFile = true, updateUi = true) }
        etPrompt.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    refreshUi()
                }
                override fun afterTextChanged(s: Editable?) = Unit
            },
        )
    }

    private fun handleModelAction() {
        if (busyLoading || isDownloading || isDeletingModel || isReleasingModel || checkingModel) return
        when {
            modelLoaded -> unloadModel()
            modelDownloaded -> loadModel()
            hasLocalGgufFiles(selectedModel) -> importLocalModel()
            else -> startDownload()
        }
    }

    private fun initSdk() {
        try {
            GenieXSdk.getInstance().init(
                applicationContext,
                object : GenieXSdk.InitCallback {
                    override fun onSuccess() {
                        runOnUiThread {
                            sdkReady = true
                            refreshUi()
                            checkSelectedModel()
                        }
                    }

                    override fun onFailure(reason: String) {
                        runOnUiThread {
                            sdkReady = false
                            tvStatus.text = "GenieX 初始化失败：$reason"
                            refreshUi()
                        }
                    }
                },
            )
        } catch (t: Throwable) {
            tvStatus.text = "GenieX 原生库加载失败：${t.message ?: t.javaClass.simpleName}"
            refreshUi()
        }
    }

    private fun prepareLocalModelDirs() {
        val root = getExternalFilesDir(null) ?: filesDir
        localModelDirs.clear()
        ModelCatalog.all.forEach { spec ->
            localModelDirs[spec.id] = File(root, spec.localFolderName).apply { mkdirs() }
        }
    }

    private fun localDirFor(spec: ModelSpec): File {
        localModelDirs[spec.id]?.let { return it }
        val root = getExternalFilesDir(null) ?: filesDir
        return File(root, spec.localFolderName).apply {
            mkdirs()
            localModelDirs[spec.id] = this
        }
    }

    private fun localMainGgufFiles(spec: ModelSpec): List<File> =
        localDirFor(spec).listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    file.name.equals(spec.expectedFileName, ignoreCase = true)
            }
            ?.sortedBy { it.name }
            .orEmpty()

    private fun hasLocalGgufFiles(spec: ModelSpec): Boolean = localMainGgufFiles(spec).isNotEmpty()

    private fun resolveModelFile(spec: ModelSpec, paths: ModelPaths): File? {
        val candidates = ArrayList<File>(5)
        paths.model_path.takeIf { it.isNotBlank() }?.let { candidates.add(File(it)) }
        listOfNotNull(
            paths.model_dir.takeIf { it.isNotBlank() }?.let(::File),
            paths.model_path.takeIf { it.isNotBlank() }?.let { File(it).parentFile },
        ).forEach { dir ->
            candidates.add(File(dir, spec.expectedFileName))
            dir.listFiles()
                ?.firstOrNull { it.name.equals(spec.expectedFileName, ignoreCase = true) }
                ?.let { candidates.add(it) }
        }
        return candidates
            .distinctBy { it.absolutePath }
            .firstOrNull { file ->
                file.isFile &&
                    file.length() > 0L &&
                    file.name.equals(spec.expectedFileName, ignoreCase = true)
            }
    }

    private fun inferenceComputeLabel(): String = DEFAULT_COMPUTE_LABEL

    private fun checkSelectedModel() {
        if (checkingModel) return
        val spec = selectedModel
        checkingModel = true
        refreshUi()
        uiScope.launch {
            try {
                val remotePaths = runCatching { ModelManagerWrapper.getPaths(spec.remoteModelName) }.getOrNull()
                val remoteFile = remotePaths?.let { resolveModelFile(spec, it) }
                val importedLocalPaths = runCatching { ModelManagerWrapper.getPaths(spec.localModelKey) }.getOrNull()
                val importedLocalFile = importedLocalPaths?.let { resolveModelFile(spec, it) }
                if (selectedModel.id != spec.id) return@launch
                val cachedOnDevice = remoteFile != null || importedLocalFile != null
                when {
                    remoteFile != null -> {
                        activeModelKey = spec.remoteModelName
                        modelDownloaded = true
                        tvStatus.text = spec.uiName + " 已在设备上，点击“加载模型”开始推理。"
                        tvMeta.text = "等待手动加载 · " + inferenceComputeLabel() + " · " + spec.approxSizeLabel
                    }
                    importedLocalFile != null -> {
                        activeModelKey = spec.localModelKey
                        modelDownloaded = true
                        tvStatus.text = "本地 " + spec.uiName + " 已导入，点击“加载模型”开始离线推理。"
                        tvMeta.text = "等待手动加载 · " + inferenceComputeLabel() + " · 本地 GGUF"
                    }
                    hasLocalGgufFiles(spec) -> {
                        modelDownloaded = false
                        val file = localMainGgufFiles(spec).first()
                        tvStatus.text = "检测到手机内已有 " + spec.uiName + " GGUF，点击“下载模型”完成本地准备。"
                        tvMeta.text = "本地文件 · " + file.name + " · " + formatMiB(file.length())
                    }
                    else -> {
                        modelDownloaded = false
                        tvStatus.text = "未下载 " + spec.uiName + "（约 " + spec.approxSizeLabel + "）。点击“下载模型”开始下载。"
                        tvMeta.text = "未下载 · " + spec.quant + " · " + inferenceComputeLabel()
                    }
                }
                if (cachedOnDevice && interruptedModelId == spec.id) {
                    interruptedModelId = null
                    val available = currentMemoryInfo().availMem
                    tvStatus.text = "上次加载被系统中断（通常是可用内存不足），已停止自动加载。请关闭后台应用后点击“加载模型”重试。"
                    tvMeta.text = "加载保护已启用 · 当前可用内存 " + formatGiB(available)
                }
            } finally {
                checkingModel = false
                refreshUi()
            }
        }
    }

    private fun formatMiB(bytes: Long): String = String.format(Locale.US, "%.1f MiB", bytes / MIB)
    private fun startDownload() {
        if (!sdkReady || modelLoaded || modelDownloaded || isDownloading || isDeletingModel || isReleasingModel || busyLoading || isGenerating || checkingModel) return
        val spec = selectedModel
        val hub = HubSource.MODELSCOPE
        val sourceLabel = DEFAULT_SOURCE_LABEL

        transferProgressPercent = null
        isDownloading = true
        downloadJob = uiScope.launch {
            tvStatus.text = "正在从 " + sourceLabel + " 获取 " + spec.uiName + "（约 " + spec.approxSizeLabel + "）……"
            tvMeta.text = "下载由 GenieX 管理，中断后可续传"
            refreshUi()
            var pullError: String? = null
            try {
                ModelManagerWrapper.pullFlow(
                    ModelPullInput(
                        model_name = spec.remoteModelName,
                        precision = spec.quant,
                        hub = hub,
                    ),
                ).collect { event ->
                    when (event) {
                        is ModelManagerWrapper.PullEvent.Progress ->
                            updateTransferProgress(event.files, "下载 " + spec.uiName)
                        ModelManagerWrapper.PullEvent.Completed -> Unit
                        is ModelManagerWrapper.PullEvent.Error -> {
                            pullError = event.code.toString() + "：" + shortError(event.message)
                            transferProgressPercent = null
                            tvStatus.text =
                                spec.uiName + " 下载失败（" + event.code + "）：" + shortError(event.message) +
                                    "。请点击“下载模型”重试，已下载部分通常会保留用于续传。"
                            tvMeta.text = "等待重试"
                        }
                    }
                }
                if (pullError == null) {
                    val paths = runCatching { ModelManagerWrapper.getPaths(spec.remoteModelName) }.getOrNull()
                    val modelFile = paths?.let { resolveModelFile(spec, it) }
                    if (modelFile != null) {
                        activeModelKey = spec.remoteModelName
                        modelDownloaded = true
                        tvStatus.text = spec.uiName + " 下载完成，点击“加载模型”开始端侧推理。"
                        tvMeta.text = "已就绪 · " + spec.approxSizeLabel + " · " + sourceLabel + " 缓存"
                    } else {
                        modelDownloaded = false
                        tvStatus.text = spec.uiName + " 下载结束，但未找到 " + spec.expectedFileName + "，请重试或选择其他量化版本。"
                        tvMeta.text = "模型文件未就绪"
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                tvStatus.text = spec.uiName + " 下载异常：" + shortError(t.message ?: t.javaClass.simpleName)
                tvMeta.text = "等待重试"
            } finally {
                transferProgressPercent = null
                isDownloading = false
                downloadJob = null
                refreshUi()
            }
        }
        refreshUi()
    }

    private fun importLocalModel() {
        if (!sdkReady || modelLoaded || modelDownloaded || isDownloading || isDeletingModel || busyLoading || isGenerating || checkingModel) return
        val spec = selectedModel
        val dir = localDirFor(spec)
        if (!hasLocalGgufFiles(spec)) {
            tvStatus.text = "未发现 " + spec.uiName + " 本地 GGUF 文件。请先运行 scripts\\push-model.ps1 -Model " + spec.scriptModelArg + " -Quant " + spec.quant + " 推送模型。"
            tvMeta.text = dir.absolutePath
            refreshUi()
            return
        }

        transferProgressPercent = null
        isDownloading = true
        downloadJob = uiScope.launch {
            tvStatus.text = "正在准备 " + spec.uiName + " 本地 GGUF（导入 GenieX 缓存）……"
            tvMeta.text = dir.absolutePath
            refreshUi()
            var importError: String? = null
            try {
                ModelManagerWrapper.pullFlow(
                    ModelPullInput(
                        model_name = spec.localModelKey,
                        precision = spec.quant,
                        hub = HubSource.LOCALFS,
                        local_path = dir.absolutePath,
                    ),
                ).collect { event ->
                    when (event) {
                        is ModelManagerWrapper.PullEvent.Progress ->
                            updateTransferProgress(event.files, "准备 " + spec.uiName)
                        ModelManagerWrapper.PullEvent.Completed -> Unit
                        is ModelManagerWrapper.PullEvent.Error -> {
                            importError = event.code.toString() + "：" + shortError(event.message)
                            transferProgressPercent = null
                            tvStatus.text = spec.uiName + " 本地准备失败（" + event.code + "）：" + shortError(event.message)
                            tvMeta.text = "等待重试"
                        }
                    }
                }
                if (importError == null) {
                    val paths = runCatching { ModelManagerWrapper.getPaths(spec.localModelKey) }.getOrNull()
                    val modelFile = paths?.let { resolveModelFile(spec, it) }
                    if (modelFile != null) {
                        activeModelKey = spec.localModelKey
                        modelDownloaded = true
                        tvStatus.text = spec.uiName + " 本地模型准备完成，点击“加载模型”开始离线推理。"
                        tvMeta.text = "已就绪 · " + spec.approxSizeLabel + " · 本地 GGUF"
                    } else {
                        modelDownloaded = false
                        tvStatus.text = spec.uiName + " 本地准备结束，但未找到 " + spec.expectedFileName + "。"
                        tvMeta.text = "请确认推送的文件名与所选量化版本一致"
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                tvStatus.text = spec.uiName + " 本地准备异常：" + shortError(t.message ?: t.javaClass.simpleName)
                tvMeta.text = "等待重试"
            } finally {
                transferProgressPercent = null
                isDownloading = false
                downloadJob = null
                refreshUi()
            }
        }
        refreshUi()
    }

    private fun updateTransferProgress(files: List<FileProgress>, action: String) {
        val known = files.filter { it.total_bytes > 0L }
        val total = known.sumOf { it.total_bytes }
        val transferred = known.sumOf { it.downloaded_bytes.coerceIn(0L, it.total_bytes) }
        val current = files.lastOrNull()?.file_name.orEmpty()

        if (total > 0L) {
            val fraction = (transferred.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
            val percent = (fraction * 100.0).toInt()
            transferProgressPercent = percent
            tvStatus.text = String.format(
                Locale.US,
                "正在%s %.1f / %.1f MiB（%d%%）\n%s",
                action,
                transferred / MIB,
                total / MIB,
                percent,
                current,
            )
        } else {
            transferProgressPercent = null
            tvStatus.text = String.format(Locale.US, "正在%s…… 已处理 %.1f MiB", action, transferred / MIB)
        }
        refreshUi()
    }

    private fun resolveMmprojPath(paths: ModelPaths): String? {
        val explicit = paths.mmproj_path
        if (!explicit.isNullOrBlank() && File(explicit).isFile) return explicit
        val dirs = linkedSetOf<String>()
        paths.model_dir.orEmpty().takeIf { it.isNotBlank() }?.let(dirs::add)
        File(paths.model_path).parent?.let(dirs::add)
        for (dir in dirs) {
            val folder = File(dir)
            val preferred = File(folder, "mmproj-F16.gguf")
            if (preferred.isFile) return preferred.absolutePath
            val found = folder.listFiles()
                ?.filter { it.isFile && it.name.startsWith("mmproj", ignoreCase = true) && it.extension.equals("gguf", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?.firstOrNull()
            if (found != null) return found.absolutePath
        }
        return null
    }

    private data class NativeModelWrappers(
        val vlm: VlmWrapper?,
        val llm: LlmWrapper?,
    )

    private fun takeModelWrappers(): NativeModelWrappers {
        val active = NativeModelWrappers(vlm, llm)
        vlm = null
        llm = null
        modelLoaded = false
        visionReady = false
        loadedModelId = null
        return active
    }

    private fun destroyWrappersBlocking(active: NativeModelWrappers) {
        if (active.vlm == null && active.llm == null) return
        val vlmCode = runCatching { active.vlm?.destroy() }.getOrNull()
        val llmCode = runCatching { active.llm?.destroy() }.getOrNull()
        if (vlmCode != null && vlmCode != 0) Log.w(TAG, "Vlm.destroy returned " + vlmCode)
        if (llmCode != null && llmCode != 0) Log.w(TAG, "Llm.destroy returned " + llmCode)
    }

    private suspend fun destroyWrappersOnIo(active: NativeModelWrappers) {
        if (active.vlm == null && active.llm == null) return
        withContext(NonCancellable + Dispatchers.IO) {
            destroyWrappersBlocking(active)
        }
    }

    private fun destroyModelWrappersNow() {
        destroyWrappersBlocking(takeModelWrappers())
    }

    private fun clearActiveModelRuntime() {
        activeModelFilePath = null
        activeVisionProjectionPath = null
        activeTokenizerPath = null
        activeRuntimeId = null
    }

    private fun currentMemoryInfo(): ActivityManager.MemoryInfo {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
    }

    private fun estimateRequiredMemory(
        modelBytes: Long,
        mmprojBytes: Long = 0L,
        vision: Boolean = false,
    ): Long {
        val model = modelBytes.coerceAtLeast(0L)
        val projector = if (vision) mmprojBytes.coerceAtLeast(0L) else 0L
        val computeOverhead = max(
            if (vision) 768L * MIB_BYTES else 512L * MIB_BYTES,
            (model * if (vision) 1.0 / 3.0 else 0.25).toLong(),
        )
        val safetyMargin = if (vision) 512L * MIB_BYTES else 384L * MIB_BYTES
        return model + projector + computeOverhead + safetyMargin
    }

    private fun memoryRequirementError(requiredBytes: Long): String? {
        val info = currentMemoryInfo()
        Log.i(TAG, "memory check required=" + formatGiB(requiredBytes) + " available=" + formatGiB(info.availMem) + " low=" + info.lowMemory)
        if (!info.lowMemory && info.availMem >= requiredBytes) return null
        return String.format(
            Locale.US,
            "可用内存不足（需要约 %.1f GiB，当前可用 %.1f GiB）",
            requiredBytes / GIB,
            info.availMem.coerceAtLeast(0L) / GIB,
        )
    }

    private fun formatGiB(bytes: Long): String =
        String.format(Locale.US, "%.1f GiB", bytes.coerceAtLeast(0L) / GIB)

    private suspend fun waitForMemoryHeadroom(requiredBytes: Long): String? {
        var error = memoryRequirementError(requiredBytes)
        if (error == null) return null
        repeat(3) {
            delay(300)
            withContext(Dispatchers.IO) { System.gc() }
            error = memoryRequirementError(requiredBytes)
            if (error == null) return null
        }
        return error
    }

    private fun markLoadInProgress(spec: ModelSpec) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_LOAD_IN_PROGRESS_MODEL, spec.id)
            .commit()
    }

    private fun clearLoadInProgress() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .remove(KEY_LOAD_IN_PROGRESS_MODEL)
            .commit()
    }

    private fun buildModelConfig(spec: ModelSpec): ModelConfig = ModelConfig(
        nCtx = spec.contextSize,
        nThreads = 8,
        nThreadsBatch = 8,
        nBatch = 512,
        nUBatch = 256,
        nSeqMax = 1,
        nGpuLayers = -1,
    )

    private fun isMemoryFailure(error: Throwable): Boolean {
        val text = (error.message ?: error.javaClass.simpleName).lowercase(Locale.US)
        return error is OutOfMemoryError ||
            text.contains("out of memory") ||
            text.contains("memory") ||
            text.contains("alloc") ||
            text.contains("oom")
    }

    private suspend fun buildTextWrapper(
        spec: ModelSpec,
        modelPath: String,
        tokenizerPath: String?,
        runtimeId: String,
    ): Result<LlmWrapper> {
        val input = LlmCreateInput(
            model_path = modelPath,
            tokenizer_path = tokenizerPath,
            config = buildModelConfig(spec),
            runtime_id = runtimeId,
            compute_unit = ComputeUnitValue.NPU.value ?: "npu",
        )
        return withContext(NonCancellable + Dispatchers.IO) {
            val result = LlmWrapper.builder().llmCreateInput(input).build()
            val wrapper = result.getOrNull()
            if (wrapper != null && activityDestroyed) {
                runCatching { wrapper.destroy() }
                Result.failure<LlmWrapper>(IOException("应用已退出，模型加载已取消"))
            } else {
                result
            }
        }
    }

    private suspend fun buildVisionWrapper(
        spec: ModelSpec,
        modelPath: String,
        mmprojPath: String,
        runtimeId: String,
    ): Result<VlmWrapper> {
        val input = VlmCreateInput(
            model_path = modelPath,
            mmproj_path = mmprojPath,
            config = buildModelConfig(spec),
            runtime_id = runtimeId,
            compute_unit = ComputeUnitValue.NPU.value ?: "npu",
        )
        return withContext(NonCancellable + Dispatchers.IO) {
            val result = VlmWrapper.builder().vlmCreateInput(input).build()
            val wrapper = result.getOrNull()
            if (wrapper != null && activityDestroyed) {
                runCatching { wrapper.destroy() }
                Result.failure<VlmWrapper>(IOException("应用已退出，模型加载已取消"))
            } else {
                result
            }
        }
    }

    private fun loadModel() {
        if (!sdkReady || !modelDownloaded || modelLoaded || busyLoading || isDownloading ||
            isDeletingModel || isReleasingModel || checkingModel) return
        val spec = selectedModel
        val modelKey = activeModelKey
        val computeLabel = inferenceComputeLabel()
        busyLoading = true
        refreshUi()

        uiScope.launch {
            tvStatus.text = "正在加载 " + spec.uiName + " 到 " + computeLabel + "……"
            tvMeta.text = "正在释放旧会话并检查可用内存"
            try {
                val previous = takeModelWrappers()
                if (previous.vlm != null || previous.llm != null) {
                    destroyWrappersOnIo(previous)
                }
                withContext(Dispatchers.IO) { System.gc() }

                val paths = ModelManagerWrapper.getPaths(modelKey)
                if (paths == null) {
                    modelDownloaded = false
                    tvStatus.text = "找不到 " + spec.uiName + " 的模型文件，请重新下载或导入。"
                    tvMeta.text = "模型路径不可用"
                    return@launch
                }
                val modelFile = resolveModelFile(spec, paths)
                if (modelFile == null) {
                    modelDownloaded = false
                    tvStatus.text = "找不到 " + spec.uiName + " 对应的模型文件 " + spec.expectedFileName + "，请重新下载或导入。"
                    tvMeta.text = "当前量化版本尚未就绪"
                    return@launch
                }
                val mmprojPath = resolveMmprojPath(paths)?.takeIf { File(it).isFile && File(it).length() > 0L }

                val required = estimateRequiredMemory(modelFile.length(), vision = false)
                val memoryError = waitForMemoryHeadroom(required)
                if (memoryError != null) {
                    tvStatus.text = spec.uiName + " 未加载：" + memoryError + "。请关闭后台应用或选择更低量化版本。"
                    tvMeta.text = "已阻止启动加载，避免被系统终止"
                    return@launch
                }

                activeModelFilePath = modelFile.absolutePath
                activeVisionProjectionPath = mmprojPath
                activeTokenizerPath = paths.tokenizer_path
                activeRuntimeId = paths.runtime_id.ifBlank {
                    RuntimeIdValue.LLAMA_CPP.value ?: "llama_cpp"
                }
                markLoadInProgress(spec)
                tvStatus.text = "正在加载 " + spec.uiName + " 文本模型到 " + computeLabel + "……"
                tvMeta.text = "NPU · " + spec.quant + " · 上下文 " + spec.contextSize + " · 内存保护已启用"

                val result = buildTextWrapper(
                    spec = spec,
                    modelPath = modelFile.absolutePath,
                    tokenizerPath = paths.tokenizer_path,
                    runtimeId = activeRuntimeId ?: (RuntimeIdValue.LLAMA_CPP.value ?: "llama_cpp"),
                )
                val wrapper = result.getOrNull()
                val error = result.exceptionOrNull()
                if (wrapper != null) {
                    llm = wrapper
                    vlm = null
                    modelLoaded = true
                    visionReady = false
                    loadedModelId = spec.id
                    clearLoadInProgress()
                    clearPendingImage(deleteFile = true, updateUi = false)
                    deleteHistoryImages()
                    history.clear()
                    renderHistory()
                    tvStatus.text = spec.uiName + " 文本模型已加载 · " + computeLabel +
                        if (!mmprojPath.isNullOrBlank()) {
                            "（选择图片时再加载识图投影）"
                        } else {
                            "（未找到视觉投影，识图不可用）"
                        }
                    tvMeta.text = spec.uiName + " · " + computeLabel + " · 上下文 " + spec.contextSize
                } else {
                    clearLoadInProgress()
                    modelLoaded = false
                    visionReady = false
                    loadedModelId = null
                    tvStatus.text = spec.uiName + " 加载失败：" + shortError(error?.message ?: "未知错误")
                    tvMeta.text = if (error != null && isMemoryFailure(error)) {
                        "可用内存不足，请关闭后台应用后重试"
                    } else {
                        "请关闭其他后台应用后重试，或选择更低量化版本"
                    }
                }
            } catch (ce: CancellationException) {
                clearLoadInProgress()
                throw ce
            } catch (t: Throwable) {
                clearLoadInProgress()
                modelLoaded = false
                visionReady = false
                loadedModelId = null
                tvStatus.text = spec.uiName + " 加载异常：" + shortError(t.message ?: t.javaClass.simpleName)
                tvMeta.text = "请关闭其他后台应用后重试，或选择更低量化版本"
            } finally {
                busyLoading = false
                refreshUi()
            }
        }
    }

    private fun unloadModel() {
        if (!modelLoaded || busyLoading || isDownloading || isDeletingModel || isReleasingModel || isGenerating) return
        val previous = takeModelWrappers()
        clearPendingImage(deleteFile = true, updateUi = false)
        deleteHistoryImages()
        history.clear()
        assistantBuffer = ""
        renderHistory()
        clearActiveModelRuntime()
        clearLoadInProgress()
        isReleasingModel = true
        tvStatus.text = "正在卸载 " + selectedModel.uiName + " 并释放 NPU 内存……"
        tvMeta.text = "等待 native 模型句柄完全销毁"
        refreshUi()
        uiScope.launch {
            try {
                destroyWrappersOnIo(previous)
                withContext(NonCancellable + Dispatchers.IO) { System.gc() }
            } finally {
                if (!activityDestroyed) {
                    isReleasingModel = false
                    tvStatus.text = selectedModel.uiName + " 已卸载，可点击“加载模型”重新加载。"
                    tvMeta.text = "已就绪 · 当前选择 " + selectedModel.uiName + " · " + selectedModel.approxSizeLabel
                    refreshUi()
                }
            }
        }
    }

    private fun switchToVisionForPendingImage() {
        if (busyLoading || isDownloading || isDeletingModel || isReleasingModel ||
            isGenerating || checkingModel || isPreparingImage) return
        if (vlm != null && visionReady) return
        val spec = selectedModel
        val modelPath = activeModelFilePath
        val mmprojPath = activeVisionProjectionPath
        if (modelPath.isNullOrBlank() || mmprojPath.isNullOrBlank()) {
            tvStatus.text = "当前模型未找到视觉投影文件 mmproj-F16.gguf，仍可继续文字对话。"
            tvMeta.text = "识图不可用 · 文本模型保持加载"
            refreshUi()
            return
        }
        val modelFile = File(modelPath)
        val mmprojFile = File(mmprojPath)
        if (!modelFile.isFile || !mmprojFile.isFile) {
            tvStatus.text = "视觉模型文件不完整，当前无法识图；可移除图片后继续文字对话。"
            tvMeta.text = "请重新下载模型或补齐 " + mmprojFile.name
            refreshUi()
            return
        }

        val required = estimateRequiredMemory(modelFile.length(), mmprojFile.length(), vision = true)

        val runtimeId = activeRuntimeId ?: (RuntimeIdValue.LLAMA_CPP.value ?: "llama_cpp")
        val tokenizerPath = activeTokenizerPath
        busyLoading = true
        tvStatus.text = "正在为识图加载视觉投影……"
        tvMeta.text = "先释放文本模型，再加载视觉模型 · " + formatMiB(mmprojFile.length())
        refreshUi()

        uiScope.launch {
            var markerCleared = false
            var visionLoaded = false
            try {
                destroyWrappersOnIo(takeModelWrappers())
                withContext(Dispatchers.IO) { System.gc() }
                markLoadInProgress(spec)

                val retryError = waitForMemoryHeadroom(required)
                if (retryError != null) {
                    if (activityDestroyed) return@launch
                    val restored = buildTextWrapper(spec, modelPath, tokenizerPath, runtimeId)
                    val wrapper = restored.getOrNull()
                    if (wrapper != null) {
                        llm = wrapper
                        modelLoaded = true
                        visionReady = false
                        loadedModelId = spec.id
                        tvStatus.text = "识图模型未加载：" + retryError + "。已恢复文字模型，可移除图片后继续对话。"
                        tvMeta.text = spec.uiName + " · " + inferenceComputeLabel() + " · 文本模式"
                    } else {
                        modelLoaded = false
                        tvStatus.text = "识图模型未加载：" + retryError + "，文字模型恢复也失败，请重新点击“加载模型”。"
                        tvMeta.text = "请关闭后台应用后重试"
                    }
                    return@launch
                }

                tvStatus.text = "正在加载 " + spec.uiName + " 视觉模型到 " + inferenceComputeLabel() + "……"
                tvMeta.text = "NPU · 视觉投影 " + formatMiB(mmprojFile.length()) + " · 内存保护已启用"
                val result = buildVisionWrapper(spec, modelPath, mmprojPath, runtimeId)
                val wrapper = result.getOrNull()
                val error = result.exceptionOrNull()
                if (activityDestroyed) return@launch
                if (wrapper != null) {
                    vlm = wrapper
                    llm = null
                    modelLoaded = true
                    visionReady = true
                    loadedModelId = spec.id
                    visionLoaded = true
                    tvStatus.text = "识图模型已加载，可输入问题后发送；留空将自动识图。"
                    tvMeta.text = spec.uiName + " · " + inferenceComputeLabel() + " · 视觉模型 · 上下文 " + spec.contextSize
                } else {
                    val restored = buildTextWrapper(spec, modelPath, tokenizerPath, runtimeId)
                    val textWrapper = restored.getOrNull()
                    val detail = shortError(error?.message ?: error?.javaClass?.simpleName ?: "未知错误")
                    if (textWrapper != null) {
                        llm = textWrapper
                        modelLoaded = true
                        visionReady = false
                        loadedModelId = spec.id
                        tvStatus.text = "识图模型加载失败：" + detail + "。已恢复文字模型，可移除图片后继续对话。"
                        tvMeta.text = spec.uiName + " · " + inferenceComputeLabel() + " · 文本模式"
                    } else {
                        modelLoaded = false
                        visionReady = false
                        loadedModelId = null
                        tvStatus.text = "识图模型加载失败：" + detail + "，请重新点击“加载模型”。"
                        tvMeta.text = "请关闭后台应用后重试"
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val detail = shortError(t.message ?: t.javaClass.simpleName)
                if (!visionLoaded && !activityDestroyed) {
                    val restored = buildTextWrapper(spec, modelPath, tokenizerPath, runtimeId)
                    val textWrapper = restored.getOrNull()
                    if (textWrapper != null) {
                        llm = textWrapper
                        modelLoaded = true
                        visionReady = false
                        loadedModelId = spec.id
                        tvStatus.text = "识图模型加载异常：" + detail + "。已恢复文字模型。"
                        tvMeta.text = spec.uiName + " · " + inferenceComputeLabel() + " · 文本模式"
                    } else {
                        modelLoaded = false
                        visionReady = false
                        loadedModelId = null
                        tvStatus.text = "识图模型加载异常：" + detail
                        tvMeta.text = "请重新点击“加载模型”"
                    }
                }
            } finally {
                if (!markerCleared) {
                    clearLoadInProgress()
                    markerCleared = true
                }
                if (activityDestroyed) {
                    destroyModelWrappersNow()
                } else {
                    busyLoading = false
                    refreshUi()
                }
            }
        }
    }

    private fun deleteSelectedModel(expectedModelId: String?) {
        if (expectedModelId != null && expectedModelId != selectedModel.id) return
        val spec = selectedModel
        val blocked = !sdkReady || !modelDownloaded || busyLoading || isDownloading ||
            isDeletingModel || isReleasingModel || isGenerating || checkingModel || isPreparingImage
        if (blocked) {
            tvStatus.text = "当前模型正在使用中，暂时无法删除，请稍后重试。"
            tvMeta.text = "未删除任何模型文件"
            refreshUi()
            return
        }

        val modelKeys = listOf(activeModelKey, spec.remoteModelName, spec.localModelKey).distinct()
        val localDir = localDirFor(spec)
        destroyModelWrappersNow()
        clearActiveModelRuntime()
        clearLoadInProgress()
        clearPendingImage(deleteFile = true, updateUi = false)
        deleteHistoryImages()
        history.clear()
        assistantBuffer = ""
        renderHistory()

        isDeletingModel = true
        tvStatus.text = "正在删除 " + spec.uiName + " 的本机模型缓存……"
        tvMeta.text = "删除同系列远程量化缓存与当前量化本地 GGUF"
        refreshUi()

        uiScope.launch {
            var removedFromSdk = true
            var removeError: String? = null
            var localCleanupError: String? = null
            try {
                for (key in modelKeys) {
                    val code = ModelManagerWrapper.remove(key)
                    val remaining = runCatching { ModelManagerWrapper.getPaths(key) }.getOrNull()
                    if (code != 0 && remaining != null) {
                        removedFromSdk = false
                        val detail = key + " 返回码 " + code
                        removeError = if (removeError == null) detail else removeError + "；" + detail
                    }
                }
                if (removedFromSdk) {
                    runCatching {
                        localDir.listFiles()?.forEach { it.deleteRecursively() }
                        localDir.mkdirs()
                    }.onFailure { error ->
                        localCleanupError = shortError(error.message ?: error.javaClass.simpleName)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                removedFromSdk = false
                removeError = shortError(t.message ?: t.javaClass.simpleName)
            } finally {
                isDeletingModel = false
            }

            if (removedFromSdk) {
                modelDownloaded = false
                modelLoaded = false
                loadedModelId = null
                activeModelKey = spec.remoteModelName
                transferProgressPercent = null
                if (localCleanupError == null) {
                    tvStatus.text = spec.uiName + " 已从本机删除，点击“下载模型”可重新获取。"
                    tvMeta.text = "本机模型缓存已清空 · 当前选择 " + spec.uiName
                } else {
                    tvStatus.text = spec.uiName + " 缓存已删除，但本地文件清理失败：" + localCleanupError
                    tvMeta.text = "可重新打开应用后再检查本地文件"
                }
            } else {
                tvStatus.text = spec.uiName + " 删除失败：" + (removeError ?: "未知错误")
                tvMeta.text = "模型文件仍保留，可点击“加载模型”重新使用"
            }
            refreshUi()
        }
    }

    @Suppress("DEPRECATION")
    private fun openInfoPage() {
        val spec = selectedModel
        val state = when {
            modelLoaded && loadedModelId == spec.id -> "已加载"
            modelDownloaded -> "已下载，等待加载"
            else -> "未下载"
        }
        val source = when {
            modelDownloaded && activeModelKey == spec.localModelKey -> "本地 GGUF（D 盘离线缓存）"
            modelDownloaded -> "ModelScope（远程下载）"
            hasLocalGgufFiles(spec) -> "本地 GGUF（等待准备）"
            else -> "ModelScope（远程下载）"
        }
        val deletable = modelDownloaded && !busyLoading && !isDownloading && !isDeletingModel &&
            !isReleasingModel && !isGenerating && !checkingModel && !isPreparingImage
        startActivityForResult(
            Intent(this, InfoActivity::class.java).apply {
                putExtra(EXTRA_MODEL_STATE, state)
                putExtra(EXTRA_MODEL_ID, spec.id)
                putExtra(EXTRA_MODEL_CACHED, modelDownloaded)
                putExtra(EXTRA_MODEL_DELETABLE, deletable)
                putExtra(EXTRA_MODEL, spec.uiName)
                putExtra(EXTRA_MODEL_DETAILS, "GGUF · " + spec.quant + "（约 " + spec.approxSizeLabel + "）")
                putExtra(EXTRA_COMPUTE, inferenceComputeLabel())
                putExtra(EXTRA_SOURCE, source)
            },
            REQUEST_MODEL_INFO,
        )
    }

    private fun buildVlmRequestMessages(currentImagePath: String?): Array<VlmChatMessage> {
        val entries = if (currentImagePath != null) {
            listOfNotNull(history.lastOrNull())
        } else {
            val lastImageIndex = history.indexOfLast { it.imagePath != null }
            if (lastImageIndex >= 0) {
                history.subList(lastImageIndex, history.size).toList()
            } else {
                history.toList()
            }
        }
        return entries.map { entry ->
            val contents = ArrayList<VlmContent>(2)
            entry.imagePath?.let { contents.add(VlmContent("image", it)) }
            if (entry.content.isNotBlank()) contents.add(VlmContent("text", entry.content))
            VlmChatMessage(role = entry.role, contents = contents)
        }.toTypedArray()
    }

    private fun createSampler(template: LlmApplyChatTemplateOutput): SamplerConfig =
        SamplerConfig(
            temperature = 1.0f,
            topP = 1.0f,
            topK = 20,
            minP = 0.0f,
            repetitionPenalty = 1.0f,
            presencePenalty = 2.0f,
            chatTemplateGrammar = template.chatTemplateGrammar,
        )

    private fun sendPrompt() {
        if (!modelLoaded || isGenerating || busyLoading || isDownloading || checkingModel || isPreparingImage) return
        val activeVlm = vlm
        val activeLlm = llm
        if (activeVlm == null && activeLlm == null) return

        val pendingImage = pendingImageFile
        if (pendingImage != null && (activeVlm == null || !visionReady)) {
            tvStatus.text = "识图模型尚未加载成功；可移除图片后继续文字对话，或关闭后台应用后重新添加图片。"
            tvMeta.text = "文本模型保持可用 · 识图需要视觉投影"
            refreshUi()
            return
        }
        if (pendingImage != null && !pendingImage.isFile) {
            clearPendingImage(deleteFile = false, updateUi = true)
            tvStatus.text = "待发送图片已失效，请重新选择。"
            refreshUi()
            return
        }

        val modelSpec = selectedModel
        val rawPrompt = etPrompt.text?.toString()?.trim().orEmpty()
        if (rawPrompt.isEmpty() && pendingImage == null) return
        val prompt = rawPrompt.ifEmpty { getString(R.string.image_default_prompt) }
        val imagePath = pendingImage?.absolutePath

        etPrompt.setText("")
        if (pendingImage != null) {
            clearPendingImage(deleteFile = false, updateUi = false)
        }
        hideKeyboard()
        history.add(ChatEntry(role = "user", content = prompt, imagePath = imagePath))
        assistantBuffer = ""
        isGenerating = true
        renderHistory()
        showPendingBubble()
        tvStatus.text = if (imagePath != null) "正在识别图片并生成回答……" else "正在生成回答……"
        tvMeta.text = "正在计算首字延迟"
        refreshUi()

        generateJob = uiScope.launch {
            try {
                val flow = if (activeVlm != null) {
                    val vlmMessages = buildVlmRequestMessages(imagePath)
                    activeVlm.reset()
                    val template = activeVlm.applyChatTemplate(vlmMessages, null, false).getOrElse { throw it }
                    val hasImage = history.any { it.imagePath != null }
                    val baseConfig = GenerationConfig(
                        maxTokens = if (hasImage) modelSpec.maxNewTokens.coerceAtMost(MAX_IMAGE_NEW_TOKENS) else modelSpec.maxNewTokens,
                        samplerConfig = createSampler(template),
                    )
                    activeVlm.generateStreamFlow(
                        prompt = template.formattedText,
                        config = activeVlm.injectMediaPathsToConfig(vlmMessages, baseConfig),
                    )
                } else {
                    val textWrapper = activeLlm ?: throw IllegalStateException("文本模型未加载")
                    val chatMessages = history.map { ChatMessage(role = it.role, content = it.content) }.toTypedArray()
                    val template = textWrapper.applyChatTemplate(chatMessages, null, false).getOrElse { throw it }
                    val generationConfig = GenerationConfig(
                        maxTokens = modelSpec.maxNewTokens,
                        samplerConfig = createSampler(template),
                    )
                    textWrapper.generateStreamFlow(
                        prompt = template.formattedText,
                        config = generationConfig,
                    )
                }
                flow.collect { result ->
                    when (result) {
                        is LlmStreamResult.Token -> {
                            assistantBuffer += result.text
                            updateStreamingBubble(assistantBuffer)
                            scrollToBottom()
                        }
                        is LlmStreamResult.Completed -> {
                            val profile = result.profile
                            commitAssistant()
                            isGenerating = false
                            tvStatus.text = "回答完成 · " + modelSpec.uiName + " · " + inferenceComputeLabel()
                            tvMeta.text = String.format(
                                Locale.US,
                                "解码 %.2f tok/s · 首字 %.0f ms · 预填充 %.1f tok/s · %d tokens · %s",
                                profile.decodingSpeed,
                                profile.ttftMs,
                                profile.prefillSpeed,
                                profile.generatedTokens,
                                profile.stopReason,
                            )
                            refreshUi()
                        }
                        is LlmStreamResult.Error -> failGeneration(result.throwable)
                    }
                }
            } catch (ce: CancellationException) {
                if (isGenerating) {
                    commitAssistant()
                    isGenerating = false
                    refreshUi()
                }
                throw ce
            } catch (t: Throwable) {
                failGeneration(t)
            }
        }
    }

    private fun commitAssistant() {
        val text = assistantBuffer.trim()
        if (text.isNotEmpty()) {
            history.add(ChatEntry(role = "assistant", content = text))
        } else {
            if (history.lastOrNull()?.role == "user") {
                history.removeLastOrNull()?.imagePath?.let { File(it).delete() }
            }
        }
        assistantBuffer = ""
        renderHistory()
    }

    private fun failGeneration(error: Throwable) {
        if (!isGenerating) return
        val partial = assistantBuffer.trim()
        if (partial.isNotEmpty()) {
            history.add(ChatEntry(role = "assistant", content = partial))
        } else if (history.lastOrNull()?.role == "user") {
            history.removeLastOrNull()?.imagePath?.let { File(it).delete() }
        }
        assistantBuffer = ""
        isGenerating = false
        renderHistory()
        tvStatus.text = "生成失败：${shortError(error.message ?: error.javaClass.simpleName)}"
        tvMeta.text = "请重新加载模型后重试"
        refreshUi()
    }

    private fun stopGeneration() {
        if (!isGenerating) return
        val activeVlm = vlm
        val activeLlm = llm
        if (activeVlm == null && activeLlm == null) return
        tvStatus.text = "正在停止生成……"
        uiScope.launch {
            if (activeVlm != null) {
                runCatching { activeVlm.stopStream() }
            } else {
                runCatching { activeLlm?.stopStream() }
            }
            delay(3500)
            if (isGenerating) {
                generateJob?.cancel()
                commitAssistant()
                isGenerating = false
                tvStatus.text = "已停止生成"
                tvMeta.text = inferenceComputeLabel() + " · 模型保持加载"
                refreshUi()
            }
        }
    }

    private fun clearConversation() {
        if (isGenerating) return
        deleteHistoryImages()
        history.clear()
        assistantBuffer = ""
        activeAssistantBody = null
        renderHistory()
        tvMeta.text = if (modelLoaded) "对话已清空 · " + selectedModel.uiName + " · " + inferenceComputeLabel() else "等待加载模型"
        val activeVlm = vlm
        val activeLlm = llm
        uiScope.launch {
            if (activeVlm != null) {
                runCatching { activeVlm.reset() }
            } else if (activeLlm != null) {
                runCatching { activeLlm.reset() }
            }
        }
    }

    private fun renderHistory() {
        chatContainer.removeAllViews()
        activeAssistantBody = null
        emptyState.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE
        for (message in history) {
            addChatBubble(message.content, message.role == "user", message.imagePath)
        }
        scrollToBottom()
    }

    private fun showPendingBubble() {
        emptyState.visibility = View.GONE
        val bubble = addChatBubble(getString(R.string.pending_text), false)
        bubble.setTextColor(getResources().getColor(R.color.text_secondary, theme))
        activeAssistantBody = bubble
        scrollToBottom()
    }

    private fun updateStreamingBubble(text: String) {
        val bubble = activeAssistantBody ?: return
        if (bubble.currentTextColor != getResources().getColor(R.color.text_primary, theme)) {
            bubble.setTextColor(getResources().getColor(R.color.text_primary, theme))
        }
        bubble.text = text
    }

    private fun addChatBubble(text: String, isUser: Boolean, imagePath: String? = null): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(10)
            }
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        if (!isUser) {
            val label = TextView(this).apply {
                this.text = getString(R.string.assistant_name)
                textSize = 11f
                setTextColor(getResources().getColor(R.color.brand, theme))
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(5), 0, dp(5), dp(4))
            }
            wrapper.addView(label)
        }

        val bubble: TextView
        if (imagePath != null) {
            val bubbleBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_assistant)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            val imageView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(190), dp(142)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(6)
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.drawable.bg_chat_image)
                clipToOutline = true
                contentDescription = getString(R.string.chat_image_desc)
            }
            bindImageThumbnail(imageView, File(imagePath), 640)
            bubbleBox.addView(imageView)

            bubble = TextView(this).apply {
                this.text = text
                textSize = 15f
                setLineSpacing(0f, 1.18f)
                includeFontPadding = false
                gravity = Gravity.START
                setTextColor(if (isUser) Color.WHITE else getResources().getColor(R.color.text_primary, theme))
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(dp(7), dp(4), dp(7), dp(5))
                maxWidth = ((resources.displayMetrics.widthPixels * 0.76f).toInt() - dp(16)).coerceAtLeast(dp(140))
            }
            bubbleBox.addView(bubble, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            wrapper.addView(bubbleBox, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        } else {
            bubble = TextView(this).apply {
                this.text = text
                textSize = 15f
                setLineSpacing(0f, 1.18f)
                includeFontPadding = false
                setTextIsSelectable(true)
                if (isUser) {
                    setTextColor(Color.WHITE)
                    setBackgroundResource(R.drawable.bg_bubble_user)
                } else {
                    setTextColor(getResources().getColor(R.color.text_primary, theme))
                    setBackgroundResource(R.drawable.bg_bubble_assistant)
                }
                setPadding(dp(15), dp(11), dp(15), dp(11))
                maxWidth = (resources.displayMetrics.widthPixels * 0.76f).toInt()
            }
            wrapper.addView(bubble)
        }

        row.addView(wrapper)
        chatContainer.addView(row)
        return bubble
    }

    private fun scrollToBottom() {
        if (!::scrollChat.isInitialized) return
        scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
    }

    private fun refreshUi() {
        val busy = busyLoading || isDownloading || isDeletingModel || isReleasingModel || isGenerating || checkingModel || isPreparingImage
        btnInfo.isEnabled = !isDeletingModel && !isReleasingModel
        btnModelAction.isEnabled = sdkReady && !busy
        btnClear.isEnabled = history.isNotEmpty() && !isGenerating
        btnSend.isEnabled = isGenerating || (modelLoaded && !busy && (etPrompt.text?.isNotBlank() == true || pendingImageFile != null))
        btnAddImage.isEnabled = modelLoaded && !busy
        btnRemoveImage.isEnabled = pendingImageFile != null && !busy
        imagePreviewBar.visibility = if (pendingImageFile != null) View.VISIBLE else View.GONE
        spModel.isEnabled = !busy
        etPrompt.isEnabled = !busy
        etPrompt.setHint(
            when {
                !modelLoaded -> R.string.input_hint_locked
                pendingImageFile != null -> R.string.input_hint_image
                else -> R.string.input_hint
            },
        )

        if (isGenerating) {
            btnSend.text = getString(R.string.stop)
            btnSend.setBackgroundResource(R.drawable.bg_button_danger)
            btnSend.setTextColor(getResources().getColor(R.color.danger, theme))
        } else {
            btnSend.text = getString(R.string.send)
            btnSend.setBackgroundResource(R.drawable.bg_button_primary)
            btnSend.setTextColor(Color.WHITE)
        }

        when {
            checkingModel -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_loading)
                tvModelAction.setText(R.string.checking_model)
                tvModelAction.setTextColor(Color.WHITE)
                pbModelAction.isIndeterminate = true
                pbModelAction.visibility = View.VISIBLE
            }
            isDownloading -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_loading)
                tvModelAction.setTextColor(Color.WHITE)
                val percent = transferProgressPercent
                if (percent != null) {
                    tvModelAction.text = getString(R.string.downloading_model_progress, percent.coerceIn(0, 100))
                    pbModelAction.isIndeterminate = false
                    pbModelAction.progress = percent.coerceIn(0, 100)
                } else {
                    tvModelAction.setText(R.string.downloading_model)
                    pbModelAction.isIndeterminate = true
                }
                pbModelAction.visibility = View.VISIBLE
            }
            isDeletingModel -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_loading)
                tvModelAction.setText(R.string.deleting_model)
                tvModelAction.setTextColor(Color.WHITE)
                pbModelAction.isIndeterminate = true
                pbModelAction.visibility = View.VISIBLE
            }
            isReleasingModel -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_loading)
                tvModelAction.setText(R.string.unloading_model)
                tvModelAction.setTextColor(Color.WHITE)
                pbModelAction.isIndeterminate = true
                pbModelAction.visibility = View.VISIBLE
            }
            busyLoading -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_loading)
                tvModelAction.setText(R.string.loading_model)
                tvModelAction.setTextColor(Color.WHITE)
                pbModelAction.isIndeterminate = true
                pbModelAction.visibility = View.VISIBLE
            }
            modelLoaded -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_neutral)
                tvModelAction.setText(R.string.unload_model)
                tvModelAction.setTextColor(getResources().getColor(R.color.text_primary, theme))
                pbModelAction.visibility = View.GONE
                pbModelAction.isIndeterminate = false
            }
            modelDownloaded -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_primary)
                tvModelAction.setText(R.string.load_model)
                tvModelAction.setTextColor(Color.WHITE)
                pbModelAction.visibility = View.GONE
                pbModelAction.isIndeterminate = false
            }
            else -> {
                btnModelAction.setBackgroundResource(R.drawable.bg_button_primary)
                tvModelAction.setText(R.string.download)
                tvModelAction.setTextColor(Color.WHITE)
                pbModelAction.visibility = View.GONE
                pbModelAction.isIndeterminate = false
            }
        }
        btnModelAction.contentDescription = tvModelAction.text
    }

    private fun showAttachmentMenu() {
        if (!modelLoaded || busyLoading || isDownloading || isDeletingModel || isReleasingModel ||
            isGenerating || checkingModel || isPreparingImage) return
        if (vlm == null && activeVisionProjectionPath.isNullOrBlank()) {
            tvStatus.text = "当前模型未找到视觉投影文件 mmproj-F16.gguf，仍可继续文字对话。"
            tvMeta.text = "重新下载包含视觉投影的模型后可识图"
            refreshUi()
            return
        }
        hideKeyboard()
        val dialog = Dialog(this, R.style.Theme_QwenMobile_BottomSheet)
        val content = layoutInflater.inflate(R.layout.dialog_attachment_menu, null)
        content.findViewById<View>(R.id.option_camera).setOnClickListener {
            dialog.dismiss()
            launchCamera()
        }
        content.findViewById<View>(R.id.option_gallery).setOnClickListener {
            dialog.dismiss()
            launchGallery()
        }
        content.findViewById<View>(R.id.btn_cancel).setOnClickListener { dialog.dismiss() }
        dialog.setContentView(content)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            setGravity(Gravity.BOTTOM)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            val params = attributes
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.gravity = Gravity.BOTTOM
            params.dimAmount = 0.42f
            attributes = params
        }
        dialog.show()
    }

    @Suppress("DEPRECATION")
    private fun launchCamera() {
        val (file, uri) = CaptureFileProvider.createCapture(this)
        cameraCaptureFile = file
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            clipData = ClipData.newRawUri("capture", uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_TAKE_PHOTO)
        } catch (t: Throwable) {
            cameraCaptureFile = null
            file.delete()
            tvStatus.text = if (t is ActivityNotFoundException) {
                "未找到可用的相机应用。"
            } else {
                "无法启动相机：" + shortError(t.message ?: t.javaClass.simpleName)
            }
            tvMeta.text = "请确认手机相机可用后重试"
            refreshUi()
        }
    }

    @Suppress("DEPRECATION")
    private fun launchGallery() {
        fun open(intent: Intent) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivityForResult(intent, REQUEST_PICK_IMAGE)
        }
        val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent(MediaStore.ACTION_PICK_IMAGES).apply { type = "image/*" }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
        }
        try {
            open(primary)
        } catch (t: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    open(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        },
                    )
                    return
                } catch (_: Throwable) {
                }
            }
            tvStatus.text = if (t is ActivityNotFoundException) {
                "未找到可用的图库应用。"
            } else {
                "无法打开图库：" + shortError(t.message ?: t.javaClass.simpleName)
            }
            tvMeta.text = "请确认系统图库可用后重试"
            refreshUi()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_TAKE_PHOTO -> {
                val file = cameraCaptureFile
                cameraCaptureFile = null
                if (resultCode == RESULT_OK && file != null && file.isFile && file.length() > 0L) {
                    prepareCapturedImage(file)
                } else {
                    file?.delete()
                    if (resultCode == RESULT_OK) {
                        tvStatus.text = "拍照未返回有效图片，请重试。"
                        tvMeta.text = "未获取到照片文件"
                        refreshUi()
                    }
                }
            }
            REQUEST_PICK_IMAGE -> {
                if (resultCode == RESULT_OK) {
                    val uri = data?.data
                    if (uri != null) {
                        preparePickedImage(uri)
                    } else {
                        tvStatus.text = "未获取到所选图片，请重试。"
                        tvMeta.text = "图片选择已取消或结果无效"
                        refreshUi()
                    }
                }
            }
            REQUEST_MODEL_INFO -> {
                if (resultCode == RESULT_OK && data?.getBooleanExtra(EXTRA_DELETE_MODEL, false) == true) {
                    deleteSelectedModel(data.getStringExtra(EXTRA_MODEL_ID))
                }
            }
        }
    }

    private fun preparePickedImage(uri: Uri) {
        if (isPreparingImage) return
        isPreparingImage = true
        refreshUi()
        tvStatus.text = "正在处理所选图片……"
        tvMeta.text = "正在压缩并准备视觉输入"
        uiScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) { prepareImageUriToCache(uri) }
                if (isFinishing || isDestroyed) {
                    prepared.delete()
                } else {
                    isPreparingImage = false
                    attachPendingImage(prepared)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                showImagePrepareError(t)
            } finally {
                isPreparingImage = false
                refreshUi()
            }
        }
    }

    private fun prepareCapturedImage(source: File) {
        if (isPreparingImage) {
            source.delete()
            return
        }
        isPreparingImage = true
        refreshUi()
        tvStatus.text = "正在处理拍摄的图片……"
        tvMeta.text = "正在压缩并准备视觉输入"
        uiScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) {
                    try {
                        prepareImageFileToCache(source)
                    } finally {
                        source.delete()
                    }
                }
                if (isFinishing || isDestroyed) {
                    prepared.delete()
                } else {
                    isPreparingImage = false
                    attachPendingImage(prepared)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                showImagePrepareError(t)
            } finally {
                isPreparingImage = false
                refreshUi()
            }
        }
    }

    private fun showImagePrepareError(error: Throwable) {
        tvStatus.text = "图片处理失败：" + shortError(error.message ?: error.javaClass.simpleName)
        tvMeta.text = "请重新选择图片或拍照"
        refreshUi()
    }

    private fun prepareImageUriToCache(uri: Uri): File {
        val tempDir = File(cacheDir, "vision_tmp").apply { mkdirs() }
        val tempFile = File(tempDir, "import_" + System.currentTimeMillis() + ".img")
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException("无法读取所选图片")
            input.use { source ->
                FileOutputStream(tempFile).use { target ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_IMAGE_INPUT_BYTES) {
                            throw IOException("图片文件过大，请选择 64 MiB 以内的图片")
                        }
                        target.write(buffer, 0, read)
                    }
                }
            }
            if (tempFile.length() <= 0L) throw IOException("所选图片为空")
            return prepareImageFileToCache(tempFile)
        } finally {
            tempFile.delete()
            if (tempDir.listFiles()?.isEmpty() == true) tempDir.delete()
        }
    }

    private fun prepareImageFileToCache(source: File): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("无法解码图片")

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_DECODE_DIM) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(source.absolutePath, options) ?: throw IOException("无法解码图片")

        val orientation = runCatching {
            ExifInterface(source.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        val oriented = if (!matrix.isIdentity) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val longest = max(oriented.width, oriented.height)
        val scaled = if (longest > MAX_VISION_IMAGE_DIM) {
            val ratio = MAX_VISION_IMAGE_DIM.toFloat() / longest.toFloat()
            val width = max(1, (oriented.width * ratio).roundToInt())
            val height = max(1, (oriented.height * ratio).roundToInt())
            Bitmap.createScaledBitmap(oriented, width, height, true).also {
                if (it !== oriented) oriented.recycle()
            }
        } else {
            oriented
        }

        val outputBitmap = if (scaled.hasAlpha()) {
            Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(scaled, 0f, 0f, null)
            }
        } else {
            scaled
        }

        val outputDir = File(cacheDir, VISION_IMAGE_DIR).apply { mkdirs() }
        val outputFile = File(outputDir, "image_" + System.currentTimeMillis() + ".jpg")
        try {
            FileOutputStream(outputFile).use { stream ->
                if (!outputBitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) {
                    throw IOException("图片压缩失败")
                }
            }
        } catch (t: Throwable) {
            outputFile.delete()
            throw t
        } finally {
            if (outputBitmap !== scaled) outputBitmap.recycle()
            scaled.recycle()
        }
        return outputFile
    }

    private fun attachPendingImage(file: File) {
        val previous = pendingImageFile
        if (previous != null && previous.absolutePath != file.absolutePath) previous.delete()
        pendingImageFile = file
        ivPendingImage.setImageDrawable(null)
        bindImageThumbnail(ivPendingImage, file, 256)
        tvStatus.text = "图片已添加，可输入问题后发送；留空将自动识图。"
        tvMeta.text = "视觉输入就绪 · " + String.format(Locale.US, "%.0f KB", file.length() / 1024.0)
        refreshUi()
        if (vlm == null) {
            if (activeVisionProjectionPath.isNullOrBlank()) {
                tvStatus.text = "当前模型未找到视觉投影文件；可移除图片后继续文字对话。"
                tvMeta.text = "识图不可用 · 文本模型保持加载"
                refreshUi()
            } else {
                switchToVisionForPendingImage()
            }
        }
    }

    private fun clearPendingImage(deleteFile: Boolean, updateUi: Boolean) {
        val current = pendingImageFile
        pendingImageFile = null
        if (deleteFile) current?.delete()
        if (::ivPendingImage.isInitialized) {
            ivPendingImage.setImageDrawable(null)
        }
        if (::imagePreviewBar.isInitialized) {
            imagePreviewBar.visibility = View.GONE
        }
        if (updateUi && ::btnRemoveImage.isInitialized) {
            refreshUi()
        }
    }

    private fun deleteHistoryImages() {
        history.mapNotNull { it.imagePath }.distinct().forEach { File(it).delete() }
    }

    private fun bindImageThumbnail(imageView: ImageView, file: File, maxPx: Int) {
        uiScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decodeScaledBitmap(file, maxPx) }
            if (bitmap != null) {
                if (!isFinishing && !isDestroyed && imageView.parent != null) {
                    imageView.setImageBitmap(bitmap)
                } else {
                    bitmap.recycle()
                }
            }
        }
    }

    private fun decodeScaledBitmap(file: File, maxPx: Int): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxPx) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etPrompt.windowToken, 0)
    }

    private fun shortError(message: String): String {
        val oneLine = message.replace('\n', ' ').trim()
        return if (oneLine.length > 220) oneLine.take(220) + "…" else oneLine
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        activityDestroyed = true
        generateJob?.cancel()
        downloadJob?.cancel()
        destroyModelWrappersNow()
        clearActiveModelRuntime()
        clearLoadInProgress()
        uiScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EdgeAI"
        private const val MIB = 1024.0 * 1024.0
        private const val MIB_BYTES = 1024L * 1024L
        private const val GIB = 1024.0 * 1024.0 * 1024.0
        private const val DEFAULT_COMPUTE_LABEL = "Hexagon NPU"
        private const val DEFAULT_SOURCE_LABEL = "ModelScope"
        private const val PREFS_NAME = "qwen_model_prefs"
        private const val KEY_SELECTED_MODEL = "selected_model_id"
        private const val KEY_LOAD_IN_PROGRESS_MODEL = "load_in_progress_model_id"
        private const val MAX_IMAGE_NEW_TOKENS = 1024
        private const val MAX_VISION_IMAGE_DIM = 1280
        private const val MAX_DECODE_DIM = 2048
        private const val MAX_IMAGE_INPUT_BYTES = 64L * 1024L * 1024L
        private const val VISION_IMAGE_DIR = "vision_images"
        private const val REQUEST_TAKE_PHOTO = 4101
        private const val REQUEST_PICK_IMAGE = 4102
        private const val REQUEST_MODEL_INFO = 4103

        const val EXTRA_MODEL_STATE = "model_state"
        const val EXTRA_MODEL_ID = "model_id"
        const val EXTRA_MODEL_CACHED = "model_cached"
        const val EXTRA_MODEL_DELETABLE = "model_deletable"
        const val EXTRA_DELETE_MODEL = "delete_model"
        const val EXTRA_MODEL = "model_name"
        const val EXTRA_MODEL_DETAILS = "model_details"
        const val EXTRA_COMPUTE = "compute"
        const val EXTRA_SOURCE = "source"
    }
}