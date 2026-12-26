package cn.com.zhangfuxing.filehub.client.data

import android.content.Context
import cn.com.zhangfuxing.filehub.client.util.PlaybackResume

/**
 * 视频播放进度持久化：按 共享目录|文件路径 保存最近一次播放位置（毫秒），最多保留最近 60 条。
 */
object PlaybackProgressStore {
    private const val PREFS = "file_hub_playback_progress"
    private const val POS_PREFIX = "pos:"
    private const val TS_PREFIX = "ts:"
    private const val MAX_ENTRIES = 60

    fun load(context: Context, root: String, path: String): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(POS_PREFIX + key(root, path), 0L)
    }

    fun save(context: Context, root: String, path: String, positionMs: Long, durationMs: Long) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = key(root, path)
        if (!PlaybackResume.shouldSave(positionMs, durationMs)) {
            // 接近结尾时清除旧进度，下次从头播放
            if (durationMs > 0L && durationMs - positionMs <= PlaybackResume.END_TOLERANCE_MS) {
                prefs.edit().remove(POS_PREFIX + id).remove(TS_PREFIX + id).apply()
            }
            return
        }
        val editor = prefs.edit()
            .putLong(POS_PREFIX + id, positionMs)
            .putLong(TS_PREFIX + id, System.currentTimeMillis())
        pruneIfNeeded(prefs, editor)
        editor.apply()
    }

    fun clear(context: Context, root: String, path: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = key(root, path)
        prefs.edit().remove(POS_PREFIX + id).remove(TS_PREFIX + id).apply()
    }

    private fun key(root: String, path: String): String =
        root.trim() + "|" + path.trim()

    private fun pruneIfNeeded(prefs: android.content.SharedPreferences, editor: android.content.SharedPreferences.Editor) {
        val tsKeys = prefs.all.keys.filter { it.startsWith(TS_PREFIX) }
        if (tsKeys.size <= MAX_ENTRIES) return
        tsKeys.sortedBy { prefs.getLong(it, 0L) }
            .take(tsKeys.size - MAX_ENTRIES)
            .forEach { tsKey ->
                val id = tsKey.removePrefix(TS_PREFIX)
                editor.remove(tsKey).remove(POS_PREFIX + id)
            }
    }
}
