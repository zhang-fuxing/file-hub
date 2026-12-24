package cn.com.zhangfuxing.filehub.desktop.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.media.VlcPlayerController
import cn.com.zhangfuxing.filehub.desktop.media.VlcSnapshot
import cn.com.zhangfuxing.filehub.desktop.util.formatDurationMs
import cn.com.zhangfuxing.filehub.desktop.util.formatSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 跨视频保留的播放偏好（音量与倍速）。 */
class PlaybackPrefs {
    var volume by mutableFloatStateOf(1f)
    var lastVolume by mutableFloatStateOf(1f)
    var speed by mutableFloatStateOf(1f)
}

private val VIDEO_SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

@Composable
fun VideoPlayerScreen(
    state: AppState,
    entry: FileEntry,
    videos: List<FileEntry>,
    index: Int,
    prefs: PlaybackPrefs,
    onSelectVideo: (Int) -> Unit,
    onRequestFullscreen: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val uiScope = rememberCoroutineScope()
    val latestOnClose by rememberUpdatedState(onClose)
    val latestOnSelectVideo by rememberUpdatedState(onSelectVideo)
    val latestOnRequestFullscreen by rememberUpdatedState(onRequestFullscreen)
    val latestEntry by rememberUpdatedState(entry)

    val playlist = remember(videos, entry) { videos.ifEmpty { listOf(entry) } }
    val currentIndex = remember(playlist, entry, index) {
        val found = playlist.indexOfFirst { it.root == entry.root && it.path == entry.path }
        when {
            found >= 0 -> found
            index in playlist.indices -> index
            else -> 0
        }
    }

    var attempt by remember(entry.root, entry.path) { mutableIntStateOf(0) }
    val url = remember(entry.root, entry.path, state.baseUrl.value) { state.mediaUrl(entry) }
    val controller = remember(entry.root, entry.path, attempt) {
        VlcPlayerController(url, (prefs.volume * 100).roundToInt(), prefs.speed)
    }

    var snap by remember(controller) {
        mutableStateOf(
            VlcSnapshot(
                stateName = "OPENING",
                playing = false,
                buffering = true,
                ended = false,
                failed = false,
                timeMs = 0L,
                durationMs = 0L,
                seekable = false
            )
        )
    }
    var initError by remember(controller) { mutableStateOf(controller.initError) }
    var controlsVisible by remember { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf(false) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPosition by remember { mutableLongStateOf(0L) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var seekDeltaSeconds by remember { mutableIntStateOf(0) }
    var seekHint by remember { mutableStateOf<String?>(null) }
    var coverSaving by remember { mutableStateOf(false) }
    var coverNotice by remember { mutableStateOf<String?>(null) }
    var coverNoticeError by remember { mutableStateOf(false) }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    DisposableEffect(Unit) {
        onDispose { latestOnRequestFullscreen(false) }
    }

    LaunchedEffect(controller) {
        initError = controller.initError
        isSeeking = false
        seekPreview = null
        seekHint = null
        coverNotice = null
        coverSaving = false
        controlsVisible = true
        if (controller.initError != null) {
            snap = snap.copy(buffering = false, failed = true, playing = false)
            return@LaunchedEffect
        }
        controller.startPlayback()
        while (isActive) {
            controller.snapshot()?.let { latest ->
                snap = latest
                if (!isSeeking) seekPosition = latest.timeMs
            }
            delay(200)
        }
    }

    LaunchedEffect(controller, prefs.volume) {
        if (controller.initError == null) controller.setVolume((prefs.volume * 100).roundToInt())
    }
    LaunchedEffect(controller, prefs.speed) {
        if (controller.initError == null) controller.setRate(prefs.speed)
    }

    LaunchedEffect(snap.ended, snap.failed, initError) {
        if (snap.ended || snap.failed || initError != null) controlsVisible = true
    }

    LaunchedEffect(controlsVisible, snap.playing, isSeeking, initError, snap.failed, seekPreview) {
        if (controlsVisible && snap.playing && !isSeeking && seekPreview == null &&
            initError == null && !snap.failed
        ) {
            delay(3500)
            controlsVisible = false
        }
    }

    LaunchedEffect(coverNotice) {
        if (coverNotice != null) {
            delay(3500)
            coverNotice = null
        }
    }

    LaunchedEffect(seekHint) {
        if (seekHint != null) {
            delay(1400)
            seekHint = null
        }
    }

    val togglePlay: () -> Unit = {
        if (initError == null && !snap.failed) {
            if (snap.playing) {
                controller.pause()
            } else if (snap.ended) {
                controller.replay()
            } else {
                controller.play()
            }
        }
        controlsVisible = true
    }

    val goToVideo: (Int) -> Unit = { targetIndex ->
        if (playlist.isNotEmpty()) {
            val next = Math.floorMod(targetIndex, playlist.size)
            if (next == currentIndex) {
                controller.replay()
                controlsVisible = true
            } else {
                latestOnSelectVideo(next)
            }
        }
    }

    val toggleFullscreen: () -> Unit = {
        fullscreen = !fullscreen
        latestOnRequestFullscreen(fullscreen)
        controlsVisible = true
    }

    // 画布鼠标手势：单击显示/隐藏控制栏、双击播放/暂停、按住左右拖动快进/快退
    DisposableEffect(controller) {
        val comp = controller.component
        var handler: MouseAdapter? = null
        if (comp != null) {
            val mouseHandler = object : MouseAdapter() {
                private var pressedX = 0
                private var pressedY = 0
                private var startPos = 0L
                private var dragging = false
                private var suppressClick = false
                private var canvasWidth = 1

                override fun mousePressed(e: MouseEvent) {
                    if (e.button == MouseEvent.BUTTON1) {
                        pressedX = e.x
                        pressedY = e.y
                        startPos = controller.currentTimeMs()
                        dragging = false
                        suppressClick = false
                        canvasWidth = comp.width.coerceAtLeast(1)
                    }
                }

                override fun mouseDragged(e: MouseEvent) {
                    val dx = (e.x - pressedX).toFloat()
                    val dy = (e.y - pressedY).toFloat()
                    if (!dragging && abs(dx) > 12f && abs(dx) > abs(dy)) {
                        dragging = true
                        controlsVisible = true
                    }
                    if (dragging) {
                        val length = controller.durationMs()
                        val span = if (length > 0L) length.coerceIn(15_000L, 120_000L) else 60_000L
                        val delta = (dx / canvasWidth * span).toLong()
                        val target = if (length > 0L) {
                            (startPos + delta).coerceIn(0L, length)
                        } else {
                            (startPos + delta).coerceAtLeast(0L)
                        }
                        seekPreview = target
                        seekDeltaSeconds = ((target - startPos) / 1000L).toInt()
                    }
                }

                override fun mouseReleased(e: MouseEvent) {
                    if (dragging) {
                        val target = seekPreview ?: startPos
                        controller.seekTo(target)
                        snap = snap.copy(timeMs = target)
                        seekPosition = target
                        val seconds = ((target - startPos) / 1000L).toInt()
                        seekHint = buildString {
                            when {
                                seconds > 0 -> append("快进 +${seconds} 秒")
                                seconds < 0 -> append("快退 ${-seconds} 秒")
                                else -> append("已跳转")
                            }
                            append("：${formatDurationMs(target)} / ${formatDurationMs(snap.durationMs)}")
                        }
                        seekPreview = null
                        dragging = false
                        suppressClick = true
                    }
                }

                override fun mouseClicked(e: MouseEvent) {
                    if (suppressClick) {
                        suppressClick = false
                        return
                    }
                    if (e.clickCount >= 2) {
                        togglePlay()
                        controlsVisible = true
                    } else {
                        controlsVisible = !controlsVisible
                    }
                }
            }
            comp.addMouseListener(mouseHandler)
            comp.addMouseMotionListener(mouseHandler)
            handler = mouseHandler
        }

        val dispatcher = KeyEventDispatcher { event ->
            if (event.id != KeyEvent.KEY_PRESSED) {
                false
            } else {
                when (event.keyCode) {
                    KeyEvent.VK_ESCAPE -> {
                        if (fullscreen) {
                            fullscreen = false
                            latestOnRequestFullscreen(false)
                        } else {
                            latestOnClose()
                        }
                        true
                    }

                    KeyEvent.VK_SPACE -> {
                        togglePlay()
                        true
                    }

                    KeyEvent.VK_LEFT -> {
                        if (initError == null && !snap.failed) {
                            val target = (controller.currentTimeMs() - 5000L).coerceAtLeast(0L)
                            controller.seekTo(target)
                            snap = snap.copy(timeMs = target)
                            seekPosition = target
                        }
                        true
                    }

                    KeyEvent.VK_RIGHT -> {
                        if (initError == null && !snap.failed) {
                            val length = controller.durationMs()
                            val wanted = controller.currentTimeMs() + 5000L
                            val target = if (length > 0L) wanted.coerceAtMost(length) else wanted
                            controller.seekTo(target)
                            snap = snap.copy(timeMs = target)
                            seekPosition = target
                        }
                        true
                    }

                    KeyEvent.VK_UP -> {
                        prefs.volume = (prefs.volume + 0.05f).coerceAtMost(1f)
                        if (prefs.volume > 0.01f) prefs.lastVolume = prefs.volume
                        true
                    }

                    KeyEvent.VK_DOWN -> {
                        prefs.volume = (prefs.volume - 0.05f).coerceAtLeast(0f)
                        if (prefs.volume > 0.01f) prefs.lastVolume = prefs.volume
                        true
                    }

                    KeyEvent.VK_F -> {
                        toggleFullscreen()
                        true
                    }

                    KeyEvent.VK_PAGE_UP -> {
                        goToVideo(currentIndex - 1)
                        true
                    }

                    KeyEvent.VK_PAGE_DOWN -> {
                        goToVideo(currentIndex + 1)
                        true
                    }

                    else -> false
                }
            }
        }
        val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        manager.addKeyEventDispatcher(dispatcher)
        onDispose {
            manager.removeKeyEventDispatcher(dispatcher)
            if (comp != null && handler != null) {
                comp.removeMouseListener(handler)
                comp.removeMouseMotionListener(handler)
            }
        }
    }

    val displayPosition = (if (isSeeking) seekPosition else snap.timeMs).coerceAtLeast(0L)
    val durationForSlider = snap.durationMs.coerceAtLeast(1L)
    val errorText = initError
    val playbackFailed = errorText == null && snap.failed
    val showVideoSurface = errorText == null && !playbackFailed && controller.component != null

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (controlsVisible) {
                VideoTopBar(
                    entry = entry,
                    playlistSize = playlist.size,
                    currentIndex = currentIndex,
                    buffering = snap.buffering && errorText == null && !playbackFailed,
                    seekPreview = seekPreview,
                    seekDeltaSeconds = seekDeltaSeconds,
                    seekHint = seekHint,
                    snapDurationMs = snap.durationMs,
                    coverSaving = coverSaving,
                    coverNotice = coverNotice,
                    coverNoticeError = coverNoticeError,
                    coverEnabled = errorText == null && !playbackFailed,
                    onBack = onClose,
                    onSetCover = {
                        val seconds = displayPosition / 1000.0
                        coverSaving = true
                        coverNotice = null
                        uiScope.launch {
                            val result = state.refreshThumbnail(latestEntry, seconds)
                            coverSaving = false
                            result.onSuccess { info ->
                                coverNoticeError = false
                                coverNotice = "已设为封面（${formatCoverSeconds(info.frameTimeSeconds ?: seconds)} 秒）"
                            }.onFailure {
                                coverNoticeError = true
                                coverNotice = "设置封面失败：${it.message ?: "请稍后重试"}"
                            }
                        }
                    }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black)
            ) {
                when {
                    showVideoSurface -> {
                        key(controller) {
                            SwingPanel(
                                modifier = Modifier.fillMaxSize(),
                                background = Color.Black,
                                factory = {
                                    controller.component ?: javax.swing.JPanel().apply {
                                        background = java.awt.Color.BLACK
                                    }
                                }
                            )
                        }
                    }

                    else -> {
                        PlaybackErrorPanel(
                            message = if (errorText != null) {
                                errorText
                            } else {
                                "视频播放失败。可能是网络不可达、文件已删除，或 VLC 不支持该视频编码。\n（VLC 状态：${snap.stateName}）"
                            },
                            canRetry = true,
                            onRetry = { attempt += 1 },
                            onBack = onClose
                        )
                    }
                }
            }

            if (controlsVisible && errorText == null && !playbackFailed) {
                // 中间播放控制
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1018))
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { goToVideo(currentIndex - 1) },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "上一个视频", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            val target = (displayPosition - 10_000L).coerceAtLeast(0L)
                            controller.seekTo(target)
                            snap = snap.copy(timeMs = target)
                            seekPosition = target
                        },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "后退 10 秒", tint = Color.White)
                    }
                    IconButton(
                        onClick = togglePlay,
                        modifier = Modifier.size(58.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
                    ) {
                        if (snap.buffering) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        } else {
                            Icon(
                                if (snap.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (snap.playing) "暂停" else "播放",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val length = snap.durationMs
                            val wanted = displayPosition + 10_000L
                            val target = if (length > 0L) wanted.coerceAtMost(length) else wanted
                            controller.seekTo(target)
                            snap = snap.copy(timeMs = target)
                            seekPosition = target
                        },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "前进 10 秒", tint = Color.White)
                    }
                    IconButton(
                        onClick = { goToVideo(currentIndex + 1) },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Icon(Icons.Default.SkipNext, contentDescription = "下一个视频", tint = Color.White)
                    }
                }

                // 底部进度、音量、倍速、全屏
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1018))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            formatDurationMs(displayPosition),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = displayPosition.toFloat().coerceIn(0f, durationForSlider.toFloat()),
                            onValueChange = {
                                isSeeking = true
                                seekPosition = it.toLong()
                            },
                            onValueChangeFinished = {
                                val length = snap.durationMs
                                val target = if (length > 0L) seekPosition.coerceIn(0L, length) else seekPosition.coerceAtLeast(0L)
                                controller.seekTo(target)
                                snap = snap.copy(timeMs = target)
                                seekPosition = target
                                isSeeking = false
                            },
                            valueRange = 0f..durationForSlider.toFloat(),
                            enabled = snap.durationMs > 0L,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            formatDurationMs(snap.durationMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                if (prefs.volume > 0.01f) {
                                    prefs.lastVolume = prefs.volume
                                    prefs.volume = 0f
                                } else {
                                    prefs.volume = prefs.lastVolume.coerceAtLeast(0.25f)
                                }
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                if (prefs.volume <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (prefs.volume <= 0.01f) "取消静音" else "静音",
                                tint = Color.White
                            )
                        }
                        Slider(
                            value = prefs.volume,
                            onValueChange = {
                                prefs.volume = it
                                if (it > 0.01f) prefs.lastVolume = it
                                controller.setVolume((it * 100).roundToInt())
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.width(120.dp)
                        )
                        Text(
                            "${(prefs.volume * 100).roundToInt()}%",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(40.dp)
                        )
                        TextButton(onClick = {
                            val indexOfSpeed = VIDEO_SPEEDS.indexOfFirst { abs(it - prefs.speed) < 0.001f }
                            prefs.speed = VIDEO_SPEEDS[(indexOfSpeed + 1).mod(VIDEO_SPEEDS.size)]
                            controller.setRate(prefs.speed)
                        }) {
                            Text(formatSpeed(prefs.speed), color = Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "←/→ 5秒 · 空格 播放 · 拖动画面快进",
                            color = Color.White.copy(alpha = 0.45f),
                            style = MaterialTheme.typography.labelSmall
                        )
                        IconButton(onClick = toggleFullscreen, modifier = Modifier.size(38.dp)) {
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
}

@Composable
private fun VideoTopBar(
    entry: FileEntry,
    playlistSize: Int,
    currentIndex: Int,
    buffering: Boolean,
    seekPreview: Long?,
    seekDeltaSeconds: Int,
    seekHint: String?,
    snapDurationMs: Long,
    coverSaving: Boolean,
    coverNotice: String?,
    coverNoticeError: Boolean,
    coverEnabled: Boolean,
    onBack: () -> Unit,
    onSetCover: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0D1420))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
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
                    if (playlistSize > 1) {
                        append(" · 第 ${currentIndex + 1} / $playlistSize 个视频")
                    }
                    if (buffering) append(" · 缓冲中…")
                },
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelSmall
            )
            val dragHint = seekPreview?.let { preview ->
                val prefix = when {
                    seekDeltaSeconds > 0 -> "快进 +${seekDeltaSeconds} 秒"
                    seekDeltaSeconds < 0 -> "快退 ${-seekDeltaSeconds} 秒"
                    else -> "拖动调整进度"
                }
                "$prefix  ${formatDurationMs(preview)} / ${formatDurationMs(snapDurationMs)}"
            }
            val shownHint = dragHint ?: seekHint
            if (shownHint != null) {
                Text(
                    shownHint,
                    color = Color(0xFF9AD0FF),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (coverNotice != null) {
                Text(
                    coverNotice,
                    color = if (coverNoticeError) Color(0xFFFF8A80) else Color(0xFF8EE6B0),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        TextButton(onClick = onSetCover, enabled = coverEnabled && !coverSaving) {
            Text(
                if (coverSaving) "设置中…" else "设为封面",
                color = if (coverEnabled && !coverSaving) Color.White else Color.White.copy(alpha = 0.45f)
            )
        }
    }
}

@Composable
private fun PlaybackErrorPanel(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.BrokenImage,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text("无法播放视频", color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (canRetry) {
                Button(onClick = onRetry) { Text("重试") }
            }
            OutlinedButton(onClick = onBack) { Text("返回文件列表", color = Color.White) }
        }
    }
}

private fun formatCoverSeconds(seconds: Double): String =
    String.format(Locale.ROOT, "%.1f", seconds).removeSuffix(".0")

private fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"
