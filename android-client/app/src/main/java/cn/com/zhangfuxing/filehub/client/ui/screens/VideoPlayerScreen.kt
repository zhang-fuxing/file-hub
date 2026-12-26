package cn.com.zhangfuxing.filehub.client.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import cn.com.zhangfuxing.filehub.client.data.FileEntry
import cn.com.zhangfuxing.filehub.client.data.PlaybackProgressStore
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import cn.com.zhangfuxing.filehub.client.util.PlaybackResume
import cn.com.zhangfuxing.filehub.client.util.formatDurationMs
import cn.com.zhangfuxing.filehub.client.util.formatSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    viewModel: AppViewModel,
    entry: FileEntry,
    videos: List<FileEntry> = listOf(entry),
    index: Int = 0,
    onSelectVideo: (Int) -> Unit = {},
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context.findActivity()
    val mediaUrl = remember(entry.root, entry.path) { viewModel.mediaUrl(entry) }
    val authToken = remember(entry.root, entry.path) { viewModel.currentAuthToken() }
    val playlist = remember(videos, entry) { videos.ifEmpty { listOf(entry) } }
    val currentIndex = remember(playlist, entry, index) {
        val found = playlist.indexOfFirst { it.root == entry.root && it.path == entry.path }
        when {
            found >= 0 -> found
            index in playlist.indices -> index
            else -> 0
        }
    }

    val exoPlayer = remember(entry.root, entry.path) {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory().apply {
            if (authToken.isNotBlank()) {
                setDefaultRequestProperties(mapOf("Authorization" to "Bearer $authToken"))
            }
        }
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(mediaUrl))
                prepare()
                playWhenReady = true
            }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_BUFFERING) }
    var duration by remember { mutableLongStateOf(0L) }
    var position by remember { mutableLongStateOf(0L) }
    var bufferedPosition by remember { mutableLongStateOf(0L) }
    var volume by remember { mutableFloatStateOf(1f) }
    var lastVolume by remember { mutableFloatStateOf(1f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPosition by remember { mutableLongStateOf(0L) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var coverSaving by remember { mutableStateOf(false) }
    var coverNotice by remember { mutableStateOf<String?>(null) }
    var resumeNotice by remember { mutableStateOf<String?>(null) }
    var resumeApplied by remember(entry.root, entry.path) { mutableStateOf(false) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var seekDeltaSeconds by remember { mutableIntStateOf(0) }
    var seekEndToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(seekEndToken) {
        if (seekEndToken > 0) {
            delay(650)
            seekPreview = null
        }
    }

    val goToVideo: (Int) -> Unit = { targetIndex ->
        if (playlist.isNotEmpty()) {
            val next = Math.floorMod(targetIndex, playlist.size)
            if (next == currentIndex) {
                exoPlayer.seekTo(0L)
                exoPlayer.play()
                controlsVisible = true
            } else {
                onSelectVideo(next)
            }
        }
    }

    LaunchedEffect(coverNotice) {
        if (coverNotice != null) {
            delay(3500)
            coverNotice = null
        }
    }

    LaunchedEffect(resumeNotice) {
        if (resumeNotice != null) {
            delay(3500)
            resumeNotice = null
        }
    }

    val togglePlayback: () -> Unit = {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            controlsVisible = true
        } else {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            }
            exoPlayer.play()
            controlsVisible = true
        }
    }

    LaunchedEffect(exoPlayer) {
        playerError = null
        isSeeking = false
        coverNotice = null
        resumeNotice = null
        coverSaving = false
        seekPreview = null
        position = 0L
        duration = 0L
        bufferedPosition = 0L
        playbackState = Player.STATE_BUFFERING
        isPlaying = true
        controlsVisible = true
        exoPlayer.volume = volume
        exoPlayer.setPlaybackSpeed(speed)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_ENDED) {
                    isPlaying = false
                    controlsVisible = true
                    PlaybackProgressStore.clear(context, entry.root, entry.path)
                }
                if (state == Player.STATE_READY) {
                    playerError = null
                    if (!resumeApplied) {
                        resumeApplied = true
                        val saved = PlaybackProgressStore.load(context, entry.root, entry.path)
                        val target = PlaybackResume.resumePosition(saved, exoPlayer.duration)
                        if (target != null) {
                            exoPlayer.seekTo(target)
                            position = target
                            resumeNotice = "已从 ${formatDurationMs(target)} 继续播放"
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = error.message ?: "视频播放失败"
                playbackState = Player.STATE_IDLE
                controlsVisible = true
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            savePlaybackProgress(exoPlayer, context, entry.root, entry.path)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 播放中每 5 秒记录一次续播进度，退出页面时由 onDispose 再保存一次
    LaunchedEffect(exoPlayer, entry.root, entry.path) {
        while (isActive) {
            delay(5000)
            if (!isSeeking) {
                savePlaybackProgress(exoPlayer, context, entry.root, entry.path)
            }
        }
    }

    LaunchedEffect(exoPlayer) {
        while (isActive) {
            val currentDuration = exoPlayer.duration
            duration = if (currentDuration == C.TIME_UNSET || currentDuration < 0) 0L else currentDuration
            if (!isSeeking) {
                position = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            bufferedPosition = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            playbackState = exoPlayer.playbackState
            delay(350)
        }
    }

    LaunchedEffect(
        controlsVisible,
        isPlaying,
        isSeeking,
        playbackState,
        playerError,
        volume,
        speed,
        fullscreen
    ) {
        if (controlsVisible && isPlaying && !isSeeking && playbackState == Player.STATE_READY && playerError == null) {
            delay(3000)
            controlsVisible = false
        }
    }

    LaunchedEffect(fullscreen) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        activity?.requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        controller?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    player = exoPlayer
                }
            },
            update = { playerView ->
                playerView.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )

        // 手势层：单击显示/隐藏控制面板，双击暂停/播放，左右滑动快进/快退（右滑快进、左滑快退）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(exoPlayer) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                                controlsVisible = true
                            } else {
                                if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                    exoPlayer.seekTo(0L)
                                }
                                exoPlayer.play()
                                controlsVisible = true
                            }
                        }
                    )
                }
                .pointerInput(exoPlayer) {
                    var startPosition = 0L
                    var accumulated = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            startPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
                            accumulated = 0f
                            seekDeltaSeconds = 0
                            seekPreview = startPosition
                            seekEndToken = 0
                        },
                        onDragCancel = {
                            seekPreview = null
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount
                            val rawDuration = exoPlayer.duration
                            val maxDuration = if (rawDuration == C.TIME_UNSET || rawDuration <= 0L) 0L else rawDuration
                            val width = size.width.coerceAtLeast(1)
                            val span = when {
                                maxDuration > 0L -> maxDuration.coerceIn(15_000L, 120_000L)
                                else -> 60_000L
                            }
                            val delta = (accumulated / width * span).toLong()
                            val target = if (maxDuration > 0L) {
                                (startPosition + delta).coerceIn(0L, maxDuration)
                            } else {
                                (startPosition + delta).coerceAtLeast(0L)
                            }
                            seekPreview = target
                            seekDeltaSeconds = ((target - startPosition) / 1000L).toInt()
                        },
                        onDragEnd = {
                            val target = seekPreview
                            if (target != null) {
                                val rawDuration = exoPlayer.duration
                                val clamped = if (rawDuration == C.TIME_UNSET || rawDuration <= 0L) {
                                    target.coerceAtLeast(0L)
                                } else {
                                    target.coerceIn(0L, rawDuration)
                                }
                                exoPlayer.seekTo(clamped)
                                position = clamped
                                seekPreview = clamped
                                seekEndToken += 1
                            }
                        }
                    )
                }
        )

        seekPreview?.let { preview ->
            val hint = when {
                seekDeltaSeconds > 0 -> "快进 +${seekDeltaSeconds} 秒"
                seekDeltaSeconds < 0 -> "快退 ${-seekDeltaSeconds} 秒"
                else -> "左右滑动调整进度"
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 104.dp)
                    .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    hint,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "${formatDurationMs(preview)} / ${formatDurationMs(duration)}",
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // 顶部标题栏
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        entry.name,
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            append(formatSize(entry.size))
                            if (playlist.size > 1) {
                                append(" · 第 ")
                                append(currentIndex + 1)
                                append(" / ")
                                append(playlist.size)
                                append(" 个视频")
                            }
                        },
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    (resumeNotice ?: coverNotice)?.let { notice ->
                        Text(
                            notice,
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(
                    onClick = {
                        val seconds = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000.0
                        coverSaving = true
                        coverNotice = null
                        controlsVisible = true
                        viewModel.refreshThumbnail(entry, seconds) { result ->
                            coverSaving = false
                            controlsVisible = true
                            result.onSuccess {
                                coverNotice = "已设为封面（${formatCoverSeconds(seconds)} 秒）"
                            }.onFailure {
                                coverNotice = "设置封面失败：${it.message ?: "请稍后重试"}"
                            }
                        }
                    },
                    enabled = !coverSaving && playerError == null
                ) {
                    Text(
                        if (coverSaving) "设置中…" else "设为封面",
                        color = if (coverSaving) Color.White.copy(alpha = 0.55f) else Color.White
                    )
                }
            }
        }

        // 中间播放控制
        AnimatedVisibility(
            visible = controlsVisible && playerError == null,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { goToVideo(currentIndex - 1) },
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.large)
                        .size(46.dp)
                ) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = "上一个视频",
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = {
                        val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                        exoPlayer.seekTo(target)
                    },
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.large)
                        .size(50.dp)
                ) {
                    Icon(Icons.Default.Replay10, contentDescription = "后退 10 秒", tint = Color.White)
                }
                IconButton(
                    onClick = togglePlayback,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.extraLarge)
                        .size(64.dp)
                ) {
                    if (playbackState == Player.STATE_BUFFERING) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp)
                        )
                    } else {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val max = if (duration > 0) duration else Long.MAX_VALUE
                        val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(max)
                        exoPlayer.seekTo(target)
                    },
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.large)
                        .size(50.dp)
                ) {
                    Icon(Icons.Default.Forward10, contentDescription = "前进 10 秒", tint = Color.White)
                }
                IconButton(
                    onClick = { goToVideo(currentIndex + 1) },
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.large)
                        .size(46.dp)
                ) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = "下一个视频",
                        tint = Color.White
                    )
                }
            }
        }

        if (playbackState == Player.STATE_BUFFERING && playerError == null) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp)
                    .size(24.dp),
                strokeWidth = 2.dp
            )
        }

        if (playerError != null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "视频播放失败",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    playerError ?: "",
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                TextButton(onClick = {
                    playerError = null
                    exoPlayer.prepare()
                    exoPlayer.play()
                }) {
                    Text("重试", color = Color.White)
                }
            }
        }

        // 底部进度与音量、倍速、全屏控制
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    formatDurationMs(if (isSeeking) seekPosition else position),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium
                )
                val total = duration.coerceAtLeast(1L)
                Slider(
                    value = (if (isSeeking) seekPosition else position).coerceIn(0L, total).toFloat(),
                    onValueChange = {
                        isSeeking = true
                        seekPosition = it.toLong()
                    },
                    onValueChangeFinished = {
                        exoPlayer.seekTo(seekPosition.coerceIn(0L, duration.coerceAtLeast(0L)))
                        position = seekPosition
                        isSeeking = false
                    },
                    valueRange = 0f..total.toFloat(),
                    enabled = duration > 0,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    formatDurationMs(duration),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = {
                    if (volume > 0.01f) {
                        lastVolume = volume
                        volume = 0f
                    } else {
                        volume = lastVolume.coerceAtLeast(0.25f)
                    }
                    exoPlayer.volume = volume
                }) {
                    Icon(
                        if (volume <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (volume <= 0.01f) "取消静音" else "静音",
                        tint = Color.White
                    )
                }
                Slider(
                    value = volume,
                    onValueChange = {
                        volume = it
                        if (it > 0.01f) lastVolume = it
                        exoPlayer.volume = it
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.width(110.dp)
                )
                Text(
                    "${(volume * 100).toInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(38.dp)
                )
                TextButton(onClick = {
                    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                    val index = speeds.indexOfFirst { kotlin.math.abs(it - speed) < 0.001f }
                    speed = speeds[(index + 1) % speeds.size]
                    exoPlayer.setPlaybackSpeed(speed)
                }) {
                    Text(
                        if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x",
                        color = Color.White
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { fullscreen = !fullscreen }) {
                    Icon(
                        if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = if (fullscreen) "退出全屏" else "全屏",
                        tint = Color.White
                    )
                }
            }
        }
        }
    }
}


private fun savePlaybackProgress(exoPlayer: ExoPlayer, context: Context, root: String, path: String) {
    val state = exoPlayer.playbackState
    if (state != Player.STATE_READY && state != Player.STATE_BUFFERING && state != Player.STATE_ENDED) {
        return
    }
    if (state == Player.STATE_ENDED) {
        PlaybackProgressStore.clear(context, root, path)
        return
    }
    val rawDuration = exoPlayer.duration
    val durationMs = if (rawDuration == C.TIME_UNSET || rawDuration < 0) 0L else rawDuration
    if (durationMs <= 0L) {
        return
    }
    PlaybackProgressStore.save(context, root, path, exoPlayer.currentPosition.coerceAtLeast(0L), durationMs)
}

private fun formatCoverSeconds(seconds: Double): String =
    String.format(Locale.ROOT, "%.1f", seconds).removeSuffix(".0")

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}