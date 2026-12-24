package cn.com.zhangfuxing.filehub.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.ui.components.RemoteImage
import cn.com.zhangfuxing.filehub.desktop.util.formatSize
import kotlinx.coroutines.delay
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import kotlin.math.abs

@Composable
fun ImageViewerScreen(
    state: AppState,
    images: List<FileEntry>,
    initialIndex: Int,
    onClose: () -> Unit
) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val latestOnClose by rememberUpdatedState(onClose)
    val latestImages by rememberUpdatedState(images)
    var currentIndex by remember { mutableIntStateOf(initialIndex.coerceIn(0, images.lastIndex)) }
    var autoPlay by remember { mutableStateOf(false) }
    var intervalSeconds by remember { mutableIntStateOf(3) }
    var controlsVisible by remember { mutableStateOf(true) }

    val currentEntry = images[currentIndex.coerceIn(0, images.lastIndex)]

    fun go(delta: Int) {
        val count = latestImages.size
        if (count <= 1) return
        autoPlay = false
        currentIndex = Math.floorMod(currentIndex + delta, count)
        controlsVisible = true
    }

    // 自动播放：倒计时结束后切到下一张，末张循环回第一张
    LaunchedEffect(autoPlay, intervalSeconds, currentIndex, images.size) {
        if (autoPlay && images.size > 1) {
            delay(intervalSeconds * 1000L)
            currentIndex = Math.floorMod(currentIndex + 1, images.size)
        }
    }

    // 控制栏自动隐藏
    LaunchedEffect(controlsVisible, currentIndex) {
        if (controlsVisible) {
            delay(3500)
            controlsVisible = false
        }
    }

    // 键盘快捷键：Esc 关闭、左右切换、空格切换自动播放
    DisposableEffect(Unit) {
        val dispatcher = KeyEventDispatcher { event ->
            if (event.id != KeyEvent.KEY_PRESSED) {
                false
            } else {
                when (event.keyCode) {
                    KeyEvent.VK_ESCAPE -> {
                        latestOnClose()
                        true
                    }

                    KeyEvent.VK_LEFT -> {
                        if (latestImages.size > 1) {
                            autoPlay = false
                            currentIndex = Math.floorMod(currentIndex - 1, latestImages.size)
                            controlsVisible = true
                        }
                        true
                    }

                    KeyEvent.VK_RIGHT -> {
                        if (latestImages.size > 1) {
                            autoPlay = false
                            currentIndex = Math.floorMod(currentIndex + 1, latestImages.size)
                            controlsVisible = true
                        }
                        true
                    }

                    KeyEvent.VK_SPACE -> {
                        autoPlay = !autoPlay
                        controlsVisible = true
                        true
                    }

                    else -> false
                }
            }
        }
        val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        manager.addKeyEventDispatcher(dispatcher)
        onDispose { manager.removeKeyEventDispatcher(dispatcher) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        ZoomableImage(
            url = state.mediaUrl(currentEntry),
            contentDescription = currentEntry.name,
            onSingleTap = { controlsVisible = !controlsVisible }
        )

        if (controlsVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        currentEntry.name,
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${currentIndex + 1} / ${images.size}  ·  ${formatSize(currentEntry.size)}  ·  滚轮缩放 · 拖动平移 · 双击放大 · ←/→ 切换 · 空格轮播",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                IconButton(onClick = { state.downloadFile(currentEntry) }) {
                    Icon(Icons.Default.Download, contentDescription = "下载到本地", tint = Color.White)
                }
            }
        }

        if (controlsVisible && images.size > 1) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 16.dp)
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                IconButton(onClick = { go(-1) }) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "上一张", tint = Color.White)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                IconButton(onClick = { go(1) }) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "下一张", tint = Color.White)
                }
            }
        }

        if (controlsVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TextButton(
                    onClick = {
                        autoPlay = !autoPlay
                        controlsVisible = true
                    },
                    enabled = images.size > 1
                ) {
                    Icon(
                        if (autoPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (autoPlay) "暂停轮播" else "自动播放",
                        color = if (images.size > 1) Color.White else Color.White.copy(alpha = 0.4f)
                    )
                }
                TextButton(
                    onClick = {
                        intervalSeconds = when (intervalSeconds) {
                            2 -> 3
                            3 -> 5
                            5 -> 10
                            else -> 2
                        }
                        controlsVisible = true
                    },
                    enabled = images.size > 1
                ) {
                    Icon(
                        Icons.Default.Slideshow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "${intervalSeconds}秒/张",
                        color = if (images.size > 1) Color.White else Color.White.copy(alpha = 0.4f)
                    )
                }
                if (images.size > 1) {
                    TextButton(onClick = { go(-1) }) { Text("上一张", color = Color.White) }
                    TextButton(onClick = { go(1) }) { Text("下一张", color = Color.White) }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ZoomableImage(
    url: String,
    contentDescription: String,
    onSingleTap: () -> Unit
) {
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember(url) { mutableStateOf(IntSize.Zero) }
    val latestOnSingleTap by rememberUpdatedState(onSingleTap)

    fun clampOffset(candidate: Offset, targetScale: Float): Offset {
        if (targetScale <= 1f || containerSize.width == 0 || containerSize.height == 0) return Offset.Zero
        val maxX = containerSize.width * (targetScale - 1f) / 2f
        val maxY = containerSize.height * (targetScale - 1f) / 2f
        return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
    }

    fun applyZoom(factor: Float) {
        val newScale = (scale * factor).coerceIn(1f, 5f)
        scale = newScale
        offset = if (newScale <= 1f) Offset.Zero else clampOffset(offset, newScale)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (abs(delta) > 0.0001f) {
                    applyZoom(if (delta < 0) 1.12f else 1f / 1.12f)
                }
            }
            .pointerInput(url) {
                detectTapGestures(
                    onTap = { latestOnSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    }
                )
            }
            .pointerInput(url, scale) {
                if (scale > 1f) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offset = clampOffset(offset + dragAmount, scale)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        RemoteImage(
            url = url,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit,
            loading = {
                CircularProgressIndicator(color = Color.White)
            },
            error = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("图片加载失败", color = Color.White)
                }
            }
        )
    }
}
