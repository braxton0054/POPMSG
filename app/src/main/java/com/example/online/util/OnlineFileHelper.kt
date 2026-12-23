package com.example.online.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

data class ValidatedFileMeta(
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long
)

/**
 * Validates, confines, saves, and opens P2P transferred files strictly within app-private local storage.
 * Enforces path-traversal confinement and file type/size limits.
 */
object OnlineFileHelper {
    const val MAX_FILE_SIZE_BYTES = 100L * 1024L * 1024L // 100 MB cap per P2P transfer
    const val CHUNK_SIZE_BYTES = 16 * 1024 // 16 KB encrypted chunks (safe for WebRTC SCTP)

    private val ALLOWED_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp",
        "mp4", "mkv", "mov", "webm", "3gp",
        "mp3", "wav", "m4a", "ogg", "aac", "flac", "opus",
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "txt", "csv", "json", "zip"
    )

    private val ALLOWED_MIME_PREFIXES = listOf(
        "image/", "video/", "audio/", "text/plain", "text/csv",
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.",
        "application/vnd.ms-",
        "application/zip",
        "application/x-zip-compressed"
    )

    fun getTransfersDir(context: Context): File =
        File(context.filesDir, "online_transfers").apply { mkdirs() }

    fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .replace(Regex("\\.{2,}"), ".")
            .trim('.', '_')
        return cleaned.ifEmpty { "file_${System.currentTimeMillis()}" }.take(80)
    }

    /**
     * Strictly resolves a target file inside `online_transfers/` and rejects any path traversal escape.
     */
    fun resolveSafeLocalFile(context: Context, fileId: String, rawFileName: String): File {
        val baseDir = getTransfersDir(context).canonicalFile
        val safeId = fileId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(40).ifEmpty { "f" }
        val safeName = sanitizeFileName(rawFileName)
        val candidate = File(baseDir, "${safeId}_${safeName}").canonicalFile
        val boundary = baseDir.path + File.separator
        require(candidate.path.startsWith(boundary)) { "Unsafe file path rejected" }
        return candidate
    }

    fun inspectAndValidateUri(context: Context, uri: Uri): Result<ValidatedFileMeta> {
        return try {
            var name = "attachment"
            var size = -1L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.let { if (it.isNotBlank()) name = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
            val safeName = sanitizeFileName(name)
            val ext = safeName.substringAfterLast('.', "").lowercase()
            val detectedMime = context.contentResolver.getType(uri)
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"

            if (!isAllowedType(safeName, detectedMime)) {
                return Result.failure(
                    IllegalArgumentException("Unsupported file type: .$ext ($detectedMime)")
                )
            }
            if (size <= 0L) {
                // Attempt fallback size probe
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) size = afd.length
                }
            }
            if (size <= 0L) {
                return Result.failure(IllegalArgumentException("Could not determine file size or file is empty"))
            }
            if (size > MAX_FILE_SIZE_BYTES) {
                return Result.failure(
                    IllegalArgumentException("File exceeds 100 MB limit (${formatSize(size)})")
                )
            }
            Result.success(ValidatedFileMeta(uri, safeName, detectedMime, size))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun isAllowedType(fileName: String, mimeType: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.lowercase()
        return ALLOWED_MIME_PREFIXES.any { mime.startsWith(it) } || ext in ALLOWED_EXTENSIONS
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return "%.1f MB".format(mb)
        return "%.2f GB".format(mb / 1024.0)
    }

    fun openLocalFile(context: Context, filePath: String, mimeType: String?): Result<Unit> {
        return try {
            val baseDir = getTransfersDir(context).canonicalFile
            val file = File(filePath).canonicalFile
            require(file.path.startsWith(baseDir.path + File.separator)) { "File outside safe transfer directory" }
            require(file.exists()) { "File not found on device" }

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.online.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType?.ifBlank { "*/*" } ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun mimeCategoryEmoji(mimeType: String?, fileName: String?): String {
        val m = mimeType.orEmpty().lowercase()
        val f = fileName.orEmpty().lowercase()
        return when {
            m.startsWith("image/") -> "🖼️"
            m.startsWith("video/") -> "🎬"
            m.startsWith("audio/") -> "🎧"
            m.contains("pdf") || f.endsWith(".pdf") -> "📕"
            m.contains("word") || f.endsWith(".doc") || f.endsWith(".docx") -> "📘"
            m.contains("sheet") || f.endsWith(".xls") || f.endsWith(".xlsx") -> "📗"
            m.contains("zip") || f.endsWith(".zip") -> "🗜️"
            else -> "📄"
        }
    }
}
