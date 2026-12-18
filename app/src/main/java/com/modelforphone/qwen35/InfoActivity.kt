package com.modelforphone.qwen35

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class InfoActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
        setContentView(R.layout.activity_info)
        applySystemBarInsets()

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener { finish() }
        val container = findViewById<LinearLayout>(R.id.info_content)

        val modelState = intent.getStringExtra(MainActivity.EXTRA_MODEL_STATE) ?: "未下载"
        val modelId = intent.getStringExtra(MainActivity.EXTRA_MODEL_ID) ?: ModelCatalog.defaultSpec.id
        val selectedSpec = ModelCatalog.find(modelId) ?: ModelCatalog.defaultSpec
        val modelCached = intent.getBooleanExtra(MainActivity.EXTRA_MODEL_CACHED, false)
        val modelDeletable = modelCached && intent.getBooleanExtra(MainActivity.EXTRA_MODEL_DELETABLE, false)
        val modelName = intent.getStringExtra(MainActivity.EXTRA_MODEL) ?: ModelCatalog.defaultSpec.uiName
        val modelDetails = intent.getStringExtra(MainActivity.EXTRA_MODEL_DETAILS)
            ?: ("GGUF · " + ModelCatalog.defaultSpec.quant + "（约 " + ModelCatalog.defaultSpec.approxSizeLabel + "）")
        val compute = intent.getStringExtra(MainActivity.EXTRA_COMPUTE) ?: "Hexagon NPU"
        val source = intent.getStringExtra(MainActivity.EXTRA_SOURCE) ?: "ModelScope"

        val statusCard = addSection(
            container,
            getString(R.string.info_status_title),
            listOf(
                getString(R.string.info_model_state) to modelState,
                getString(R.string.info_model) to modelName,
                getString(R.string.info_compute) to compute,
                getString(R.string.info_source) to source,
                getString(R.string.info_runtime) to "GenieX 0.13.0 · llama.cpp",
            ),
            highlightFirst = true,
        )
        if (modelCached) {
            addDeleteModelControl(statusCard, modelId, modelName, modelDeletable)
        }

        addSection(
            container,
            getString(R.string.info_software_title),
            listOf(
                getString(R.string.info_app_version) to appVersionName(),
                getString(R.string.info_geniex_sdk) to "com.qualcomm.qti:geniex-android 0.13.0",
                getString(R.string.info_model_format) to modelDetails,
                getString(R.string.info_context_length) to (selectedSpec.contextSize.toString() + " tokens"),
                getString(R.string.info_max_output) to (selectedSpec.maxNewTokens.toString() + " tokens"),
            ),
        )

        addSection(
            container,
            getString(R.string.info_device_title),
            listOf(
                getString(R.string.info_device_name) to deviceMarketName(),
                getString(R.string.info_device_model) to Build.MODEL,
                getString(R.string.info_device_codename) to Build.DEVICE,
                getString(R.string.info_manufacturer) to Build.MANUFACTURER,
                getString(R.string.info_soc) to socName(),
                getString(R.string.info_cpu_cores) to Runtime.getRuntime().availableProcessors().toString(),
                getString(R.string.info_abi) to Build.SUPPORTED_ABIS.joinToString(", "),
            ),
        )

        addSection(
            container,
            getString(R.string.info_platform_title),
            listOf(
                getString(R.string.info_os_version) to "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）",
                getString(R.string.info_os_build) to Build.DISPLAY,
                getString(R.string.info_security_patch) to (Build.VERSION.SECURITY_PATCH ?: "未知"),
                getString(R.string.info_kernel) to (System.getProperty("os.version") ?: "未知"),
                getString(R.string.info_resolution) to screenResolution(),
                getString(R.string.info_memory) to memorySummary(),
                getString(R.string.info_storage) to storageSummary(),
            ),
        )
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            root.fitsSystemWindows = true
            return
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        root.requestApplyInsets()
    }

    private fun addSection(
        container: LinearLayout,
        title: String,
        rows: List<Pair<String, String>>,
        highlightFirst: Boolean = false,
    ): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = getDrawable(R.drawable.bg_card)
            elevation = dp(2).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(12)
            }
        }
        val heading = TextView(this).apply {
            text = title
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.text_primary))
        }
        card.addView(heading)
        card.addView(divider(top = dp(9), bottom = dp(3)))

        rows.forEachIndexed { index, (label, value) ->
            card.addView(infoRow(label, value, highlightFirst && index == 0))
            if (index < rows.lastIndex) {
                card.addView(divider(top = 0, bottom = 0))
            }
        }
        container.addView(card)
        return card
    }

    private fun addDeleteModelControl(
        card: LinearLayout,
        modelId: String,
        modelName: String,
        deletable: Boolean,
    ) {
        card.addView(divider(top = dp(6), bottom = 0))
        val button = Button(this).apply {
            text = getString(if (deletable) R.string.delete_downloaded_model else R.string.delete_model_busy)
            textSize = 13f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            gravity = Gravity.CENTER
            stateListAnimator = null
            background = getDrawable(R.drawable.bg_button_danger)
            setTextColor(color(R.color.danger))
            isEnabled = deletable
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44),
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(6)
            }
            if (deletable) {
                setOnClickListener { confirmDeleteModel(modelId, modelName) }
            }
        }
        card.addView(button)
    }

    private fun confirmDeleteModel(modelId: String, modelName: String) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_model_dialog_title, modelName))
            .setMessage(R.string.delete_model_dialog_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete_model_confirm) { _, _ ->
                setResult(
                    RESULT_OK,
                    Intent().apply {
                        putExtra(MainActivity.EXTRA_DELETE_MODEL, true)
                        putExtra(MainActivity.EXTRA_MODEL_ID, modelId)
                    },
                )
                finish()
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(color(R.color.danger))
        }
        dialog.show()
    }

    private fun infoRow(label: String, value: String, highlight: Boolean): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val labelView = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.38f)
        }
        val valueView = TextView(this).apply {
            text = value
            textSize = if (highlight) 13.5f else 13f
            if (highlight) typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(if (highlight) R.color.brand_dark else R.color.text_primary))
            gravity = Gravity.END
            setLineSpacing(0f, 1.12f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.62f)
        }
        row.addView(labelView)
        row.addView(valueView)
        return row
    }

    private fun divider(top: Int, bottom: Int): View =
        View(this).apply {
            setBackgroundColor(color(R.color.outline_soft))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1).coerceAtLeast(1),
            ).apply {
                topMargin = top
                bottomMargin = bottom
            }
        }

    private fun appVersionName(): String =
        runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0"
        }.getOrNull() ?: "0.1.0"

    private fun deviceMarketName(): String {
        val reported = MARKET_NAME_PROPERTIES.firstNotNullOfOrNull { systemProperty(it) }
        if (reported != null) return reported

        val manufacturer = Build.MANUFACTURER.trim()
        val model = Build.MODEL.trim()
        return when {
            manufacturer.isEmpty() && model.isEmpty() -> "未知"
            manufacturer.isEmpty() -> model
            model.isEmpty() -> manufacturer
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }
    }

    private fun socName(): String {
        val model = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runtimeValue(Build.SOC_MODEL) else null,
            runtimeValue(Build.HARDWARE),
        ).firstOrNull() ?: return "未知"

        val manufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runtimeValue(Build.SOC_MANUFACTURER)
        } else {
            null
        }
        return if (manufacturer != null && !model.startsWith(manufacturer, ignoreCase = true)) {
            "$manufacturer $model"
        } else {
            model
        }
    }

    private fun runtimeValue(value: String?): String? =
        value?.trim()?.takeUnless { it.isEmpty() || it.equals(Build.UNKNOWN, ignoreCase = true) }

    private fun screenResolution(): String {
        val density = resources.displayMetrics.densityDpi
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            return "${bounds.width()} × ${bounds.height()} · ${density} dpi"
        }
        val metrics = resources.displayMetrics
        return "${metrics.widthPixels} × ${metrics.heightPixels} · ${density} dpi"
    }

    private fun memorySummary(): String {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        val totalGb = info.totalMem.toDouble() / GIB
        val availableGb = info.availMem.toDouble() / GIB
        return String.format(Locale.US, "%.1f GB（当前可用 %.1f GB）", totalGb, availableGb)
    }

    private fun storageSummary(): String {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.blockCountLong * stat.blockSizeLong
        val available = stat.availableBlocksLong * stat.blockSizeLong
        return String.format(
            Locale.US,
            "%.0f GB（可用 %.0f GB）",
            total / GIB,
            available / GIB,
        )
    }

    private fun systemProperty(key: String): String? =
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val getter = clazz.getMethod("get", String::class.java)
            (getter.invoke(null, key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    private fun color(resourceId: Int): Int = resources.getColor(resourceId, theme)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val GIB = 1024.0 * 1024.0 * 1024.0
        private val MARKET_NAME_PROPERTIES = listOf(
            "ro.product.marketname",
            "ro.product.vendor.marketname",
            "ro.product.system.marketname",
            "ro.product.product.marketname",
            "ro.product.odm.marketname",
            "ro.config.marketing_name",
        )
    }
}