package vn.offlineai.agent.trigger

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.R
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.ui.MainActivity

/**
 * Giám sát kết nối Wi-Fi cục bộ (không truy cập Internet):
 * Khi điện thoại kết nối về Wi-Fi nhà -> Tự động tắt Auto-Reply và hiển thị
 * Bảng tóm tắt các tin nhắn đã bỏ lỡ trong lúc đi đường.
 */
class WifiHomeMonitor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var registered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            super.onAvailable(network)
            handleWifiConnected()
        }
    }

    fun startMonitoring() {
        if (registered) return
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(request, networkCallback)
            registered = true
        }.onFailure {
            AgentLogBus.info("WifiTrigger", "Không đăng ký được Wi-Fi monitor: ${it.message}")
        }
    }

    private fun handleWifiConnected() {
        val app = runCatching { AgentApp.instance }.getOrNull() ?: return
        val settings = app.configRepository.settings.value
        if (!settings.homeWifiAutoOffEnabled || settings.killSwitchActive) return

        val currentSsid = readCurrentSsidSafe()
        val configuredSsid = settings.homeWifiSsid.trim()

        // Nếu người dùng nhập tên Wi-Fi nhà cụ thể thì đối chiếu; nếu để trống hoặc "*" thì áp dụng cho mọi Wi-Fi khi về nhà
        val matchesHome = configuredSsid.isEmpty() ||
            configuredSsid == "*" ||
            (currentSsid.isNotBlank() && currentSsid.equals(configuredSsid, ignoreCase = true))

        if (!matchesHome) return

        triggerArrivedHomeRoutine(
            wifiLabel = currentSsid.ifBlank { configuredSsid.ifBlank { "Wi-Fi Nhà" } }
        )
    }

    fun triggerArrivedHomeRoutine(wifiLabel: String = "Wi-Fi Nhà") {
        val app = AgentApp.instance
        val settings = app.configRepository.settings.value

        if (settings.autoReplyEnabled) {
            app.configRepository.setAutoReplyEnabled(false)
            AgentLogBus.action(
                "WifiTrigger",
                "Đã kết nối '$wifiLabel' -> Tự động TẮT Auto-Reply."
            )
        }

        scope.launch {
            val missedList = app.database.missedNotificationDao().getLatestUnreviewed(limit = 8)
            if (missedList.isNotEmpty()) {
                val summaryLines = missedList.joinToString("\n") {
                    "• ${it.sender}: ${it.content.take(55)}"
                }
                postArrivedHomeDigestNotification(missedList.size, summaryLines)
                AgentLogBus.action(
                    "WifiTrigger",
                    "Bảng tóm tắt khi về nhà (${missedList.size} tin bỏ lỡ):\n$summaryLines"
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readCurrentSsidSafe(): String {
        return runCatching {
            val wm = context.applicationContext.getSystemService(WifiManager::class.java)
            val raw = wm?.connectionInfo?.ssid?.trim()?.removeSurrounding("\"").orEmpty()
            if (raw.equals("<unknown ssid>", ignoreCase = true)) "" else raw
        }.getOrDefault("")
    }

    private fun postArrivedHomeDigestNotification(totalCount: Int, digestBody: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channelId = "home_wifi_missed_digest"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "Tóm tắt tin bỏ lỡ khi về nhà",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            8801,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val extras = Bundle().apply {
            putBoolean("vn.offlineai.agent.INTERNAL_NOTIF", true)
        }

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_qs_ai_shield)
            .setContentTitle("Đã về nhà • Tóm tắt $totalCount tin nhắn bỏ lỡ")
            .setContentText("Auto-Reply đã tự tắt. Chạm để xem chi tiết.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(digestBody))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .addExtras(extras)
            .build()

        runCatching { nm.notify(8801, notif) }
    }
}
