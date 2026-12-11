package com.abyss.tools.feature.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.abyss.tools.feature.downloader.engine.TaskSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * N-DL-001 FR-014 —— 下载前台服务。
 *
 * 存活语义：**用户发起型、非常驻** —— 只由 UI 前台动作（新建 / 继续）
 * `startForegroundService` 拉起；任务全部到达终态后自停。无
 * BOOT_COMPLETED、无周期任务（与 N-BG-009 同纪律）。targetSdk 28 豁免期
 * 不声明 foregroundServiceType；升 target 时按 N-CMP-002 清单整组
 * 改造（建议 dataSync）。
 */
class DownloaderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForeground(NOTIFICATION_ID, buildNotification("任务启动中"))
        val repo = DownloaderRepository.get(this)
        collectJob = serviceScope.launch {
            repo.snapshots.collect { list ->
                if (list.none { it.state.isActive }) {
                    stopSelf()
                } else {
                    val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                    runCatching { nm.notify(NOTIFICATION_ID, buildNotification(summarize(list))) }
                }
            }
        }
    }

    override fun onDestroy() {
        collectJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    /** 聚合摘要：首个活跃任务名 + 百分比 + 活跃数（通知单行口径）。 */
    private fun summarize(list: List<TaskSnapshot>): String {
        val active = list.filter { it.state.isActive }
        val first = active.firstOrNull() ?: return "全部任务已结束"
        val percent = if (first.totalBytes > 0) {
            (first.receivedBytes * 100 / first.totalBytes).toInt()
        } else {
            0
        }
        return if (active.size > 1) {
            "${first.fileName} $percent% · 共${active.size}个任务"
        } else {
            "${first.fileName} $percent%"
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "下载任务",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "多线程下载进行中"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val smallIcon = applicationInfo.icon.takeIf { it != 0 }
            ?: android.R.drawable.sym_def_app_icon
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val content = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle("多线程下载器")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        if (content != null) builder.setContentIntent(content)
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "abyss_downloader"
        private const val NOTIFICATION_ID = 40_10

        /** 仅在 UI 前台动作（新建 / 继续）时调用（FR-014 拉起点纪律）。 */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, DownloaderService::class.java))
        }
    }
}
