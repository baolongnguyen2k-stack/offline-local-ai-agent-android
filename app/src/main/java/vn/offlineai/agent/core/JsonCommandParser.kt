package vn.offlineai.agent.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.offlineai.agent.security.SafetyGuard

@Serializable
enum class AgentAction {
    CLICK,
    TYPE_TEXT,
    REPLY_NOTIFICATION,
    OPEN_APP,
    SCROLL,
    BACK,
    HOME,
    SUMMARIZE_HUD,
    WAIT,
    DONE,
    IGNORE
}

@Serializable
enum class PriorityLevel {
    LOW,
    NORMAL,
    HIGH
}

@Serializable
data class AgentCommand(
    val action: AgentAction = AgentAction.IGNORE,
    val target_pkg: String? = null,
    val target_id: Int? = null,
    val text: String? = null,
    val priority: PriorityLevel = PriorityLevel.NORMAL,
    val require_confirm: Boolean = true,
    val reason: String = ""
)

/**
 * Bộ phân tích output thô từ LLM offline (Gemma/Qwen 2B-3B) thành [AgentCommand] an toàn.
 *
 * Kiểm tra chéo 2 chiều với [SafetyGuard] (cả `currentPkg` lẫn `target_pkg`),
 * cắt gọn bản tin đồng hồ `SUMMARIZE_HUD` dưới 60 ký tự, và ép xác nhận với `TYPE_TEXT` / `REPLY_NOTIFICATION`.
 */
object JsonCommandParser {

    private val jsonConfig = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    /**
     * Parse chuỗi output thô từ LLM (có thể dính markdown fence hoặc văn bản giải thích thừa).
     * @param rawOutput Chuỗi trả về từ [vn.offlineai.agent.ai.OfflineAiEngine].
     * @param currentPkg Package name của ứng dụng đang mở/phát thông báo để đối chiếu [SafetyGuard].
     */
    fun parse(rawOutput: String?, currentPkg: String? = null): AgentCommand {
        // 1. Chặn ngay nếu app hiện tại thuộc Blocklist (trừ chính ứng dụng điều khiển)
        if (!currentPkg.equals("vn.offlineai.agent", ignoreCase = true) &&
            SafetyGuard.isBlocked(currentPkg)
        ) {
            return fallbackIgnore("SafetyGuard: App hiện tại bị chặn")
        }

        if (rawOutput.isNullOrBlank()) {
            return fallbackIgnore("Output rỗng từ LLM")
        }

        return try {
            // 2. Loại bỏ code fence markdown nếu có và trích xuất khối JSON hợp lệ đầu tiên
            val cleaned = rawOutput
                .replace("```json", "", ignoreCase = true)
                .replace("```", "")
                .trim()

            val jsonString = extractFirstBalancedJson(cleaned)
                ?: return fallbackIgnore("Không tìm thấy khối JSON hợp lệ")

            // Hỗ trợ chuẩn hóa alias cũ (packageName -> target_pkg, SET_TEXT -> TYPE_TEXT) nếu người dùng gõ tay
            val normalizedJson = normalizeLegacyAliases(jsonString)

            // 3. Giải mã JSON sang AgentCommand
            val command = jsonConfig.decodeFromString<AgentCommand>(normalizedJson)

            // 4. Kiểm tra chéo SafetyGuard với target_pkg do AI đề xuất
            if (SafetyGuard.isBlocked(command.target_pkg)) {
                return fallbackIgnore("SafetyGuard: target_pkg bị chặn (${command.target_pkg})")
            }

            // 5. Chuẩn hóa an toàn trước khi trả về
            sanitizeCommand(command)
        } catch (e: Exception) {
            fallbackIgnore("Lỗi parse JSON: ${e.message?.take(40) ?: "Unknown"}")
        }
    }

    private fun sanitizeCommand(cmd: AgentCommand): AgentCommand {
        val safeText = cmd.text?.trim()?.takeIf { it.isNotEmpty() }

        // Tự động cắt gọn dưới 60 ký tự nếu là bản tin đẩy lên đồng hồ (Smart Relay Huawei Watch Fit SE)
        val finalText = when (cmd.action) {
            AgentAction.SUMMARIZE_HUD -> safeText?.take(60)
            else -> safeText
        }

        // Bắt buộc xác nhận đối với hành động gửi tin/nhập chữ để tránh AI gửi nhầm
        val forceConfirm = when (cmd.action) {
            AgentAction.REPLY_NOTIFICATION,
            AgentAction.TYPE_TEXT -> true
            else -> cmd.require_confirm
        }

        // Nếu hành động cần text nhưng text rỗng -> fallback IGNORE
        if ((cmd.action == AgentAction.REPLY_NOTIFICATION || cmd.action == AgentAction.TYPE_TEXT) && finalText == null) {
            return fallbackIgnore("Thiếu nội dung text cho ${cmd.action}")
        }

        // Nếu hành động CLICK cần target_id nhưng null -> fallback IGNORE
        if (cmd.action == AgentAction.CLICK && cmd.target_id == null) {
            return fallbackIgnore("Thiếu target_id cho CLICK")
        }

        // Nếu hành động OPEN_APP nhưng thiếu target_pkg -> fallback IGNORE
        if (cmd.action == AgentAction.OPEN_APP && cmd.target_pkg.isNullOrBlank()) {
            return fallbackIgnore("Thiếu target_pkg cho OPEN_APP")
        }

        return cmd.copy(
            text = finalText,
            require_confirm = forceConfirm,
            reason = cmd.reason.trim().ifEmpty { "OK" }
        )
    }

    private fun fallbackIgnore(reason: String): AgentCommand {
        return AgentCommand(
            action = AgentAction.IGNORE,
            target_pkg = null,
            target_id = null,
            text = null,
            priority = PriorityLevel.LOW,
            require_confirm = false,
            reason = reason
        )
    }

    private fun normalizeLegacyAliases(json: String): String {
        var result = json
        if (!result.contains("\"target_pkg\"") && result.contains("\"packageName\"")) {
            result = result.replace("\"packageName\"", "\"target_pkg\"")
        }
        result = result.replace("\"SET_TEXT\"", "\"TYPE_TEXT\"")
        return result
    }

    private fun extractFirstBalancedJson(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }
}
