package vn.offlineai.agent.ui

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.ai.AiEngineState
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.core.AgentSettings
import vn.offlineai.agent.core.DeviceHealthMonitor
import vn.offlineai.agent.core.DeviceHealthSnapshot
import vn.offlineai.agent.core.LogEntry
import vn.offlineai.agent.core.QuickTileActionMode
import vn.offlineai.agent.data.MissedNotificationEntity
import vn.offlineai.agent.data.QuickNoteEntity
import vn.offlineai.agent.data.ScheduledTask
import vn.offlineai.agent.data.TaskExecutionHistory
import vn.offlineai.agent.data.VocabCardEntity
import vn.offlineai.agent.english.ChatTurn
import vn.offlineai.agent.english.EnglishCoachModule
import vn.offlineai.agent.english.PronunciationScore
import vn.offlineai.agent.english.RoleplayTopic
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.service.AgentMonitorService
import vn.offlineai.agent.service.FloatingBubbleService
import vn.offlineai.agent.service.NotificationReplyService
import java.io.File

data class PermissionStatus(
    val notificationAccessGranted: Boolean = false,
    val accessibilityAccessGranted: Boolean = false,
    val exactAlarmGranted: Boolean = true,
    val callPhoneGranted: Boolean = false,
    val sendSmsGranted: Boolean = false,
    val receiveSmsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val recordAudioGranted: Boolean = false
)

enum class ScheduleFilter(val labelVi: String) {
    ALL("Tất cả"),
    CALLS("Gọi điện"),
    MESSAGES("Tin nhắn")
}

/**
 * ViewModel trung tâm kết nối 5 Tab chuyên nghiệp với toàn bộ mô-đun Offline AI Agent v2.0.
 */
class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val agentApp = application as AgentApp
    private val configRepo = agentApp.configRepository
    private val aiEngine = agentApp.aiEngine
    private val taskManager = agentApp.scheduledTaskManager
    private val englishCoach = agentApp.englishCoachModule

    val settings: StateFlow<AgentSettings> = configRepo.settings
    val aiState: StateFlow<AiEngineState> = aiEngine.state
    val logs: StateFlow<List<LogEntry>> = AgentLogBus.logs
    val englishChatHistory: StateFlow<List<ChatTurn>> = englishCoach.chatHistory

    val scheduledTasks: StateFlow<List<ScheduledTask>> = taskManager.allTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val taskHistory: StateFlow<List<TaskExecutionHistory>> = taskManager.recentHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val quickNotes: StateFlow<List<QuickNoteEntity>> = agentApp.database.quickNoteDao().observeAllNotes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val missedNotifications: StateFlow<List<MissedNotificationEntity>> =
        agentApp.database.missedNotificationDao().observeUnreviewed()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val vocabCards: StateFlow<List<VocabCardEntity>> = englishCoach.allVocabCards
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _deviceHealth = MutableStateFlow(DeviceHealthSnapshot())
    val deviceHealth: StateFlow<DeviceHealthSnapshot> = _deviceHealth.asStateFlow()

    private val _discoveredModels = MutableStateFlow<List<File>>(emptyList())
    val discoveredModels: StateFlow<List<File>> = _discoveredModels.asStateFlow()

    private val _pronunciationScore = MutableStateFlow<PronunciationScore?>(null)
    val pronunciationScore: StateFlow<PronunciationScore?> = _pronunciationScore.asStateFlow()

    init {
        refreshSystemStatus(application)
        scanModelsDirectory()
    }

    fun refreshSystemStatus(context: Context) {
        val notifGranted = NotificationManagerCompat
            .getEnabledListenerPackages(context)
            .contains(context.packageName)

        val expectedComponent = ComponentName(context, AgentAccessibilityService::class.java)
            .flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val accessibilityGranted = enabledServices
            .split(':')
            .any { it.equals(expectedComponent, ignoreCase = true) } ||
            AgentAccessibilityService.isConnected

        val exactAlarmOk = taskManager.canScheduleExactAlarms()
        val callPhoneOk = hasPerm(context, Manifest.permission.CALL_PHONE)
        val sendSmsOk = hasPerm(context, Manifest.permission.SEND_SMS)
        val receiveSmsOk = hasPerm(context, Manifest.permission.RECEIVE_SMS)
        val overlayOk = Settings.canDrawOverlays(context)
        val micOk = hasPerm(context, Manifest.permission.RECORD_AUDIO)

        _permissions.value = PermissionStatus(
            notificationAccessGranted = notifGranted,
            accessibilityAccessGranted = accessibilityGranted,
            exactAlarmGranted = exactAlarmOk,
            callPhoneGranted = callPhoneOk,
            sendSmsGranted = sendSmsOk,
            receiveSmsGranted = receiveSmsOk,
            overlayGranted = overlayOk,
            recordAudioGranted = micOk
        )

        _deviceHealth.value = DeviceHealthMonitor.readSnapshot(context)
    }

    private fun hasPerm(context: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

    // --- Model AI Offline ---
    fun scanModelsDirectory() {
        _discoveredModels.value = aiEngine.scanAvailableModelFiles()
    }

    fun onModelUriPicked(uri: Uri) {
        viewModelScope.launch {
            aiEngine.importModelFromUri(uri).onSuccess { importedFile ->
                scanModelsDirectory()
                selectAndLoadModel(importedFile.absolutePath)
            }
        }
    }

    fun selectAndLoadModel(path: String) {
        if (path.isBlank()) return
        configRepo.setSelectedModelPath(path)
        viewModelScope.launch { aiEngine.loadModel(path) }
    }

    fun unloadModel() {
        viewModelScope.launch { aiEngine.unloadModel() }
    }

    // --- Tùy chọn hệ thống, Thông báo & Triggers ---
    fun setDryRun(enabled: Boolean) = configRepo.setDryRun(enabled)
    fun setAutoReply(enabled: Boolean) = configRepo.setAutoReplyEnabled(enabled)
    fun setRuleFirst(enabled: Boolean) = configRepo.setRuleFirstEnabled(enabled)
    fun setGroupSummary(enabled: Boolean) = configRepo.setGroupSummaryEnabled(enabled)
    fun setHumanApproval(enabled: Boolean) = configRepo.setHumanApprovalRequired(enabled)
    fun setBatteryThermalGuard(enabled: Boolean) = configRepo.setBatteryThermalGuardEnabled(enabled)
    fun setAutoCleanLogs7Days(enabled: Boolean) = configRepo.setAutoCleanLogs7Days(enabled)
    fun setWatchSmartRelay(enabled: Boolean) = configRepo.setWatchSmartRelayEnabled(enabled)
    fun setOfflineParser(enabled: Boolean) = configRepo.setOfflineParserEnabled(enabled)
    fun setQuickTileMode(mode: QuickTileActionMode) = configRepo.setQuickTileMode(mode)
    fun setBluetoothTts(enabled: Boolean) = configRepo.setBluetoothTtsEnabled(enabled)

    fun toggleFloatingBubble(context: Context, enabled: Boolean, onNeedOverlayPerm: () -> Unit) {
        if (enabled && !Settings.canDrawOverlays(context)) {
            onNeedOverlayPerm()
            return
        }
        configRepo.setFloatingBubbleEnabled(enabled)
        if (enabled) FloatingBubbleService.start(context) else FloatingBubbleService.stop(context)
    }

    fun saveHomeWifiConfig(autoOff: Boolean, ssid: String) {
        configRepo.setHomeWifiConfig(autoOff, ssid)
    }

    fun simulateArrivedHomeWifi() {
        agentApp.wifiHomeMonitor.triggerArrivedHomeRoutine("Wi-Fi Nhà (Mô phỏng)")
    }

    fun saveFocusModeConfig(
        enabled: Boolean,
        manualActive: Boolean,
        startHour: Int,
        endHour: Int,
        priorityContacts: String
    ) {
        configRepo.setFocusModeConfig(enabled, manualActive, startHour, endHour, priorityContacts)
    }

    fun saveSmsRemoteConfig(
        enabled: Boolean,
        trustedPhone: String,
        kwPin: String,
        kwSummary: String
    ) {
        configRepo.setSmsRemoteConfig(enabled, trustedPhone, kwPin, kwSummary)
    }

    fun setAppAutoReply(packageName: String, enabled: Boolean) {
        if (enabled && SafetyGuard.isBlocked(packageName)) {
            AgentLogBus.security("Config", "SafetyGuard chặn bật Auto-Reply cho '$packageName'!")
            return
        }
        configRepo.setAppAutoReply(packageName, enabled)
    }

    fun saveSystemPrompt(prompt: String) {
        configRepo.setSystemPrompt(prompt.trim())
        AgentLogBus.info("Config", "Đã lưu System Prompt mới.")
    }

    fun setCooldownSeconds(seconds: Int) = configRepo.setCooldownSeconds(seconds)

    fun setPersistentNotification(context: Context, enabled: Boolean) {
        configRepo.setPersistentNotificationEnabled(enabled)
        if (enabled) AgentMonitorService.start(context) else AgentMonitorService.stop(context)
    }

    fun triggerKillSwitch() = agentApp.triggerEmergencyKillSwitch("Giao diện chính (UI)")
    fun resetKillSwitch() = agentApp.resetEmergencyKillSwitch()

    // --- SafetyGuard Blocklist ---
    fun addBlockedPackage(packageName: String) {
        if (!configRepo.addCustomBlockedPackage(packageName)) {
            AgentLogBus.error("SafetyGuard", "Tên package không hợp lệ (ví dụ: com.example.app).")
        }
    }

    fun removeBlockedPackage(packageName: String) = configRepo.removeCustomBlockedPackage(packageName)

    // --- Lịch hẹn Gọi điện & Tin nhắn ---
    fun saveScheduledTask(task: ScheduledTask) {
        viewModelScope.launch {
            taskManager.saveTask(task).onFailure { err ->
                AgentLogBus.error("Scheduler", err.message ?: "Lỗi lưu lịch hẹn")
            }
        }
    }

    fun toggleScheduledTask(task: ScheduledTask, enabled: Boolean) {
        viewModelScope.launch { taskManager.setTaskEnabled(task, enabled) }
    }

    fun deleteScheduledTask(task: ScheduledTask) {
        viewModelScope.launch { taskManager.deleteTask(task) }
    }

    fun runScheduledTaskNow(task: ScheduledTask) {
        viewModelScope.launch { taskManager.executeTask(task.id, triggeredManually = true) }
    }

    fun clearTaskHistory() {
        viewModelScope.launch { taskManager.clearHistory() }
    }

    // --- Ghi chú nhanh & Tin nhắn bỏ lỡ ---
    fun deleteQuickNote(note: QuickNoteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            agentApp.database.quickNoteDao().deleteNote(note)
        }
    }

    fun clearAllQuickNotes() {
        viewModelScope.launch(Dispatchers.IO) {
            agentApp.database.quickNoteDao().clearAllNotes()
        }
    }

    fun markAllMissedReviewed() {
        viewModelScope.launch(Dispatchers.IO) {
            agentApp.database.missedNotificationDao().markAllReviewed()
        }
    }

    // --- English Coach Module ---
    fun selectEnglishTopic(topic: RoleplayTopic) = englishCoach.selectRoleplayTopic(topic)

    fun sendEnglishRoleplayChat(topic: RoleplayTopic, messageEn: String) {
        viewModelScope.launch {
            englishCoach.sendUserRoleplayMessage(topic, messageEn)
        }
    }

    fun speakEnglishSample(text: String) = englishCoach.speakEnglish(text)

    fun onSpeechRecognizedForPronunciation(targetSentence: String, spokenText: String) {
        _pronunciationScore.value = EnglishCoachModule.evaluatePronunciation(targetSentence, spokenText)
    }

    fun addEnglishVocab(word: String, ipa: String, meaningVi: String, exampleEn: String) {
        viewModelScope.launch {
            englishCoach.saveVocabularyCard(
                wordOrPhrase = word,
                customIpa = ipa,
                customMeaningVi = meaningVi,
                customExampleEn = exampleEn
            )
        }
    }

    fun reviewEnglishFlashcard(card: VocabCardEntity, remembered: Boolean) {
        viewModelScope.launch {
            englishCoach.recordFlashcardReview(card, remembered)
        }
    }

    fun deleteEnglishVocab(card: VocabCardEntity) {
        viewModelScope.launch {
            englishCoach.deleteVocabularyCard(card)
        }
    }

    fun updateEnglishStudyConfig(reminderEnabled: Boolean, hour: Int, accent: String, rate: Float) {
        configRepo.setEnglishStudyConfig(reminderEnabled, hour, 0, accent, rate)
        englishCoach.scheduleDailyStudyReminder()
    }

    fun trigger5WordsStudyNotificationNow() {
        viewModelScope.launch {
            englishCoach.triggerEveningStudySessionAndSend5Words()
        }
    }

    // --- Export / Import JSON & Dọn Log 7 ngày ---
    fun exportConfigToUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val jsonBytes = configRepo.exportJsonConfig().toByteArray(Charsets.UTF_8)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonBytes)
                    out.flush()
                } ?: error("Không thể mở file đích để ghi cấu hình JSON.")
                AgentLogBus.action("ExportConfig", "Đã xuất cấu hình ra file .json thành công.")
            }.onFailure { err ->
                AgentLogBus.error("ExportConfig", "Lỗi xuất file .json: ${err.message}")
            }
        }
    }

    fun importConfigFromUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val jsonText = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Không thể đọc nội dung file .json đã chọn.")
                configRepo.importJsonConfig(jsonText).getOrThrow()
                englishCoach.scheduleDailyStudyReminder()
            }.onFailure { err ->
                AgentLogBus.error("ImportConfig", "Lỗi nhập cấu hình .json: ${err.message}")
            }
        }
    }

    fun cleanOldLogs7DaysNow() {
        viewModelScope.launch(Dispatchers.IO) {
            AgentLogBus.cleanupLogsOlderThan7Days()
            val cutoff = System.currentTimeMillis() - AgentLogBus.SEVEN_DAYS_MS
            runCatching {
                agentApp.database.scheduledTaskDao().deleteHistoryOlderThan(cutoff)
                agentApp.database.missedNotificationDao().deleteOlderThan(cutoff)
            }
        }
    }

    // --- Kiểm thử nhanh ---
    fun executeTestJsonCommand(jsonCommand: String) {
        viewModelScope.launch {
            AgentAccessibilityService.executeCommandJson(jsonCommand)
        }
    }

    fun simulateNotification(context: Context, packageName: String, sender: String, text: String) {
        viewModelScope.launch {
            NotificationReplyService.simulateIncomingMessage(context, packageName, sender, text)
        }
    }

    fun clearLogs() = AgentLogBus.clear()
}
