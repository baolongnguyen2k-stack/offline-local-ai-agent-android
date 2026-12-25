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
 * Khôi phục toàn bộ lịch hẹn đang bật từ Room/SQLite sau khi điện thoại khởi động lại (`BOOT_COMPLETED`)
 * hoặc khi người dùng vừa cấp quyền `SCHEDULE_EXACT_ALARM`.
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
                AgentLogBus.info("BootReceiver", "Nhận sự kiện '$action' -> Đang khôi phục lịch hẹn...")
                AgentApp.instance.scheduledTaskManager.rescheduleAllEnabledTasks()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
