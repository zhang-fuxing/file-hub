package cn.com.zhangfuxing.filehub.desktop.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 服务器地址规范化与校验（与安卓客户端保持同一规则）。 */
object ServerUrls {
    fun normalize(input: String): String {
        var value = input.trim()
        if (value.isEmpty()) return ""
        if (!value.startsWith("http://", ignoreCase = true) &&
            !value.startsWith("https://", ignoreCase = true)
        ) {
            value = "http://$value"
        }
        if (!value.endsWith("/")) {
            value = "$value/"
        }
        return value
    }

    fun isValid(input: String): Boolean {
        val normalized = normalize(input)
        if (normalized.isEmpty()) return false
        return normalized.toHttpUrlOrNull() != null
    }

    fun display(baseUrl: String): String = normalize(baseUrl).trimEnd('/')
}
