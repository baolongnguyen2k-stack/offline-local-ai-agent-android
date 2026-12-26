package vn.offlineai.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentAction
import vn.offlineai.agent.core.AgentCommand
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.core.JsonCommandParser
import vn.offlineai.agent.data.TaskType
import vn.offlineai.agent.security.SafetyGuard
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max

/**
 * Phần tử giao diện đã nén kèm chỉ số `targetId` (#0, #1, #2...) tương thích với [AgentCommand.target_id].
 */
data class CompressedUiNode(
    val targetId: Int = 0,
    val role: String,
    val label: String,
    val viewId: String,
    val centerX: Int,
    val centerY: Int
) {
    fun toPromptLine(): String {
        val resPart = if (viewId.isNotBlank()) " ($viewId)" else ""
        return "[#$targetId][$role]$resPart \"$label\" @($centerX,$centerY)"
    }
}

/**
 * AccessibilityService v2.1 tích hợp [JsonCommandParser] (`AgentCommand` / `target_id`)
 * và cơ chế bấm nút **Gửi** 4 lớp có kiểm chứng sau gửi cho Zalo & Messenger.
 */
class AgentAccessibilityService : AccessibilityService() {

    private val indexedNodeCache = ConcurrentHashMap<Int, CompressedUiNode>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        aborted.set(false)
        AgentLogBus.info("Accessibility", "Đã kết nối AgentAccessibilityService v2.1.")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        activeInstance = null
        indexedNodeCache.clear()
        AgentLogBus.info("Accessibility", "Đã ngắt kết nối AgentAccessibilityService.")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        activeInstance = null
        indexedNodeCache.clear()
        super.onDestroy()
    }

    override fun onInterrupt() {
        AgentLogBus.security("Accessibility", "Hệ thống yêu cầu ngắt AccessibilityService (onInterrupt).")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        // Chỉ kiểm tra cửa sổ chính đang chiếm màn hình (tránh bị thanh vuốt ngầm spay của Samsung ngắt nhầm)
        val activeWindowPkg = rootInActiveWindow?.packageName?.toString()?.trim().orEmpty()
        if (activeWindowPkg.isEmpty() || activeWindowPkg.equals(packageName, ignoreCase = true)) return

        if (SafetyGuard.isBlocked(activeWindowPkg)) {
            aborted.set(true)
            indexedNodeCache.clear()
            AgentLogBus.security(
                "Accessibility",
                "CỬA SỔ BẢO VỆ '$activeWindowPkg' ĐANG MỞ -> Ngắt toàn bộ thao tác & khóa đọc màn hình!"
            )
        }
    }

    /**
     * Đọc & nén cây `AccessibilityNodeInfo`, đồng thời cấp `target_id` (#0, #1...) cho từng nút/văn bản.
     */
    fun dumpCompressedScreenSummary(maxNodes: Int = 45): String {
        val settings = AgentApp.instance.configRepository.settings.value
        if (settings.killSwitchActive) {
            return "[BỊ CHẶN] Kill Switch đang bật."
        }

        val root = rootInActiveWindow ?: return "[Trống] Không có cửa sổ hoạt động."
        val rootPkg = root.packageName?.toString().orEmpty()

        if (!rootPkg.equals(packageName, ignoreCase = true) && SafetyGuard.isBlocked(rootPkg)) {
            AgentLogBus.security(
                "Accessibility",
                "Từ chối đọc AccessibilityNodeInfo của ứng dụng bảo vệ '$rootPkg'!"
            )
            return "[CHẶN BỞI SAFETYGUARD] Không được phép đọc giao diện '$rootPkg'."
        }

        val rawNodes = ArrayList<CompressedUiNode>(maxNodes)
        val seenSignatures = HashSet<String>()
        compressNodeRecursive(root, rawNodes, seenSignatures, maxNodes)

        indexedNodeCache.clear()
        val numberedNodes = rawNodes.mapIndexed { idx, item ->
            val withId = item.copy(targetId = idx)
            indexedNodeCache[idx] = withId
            withId
        }

        return buildString {
            appendLine("Package: $rootPkg (${numberedNodes.size} phần tử hữu ích)")
            numberedNodes.forEach { appendLine(it.toPromptLine()) }
        }.trim()
    }

    private fun compressNodeRecursive(
        node: AccessibilityNodeInfo?,
        out: MutableList<CompressedUiNode>,
        seenSignatures: MutableSet<String>,
        maxNodes: Int
    ) {
        if (node == null || out.size >= maxNodes || !node.isVisibleToUser) return

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val shortId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()

        val compressed = filterMeaningfulNode(
            text = text,
            contentDesc = desc,
            shortViewId = shortId,
            isClickable = node.isClickable,
            isEditable = node.isEditable,
            bounds = Rect().also { node.getBoundsInScreen(it) }
        )

        if (compressed != null) {
            val signature = "${compressed.role}|${compressed.label}|${compressed.viewId}"
            if (seenSignatures.add(signature)) {
                out.add(compressed)
            }
        }

        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            compressNodeRecursive(node.getChild(i), out, seenSignatures, maxNodes)
        }
    }

    private fun currentActivePackageSafe(): String? =
        rootInActiveWindow?.packageName?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private fun assertForegroundWindowSafe(allowOpenAppTransition: Boolean) {
        val settings = AgentApp.instance.configRepository.settings.value
        if (settings.killSwitchActive || aborted.get()) {
            error("Đã dừng thao tác do Kill Switch hoặc phát hiện ứng dụng bảo vệ!")
        }

        if (!allowOpenAppTransition) {
            val fgPkg = currentActivePackageSafe().orEmpty()
            if (fgPkg.isNotBlank() && !fgPkg.equals(packageName, ignoreCase = true)) {
                if (!SafetyGuard.checkAndLogAccess(fgPkg, settings.killSwitchActive, "Accessibility")) {
                    error("SafetyGuard ngắt thao tác vì màn hình hiện tại thuộc '$fgPkg'.")
                }
            }
        }
    }

    /**
     * Thực thi một [AgentCommand] đã qua kiểm duyệt của [JsonCommandParser].
     */
    private suspend fun executeAgentCommandInternal(cmd: AgentCommand): Result<String> = runCatching {
        val app = AgentApp.instance
        val settings = app.configRepository.settings.value

        if (cmd.action == AgentAction.IGNORE) {
            val msg = "Bỏ qua lệnh (IGNORE): ${cmd.reason}"
            AgentLogBus.security("CommandParser", msg)
            return@runCatching msg
        }

        assertForegroundWindowSafe(allowOpenAppTransition = cmd.action == AgentAction.OPEN_APP)

        if (settings.dryRun) {
            val dryMsg = "[DRY-RUN] Sẽ thực thi ${cmd.action} (pkg=${cmd.target_pkg ?: "-"}, id=${cmd.target_id ?: "-"}, text=${cmd.text ?: "-"}, reason=${cmd.reason})"
            AgentLogBus.dryRun("Accessibility", dryMsg)
            return@runCatching dryMsg
        }

        val resultMsg = when (cmd.action) {
            AgentAction.OPEN_APP -> performOpenApp(cmd.target_pkg.orEmpty())
            AgentAction.CLICK -> performClickByTargetId(cmd.target_id!!)
            AgentAction.TYPE_TEXT -> performTypeTextCommand(cmd.target_id, cmd.text.orEmpty())
            AgentAction.SCROLL -> performScroll("FORWARD")
            AgentAction.BACK -> {
                if (performGlobalAction(GLOBAL_ACTION_BACK)) "Đã bấm BACK."
                else error("Không thể thực hiện GLOBAL_ACTION_BACK.")
            }
            AgentAction.HOME -> {
                if (performGlobalAction(GLOBAL_ACTION_HOME)) "Đã bấm HOME."
                else error("Không thể thực hiện GLOBAL_ACTION_HOME.")
            }
            AgentAction.SUMMARIZE_HUD -> {
                val hudText = cmd.text.orEmpty().take(60)
                NotificationReplyService.postHuaweiWatchRelayNotification(
                    context = applicationContext,
                    appLabel = "AI HUD",
                    sender = cmd.priority.name,
                    shortTextUnder60 = hudText
                )
                "Đã đẩy bản tóm tắt HUD lên đồng hồ: \"$hudText\""
            }
            AgentAction.REPLY_NOTIFICATION -> {
                "Lệnh REPLY_NOTIFICATION được xử lý qua NotificationReplyService (text=\"${cmd.text}\")."
            }
            AgentAction.WAIT -> {
                delay(1000L)
                "Đã chờ 1 giây (WAIT)."
            }
            AgentAction.DONE -> "Hoàn tất tác vụ (DONE): ${cmd.reason}"
            AgentAction.IGNORE -> "Đã bỏ qua: ${cmd.reason}"
        }

        AgentLogBus.action("Accessibility", resultMsg)
        resultMsg
    }

    private fun performOpenApp(targetPkg: String): String {
        require(targetPkg.isNotBlank()) { "Lệnh OPEN_APP thiếu 'target_pkg'." }
        if (SafetyGuard.isBlocked(targetPkg)) {
            error("SafetyGuard chặn mở ứng dụng '$targetPkg'!")
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: error("Không tìm thấy ứng dụng '$targetPkg' trên thiết bị.")

        startActivity(launchIntent)
        return "Đã mở ứng dụng '$targetPkg'."
    }

    private suspend fun performClickByTargetId(targetId: Int): String {
        if (indexedNodeCache.isEmpty()) {
            dumpCompressedScreenSummary()
        }
        val cached = indexedNodeCache[targetId]
            ?: error("Không tìm thấy phần tử target_id=#$targetId (Hãy đọc màn hình trước).")

        val root = rootInActiveWindow
        if (root != null) {
            val matched = findMatchingNode(
                root = root,
                viewId = cached.viewId,
                textQuery = cached.label.substringBefore(" ("),
                contentDescQuery = cached.label,
                requireEditable = false
            )
            if (matched != null && clickNodeOrTapCenter(matched)) {
                return "Đã CLICK phần tử #$targetId ('${cached.label}')."
            }
        }

        val tapped = awaitGestureTap(cached.centerX.toFloat(), cached.centerY.toFloat())
        if (!tapped) error("Không thể chạm vào tọa độ của phần tử #$targetId.")
        return "Đã chạm tọa độ phần tử #$targetId (${cached.centerX}, ${cached.centerY})."
    }

    private fun performTypeTextCommand(targetId: Int?, text: String): String {
        val root = rootInActiveWindow ?: error("Không có cửa sổ hoạt động để nhập văn bản.")
        val cached = targetId?.let { indexedNodeCache[it] }
        val editableNode = if (cached != null) {
            findMatchingNode(
                root = root,
                viewId = cached.viewId,
                textQuery = cached.label,
                contentDescQuery = cached.label,
                requireEditable = true
            )
        } else {
            null
        } ?: findFirstEditableNode(root)
            ?: error("Không tìm thấy ô EditText trên màn hình.")

        setTextIntoNode(editableNode, text)
        return "Đã nhập văn bản (${text.length} ký tự)."
    }

    private suspend fun clickNodeOrTapCenter(node: AccessibilityNodeInfo): Boolean {
        val screenWidth = resources.displayMetrics.widthPixels
        val clickableNode = findReasonableClickableParentOrSelf(node, maxAllowedWidth = (screenWidth * 0.75f).toInt())
        if (clickableNode != null && clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() > 0 && bounds.height() > 0) {
            return awaitGestureTap(bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    private fun setTextIntoNode(editableNode: AccessibilityNodeInfo, value: String) {
        editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                value
            )
        }
        val ok = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) error("Ô nhập liệu từ chối ACTION_SET_TEXT.")
    }

    private suspend fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): String {
        val path = Path().apply {
            moveTo(startX.coerceAtLeast(0f), startY.coerceAtLeast(0f))
            lineTo(endX.coerceAtLeast(0f), endY.coerceAtLeast(0f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val ok = awaitDispatchGesture(gesture)
        if (!ok) error("Hệ thống từ chối dispatchGesture (SWIPE).")
        return "Đã vuốt màn hình."
    }

    private suspend fun performScroll(direction: String): String {
        val root = rootInActiveWindow
        val scrollable = findFirstScrollableNode(root)
        if (scrollable != null) {
            val action = if (direction == "BACKWARD" || direction == "UP") {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            if (scrollable.performAction(action)) {
                return "Đã cuộn danh sách ($direction)."
            }
        }
        return if (direction == "BACKWARD" || direction == "UP") {
            performSwipe(540f, 500f, 540f, 1500f, 350L)
        } else {
            performSwipe(540f, 1500f, 540f, 500f, 350L)
        }
    }

    /**
     * Chạm thực tế bằng cử chỉ cảm ứng (`dispatchGesture`) và chờ hệ điều hành hoàn tất sự kiện chạm.
     */
    private suspend fun awaitGestureTap(x: Float, y: Float): Boolean {
        if (x < 0f || y < 0f) return false
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 75L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return awaitDispatchGesture(gesture)
    }

    private suspend fun awaitDispatchGesture(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!accepted && cont.isActive) {
                cont.resume(false)
            }
        }

    /**
     * CƠ CHẾ BẤM NÚT GỬI 4 LỚP KÈM KIỂM CHỨNG SAU GỬI CHO ZALO & MESSENGER:
     * Khắc phục hiện tượng chỉ điền chữ vào ô chat mà không bấm được biểu tượng máy bay giấy (Send):
     * - Lớp 1: Tìm nút theo nhãn chữ/mô tả ("Gửi", "Send", "Gửi tin nhắn") hoặc ID gửi tin -> thử ACTION_CLICK rồi tap tọa độ thực.
     * - Lớp 2: Quét hình học (Spatial Scan) tìm đúng nút icon nằm ngay BÊN PHẢI ô nhập `EditText` trên cùng hàng ngang
     *          (xử lý triệt để trường hợp Zalo mã hóa ProGuard viewId và để trống contentDescription trên icon máy bay giấy,
     *          hoặc Messenger vẽ nút Gửi bằng Litho).
     * - Lớp 3: Gửi sự kiện bàn phím `ACTION_IME_ENTER` (Android 11+).
     * - Lớp 4: Chạm trực tiếp vào vùng lề phải của thanh chat (`(inputRect.right + screenWidth)/2`, `inputRect.centerY()`)
     *          nếu ứng dụng vẽ nút Gửi bằng custom Canvas không xuất node Accessibility.
     */
    private suspend fun clickChatSendButtonWithVerification(draftMessage: String): Boolean {
        // Chờ 750ms sau khi điền văn bản để Zalo/Messenger ẩn nút Micro/Like và hiện icon Máy bay Gửi
        delay(750L)

        val screenWidth = resources.displayMetrics.widthPixels

        // --- LỚP 1: Tìm theo Text / ContentDescription / ViewId nút Gửi ---
        val explicitSendNode = findExplicitSendNode()
        if (explicitSendNode != null) {
            val rect = Rect().also { explicitSendNode.getBoundsInScreen(it) }
            val clickable = findReasonableClickableParentOrSelf(explicitSendNode, dp(160))
            if (clickable != null) {
                clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                delay(500L)
                if (!isDraftStillInChatInput(draftMessage)) {
                    AgentLogBus.info("SendButton", "Đã gửi thành công qua Lớp 1 (ACTION_CLICK nút Gửi).")
                    return true
                }
            }
            if (rect.width() > 0 && rect.height() > 0) {
                awaitGestureTap(rect.exactCenterX(), rect.exactCenterY())
                delay(550L)
                if (!isDraftStillInChatInput(draftMessage)) {
                    AgentLogBus.info("SendButton", "Đã gửi thành công qua Lớp 1 (Chạm tọa độ nút Gửi).")
                    return true
                }
            }
        }

        // --- LỚP 2: Quét hình học tìm nút Icon ngay bên phải ô nhập EditText (Zalo ProGuard & Messenger Litho) ---
        val liveInputNode = findActiveChatEditText()
        val inputRect = Rect()
        liveInputNode?.getBoundsInScreen(inputRect)

        if (liveInputNode != null && inputRect.width() > 0 && inputRect.height() > 0) {
            val rightCandidates = findRightSideComposerButtons(inputRect)
            for (candidate in rightCandidates.take(2)) {
                val cRect = Rect().also { candidate.getBoundsInScreen(it) }
                val clickable = findReasonableClickableParentOrSelf(candidate, dp(140))
                if (clickable != null) {
                    clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    delay(450L)
                    if (!isDraftStillInChatInput(draftMessage)) {
                        AgentLogBus.info("SendButton", "Đã gửi thành công qua Lớp 2 (ACTION_CLICK nút bên phải ô chat).")
                        return true
                    }
                }
                if (cRect.width() > 0 && cRect.height() > 0) {
                    awaitGestureTap(cRect.exactCenterX(), cRect.exactCenterY())
                    delay(550L)
                    if (!isDraftStillInChatInput(draftMessage)) {
                        AgentLogBus.info(
                            "SendButton",
                            "Đã gửi thành công qua Lớp 2 (Chạm icon bên phải ô chat tại ${cRect.centerX()},${cRect.centerY()})."
                        )
                        return true
                    }
                }
            }
        }

        // --- LỚP 3: Thử sự kiện bàn phím ACTION_IME_ENTER trên Android 11+ ---
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val refreshedInput = findActiveChatEditText()
            if (refreshedInput != null) {
                refreshedInput.performAction(android.R.id.accessibilityActionImeEnter)
                delay(450L)
                if (!isDraftStillInChatInput(draftMessage)) {
                    AgentLogBus.info("SendButton", "Đã gửi thành công qua Lớp 3 (IME_ENTER).")
                    return true
                }
            }
        }

        // --- LỚP 4: Chạm tọa độ vùng nút Gửi bên phải thanh nhập liệu (dành cho Canvas / Custom View ẩn) ---
        val finalInputNode = findActiveChatEditText()
        val finalRect = Rect()
        finalInputNode?.getBoundsInScreen(finalRect)
        if (finalInputNode != null && screenWidth - finalRect.right >= dp(34)) {
            val tapX = (screenWidth - dp(28)).toFloat().coerceAtLeast(finalRect.right + dp(16).toFloat())
            val tapY = finalRect.exactCenterY()
            awaitGestureTap(tapX, tapY)
            delay(550L)
            if (!isDraftStillInChatInput(draftMessage)) {
                AgentLogBus.info("SendButton", "Đã gửi thành công qua Lớp 4 (Chạm vùng phải thanh chat @(${tapX.toInt()},${tapY.toInt()})).")
                return true
            }
        }

        return !isDraftStillInChatInput(draftMessage)
    }

    private fun findExplicitSendNode(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val blockedFalsePositives = listOf("gửi ảnh", "gửi vị trí", "gửi file", "gửi tài liệu", "gửi danh thiếp")

        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectAllVisibleNodes(root, candidates)

        return candidates.firstOrNull { node ->
            if (node.isEditable) return@firstOrNull false
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            val id = node.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
            val combinedLower = "$t $d".lowercase()
            if (blockedFalsePositives.any { combinedLower.contains(it) }) return@firstOrNull false

            t.equals("Gửi", true) || t.equals("Send", true) ||
                d.equals("Gửi", true) || d.equals("Send", true) ||
                d.equals("Gửi tin nhắn", true) || d.equals("Send message", true) ||
                d.contains("Nhấn để gửi", true) ||
                id.contains("btn_chat_send") || id.contains("chat_send") ||
                id.contains("send_button") || id.contains("composer_send") ||
                id == "btn_send" || id == "send" || id.endsWith("_send")
        }
    }

    /**
     * Tìm các nút Icon nằm ngay bên phải ô `EditText` trên cùng một thanh ngang (sắp xếp từ phải qua trái
     * vì trong cả Zalo và Messenger, nút Máy bay Gửi luôn nằm ở ngoài cùng bên phải khi đang có chữ!).
     */
    private fun findRightSideComposerButtons(inputRect: Rect): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        collectAllVisibleNodes(root, allNodes)

        val maxRowDeltaY = max(inputRect.height(), dp(64))
        val minSize = dp(18)
        val maxSize = dp(130)

        return allNodes
            .mapNotNull { node ->
                if (node.isEditable) return@mapNotNull null
                val r = Rect().also { node.getBoundsInScreen(it) }
                val isRightOfInput = r.centerX() >= inputRect.right - dp(16)
                val isSameRow = abs(r.centerY() - inputRect.centerY()) <= maxRowDeltaY
                val isIconSized = r.width() in minSize..maxSize && r.height() in minSize..maxSize
                val isActionable = node.isClickable ||
                    node.className?.toString()?.contains("Image", ignoreCase = true) == true ||
                    node.className?.toString()?.contains("Button", ignoreCase = true) == true

                if (isRightOfInput && isSameRow && isIconSized && isActionable) {
                    node to r.centerX()
                } else {
                    null
                }
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun findActiveChatEditText(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return searchNodeTree(root) { node ->
            val id = node.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
            node.isEditable && !id.contains("search")
        } ?: findFirstEditableNode(root)
    }

    /**
     * Kiểm tra xem ô nhập chat còn đang giữ nguyên văn bản nháp [draftMessage] hay đã được xóa trống sau khi gửi đi.
     */
    private fun isDraftStillInChatInput(draftMessage: String): Boolean {
        val cleanDraft = draftMessage.trim()
        if (cleanDraft.isEmpty()) return false
        val editNode = findActiveChatEditText() ?: return false
        val currentText = editNode.text?.toString()?.trim().orEmpty()
        return currentText.equals(cleanDraft, ignoreCase = false)
    }

    private fun collectAllVisibleNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null || !node.isVisibleToUser || out.size >= 250) return
        out.add(node)
        for (i in 0 until node.childCount) {
            collectAllVisibleNodes(node.getChild(i), out)
        }
    }

    private fun findReasonableClickableParentOrSelf(
        node: AccessibilityNodeInfo?,
        maxAllowedWidth: Int
    ): AccessibilityNodeInfo? {
        var current = node
        var depth = 0
        val rect = Rect()
        while (current != null && depth < 5) {
            if (current.isClickable) {
                current.getBoundsInScreen(rect)
                if (rect.width() in 1..maxAllowedWidth) {
                    return current
                }
            }
            current = current.parent
            depth++
        }
        return null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    private suspend fun waitForNode(
        maxWaitMs: Long = 3200L,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            assertForegroundWindowSafe(allowOpenAppTransition = false)
            val root = rootInActiveWindow
            if (root != null) {
                val found = searchNodeTree(root, predicate)
                if (found != null) return found
            }
            delay(280L)
        }
        return null
    }

    private suspend fun waitForTargetPackageWindow(targetPkg: String, maxWaitMs: Long = 3500L): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            val currentPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (currentPkg.equals(targetPkg, ignoreCase = true)) return true
            delay(250L)
        }
        return false
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo,
        viewId: String,
        textQuery: String,
        contentDescQuery: String,
        requireEditable: Boolean
    ): AccessibilityNodeInfo? {
        if (viewId.isNotBlank()) {
            val fullId = if (viewId.contains(":id/")) viewId else "${root.packageName}:id/$viewId"
            val byId = root.findAccessibilityNodeInfosByViewId(fullId)
                ?.firstOrNull { !requireEditable || it.isEditable }
            if (byId != null) return byId
        }

        if (textQuery.isNotBlank()) {
            val byText = root.findAccessibilityNodeInfosByText(textQuery)
                ?.firstOrNull { !requireEditable || it.isEditable }
            if (byText != null) return byText
        }

        return searchNodeTree(root) { node ->
            if (requireEditable && !node.isEditable) return@searchNodeTree false
            val descMatch = contentDescQuery.isNotBlank() &&
                node.contentDescription?.toString()?.contains(contentDescQuery, ignoreCase = true) == true
            val textMatch = textQuery.isNotBlank() &&
                node.text?.toString()?.contains(textQuery, ignoreCase = true) == true
            descMatch || textMatch
        }
    }

    private fun findFirstEditableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        searchNodeTree(root) { it.isEditable }

    private fun findFirstScrollableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        searchNodeTree(root) { it.isScrollable }

    private fun searchNodeTree(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val found = searchNodeTree(node.getChild(i), predicate)
            if (found != null) return found
        }
        return null
    }

    companion object {
        const val MAX_WORKFLOW_TIMEOUT_MS = 15_000L
        const val MAX_WORKFLOW_STEPS = 8

        @Volatile
        private var activeInstance: AgentAccessibilityService? = null

        private val aborted = AtomicBoolean(false)

        val isConnected: Boolean
            get() = activeInstance != null

        fun abortActiveOperations(source: String) {
            aborted.set(true)
            AgentLogBus.security(
                "Accessibility",
                "Đã ngắt khẩn cấp mọi chuỗi thao tác Accessibility từ [$source]."
            )
        }

        fun filterMeaningfulNode(
            text: String,
            contentDesc: String,
            shortViewId: String,
            isClickable: Boolean,
            isEditable: Boolean,
            bounds: Rect
        ): CompressedUiNode? {
            val cleanText = text.trim()
            val cleanDesc = contentDesc.trim()
            val label = when {
                cleanText.isNotEmpty() && cleanDesc.isNotEmpty() && !cleanText.equals(cleanDesc, ignoreCase = true) ->
                    "$cleanText ($cleanDesc)"
                cleanText.isNotEmpty() -> cleanText
                cleanDesc.isNotEmpty() -> cleanDesc
                isEditable -> shortViewId.ifBlank { "Ô nhập văn bản" }
                isClickable && shortViewId.isNotBlank() -> shortViewId
                else -> ""
            }

            if (label.isBlank()) return null

            val role = when {
                isEditable -> "INPUT"
                isClickable -> "BTN"
                else -> "TXT"
            }

            return CompressedUiNode(
                role = role,
                label = label.take(65),
                viewId = shortViewId,
                centerX = bounds.centerX(),
                centerY = bounds.centerY()
            )
        }

        /**
         * Phân tích output JSON qua [JsonCommandParser] và thực thi với chốt chặn [SafetyGuard] + timeout 15s.
         */
        suspend fun executeCommandJson(rawJson: String): Result<String> {
            val app = AgentApp.instance
            val settings = app.configRepository.settings.value

            if (settings.killSwitchActive) {
                val msg = "Từ chối thực thi do Kill Switch đang kích hoạt!"
                AgentLogBus.security("Accessibility", msg)
                return Result.failure(IllegalStateException(msg))
            }

            val currentPkg = activeInstance?.currentActivePackageSafe()
            val parsedCmd = JsonCommandParser.parse(rawOutput = rawJson, currentPkg = currentPkg)

            if (parsedCmd.action == AgentAction.IGNORE) {
                AgentLogBus.security("CommandParser", "Đã chặn/bỏ qua lệnh JSON: ${parsedCmd.reason}")
                return Result.failure(SecurityException(parsedCmd.reason))
            }

            return executeWorkflowWithLimits(listOf(parsedCmd))
        }

        suspend fun executeWorkflowWithLimits(
            commands: List<AgentCommand>,
            stepDelayMs: Long = 600L
        ): Result<String> {
            val settings = AgentApp.instance.configRepository.settings.value
            if (settings.killSwitchActive) {
                return Result.failure(IllegalStateException("Kill Switch đang bật!"))
            }

            aborted.set(false)
            val boundedSteps = commands.take(MAX_WORKFLOW_STEPS)

            val service = activeInstance
            if (service == null) {
                if (settings.dryRun) {
                    val preview = boundedSteps.joinToString(" -> ") { "${it.action}(pkg=${it.target_pkg ?: "-"}, id=${it.target_id ?: "-"})" }
                    val msg = "[DRY-RUN] (Accessibility chưa bật) Sẽ thực thi: $preview"
                    AgentLogBus.dryRun("Accessibility", msg)
                    return Result.success(msg)
                }
                val msg = "Chưa bật quyền AccessibilityService trong Cài đặt hệ thống."
                AgentLogBus.error("Accessibility", msg)
                return Result.failure(IllegalStateException(msg))
            }

            return try {
                withTimeout(MAX_WORKFLOW_TIMEOUT_MS) {
                    var lastResult = "Hoàn thành ${boundedSteps.size} bước."
                    for ((index, step) in boundedSteps.withIndex()) {
                        lastResult = service.executeAgentCommandInternal(step).getOrThrow()
                        if (index < boundedSteps.lastIndex && !settings.dryRun) {
                            delay(stepDelayMs)
                        }
                    }
                    Result.success(lastResult)
                }
            } catch (e: TimeoutCancellationException) {
                val msg = "Đã tự động ngắt chuỗi Accessibility do vượt quá timeout 15 giây!"
                AgentLogBus.error("Accessibility", msg)
                Result.failure(IllegalStateException(msg, e))
            } catch (e: Exception) {
                AgentLogBus.error("Accessibility", "Lỗi thực thi chuỗi thao tác: ${e.message}")
                Result.failure(e)
            }
        }

        /**
         * Tự động gửi tin nhắn hoặc gọi điện trên Zalo & Messenger với cơ chế bấm nút Gửi 4 lớp có xác minh.
         */
        suspend fun executeMessagingAppTask(
            taskType: TaskType,
            targetNameOrPhone: String,
            messageContent: String
        ): Result<String> {
            val targetPkg = taskType.appPackage
                ?: return Result.failure(IllegalArgumentException("Loại tác vụ $taskType không dùng Accessibility."))

            val settings = AgentApp.instance.configRepository.settings.value
            if (!SafetyGuard.checkAndLogAccess(targetPkg, settings.killSwitchActive, "SchedAccessibility")) {
                return Result.failure(SecurityException("Bị chặn bởi SafetyGuard hoặc Kill Switch."))
            }

            if (settings.dryRun) {
                val actionDesc = if (taskType.isCall) {
                    "bấm nút Gọi thoại"
                } else {
                    "điền \"$messageContent\" vào ô EditText và bấm nút Gửi/Send"
                }
                val msg = "[DRY-RUN] Lịch hẹn ${taskType.labelVi}: Sẽ mở '$targetPkg' -> Tìm kiếm '$targetNameOrPhone' -> Chọn kết quả đầu tiên -> $actionDesc. (Hãy chuyển sang LIVE THẬT ở góc phải trên để mở app làm thật!)"
                AgentLogBus.dryRun("SchedAccessibility", msg)
                return Result.success(msg)
            }

            val service = activeInstance
                ?: return Result.failure(IllegalStateException("Chưa bật quyền AccessibilityService để điều khiển ${taskType.labelVi}."))

            aborted.set(false)

            return try {
                withTimeout(MAX_WORKFLOW_TIMEOUT_MS) {
                    // Bước 1: Mở ứng dụng Zalo / Messenger
                    AgentLogBus.info("SchedAccessibility", "Bước 1: Mở ${taskType.labelVi} ($targetPkg)...")
                    service.performOpenApp(targetPkg)
                    service.waitForTargetPackageWindow(targetPkg, maxWaitMs = 3500L)
                    delay(500L)

                    // Bước 2: Tìm và chạm thanh Tìm kiếm
                    val searchTrigger = service.waitForNode(maxWaitMs = 3000L) { node ->
                        val t = node.text?.toString().orEmpty()
                        val d = node.contentDescription?.toString().orEmpty()
                        val id = node.viewIdResourceName?.substringAfterLast('/').orEmpty().lowercase()
                        t.contains("Tìm kiếm", true) || t.equals("Tìm", true) || t.contains("Search", true) ||
                            d.contains("Tìm kiếm", true) || d.contains("Search", true) ||
                            id.contains("search")
                    } ?: error("Không tìm thấy thanh Tìm kiếm trong ${taskType.labelVi}.")

                    if (!searchTrigger.isEditable) {
                        service.clickNodeOrTapCenter(searchTrigger)
                        delay(650L)
                    }

                    // Bước 3: Điền tên/SĐT người nhận vào ô EditText tìm kiếm
                    val searchInput = service.waitForNode(maxWaitMs = 2500L) { it.isEditable }
                        ?: error("Không tìm thấy ô nhập Tìm kiếm.")
                    service.setTextIntoNode(searchInput, targetNameOrPhone)
                    delay(1200L)

                    // Bước 4: Chọn kết quả liên hệ đầu tiên (loại trừ ô EditText tìm kiếm)
                    val contactResult = service.waitForNode(maxWaitMs = 3000L) { node ->
                        if (node.isEditable) return@waitForNode false
                        val t = node.text?.toString()?.trim().orEmpty()
                        val d = node.contentDescription?.toString()?.trim().orEmpty()
                        t.contains(targetNameOrPhone, ignoreCase = true) ||
                            d.contains(targetNameOrPhone, ignoreCase = true)
                    } ?: error("Không tìm thấy liên hệ '$targetNameOrPhone'.")

                    service.clickNodeOrTapCenter(contactResult)
                    delay(1100L)

                    if (taskType.isCall) {
                        // Bước 5: Tìm và bấm nút Gọi thoại
                        val callBtn = service.waitForNode(maxWaitMs = 2800L) { node ->
                            val t = node.text?.toString().orEmpty()
                            val d = node.contentDescription?.toString().orEmpty()
                            val id = node.viewIdResourceName?.substringAfterLast('/').orEmpty().lowercase()
                            d.contains("Gọi thoại", true) || d.contains("Cuộc gọi thoại", true) ||
                                d.equals("Gọi", true) || d.contains("Audio call", true) ||
                                d.contains("Voice call", true) || t.equals("Gọi", true) ||
                                (id.contains("call") && !id.contains("video"))
                        } ?: error("Không tìm thấy nút Gọi thoại trong cuộc trò chuyện.")

                        service.clickNodeOrTapCenter(callBtn)
                        val okMsg = "Đã thực hiện ${taskType.labelVi} tới '$targetNameOrPhone'."
                        AgentLogBus.action("SchedAccessibility", okMsg)
                        Result.success(okMsg)
                    } else {
                        // Bước 5: Điền nội dung tin nhắn vào ô chat EditText
                        val chatInput = service.waitForNode(maxWaitMs = 2800L) { node ->
                            val id = node.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
                            node.isEditable && !id.contains("search")
                        } ?: service.waitForNode(maxWaitMs = 1000L) { it.isEditable }
                            ?: error("Không tìm thấy ô nhập tin nhắn trong cuộc trò chuyện.")

                        service.setTextIntoNode(chatInput, messageContent)

                        // Bước 6: Bấm nút Gửi 4 lớp (Label/ID -> Icon bên phải EditText -> IME_ENTER -> Tọa độ lề phải)
                        val sentConfirmed = service.clickChatSendButtonWithVerification(messageContent)
                        if (!sentConfirmed) {
                            error("Đã điền tin nhắn nhưng ứng dụng chưa xác nhận gửi đi (hãy kiểm tra nút Gửi trên màn hình).")
                        }
                        val okMsg = "Đã soạn và BẤM GỬI thành công tin nhắn ${taskType.labelVi} tới '$targetNameOrPhone'!"
                        AgentLogBus.action("SchedAccessibility", okMsg)
                        Result.success(okMsg)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                val msg = "Ngắt tự động hóa ${taskType.labelVi} do vượt quá timeout 15 giây."
                AgentLogBus.error("SchedAccessibility", msg)
                Result.failure(IllegalStateException(msg, e))
            } catch (e: Exception) {
                AgentLogBus.error("SchedAccessibility", "Lỗi ${taskType.labelVi}: ${e.message}")
                Result.failure(e)
            }
        }

        fun readCurrentScreenSafe(): String {
            val service = activeInstance
                ?: return "[Chưa cấp quyền AccessibilityService]"
            return service.dumpCompressedScreenSummary()
        }
    }
}
