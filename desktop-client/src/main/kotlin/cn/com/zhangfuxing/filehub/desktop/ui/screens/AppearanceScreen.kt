package cn.com.zhangfuxing.filehub.desktop.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.data.BackgroundMode
import cn.com.zhangfuxing.filehub.desktop.ui.theme.rememberLocalImageBitmap
import java.awt.Color as AwtColor
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlin.math.roundToInt

private val COLOR_PRESETS: List<Int> = listOf(
    0xFFDCE9FF.toInt(), 0xFFBFD9FF.toInt(), 0xFFCDEBFF.toInt(), 0xFFC8F5EE.toInt(), 0xFFD8F3DC.toInt(),
    0xFFFFF3C4.toInt(), 0xFFFFE2CC.toInt(), 0xFFFFD6E0.toInt(), 0xFFE7D8FF.toInt(), 0xFFD9E2F0.toInt(),
    0xFF2F3E5C.toInt(), 0xFF202938.toInt()
)

@Composable
fun AppearanceScreen(state: AppState, onBack: () -> Unit) {
    val appearance by state.appearance.collectAsState()
    val initialHsv = remember { argbToHsv(appearance.backgroundColor) }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }

    fun syncFromColor(argb: Int) {
        val hsv = argbToHsv(argb)
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
    }

    fun applyHsv() {
        state.setBackgroundColor(hsvToArgb(hue, saturation, brightness))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.55f))
            .padding(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("外观与背景", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        state.resetAppearance()
                        syncFromColor(state.appearance.value.backgroundColor)
                    }) { Text("恢复默认") }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = onBack) { Text("完成") }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                tonalElevation = 1.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("背景模式", style = MaterialTheme.typography.titleMedium)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = appearance.backgroundMode == BackgroundMode.DEFAULT,
                                        onClick = { state.setBackgroundMode(BackgroundMode.DEFAULT) },
                                        label = { Text("默认") }
                                    )
                                    FilterChip(
                                        selected = appearance.backgroundMode == BackgroundMode.COLOR,
                                        onClick = { state.setBackgroundMode(BackgroundMode.COLOR) },
                                        label = { Text("纯色") }
                                    )
                                    FilterChip(
                                        selected = appearance.backgroundMode == BackgroundMode.IMAGE,
                                        onClick = { state.setBackgroundMode(BackgroundMode.IMAGE) },
                                        label = { Text("图片") }
                                    )
                                }
                                Text(
                                    when (appearance.backgroundMode) {
                                        BackgroundMode.DEFAULT -> "使用应用内置的柔和渐变背景。"
                                        BackgroundMode.COLOR -> "选择预设配色，或通过下方滑块自由调出喜欢的颜色。"
                                        BackgroundMode.IMAGE -> "选择本地图片作为背景，并可调节图片透明度。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        when (appearance.backgroundMode) {
                            BackgroundMode.DEFAULT -> {
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                ) {
                                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("默认主题", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "蓝色渐变搭配柔和光晕，清爽耐看；也可以切换到纯色或图片背景。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            BackgroundMode.COLOR -> {
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                        Text("预设配色", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            COLOR_PRESETS.forEach { color ->
                                                val selected = appearance.backgroundColor == color
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(color))
                                                        .border(
                                                            width = if (selected) 3.dp else 1.dp,
                                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                                            shape = CircleShape
                                                        )
                                                        .clickable {
                                                            syncFromColor(color)
                                                            state.setBackgroundColor(color)
                                                        }
                                                )
                                            }
                                        }
                                        Text("自定义颜色", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                        ColorSliderRow("色相", hue, 0f..360f) {
                                            hue = it
                                            applyHsv()
                                        }
                                        ColorSliderRow("饱和度", saturation * 100f, 0f..100f) {
                                            saturation = (it / 100f).coerceIn(0f, 1f)
                                            applyHsv()
                                        }
                                        ColorSliderRow("亮度", brightness * 100f, 0f..100f) {
                                            brightness = (it / 100f).coerceIn(0f, 1f)
                                            applyHsv()
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("当前颜色", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(Color(appearance.backgroundColor))
                                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            )
                                            Text(
                                                String.format("#%06X", 0xFFFFFF and appearance.backgroundColor),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            BackgroundMode.IMAGE -> {
                                val preview = rememberLocalImageBitmap(appearance.backgroundImagePath)
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text("背景图片", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(180.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            when {
                                                appearance.backgroundImagePath.isBlank() -> {
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
                                                        Text("尚未选择背景图片", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }

                                                preview != null -> {
                                                    Image(
                                                        bitmap = preview,
                                                        contentDescription = "背景图片预览",
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }

                                                else -> {
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Icon(Icons.Default.BrokenImage, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(30.dp))
                                                        Text("无法加载所选图片，请重新选择", color = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                            }
                                        }
                                        if (appearance.backgroundImagePath.isNotBlank()) {
                                            Text(
                                                appearance.backgroundImagePath,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Button(onClick = {
                                                val chosen = chooseBackgroundImage()
                                                if (chosen != null) {
                                                    state.setBackgroundImagePath(chosen)
                                                }
                                            }) {
                                                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(17.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(if (appearance.backgroundImagePath.isBlank()) "选择图片" else "更换图片")
                                            }
                                            if (appearance.backgroundImagePath.isNotBlank()) {
                                                OutlinedButton(onClick = { state.setBackgroundImagePath("") }) { Text("移除图片") }
                                            }
                                        }
                                        Text(
                                            "图片透明度：${(appearance.backgroundImageAlpha * 100).roundToInt()}%",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Slider(
                                            value = appearance.backgroundImageAlpha,
                                            onValueChange = { state.setBackgroundImageAlpha(it) },
                                            valueRange = 0f..1f
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            "外观设置会实时生效并保存到本机，下次启动客户端时保留。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(54.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            value.roundToInt().toString().padStart(3, ' '),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(38.dp)
        )
    }
}

private fun argbToHsv(argb: Int): FloatArray {
    val color = AwtColor(argb, true)
    return AwtColor.RGBtoHSB(color.red, color.green, color.blue, null).map { it.coerceIn(0f, 1f) }.toFloatArray().also {
        it[0] = it[0] * 360f
    }
}

private fun hsvToArgb(hue: Float, saturation: Float, brightness: Float): Int {
    val rgb = AwtColor.HSBtoRGB((hue / 360f).coerceIn(0f, 1f), saturation.coerceIn(0f, 1f), brightness.coerceIn(0f, 1f))
    return (0xFF000000.toInt()) or (rgb and 0x00FFFFFF)
}

private fun chooseBackgroundImage(): String? {
    return try {
        val dialog = FileDialog(null as Frame?, "选择背景图片", FileDialog.LOAD)
        dialog.file = "*.jpg;*.jpeg;*.png;*.bmp;*.gif;*.webp"
        dialog.isVisible = true
        val fileName = dialog.file
        val directory = dialog.directory
        if (fileName != null && directory != null) File(directory, fileName).absolutePath else null
    } catch (_: Exception) {
        null
    }
}
