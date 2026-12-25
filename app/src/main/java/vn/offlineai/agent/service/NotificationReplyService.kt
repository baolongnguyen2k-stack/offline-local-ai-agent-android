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
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.security.SafetyGuard
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bản nháp phản hồi đang chờ người dùng bấm [GỬI] hoặc [BỎ QUA] (chế độ Human-in-the-loop).
 */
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
 * Dịch vụ lắng nghe thông báo hệ thống và tự động trả lời ngầm qua [RemoteInput].
 *
 * Bao gồm:
 * - Chốt bảo mật [SafetyGuard] bỏ qua ngay mọi thông báo từ ứng dụng ngân hàng, ví điện tử.
 * - Chiến lược **Rule-based trước, AI sau** kết hợp bảo vệ Pin (<15%) & Nhiệt độ.
 * - Gom và tóm tắt các thông báo dài từ nhóm chat (`groupSummaryEnabled`).
 * - Chống spam bằng Cooldown (mặc định 30 giây / người gửi / cuộc trò chuyện).
 * - Tùy chọn **Duyệt trước (Human-in-the-loop)**: hiện thông báo với 2 nút **[GỬI]** và **[BỎ QUA]**.
 * - Tôn trọng tuyệt đối `DRY_RUN = true`.
 */
class NotificationReplyService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val groupBuffers = ConcurrentHashMap<String, MutableList<String>>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        ensureApprovalChannel(this)
        AgentLogBus.info("NotifService", "Đã kết nối NotificationListenerService.")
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

        // Bỏ qua thông báo do chính ứng dụng Agent phát ra
        if (pkg.equals(packageName, ignoreCase = true)) return

        val app = runCatching { AgentApp.instance }.getOrNull() ?: return
        val settings = app.configRepository.settings.value

        // BƯỚC 1: KIỂM TRA SAFETYGUARD ĐẦU TIÊN (Ngân hàng / Ví điện tử / Blocklist)
        if (SafetyGuard.isBlocked(pkg)) {
            AgentLogBus.security(
                "NotifService",
                "SafetyGuard bỏ qua ngay thông báo từ ứng dụng bảo vệ: $pkg"
            )
            return
        }

        if (settings.killSwitchActive) return
        if (!settings.autoReplyEnabled) return
        if (pkg !in settings.enabledMessagingApps) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extractSender(extras)
        val messageText = extractMessageText(extras)

        // Bỏ qua thông báo rỗng hoặc tin nhắn do chính mình vừa gửi
        if (messageText.isBlank()) return
        val selfName = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim()
        if (!selfName.isNullOrEmpty() && selfName.equals(title, ignoreCase = true)) {
            return
        }

        // BƯỚC 2: Xử lý gom/tóm tắt thông báo dài từ nhóm chat (nếu bật)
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
                } else {
                    null
                }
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

        // BƯỚC 3: Trích xuất RemoteInput từ Notification.Action
        val replyTarget = extractReplyAction(notification) ?: return

        // BƯỚC 4: Kiểm tra Cooldown chống spam (mặc định 30 giây)
        val conversationKey = "$pkg|${sbn.tag.orEmpty()}|${title.lowercase()}"
        val remainingSec = app.cooldownManager.remainingCooldownSeconds(
            conversationKey = conversationKey,
            cooldownSeconds = settings.cooldownSeconds
        )
        if (remainingSec > 0L) {
            AgentLogBus.info(
                "Cooldown",
                "Chống spam: bỏ qua tin từ '$title' ($pkg) (còn ${remainingSec}s cooldown)."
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
            "Tin đến từ '$sender' ($pkg): \"${incomingMessage.take(80)}\""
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

        // Nếu bật chế độ Duyệt trước (Human-in-the-loop) -> hiện thông báo 2 nút [GỬI] và [BỎ QUA]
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
                if (!wearableActions.isNullOrEmpty()) {
                    addAll(wearableActions)
                }
            }
        }

        for (action in allActions) {
            if (action.actionIntent == null) continue
            val inputs = action.remoteInputs?.filter { it != null && it.allowFreeFormInput }
                .orEmpty()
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
            else -> "Người gửi ẩn danh"
        }
    }

    private fun extractMessageText(extras: Bundle): String {
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        if (!bigText.isNullOrBlank()) return bigText

        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        if (!text.isNullOrBlank()) return text

        return ""
    }

    companion object {
        private const val APPROVAL_CHANNEL_ID = "offline_ai_reply_approval"
        private val approvalIdSeq = AtomicInteger(3000)
        private val pendingApprovals = ConcurrentHashMap<Int, PendingReplyDraft>()

        @Volatile
        var isConnected: Boolean = false
            private set

        fun consumePendingApproval(approvalId: Int): PendingReplyDraft? =
            pendingApprovals.remove(approvalId)

        fun clearAllPendingApprovals() {
            pendingApprovals.clear()
        }

        private fun ensureApprovalChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    APPROVAL_CHANNEL_ID,
                    "Duyệt phản hồi AI (Human-in-the-loop)",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Xác nhận [GỬI] hoặc [BỎ QUA] trước khi gửi phản hồi tự động."
                }
                context.getSystemService(NotificationManager::class.java)
                    ?.createNotificationChannel(channel)
            }
        }

        private fun postHumanApprovalNotification(context: Context, draft: PendingReplyDraft) {
            ensureApprovalChannel(context)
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

            val notif = NotificationCompat.Builder(context, APPROVAL_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("Duyệt trả lời: ${draft.sender}")
                .setContentText(draft.replyText)
                .setStyle(NotificationCompat.BigTextStyle().bigText("Dự kiến gửi (${draft.packageName}):\n\"${draft.replyText}\""))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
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
            }.onFailure { err ->
                AgentLogBus.error("HumanApproval", "Không thể hiện thông báo duyệt: ${err.message}")
            }
        }

        /**
         * Thực thi gửi RemoteInput (hoặc chỉ ghi log nếu DRY_RUN đang BẬT).
         */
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
                AgentLogBus.error(
                    "AutoReply",
                    "Lỗi khi gửi RemoteInput tới '$sender' ($pkg): ${err.message}"
                )
            }
        }

        /**
         * Hàm mô phỏng tin nhắn đến từ giao diện kiểm thử.
         */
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

            if (packageName !in settings.enabledMessagingApps) {
                AgentLogBus.info(
                    "SimNotif",
                    "Ứng dụng '$packageName' hiện đang tắt trong danh sách Auto-Reply từng app."
                )
                return
            }

            val conversationKey = "$packageName|sim|${sender.lowercase()}"
            val remaining = app.cooldownManager.remainingCooldownSeconds(
                conversationKey,
                settings.cooldownSeconds
            )
            if (remaining > 0L) {
                AgentLogBus.info(
                    "Cooldown",
                    "[Mô phỏng] Chặn spam cho '$sender' ($packageName): còn ${remaining}s cooldown."
                )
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
                AgentLogBus.dryRun(
                    "SimNotif",
                    "[DRY-RUN] Sẽ trả lời '$sender' ($packageName): \"$reply\""
                )
            } else {
                AgentLogBus.info(
                    "SimNotif",
                    "[Mô phỏng] Nội dung phản hồi AI sinh ra cho '$sender': \"$reply\""
                )
            }
        }
    }
}
