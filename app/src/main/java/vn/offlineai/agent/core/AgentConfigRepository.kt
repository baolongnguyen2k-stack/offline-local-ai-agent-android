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
import java.util.Calendar

data class MessagingAppOption(
    val packageName: String,
    val displayName: String
)

/**
 * Chế độ của nút Quick Settings Tile kéo từ thanh trạng thái Android.
 */
enum class QuickTileActionMode(val labelVi: String) {
    TOGGLE_AUTO_REPLY("Bật/Tắt Auto-Reply"),
    TRIGGER_KILL_SWITCH("Kích hoạt/Mở Kill Switch")
}

/**
 * Trạng thái cấu hình toàn cục của Local AI Agent v2.0.
 * Mặc định [dryRun] = true theo quy tắc bảo mật bắt buộc.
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
    // Tiện ích Thông báo mới: Smart Relay Huawei Watch Fit SE & Offline Parser
    val watchSmartRelayEnabled: Boolean = true,
    val offlineParserEnabled: Boolean = true,
    // Context Triggers, Quick Tile, Bong bóng nổi & SMS từ xa
    val quickTileMode: QuickTileActionMode = QuickTileActionMode.TOGGLE_AUTO_REPLY,
    val floatingBubbleEnabled: Boolean = false,
    val bluetoothTtsEnabled: Boolean = true,
    val bluetoothHeadsetConnected: Boolean = false,
    val homeWifiAutoOffEnabled: Boolean = true,
    val homeWifiSsid: String = "",
    val focusModeEnabled: Boolean = true,
    val focusModeManualActive: Boolean = false,
    val focusStartHour: Int = 20,
    val focusEndHour: Int = 22,
    val priorityContacts: String = "Bố, Mẹ, Gia đình",
    val smsRemoteEnabled: Boolean = false,
    val trustedRemotePhone: String = "",
    val smsKeywordBattery: String = "#PIN",
    val smsKeywordSummary: String = "#TOMTAT",
    // Module Học Tiếng Anh giao tiếp Offline (mặc định nhắc học 20:00 mỗi tối)
    val englishReminderEnabled: Boolean = true,
    val englishReminderHour: Int = 20,
    val englishReminderMinute: Int = 0,
    val englishAccent: String = "en-US",
    val englishSpeechRate: Float = 1.0f,
    // Model & Danh sách ứng dụng
    val selectedModelPath: String = "",
    val enabledMessagingApps: Set<String> = DEFAULT_ENABLED_APPS,
    val customBlockedPackages: Set<String> = emptySet()
) {
    /**
     * Kiểm tra xem hiện tại có đang nằm trong khung giờ Focus Mode (mặc định 20:00–22:00) hay không.
     */
    fun isFocusModeActiveNow(calendar: Calendar = Calendar.getInstance()): Boolean {
        if (focusModeManualActive) return true
        if (!focusModeEnabled) return false
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        return if (focusStartHour <= focusEndHour) {
            hour in focusStartHour until focusEndHour
        } else {
            hour >= focusStartHour || hour < focusEndHour
        }
    }

    /**
     * Kiểm tra xem người gửi có thuộc danh sách liên hệ ưu tiên (được vượt qua Focus Mode) hay không.
     */
    fun isPrioritySender(senderNameOrPhone: String): Boolean {
        if (senderNameOrPhone.isBlank() || priorityContacts.isBlank()) return false
        return priorityContacts.split(',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { token -> senderNameOrPhone.contains(token, ignoreCase = true) }
    }

    fun toExportJson(): String {
        val root = JSONObject()
        root.put("schemaVersion", 2)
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
        root.put("watchSmartRelayEnabled", watchSmartRelayEnabled)
        root.put("offlineParserEnabled", offlineParserEnabled)
        root.put("quickTileMode", quickTileMode.name)
        root.put("bluetoothTtsEnabled", bluetoothTtsEnabled)
        root.put("homeWifiAutoOffEnabled", homeWifiAutoOffEnabled)
        root.put("homeWifiSsid", homeWifiSsid)
        root.put("focusModeEnabled", focusModeEnabled)
        root.put("focusStartHour", focusStartHour)
        root.put("focusEndHour", focusEndHour)
        root.put("priorityContacts", priorityContacts)
        root.put("smsRemoteEnabled", smsRemoteEnabled)
        root.put("trustedRemotePhone", trustedRemotePhone)
        root.put("smsKeywordBattery", smsKeywordBattery)
        root.put("smsKeywordSummary", smsKeywordSummary)
        root.put("englishReminderEnabled", englishReminderEnabled)
        root.put("englishReminderHour", englishReminderHour)
        root.put("englishReminderMinute", englishReminderMinute)
        root.put("englishAccent", englishAccent)
        root.put("englishSpeechRate", englishSpeechRate.toDouble())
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

                val tileMode = runCatching {
                    QuickTileActionMode.valueOf(obj.optString("quickTileMode", QuickTileActionMode.TOGGLE_AUTO_REPLY.name))
                }.getOrDefault(QuickTileActionMode.TOGGLE_AUTO_REPLY)

                AgentSettings(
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
                    watchSmartRelayEnabled = obj.optBoolean("watchSmartRelayEnabled", true),
                    offlineParserEnabled = obj.optBoolean("offlineParserEnabled", true),
                    quickTileMode = tileMode,
                    bluetoothTtsEnabled = obj.optBoolean("bluetoothTtsEnabled", true),
                    homeWifiAutoOffEnabled = obj.optBoolean("homeWifiAutoOffEnabled", true),
                    homeWifiSsid = obj.optString("homeWifiSsid", ""),
                    focusModeEnabled = obj.optBoolean("focusModeEnabled", true),
                    focusStartHour = obj.optInt("focusStartHour", 20).coerceIn(0, 23),
                    focusEndHour = obj.optInt("focusEndHour", 22).coerceIn(0, 23),
                    priorityContacts = obj.optString("priorityContacts", "Bố, Mẹ, Gia đình"),
                    smsRemoteEnabled = obj.optBoolean("smsRemoteEnabled", false),
                    trustedRemotePhone = obj.optString("trustedRemotePhone", ""),
                    smsKeywordBattery = obj.optString("smsKeywordBattery", "#PIN").ifBlank { "#PIN" },
                    smsKeywordSummary = obj.optString("smsKeywordSummary", "#TOMTAT").ifBlank { "#TOMTAT" },
                    englishReminderEnabled = obj.optBoolean("englishReminderEnabled", true),
                    englishReminderHour = obj.optInt("englishReminderHour", 20).coerceIn(0, 23),
                    englishReminderMinute = obj.optInt("englishReminderMinute", 0).coerceIn(0, 59),
                    englishAccent = obj.optString("englishAccent", "en-US"),
                    englishSpeechRate = obj.optDouble("englishSpeechRate", 1.0).toFloat().coerceIn(0.7f, 1.2f),
                    selectedModelPath = obj.optString("selectedModelPath", currentModelPath),
                    enabledMessagingApps = enabledApps.filterNot { it in customBlocked }.toSet(),
                    customBlockedPackages = customBlocked
                )
            }
    }
}

/**
 * Lưu trữ và đồng bộ cấu hình toàn cục của Local AI Agent v2.0.
 */
class AgentConfigRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadFromPrefs())
    val settings: StateFlow<AgentSettings> = _settings.asStateFlow()

    private fun loadFromPrefs(): AgentSettings {
        val tileModeName = prefs.getString(KEY_QUICK_TILE_MODE, QuickTileActionMode.TOGGLE_AUTO_REPLY.name)
            ?: QuickTileActionMode.TOGGLE_AUTO_REPLY.name
        val tileMode = runCatching { QuickTileActionMode.valueOf(tileModeName) }
            .getOrDefault(QuickTileActionMode.TOGGLE_AUTO_REPLY)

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
            watchSmartRelayEnabled = prefs.getBoolean(KEY_WATCH_RELAY, true),
            offlineParserEnabled = prefs.getBoolean(KEY_OFFLINE_PARSER, true),
            quickTileMode = tileMode,
            floatingBubbleEnabled = prefs.getBoolean(KEY_FLOATING_BUBBLE, false),
            bluetoothTtsEnabled = prefs.getBoolean(KEY_BT_TTS, true),
            homeWifiAutoOffEnabled = prefs.getBoolean(KEY_HOME_WIFI_AUTO_OFF, true),
            homeWifiSsid = prefs.getString(KEY_HOME_WIFI_SSID, "") ?: "",
            focusModeEnabled = prefs.getBoolean(KEY_FOCUS_ENABLED, true),
            focusModeManualActive = prefs.getBoolean(KEY_FOCUS_MANUAL, false),
            focusStartHour = prefs.getInt(KEY_FOCUS_START_HOUR, 20),
            focusEndHour = prefs.getInt(KEY_FOCUS_END_HOUR, 22),
            priorityContacts = prefs.getString(KEY_PRIORITY_CONTACTS, "Bố, Mẹ, Gia đình") ?: "Bố, Mẹ, Gia đình",
            smsRemoteEnabled = prefs.getBoolean(KEY_SMS_REMOTE_ENABLED, false),
            trustedRemotePhone = prefs.getString(KEY_TRUSTED_PHONE, "") ?: "",
            smsKeywordBattery = prefs.getString(KEY_SMS_KW_PIN, "#PIN") ?: "#PIN",
            smsKeywordSummary = prefs.getString(KEY_SMS_KW_SUMMARY, "#TOMTAT") ?: "#TOMTAT",
            englishReminderEnabled = prefs.getBoolean(KEY_EN_REMINDER_ENABLED, true),
            englishReminderHour = prefs.getInt(KEY_EN_REMINDER_HOUR, 20),
            englishReminderMinute = prefs.getInt(KEY_EN_REMINDER_MINUTE, 0),
            englishAccent = prefs.getString(KEY_EN_ACCENT, "en-US") ?: "en-US",
            englishSpeechRate = prefs.getFloat(KEY_EN_SPEECH_RATE, 1.0f).coerceIn(0.7f, 1.2f),
            selectedModelPath = prefs.getString(KEY_MODEL_PATH, "") ?: "",
            enabledMessagingApps = prefs.getStringSet(KEY_ENABLED_APPS, null)?.toSet()
                ?: AgentSettings.DEFAULT_ENABLED_APPS,
            customBlockedPackages = prefs.getStringSet(KEY_CUSTOM_BLOCKLIST, null)?.toSet()
                ?: emptySet()
        )
    }

    private fun persistAll(s: AgentSettings) {
        prefs.edit()
            .putBoolean(KEY_DRY_RUN, s.dryRun)
            .putBoolean(KEY_AUTO_REPLY, s.autoReplyEnabled)
            .putBoolean(KEY_KILL_SWITCH, s.killSwitchActive)
            .putBoolean(KEY_PERSISTENT_NOTIF, s.persistentNotificationEnabled)
            .putString(KEY_SYSTEM_PROMPT, s.systemPrompt)
            .putInt(KEY_COOLDOWN_SECONDS, s.cooldownSeconds)
            .putBoolean(KEY_RULE_FIRST, s.ruleFirstEnabled)
            .putBoolean(KEY_GROUP_SUMMARY, s.groupSummaryEnabled)
            .putBoolean(KEY_HUMAN_APPROVAL, s.humanApprovalRequired)
            .putBoolean(KEY_BATTERY_THERMAL_GUARD, s.batteryThermalGuardEnabled)
            .putBoolean(KEY_AUTO_CLEAN_LOGS, s.autoCleanLogs7Days)
            .putBoolean(KEY_WATCH_RELAY, s.watchSmartRelayEnabled)
            .putBoolean(KEY_OFFLINE_PARSER, s.offlineParserEnabled)
            .putString(KEY_QUICK_TILE_MODE, s.quickTileMode.name)
            .putBoolean(KEY_FLOATING_BUBBLE, s.floatingBubbleEnabled)
            .putBoolean(KEY_BT_TTS, s.bluetoothTtsEnabled)
            .putBoolean(KEY_HOME_WIFI_AUTO_OFF, s.homeWifiAutoOffEnabled)
            .putString(KEY_HOME_WIFI_SSID, s.homeWifiSsid)
            .putBoolean(KEY_FOCUS_ENABLED, s.focusModeEnabled)
            .putBoolean(KEY_FOCUS_MANUAL, s.focusModeManualActive)
            .putInt(KEY_FOCUS_START_HOUR, s.focusStartHour)
            .putInt(KEY_FOCUS_END_HOUR, s.focusEndHour)
            .putString(KEY_PRIORITY_CONTACTS, s.priorityContacts)
            .putBoolean(KEY_SMS_REMOTE_ENABLED, s.smsRemoteEnabled)
            .putString(KEY_TRUSTED_PHONE, s.trustedRemotePhone)
            .putString(KEY_SMS_KW_PIN, s.smsKeywordBattery)
            .putString(KEY_SMS_KW_SUMMARY, s.smsKeywordSummary)
            .putBoolean(KEY_EN_REMINDER_ENABLED, s.englishReminderEnabled)
            .putInt(KEY_EN_REMINDER_HOUR, s.englishReminderHour)
            .putInt(KEY_EN_REMINDER_MINUTE, s.englishReminderMinute)
            .putString(KEY_EN_ACCENT, s.englishAccent)
            .putFloat(KEY_EN_SPEECH_RATE, s.englishSpeechRate)
            .putString(KEY_MODEL_PATH, s.selectedModelPath)
            .putStringSet(KEY_ENABLED_APPS, s.enabledMessagingApps)
            .putStringSet(KEY_CUSTOM_BLOCKLIST, s.customBlockedPackages)
            .apply()
        _settings.value = s
    }

    fun setDryRun(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DRY_RUN, enabled).apply()
        _settings.value = _settings.value.copy(dryRun = enabled)
        AgentLogBus.security(
            "Config",
            if (enabled) "Đã BẬT chế độ DRY_RUN (Chỉ ghi log, KHÔNG gửi/bấm/gọi thật)."
            else "Đã TẮT DRY_RUN -> Agent sẽ mở ứng dụng, gửi tin và thao tác THẬT!"
        )
    }

    fun setAutoReplyEnabled(enabled: Boolean) {
        if (enabled && _settings.value.killSwitchActive) {
            AgentLogBus.security("Config", "Không thể bật Auto-Reply khi Kill Switch đang kích hoạt!")
            return
        }
        prefs.edit().putBoolean(KEY_AUTO_REPLY, enabled).apply()
        _settings.value = _settings.value.copy(autoReplyEnabled = enabled)
        AgentLogBus.info("Config", if (enabled) "Đã BẬT Auto-Reply." else "Đã TẮT Auto-Reply.")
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
        AgentLogBus.info("Config", "Đã cập nhật Cooldown: ${valid}s.")
    }

    fun setRuleFirstEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RULE_FIRST, enabled).apply()
        _settings.value = _settings.value.copy(ruleFirstEnabled = enabled)
    }

    fun setGroupSummaryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_SUMMARY, enabled).apply()
        _settings.value = _settings.value.copy(groupSummaryEnabled = enabled)
    }

    fun setHumanApprovalRequired(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HUMAN_APPROVAL, enabled).apply()
        _settings.value = _settings.value.copy(humanApprovalRequired = enabled)
    }

    fun setBatteryThermalGuardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BATTERY_THERMAL_GUARD, enabled).apply()
        _settings.value = _settings.value.copy(batteryThermalGuardEnabled = enabled)
    }

    fun setAutoCleanLogs7Days(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CLEAN_LOGS, enabled).apply()
        _settings.value = _settings.value.copy(autoCleanLogs7Days = enabled)
    }

    fun setWatchSmartRelayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WATCH_RELAY, enabled).apply()
        _settings.value = _settings.value.copy(watchSmartRelayEnabled = enabled)
        AgentLogBus.info("Config", "Smart Relay (Huawei Watch Fit SE <60 ký tự): ${if (enabled) "BẬT" else "TẮT"}")
    }

    fun setOfflineParserEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OFFLINE_PARSER, enabled).apply()
        _settings.value = _settings.value.copy(offlineParserEnabled = enabled)
        AgentLogBus.info("Config", "Offline Parser (Mã vận đơn / OTP giao hàng / Lịch hẹn): ${if (enabled) "BẬT" else "TẮT"}")
    }

    fun setQuickTileMode(mode: QuickTileActionMode) {
        prefs.edit().putString(KEY_QUICK_TILE_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(quickTileMode = mode)
    }

    fun setFloatingBubbleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLOATING_BUBBLE, enabled).apply()
        _settings.value = _settings.value.copy(floatingBubbleEnabled = enabled)
    }

    fun setBluetoothTtsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BT_TTS, enabled).apply()
        _settings.value = _settings.value.copy(bluetoothTtsEnabled = enabled)
    }

    fun setBluetoothHeadsetConnected(connected: Boolean) {
        _settings.value = _settings.value.copy(bluetoothHeadsetConnected = connected)
    }

    fun setHomeWifiConfig(autoOffEnabled: Boolean, ssid: String) {
        val cleanSsid = ssid.trim().removeSurrounding("\"")
        prefs.edit()
            .putBoolean(KEY_HOME_WIFI_AUTO_OFF, autoOffEnabled)
            .putString(KEY_HOME_WIFI_SSID, cleanSsid)
            .apply()
        _settings.value = _settings.value.copy(
            homeWifiAutoOffEnabled = autoOffEnabled,
            homeWifiSsid = cleanSsid
        )
    }

    fun setFocusModeConfig(
        enabled: Boolean,
        manualActive: Boolean,
        startHour: Int,
        endHour: Int,
        priorityContacts: String
    ) {
        prefs.edit()
            .putBoolean(KEY_FOCUS_ENABLED, enabled)
            .putBoolean(KEY_FOCUS_MANUAL, manualActive)
            .putInt(KEY_FOCUS_START_HOUR, startHour.coerceIn(0, 23))
            .putInt(KEY_FOCUS_END_HOUR, endHour.coerceIn(0, 23))
            .putString(KEY_PRIORITY_CONTACTS, priorityContacts.trim())
            .apply()
        _settings.value = _settings.value.copy(
            focusModeEnabled = enabled,
            focusModeManualActive = manualActive,
            focusStartHour = startHour.coerceIn(0, 23),
            focusEndHour = endHour.coerceIn(0, 23),
            priorityContacts = priorityContacts.trim()
        )
    }

    fun setSmsRemoteConfig(
        enabled: Boolean,
        trustedPhone: String,
        keywordBattery: String,
        keywordSummary: String
    ) {
        val cleanPhone = trustedPhone.trim()
        val kwPin = keywordBattery.trim().ifBlank { "#PIN" }
        val kwSum = keywordSummary.trim().ifBlank { "#TOMTAT" }
        prefs.edit()
            .putBoolean(KEY_SMS_REMOTE_ENABLED, enabled)
            .putString(KEY_TRUSTED_PHONE, cleanPhone)
            .putString(KEY_SMS_KW_PIN, kwPin)
            .putString(KEY_SMS_KW_SUMMARY, kwSum)
            .apply()
        _settings.value = _settings.value.copy(
            smsRemoteEnabled = enabled,
            trustedRemotePhone = cleanPhone,
            smsKeywordBattery = kwPin,
            smsKeywordSummary = kwSum
        )
        AgentLogBus.security("Config", "Đã cập nhật cấu hình SMS điều khiển từ xa (${if (enabled) "BẬT" else "TẮT"}).")
    }

    fun setEnglishStudyConfig(
        reminderEnabled: Boolean,
        hour: Int,
        minute: Int,
        accent: String,
        speechRate: Float
    ) {
        val validRate = speechRate.coerceIn(0.7f, 1.2f)
        prefs.edit()
            .putBoolean(KEY_EN_REMINDER_ENABLED, reminderEnabled)
            .putInt(KEY_EN_REMINDER_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_EN_REMINDER_MINUTE, minute.coerceIn(0, 59))
            .putString(KEY_EN_ACCENT, accent)
            .putFloat(KEY_EN_SPEECH_RATE, validRate)
            .apply()
        _settings.value = _settings.value.copy(
            englishReminderEnabled = reminderEnabled,
            englishReminderHour = hour.coerceIn(0, 23),
            englishReminderMinute = minute.coerceIn(0, 59),
            englishAccent = accent,
            englishSpeechRate = validRate
        )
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

    fun activateKillSwitch(source: String) {
        prefs.edit()
            .putBoolean(KEY_KILL_SWITCH, true)
            .putBoolean(KEY_AUTO_REPLY, false)
            .putBoolean(KEY_FLOATING_BUBBLE, false)
            .putBoolean(KEY_DRY_RUN, true)
            .apply()
        _settings.value = _settings.value.copy(
            killSwitchActive = true,
            autoReplyEnabled = false,
            floatingBubbleEnabled = false,
            dryRun = true
        )
        AgentLogBus.security(
            "KILL-SWITCH",
            "ĐÃ KÍCH HOẠT KILL SWITCH từ [$source]! Đã ngắt toàn bộ AI, Bong bóng nổi, Lịch hẹn, Auto-Reply và đưa về DRY_RUN = true."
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
            "Đã mở khóa Kill Switch. Chế độ DRY_RUN vẫn giữ BẬT để bảo vệ an toàn."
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
        private const val KEY_WATCH_RELAY = "watch_smart_relay"
        private const val KEY_OFFLINE_PARSER = "offline_parser_enabled"
        private const val KEY_QUICK_TILE_MODE = "quick_tile_mode"
        private const val KEY_FLOATING_BUBBLE = "floating_bubble_enabled"
        private const val KEY_BT_TTS = "bluetooth_tts_enabled"
        private const val KEY_HOME_WIFI_AUTO_OFF = "home_wifi_auto_off"
        private const val KEY_HOME_WIFI_SSID = "home_wifi_ssid"
        private const val KEY_FOCUS_ENABLED = "focus_mode_enabled"
        private const val KEY_FOCUS_MANUAL = "focus_mode_manual"
        private const val KEY_FOCUS_START_HOUR = "focus_start_hour"
        private const val KEY_FOCUS_END_HOUR = "focus_end_hour"
        private const val KEY_PRIORITY_CONTACTS = "priority_contacts"
        private const val KEY_SMS_REMOTE_ENABLED = "sms_remote_enabled"
        private const val KEY_TRUSTED_PHONE = "trusted_remote_phone"
        private const val KEY_SMS_KW_PIN = "sms_kw_pin"
        private const val KEY_SMS_KW_SUMMARY = "sms_kw_summary"
        private const val KEY_EN_REMINDER_ENABLED = "en_reminder_enabled"
        private const val KEY_EN_REMINDER_HOUR = "en_reminder_hour"
        private const val KEY_EN_REMINDER_MINUTE = "en_reminder_minute"
        private const val KEY_EN_ACCENT = "en_accent"
        private const val KEY_EN_SPEECH_RATE = "en_speech_rate"
        private const val KEY_MODEL_PATH = "selected_model_path"
        private const val KEY_ENABLED_APPS = "enabled_messaging_apps"
        private const val KEY_CUSTOM_BLOCKLIST = "custom_blocklist"

        fun defaultModelsDirectory(): File {
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            return File(docsDir, "Models")
        }
    }
}
