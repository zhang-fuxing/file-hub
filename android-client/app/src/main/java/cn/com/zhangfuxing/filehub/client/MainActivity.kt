package cn.com.zhangfuxing.filehub.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import cn.com.zhangfuxing.filehub.client.ui.screens.BrowserScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.ImageViewerScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.RootsManageScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.ServerConfigScreen
import cn.com.zhangfuxing.filehub.client.ui.screens.VideoPlayerScreen
import cn.com.zhangfuxing.filehub.client.ui.theme.AppBackground
import cn.com.zhangfuxing.filehub.client.ui.theme.FileHubClientTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FileHubClientTheme {
                val viewModel: AppViewModel = viewModel()
                val baseUrl by viewModel.baseUrl.collectAsState()
                val appearance by viewModel.appearance.collectAsState()
                val mediaTarget by viewModel.mediaTarget.collectAsState()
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
                        when {
                        baseUrl.isBlank() -> {
                            ServerConfigScreen(
                                initialUrl = "",
                                showCancel = false,
                                onCancel = {},
                                onSave = { viewModel.saveServerBaseUrl(it) },
                                onTest = { url, callback -> viewModel.testServer(url, callback) }
                            )
                        }
                        mediaTarget is MediaTarget.ImageViewer -> {
                            val target = mediaTarget as MediaTarget.ImageViewer
                            ImageViewerScreen(
                                viewModel = viewModel,
                                images = target.images,
                                initialIndex = target.initialIndex,
                                onClose = { viewModel.closeMedia() }
                            )
                        }
                        mediaTarget is MediaTarget.VideoPlayer -> {
                            val target = mediaTarget as MediaTarget.VideoPlayer
                            VideoPlayerScreen(
                                viewModel = viewModel,
                                entry = target.entry,
                                onClose = { viewModel.closeMedia() }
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
                                onTest = { url, callback -> viewModel.testServer(url, callback) }
                            )
                        }
                        showAppearance -> {
                            AppearanceScreen(
                                viewModel = viewModel,
                                onBack = { showAppearance = false }
                            )
                        }
                        else -> {
                            val navController = rememberNavController()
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