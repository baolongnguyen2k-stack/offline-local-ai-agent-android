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
import vn.offlineai.agent.english.EnglishCoachModule
import vn.offlineai.agent.scheduler.ScheduledTaskManager
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.service.AgentMonitorService
import vn.offlineai.agent.service.FloatingBubbleService
import vn.offlineai.agent.service.NotificationReplyService
import vn.offlineai.agent.trigger.WifiHomeMonitor
import java.io.File

/**
 * Application quản lý vòng đời các mô-đun dùng chung của Offline Local AI Agent v2.0.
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

    lateinit var englishCoachModule: EnglishCoachModule
        private set

    lateinit var wifiHomeMonitor: WifiHomeMonitor
        private set

    val cooldownManager = CooldownManager()

    override fun onCreate() {
        super.onCreate()
        instance = this

        database = AgentDatabase.getInstance(this)
        configRepository = AgentConfigRepository(this)
        aiEngine = OfflineAiEngine(this)
        scheduledTaskManager = ScheduledTaskManager(this, database.scheduledTaskDao())
        englishCoachModule = EnglishCoachModule(
            context = this,
            vocabDao = database.vocabCardDao(),
            aiEngine = aiEngine,
            configRepository = configRepository
        )
        wifiHomeMonitor = WifiHomeMonitor(this)

        val initialSettings = configRepository.settings.value

        AgentLogBus.attachDatabase(
            dao = database.persistedLogDao(),
            autoClean7Days = initialSettings.autoCleanLogs7Days
        )
        if (initialSettings.autoCleanLogs7Days) {
            appScope.launch(Dispatchers.IO) {
                val cutoff = System.currentTimeMillis() - AgentLogBus.SEVEN_DAYS_MS
                runCatching {
                    database.scheduledTaskDao().deleteHistoryOlderThan(cutoff)
                    database.missedNotificationDao().deleteOlderThan(cutoff)
                }
            }
        }

        SafetyGuard.updateCustomBlocklist(initialSettings.customBlockedPackages)

        appScope.launch {
            configRepository.settings.collectLatest { settings ->
                SafetyGuard.updateCustomBlocklist(settings.customBlockedPackages)
                AgentMonitorService.refreshNotificationIfRunning(this@AgentApp)
            }
        }

        // Khởi tạo bộ từ vựng IPA mặc định, đặt lịch hẹn & lịch học Tiếng Anh 20:00 mỗi tối
        appScope.launch(Dispatchers.IO) {
            runCatching {
                englishCoachModule.ensureDefaultVocabularySeeded()
                englishCoachModule.scheduleDailyStudyReminder()
                scheduledTaskManager.rescheduleAllEnabledTasks()
            }
        }

        wifiHomeMonitor.startMonitoring()

        if (initialSettings.floatingBubbleEnabled && !initialSettings.killSwitchActive) {
            FloatingBubbleService.start(this)
        }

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
            "Khởi động Offline AI Agent v2.0 (100% Offline, DRY_RUN=${initialSettings.dryRun})."
        )
    }

    fun speakVietnameseNotification(text: String) {
        englishCoachModule.speakVietnamese(text)
    }

    fun triggerEmergencyKillSwitch(source: String) {
        configRepository.activateKillSwitch(source)
        aiEngine.cancelAll()
        NotificationReplyService.clearAllPendingApprovals()
        AgentAccessibilityService.abortActiveOperations(source)
        FloatingBubbleService.stop(this)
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
