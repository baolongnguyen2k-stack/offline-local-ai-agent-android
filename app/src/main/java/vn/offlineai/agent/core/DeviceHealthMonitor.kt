package vn.offlineai.agent.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

/**
 * Thông số sức khỏe pin và nhiệt độ hiện tại của điện thoại.
 */
data class DeviceHealthSnapshot(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempCelsius: Float = 30.0f,
    val systemThermalStatus: Int = 0
) {
    /**
     * Lý do cần tạm ngưng chạy model LLM nặng (pin < 15% hoặc nhiệt độ quá nóng >= 41°C / Thermal SEVERE+).
     * Trả về `null` nếu thiết bị đủ điều kiện an toàn để chạy AI.
     */
    val heavyAiBypassReason: String?
        get() = evaluateBypassReason(
            batteryPercent = batteryPercent,
            batteryTempCelsius = batteryTempCelsius,
            systemThermalStatus = systemThermalStatus
        )

    companion object {
        const val MIN_SAFE_BATTERY_PERCENT = 15
        const val MAX_SAFE_BATTERY_TEMP_CELSIUS = 41.0f
        const val THERMAL_SEVERE_LEVEL = 3 // PowerManager.THERMAL_STATUS_SEVERE

        fun evaluateBypassReason(
            batteryPercent: Int,
            batteryTempCelsius: Float,
            systemThermalStatus: Int
        ): String? {
            if (batteryPercent in 0 until MIN_SAFE_BATTERY_PERCENT) {
                return "Pin yếu (${batteryPercent}% < ${MIN_SAFE_BATTERY_PERCENT}%)"
            }
            if (batteryTempCelsius >= MAX_SAFE_BATTERY_TEMP_CELSIUS) {
                return "Máy quá nóng (${"%.1f".format(batteryTempCelsius)}°C >= ${MAX_SAFE_BATTERY_TEMP_CELSIUS}°C)"
            }
            if (systemThermalStatus >= THERMAL_SEVERE_LEVEL) {
                return "Cảnh báo nhiệt hệ thống cao (Thermal level $systemThermalStatus)"
            }
            return null
        }
    }
}

/**
 * Giám sát mức pin và nhiệt độ thiết bị theo thời gian thực để bảo vệ phần cứng
 * khi suy luận LLM offline nặng.
 */
object DeviceHealthMonitor {

    fun readSnapshot(context: Context): DeviceHealthSnapshot {
        val batteryIntent = runCatching {
            context.applicationContext.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
        }.getOrNull()

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 100

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val tempCelsius = tempTenths / 10.0f

        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(PowerManager::class.java)
            pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        } else {
            0
        }

        return DeviceHealthSnapshot(
            batteryPercent = percent,
            isCharging = isCharging,
            batteryTempCelsius = tempCelsius,
            systemThermalStatus = thermalStatus
        )
    }
}
