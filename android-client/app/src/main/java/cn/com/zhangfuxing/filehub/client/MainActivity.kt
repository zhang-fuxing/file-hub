package cn.com.zhangfuxing.filehub.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import cn.com.zhangfuxing.filehub.client.ui.MediaTarget
import cn.com.zhangfuxing.filehub.client.ui.screens.AppearanceScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.AudioPlayerScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.BrowserScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.DocumentPreviewScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.ImageViewerScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.LoginScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.RootsManageScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.ServerConfigScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.TextPreviewScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.VideoPlayerScreen
import cn.com.zhangfuxing.filehub.client.ui.theme.AppBackground
import cn.com.zhangfuxing.filehub.client.ui.theme.FileHubClientTheme
import cn.com.zhangfuxing.filehub.client.util.TransferKeepAlive

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FileHubClientTheme {
                val viewModel: AppViewModel = viewModel()
                val baseUrl by viewModel.baseUrl.collectAsState()
                val auth by viewModel.auth.collectAsState()
                val serverInfo by viewModel.serverInfo.collectAsState()
                val serverHistory by viewModel.serverHistory.collectAsState()
                val appearance by viewModel.appearance.collectAsState()
                val mediaTarget by viewModel.mediaTarget.collectAsState()
                val uploadTasks by viewModel.uploadTasks.collectAsState()
                val downloadTasks by viewModel.downloadTasks.collectAsState()
                val transfersActive = remember(uploadTasks, downloadTasks) {
                    TransferKeepAlive.compute(uploadTasks, downloadTasks).active
                }
                LaunchedEffect(transfersActive) {
                    if (transfersActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val snackbarHostState = remember { SnackbarHostState() }
                var showSettings by remember { mutableStateOf(false) }
                var showAppearance by remember { mutableStateOf(false) }
                BackHandler(enabled = showSettings) { showSettings = false }
                BackHandler(enabled = showAppearance) { showAppearance = false }

                LaunchedEffect(Unit) {
                    viewModel.messages.collect { message ->
                        snackbarHostState.showSnackbar(message)
                    }
                }

                AppBackground(appearance = appearance) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val navController = rememberNavController()
                        when {
                        baseUrl.isBlank() -> {
                            ServerConfigScreen(
                                initialUrl = "",
                                showCancel = false,
                                onCancel = {},
                                onSave = { viewModel.saveServerBaseUrl(it) },
                                onTest = { url, callback -> viewModel.testServer(url, callback) },
                                history = serverHistory,
                                onRemoveHistory = { viewModel.removeServerFromHistory(it) },
                                serverInfo = serverInfo
                            )
                        }
                        showSettings -> {
                            ServerConfigScreen(
                                initialUrl = baseUrl,
                                showCancel = true,
                                onCancel = { showSettings = false },
                                onSave = { input ->
                                    val saved = viewModel.saveServerBaseUrl(input)
                                    if (saved) {
                                        showSettings = false
                                    }
                                    saved
                                },
                                onTest = { url, callback -> viewModel.testServer(url, callback) },
                                history = serverHistory,
                                onRemoveHistory = { viewModel.removeServerFromHistory(it) },
                                authEnabled = auth.enabled,
                                authAuthenticated = auth.authenticated,
                                clearingLoginKeys = auth.keyBusy,
                                onClearLoginKeys = { viewModel.clearAllLoginKeys() },
                                serverInfo = serverInfo
                            )
                        }
                        showAppearance -> {
                            AppearanceScreen(
                                viewModel = viewModel,
                                onBack = { showAppearance = false }
                            )
                        }
                        auth.checking || (auth.enabled && !auth.authenticated) -> {
                            LoginScreen(
                                auth = auth,
                                baseUrl = baseUrl,
                                serverInfo = serverInfo,
                                onLogin = { username, password, rememberDevice ->
                                    viewModel.login(username, password, rememberDevice)
                                },
                                onKeyLogin = { username -> viewModel.loginWithKey(username) },
                                onRemoveLocalAccount = { keyId -> viewModel.clearLocalLoginKeyRecord(keyId) },
                                shouldRememberAccount = { username -> viewModel.shouldRememberAccount(username) },
                                onClearError = { viewModel.clearAuthError() },
                                onChangeServer = { showSettings = true }
                            )
                        }
                        else -> {
                            // 主浏览界面始终保持在组合树中，图片/视频查看器只作为覆盖层显示，
                            // 这样关闭媒体后目录、搜索状态与滚动位置都不会丢失。
                            NavHost(
                                navController = navController,
                                startDestination = "browser"
                            ) {
                                composable("browser") {
                                    BrowserScreen(
                                        viewModel = viewModel,
                                        onOpenRootsManage = { navController.navigate("roots") },
                                        onOpenSettings = { showSettings = true },
                                        onOpenAppearance = { showAppearance = true }
                                    )
                                }
                                composable("roots") {
                                    RootsManageScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() }
                                    )
                                }
                            }
                            when (val target = mediaTarget) {
                                is MediaTarget.ImageViewer -> {
                                    ImageViewerScreen(
                                        viewModel = viewModel,
                                        images = target.images,
                                        initialIndex = target.initialIndex,
                                        onClose = { viewModel.closeMedia() }
                                    )
                                }
                                is MediaTarget.VideoPlayer -> {
                                    VideoPlayerScreen(
                                        viewModel = viewModel,
                                        entry = target.entry,
                                        videos = target.videos,
                                        index = target.index,
                                        onSelectVideo = { viewModel.playVideoAt(it) },
                                        onClose = { viewModel.closeMedia() }
                                    )
                                }
                                is MediaTarget.AudioPlayer -> {
                                    AudioPlayerScreen(
                                        viewModel = viewModel,
                                        entry = target.entry,
                                        onClose = { viewModel.closeMedia() }
                                    )
                                }
                                is MediaTarget.TextPreview -> {
                                    TextPreviewScreen(
                                        viewModel = viewModel,
                                        entry = target.entry,
                                        onClose = { viewModel.closeMedia() }
                                    )
                                }
                                is MediaTarget.DocumentPreview -> {
                                    DocumentPreviewScreen(
                                        viewModel = viewModel,
                                        entry = target.entry,
                                        onClose = { viewModel.closeMedia() }
                                    )
                                }
                                null -> Unit
                            }
                        }
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                    }
                }
            }
        }
    }
}