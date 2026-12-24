package cn.com.zhangfuxing.filehub.client.ui.screens

import android.content.Intent
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import cn.com.zhangfuxing.filehub.client.data.AppearanceSettings
import cn.com.zhangfuxing.filehub.client.data.BackgroundMode
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import kotlin.math.roundToInt

private val COLOR_PRESETS = listOf(
    0xFFDCE9FF,
    0xFFBFD9FF,
    0xFFCDEBFF,
    0xFFC8F5EE,
    0xFFD8F3DC,
    0xFFFFF3C4,
    0xFFFFE2CC,
    0xFFFFD6E0,
    0xFFE7D8FF,
    0xFFD9E2F0,
    0xFF2F3E5C,
    0xFF202938
).map { it.toInt() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit
) {
    val appearance by viewModel.appearance.collectAsState()
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            viewModel.setBackgroundImageUri(uri.toString())
        }
    }

    val initialHsv = remember {
        FloatArray(3).also { AndroidColor.colorToHSV(appearance.backgroundColor, it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }

    fun syncSlidersFromColor(color: Int) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(color, hsv)
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
    }

    fun applyHsvColor() {
        viewModel.setBackgroundColor(
            AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness))
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("外观与背景") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        viewModel.resetAppearance()
                        syncSlidersFromColor(AppearanceSettings().backgroundColor)
                    }) { Text("恢复默认") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("背景模式", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = appearance.backgroundMode == BackgroundMode.DEFAULT,
                            onClick = { viewModel.setBackgroundMode(BackgroundMode.DEFAULT) },
                            label = { Text("默认") }
                        )
                        FilterChip(
                            selected = appearance.backgroundMode == BackgroundMode.COLOR,
                            onClick = { viewModel.setBackgroundMode(BackgroundMode.COLOR) },
                            label = { Text("纯色") }
                        )
                        FilterChip(
                            selected = appearance.backgroundMode == BackgroundMode.IMAGE,
                            onClick = { viewModel.setBackgroundMode(BackgroundMode.IMAGE) },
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
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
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
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("预设配色", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                COLOR_PRESETS.forEach { color ->
                                    val selected = appearance.backgroundColor == color
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(Color(color))
                                            .border(
                                                BorderStroke(
                                                    width = if (selected) 3.dp else 1.dp,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                                    }
                                                ),
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                syncSlidersFromColor(color)
                                                viewModel.setBackgroundColor(color)
                                            }
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(appearance.backgroundColor))
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                            RoundedCornerShape(12.dp)
                                        )
                                )
                                Spacer(Modifier.size(12.dp))
                                Column {
                                    Text("自定义颜色", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        String.format(
                                            "#%08X",
                                            appearance.backgroundColor
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            ColorSliderRow(
                                label = "色相",
                                valueText = "${hue.roundToInt()}°",
                                value = hue,
                                range = 0f..360f,
                                onValueChange = {
                                    hue = it
                                    applyHsvColor()
                                }
                            )
                            ColorSliderRow(
                                label = "饱和度",
                                valueText = "${(saturation * 100).roundToInt()}%",
                                value = saturation,
                                range = 0f..1f,
                                onValueChange = {
                                    saturation = it
                                    applyHsvColor()
                                }
                            )
                            ColorSliderRow(
                                label = "亮度",
                                valueText = "${(brightness * 100).roundToInt()}%",
                                value = brightness,
                                range = 0.1f..1f,
                                onValueChange = {
                                    brightness = it
                                    applyHsvColor()
                                }
                            )
                        }
                    }
                }

                BackgroundMode.IMAGE -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("背景图片", style = MaterialTheme.typography.titleMedium)
                            if (appearance.backgroundImageUri.isBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(150.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "尚未选择图片",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                AsyncImage(
                                    model = appearance.backgroundImageUri,
                                    contentDescription = "当前背景图片",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { imagePicker.launch(arrayOf("image/*")) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (appearance.backgroundImageUri.isBlank()) "选择图片" else "更换图片")
                                }
                                if (appearance.backgroundImageUri.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = { viewModel.setBackgroundImageUri("") },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("移除图片")
                                    }
                                }
                            }
                            Text(
                                "图片透明度：${(appearance.backgroundImageAlpha * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Slider(
                                value = appearance.backgroundImageAlpha,
                                onValueChange = { viewModel.setBackgroundImageAlpha(it) },
                                valueRange = 0f..1f,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                "0% 完全透明，100% 不透明；拖动滑块可实时预览主界面效果。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Text(
                "设置会自动保存并立即生效；主界面列表使用半透明卡片，保证文字在任意背景下清晰可读。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(
                valueText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth()
        )
    }
}