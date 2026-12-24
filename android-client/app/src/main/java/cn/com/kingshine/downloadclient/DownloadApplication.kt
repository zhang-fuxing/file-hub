package cn.com.kingshine.downloadclient

import android.app.Application
import android.content.Context
import cn.com.kingshine.downloadclient.data.ApiClient
import cn.com.kingshine.downloadclient.data.SettingsStore
import cn.com.kingshine.downloadclient.data.UploadTaskStore

class DownloadApplication : Application() {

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