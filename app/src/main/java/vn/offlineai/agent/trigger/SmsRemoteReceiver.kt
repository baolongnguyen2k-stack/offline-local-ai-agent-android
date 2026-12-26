package vn.offlineai.agent.trigger

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.core.DeviceHealthMonitor

/**
 * Điều khiển từ xa qua SMS (Fallback khi người dùng quên điện thoại ở nhà):
 * - Chỉ chấp nhận tin nhắn từ đúng **Số điện thoại tin cậy** (`trustedRemotePhone`).
 * - Hỗ trợ các từ khóa bí mật:
 *   - `#PIN`: báo lại phần trăm pin, nhiệt độ máy, trạng thái sạc & Auto-Reply.
 *   - `#TOMTAT`: gửi tóm tắt các thông báo quan trọng chưa xem.
 *   - `#KILL`: kích hoạt khẩn cấp Kill Switch từ xa.
 */
class SmsRemoteReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val app = runCatching { AgentApp.instance }.getOrNull() ?: return
        val settings = app.configRepository.settings.value

        if (!settings.smsRemoteEnabled || settings.trustedRemotePhone.isBlank()) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val sender = messages.firstOrNull()?.displayOriginatingAddress?.trim().orEmpty()
        val fullBody = messages.joinToString("") { it.messageBody.orEmpty() }.trim()

        if (!isTrustedPhoneMatch(sender, settings.trustedRemotePhone)) {
            return
        }

        val upperBody = fullBody.uppercase()
        val kwBattery = settings.smsKeywordBattery.trim().uppercase()
        val kwSummary = settings.smsKeywordSummary.trim().uppercase()

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when {
                    upperBody.contains("#KILL") -> {
                        app.triggerEmergencyKillSwitch("SMS Từ xa ($sender)")
                        sendSmsReplySafe(
                            context = context,
                            recipient = sender,
                            text = "[Offline AI] Đã kích hoạt KILL SWITCH khẩn cấp thành công.",
                            dryRun = settings.dryRun
                        )
                    }
                    upperBody.contains(kwBattery) -> {
                        val health = DeviceHealthMonitor.readSnapshot(context)
                        val chargeText = if (health.isCharging) "Đang sạc" else "Không sạc"
                        val reply = "[Offline AI] Pin: ${health.batteryPercent}% ($chargeText, ${"%.1f".format(health.batteryTempCelsius)}C). Auto-Reply: ${if (settings.autoReplyEnabled) "BAT" else "TAT"}."
                        AgentLogBus.action("SmsRemote", "Nhận lệnh '$kwBattery' từ số tin cậy $sender.")
                        sendSmsReplySafe(context, sender, reply, settings.dryRun)
                    }
                    upperBody.contains(kwSummary) -> {
                        val missed = app.database.missedNotificationDao().getLatestUnreviewed(limit = 5)
                        val reply = if (missed.isEmpty()) {
                            "[Offline AI] Hiện không có thông báo quan trọng nào bị bỏ lỡ."
                        } else {
                            val items = missed.joinToString("; ") {
                                "${it.sender}: ${it.content.take(35)}"
                            }
                            "[Offline AI] ${missed.size} tin mới: $items"
                        }
                        AgentLogBus.action("SmsRemote", "Nhận lệnh '$kwSummary' từ số tin cậy $sender.")
                        sendSmsReplySafe(context, sender, reply, settings.dryRun)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun sendSmsReplySafe(
        context: Context,
        recipient: String,
        text: String,
        dryRun: Boolean
    ) {
        if (dryRun) {
            AgentLogBus.dryRun("SmsRemote", "[DRY-RUN] Sẽ gửi SMS báo cáo về '$recipient': \"$text\"")
            return
        }

        val hasSendPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasSendPerm) {
            AgentLogBus.error("SmsRemote", "Thiếu quyền SEND_SMS để phản hồi lệnh từ xa.")
            return
        }

        runCatching {
            @Suppress("DEPRECATION")
            val smsManager = context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
            val parts = smsManager.divideMessage(text)
            if (parts != null && parts.size > 1) {
                smsManager.sendMultipartTextMessage(recipient, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(recipient, null, text, null, null)
            }
            AgentLogBus.action("SmsRemote", "Đã gửi SMS phản hồi về số tin cậy '$recipient'.")
        }.onFailure { err ->
            AgentLogBus.error("SmsRemote", "Lỗi gửi SMS phản hồi từ xa: ${err.message}")
        }
    }

    companion object {
        /**
         * So khớp số điện thoại chuẩn hóa Việt Nam (ví dụ `+84912345678` khớp chính xác `0912345678`).
         */
        fun isTrustedPhoneMatch(incomingSender: String, configuredTrustedPhone: String): Boolean {
            val digitsA = normalizeVnPhone(incomingSender)
            val digitsB = normalizeVnPhone(configuredTrustedPhone)
            if (digitsA.length < 8 || digitsB.length < 8) return false
            return digitsA == digitsB
        }

        fun normalizeVnPhone(phone: String): String {
            val digitsOnly = phone.filter { it.isDigit() }
            return when {
                digitsOnly.startsWith("84") && digitsOnly.length >= 10 -> "0" + digitsOnly.removePrefix("84")
                else -> digitsOnly
            }
        }
    }
}
