package cn.com.zhangfuxing.filehub.client.util

import cn.com.zhangfuxing.filehub.client.data.FileEntry
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mkv", "webm", "3gp", "mov", "ts", "m2ts")
private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "wma", "ape", "amr")
private val TEXT_PREVIEW_EXTENSIONS = setOf(
    "txt", "md", "markdown", "json", "xml", "csv", "tsv", "log", "yml", "yaml", "ini", "conf",
    "properties", "html", "htm", "css", "js", "ts", "kt", "java", "py", "sh", "sql", "srt", "vtt"
)
private val EXTERNAL_DOCUMENT_EXTENSIONS = setOf(
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "epub", "rtf"
)

fun FileEntry.isDirectory(): Boolean = type.equals("directory", ignoreCase = true)

fun FileEntry.extension(): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

fun FileEntry.isImage(): Boolean = !isDirectory() && extension() in IMAGE_EXTENSIONS

fun FileEntry.isVideo(): Boolean = !isDirectory() && extension() in VIDEO_EXTENSIONS

fun FileEntry.isAudio(): Boolean = !isDirectory() && extension() in AUDIO_EXTENSIONS

fun FileEntry.isTextPreviewable(): Boolean = !isDirectory() && extension() in TEXT_PREVIEW_EXTENSIONS

fun FileEntry.isExternalDocument(): Boolean = !isDirectory() && extension() in EXTERNAL_DOCUMENT_EXTENSIONS

fun FileEntry.isArchive(): Boolean = !isDirectory() && fileType.equals("archive", ignoreCase = true)

val FILE_TYPE_LABELS = linkedMapOf(
    "directory" to "文件夹",
    "image" to "图片",
    "video" to "视频",
    "audio" to "音频",
    "document" to "文档",
    "archive" to "压缩包",
    "other" to "其他"
)

val FILE_TYPE_FILTER_OPTIONS = listOf(
    "" to "全部",
    "directory" to "文件夹",
    "image" to "图片",
    "video" to "视频",
    "audio" to "音频",
    "document" to "文档",
    "archive" to "压缩包",
    "other" to "其他"
)

fun FileEntry.fileTypeCategory(): String =
    if (isDirectory()) "directory" else fileType.ifBlank { "other" }

/** 列表/卡片显示用：文件夹 / PNG 图片 / 其他。 */
fun FileEntry.fileTypeLabel(): String {
    if (isDirectory()) return "文件夹"
    val label = FILE_TYPE_LABELS[fileTypeCategory()] ?: "其他"
    val ext = (extension.ifBlank { extension() }).uppercase(Locale.ROOT)
    return if (ext.isEmpty()) label else "$ext $label"
}

fun fileTypeChipLabel(value: String): String =
    FILE_TYPE_FILTER_OPTIONS.firstOrNull { it.first == value }?.second ?: "全部类型"

fun formatSize(bytes: Long): String {
    if (bytes < 0) return "-"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index == 0) {
        "${bytes} ${units[index]}"
    } else {
        String.format(Locale.US, "%.2f %s", value, units[index])
    }
}

fun formatModifiedTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val instant = Instant.parse(iso)
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(instant.atZone(ZoneId.systemDefault()))
    } catch (_: Exception) {
        iso
    }
}

/**
 * 列表/卡片元信息用的简短日期：与 [reference] 同年时显示 `MM-dd`，跨年显示 `yyyy-MM-dd`。
 * 无法解析时返回空串，调用方直接省略日期段。
 */
fun formatModifiedShort(
    iso: String?,
    reference: ZonedDateTime = ZonedDateTime.now()
): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val dateTime = Instant.parse(iso).atZone(ZoneId.systemDefault())
        val pattern = if (dateTime.year == reference.year) "MM-dd" else "yyyy-MM-dd"
        DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(dateTime)
    } catch (_: Exception) {
        ""
    }
}

fun joinPath(parent: String, name: String): String {
    val left = parent.trim('/')
    val right = name.trim('/')
    return when {
        left.isEmpty() -> right
        right.isEmpty() -> left
        else -> "$left/$right"
    }
}

fun parentPath(path: String): String {
    val normalized = path.trim('/')
    if (!normalized.contains('/')) return ""
    return normalized.substringBeforeLast('/')
}

/**
 * 上传冲突选择「保留两者」时生成新文件名：在扩展名前追加 (1)、(2)…，
 * 若名称已带 (n) 后缀则递增。
 */
fun nextAvailableFileName(name: String): String {
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    val match = Regex("^(.*) \\((\\d+)\\)$").matchEntire(base)
    return if (match != null) {
        val stem = match.groupValues[1]
        val next = (match.groupValues[2].toIntOrNull() ?: 1) + 1
        "$stem ($next)$ext"
    } else {
        "$base (1)$ext"
    }
}

fun pathSegments(path: String): List<String> {
    val normalized = path.trim('/')
    if (normalized.isEmpty()) return emptyList()
    return normalized.split('/').filter { it.isNotEmpty() }
}

fun formatDurationMs(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}