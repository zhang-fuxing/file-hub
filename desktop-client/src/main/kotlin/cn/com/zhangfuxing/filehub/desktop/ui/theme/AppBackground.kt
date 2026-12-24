package cn.com.zhangfuxing.filehub.desktop.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cn.com.zhangfuxing.filehub.desktop.data.AppearanceSettings
import cn.com.zhangfuxing.filehub.desktop.data.BackgroundMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

@Composable
fun rememberLocalImageBitmap(path: String): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = if (path.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(path)
                    if (!file.isFile) return@runCatching null
                    org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
                }.getOrNull()
            }
        }
    }
    return bitmap
}

@Composable
fun AppBackground(
    appearance: AppearanceSettings,
    content: @Composable BoxScope.() -> Unit
) {
    val backgroundImage = rememberLocalImageBitmap(
        if (appearance.backgroundMode == BackgroundMode.IMAGE) appearance.backgroundImagePath else ""
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                when (appearance.backgroundMode) {
                    BackgroundMode.DEFAULT -> {
                        drawRect(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFFEAF3FF), Color(0xFFD5E7FF), Color(0xFFF7FAFF)),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            )
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.35f),
                            radius = size.minDimension * 0.42f,
                            center = Offset(size.width * 0.86f, size.height * 0.08f)
                        )
                        drawCircle(
                            color = Color(0xFFBFD9FF).copy(alpha = 0.28f),
                            radius = size.minDimension * 0.36f,
                            center = Offset(size.width * 0.08f, size.height * 0.92f)
                        )
                    }

                    BackgroundMode.COLOR -> {
                        drawRect(Color(appearance.backgroundColor))
                    }

                    BackgroundMode.IMAGE -> {
                        drawRect(Color(0xFFEAF2FF))
                        val image = backgroundImage
                        if (image != null) {
                            val scale = max(size.width / image.width, size.height / image.height)
                            val dstW = (image.width * scale).toInt().coerceAtLeast(1)
                            val dstH = (image.height * scale).toInt().coerceAtLeast(1)
                            drawImage(
                                image = image,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(image.width, image.height),
                                dstOffset = IntOffset(
                                    ((size.width - dstW) / 2f).toInt(),
                                    ((size.height - dstH) / 2f).toInt()
                                ),
                                dstSize = IntSize(dstW, dstH),
                                alpha = appearance.backgroundImageAlpha.coerceIn(0f, 1f),
                                filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium
                            )
                        }
                    }
                }
            },
        content = content
    )
}
