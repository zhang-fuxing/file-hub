package cn.com.zhangfuxing.filehub.client.data

enum class BackgroundMode {
    DEFAULT,
    COLOR,
    IMAGE
}

data class AppearanceSettings(
    val backgroundMode: BackgroundMode = BackgroundMode.DEFAULT,
    val backgroundColor: Int = 0xFFDCE9FF.toInt(),
    val backgroundImageUri: String = "",
    val backgroundImageAlpha: Float = 0.35f
)