package vn.offlineai.agent.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.QuickTileActionMode

/**
 * Quick Settings Tile kéo xuống từ thanh trạng thái Android để bật/tắt nhanh
 * chế độ *Auto-Reply* hoặc kích hoạt khẩn cấp *Kill Switch*.
 */
class AgentQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val app = runCatching { AgentApp.instance }.getOrNull() ?: return
        val settings = app.configRepository.settings.value

        when (settings.quickTileMode) {
            QuickTileActionMode.TOGGLE_AUTO_REPLY -> {
                if (settings.killSwitchActive) {
                    app.resetEmergencyKillSwitch()
                } else {
                    app.configRepository.setAutoReplyEnabled(!settings.autoReplyEnabled)
                }
            }
            QuickTileActionMode.TRIGGER_KILL_SWITCH -> {
                if (settings.killSwitchActive) {
                    app.resetEmergencyKillSwitch()
                } else {
                    app.triggerEmergencyKillSwitch("Quick Settings Tile")
                }
            }
        }
        refreshTileVisual()
    }

    private fun refreshTileVisual() {
        val tile = qsTile ?: return
        val app = runCatching { AgentApp.instance }.getOrNull() ?: return
        val settings = app.configRepository.settings.value

        when {
            settings.killSwitchActive -> {
                tile.state = Tile.STATE_UNAVAILABLE.takeIf {
                    settings.quickTileMode == QuickTileActionMode.TOGGLE_AUTO_REPLY
                } ?: Tile.STATE_ACTIVE
                tile.label = "AI: KILL SWITCH"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Chạm để mở khóa"
                }
            }
            settings.quickTileMode == QuickTileActionMode.TOGGLE_AUTO_REPLY -> {
                tile.state = if (settings.autoReplyEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.label = "Offline AI Reply"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (settings.autoReplyEnabled) "Đang BẬT" else "Đang TẮT"
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = "AI Kill Switch"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Chạm để dừng khẩn"
                }
            }
        }
        tile.updateTile()
    }
}
