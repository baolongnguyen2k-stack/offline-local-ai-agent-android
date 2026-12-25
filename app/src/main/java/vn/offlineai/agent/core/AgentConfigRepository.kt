package vn.offlineai.agent.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import vn.offlineai.agent.security.SafetyGuard
import java.io.File

/**
 * Thông tin ứng dụng nhắn tin hỗ trợ bật/tắt Auto-Reply riêng lẻ trên UI.
 */
data class MessagingAppOption(
    val packageName: String,
    val displayName: String
)

/**
 * Trạng thái cấu hình toàn cục của Local AI Agent.
 * Mặc định [dryRun] = true theo yêu cầu bảo mật bắt buộc.
 */
data class AgentSettings(
    val dryRun: Boolean = true,
    val autoReplyEnabled: Boolean = false,
    val killSwitchActive: Boolean = false,
    val persistentNotificationEnabled: Boolean = true,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
    val ruleFirstEnabled: Boolean = true,
    val groupSummaryEnabled: Boolean = true,
    val humanApprovalRequired: Boolean = false,
    val batteryThermalGuardEnabled: Boolean = true,
    val autoCleanLogs7Days: Boolean = true,
    val selectedModelPath: String = "",
    val enabledMessagingApps: Set<String> = DEFAULT_ENABLED_APPS,
    val customBlockedPackages: Set<String> = emptySet()
) {
    /**
     * Xuất cấu hình ra chuỗi JSON chuẩn UTF-8 để lưu ra file `.json`.
     */
    fun toExportJson(): String {
        val root = JSONObject()
        root.put("schemaVersion", 1)
        root.put("dryRun", dryRun)
        root.put("autoReplyEnabled", autoReplyEnabled)
        root.put("persistentNotificationEnabled", persistentNotificationEnabled)
        root.put("systemPrompt", systemPrompt)
        root.put("cooldownSeconds", cooldownSeconds)
        root.put("ruleFirstEnabled", ruleFirstEnabled)
        root.put("groupSummaryEnabled", groupSummaryEnabled)
        root.put("humanApprovalRequired", humanApprovalRequired)
        root.put("batteryThermalGuardEnabled", batteryThermalGuardEnabled)
        root.put("autoCleanLogs7Days", autoCleanLogs7Days)
        root.put("selectedModelPath", selectedModelPath)
        root.put("enabledMessagingApps", JSONArray(enabledMessagingApps.sorted()))
        root.put("customBlockedPackages", JSONArray(customBlockedPackages.sorted()))
        return root.toString(2)
    }

    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "Đang chạy xe/bận, trả lời ngắn gọn lịch sự bằng tiếng Việt dưới 20 từ."
        const val DEFAULT_COOLDOWN_SECONDS = 30

        val KNOWN_MESSAGING_APPS = listOf(
            MessagingAppOption("com.zing.zalo", "Zalo"),
            MessagingAppOption("com.facebook.orca", "Messenger"),
            MessagingAppOption("com.google.android.apps.messaging", "Google Messages (SMS)"),
            MessagingAppOption("com.samsung.android.messaging", "Samsung SMS"),
            MessagingAppOption("com.android.mms", "Tin nhắn SMS mặc định"),
            MessagingAppOption("org.telegram.messenger", "Telegram"),
            MessagingAppOption("com.whatsapp", "WhatsApp"),
            MessagingAppOption("com.viber.voip", "Viber")
        )

        val DEFAULT_ENABLED_APPS: Set<String> = KNOWN_MESSAGING_APPS
            .map { it.packageName }
            .toSet()

        /**
         * Phân tích file cấu hình `.json` khi người dùng Import.
         * Luôn giữ nguyên chốt an toàn: lọc bỏ mọi app thuộc SafetyGuard khỏi danh sách Auto-Reply.
         */
        fun fromImportJson(jsonString: String, currentModelPath: String = ""): Result<AgentSettings> =
            runCatching {
                val obj = JSONObject(jsonString.trim())
                val enabledApps = mutableSetOf<String>()
                val appsArr = obj.optJSONArray("enabledMessagingApps")
                if (appsArr != null) {
                    for (i in 0 until appsArr.length()) {
                        val pkg = appsArr.optString(i, "").trim()
                        if (pkg.isNotEmpty() && !SafetyGuard.isHardcodedBlocked(pkg)) {
                            enabledApps.add(pkg)
                        }
                    }
                } else {
                    enabledApps.addAll(DEFAULT_ENABLED_APPS)
                }

                val customBlocked = mutableSetOf<String>()
                val blockedArr = obj.optJSONArray("customBlockedPackages")
                if (blockedArr != null) {
                    for (i in 0 until blockedArr.length()) {
                        val pkg = blockedArr.optString(i, "").trim().lowercase()
                        if (pkg.contains('.')) {
                            customBlocked.add(pkg)
                        }
                    }
                }

                AgentSettings(
                    // Khi import cấu hình mới, mặc định ưu tiên dryRun từ file (hoặc true nếu thiếu)
                    dryRun = obj.optBoolean("dryRun", true),
                    autoReplyEnabled = obj.optBoolean("autoReplyEnabled", false),
                    killSwitchActive = false,
                    persistentNotificationEnabled = obj.optBoolean("persistentNotificationEnabled", true),
                    systemPrompt = obj.optString("systemPrompt", DEFAULT_SYSTEM_PROMPT)
                        .ifBlank { DEFAULT_SYSTEM_PROMPT },
                    cooldownSeconds = obj.optInt("cooldownSeconds", DEFAULT_COOLDOWN_SECONDS)
                        .coerceIn(5, 3600),
                    ruleFirstEnabled = obj.optBoolean("ruleFirstEnabled", true),
                    groupSummaryEnabled = obj.optBoolean("groupSummaryEnabled", true),
                    humanApprovalRequired = obj.optBoolean("humanApprovalRequired", false),
                    batteryThermalGuardEnabled = obj.optBoolean("batteryThermalGuardEnabled", true),
                    autoCleanLogs7Days = obj.optBoolean("autoCleanLogs7Days", true),
                    selectedModelPath = obj.optString("selectedModelPath", currentModelPath),
                    enabledMessagingApps = enabledApps.filterNot { it in customBlocked }.toSet(),
                    customBlockedPackages = customBlocked
                )
            }
    }
}

/**
 * Lưu trữ và đồng bộ cấu hình Agent qua SharedPreferences + StateFlow, hỗ trợ Export/Import JSON.
 */
class AgentConfigRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadFromPrefs())
    val settings: StateFlow<AgentSettings> = _settings.asStateFlow()

    private fun loadFromPrefs(): AgentSettings {
        return AgentSettings(
            dryRun = prefs.getBoolean(KEY_DRY_RUN, true),
            autoReplyEnabled = prefs.getBoolean(KEY_AUTO_REPLY, false),
            killSwitchActive = prefs.getBoolean(KEY_KILL_SWITCH, false),
            persistentNotificationEnabled = prefs.getBoolean(KEY_PERSISTENT_NOTIF, true),
            systemPrompt = prefs.getString(KEY_SYSTEM_PROMPT, AgentSettings.DEFAULT_SYSTEM_PROMPT)
                ?: AgentSettings.DEFAULT_SYSTEM_PROMPT,
            cooldownSeconds = prefs.getInt(KEY_COOLDOWN_SECONDS, AgentSettings.DEFAULT_COOLDOWN_SECONDS)
                .coerceIn(5, 3600),
            ruleFirstEnabled = prefs.getBoolean(KEY_RULE_FIRST, true),
            groupSummaryEnabled = prefs.getBoolean(KEY_GROUP_SUMMARY, true),
            humanApprovalRequired = prefs.getBoolean(KEY_HUMAN_APPROVAL, false),
            batteryThermalGuardEnabled = prefs.getBoolean(KEY_BATTERY_THERMAL_GUARD, true),
            autoCleanLogs7Days = prefs.getBoolean(KEY_AUTO_CLEAN_LOGS, true),
            selectedModelPath = prefs.getString(KEY_MODEL_PATH, "") ?: "",
            enabledMessagingApps = prefs.getStringSet(KEY_ENABLED_APPS, null)?.toSet()
                ?: AgentSettings.DEFAULT_ENABLED_APPS,
            customBlockedPackages = prefs.getStringSet(KEY_CUSTOM_BLOCKLIST, null)?.toSet()
                ?: emptySet()
        )
    }

    private fun persistAll(newSettings: AgentSettings) {
        prefs.edit()
            .putBoolean(KEY_DRY_RUN, newSettings.dryRun)
            .putBoolean(KEY_AUTO_REPLY, newSettings.autoReplyEnabled)
            .putBoolean(KEY_KILL_SWITCH, newSettings.killSwitchActive)
            .putBoolean(KEY_PERSISTENT_NOTIF, newSettings.persistentNotificationEnabled)
            .putString(KEY_SYSTEM_PROMPT, newSettings.systemPrompt)
            .putInt(KEY_COOLDOWN_SECONDS, newSettings.cooldownSeconds)
            .putBoolean(KEY_RULE_FIRST, newSettings.ruleFirstEnabled)
            .putBoolean(KEY_GROUP_SUMMARY, newSettings.groupSummaryEnabled)
            .putBoolean(KEY_HUMAN_APPROVAL, newSettings.humanApprovalRequired)
            .putBoolean(KEY_BATTERY_THERMAL_GUARD, newSettings.batteryThermalGuardEnabled)
            .putBoolean(KEY_AUTO_CLEAN_LOGS, newSettings.autoCleanLogs7Days)
            .putString(KEY_MODEL_PATH, newSettings.selectedModelPath)
            .putStringSet(KEY_ENABLED_APPS, newSettings.enabledMessagingApps)
            .putStringSet(KEY_CUSTOM_BLOCKLIST, newSettings.customBlockedPackages)
            .apply()
        _settings.value = newSettings
    }

    fun setDryRun(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DRY_RUN, enabled).apply()
        _settings.value = _settings.value.copy(dryRun = enabled)
        AgentLogBus.security(
            "Config",
            if (enabled) "Đã BẬT chế độ DRY_RUN (Chỉ ghi log, KHÔNG gửi/bấm/gọi thật)."
            else "Đã TẮT DRY_RUN -> Agent sẽ gửi tin nhắn, gọi điện và thao tác THẬT!"
        )
    }

    fun setAutoReplyEnabled(enabled: Boolean) {
        if (enabled && _settings.value.killSwitchActive) {
            AgentLogBus.security("Config", "Không thể bật Auto-Reply khi Kill Switch đang kích hoạt!")
            return
        }
        prefs.edit().putBoolean(KEY_AUTO_REPLY, enabled).apply()
        _settings.value = _settings.value.copy(autoReplyEnabled = enabled)
        AgentLogBus.info(
            "Config",
            if (enabled) "Đã BẬT tự động trả lời thông báo." else "Đã TẮT tự động trả lời thông báo."
        )
    }

    fun setAppAutoReply(packageName: String, enabled: Boolean) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val updated = _settings.value.enabledMessagingApps.toMutableSet().apply {
            if (enabled) add(pkg) else remove(pkg)
        }.toSet()
        prefs.edit().putStringSet(KEY_ENABLED_APPS, updated).apply()
        _settings.value = _settings.value.copy(enabledMessagingApps = updated)
        AgentLogBus.info("Config", "${if (enabled) "Bật" else "Tắt"} Auto-Reply cho $pkg")
    }

    fun setSystemPrompt(prompt: String) {
        prefs.edit().putString(KEY_SYSTEM_PROMPT, prompt).apply()
        _settings.value = _settings.value.copy(systemPrompt = prompt)
    }

    fun setCooldownSeconds(seconds: Int) {
        val valid = seconds.coerceIn(5, 3600)
        prefs.edit().putInt(KEY_COOLDOWN_SECONDS, valid).apply()
        _settings.value = _settings.value.copy(cooldownSeconds = valid)
        AgentLogBus.info("Config", "Đã cập nhật thời gian chống spam (cooldown): ${valid}s.")
    }

    fun setRuleFirstEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RULE_FIRST, enabled).apply()
        _settings.value = _settings.value.copy(ruleFirstEnabled = enabled)
        AgentLogBus.info("Config", "Chế độ 'Rule-based trước, AI sau': ${if (enabled) "BẬT" else "TẮT"}")
    }

    fun setGroupSummaryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_SUMMARY, enabled).apply()
        _settings.value = _settings.value.copy(groupSummaryEnabled = enabled)
        AgentLogBus.info("Config", "Gom/tóm tắt tin nhắn nhóm chat dài: ${if (enabled) "BẬT" else "TẮT"}")
    }

    fun setHumanApprovalRequired(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HUMAN_APPROVAL, enabled).apply()
        _settings.value = _settings.value.copy(humanApprovalRequired = enabled)
        AgentLogBus.info(
            "Config",
            "Chế độ duyệt trước (Human-in-the-loop [GỬI]/[BỎ QUA]): ${if (enabled) "BẬT" else "TẮT"}"
        )
    }

    fun setBatteryThermalGuardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BATTERY_THERMAL_GUARD, enabled).apply()
        _settings.value = _settings.value.copy(batteryThermalGuardEnabled = enabled)
        AgentLogBus.info("Config", "Bộ lọc bảo vệ Pin (<15%) & Nhiệt độ: ${if (enabled) "BẬT" else "TẮT"}")
    }

    fun setAutoCleanLogs7Days(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CLEAN_LOGS, enabled).apply()
        _settings.value = _settings.value.copy(autoCleanLogs7Days = enabled)
        AgentLogBus.info("Config", "Tự động dọn log cũ sau 7 ngày: ${if (enabled) "BẬT" else "TẮT"}")
    }

    fun setSelectedModelPath(path: String) {
        prefs.edit().putString(KEY_MODEL_PATH, path).apply()
        _settings.value = _settings.value.copy(selectedModelPath = path)
    }

    fun setPersistentNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PERSISTENT_NOTIF, enabled).apply()
        _settings.value = _settings.value.copy(persistentNotificationEnabled = enabled)
    }

    fun addCustomBlockedPackage(packageName: String): Boolean {
        val normalized = packageName.trim().lowercase()
        if (normalized.isBlank() || !normalized.contains('.')) return false
        val updated = (_settings.value.customBlockedPackages + normalized).toSet()
        val cleanedApps = _settings.value.enabledMessagingApps.filterNot { it.lowercase() == normalized }.toSet()
        prefs.edit()
            .putStringSet(KEY_CUSTOM_BLOCKLIST, updated)
            .putStringSet(KEY_ENABLED_APPS, cleanedApps)
            .apply()
        _settings.value = _settings.value.copy(
            customBlockedPackages = updated,
            enabledMessagingApps = cleanedApps
        )
        AgentLogBus.security("SafetyGuard", "Đã thêm '$normalized' vào danh sách chặn tùy chỉnh.")
        return true
    }

    fun removeCustomBlockedPackage(packageName: String) {
        val normalized = packageName.trim().lowercase()
        val updated = (_settings.value.customBlockedPackages - normalized).toSet()
        prefs.edit().putStringSet(KEY_CUSTOM_BLOCKLIST, updated).apply()
        _settings.value = _settings.value.copy(customBlockedPackages = updated)
        AgentLogBus.security("SafetyGuard", "Đã gỡ '$normalized' khỏi danh sách chặn tùy chỉnh.")
    }

    fun exportJsonConfig(): String = _settings.value.toExportJson()

    fun importJsonConfig(jsonString: String): Result<Unit> {
        return AgentSettings.fromImportJson(jsonString, _settings.value.selectedModelPath)
            .map { imported ->
                SafetyGuard.updateCustomBlocklist(imported.customBlockedPackages)
                persistAll(imported)
                AgentLogBus.action("Config", "Đã nhập (Import) cấu hình từ file .json thành công.")
            }
            .onFailure { err ->
                AgentLogBus.error("Config", "Lỗi khi đọc file cấu hình .json: ${err.message}")
            }
    }

    /**
     * Kích hoạt Kill Switch khẩn cấp: khóa toàn bộ Agent, tắt Auto-Reply và ép bật lại DRY_RUN = true.
     */
    fun activateKillSwitch(source: String) {
        prefs.edit()
            .putBoolean(KEY_KILL_SWITCH, true)
            .putBoolean(KEY_AUTO_REPLY, false)
            .putBoolean(KEY_DRY_RUN, true)
            .apply()
        _settings.value = _settings.value.copy(
            killSwitchActive = true,
            autoReplyEnabled = false,
            dryRun = true
        )
        AgentLogBus.security(
            "KILL-SWITCH",
            "ĐÃ KÍCH HOẠT KILL SWITCH từ [$source]! Đã ngắt toàn bộ AI, Lịch hẹn, Auto-Reply và đưa về DRY_RUN = true."
        )
    }

    fun resetKillSwitch() {
        prefs.edit()
            .putBoolean(KEY_KILL_SWITCH, false)
            .putBoolean(KEY_DRY_RUN, true)
            .apply()
        _settings.value = _settings.value.copy(
            killSwitchActive = false,
            dryRun = true
        )
        AgentLogBus.security(
            "KILL-SWITCH",
            "Đã gỡ trạng thái Kill Switch. Chế độ DRY_RUN vẫn giữ BẬT để bảo vệ an toàn."
        )
    }

    companion object {
        private const val PREFS_NAME = "offline_ai_agent_prefs"
        private const val KEY_DRY_RUN = "dry_run"
        private const val KEY_AUTO_REPLY = "auto_reply_enabled"
        private const val KEY_KILL_SWITCH = "kill_switch_active"
        private const val KEY_PERSISTENT_NOTIF = "persistent_notif_enabled"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_COOLDOWN_SECONDS = "cooldown_seconds"
        private const val KEY_RULE_FIRST = "rule_first_enabled"
        private const val KEY_GROUP_SUMMARY = "group_summary_enabled"
        private const val KEY_HUMAN_APPROVAL = "human_approval_required"
        private const val KEY_BATTERY_THERMAL_GUARD = "battery_thermal_guard"
        private const val KEY_AUTO_CLEAN_LOGS = "auto_clean_logs_7d"
        private const val KEY_MODEL_PATH = "selected_model_path"
        private const val KEY_ENABLED_APPS = "enabled_messaging_apps"
        private const val KEY_CUSTOM_BLOCKLIST = "custom_blocklist"

        fun defaultModelsDirectory(): File {
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            return File(docsDir, "Models")
        }
    }
}
