package cn.com.kingshine.filehub.client

import android.app.Application
import android.content.Context
import cn.com.kingshine.filehub.client.data.ApiClient
import cn.com.kingshine.filehub.client.data.SettingsStore
import cn.com.kingshine.filehub.client.data.UploadTaskStore

class FileHubApplication : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(applicationContext)
    }
}

class AppGraph(context: Context) {
    val settingsStore = SettingsStore(context)
    val apiClient = ApiClient()
    val uploadTaskStore = UploadTaskStore(context)
}