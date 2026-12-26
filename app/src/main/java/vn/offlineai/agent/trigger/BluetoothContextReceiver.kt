package vn.offlineai.agent.trigger

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentLogBus

/**
 * Tự động đổi chế độ đọc thông báo bằng giọng nói TTS tiếng Việt khi kết nối / ngắt tai nghe Bluetooth.
 */
class BluetoothContextReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = runCatching { AgentApp.instance }.getOrNull() ?: return

        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                app.configRepository.setBluetoothHeadsetConnected(true)
                if (app.configRepository.settings.value.bluetoothTtsEnabled) {
                    AgentLogBus.action(
                        "BluetoothTrigger",
                        "Đã kết nối thiết bị Bluetooth -> Tự động BẬT chế độ đọc thông báo bằng TTS tiếng Việt."
                    )
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                app.configRepository.setBluetoothHeadsetConnected(false)
                AgentLogBus.info(
                    "BluetoothTrigger",
                    "Đã ngắt thiết bị Bluetooth -> Tắt chế độ đọc TTS tự động."
                )
            }
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    app.configRepository.setBluetoothHeadsetConnected(true)
                    AgentLogBus.action("BluetoothTrigger", "Tai nghe Bluetooth sẵn sàng đọc thông báo TTS.")
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    app.configRepository.setBluetoothHeadsetConnected(false)
                }
            }
        }
    }
}
