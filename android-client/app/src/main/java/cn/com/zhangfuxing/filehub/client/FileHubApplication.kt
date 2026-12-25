package cn.com.zhangfuxing.filehub.client

import android.app.Application
import android.content.Context
import cn.com.zhangfuxing.filehub.client.data.ApiClient
import cn.com.zhangfuxing.filehub.client.data.SettingsStore
import cn.com.zhangfuxing.filehub.client.data.UploadTaskStore
import coil.ImageLoader
import coil.ImageLoaderFactory

class FileHubApplication : Application(), ImageLoaderFactory {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(applicationContext)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { graph.apiClient.apiHttpClient }
            .build()
    }
}

class AppGraph(context: Context) {
    val settingsStore = SettingsStore(context)
    val apiClient = ApiClient(settingsStore)
    val uploadTaskStore = UploadTaskStore(context)
}