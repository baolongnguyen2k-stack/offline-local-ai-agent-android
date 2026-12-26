package vn.offlineai.agent.scheduler

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentLogBus

/**
 * Khôi phục toàn bộ lịch hẹn Gọi điện/Tin nhắn và nhắc lịch học Tiếng Anh 20:00 sau khi khởi động lại máy.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val supportedActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        if (action !in supportedActions) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AgentLogBus.info("BootReceiver", "Nhận sự kiện '$action' -> Khôi phục lịch hẹn & nhắc học 20:00...")
                val app = AgentApp.instance
                app.scheduledTaskManager.rescheduleAllEnabledTasks()
                app.englishCoachModule.scheduleDailyStudyReminder()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
