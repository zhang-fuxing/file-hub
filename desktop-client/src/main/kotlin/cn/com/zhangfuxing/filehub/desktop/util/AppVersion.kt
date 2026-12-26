package cn.com.zhangfuxing.filehub.desktop.util

/** 桌面客户端版本信息；NAME/CODE 需与 build.gradle.kts 中的 appVersionName 保持同步。 */
object AppVersion {
    const val NAME = "1.2.0"
    const val CODE = 3

    /** 服务端更新元数据使用的平台标识。 */
    val platform: String
        get() {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                os.contains("win") -> "windows"
                os.contains("mac") -> "macos"
                else -> "linux"
            }
        }
}
