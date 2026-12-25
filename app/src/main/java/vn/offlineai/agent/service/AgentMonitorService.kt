package vn.offlineai.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.R
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.ui.MainActivity

/**
 * Foreground Service duy trì Persistent Notification hiển thị trạng thái bảo vệ
 * và cung cấp nút bấm [KILL SWITCH] khẩn cấp mọi lúc ngay trên thanh thông báo.
 */
class AgentMonitorService : Service() {

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_MONITOR) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            isRunning = false
            return START_NOT_STICKY
        }

        val notification = buildPersistentNotification()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            AgentLogBus.error("MonitorService", "Không thể hiển thị Persistent Notification: ${err.message}")
        }

        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Bảo vệ & Kill Switch (Offline AI Agent)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Hiển thị trạng thái DRY_RUN và nút dừng khẩn cấp Kill Switch."
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildPersistentNotification(): Notification {
        val settings = AgentApp.instance.configRepository.settings.value

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val killIntent = Intent(this, KillSwitchReceiver::class.java).apply {
            action = KillSwitchReceiver.ACTION_KILL_SWITCH
        }
        val killPendingIntent = PendingIntent.getBroadcast(
            this,
            101,
            killIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            settings.killSwitchActive -> "ĐÃ KHÓA KHẨN CẤP (KILL SWITCH)"
            settings.dryRun -> "Offline AI Agent • Chế độ DRY-RUN (An toàn)"
            else -> "Offline AI Agent • ĐANG CHẠY THẬT"
        }

        val statusText = when {
            settings.killSwitchActive -> "Mọi tác vụ AI & Accessibility đã bị ngắt hoàn toàn."
            else -> "Auto-Reply: ${if (settings.autoReplyEnabled) "BẬT" else "TẮT"} | SafetyGuard: Đang bảo vệ"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)

        if (!settings.killSwitchActive) {
            builder.addAction(
                android.R.drawable.ic_delete,
                "KILL SWITCH (DỪNG NGAY)",
                killPendingIntent
            )
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "offline_ai_guard_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP_MONITOR = "vn.offlineai.agent.ACTION_STOP_MONITOR"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, AgentMonitorService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                AgentLogBus.error("MonitorService", "Lỗi khởi chạy dịch vụ giám sát: ${err.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, AgentMonitorService::class.java).apply {
                    action = ACTION_STOP_MONITOR
                }
                context.startService(intent)
            }
        }

        fun refreshNotificationIfRunning(context: Context) {
            if (isRunning) {
                start(context)
            }
        }
    }
}
