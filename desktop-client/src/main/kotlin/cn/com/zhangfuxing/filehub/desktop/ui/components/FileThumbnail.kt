package cn.com.zhangfuxing.filehub.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.util.isDirectory
import cn.com.zhangfuxing.filehub.desktop.util.isImage
import cn.com.zhangfuxing.filehub.desktop.util.isVideo

/**
 * 文件/目录缩略图。远程缩略图加载失败时回退到对应类型图标。
 * 目录只有服务端启用文件夹缩略图且传入缩略图地址时才请求，否则直接显示文件夹图标。
 */
@Composable
fun FileThumbnail(
    entry: FileEntry,
    url: String?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 26.dp
) {
    val containerModifier = modifier
        .clip(RoundedCornerShape(10.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
    Box(modifier = containerModifier, contentAlignment = Alignment.Center) {
        when {
            entry.isDirectory() -> {
                val folderIcon: @Composable () -> Unit = {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = Color(0xFFF0A32E),
                        modifier = Modifier.size(iconSize)
                    )
                }
                if (url != null) {
                    RemoteImage(
                        url = url,
                        contentDescription = entry.name,
                        modifier = Modifier.fillMaxSize(),
                        loading = folderIcon,
                        error = folderIcon
                    )
                } else {
                    folderIcon()
                }
            }

            entry.isImage() -> {
                val fallback: @Composable () -> Unit = {
                    Icon(
                        Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(iconSize)
                    )
                }
                RemoteImage(
                    url = url,
                    contentDescription = entry.name,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    },
                    error = fallback
                )
            }

            entry.isVideo() -> {
                val fallback: @Composable () -> Unit = {
                    Icon(
                        Icons.Default.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(iconSize)
                    )
                }
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    RemoteImage(
                        url = url,
                        contentDescription = entry.name,
                        modifier = Modifier.fillMaxSize(),
                        loading = fallback,
                        error = fallback
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "视频",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            else -> {
                Icon(
                    Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}
