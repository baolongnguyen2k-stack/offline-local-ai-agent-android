package vn.offlineai.agent.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import vn.offlineai.agent.AgentApp

/**
 * BroadcastReceiver nhận tín hiệu dừng khẩn cấp (Kill Switch) trực tiếp từ Persistent Notification.
 */
class KillSwitchReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_KILL_SWITCH) {
            runCatching {
                AgentApp.instance.triggerEmergencyKillSwitch("Persistent Notification")
            }
        }
    }

    companion object {
        const val ACTION_KILL_SWITCH = "vn.offlineai.agent.ACTION_KILL_SWITCH"
    }
}
