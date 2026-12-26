package vn.offlineai.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.R
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.core.OfflineNotificationParser
import vn.offlineai.agent.data.MissedNotificationEntity
import vn.offlineai.agent.security.SafetyGuard
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class PendingReplyDraft(
    val approvalId: Int,
    val packageName: String,
    val sender: String,
    val replyText: String,
    val action: Notification.Action?,
    val remoteInputs: List<RemoteInput>,
    val actionTitle: String
)

/**
 * Dịch vụ lắng nghe thông báo trung tâm v2.0:
 * 1. Bỏ qua tức thì mọi thông báo thuộc [SafetyGuard] (Ngân hàng, Ví điện tử, Tài chính VN).
 * 2. **Offline Parser**: Tự tách mã vận đơn (Shopee, Lazada, GHTK, J&T...), OTP giao hàng & lịch hẹn lưu vào Tab Ghi chú nhanh.
 * 3. **Smart Relay cho đồng hồ (Huawei Watch Fit SE)**: Tóm tắt thông báo dài thành 1–2 dòng ngắn (< 60 ký tự)
 *    và phát thông báo chuẩn hóa để đồng hồ hiển thị gọn gàng khi đang di chuyển.
 * 4. **Focus Mode (20:00–22:00)**: Tạm giữ thông báo mạng xã hội/game không thuộc liên hệ ưu tiên vào danh sách bỏ lỡ.
 * 5. **Đọc thông báo TTS tiếng Việt** khi đang kết nối tai nghe Bluetooth.
 * 6. **Auto-Reply ngầm qua RemoteInput** (Rule-based trước -> AI sau, Cooldown 30s, Duyệt trước [GỬI]/[BỎ QUA], tôn trọng `DRY_RUN`).
 */
class NotificationReplyService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val groupBuffers = ConcurrentHashMap<String, MutableList<String>>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        ensureChannels(this)
        AgentLogBus.info("NotifService", "Đã kết nối NotificationListenerService (Auto-Reply + Smart Relay + Parser).")
    }

    override fun onListenerDisconnected() {
        isConnected = false
        AgentLogBus.info("NotifService", "Đã ngắt kết nối NotificationListenerService.")
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        isConnected = false
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return

        // Bỏ qua mọi thông báo nội bộ của chính Offline AI Agent (bao gồm cả Watch Smart Relay)
        if (pkg.equals(packageName, ignoreCase = true)) return

        val app = runCatching { AgentApp.instance }.getOrNull() ?: return
        val settings = app.configRepository.settings.value

        // CHỐT BẢO MẬT SỐ 1: SafetyGuard chặn tuyệt đối Ngân hàng / Ví điện tử / Tài chính
        if (SafetyGuard.isBlocked(pkg)) {
            AgentLogBus.security(
                "NotifService",
                "SafetyGuard bỏ qua ngay thông báo từ ứng dụng bảo vệ: $pkg"
            )
            return
        }

        if (settings.killSwitchActive) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        if (extras.getBoolean(EXTRA_AGENT_INTERNAL, false)) return

        val title = extractSender(extras)
        val messageText = extractMessageText(extras)
        if (messageText.isBlank()) return

        val selfName = runCatching {
            @Suppress("DEPRECATION")
            extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim()
        }.getOrNull()
        if (!selfName.isNullOrEmpty() && selfName.equals(title, ignoreCase = true)) {
            return
        }

        val shortAppName = friendlyAppLabel(pkg)

        // TÍNH NĂNG A: Offline Parser — Bắt mã vận đơn, OTP giao hàng & lịch hẹn lưu vào Ghi chú nhanh
        if (settings.offlineParserEnabled) {
            serviceScope.launch(Dispatchers.IO) {
                captureQuickNotesIfMatched(app, shortAppName, title, messageText)
            }
        }

        // TÍNH NĂNG B: Chế độ Tập trung (Focus Mode — mặc định 20:00–22:00 học tiếng Anh)
        val inFocusMode = settings.isFocusModeActiveNow()
        val isPriority = settings.isPrioritySender(title)
        if (inFocusMode && !isPriority) {
            serviceScope.launch(Dispatchers.IO) {
                saveMissedNotification(app, pkg, title, messageText)
            }
            if (!settings.dryRun && isSocialOrGameDistraction(pkg, notification)) {
                runCatching { cancelNotification(sbn.key) }
            }
            AgentLogBus.info(
                "FocusMode",
                "Đang trong giờ Tập trung: đã lưu gọn thông báo từ '$title' ($shortAppName) để xem sau."
            )
            return
        }

        // Lưu vào bảng tin cần tóm tắt nếu Auto-Reply đang bật (đang đi đường / chưa về Wi-Fi nhà)
        if (settings.autoReplyEnabled) {
            serviceScope.launch(Dispatchers.IO) {
                saveMissedNotification(app, pkg, title, messageText)
            }
        }

        // TÍNH NĂNG C: Smart Relay cho đồng hồ Huawei Watch Fit SE (tóm tắt tin dài > 60 ký tự)
        if (settings.watchSmartRelayEnabled && messageText.length > 60 && isRelayEligibleApp(pkg)) {
            serviceScope.launch {
                val shortWatchText = app.aiEngine.summarizeForWatchUnder60Chars(
                    sender = title,
                    longMessage = messageText,
                    batteryThermalGuardEnabled = settings.batteryThermalGuardEnabled
                )
                postHuaweiWatchRelayNotification(
                    context = applicationContext,
                    appLabel = shortAppName,
                    sender = title,
                    shortTextUnder60 = shortWatchText
                )
            }
        }

        // TÍNH NĂNG D: Đọc thông báo bằng TTS tiếng Việt khi đang kết nối tai nghe Bluetooth
        if (settings.bluetoothTtsEnabled && settings.bluetoothHeadsetConnected) {
            app.speakVietnameseNotification("Tin mới từ $shortAppName, $title: ${messageText.take(90)}")
        }

        // TÍNH NĂNG E: Gom & tóm tắt nhóm chat dài
        val isGroupChat = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
            !extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE).isNullOrBlank()
        if (settings.groupSummaryEnabled && (isGroupChat || messageText.length >= 180)) {
            val groupKey = "$pkg|${title.lowercase()}"
            val bucket = groupBuffers.getOrPut(groupKey) { mutableListOf() }
            val snapshotList = synchronized(bucket) {
                bucket.add(messageText)
                if (bucket.size >= 3 || messageText.length >= 220) {
                    val copy = bucket.toList()
                    bucket.clear()
                    copy
                } else null
            }
            if (snapshotList != null) {
                serviceScope.launch {
                    val summary = app.aiEngine.summarizeGroupMessages(
                        groupTitle = title,
                        messages = snapshotList,
                        batteryThermalGuardEnabled = settings.batteryThermalGuardEnabled
                    )
                    AgentLogBus.info("GroupSummary", summary)
                }
            }
        }

        // TÍNH NĂNG F: Auto-Reply ngầm qua RemoteInput
        if (!settings.autoReplyEnabled) return
        if (pkg !in settings.enabledMessagingApps) return

        val replyTarget = extractReplyAction(notification) ?: return

        val conversationKey = "$pkg|${sbn.tag.orEmpty()}|${title.lowercase()}"
        val remainingSec = app.cooldownManager.remainingCooldownSeconds(
            conversationKey = conversationKey,
            cooldownSeconds = settings.cooldownSeconds
        )
        if (remainingSec > 0L) {
            AgentLogBus.info(
                "Cooldown",
                "Chống spam: bỏ qua tin từ '$title' ($shortAppName) (còn ${remainingSec}s)."
            )
            return
        }
        app.cooldownManager.recordReply(conversationKey)

        serviceScope.launch {
            processIncomingReply(
                pkg = pkg,
                sender = title,
                incomingMessage = messageText,
                replyTarget = replyTarget
            )
        }
    }

    private suspend fun captureQuickNotesIfMatched(
        app: AgentApp,
        shortAppName: String,
        title: String,
        messageText: String
    ) {
        val parsedList = OfflineNotificationParser.parseNotification(
            sourceLabel = "$shortAppName • $title",
            title = title,
            message = messageText
        )
        val dao = app.database.quickNoteDao()
        val twelveHoursAgo = System.currentTimeMillis() - 12L * 3600_000L
        for (note in parsedList) {
            val dup = dao.countRecentDuplicate(note.extractedCodeOrTitle, twelveHoursAgo)
            if (dup == 0) {
                dao.insertNote(note)
                AgentLogBus.action(
                    "QuickNote",
                    "Đã tự bắt [${note.category.labelVi}]: ${note.extractedCodeOrTitle} (${note.carrierOrSource})"
                )
            }
        }
    }

    private suspend fun saveMissedNotification(
        app: AgentApp,
        pkg: String,
        sender: String,
        content: String
    ) {
        runCatching {
            app.database.missedNotificationDao().insertMissed(
                MissedNotificationEntity(
                    packageName = pkg,
                    sender = sender,
                    content = content.take(200)
                )
            )
        }
    }

    private suspend fun processIncomingReply(
        pkg: String,
        sender: String,
        incomingMessage: String,
        replyTarget: ExtractedReplyAction
    ) {
        val app = AgentApp.instance
        val initialSettings = app.configRepository.settings.value

        AgentLogBus.info(
            "NotifService",
            "Tin đến từ '$sender' (${friendlyAppLabel(pkg)}): \"${incomingMessage.take(80)}\""
        )

        val replyText = app.aiEngine.generateAutoReply(
            systemPrompt = initialSettings.systemPrompt,
            appLabel = pkg,
            sender = sender,
            incomingMessage = incomingMessage,
            ruleFirstEnabled = initialSettings.ruleFirstEnabled,
            batteryThermalGuardEnabled = initialSettings.batteryThermalGuardEnabled
        ).trim()

        if (replyText.isBlank()) return

        val latestSettings = app.configRepository.settings.value
        if (!SafetyGuard.checkAndLogAccess(pkg, latestSettings.killSwitchActive, "NotifService")) {
            return
        }

        if (latestSettings.humanApprovalRequired) {
            postHumanApprovalNotification(
                context = applicationContext,
                draft = PendingReplyDraft(
                    approvalId = approvalIdSeq.incrementAndGet(),
                    packageName = pkg,
                    sender = sender,
                    replyText = replyText,
                    action = replyTarget.action,
                    remoteInputs = replyTarget.remoteInputs,
                    actionTitle = replyTarget.actionTitle
                )
            )
            return
        }

        dispatchReplyAction(
            context = applicationContext,
            pkg = pkg,
            sender = sender,
            replyText = replyText,
            action = replyTarget.action,
            remoteInputs = replyTarget.remoteInputs,
            actionTitle = replyTarget.actionTitle,
            approvedByHuman = false
        )
    }

    private data class ExtractedReplyAction(
        val action: Notification.Action,
        val remoteInputs: List<RemoteInput>,
        val actionTitle: String
    )

    private fun extractReplyAction(notification: Notification): ExtractedReplyAction? {
        val allActions = buildList<Notification.Action> {
            notification.actions?.let { addAll(it) }
            runCatching {
                val wearableActions = Notification.WearableExtender(notification).actions
                if (!wearableActions.isNullOrEmpty()) addAll(wearableActions)
            }
        }

        for (action in allActions) {
            if (action.actionIntent == null) continue
            val inputs = action.remoteInputs?.filter { it != null && it.allowFreeFormInput }.orEmpty()
            if (inputs.isNotEmpty()) {
                return ExtractedReplyAction(
                    action = action,
                    remoteInputs = inputs,
                    actionTitle = action.title?.toString()?.ifBlank { "Reply" } ?: "Reply"
                )
            }
        }
        return null
    }

    private fun extractSender(extras: Bundle): String {
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        return when {
            !convTitle.isNullOrBlank() && !title.isNullOrBlank() && convTitle != title -> "$convTitle ($title)"
            !title.isNullOrBlank() -> title
            !convTitle.isNullOrBlank() -> convTitle
            else -> "Thông báo"
        }
    }

    private fun extractMessageText(extras: Bundle): String {
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        if (!bigText.isNullOrBlank()) return bigText
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        if (!text.isNullOrBlank()) return text
        return ""
    }

    private fun isRelayEligibleApp(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower in setOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "org.telegram.messenger",
            "com.whatsapp",
            "com.viber.voip",
            "com.google.android.gm",
            "com.microsoft.office.outlook",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging"
        )
    }

    private fun isSocialOrGameDistraction(pkg: String, notification: Notification): Boolean {
        if (notification.category == Notification.CATEGORY_RECOMMENDATION ||
            notification.category == Notification.CATEGORY_SOCIAL ||
            notification.category == Notification.CATEGORY_PROMO
        ) return true
        val lower = pkg.lowercase()
        return lower.contains("tiktok") || lower.contains("facebook.katana") ||
            lower.contains("instagram") || lower.contains("threads") || lower.contains("game")
    }

    companion object {
        private const val APPROVAL_CHANNEL_ID = "offline_ai_reply_approval"
        private const val WATCH_RELAY_CHANNEL_ID = "huawei_watch_smart_relay"
        private const val EXTRA_AGENT_INTERNAL = "vn.offlineai.agent.INTERNAL_NOTIF"

        private val approvalIdSeq = AtomicInteger(3000)
        private val watchRelayIdSeq = AtomicInteger(7000)
        private val pendingApprovals = ConcurrentHashMap<Int, PendingReplyDraft>()

        @Volatile
        var isConnected: Boolean = false
            private set

        fun consumePendingApproval(approvalId: Int): PendingReplyDraft? =
            pendingApprovals.remove(approvalId)

        fun clearAllPendingApprovals() {
            pendingApprovals.clear()
        }

        fun friendlyAppLabel(pkg: String): String = when (pkg) {
            "com.zing.zalo" -> "Zalo"
            "com.facebook.orca" -> "Messenger"
            "org.telegram.messenger" -> "Telegram"
            "com.whatsapp" -> "WhatsApp"
            "com.google.android.gm" -> "Gmail"
            "com.microsoft.office.outlook" -> "Outlook"
            "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms" -> "SMS"
            else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }

        private fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val approvalCh = NotificationChannel(
                    APPROVAL_CHANNEL_ID,
                    "Duyệt phản hồi AI (Human-in-the-loop)",
                    NotificationManager.IMPORTANCE_HIGH
                )
                val watchCh = NotificationChannel(
                    WATCH_RELAY_CHANNEL_ID,
                    "Smart Relay Đồng hồ (Huawei Watch Fit SE)",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Thông báo chuẩn hóa ngắn gọn <60 ký tự giúp Huawei Watch Fit SE hiển thị dễ đọc."
                }
                nm.createNotificationChannel(approvalCh)
                nm.createNotificationChannel(watchCh)
            }
        }

        /**
         * Đẩy thông báo ngắn chuẩn hóa (< 60 ký tự) sang kênh riêng cho Huawei Watch Fit SE.
         */
        fun postHuaweiWatchRelayNotification(
            context: Context,
            appLabel: String,
            sender: String,
            shortTextUnder60: String
        ) {
            ensureChannels(context)
            val extras = Bundle().apply {
                putBoolean(EXTRA_AGENT_INTERNAL, true)
            }
            val header = "$appLabel • ${sender.take(18)}"
            val cleanBody = shortTextUnder60.take(58)

            val notif = NotificationCompat.Builder(context, WATCH_RELAY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_ai_shield)
                .setContentTitle(header)
                .setContentText(cleanBody)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .addExtras(extras)
                .build()

            runCatching {
                val id = 7000 + (watchRelayIdSeq.incrementAndGet() % 30)
                context.getSystemService(NotificationManager::class.java)?.notify(id, notif)
                AgentLogBus.info("WatchRelay", "[Watch Fit SE] $header -> \"$cleanBody\"")
            }
        }

        private fun postHumanApprovalNotification(context: Context, draft: PendingReplyDraft) {
            ensureChannels(context)
            pendingApprovals[draft.approvalId] = draft

            val approveIntent = Intent(context, ReplyApprovalReceiver::class.java).apply {
                action = ReplyApprovalReceiver.ACTION_APPROVE_REPLY
                putExtra(ReplyApprovalReceiver.EXTRA_APPROVAL_ID, draft.approvalId)
            }
            val approvePi = PendingIntent.getBroadcast(
                context,
                draft.approvalId * 2,
                approveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val dismissIntent = Intent(context, ReplyApprovalReceiver::class.java).apply {
                action = ReplyApprovalReceiver.ACTION_DISMISS_REPLY
                putExtra(ReplyApprovalReceiver.EXTRA_APPROVAL_ID, draft.approvalId)
            }
            val dismissPi = PendingIntent.getBroadcast(
                context,
                draft.approvalId * 2 + 1,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val extras = Bundle().apply { putBoolean(EXTRA_AGENT_INTERNAL, true) }

            val notif = NotificationCompat.Builder(context, APPROVAL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_ai_shield)
                .setContentTitle("Duyệt trả lời: ${draft.sender}")
                .setContentText(draft.replyText)
                .setStyle(NotificationCompat.BigTextStyle().bigText("Dự kiến gửi (${draft.packageName}):\n\"${draft.replyText}\""))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .addExtras(extras)
                .addAction(android.R.drawable.ic_menu_send, "GỬI", approvePi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "BỎ QUA", dismissPi)
                .build()

            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.notify(draft.approvalId, notif)
                AgentLogBus.info(
                    "HumanApproval",
                    "Đã hiện thông báo duyệt trước [GỬI]/[BỎ QUA] cho '${draft.sender}': \"${draft.replyText}\""
                )
            }
        }

        fun dispatchReplyAction(
            context: Context,
            pkg: String,
            sender: String,
            replyText: String,
            action: Notification.Action?,
            remoteInputs: List<RemoteInput>,
            actionTitle: String,
            approvedByHuman: Boolean
        ) {
            val settings = AgentApp.instance.configRepository.settings.value
            if (!SafetyGuard.checkAndLogAccess(pkg, settings.killSwitchActive, "AutoReply")) {
                return
            }

            val prefix = if (approvedByHuman) "[Đã duyệt GỬI] " else ""
            if (settings.dryRun || action == null) {
                AgentLogBus.dryRun(
                    "AutoReply",
                    "${prefix}[DRY-RUN] Sẽ trả lời '$sender' ($pkg) qua '$actionTitle': \"$replyText\" (KHÔNG gửi thật)"
                )
                return
            }

            runCatching {
                val fillInIntent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                val resultsBundle = Bundle()
                for (remoteInput in remoteInputs) {
                    resultsBundle.putCharSequence(remoteInput.resultKey, replyText)
                }
                RemoteInput.addResultsToIntent(
                    remoteInputs.toTypedArray(),
                    fillInIntent,
                    resultsBundle
                )
                action.actionIntent.send(context, 0, fillInIntent)

                AgentLogBus.action(
                    "AutoReply",
                    "${prefix}ĐÃ GỬI NGẦM tới '$sender' ($pkg): \"$replyText\""
                )
            }.onFailure { err ->
                AgentLogBus.error("AutoReply", "Lỗi gửi RemoteInput: ${err.message}")
            }
        }

        suspend fun simulateIncomingMessage(
            context: Context,
            packageName: String,
            sender: String,
            message: String
        ) {
            val app = AgentApp.instance
            val settings = app.configRepository.settings.value

            if (!SafetyGuard.checkAndLogAccess(packageName, settings.killSwitchActive, "SimNotif")) {
                return
            }

            // Chạy thử cả Offline Parser và Smart Relay trên bản tin mô phỏng
            if (settings.offlineParserEnabled) {
                val notes = OfflineNotificationParser.parseNotification(
                    sourceLabel = "${friendlyAppLabel(packageName)} • $sender",
                    title = sender,
                    message = message
                )
                notes.forEach { app.database.quickNoteDao().insertNote(it) }
                if (notes.isNotEmpty()) {
                    AgentLogBus.action("QuickNote", "Đã tách ${notes.size} mục vào Tab Ghi chú nhanh!")
                }
            }

            if (settings.watchSmartRelayEnabled && message.length > 60) {
                val watchShort = app.aiEngine.summarizeForWatchUnder60Chars(
                    sender = sender,
                    longMessage = message,
                    batteryThermalGuardEnabled = settings.batteryThermalGuardEnabled
                )
                postHuaweiWatchRelayNotification(
                    context = context.applicationContext,
                    appLabel = friendlyAppLabel(packageName),
                    sender = sender,
                    shortTextUnder60 = watchShort
                )
            }

            if (packageName !in settings.enabledMessagingApps) {
                AgentLogBus.info("SimNotif", "App '$packageName' đang tắt Auto-Reply.")
                return
            }

            val conversationKey = "$packageName|sim|${sender.lowercase()}"
            val remaining = app.cooldownManager.remainingCooldownSeconds(conversationKey, settings.cooldownSeconds)
            if (remaining > 0L) {
                AgentLogBus.info("Cooldown", "[Mô phỏng] Chặn spam cho '$sender': còn ${remaining}s cooldown.")
                return
            }

            app.cooldownManager.recordReply(conversationKey)
            val reply = app.aiEngine.generateAutoReply(
                systemPrompt = settings.systemPrompt,
                appLabel = packageName,
                sender = sender,
                incomingMessage = message,
                ruleFirstEnabled = settings.ruleFirstEnabled,
                batteryThermalGuardEnabled = settings.batteryThermalGuardEnabled
            )

            if (settings.humanApprovalRequired) {
                postHumanApprovalNotification(
                    context = context.applicationContext,
                    draft = PendingReplyDraft(
                        approvalId = approvalIdSeq.incrementAndGet(),
                        packageName = packageName,
                        sender = sender,
                        replyText = reply,
                        action = null,
                        remoteInputs = emptyList(),
                        actionTitle = "Reply (Mô phỏng)"
                    )
                )
                return
            }

            if (settings.dryRun) {
                AgentLogBus.dryRun("SimNotif", "[DRY-RUN] Sẽ trả lời '$sender': \"$reply\"")
            } else {
                AgentLogBus.info("SimNotif", "[Mô phỏng] Phản hồi sinh ra cho '$sender': \"$reply\"")
            }
        }
    }
}
