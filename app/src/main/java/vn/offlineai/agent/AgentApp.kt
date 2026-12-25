package vn.offlineai.agent

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import vn.offlineai.agent.ai.OfflineAiEngine
import vn.offlineai.agent.core.AgentConfigRepository
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.core.CooldownManager
import vn.offlineai.agent.data.AgentDatabase
import vn.offlineai.agent.scheduler.ScheduledTaskManager
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.service.AgentMonitorService
import vn.offlineai.agent.service.NotificationReplyService
import java.io.File

/**
 * Application quản lý vòng đời các thành phần dùng chung của Offline AI Agent.
 */
class AgentApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var database: AgentDatabase
        private set

    lateinit var configRepository: AgentConfigRepository
        private set

    lateinit var aiEngine: OfflineAiEngine
        private set

    lateinit var scheduledTaskManager: ScheduledTaskManager
        private set

    val cooldownManager = CooldownManager()

    override fun onCreate() {
        super.onCreate()
        instance = this

        database = AgentDatabase.getInstance(this)
        configRepository = AgentConfigRepository(this)
        aiEngine = OfflineAiEngine(this)
        scheduledTaskManager = ScheduledTaskManager(this, database.scheduledTaskDao())

        val initialSettings = configRepository.settings.value

        // Gắn kết bộ lưu log SQLite và tự dọn dẹp log cũ quá 7 ngày nếu được bật
        AgentLogBus.attachDatabase(
            dao = database.persistedLogDao(),
            autoClean7Days = initialSettings.autoCleanLogs7Days
        )
        if (initialSettings.autoCleanLogs7Days) {
            appScope.launch(Dispatchers.IO) {
                val cutoff = System.currentTimeMillis() - AgentLogBus.SEVEN_DAYS_MS
                runCatching { database.scheduledTaskDao().deleteHistoryOlderThan(cutoff) }
            }
        }

        SafetyGuard.updateCustomBlocklist(initialSettings.customBlockedPackages)

        appScope.launch {
            configRepository.settings.collectLatest { settings ->
                SafetyGuard.updateCustomBlocklist(settings.customBlockedPackages)
                AgentMonitorService.refreshNotificationIfRunning(this@AgentApp)
            }
        }

        // Đồng bộ lại các lịch hẹn đang bật với AlarmManager
        appScope.launch(Dispatchers.IO) {
            runCatching { scheduledTaskManager.rescheduleAllEnabledTasks() }
        }

        // Tự động nạp lại file model đã lưu nếu file còn tồn tại và Kill Switch không bật
        val savedModel = initialSettings.selectedModelPath
        if (savedModel.isNotBlank() && !initialSettings.killSwitchActive) {
            val file = File(savedModel)
            if (file.exists() && file.canRead()) {
                appScope.launch {
                    aiEngine.loadModel(savedModel)
                }
            }
        }

        AgentLogBus.info(
            "AgentApp",
            "Khởi động Offline Local AI Agent (100% Offline, DRY_RUN=${initialSettings.dryRun})."
        )
    }

    /**
     * Thực thi Kill Switch khẩn cấp trên toàn hệ thống (gọi từ UI hoặc từ Persistent Notification).
     */
    fun triggerEmergencyKillSwitch(source: String) {
        configRepository.activateKillSwitch(source)
        aiEngine.cancelAll()
        NotificationReplyService.clearAllPendingApprovals()
        AgentAccessibilityService.abortActiveOperations(source)
        AgentMonitorService.refreshNotificationIfRunning(this)
    }

    fun resetEmergencyKillSwitch() {
        configRepository.resetKillSwitch()
        aiEngine.resetAbortFlag()
        AgentMonitorService.refreshNotificationIfRunning(this)
    }

    companion object {
        @Volatile
        lateinit var instance: AgentApp
            private set
    }
}
