package cn.com.zhangfuxing.filehub.client.data

import android.net.Uri
import com.google.gson.Gson
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class ApiException(val statusCode: Int, override val message: String) : Exception(message)

class ApiClient(private val settingsStore: SettingsStore) {

    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val apiCache = ConcurrentHashMap<String, FileHubApi>()
    private val probeApiCache = ConcurrentHashMap<String, FileHubApi>()

    private val authInterceptor = Interceptor { chain ->
        val token = settingsStore.authToken
        val request = if (token.isNotBlank()) {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            chain.request()
        }
        chain.proceed(request)
    }

    val apiHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .addInterceptor(authInterceptor)
        .build()

    /** 启动连接检测、测试连接等探测场景使用：整个请求最多等待 5 秒，避免服务掉线时长时间卡在加载中。 */
    private val probeHttpClient: OkHttpClient = apiHttpClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    val transferHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(0, TimeUnit.SECONDS)
        .addInterceptor(authInterceptor)
        .build()

    fun api(baseUrl: String): FileHubApi {
        val normalized = SettingsStore.normalizeBaseUrl(baseUrl)
        return apiCache.getOrPut(normalized) {
            Retrofit.Builder()
                .baseUrl(normalized)
                .client(apiHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(FileHubApi::class.java)
        }
    }

    fun probeApi(baseUrl: String): FileHubApi {
        val normalized = SettingsStore.normalizeBaseUrl(baseUrl)
        return probeApiCache.getOrPut(normalized) {
            Retrofit.Builder()
                .baseUrl(normalized)
                .client(probeHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(FileHubApi::class.java)
        }
    }

    fun parseError(e: HttpException): ApiException {
        val status = e.code()
        val body = try {
            e.response()?.errorBody()?.string()
        } catch (_: Exception) {
            null
        }
        val message = parseErrorMessage(body) ?: when (status) {
            400 -> "请求参数错误"
            401 -> "未授权"
            403 -> "操作被禁止"
            404 -> "资源不存在或已被删除"
            409 -> "目标已存在或存在冲突"
            413 -> "文件超过服务端大小限制"
            416 -> "请求范围无效"
            500 -> "服务端处理失败"
            else -> "请求失败（HTTP $status）"
        }
        return ApiException(status, message)
    }

    fun parseErrorMessage(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return try {
            gson.fromJson(body, ApiErrorBody::class.java)?.message?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun mediaUrl(baseUrl: String, root: String, path: String): String {
        val endpoint = SettingsStore.normalizeBaseUrl(baseUrl) + "api/admin/files/content"
        return Uri.parse(endpoint)
            .buildUpon()
            .appendQueryParameter("root", root)
            .appendQueryParameter("path", path)
            .build()
            .toString()
    }

    fun thumbnailUrl(
        baseUrl: String,
        root: String,
        path: String,
        size: Int = 320,
        version: Int = 0
    ): String {
        val endpoint = SettingsStore.normalizeBaseUrl(baseUrl) + "api/admin/files/thumbnail"
        val builder = Uri.parse(endpoint)
            .buildUpon()
            .appendQueryParameter("root", root)
            .appendQueryParameter("path", path)
            .appendQueryParameter("size", size.toString())
        if (version > 0) {
            builder.appendQueryParameter("v", version.toString())
        }
        return builder.build().toString()
    }
}