package cn.com.zhangfuxing.filehub.client.util

/**
 * 视频续播判定：过短或已接近结尾的进度不保存也不恢复，避免用户每次打开都从片尾开始。
 */
object PlaybackResume {
    const val MIN_RESUME_MS = 3_000L
    const val END_TOLERANCE_MS = 5_000L

    /** 当前进度是否值得保存为续播点。 */
    fun shouldSave(positionMs: Long, durationMs: Long): Boolean =
        positionMs >= MIN_RESUME_MS && durationMs > 0L && durationMs - positionMs > END_TOLERANCE_MS

    /** 计算续播目标位置；无需续播或已接近结尾时返回 null。 */
    fun resumePosition(savedMs: Long, durationMs: Long): Long? {
        if (savedMs < MIN_RESUME_MS) return null
        if (durationMs > 0L) {
            if (durationMs - savedMs <= END_TOLERANCE_MS) return null
            return savedMs.coerceAtMost(durationMs - 1L)
        }
        return savedMs
    }
}
