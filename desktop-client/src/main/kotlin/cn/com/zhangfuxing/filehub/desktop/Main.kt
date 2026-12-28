package cn.com.zhangfuxing.filehub.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.app.MediaTarget
import cn.com.zhangfuxing.filehub.desktop.ui.components.TransferDialog
import cn.com.zhangfuxing.filehub.desktop.ui.screens.AppearanceScreen
import cn.com.zhangfuxing.filehub.desktop.ui.screens.BrowserScreen
import cn.com.zhangfuxing.filehub.desktop.ui.screens.ImageViewerScreen
import cn.com.zhangfuxing.filehub.desktop.ui.screens.LoginScreen
import cn.com.zhangfuxing.filehub.desktop.ui.screens.PlaybackPrefs
import cn.com.zhangfuxing.filehub.desktop.ui.screens.RootsManageScreen
import cn.com.zhangfuxing.filehub.desktop.ui.screens.ServerConfigScreen
import cn.com.zhangfuxing.filehub.desktop.ui.screens.VideoPlayerScreen
import cn.com.zhangfuxing.filehub.desktop.ui.theme.AppBackground
import cn.com.zhangfuxing.filehub.desktop.ui.theme.FileHubDesktopTheme
import javax.imageio.ImageIO

fun main() = application {
    val appState = remember { AppState() }
    DisposableEffect(Unit) {
        onDispose { appState.shutdown() }
    }

    val windowState = rememberWindowState(
        size = DpSize(1280.dp, 840.dp),
        position = WindowPosition.Aligned(Alignment.Center)
    )
    val baseUrl by appState.baseUrl.collectAsState()
    val auth by appState.auth.collectAsState()
    val serverInfo by appState.serverInfo.collectAsState()
    val appearance by appState.appearance.collectAsState()
    val mediaTarget by appState.mediaTarget.collectAsState()
    val showTransfer by appState.showTransferDialog.collectAsState()

    var showSettings by remember { mutableStateOf(false) }
    var showRoots by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    val playbackPrefs = remember { PlaybackPrefs() }
    val snackbarHostState = remember { SnackbarHostState() }

    val windowTitle = if (baseUrl.isBlank()) {
        "FileHub 桌面客户端"
    } else {
        "FileHub 桌面客户端 - $baseUrl"
    }

    Window(
        onCloseRequest = {
            appState.shutdown()
            exitApplication()
        },
        state = windowState,
        title = windowTitle
    ) {
        LaunchedEffect(Unit) {
            runCatching {
                Thread.currentThread().contextClassLoader?.getResourceAsStream("icons/file-hub.png")?.use { stream ->
                    ImageIO.read(stream)?.let { image -> window.iconImage = image }
                }
            }
        }
        LaunchedEffect(Unit) {
            appState.messages.collect { message ->
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(message)
            }
        }

        // 退出视频播放器时自动退出全屏
        LaunchedEffect(mediaTarget) {
            if (mediaTarget !is MediaTarget.VideoPlayer &&
                windowState.placement == WindowPlacement.Fullscreen
            ) {
                windowState.placement = WindowPlacement.Floating
            }
        }

        FileHubDesktopTheme {
            AppBackground(appearance) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        baseUrl.isBlank() -> {
                            ServerConfigScreen(
                                state = appState,
                                initialUrl = "",
                                showCancel = false,
                                onCancel = {},
                                onSaved = {}
                            )
                        }

                        showSettings -> {
                            ServerConfigScreen(
                                state = appState,
                                initialUrl = baseUrl,
                                showCancel = true,
                                onCancel = { showSettings = false },
                                onSaved = { showSettings = false }
                            )
                        }

                        showRoots -> {
                            RootsManageScreen(
                                state = appState,
                                onBack = { showRoots = false }
                            )
                        }

                        showAppearance -> {
                            AppearanceScreen(
                                state = appState,
                                onBack = { showAppearance = false }
                            )
                        }

                        auth.checking || (auth.enabled && !auth.authenticated) -> {
                            LoginScreen(
                                auth = auth,
                                baseUrl = baseUrl,
                                serverInfo = serverInfo,
                                onLogin = { username, password, ensureKey -> appState.login(username, password, ensureKey) },
                                onKeyLogin = { username -> appState.loginWithKey(username) },
                                onClearError = { appState.clearAuthError() },
                                onChangeServer = {
                                    showAppearance = false
                                    showRoots = false
                                    showSettings = true
                                }
                            )
                        }

                        else -> {
                            BrowserScreen(
                                state = appState,
                                onOpenSettings = {
                                    showRoots = false
                                    showAppearance = false
                                    showSettings = true
                                },
                                onOpenRoots = {
                                    showSettings = false
                                    showAppearance = false
                                    showRoots = true
                                },
                                onOpenAppearance = {
                                    showSettings = false
                                    showRoots = false
                                    showAppearance = true
                                }
                            )
                        }
                    }

                    val showMediaOverlay = !auth.checking && (!auth.enabled || auth.authenticated) &&
                        !showSettings && !showRoots && !showAppearance && baseUrl.isNotBlank()
                    if (showMediaOverlay) {
                        when (val target = mediaTarget) {
                        is MediaTarget.ImageViewer -> {
                            ImageViewerScreen(
                                state = appState,
                                images = target.images,
                                initialIndex = target.initialIndex,
                                onClose = { appState.closeMedia() }
                            )
                        }

                        is MediaTarget.VideoPlayer -> {
                            VideoPlayerScreen(
                                state = appState,
                                entry = target.entry,
                                videos = target.videos,
                                index = target.index,
                                prefs = playbackPrefs,
                                onSelectVideo = { appState.playVideoAt(it) },
                                onRequestFullscreen = { fullscreen ->
                                    windowState.placement = if (fullscreen) {
                                        WindowPlacement.Fullscreen
                                    } else {
                                        WindowPlacement.Floating
                                    }
                                },
                                onClose = { appState.closeMedia() }
                            )
                        }

                        null -> Unit
                        }
                    }

                    if (showTransfer && showMediaOverlay) {
                        TransferDialog(state = appState)
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp)
                    )
                }
            }
        }
    }
}
