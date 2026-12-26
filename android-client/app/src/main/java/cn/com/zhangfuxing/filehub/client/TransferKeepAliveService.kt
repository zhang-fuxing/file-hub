package cn.com.zhangfuxing.filehub.client

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * 大文件传输期间的前台服务：显示常驻进度通知并持有 CPU 唤醒锁，
 * 避免上传/下载切到后台后被系统回收或进入休眠而中断。
 */
class TransferKeepAliveService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "FileHub:TransferKeepAlive"
        ).apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uploads = intent?.getIntExtra(EXTRA_UPLOADS, 0) ?: 0
        val downloads = intent?.getIntExtra(EXTRA_DOWNLOADS, 0) ?: 0
        val percent = intent?.getIntExtra(EXTRA_PERCENT, -1) ?: -1
        if (uploads + downloads <= 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        val text = buildString {
            if (uploads > 0) append("上传中 ").append(uploads).append(" 个任务")
            if (downloads > 0) {
                if (isNotEmpty()) append(" · ")
                append("下载中 ").append(downloads).append(" 个任务")
            }
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_transfer)
            .setContentTitle("FileHub 正在传输")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp)
            .setProgress(0, 0, true)
        if (percent in 0..100) {
            builder.setProgress(100, percent, false)
        }
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "transfer_keepalive"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val EXTRA_UPLOADS = "uploads"
        private const val EXTRA_DOWNLOADS = "downloads"
        private const val EXTRA_PERCENT = "percent"

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "传输任务",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "上传/下载进行中的常驻通知"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        /**
         * 根据当前活跃传输数量启动、更新或停止前台服务。
         * 后台启动受限（Android 12+）时静默忽略，不影响传输本身。
         */
        fun update(context: Context, uploads: Int, downloads: Int, percent: Int) {
            val app = context.applicationContext
            val intent = Intent(app, TransferKeepAliveService::class.java).apply {
                putExtra(EXTRA_UPLOADS, uploads)
                putExtra(EXTRA_DOWNLOADS, downloads)
                putExtra(EXTRA_PERCENT, percent)
            }
            try {
                if (uploads + downloads <= 0) {
                    app.stopService(intent)
                } else {
                    ensureChannel(app)
                    ContextCompat.startForegroundService(app, intent)
                }
            } catch (_: Exception) {
                // 忽略：例如 Android 12+ 后台启动限制、未授予前台服务权限等
            }
        }
    }
}
