package vn.offlineai.agent.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vn.offlineai.agent.AgentApp

/**
 * BroadcastReceiver nhận sự kiện từ [android.app.AlarmManager] cho cả:
 * - Lịch hẹn Gọi điện / Gửi tin nhắn (`ScheduledTaskManager`)
 * - Nhắc lịch học Tiếng Anh tự động lúc 20:00 mỗi tối (`EnglishCoachModule`)
 */
class ScheduledTaskReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val app = AgentApp.instance
                if (action == ACTION_ENGLISH_STUDY_ALARM) {
                    app.englishCoachModule.triggerEveningStudySessionAndSend5Words()
                    return@launch
                }

                val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                if (taskId <= 0L) return@launch

                val manager = app.scheduledTaskManager
                when (action) {
                    ACTION_TASK_PRE_ALARM -> manager.handlePreExecution15Seconds(taskId)
                    ACTION_TASK_EXECUTE -> manager.executeTask(taskId, triggeredManually = false)
                    ACTION_TASK_RUN_NOW -> manager.executeTask(taskId, triggeredManually = true)
                    ACTION_TASK_CANCEL -> manager.cancelUpcomingExecution(taskId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TASK_PRE_ALARM = "vn.offlineai.agent.ACTION_TASK_PRE_ALARM"
        const val ACTION_TASK_EXECUTE = "vn.offlineai.agent.ACTION_TASK_EXECUTE"
        const val ACTION_TASK_RUN_NOW = "vn.offlineai.agent.ACTION_TASK_RUN_NOW"
        const val ACTION_TASK_CANCEL = "vn.offlineai.agent.ACTION_TASK_CANCEL"
        const val ACTION_ENGLISH_STUDY_ALARM = "vn.offlineai.agent.ACTION_ENGLISH_STUDY_ALARM"
        const val EXTRA_TASK_ID = "extra_scheduled_task_id"
    }
}
