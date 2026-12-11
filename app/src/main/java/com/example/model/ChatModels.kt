package com.example.model

object AttachmentLimits {
    const val MAX_IMAGES_PER_MESSAGE = 5
    const val MAX_FILE_SIZE_BYTES = 100L * 1024L * 1024L // 100 MiB
    const val MAX_FILE_SIZE_MB = 100
    const val MAX_TEXT_PREVIEW_CHARS = 48_000
    const val MAX_IMAGE_EDGE_PX = 1280
}

data class ChatAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isImage: Boolean,
    val localPath: String
) {
    fun formattedSize(): String = when {
        sizeBytes < 1024L -> "$sizeBytes B"
        sizeBytes < 1024L * 1024L -> "${sizeBytes / 1024L} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
    }
}

data class ChatSession(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val steps: List<AgentStep> = emptyList(),
    val tokenUsage: TokenUsage = TokenUsage()
)

object LanguageDetection {
    private val ARABIC_REGEX = Regex("[\\u0600-\\u06FF]")

    fun containsArabic(text: String): Boolean = ARABIC_REGEX.containsMatchIn(text)
}
