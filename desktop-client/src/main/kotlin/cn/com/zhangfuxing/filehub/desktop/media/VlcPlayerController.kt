package cn.com.zhangfuxing.filehub.desktop.media

import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.State
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent
import java.awt.Component
import javax.swing.Timer

data class VlcSnapshot(
    val stateName: String,
    val playing: Boolean,
    val buffering: Boolean,
    val ended: Boolean,
    val failed: Boolean,
    val timeMs: Long,
    val durationMs: Long,
    val seekable: Boolean
)

/**
 * VLCJ 播放控制器。每次播放一个视频创建一个实例，释放时调用 [release]。
 * 初始化失败（例如本机未安装 VLC / libVLC）不会抛出，而是记录到 [initError]，由界面友好提示。
 */
class VlcPlayerController(
    private val url: String,
    initialVolumePercent: Int,
    initialRate: Float
) {
    private var mediaComponent: EmbeddedMediaPlayerComponent? = null
    val initError: String?

    @Volatile
    private var eventError: Boolean = false

    @Volatile
    private var eventEnded: Boolean = false

    @Volatile
    private var startRequested: Boolean = false

    @Volatile
    private var released: Boolean = false

    private var startAttempts: Int = 0

    /**
     * VLCJ 要求视频画布已显示（displayable）后才能开始播放。
     * Compose 的 SwingPanel 在组合完成、窗口显示后才会让画布 displayable，
     * 因此这里用 Swing 定时器等待画布就绪后再真正调用 play。
     */
    private val startTimer = Timer(50) { attemptStart() }.apply {
        isRepeats = true
        isCoalesce = true
    }

    val component: Component?
        get() = mediaComponent

    init {
        var failure: String? = null
        try {
            VlcSupport.locateVlcHome()?.let { VlcSupport.ensureLibraryPath(it) }
            val created = EmbeddedMediaPlayerComponent(
                "--no-video-title-show",
                "--quiet",
                "--no-osd",
                "--no-snapshot-preview",
                "--no-metadata-network-access"
            )
            mediaComponent = created
            val player = created.mediaPlayer()
            player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun opening(mediaPlayer: MediaPlayer?) {
                    eventError = false
                    eventEnded = false
                }

                override fun playing(mediaPlayer: MediaPlayer?) {
                    eventError = false
                    eventEnded = false
                }

                override fun error(mediaPlayer: MediaPlayer?) {
                    eventError = true
                }

                override fun finished(mediaPlayer: MediaPlayer?) {
                    eventEnded = true
                }
            })
            player.audio().setVolume(initialVolumePercent.coerceIn(0, 100))
            player.controls().setRate(initialRate)
        } catch (t: Throwable) {
            runCatching { mediaComponent?.release() }
            mediaComponent = null
            failure = "未找到可用的 VLC（libVLC）运行库。\n请先安装 VLC，或设置环境变量 FILE_HUB_VLC_HOME（启动参数 -Dfilehub.vlc.home）指向 VLC 安装目录后重试。\n原始错误：${t.message ?: t.javaClass.simpleName}"
        }
        initError = failure
    }

    private fun player() = mediaComponent?.mediaPlayer()

    /** 请求在画布可显示后开始播放（可重复调用）。 */
    fun startPlayback() {
        if (released || initError != null) return
        startRequested = true
        startAttempts = 0
        attemptStart()
    }

    private fun attemptStart() {
        if (released || !startRequested) {
            startTimer.stop()
            return
        }
        val comp = mediaComponent
        val surface = comp?.videoSurfaceComponent()
        // 必须等到真正的视频画布（canvas）完成显示与布局后再播放，
        // 仅判断外层组件 isDisplayable 可能过早，VLC 会静默不开始播放。
        val ready = comp != null && comp.isDisplayable &&
            surface != null && surface.isDisplayable && surface.isShowing &&
            surface.width > 0 && surface.height > 0
        if (!ready) {
            // 画布还未进入可见窗口，稍后重试（最多等待约 30 秒）
            if (++startAttempts > 600) {
                startRequested = false
                startTimer.stop()
                eventError = true
            } else if (!startTimer.isRunning) {
                startTimer.start()
            }
            return
        }
        startRequested = false
        startTimer.stop()
        try {
            eventError = false
            eventEnded = false
            comp.mediaPlayer().media().play(url)
        } catch (t: Throwable) {
            // 播放启动失败时标记错误，由界面提供「重试」
            eventError = true
        }
    }

    fun play() {
        safe {
            eventEnded = false
            player()?.controls()?.play()
        }
    }

    fun pause() = safe { player()?.controls()?.pause() }

    fun replay() {
        safe {
            eventError = false
            eventEnded = false
            seekTo(0L)
            player()?.controls()?.play()
        }
    }

    fun seekTo(positionMs: Long) = safe {
        val p = player() ?: return@safe
        val length = p.status().length()
        val clamped = if (length > 0) positionMs.coerceIn(0L, length) else positionMs.coerceAtLeast(0L)
        p.controls().setTime(clamped)
    }

    fun setVolume(percent: Int) = safe {
        player()?.audio()?.setVolume(percent.coerceIn(0, 100))
    }

    fun setRate(rate: Float) = safe {
        player()?.controls()?.setRate(rate.coerceIn(0.25f, 4f))
    }

    fun retry() {
        eventError = false
        eventEnded = false
        if (released || initError != null) return
        startPlayback()
    }

    fun snapshot(): VlcSnapshot? {
        val p = player() ?: return null
        return runCatching {
            val status = p.status()
            val state = status.state()
            VlcSnapshot(
                stateName = state.name,
                playing = state == State.PLAYING,
                buffering = state == State.OPENING || state == State.BUFFERING,
                ended = eventEnded || state == State.ENDED,
                failed = eventError || state == State.ERROR,
                timeMs = status.time().coerceAtLeast(0L),
                durationMs = status.length().coerceAtLeast(0L),
                seekable = status.isSeekable()
            )
        }.getOrNull()
    }

    fun currentTimeMs(): Long = snapshot()?.timeMs ?: 0L

    fun durationMs(): Long = snapshot()?.durationMs ?: 0L

    fun release() {
        released = true
        startRequested = false
        runCatching { startTimer.stop() }
        val comp = mediaComponent
        mediaComponent = null
        runCatching { comp?.release() }
    }

    private inline fun safe(block: () -> Unit) {
        runCatching(block)
    }
}
