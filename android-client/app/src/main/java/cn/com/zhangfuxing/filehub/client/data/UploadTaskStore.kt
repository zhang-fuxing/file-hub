package cn.com.zhangfuxing.filehub.client.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class UploadTaskStore(context: Context) {

    private val prefs = context.getSharedPreferences("file_hub_client_uploads", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun load(): List<UploadTask> {
        val json = prefs.getString("tasks", null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<UploadTask>>() {}.type
            gson.fromJson<List<UploadTask>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(tasks: List<UploadTask>) {
        prefs.edit().putString("tasks", gson.toJson(tasks)).apply()
    }
}