package cn.com.zhangfuxing.filehub.client.data

import android.content.Context
import cn.com.zhangfuxing.filehub.client.util.SearchHistoryEntry
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("file_hub_client_settings", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val loginKeysType = object : TypeToken<List<LocalLoginKey>>() {}.type
    private val searchHistoryType = object : TypeToken<List<SearchHistoryEntry>>() {}.type

    var baseUrl: String
        get() = prefs.getString("base_url", "") ?: ""
        set(value) = prefs.edit().putString("base_url", value).apply()

    var authToken: String
        get() = prefs.getString("auth_token", "") ?: ""
        set(value) = prefs.edit().putString("auth_token", value).apply()

    /** 本机保存的登录密钥列表，可包含同一服务器下多个账号的密钥；旧版单密钥字段会自动迁移。 */
    var loginKeys: List<LocalLoginKey>
        get() {
            val raw = prefs.getString("login_keys_json", null)
            if (!raw.isNullOrBlank()) {
                return runCatching {
                    gson.fromJson<List<LocalLoginKey>>(raw, loginKeysType) ?: emptyList()
                }.getOrDefault(emptyList()).filter { it.keyId > 0L && it.username.isNotBlank() && it.keyAlias.isNotBlank() }
            }
            return listOfNotNull(loadLegacyLoginKey())
        }
        set(value) {
            prefs.edit()
                .putString("login_keys_json", gson.toJson(value))
                .remove("login_key_id")
                .remove("login_key_alias")
                .remove("login_key_username")
                .remove("login_key_server_url")
                .remove("login_key_device_name")
                .remove("login_key_public_key")
                .remove("login_key_fingerprint")
                .apply()
        }

    private fun loadLegacyLoginKey(): LocalLoginKey? {
        val keyId = prefs.getLong("login_key_id", 0L)
        if (keyId <= 0L) return null
        val alias = prefs.getString("login_key_alias", "") ?: ""
        val username = prefs.getString("login_key_username", "") ?: ""
        if (alias.isBlank() || username.isBlank()) return null
        return LocalLoginKey(
            keyId = keyId,
            username = username,
            serverUrl = prefs.getString("login_key_server_url", "") ?: "",
            deviceName = prefs.getString("login_key_device_name", "") ?: "",
            publicKeyBase64 = prefs.getString("login_key_public_key", "") ?: "",
            fingerprint = prefs.getString("login_key_fingerprint", "") ?: "",
            keyAlias = alias
        )
    }

    /** 用户主动移除/清理本机密钥后记录需要跳过自动绑定的 "serverUrl|username" 集合。 */
    var autoKeyBindSkipped: Set<String>
        get() {
            val saved = prefs.getStringSet("login_key_auto_bind_skipped_set", emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            val legacy = prefs.getString("login_key_auto_bind_skipped", "")?.trim().orEmpty()
            if (legacy.isNotEmpty()) saved.add(legacy)
            return saved
        }
        set(value) {
            prefs.edit()
                .putStringSet("login_key_auto_bind_skipped_set", value.toSet())
                .remove("login_key_auto_bind_skipped")
                .apply()
        }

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

    fun loadSearchHistory(): List<SearchHistoryEntry> {
        val raw = prefs.getString("search_history_json", null) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<SearchHistoryEntry>>(raw, searchHistoryType) ?: emptyList()
        }.getOrDefault(emptyList()).filter { it.keyword.isNotBlank() }
    }

    fun saveSearchHistory(history: List<SearchHistoryEntry>) {
        prefs.edit().putString("search_history_json", gson.toJson(history)).apply()
    }

    /** 按服务器地址缓存上次成功获取的服务端版本信息，供离线或切换前展示。 */
    fun loadServerInfo(baseUrl: String): ServerInfo? {
        val normalized = normalizeBaseUrl(baseUrl)
        if (normalized.isEmpty()) return null
        val raw = prefs.getString("server_info:$normalized", null) ?: return null
        return runCatching {
            gson.fromJson(raw, ServerInfo::class.java)
        }.getOrNull()?.takeIf { it.version.isNotBlank() }
    }

    fun saveServerInfo(baseUrl: String, info: ServerInfo) {
        if (info.version.isBlank()) return
        val normalized = normalizeBaseUrl(baseUrl)
        if (normalized.isEmpty()) return
        prefs.edit().putString("server_info:$normalized", gson.toJson(info)).apply()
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