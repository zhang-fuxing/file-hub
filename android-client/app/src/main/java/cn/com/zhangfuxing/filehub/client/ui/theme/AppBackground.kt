package cn.com.zhangfuxing.filehub.client.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import cn.com.zhangfuxing.filehub.client.data.AppearanceSettings
import cn.com.zhangfuxing.filehub.client.data.BackgroundMode

@Composable
fun AppBackground(
    appearance: AppearanceSettings,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    val topColor = if (dark) Color(0xFF101826) else Color(0xFFE7F0FF)
    val bottomColor = if (dark) Color(0xFF171D29) else Color(0xFFF9FBFF)
    val glowPrimary = MaterialTheme.colorScheme.primary
    val glowSecondary = MaterialTheme.colorScheme.secondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(topColor, bottomColor)))
    ) {
        when (appearance.backgroundMode) {
            BackgroundMode.DEFAULT -> {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 72.dp, y = (-68).dp)
                        .size(260.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(glowPrimary.copy(alpha = 0.28f), glowPrimary.copy(alpha = 0f))
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = (-90).dp, y = 70.dp)
                        .size(300.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(glowSecondary.copy(alpha = 0.22f), glowSecondary.copy(alpha = 0f))
                            )
                        )
                )
            }

            BackgroundMode.COLOR -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(appearance.backgroundColor))
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (dark) 0.03f else 0.14f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = if (dark) 0.15f else 0.05f)
                                )
                            )
                        )
                )
            }

            BackgroundMode.IMAGE -> {
                if (appearance.backgroundImageUri.isNotBlank()) {
                    AsyncImage(
                        model = appearance.backgroundImageUri,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(appearance.backgroundImageAlpha.coerceIn(0f, 1f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.08f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.14f)
                                    )
                                )
                            )
                    )
                }
            }
        }
        content()
    }
}