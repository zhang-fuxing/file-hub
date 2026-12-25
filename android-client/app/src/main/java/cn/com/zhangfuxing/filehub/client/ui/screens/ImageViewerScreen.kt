package cn.com.zhangfuxing.filehub.client.ui.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Slideshow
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import cn.com.zhangfuxing.filehub.client.data.FileEntry
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import cn.com.zhangfuxing.filehub.client.util.InfinitePages
import cn.com.zhangfuxing.filehub.client.util.formatSize
import coil.request.ImageRequest
import coil.size.Size
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ImageViewerScreen(
    viewModel: AppViewModel,
    images: List<FileEntry>,
    initialIndex: Int,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val context = LocalContext.current
    val view = LocalView.current
    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = InfinitePages.initialPage(safeInitial, images.size),
        pageCount = { InfinitePages.pageCount(images.size) }
    )
    val coroutineScope = rememberCoroutineScope()
    var autoPlay by remember { mutableStateOf(false) }
    var intervalSeconds by remember { mutableIntStateOf(3) }
    var controlsVisible by remember { mutableStateOf(true) }
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()

    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(controlsVisible, pagerState.currentPage, autoPlay, intervalSeconds, isDragged) {
        if (controlsVisible) {
            delay(3000)
            controlsVisible = false
        }
    }

    LaunchedEffect(isDragged) {
        if (isDragged) {
            autoPlay = false
        }
    }

    LaunchedEffect(autoPlay, intervalSeconds, pagerState.currentPage, images.size, isDragged) {
        if (autoPlay && images.size > 1 && !isDragged) {
            delay(intervalSeconds * 1000L)
            // 动画放到组合作用域的协程中执行：翻页过半时 currentPage 会变化并重启当前 effect，
            // 若在此 effect 内直接执行 animateScrollToPage，动画协程会被取消，Pager 停在半页位置。
            if (!pagerState.isScrollInProgress) {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                }
            }
        }
    }

    val currentImageIndex = InfinitePages.imageIndex(pagerState.currentPage, images.size)
    val currentEntry = images[currentImageIndex]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val entry = images[InfinitePages.imageIndex(page, images.size)]
            ZoomableImage(
                url = viewModel.mediaUrl(entry),
                contentDescription = entry.name,
                onSingleTap = { controlsVisible = !controlsVisible }
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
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
                        "${currentImageIndex + 1} / ${images.size}  ·  ${formatSize(currentEntry.size)}  ·  双指缩放",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                IconButton(onClick = { viewModel.downloadFile(currentEntry) }) {
                    Icon(Icons.Default.Download, contentDescription = "下载到本地", tint = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
                    .background(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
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
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    url: String,
    contentDescription: String,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember(url) { mutableStateOf(IntSize.Zero) }
    val imageRequest = remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            // 图片查看器始终按原图尺寸解码，避免被列表/控件尺寸限制而使用缩略图级别的分辨率
            .size(Size.ORIGINAL)
            .crossfade(true)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(url) {
                coroutineScope {
                    val doubleTapWindow = 300L
                    var lastTapTime = 0L
                    var pendingSingleTap: Job? = null
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTime = System.currentTimeMillis()
                        var pointerCount = 1
                        var moved = false
                        var event: PointerEvent
                        do {
                            event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            pointerCount = maxOf(pointerCount, pressed.size)
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            val dragDistance = change?.let {
                                (it.position - down.position).getDistance()
                            } ?: 0f
                            if (dragDistance > viewConfiguration.touchSlop) {
                                moved = true
                            }
                            if (pressed.size > 1 ||
                                kotlin.math.abs(zoomChange - 1f) > 0.001f ||
                                (scale > 1f && dragDistance > viewConfiguration.touchSlop)
                            ) {
                                val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                                scale = newScale
                                if (newScale > 1f) {
                                    var newOffset = offset + panChange
                                    val maxX = containerSize.width * (newScale - 1f) / 2f
                                    val maxY = containerSize.height * (newScale - 1f) / 2f
                                    newOffset = Offset(
                                        newOffset.x.coerceIn(-maxX, maxX),
                                        newOffset.y.coerceIn(-maxY, maxY)
                                    )
                                    offset = newOffset
                                } else {
                                    offset = Offset.Zero
                                }
                                event.changes.forEach { it.consume() }
                                moved = true
                            }
                        } while (event.changes.any { it.pressed })

                        val now = System.currentTimeMillis()
                        if (pointerCount == 1 && !moved && now - downTime < 300) {
                            if (lastTapTime != 0L && now - lastTapTime <= doubleTapWindow) {
                                pendingSingleTap?.cancel()
                                pendingSingleTap = null
                                scale = if (scale > 1.1f) 1f else 2.5f
                                offset = Offset.Zero
                                lastTapTime = 0L
                            } else {
                                lastTapTime = now
                                pendingSingleTap?.cancel()
                                pendingSingleTap = launch {
                                    delay(doubleTapWindow + 20)
                                    currentOnSingleTap()
                                    lastTapTime = 0L
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = imageRequest,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            loading = {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color.White)
                }
            },
            error = {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.size(10.dp))
                    Text("图片加载失败", color = Color.White)
                }
            }
        )
    }
}