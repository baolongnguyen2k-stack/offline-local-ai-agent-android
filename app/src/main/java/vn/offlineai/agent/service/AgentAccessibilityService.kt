package vn.offlineai.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.data.TaskType
import vn.offlineai.agent.security.SafetyGuard
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Node giao diện rút gọn phục vụ thuật toán nén cây `AccessibilityNodeInfo` cho LLM.
 */
data class CompressedUiNode(
    val role: String,
    val label: String,
    val viewId: String,
    val centerX: Int,
    val centerY: Int
) {
    fun toPromptLine(): String {
        val idPart = if (viewId.isNotBlank()) " #$viewId" else ""
        return "[$role]$idPart \"$label\" @($centerX,$centerY)"
    }
}

/**
 * Biểu diễn lệnh JSON từ AI để điều khiển ứng dụng khác qua AccessibilityService.
 */
data class AgentActionCommand(
    val action: String,
    val packageName: String = "",
    val text: String = "",
    val targetText: String = "",
    val viewId: String = "",
    val contentDesc: String = "",
    val x: Float = -1f,
    val y: Float = -1f,
    val startX: Float = 540f,
    val startY: Float = 1500f,
    val endX: Float = 540f,
    val endY: Float = 500f,
    val durationMs: Long = 350L,
    val direction: String = "FORWARD"
) {
    companion object {
        fun fromJson(jsonString: String): Result<AgentActionCommand> = runCatching {
            val cleanJson = jsonString.trim()
            val obj = JSONObject(cleanJson)
            val action = obj.optString("action", "").trim().uppercase()
            require(action.isNotEmpty()) { "Thiếu trường 'action' trong lệnh JSON." }

            AgentActionCommand(
                action = action,
                packageName = obj.optString("packageName", "").trim(),
                text = obj.optString("text", ""),
                targetText = obj.optString("targetText", "").trim(),
                viewId = obj.optString("viewId", "").trim(),
                contentDesc = obj.optString("contentDesc", "").trim(),
                x = obj.optDouble("x", -1.0).toFloat(),
                y = obj.optDouble("y", -1.0).toFloat(),
                startX = obj.optDouble("startX", 540.0).toFloat(),
                startY = obj.optDouble("startY", 1500.0).toFloat(),
                endX = obj.optDouble("endX", 540.0).toFloat(),
                endY = obj.optDouble("endY", 500.0).toFloat(),
                durationMs = obj.optLong("durationMs", 350L).coerceIn(50L, 5000L),
                direction = obj.optString("direction", "FORWARD").trim().uppercase()
            )
        }
    }
}

/**
 * AccessibilityService thực hiện thao tác tự động trên màn hình với các cơ chế bảo vệ:
 * 1. Ngắt tức thì nếu màn hình hiện tại hoặc package đích thuộc [SafetyGuard].
 * 2. Hàm nén/lọc `AccessibilityNodeInfo` loại bỏ các node rỗng vô nghĩa, chỉ giữ nút bấm, ô nhập và văn bản.
 * 3. Giới hạn **timeout tối đa 15 giây** (`MAX_WORKFLOW_TIMEOUT_MS`) và **số bước tối đa** (`MAX_WORKFLOW_STEPS = 8`)
 *    cho mỗi chuỗi thao tác để chống treo / lặp vô hạn.
 * 4. Hỗ trợ kịch bản tự động gửi tin nhắn / gọi điện trên Zalo & Messenger cho [vn.offlineai.agent.scheduler.ScheduledTaskManager].
 */
class AgentAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastObservedForegroundPackage: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        aborted.set(false)
        AgentLogBus.info("Accessibility", "Đã kết nối AgentAccessibilityService.")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        activeInstance = null
        AgentLogBus.info("Accessibility", "Đã ngắt kết nối AgentAccessibilityService.")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        activeInstance = null
        super.onDestroy()
    }

    override fun onInterrupt() {
        AgentLogBus.security("Accessibility", "Hệ thống yêu cầu ngắt AccessibilityService (onInterrupt).")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPkg = event?.packageName?.toString()?.trim().orEmpty()
        if (eventPkg.isEmpty()) return

        lastObservedForegroundPackage = eventPkg
        if (eventPkg.equals(packageName, ignoreCase = true)) return

        // QUY TẮC TUYỆT ĐỐI: Ngắt ngay khi phát hiện ứng dụng thuộc SafetyGuard trên màn hình
        if (SafetyGuard.isBlocked(eventPkg)) {
            aborted.set(true)
            if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                AgentLogBus.security(
                    "Accessibility",
                    "PHÁT HIỆN APP BẢO VỆ '$eventPkg' -> Đã ngắt mọi chuỗi hành động và không đọc màn hình!"
                )
            }
        }
    }

    /**
     * Nén và lọc cây `AccessibilityNodeInfo` hiện tại:
     * - Loại bỏ toàn bộ container/layout rỗng không mang thông tin.
     * - Chỉ giữ lại nút bấm (`BTN`), ô nhập liệu (`INPUT`), và văn bản hiển thị (`TXT`).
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
                "Từ chối đọc/nén AccessibilityNodeInfo của ứng dụng bảo vệ '$rootPkg'!"
            )
            return "[CHẶN BỞI SAFETYGUARD] Không được phép đọc giao diện '$rootPkg'."
        }

        val collected = ArrayList<CompressedUiNode>(maxNodes)
        val seenSignatures = HashSet<String>()
        compressNodeRecursive(root, collected, seenSignatures, maxNodes)

        return buildString {
            appendLine("Package: $rootPkg (Đã nén còn ${collected.size} phần tử hữu ích)")
            collected.forEach { appendLine(it.toPromptLine()) }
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

    private fun assertForegroundWindowSafe(allowOpenAppTransition: Boolean) {
        val settings = AgentApp.instance.configRepository.settings.value
        if (settings.killSwitchActive || aborted.get()) {
            error("Đã dừng thao tác do Kill Switch hoặc tín hiệu ngắt bảo mật!")
        }

        if (!allowOpenAppTransition) {
            val fgPkg = rootInActiveWindow?.packageName?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: lastObservedForegroundPackage
            if (fgPkg.isNotBlank() && !fgPkg.equals(packageName, ignoreCase = true)) {
                if (!SafetyGuard.checkAndLogAccess(fgPkg, settings.killSwitchActive, "Accessibility")) {
                    error("SafetyGuard ngắt thao tác vì màn hình hiện tại thuộc '$fgPkg'.")
                }
            }
        }
    }

    private fun executeSingleStepInternal(cmd: AgentActionCommand): Result<String> = runCatching {
        val settings = AgentApp.instance.configRepository.settings.value

        if (cmd.packageName.isNotBlank()) {
            if (!SafetyGuard.checkAndLogAccess(cmd.packageName, settings.killSwitchActive, "Accessibility")) {
                error("SafetyGuard chặn thao tác tới package '${cmd.packageName}'.")
            }
        }

        assertForegroundWindowSafe(allowOpenAppTransition = cmd.action == "OPEN_APP")

        if (settings.dryRun) {
            val dryRunMsg = "[DRY-RUN] Sẽ thực thi: ${describeCommand(cmd)}"
            AgentLogBus.dryRun("Accessibility", dryRunMsg)
            return@runCatching dryRunMsg
        }

        val resultMsg = when (cmd.action) {
            "OPEN_APP" -> performOpenApp(cmd.packageName)
            "READ_SCREEN" -> {
                val summary = dumpCompressedScreenSummary(maxNodes = 30)
                "Đã đọc & nén màn hình (${summary.lines().size} dòng)."
            }
            "CLICK" -> performClick(cmd)
            "SET_TEXT" -> performSetText(cmd)
            "SWIPE" -> performSwipe(cmd.startX, cmd.startY, cmd.endX, cmd.endY, cmd.durationMs)
            "SCROLL" -> performScroll(cmd.direction)
            "BACK" -> {
                if (performGlobalAction(GLOBAL_ACTION_BACK)) "Đã bấm BACK."
                else error("Không thể thực hiện GLOBAL_ACTION_BACK.")
            }
            "HOME" -> {
                if (performGlobalAction(GLOBAL_ACTION_HOME)) "Đã bấm HOME."
                else error("Không thể thực hiện GLOBAL_ACTION_HOME.")
            }
            else -> error("Lệnh JSON không hỗ trợ: '${cmd.action}'")
        }

        AgentLogBus.action("Accessibility", resultMsg)
        resultMsg
    }

    private fun performOpenApp(targetPkg: String): String {
        require(targetPkg.isNotBlank()) { "Lệnh OPEN_APP thiếu 'packageName'." }
        if (SafetyGuard.isBlocked(targetPkg)) {
            error("SafetyGuard chặn mở ứng dụng '$targetPkg'!")
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: error("Không tìm thấy ứng dụng '$targetPkg' trên thiết bị.")

        startActivity(launchIntent)
        return "Đã mở ứng dụng '$targetPkg'."
    }

    private fun performClick(cmd: AgentActionCommand): String {
        val root = rootInActiveWindow
        if (root != null && (cmd.viewId.isNotBlank() || cmd.text.isNotBlank() || cmd.contentDesc.isNotBlank())) {
            val targetNode = findMatchingNode(
                root = root,
                viewId = cmd.viewId,
                textQuery = cmd.text,
                contentDescQuery = cmd.contentDesc,
                requireEditable = false
            )
            if (targetNode != null) {
                val clickableNode = findClickableParentOrSelf(targetNode)
                if (clickableNode != null && clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return "Đã CLICK '${cmd.text.ifBlank { cmd.viewId.ifBlank { cmd.contentDesc } }}'."
                }
                val bounds = Rect()
                targetNode.getBoundsInScreen(bounds)
                return dispatchTapGesture(bounds.exactCenterX(), bounds.exactCenterY())
            }
        }

        if (cmd.x >= 0f && cmd.y >= 0f) {
            return dispatchTapGesture(cmd.x, cmd.y)
        }
        error("Không tìm thấy phần tử phù hợp để CLICK (${cmd.text.ifBlank { cmd.contentDesc.ifBlank { cmd.viewId } }}).")
    }

    private fun performSetText(cmd: AgentActionCommand): String {
        val root = rootInActiveWindow ?: error("Không có cửa sổ hoạt động để nhập văn bản.")
        val editableNode = findMatchingNode(
            root = root,
            viewId = cmd.viewId,
            textQuery = cmd.targetText,
            contentDescQuery = cmd.contentDesc,
            requireEditable = true
        ) ?: findFirstEditableNode(root)
            ?: error("Không tìm thấy ô EditText trên màn hình.")

        editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                cmd.text
            )
        }
        val ok = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) error("Ô nhập liệu từ chối ACTION_SET_TEXT.")
        return "Đã điền văn bản (${cmd.text.length} ký tự)."
    }

    private fun performSwipe(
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
        if (!dispatchGesture(gesture, null, null)) {
            error("Hệ thống từ chối dispatchGesture (SWIPE).")
        }
        return "Đã vuốt từ (${startX.toInt()},${startY.toInt()}) -> (${endX.toInt()},${endY.toInt()})."
    }

    private fun performScroll(direction: String): String {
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

    private fun dispatchTapGesture(x: Float, y: Float): String {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        if (!dispatchGesture(gesture, null, null)) {
            error("Không thể dispatchGesture CLICK tại ($x, $y).")
        }
        return "Đã chạm tọa độ (${x.toInt()}, ${y.toInt()})."
    }

    private fun clickFirstAvailableLabel(labels: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        for (label in labels) {
            val match = findMatchingNode(
                root = root,
                viewId = "",
                textQuery = label,
                contentDescQuery = label,
                requireEditable = false
            )
            if (match != null) {
                val clickable = findClickableParentOrSelf(match)
                if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                val b = Rect()
                match.getBoundsInScreen(b)
                runCatching { dispatchTapGesture(b.exactCenterX(), b.exactCenterY()) }
                    .onSuccess { return true }
            }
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

    private fun findClickableParentOrSelf(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var current = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun findFirstEditableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        searchNodeTree(root) { it.isEditable }

    private fun findFirstScrollableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        searchNodeTree(root) { it.isScrollable }

    private fun searchNodeTree(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val found = searchNodeTree(node.getChild(i), predicate)
            if (found != null) return found
        }
        return null
    }

    companion object {
        /** Giới hạn thời gian tối đa 15 giây cho mỗi chuỗi thao tác tự động để chống treo/ANR. */
        const val MAX_WORKFLOW_TIMEOUT_MS = 15_000L

        /** Số bước tối đa cho mỗi chuỗi thao tác để tránh vòng lặp vô hạn. */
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

        /**
         * Hàm thuần túy nén/lọc một node giao diện:
         * Loại bỏ hoàn toàn các node rỗng vô nghĩa (không chữ, không mô tả, không bấm/nhập được).
         */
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

            // Loại bỏ node rỗng vô nghĩa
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
         * Thực thi một lệnh JSON đơn lẻ với chốt chặn SafetyGuard, DRY_RUN và timeout.
         */
        suspend fun executeCommandJson(rawJson: String): Result<String> {
            val cmd = AgentActionCommand.fromJson(rawJson).getOrElse { err ->
                AgentLogBus.error("Accessibility", "Lệnh JSON không hợp lệ: ${err.message}")
                return Result.failure(err)
            }
            return executeWorkflowWithLimits(listOf(cmd))
        }

        /**
         * Thực thi một chuỗi bước thao tác với giới hạn cứng:
         * - Tối đa [MAX_WORKFLOW_STEPS] bước.
         * - Timeout tối đa [MAX_WORKFLOW_TIMEOUT_MS] (15 giây).
         */
        suspend fun executeWorkflowWithLimits(
            commands: List<AgentActionCommand>,
            stepDelayMs: Long = 600L
        ): Result<String> {
            val app = AgentApp.instance
            val settings = app.configRepository.settings.value

            if (settings.killSwitchActive) {
                val msg = "Từ chối thực thi do Kill Switch đang kích hoạt!"
                AgentLogBus.security("Accessibility", msg)
                return Result.failure(IllegalStateException(msg))
            }

            aborted.set(false)
            val boundedSteps = commands.take(MAX_WORKFLOW_STEPS)
            if (commands.size > MAX_WORKFLOW_STEPS) {
                AgentLogBus.security(
                    "Accessibility",
                    "Chuỗi lệnh vượt quá $MAX_WORKFLOW_STEPS bước -> đã cắt gọn để chống lặp vô hạn."
                )
            }

            // Kiểm tra trước toàn bộ package đích trong chuỗi lệnh
            for (cmd in boundedSteps) {
                if (cmd.packageName.isNotBlank() && SafetyGuard.isBlocked(cmd.packageName)) {
                    val msg = "CHẶN BỞI SAFETYGUARD: Cấm thao tác '${cmd.action}' lên '${cmd.packageName}'!"
                    AgentLogBus.security("Accessibility", msg)
                    return Result.failure(SecurityException(msg))
                }
            }

            val service = activeInstance
            if (service == null) {
                if (settings.dryRun) {
                    val preview = boundedSteps.joinToString(" -> ") { describeCommand(it) }
                    val msg = "[DRY-RUN] (Accessibility chưa bật) Sẽ thực thi ${boundedSteps.size} bước: $preview"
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
                        lastResult = service.executeSingleStepInternal(step).getOrThrow()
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
         * Tự động hóa gửi tin nhắn hoặc gọi điện trên Zalo / Messenger cho [vn.offlineai.agent.scheduler.ScheduledTaskManager]:
         * Mở app -> Bấm Tìm kiếm -> Nhập tên/SĐT -> Chọn kết quả đầu tiên -> Bấm Gọi hoặc Điền tin nhắn & bấm Gửi ("Gửi"/"Send").
         * Chạy nghiêm ngặt trong giới hạn timeout 15 giây và tối đa 6 bước.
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
                val msg = "[DRY-RUN] Lịch hẹn ${taskType.labelVi}: Sẽ mở '$targetPkg' -> Tìm kiếm '$targetNameOrPhone' -> Chọn kết quả đầu tiên -> $actionDesc."
                AgentLogBus.dryRun("SchedAccessibility", msg)
                return Result.success(msg)
            }

            val service = activeInstance
                ?: return Result.failure(IllegalStateException("Chưa cấp quyền AccessibilityService để điều khiển ${taskType.labelVi}."))

            aborted.set(false)

            return try {
                withTimeout(MAX_WORKFLOW_TIMEOUT_MS) {
                    // Bước 1/6: Mở ứng dụng Zalo hoặc Messenger
                    service.assertForegroundWindowSafe(allowOpenAppTransition = true)
                    service.performOpenApp(targetPkg)
                    delay(1800L)

                    // Bước 2/6: Bấm vào thanh Tìm kiếm
                    service.assertForegroundWindowSafe(allowOpenAppTransition = false)
                    service.clickFirstAvailableLabel(
                        listOf("Tìm kiếm", "Tìm", "Search", "Tìm bạn bè, tin nhắn")
                    )
                    delay(900L)

                    // Bước 3/6: Nhập tên hoặc số điện thoại người nhận
                    service.assertForegroundWindowSafe(allowOpenAppTransition = false)
                    service.performSetText(
                        AgentActionCommand(
                            action = "SET_TEXT",
                            text = targetNameOrPhone,
                            targetText = "Tìm"
                        )
                    )
                    delay(1300L)

                    // Bước 4/6: Chọn kết quả liên hệ đầu tiên khớp tên/SĐT
                    service.assertForegroundWindowSafe(allowOpenAppTransition = false)
                    val clickedContact = service.clickFirstAvailableLabel(listOf(targetNameOrPhone))
                    if (!clickedContact) {
                        error("Không tìm thấy liên hệ '$targetNameOrPhone' trong kết quả tìm kiếm.")
                    }
                    delay(1100L)

                    if (taskType.isCall) {
                        // Bước 5/6: Bấm nút Gọi điện trên Zalo / Messenger
                        service.assertForegroundWindowSafe(allowOpenAppTransition = false)
                        val clickedCall = service.clickFirstAvailableLabel(
                            listOf("Gọi thoại", "Cuộc gọi thoại", "Gọi", "Audio call", "Voice call", "Call")
                        )
                        if (!clickedCall) {
                            error("Không tìm thấy nút Gọi thoại trong màn hình trò chuyện.")
                        }
                        val okMsg = "Đã thực hiện ${taskType.labelVi} tới '$targetNameOrPhone'."
                        AgentLogBus.action("SchedAccessibility", okMsg)
                        Result.success(okMsg)
                    } else {
                        // Bước 5/6: Điền nội dung tin nhắn vào ô EditText
                        service.assertForegroundWindowSafe(allowOpenAppTransition = false)
                        service.performSetText(
                            AgentActionCommand(
                                action = "SET_TEXT",
                                text = messageContent,
                                targetText = "Tin nhắn"
                            )
                        )
                        delay(600L)

                        // Bước 6/6: Bấm nút Gửi ("Gửi" / "Send")
                        service.assertForegroundWindowSafe(allowOpenAppTransition = false)
                        val sent = service.clickFirstAvailableLabel(
                            listOf("Gửi", "Send", "Gửi tin nhắn")
                        )
                        if (!sent) {
                            error("Đã điền tin nhắn nhưng không tìm thấy nút 'Gửi'/'Send'.")
                        }
                        val okMsg = "Đã gửi tin nhắn ${taskType.labelVi} tới '$targetNameOrPhone'."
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

        private fun describeCommand(cmd: AgentActionCommand): String = when (cmd.action) {
            "OPEN_APP" -> "OPEN_APP(packageName='${cmd.packageName}')"
            "READ_SCREEN" -> "READ_SCREEN(compressed=true)"
            "CLICK" -> "CLICK(text='${cmd.text}', viewId='${cmd.viewId}', x=${cmd.x}, y=${cmd.y})"
            "SET_TEXT" -> "SET_TEXT(target='${cmd.targetText.ifBlank { cmd.viewId }}', text='${cmd.text}')"
            "SWIPE" -> "SWIPE((${cmd.startX.toInt()},${cmd.startY.toInt()}) -> (${cmd.endX.toInt()},${cmd.endY.toInt()}), ${cmd.durationMs}ms)"
            "SCROLL" -> "SCROLL(direction='${cmd.direction}')"
            "BACK" -> "GLOBAL_ACTION_BACK"
            "HOME" -> "GLOBAL_ACTION_HOME"
            else -> cmd.toString()
        }
    }
}
