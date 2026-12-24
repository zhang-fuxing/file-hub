package cn.com.zhangfuxing.filehub.desktop.util

import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mkv", "webm", "3gp", "mov", "ts", "m2ts")

fun FileEntry.isDirectory(): Boolean = type.equals("directory", ignoreCase = true)

fun FileEntry.extension(): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

fun FileEntry.isImage(): Boolean = !isDirectory() && extension() in IMAGE_EXTENSIONS

fun FileEntry.isVideo(): Boolean = !isDirectory() && extension() in VIDEO_EXTENSIONS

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
