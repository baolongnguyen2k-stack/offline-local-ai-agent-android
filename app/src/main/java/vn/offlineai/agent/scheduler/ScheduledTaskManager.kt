package vn.offlineai.agent.scheduler

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.data.RepeatMode
import vn.offlineai.agent.data.ScheduledTask
import vn.offlineai.agent.data.ScheduledTaskDao
import vn.offlineai.agent.data.TaskExecutionHistory
import vn.offlineai.agent.data.TaskType
import vn.offlineai.agent.service.AgentAccessibilityService
import vn.offlineai.agent.ui.MainActivity

/**
 * Bộ quản lý Hẹn giờ Gọi điện & Gửi tin nhắn (`ScheduledTaskManager`).
 *
 * Tính năng:
 * - Lưu trữ bền vững qua Room / SQLite, tự khôi phục sau khi khởi động lại máy (`BOOT_COMPLETED`).
 * - Đặt lịch chính xác bằng `AlarmManager.setExactAndAllowWhileIdle`.
 * - Trước giờ thực thi 15 giây: đánh thức màn hình bằng `WakeLock`, tự dùng `OfflineAiEngine`
 *   viết lại câu chữ tự nhiên hơn (nếu `aiRewrite = true`), và hiện thông báo đếm ngược có
 *   2 nút **[THỰC HIỆN NGAY]** và **[HỦY]**.
 * - Hỗ trợ `SIM_CALL` (`Intent.ACTION_CALL`), `SMS_SEND` (`SmsManager.divideMessage` + `sendMultipartTextMessage`
 *   cho tin nhắn dài > 160 ký tự không dấu hoặc > 70 ký tự tiếng Việt có dấu), và
 *   `ZALO_CALL` / `MESSENGER_CALL` / `ZALO_SEND` / `MESSENGER_SEND` (kiểm tra `KeyguardManager.isKeyguardLocked`
 *   trước khi điều khiển qua `AgentAccessibilityService`).
 */
class ScheduledTaskManager(
    context: Context,
    private val dao: ScheduledTaskDao
) {
    private val appContext: Context = context.applicationContext
    private val alarmManager: AlarmManager? = appContext.getSystemService(AlarmManager::class.java)
    private val notificationManager: NotificationManager? =
        appContext.getSystemService(NotificationManager::class.java)

    val allTasks: Flow<List<ScheduledTask>> = dao.observeAllTasks()
    val recentHistory: Flow<List<TaskExecutionHistory>> = dao.observeRecentHistory()

    init {
        ensureNotificationChannel()
    }

    /**
     * Kiểm tra quyền đặt báo thức chính xác trên Android 12+ (`Alarms & Reminders`).
     */
    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }
    }

    /**
     * Thêm mới hoặc cập nhật một lịch hẹn, đồng thời đăng ký với [AlarmManager].
     */
    suspend fun saveTask(task: ScheduledTask): Result<Long> = runCatching {
        val cleanTarget = task.targetNameOrPhone.trim()
        require(cleanTarget.isNotEmpty()) { "Vui lòng nhập Tên liên hệ hoặc Số điện thoại." }

        val cleanMessage = task.messageContent.trim()
        if (task.taskType.requiresMessageContent) {
            require(cleanMessage.isNotEmpty()) {
                "Nội dung tin nhắn là bắt buộc đối với tác vụ ${task.taskType.labelVi}."
            }
        }

        val normalizedTask = task.copy(
            targetNameOrPhone = cleanTarget,
            messageContent = cleanMessage,
            rewrittenMessage = null
        )

        val savedId = if (normalizedTask.id == 0L) {
            dao.insertTask(normalizedTask)
        } else {
            cancelAlarmsForTask(normalizedTask.id)
            dao.updateTask(normalizedTask)
            normalizedTask.id
        }

        val persisted = dao.getTaskById(savedId) ?: normalizedTask.copy(id = savedId)
        if (persisted.isEnabled) {
            scheduleAlarmsForTask(persisted)
            AgentLogBus.info(
                "Scheduler",
                "Đã đặt lịch [${persisted.taskType.labelVi}] tới '${persisted.targetNameOrPhone}'."
            )
        } else {
            cancelAlarmsForTask(savedId)
        }
        savedId
    }

    suspend fun setTaskEnabled(task: ScheduledTask, enabled: Boolean) {
        val updated = task.copy(
            isEnabled = enabled,
            scheduledTimeMillis = if (enabled && task.scheduledTimeMillis <= System.currentTimeMillis()) {
                computeNextTriggerMillis(
                    previousMillis = task.scheduledTimeMillis,
                    repeatMode = if (task.repeatMode == RepeatMode.ONCE) RepeatMode.DAILY else task.repeatMode,
                    nowMillis = System.currentTimeMillis()
                ) ?: (System.currentTimeMillis() + 60_000L)
            } else {
                task.scheduledTimeMillis
            }
        )
        dao.updateTask(updated)
        if (enabled) {
            scheduleAlarmsForTask(updated)
            AgentLogBus.info("Scheduler", "Đã BẬT lịch hẹn #${task.id} (${task.taskType.labelVi}).")
        } else {
            cancelAlarmsForTask(task.id)
            dismissCountdownNotification(task.id)
            AgentLogBus.info("Scheduler", "Đã TẮT lịch hẹn #${task.id} (${task.taskType.labelVi}).")
        }
    }

    suspend fun deleteTask(task: ScheduledTask) {
        cancelAlarmsForTask(task.id)
        dismissCountdownNotification(task.id)
        dao.deleteTask(task)
        AgentLogBus.info("Scheduler", "Đã xóa lịch hẹn '${task.targetNameOrPhone}'.")
    }

    suspend fun clearHistory() {
        dao.clearAllHistory()
        AgentLogBus.info("Scheduler", "Đã xóa lịch sử thực thi lịch hẹn.")
    }

    /**
     * Đặt lại toàn bộ lịch hẹn đang bật (gọi khi khởi động lại máy `BOOT_COMPLETED` hoặc vừa cấp quyền Exact Alarm).
     */
    suspend fun rescheduleAllEnabledTasks() {
        val enabledList = dao.getEnabledTasks()
        val now = System.currentTimeMillis()
        var count = 0
        for (task in enabledList) {
            if (task.scheduledTimeMillis > now) {
                scheduleAlarmsForTask(task)
                count++
            } else if (task.repeatMode != RepeatMode.ONCE) {
                val nextTime = computeNextTriggerMillis(task.scheduledTimeMillis, task.repeatMode, now)
                if (nextTime != null) {
                    val advanced = task.copy(scheduledTimeMillis = nextTime, rewrittenMessage = null)
                    dao.updateTask(advanced)
                    scheduleAlarmsForTask(advanced)
                    count++
                }
            }
        }
        AgentLogBus.info("Scheduler", "Đã đồng bộ lại $count lịch hẹn với AlarmManager.")
    }

    /**
     * Xử lý mốc trước giờ thực thi 15 giây (`T - 15s`):
     * 1. Đánh thức màn hình bằng WakeLock ngắn hạn.
     * 2. Gọi `OfflineAiEngine` viết lại tin nhắn tự nhiên hơn nếu `aiRewrite = true`.
     * 3. Hiện thông báo đếm ngược kèm 2 nút **[THỰC HIỆN NGAY]** và **[HỦY]**.
     */
    suspend fun handlePreExecution15Seconds(taskId: Long) {
        val task = dao.getTaskById(taskId) ?: return
        if (!task.isEnabled) return

        val app = AgentApp.instance
        val settings = app.configRepository.settings.value
        if (settings.killSwitchActive) return

        wakeScreenBriefly()

        var previewMessage = task.messageContent
        if (task.aiRewrite && task.taskType.requiresMessageContent && task.messageContent.isNotBlank()) {
            AgentLogBus.info(
                "Scheduler",
                "Trước giờ gửi 15s: Đang dùng OfflineAI viết lại tin nhắn cho '${task.targetNameOrPhone}'..."
            )
            val rewritten = app.aiEngine.rewriteScheduledMessage(
                originalMessage = task.messageContent,
                targetNameOrPhone = task.targetNameOrPhone,
                batteryThermalGuardEnabled = settings.batteryThermalGuardEnabled
            )
            if (rewritten.isNotBlank()) {
                previewMessage = rewritten
                dao.updateTask(task.copy(rewrittenMessage = rewritten))
            }
        }

        showCountdownNotification(task.copy(rewrittenMessage = previewMessage))
    }

    /**
     * Người dùng bấm nút **[HỦY]** trên thông báo đếm ngược trước 15 giây.
     */
    suspend fun cancelUpcomingExecution(taskId: Long) {
        cancelAlarmsForTask(taskId)
        dismissCountdownNotification(taskId)

        val task = dao.getTaskById(taskId) ?: return
        recordHistory(
            task = task,
            status = "CANCELLED",
            detail = "Người dùng đã bấm [HỦY] trong thời gian đếm ngược."
        )
        AgentLogBus.info("Scheduler", "Đã HỦY phiên chạy sắp tới của lịch hẹn '${task.targetNameOrPhone}'.")
        advanceOrDisableAfterRun(task)
    }

    /**
     * Thực thi lịch hẹn (gọi đúng giờ từ AlarmManager hoặc khi người dùng bấm **[THỰC HIỆN NGAY]**).
     */
    suspend fun executeTask(taskId: Long, triggeredManually: Boolean = false) {
        cancelAlarmsForTask(taskId)
        dismissCountdownNotification(taskId)

        val task = dao.getTaskById(taskId) ?: return
        if (!task.isEnabled && !triggeredManually) return

        val app = AgentApp.instance
        val settings = app.configRepository.settings.value

        if (settings.killSwitchActive) {
            recordHistory(task, "BLOCKED", "Đã chặn lịch hẹn do Kill Switch đang kích hoạt.")
            AgentLogBus.security("Scheduler", "Chặn lịch hẹn #${task.id} vì Kill Switch đang BẬT.")
            return
        }

        val finalMessage = task.rewrittenMessage?.takeIf { it.isNotBlank() } ?: task.messageContent

        when (task.taskType) {
            TaskType.SIM_CALL -> executeSimCall(task, settings.dryRun)
            TaskType.SMS_SEND -> executeSmsSend(task, finalMessage, settings.dryRun)
            TaskType.ZALO_CALL,
            TaskType.MESSENGER_CALL,
            TaskType.ZALO_SEND,
            TaskType.MESSENGER_SEND -> executeMessagingAppAction(task, finalMessage)
        }

        advanceOrDisableAfterRun(task)
    }

    private suspend fun executeSimCall(task: ScheduledTask, dryRun: Boolean) {
        if (dryRun) {
            val msg = "[DRY-RUN] Lịch hẹn Gọi SIM tới '${task.targetNameOrPhone}' (KHÔNG gọi thật)."
            AgentLogBus.dryRun("Scheduler", msg)
            recordHistory(task, "DRY_RUN", msg)
            return
        }

        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            val err = "Thiếu quyền CALL_PHONE để thực hiện cuộc gọi SIM tới '${task.targetNameOrPhone}'."
            AgentLogBus.error("Scheduler", err)
            recordHistory(task, "ERROR", err)
            showAlertNotification("Thiếu quyền Gọi điện (CALL_PHONE)", err)
            return
        }

        runCatching {
            val callIntent = Intent(
                Intent.ACTION_CALL,
                Uri.parse("tel:${Uri.encode(task.targetNameOrPhone)}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(callIntent)
            val ok = "Đã quay số gọi SIM trực tiếp tới '${task.targetNameOrPhone}'."
            AgentLogBus.action("Scheduler", ok)
            recordHistory(task, "SUCCESS", ok)
        }.onFailure { e ->
            val err = "Lỗi gọi SIM: ${e.message}"
            AgentLogBus.error("Scheduler", err)
            recordHistory(task, "ERROR", err)
        }
    }

    private suspend fun executeSmsSend(task: ScheduledTask, finalMessage: String, dryRun: Boolean) {
        val segmentEstimate = estimateSmsSegments(finalMessage)

        if (dryRun) {
            val msg = "[DRY-RUN] Lịch hẹn Gửi SMS ($segmentEstimate phần) tới '${task.targetNameOrPhone}': \"$finalMessage\" (KHÔNG gửi thật)."
            AgentLogBus.dryRun("Scheduler", msg)
            recordHistory(task, "DRY_RUN", msg)
            return
        }

        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            val err = "Thiếu quyền SEND_SMS để gửi tin nhắn tới '${task.targetNameOrPhone}'."
            AgentLogBus.error("Scheduler", err)
            recordHistory(task, "ERROR", err)
            showAlertNotification("Thiếu quyền Gửi SMS (SEND_SMS)", err)
            return
        }

        runCatching {
            @Suppress("DEPRECATION")
            val smsManager = appContext.getSystemService(SmsManager::class.java)
                ?: SmsManager.getDefault()

            // Tự động chia nhỏ nếu vượt 160 ký tự ASCII không dấu hoặc 70 ký tự tiếng Việt có dấu
            val parts = smsManager.divideMessage(finalMessage)
            if (parts != null && parts.size > 1) {
                smsManager.sendMultipartTextMessage(
                    task.targetNameOrPhone,
                    null,
                    parts,
                    null,
                    null
                )
            } else {
                smsManager.sendTextMessage(
                    task.targetNameOrPhone,
                    null,
                    finalMessage,
                    null,
                    null
                )
            }
            val partCount = parts?.size ?: 1
            val ok = "Đã gửi ngầm SMS ($partCount phần) tới '${task.targetNameOrPhone}'."
            AgentLogBus.action("Scheduler", ok)
            recordHistory(task, "SUCCESS", ok)
        }.onFailure { e ->
            val err = "Lỗi gửi SMS: ${e.message}"
            AgentLogBus.error("Scheduler", err)
            recordHistory(task, "ERROR", err)
        }
    }

    private suspend fun executeMessagingAppAction(task: ScheduledTask, finalMessage: String) {
        val keyguard = appContext.getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            val warnMsg = "Máy đang khóa màn hình -> Tạm dừng ${task.taskType.labelVi} tới '${task.targetNameOrPhone}'. Hãy mở khóa để thực hiện."
            AgentLogBus.security("Scheduler", warnMsg)
            recordHistory(task, "LOCKED_SKIPPED", warnMsg)
            showLockedDeviceReminderNotification(task)
            return
        }

        val result = AgentAccessibilityService.executeMessagingAppTask(
            taskType = task.taskType,
            targetNameOrPhone = task.targetNameOrPhone,
            messageContent = finalMessage
        )

        result.onSuccess { msg ->
            val status = if (AgentApp.instance.configRepository.settings.value.dryRun) "DRY_RUN" else "SUCCESS"
            recordHistory(task, status, msg)
        }.onFailure { err ->
            recordHistory(task, "ERROR", err.message ?: "Lỗi điều khiển Accessibility")
        }
    }

    private suspend fun advanceOrDisableAfterRun(task: ScheduledTask) {
        val now = System.currentTimeMillis()
        val nextMillis = computeNextTriggerMillis(task.scheduledTimeMillis, task.repeatMode, now)
        if (nextMillis == null) {
            dao.updateTask(task.copy(isEnabled = false, rewrittenMessage = null))
        } else {
            val nextTask = task.copy(
                scheduledTimeMillis = nextMillis,
                rewrittenMessage = null,
                isEnabled = true
            )
            dao.updateTask(nextTask)
            scheduleAlarmsForTask(nextTask)
        }
    }

    private suspend fun recordHistory(task: ScheduledTask, status: String, detail: String) {
        dao.insertHistory(
            TaskExecutionHistory(
                taskId = task.id,
                taskType = task.taskType,
                targetNameOrPhone = task.targetNameOrPhone,
                executedAtMillis = System.currentTimeMillis(),
                status = status,
                detail = detail
            )
        )
    }

    private fun scheduleAlarmsForTask(task: ScheduledTask) {
        val am = alarmManager ?: return
        val now = System.currentTimeMillis()
        val execTime = task.scheduledTimeMillis

        // 1. Báo thức chính xác tại thời điểm thực thi
        val execPi = buildTaskBroadcastPendingIntent(
            taskId = task.id,
            action = ScheduledTaskReceiver.ACTION_TASK_EXECUTE,
            requestCodeOffset = 0
        )
        setExactAlarmSafe(am, execTime.coerceAtLeast(now + 1_000L), execPi)

        // 2. Báo thức đánh thức & đếm ngược trước 15 giây (nếu còn cách hiện tại > 16 giây)
        val preTime = execTime - PRE_ALARM_LEAD_MS
        if (preTime > now + 1_000L) {
            val prePi = buildTaskBroadcastPendingIntent(
                taskId = task.id,
                action = ScheduledTaskReceiver.ACTION_TASK_PRE_ALARM,
                requestCodeOffset = 100_000
            )
            setExactAlarmSafe(am, preTime, prePi)
        }
    }

    private fun setExactAlarmSafe(am: AlarmManager, triggerAtMillis: Long, pi: PendingIntent) {
        runCatching {
            if (canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                AgentLogBus.security(
                    "Scheduler",
                    "Chưa cấp quyền Exact Alarm -> dùng setAndAllowWhileIdle (hãy cấp quyền Alarms & Reminders trên Dashboard)."
                )
            }
        }.onFailure { err ->
            AgentLogBus.error("Scheduler", "Lỗi đặt AlarmManager: ${err.message}")
        }
    }

    fun cancelAlarmsForTask(taskId: Long) {
        val am = alarmManager ?: return
        val execPi = buildTaskBroadcastPendingIntent(
            taskId = taskId,
            action = ScheduledTaskReceiver.ACTION_TASK_EXECUTE,
            requestCodeOffset = 0
        )
        val prePi = buildTaskBroadcastPendingIntent(
            taskId = taskId,
            action = ScheduledTaskReceiver.ACTION_TASK_PRE_ALARM,
            requestCodeOffset = 100_000
        )
        runCatching {
            am.cancel(execPi)
            am.cancel(prePi)
        }
    }

    private fun buildTaskBroadcastPendingIntent(
        taskId: Long,
        action: String,
        requestCodeOffset: Int
    ): PendingIntent {
        val intent = Intent(appContext, ScheduledTaskReceiver::class.java).apply {
            this.action = action
            putExtra(ScheduledTaskReceiver.EXTRA_TASK_ID, taskId)
        }
        val reqCode = ((taskId % 90_000L).toInt()) + requestCodeOffset
        return PendingIntent.getBroadcast(
            appContext,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Đánh thức màn hình ngắn hạn (tự động giải phóng sau tối đa 20 giây) trước giờ chạy 15s.
     */
    @Suppress("DEPRECATION")
    private fun wakeScreenBriefly() {
        runCatching {
            val pm = appContext.getSystemService(PowerManager::class.java) ?: return
            val wakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "OfflineAiAgent:PreTaskCountdownWakeLock"
            )
            wakeLock.setReferenceCounted(false)
            wakeLock.acquire(20_000L)
        }.onFailure {
            AgentLogBus.info("WakeLock", "Không thể bật sáng màn hình: ${it.message}")
        }
    }

    private fun showCountdownNotification(task: ScheduledTask) {
        ensureNotificationChannel()
        val runNowPi = buildTaskBroadcastPendingIntent(
            taskId = task.id,
            action = ScheduledTaskReceiver.ACTION_TASK_RUN_NOW,
            requestCodeOffset = 200_000
        )
        val cancelPi = buildTaskBroadcastPendingIntent(
            taskId = task.id,
            action = ScheduledTaskReceiver.ACTION_TASK_CANCEL,
            requestCodeOffset = 300_000
        )

        val preview = if (task.taskType.requiresMessageContent) {
            val msg = task.rewrittenMessage?.ifBlank { task.messageContent } ?: task.messageContent
            "Tới: ${task.targetNameOrPhone}\nNội dung: \"$msg\""
        } else {
            "Sắp gọi tới: ${task.targetNameOrPhone}"
        }

        val notif = NotificationCompat.Builder(appContext, SCHEDULER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Sắp chạy sau 15 giây: ${task.taskType.labelVi}")
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(false)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_media_play, "THỰC HIỆN NGAY", runNowPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "HỦY", cancelPi)
            .build()

        runCatching {
            notificationManager?.notify(countdownNotifId(task.id), notif)
        }
    }

    private fun showLockedDeviceReminderNotification(task: ScheduledTask) {
        ensureNotificationChannel()
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            appContext,
            400_000 + (task.id % 50_000).toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val runNowPi = buildTaskBroadcastPendingIntent(
            taskId = task.id,
            action = ScheduledTaskReceiver.ACTION_TASK_RUN_NOW,
            requestCodeOffset = 200_000
        )

        val body = "Điện thoại đang khóa nên Agent không tự mở ${task.taskType.labelVi} tới '${task.targetNameOrPhone}'. Hãy mở khóa máy rồi bấm [THỰC HIỆN NGAY]."
        val notif = NotificationCompat.Builder(appContext, SCHEDULER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_secure)
            .setContentTitle("Cần mở khóa máy để chạy ${task.taskType.labelVi}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_media_play, "THỰC HIỆN NGAY", runNowPi)
            .build()

        runCatching {
            notificationManager?.notify(countdownNotifId(task.id), notif)
        }
    }

    private fun showAlertNotification(title: String, message: String) {
        ensureNotificationChannel()
        val notif = NotificationCompat.Builder(appContext, SCHEDULER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        runCatching {
            notificationManager?.notify(99_001, notif)
        }
    }

    private fun dismissCountdownNotification(taskId: Long) {
        runCatching {
            notificationManager?.cancel(countdownNotifId(taskId))
        }
    }

    private fun countdownNotifId(taskId: Long): Int = 50_000 + (taskId % 40_000L).toInt()

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                SCHEDULER_CHANNEL_ID,
                "Hẹn giờ Gọi điện & Tin nhắn",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo đếm ngược 15 giây [THỰC HIỆN NGAY] / [HỦY] và nhắc mở khóa máy."
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val SCHEDULER_CHANNEL_ID = "offline_ai_scheduler_channel"
        const val PRE_ALARM_LEAD_MS = 15_000L
        private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        private const val ONE_WEEK_MS = 7L * ONE_DAY_MS

        /**
         * Tính thời điểm lặp lại tiếp theo (`DAILY` hoặc `WEEKLY`). Trả về `null` nếu `ONCE`.
         */
        fun computeNextTriggerMillis(
            previousMillis: Long,
            repeatMode: RepeatMode,
            nowMillis: Long
        ): Long? {
            val step = when (repeatMode) {
                RepeatMode.ONCE -> return null
                RepeatMode.DAILY -> ONE_DAY_MS
                RepeatMode.WEEKLY -> ONE_WEEK_MS
            }
            var candidate = previousMillis + step
            while (candidate <= nowMillis) {
                candidate += step
            }
            return candidate
        }

        /**
         * Ước tính số bản tin SMS dựa trên bảng mã GSM-7 (160 ký tự không dấu)
         * hoặc UCS-2 Unicode (70 ký tự tiếng Việt có dấu).
         */
        fun estimateSmsSegments(message: String): Int {
            if (message.isEmpty()) return 0
            val hasUnicode = message.any { it.code > 127 }
            val singleLimit = if (hasUnicode) 70 else 160
            val multipartChunk = if (hasUnicode) 67 else 153
            return if (message.length <= singleLimit) {
                1
            } else {
                (message.length + multipartChunk - 1) / multipartChunk
            }
        }
    }
}
