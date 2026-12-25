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
import vn.offlineai.agent.data.ScheduledTask
import vn.offlineai.agent.data.TaskExecutionHistory
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.service.AgentMonitorService
import vn.offlineai.agent.service.NotificationReplyService
import java.io.File

data class PermissionStatus(
    val notificationAccessGranted: Boolean = false,
    val accessibilityAccessGranted: Boolean = false,
    val exactAlarmGranted: Boolean = true,
    val callPhoneGranted: Boolean = false,
    val sendSmsGranted: Boolean = false
)

enum class ScheduleFilter(val labelVi: String) {
    ALL("Tất cả"),
    CALLS("Gọi điện"),
    MESSAGES("Tin nhắn")
}

/**
 * ViewModel trung tâm kết nối 4 Tab giao diện với [SafetyGuard], [OfflineAiEngine],
 * [vn.offlineai.agent.scheduler.ScheduledTaskManager] và các dịch vụ nền.
 */
class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val agentApp = application as AgentApp
    private val configRepo = agentApp.configRepository
    private val aiEngine = agentApp.aiEngine
    private val taskManager = agentApp.scheduledTaskManager

    val settings: StateFlow<AgentSettings> = configRepo.settings
    val aiState: StateFlow<AiEngineState> = aiEngine.state
    val logs: StateFlow<List<LogEntry>> = AgentLogBus.logs

    val scheduledTasks: StateFlow<List<ScheduledTask>> = taskManager.allTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val taskHistory: StateFlow<List<TaskExecutionHistory>> = taskManager.recentHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _deviceHealth = MutableStateFlow(DeviceHealthSnapshot())
    val deviceHealth: StateFlow<DeviceHealthSnapshot> = _deviceHealth.asStateFlow()

    private val _discoveredModels = MutableStateFlow<List<File>>(emptyList())
    val discoveredModels: StateFlow<List<File>> = _discoveredModels.asStateFlow()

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
        val callPhoneOk = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val sendSmsOk = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        _permissions.value = PermissionStatus(
            notificationAccessGranted = notifGranted,
            accessibilityAccessGranted = accessibilityGranted,
            exactAlarmGranted = exactAlarmOk,
            callPhoneGranted = callPhoneOk,
            sendSmsGranted = sendSmsOk
        )

        _deviceHealth.value = DeviceHealthMonitor.readSnapshot(context)
    }

    // --- Quản lý Model AI Offline ---
    fun scanModelsDirectory() {
        val files = aiEngine.scanAvailableModelFiles()
        _discoveredModels.value = files
        AgentLogBus.info(
            "ModelScanner",
            "Đã quét Documents/Models/ & bộ nhớ app: tìm thấy ${files.size} file model."
        )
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
        viewModelScope.launch {
            aiEngine.loadModel(path)
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            aiEngine.unloadModel()
        }
    }

    // --- Cấu hình Auto-Reply, Pin/Nhiệt & Bảo mật ---
    fun setDryRun(enabled: Boolean) = configRepo.setDryRun(enabled)
    fun setAutoReply(enabled: Boolean) = configRepo.setAutoReplyEnabled(enabled)
    fun setRuleFirst(enabled: Boolean) = configRepo.setRuleFirstEnabled(enabled)
    fun setGroupSummary(enabled: Boolean) = configRepo.setGroupSummaryEnabled(enabled)
    fun setHumanApproval(enabled: Boolean) = configRepo.setHumanApprovalRequired(enabled)
    fun setBatteryThermalGuard(enabled: Boolean) = configRepo.setBatteryThermalGuardEnabled(enabled)
    fun setAutoCleanLogs7Days(enabled: Boolean) = configRepo.setAutoCleanLogs7Days(enabled)

    fun setAppAutoReply(packageName: String, enabled: Boolean) {
        if (enabled && SafetyGuard.isBlocked(packageName)) {
            AgentLogBus.security(
                "Config",
                "Không thể bật Auto-Reply cho '$packageName' vì nằm trong SafetyGuard!"
            )
            return
        }
        configRepo.setAppAutoReply(packageName, enabled)
    }

    fun saveSystemPrompt(prompt: String) {
        configRepo.setSystemPrompt(prompt.trim())
        AgentLogBus.info("Config", "Đã lưu System Prompt mới (${prompt.trim().length} ký tự).")
    }

    fun setCooldownSeconds(seconds: Int) = configRepo.setCooldownSeconds(seconds)

    fun setPersistentNotification(context: Context, enabled: Boolean) {
        configRepo.setPersistentNotificationEnabled(enabled)
        if (enabled) AgentMonitorService.start(context) else AgentMonitorService.stop(context)
    }

    fun triggerKillSwitch() = agentApp.triggerEmergencyKillSwitch("Giao diện chính (UI)")
    fun resetKillSwitch() = agentApp.resetEmergencyKillSwitch()

    // --- Blocklist SafetyGuard ---
    fun addBlockedPackage(packageName: String) {
        if (!configRepo.addCustomBlockedPackage(packageName)) {
            AgentLogBus.error("SafetyGuard", "Tên package không hợp lệ (ví dụ: com.example.app).")
        }
    }

    fun removeBlockedPackage(packageName: String) = configRepo.removeCustomBlockedPackage(packageName)

    // --- Quản lý Lịch hẹn Gọi điện & Tin nhắn ---
    fun saveScheduledTask(task: ScheduledTask, onResult: (Result<Long>) -> Unit = {}) {
        viewModelScope.launch {
            val res = taskManager.saveTask(task)
            if (res.isFailure) {
                AgentLogBus.error("Scheduler", res.exceptionOrNull()?.message ?: "Lỗi lưu lịch hẹn")
            }
            onResult(res)
        }
    }

    fun toggleScheduledTask(task: ScheduledTask, enabled: Boolean) {
        viewModelScope.launch {
            taskManager.setTaskEnabled(task, enabled)
        }
    }

    fun deleteScheduledTask(task: ScheduledTask) {
        viewModelScope.launch {
            taskManager.deleteTask(task)
        }
    }

    fun runScheduledTaskNow(task: ScheduledTask) {
        viewModelScope.launch {
            taskManager.executeTask(task.id, triggeredManually = true)
        }
    }

    fun clearTaskHistory() {
        viewModelScope.launch {
            taskManager.clearHistory()
        }
    }

    // --- Export / Import cấu hình JSON & Dọn log 7 ngày ---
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
            }.onFailure { err ->
                AgentLogBus.error("ImportConfig", "Lỗi nhập cấu hình .json: ${err.message}")
            }
        }
    }

    fun cleanOldLogs7DaysNow() {
        viewModelScope.launch(Dispatchers.IO) {
            AgentLogBus.cleanupLogsOlderThan7Days()
            val cutoff = System.currentTimeMillis() - AgentLogBus.SEVEN_DAYS_MS
            runCatching { agentApp.database.scheduledTaskDao().deleteHistoryOlderThan(cutoff) }
        }
    }

    // --- Kiểm thử trực tiếp ---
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
