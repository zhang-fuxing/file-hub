package cn.com.zhangfuxing.filehub.client.data

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("file_hub_client_settings", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString("base_url", "") ?: ""
        set(value) = prefs.edit().putString("base_url", value).apply()

    var authToken: String
        get() = prefs.getString("auth_token", "") ?: ""
        set(value) = prefs.edit().putString("auth_token", value).apply()

    fun loadServerHistory(): List<String> {
        return prefs.getString("server_history", "")
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
    }

    fun saveServerHistory(history: List<String>) {
        prefs.edit().putString("server_history", history.joinToString("\n")).apply()
    }

    var autoClearCompletedTransfers: Boolean
        get() = prefs.getBoolean("transfer_auto_clear_completed", false)
        set(value) = prefs.edit().putBoolean("transfer_auto_clear_completed", value).apply()

    var browserViewMode: BrowserViewMode
        get() {
            val name = prefs.getString("browser_view_mode", BrowserViewMode.LIST.name) ?: BrowserViewMode.LIST.name
            return runCatching { BrowserViewMode.valueOf(name) }.getOrDefault(BrowserViewMode.LIST)
        }
        set(value) = prefs.edit().putString("browser_view_mode", value.name).apply()

    fun loadAppearance(): AppearanceSettings {
        val modeName = prefs.getString("appearance_bg_mode", BackgroundMode.DEFAULT.name)
            ?: BackgroundMode.DEFAULT.name
        val mode = runCatching { BackgroundMode.valueOf(modeName) }.getOrDefault(BackgroundMode.DEFAULT)
        return AppearanceSettings(
            backgroundMode = mode,
            backgroundColor = prefs.getInt("appearance_bg_color", 0xFFDCE9FF.toInt()),
            backgroundImageUri = prefs.getString("appearance_bg_image_uri", "") ?: "",
            backgroundImageAlpha = prefs.getFloat("appearance_bg_image_alpha", 0.35f).coerceIn(0f, 1f)
        )
    }

    fun saveAppearance(settings: AppearanceSettings) {
        prefs.edit()
            .putString("appearance_bg_mode", settings.backgroundMode.name)
            .putInt("appearance_bg_color", settings.backgroundColor)
            .putString("appearance_bg_image_uri", settings.backgroundImageUri)
            .putFloat("appearance_bg_image_alpha", settings.backgroundImageAlpha.coerceIn(0f, 1f))
            .apply()
    }

    companion object {
        fun normalizeBaseUrl(input: String): String {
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

        fun isValidBaseUrl(input: String): Boolean {
            val normalized = normalizeBaseUrl(input)
            if (normalized.isEmpty()) return false
            return normalized.toHttpUrlOrNull() != null
        }

        fun displayBaseUrl(baseUrl: String): String {
            return normalizeBaseUrl(baseUrl).trimEnd('/')
        }
    }
}