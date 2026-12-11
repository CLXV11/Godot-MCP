package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.model.AttachmentLimits
import com.example.model.ChatAttachment
import com.example.ui.i18n.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

data class StagedAttachmentsResult(
    val added: List<ChatAttachment>,
    val warningMessage: String?
)

object AttachmentProcessor {

    private val TEXT_EXTENSIONS = setOf(
        "gd", "gdshader", "shader", "tscn", "tres", "godot", "import", "cfg", "ini",
        "json", "txt", "md", "log", "xml", "yaml", "yml", "csv", "toml",
        "kt", "java", "py", "cs", "cpp", "c", "h", "hpp", "js", "ts", "html", "css", "sh"
    )

    suspend fun stageUris(
        context: Context,
        uris: List<Uri>,
        expectImagesOnly: Boolean,
        existingAttachments: List<ChatAttachment>,
        strings: AppStrings
    ): StagedAttachmentsResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext StagedAttachmentsResult(emptyList(), null)

        val resolver = context.contentResolver
        val attachmentsDir = File(context.filesDir, "attachments").apply { mkdirs() }
        val existingPaths = existingAttachments.map { it.localPath }.toHashSet()
        var currentImageCount = existingAttachments.count { it.isImage }

        val added = mutableListOf<ChatAttachment>()
        val warnings = mutableListOf<String>()

        for (uri in uris) {
            val meta = queryUriMetadata(context, uri)
            val mime = meta.mimeType.ifBlank {
                if (expectImagesOnly) "image/jpeg" else "application/octet-stream"
            }
            val isImage = expectImagesOnly || mime.startsWith("image/", ignoreCase = true)

            if (isImage && currentImageCount >= AttachmentLimits.MAX_IMAGES_PER_MESSAGE) {
                warnings.add(strings.maxImagesWarning(AttachmentLimits.MAX_IMAGES_PER_MESSAGE))
                continue
            }

            if (meta.declaredSize > AttachmentLimits.MAX_FILE_SIZE_BYTES) {
                warnings.add(
                    strings.maxFileSizeWarning(meta.displayName, AttachmentLimits.MAX_FILE_SIZE_MB)
                )
                continue
            }

            val id = UUID.randomUUID().toString()
            val safeFileName = sanitizeFileName(meta.displayName)
            val destFile = File(attachmentsDir, "${id}_$safeFileName")

            val copiedBytes = try {
                resolver.openInputStream(uri)?.use { input ->
                    copyBounded(input, destFile, AttachmentLimits.MAX_FILE_SIZE_BYTES)
                } ?: -2L
            } catch (_: Exception) {
                destFile.delete()
                -2L
            }

            when {
                copiedBytes == -1L -> {
                    destFile.delete()
                    warnings.add(
                        strings.maxFileSizeWarning(meta.displayName, AttachmentLimits.MAX_FILE_SIZE_MB)
                    )
                }
                copiedBytes < 0L -> {
                    destFile.delete()
                    warnings.add(strings.attachmentReadError(meta.displayName))
                }
                else -> {
                    if (destFile.absolutePath in existingPaths) {
                        destFile.delete()
                        continue
                    }
                    if (isImage) {
                        currentImageCount++
                    }
                    added.add(
                        ChatAttachment(
                            id = id,
                            name = meta.displayName,
                            mimeType = mime,
                            sizeBytes = copiedBytes,
                            isImage = isImage,
                            localPath = destFile.absolutePath
                        )
                    )
                }
            }
        }

        StagedAttachmentsResult(
            added = added,
            warningMessage = warnings.distinct().joinToString("\n").ifBlank { null }
        )
    }

    private fun copyBounded(
        input: java.io.InputStream,
        destFile: File,
        maxBytes: Long
    ): Long {
        var total = 0L
        val buffer = ByteArray(16 * 1024)
        FileOutputStream(destFile).use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    return -1L
                }
                output.write(buffer, 0, read)
            }
        }
        return total
    }

    private data class UriMetadata(
        val displayName: String,
        val declaredSize: Long,
        val mimeType: String
    )

    private fun queryUriMetadata(context: Context, uri: Uri): UriMetadata {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri).orEmpty()
        var name: String? = null
        var size = -1L

        runCatching {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }

        val fallbackName = name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: if (mimeType.startsWith("image/")) "image.jpg" else "attachment.bin"

        return UriMetadata(
            displayName = fallbackName,
            declaredSize = size,
            mimeType = mimeType
        )
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.takeLast(64).ifBlank { "file.bin" }
    }

    fun decodeSampledBitmap(path: String, maxEdgePx: Int = 360): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val rawMax = maxOf(bounds.outWidth, bounds.outHeight)
        if (rawMax <= 0) return null

        var sample = 1
        while (rawMax / sample > maxEdgePx * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
        val curMax = maxOf(rawBitmap.width, rawBitmap.height)
        if (curMax <= maxEdgePx) return rawBitmap

        val scale = maxEdgePx.toFloat() / curMax.toFloat()
        val dstW = (rawBitmap.width * scale).toInt().coerceAtLeast(1)
        val dstH = (rawBitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(rawBitmap, dstW, dstH, true)
        if (scaled != rawBitmap) rawBitmap.recycle()
        return scaled
    }

    fun encodeImageBase64Jpeg(
        path: String,
        maxEdgePx: Int = AttachmentLimits.MAX_IMAGE_EDGE_PX,
        quality: Int = 85
    ): String? {
        val bmp = decodeSampledBitmap(path, maxEdgePx) ?: return null
        return try {
            val stream = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        } finally {
            bmp.recycle()
        }
    }

    fun readSmallBinaryBytes(path: String, maxBytes: Long = 12L * 1024L * 1024L): ByteArray? {
        val file = File(path)
        if (!file.exists() || file.length() > maxBytes) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun buildFilesPromptContext(attachments: List<ChatAttachment>): String {
        val fileAttachments = attachments.filter { !it.isImage }
        if (fileAttachments.isEmpty()) return ""

        return buildString {
            appendLine()
            appendLine("[Attached Files Context]")
            for (att in fileAttachments) {
                appendLine("- File: ${att.name} (${att.mimeType}, ${att.formattedSize()})")
                val file = File(att.localPath)
                if (!file.exists()) {
                    appendLine("  Status: file unavailable on disk")
                    continue
                }
                val ext = att.name.substringAfterLast('.', "").lowercase()
                val isText = att.mimeType.startsWith("text/", ignoreCase = true) ||
                    att.mimeType.contains("json", ignoreCase = true) ||
                    att.mimeType.contains("xml", ignoreCase = true) ||
                    ext in TEXT_EXTENSIONS

                when {
                    isText -> {
                        val content = readBoundedText(file, AttachmentLimits.MAX_TEXT_PREVIEW_CHARS)
                        appendLine("  Content:")
                        appendLine("```")
                        appendLine(content)
                        appendLine("```")
                    }
                    ext == "zip" || att.mimeType.contains("zip", ignoreCase = true) -> {
                        val entries = listZipEntries(file, maxEntries = 80)
                        appendLine("  ZIP archive entries (${entries.size}${if (entries.size >= 80) "+" else ""}):")
                        entries.forEach { appendLine("    * $it") }
                    }
                    else -> {
                        appendLine("  Binary file attached locally (${att.formattedSize()}, type=${att.mimeType}).")
                    }
                }
            }
        }
    }

    private fun readBoundedText(file: File, maxChars: Int): String {
        val sb = StringBuilder()
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            val buf = CharArray(4096)
            var total = 0
            while (total < maxChars) {
                val read = reader.read(buf, 0, minOf(buf.size, maxChars - total))
                if (read < 0) break
                sb.append(buf, 0, read)
                total += read
            }
            if (reader.read() >= 0) {
                sb.append("\n...[truncated beyond $maxChars chars]")
            }
        }
        return sb.toString()
    }

    private fun listZipEntries(file: File, maxEntries: Int): List<String> = runCatching {
        val list = mutableListOf<String>()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (list.size < maxEntries) {
                val entry = zip.nextEntry ?: break
                list.add("${entry.name} (${entry.size}B)")
                zip.closeEntry()
            }
        }
        list
    }.getOrDefault(emptyList())

    fun cleanupUnreferencedFiles(context: Context, referencedPaths: Set<String>) {
        val dir = File(context.filesDir, "attachments")
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.absolutePath !in referencedPaths) {
                file.delete()
            }
        }
    }
}
