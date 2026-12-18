package com.modelforphone.qwen35

data class ModelSpec(
    val id: String,
    val displayName: String,
    val remoteModelName: String,
    val localModelKey: String,
    val localFolderName: String,
    val expectedFileName: String,
    val approxSizeLabel: String,
    val quant: String,
    // Keep the mobile KV cache compact so loading and inference leave enough
    // memory for the NPU runtime and the vision projector on mobile devices.
    val contextSize: Int = 2048,
    val maxNewTokens: Int = 2048,
    val scriptModelArg: String,
) {
    val uiName: String
        get() = "$displayName · $quant"

    val selectorLabel: String
        get() = "$uiName · $approxSizeLabel"
}

object ModelCatalog {
    private fun spec(
        id: String,
        displayName: String,
        remoteModelName: String,
        quant: String,
        approxSizeLabel: String,
        scriptModelArg: String,
        localModelKey: String,
        localFolderName: String,
    ): ModelSpec = ModelSpec(
        id = id,
        displayName = displayName,
        remoteModelName = remoteModelName,
        localModelKey = localModelKey,
        localFolderName = localFolderName,
        expectedFileName = "$displayName-$quant.gguf",
        approxSizeLabel = approxSizeLabel,
        quant = quant,
        scriptModelArg = scriptModelArg,
    )

    val qwen35_08b = spec(
        id = "qwen35-0.8b",
        displayName = "Qwen3.5-0.8B",
        remoteModelName = "unsloth/Qwen3.5-0.8B-GGUF",
        quant = "Q4_0",
        approxSizeLabel = "484 MiB",
        scriptModelArg = "0.8B",
        localModelKey = "local/qwen3.5-0.8b-q4_0",
        localFolderName = "models/qwen35-local",
    )

    val qwen35_08b_q4km = spec(
        id = "qwen35-0.8b-q4_k_m",
        displayName = "Qwen3.5-0.8B",
        remoteModelName = "unsloth/Qwen3.5-0.8B-GGUF",
        quant = "Q4_K_M",
        approxSizeLabel = "508 MiB",
        scriptModelArg = "0.8B",
        localModelKey = "local/qwen3.5-0.8b-q4_k_m",
        localFolderName = "models/qwen35-0.8b-q4_k_m",
    )

    val qwen35_08b_q8 = spec(
        id = "qwen35-0.8b-q8_0",
        displayName = "Qwen3.5-0.8B",
        remoteModelName = "unsloth/Qwen3.5-0.8B-GGUF",
        quant = "Q8_0",
        approxSizeLabel = "774 MiB",
        scriptModelArg = "0.8B",
        localModelKey = "local/qwen3.5-0.8b-q8_0",
        localFolderName = "models/qwen35-0.8b-q8_0",
    )

    val qwen35_2b_q4 = spec(
        id = "qwen35-2b-q4_0",
        displayName = "Qwen3.5-2B",
        remoteModelName = "unsloth/Qwen3.5-2B-GGUF",
        quant = "Q4_0",
        approxSizeLabel = "1.13 GiB",
        scriptModelArg = "2B",
        localModelKey = "local/qwen3.5-2b-q4_0",
        localFolderName = "models/qwen35-2b-q4_0",
    )

    val qwen35_2b = spec(
        id = "qwen35-2b-q4_k_m",
        displayName = "Qwen3.5-2B",
        remoteModelName = "unsloth/Qwen3.5-2B-GGUF",
        quant = "Q4_K_M",
        approxSizeLabel = "1.19 GiB",
        scriptModelArg = "2B",
        localModelKey = "local/qwen3.5-2b-q4_k_m",
        localFolderName = "models/qwen35-2b-q4_k_m",
    )

    val qwen35_2b_q8 = spec(
        id = "qwen35-2b-q8_0",
        displayName = "Qwen3.5-2B",
        remoteModelName = "unsloth/Qwen3.5-2B-GGUF",
        quant = "Q8_0",
        approxSizeLabel = "1.87 GiB",
        scriptModelArg = "2B",
        localModelKey = "local/qwen3.5-2b-q8_0",
        localFolderName = "models/qwen35-2b-q8_0",
    )

    val qwen35_4b = spec(
        id = "qwen35-4b",
        displayName = "Qwen3.5-4B",
        remoteModelName = "unsloth/Qwen3.5-4B-GGUF",
        quant = "Q4_0",
        approxSizeLabel = "2.41 GiB",
        scriptModelArg = "4B",
        localModelKey = "local/qwen3.5-4b-q4_0",
        localFolderName = "models/qwen35-4b-local",
    )

    val qwen35_4b_q4km = spec(
        id = "qwen35-4b-q4_k_m",
        displayName = "Qwen3.5-4B",
        remoteModelName = "unsloth/Qwen3.5-4B-GGUF",
        quant = "Q4_K_M",
        approxSizeLabel = "2.55 GiB",
        scriptModelArg = "4B",
        localModelKey = "local/qwen3.5-4b-q4_k_m",
        localFolderName = "models/qwen35-4b-q4_k_m",
    )

    val qwen35_4b_q8 = spec(
        id = "qwen35-4b-q8_0",
        displayName = "Qwen3.5-4B",
        remoteModelName = "unsloth/Qwen3.5-4B-GGUF",
        quant = "Q8_0",
        approxSizeLabel = "4.17 GiB",
        scriptModelArg = "4B",
        localModelKey = "local/qwen3.5-4b-q8_0",
        localFolderName = "models/qwen35-4b-q8_0",
    )

    val all: List<ModelSpec> = listOf(
        qwen35_08b,
        qwen35_08b_q4km,
        qwen35_08b_q8,
        qwen35_2b_q4,
        qwen35_2b,
        qwen35_2b_q8,
        qwen35_4b,
        qwen35_4b_q4km,
        qwen35_4b_q8,
    )
    val defaultSpec: ModelSpec = qwen35_08b

    fun find(id: String?): ModelSpec? = all.firstOrNull { it.id == id }

    fun at(index: Int): ModelSpec = all.getOrElse(index) { defaultSpec }

    fun indexOf(id: String?): Int =
        all.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: 0
}