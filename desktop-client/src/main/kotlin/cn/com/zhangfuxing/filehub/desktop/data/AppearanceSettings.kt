package cn.com.zhangfuxing.filehub.desktop.data

import kotlinx.serialization.Serializable

@Serializable
enum class BackgroundMode {
    DEFAULT,
    COLOR,
    IMAGE
}

@Serializable
data class AppearanceSettings(
    val backgroundMode: BackgroundMode = BackgroundMode.DEFAULT,
    val backgroundColor: Int = 0xFFDCE9FF.toInt(),
    /** 桌面端为本地背景图片的绝对路径；为空时使用默认背景 */
    val backgroundImagePath: String = "",
    val backgroundImageAlpha: Float = 0.35f
)
