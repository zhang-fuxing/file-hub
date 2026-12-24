package cn.com.zhangfuxing.filehub.client.util

import cn.com.zhangfuxing.filehub.client.data.SettingsStore

/**
 * 服务器历史地址的纯逻辑：规范化、去重、置顶、限制数量。
 * 存储层只负责持久化字符串列表，便于单元测试。
 */
object ServerHistory {
    const val MAX_ITEMS = 8

    /**
     * 把 [input] 规范化后放到历史列表最前面，已存在（忽略大小写）的旧记录被移除，超出上限时丢弃最旧的。
     */
    fun add(current: List<String>, input: String): List<String> {
        val normalized = SettingsStore.normalizeBaseUrl(input)
        if (normalized.isBlank()) return current
        val others = current.filterNot { SettingsStore.normalizeBaseUrl(it).equals(normalized, ignoreCase = true) }
        return (listOf(normalized) + others).take(MAX_ITEMS)
    }

    /**
     * 从历史列表中移除匹配地址（规范化后忽略大小写比较）。
     */
    fun remove(current: List<String>, input: String): List<String> {
        val normalized = SettingsStore.normalizeBaseUrl(input)
        if (normalized.isBlank()) return current
        return current.filterNot { SettingsStore.normalizeBaseUrl(it).equals(normalized, ignoreCase = true) }
    }
}
