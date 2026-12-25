package vn.offlineai.agent.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.offlineai.agent.data.PersistedLogDao
import vn.offlineai.agent.data.PersistedLogEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Các mức độ log hiển thị trực tiếp trên giao diện người dùng.
 */
enum class LogLevel(val badge: String) {
    INFO("INFO"),
    DRY_RUN("DRY-RUN"),
    ACTION("ACTION"),
    SECURITY("GUARD"),
    ERROR("ERROR")
}

data class LogEntry(
    val id: Long,
    val createdAtMillis: Long,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
)

/**
 * Bus ghi nhận log thời gian thực (Thread-safe) đồng bộ với SQLite (Room)
 * để giữ lại lịch sử qua các lần mở app và tự động dọn dẹp log cũ sau 7 ngày.
 */
object AgentLogBus {
    private const val MAX_LOGS = 250
    const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var counter = 0L

    @Volatile
    private var logDao: PersistedLogDao? = null

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    /**
     * Gắn DAO lưu trữ SQLite và nạp lại 250 dòng log gần nhất; đồng thời tự dọn log quá 7 ngày nếu bật.
     */
    fun attachDatabase(dao: PersistedLogDao, autoClean7Days: Boolean) {
        logDao = dao
        ioScope.launch {
            runCatching {
                if (autoClean7Days) {
                    val cutoff = System.currentTimeMillis() - SEVEN_DAYS_MS
                    dao.deleteLogsOlderThan(cutoff)
                }
                val persisted = dao.getRecentLogs().map { row ->
                    LogEntry(
                        id = ++counter,
                        createdAtMillis = row.createdAtMillis,
                        timestamp = row.timestampText,
                        level = runCatching { LogLevel.valueOf(row.level) }.getOrDefault(LogLevel.INFO),
                        tag = row.tag,
                        message = row.message
                    )
                }
                if (persisted.isNotEmpty()) {
                    _logs.update { current ->
                        (current + persisted).take(MAX_LOGS)
                    }
                }
            }
        }
    }

    @Synchronized
    fun log(level: LogLevel, tag: String, message: String) {
        val now = System.currentTimeMillis()
        val formatter = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
        val tsText = formatter.format(Date(now))
        val entry = LogEntry(
            id = ++counter,
            createdAtMillis = now,
            timestamp = tsText,
            level = level,
            tag = tag,
            message = message
        )
        _logs.update { current ->
            (listOf(entry) + current).take(MAX_LOGS)
        }

        val dao = logDao
        if (dao != null) {
            ioScope.launch {
                runCatching {
                    dao.insertLog(
                        PersistedLogEntity(
                            createdAtMillis = now,
                            timestampText = tsText,
                            level = level.name,
                            tag = tag,
                            message = message
                        )
                    )
                }
            }
        }
    }

    fun info(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun dryRun(tag: String, message: String) = log(LogLevel.DRY_RUN, tag, message)
    fun action(tag: String, message: String) = log(LogLevel.ACTION, tag, message)
    fun security(tag: String, message: String) = log(LogLevel.SECURITY, tag, message)
    fun error(tag: String, message: String) = log(LogLevel.ERROR, tag, message)

    /**
     * Dọn dẹp toàn bộ log cũ hơn 7 ngày trong SQLite và bộ nhớ RAM.
     */
    suspend fun cleanupLogsOlderThan7Days(): Int {
        val cutoff = System.currentTimeMillis() - SEVEN_DAYS_MS
        _logs.update { list -> list.filter { it.createdAtMillis >= cutoff } }
        val deleted = runCatching { logDao?.deleteLogsOlderThan(cutoff) ?: 0 }.getOrDefault(0)
        info("LogCleaner", "Đã dọn dẹp $deleted bản ghi log cũ quá 7 ngày.")
        return deleted
    }

    fun clear() {
        _logs.value = emptyList()
        val dao = logDao
        if (dao != null) {
            ioScope.launch {
                runCatching { dao.clearAllLogs() }
            }
        }
        info("System", "Đã xóa toàn bộ lịch sử log.")
    }
}
