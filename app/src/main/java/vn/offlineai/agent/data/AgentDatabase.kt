package vn.offlineai.agent.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Các loại tác vụ hẹn giờ tự động hỗ trợ bởi [vn.offlineai.agent.scheduler.ScheduledTaskManager].
 */
enum class TaskType(
    val labelVi: String,
    val isCall: Boolean,
    val appPackage: String?
) {
    SIM_CALL("Gọi SIM thường", isCall = true, appPackage = null),
    ZALO_CALL("Gọi Zalo", isCall = true, appPackage = "com.zing.zalo"),
    MESSENGER_CALL("Gọi Messenger", isCall = true, appPackage = "com.facebook.orca"),
    SMS_SEND("Gửi SMS", isCall = false, appPackage = null),
    ZALO_SEND("Nhắn tin Zalo", isCall = false, appPackage = "com.zing.zalo"),
    MESSENGER_SEND("Nhắn tin Messenger", isCall = false, appPackage = "com.facebook.orca");

    val requiresMessageContent: Boolean
        get() = !isCall
}

/**
 * Chế độ lặp lại lịch hẹn.
 */
enum class RepeatMode(val labelVi: String) {
    ONCE("Một lần"),
    DAILY("Hàng ngày"),
    WEEKLY("Hàng tuần")
}

class RoomConverters {
    @TypeConverter
    fun fromTaskType(value: TaskType): String = value.name

    @TypeConverter
    fun toTaskType(value: String): TaskType =
        runCatching { TaskType.valueOf(value) }.getOrDefault(TaskType.SMS_SEND)

    @TypeConverter
    fun fromRepeatMode(value: RepeatMode): String = value.name

    @TypeConverter
    fun toRepeatMode(value: String): RepeatMode =
        runCatching { RepeatMode.valueOf(value) }.getOrDefault(RepeatMode.ONCE)
}

/**
 * Bảng lưu trữ bền vững danh sách lịch hẹn gọi điện / gửi tin nhắn.
 */
@Entity(tableName = "scheduled_tasks")
data class ScheduledTask(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskType: TaskType,
    val targetNameOrPhone: String,
    val messageContent: String = "",
    val rewrittenMessage: String? = null,
    val scheduledTimeMillis: Long,
    val repeatMode: RepeatMode = RepeatMode.ONCE,
    val aiRewrite: Boolean = false,
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Bảng lưu lịch sử các lần thực thi lịch hẹn (hiển thị trong Tab Lịch hẹn).
 */
@Entity(tableName = "task_execution_history")
data class TaskExecutionHistory(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskId: Long,
    val taskType: TaskType,
    val targetNameOrPhone: String,
    val executedAtMillis: Long = System.currentTimeMillis(),
    val status: String,
    val detail: String
)

/**
 * Bảng lưu trữ nhật ký hoạt động bền vững để hỗ trợ tự dọn dẹp log cũ sau 7 ngày.
 */
@Entity(tableName = "persisted_logs")
data class PersistedLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val createdAtMillis: Long,
    val timestampText: String,
    val level: String,
    val tag: String,
    val message: String
)

@Dao
interface ScheduledTaskDao {
    @Query("SELECT * FROM scheduled_tasks ORDER BY scheduledTimeMillis ASC")
    fun observeAllTasks(): Flow<List<ScheduledTask>>

    @Query("SELECT * FROM scheduled_tasks WHERE isEnabled = 1 ORDER BY scheduledTimeMillis ASC")
    suspend fun getEnabledTasks(): List<ScheduledTask>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: Long): ScheduledTask?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: ScheduledTask): Long

    @Update
    suspend fun updateTask(task: ScheduledTask)

    @Delete
    suspend fun deleteTask(task: ScheduledTask)

    @Query("SELECT * FROM task_execution_history ORDER BY executedAtMillis DESC LIMIT 100")
    fun observeRecentHistory(): Flow<List<TaskExecutionHistory>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: TaskExecutionHistory)

    @Query("DELETE FROM task_execution_history WHERE executedAtMillis < :cutoffMillis")
    suspend fun deleteHistoryOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM task_execution_history")
    suspend fun clearAllHistory()
}

@Dao
interface PersistedLogDao {
    @Query("SELECT * FROM persisted_logs ORDER BY id DESC LIMIT 250")
    suspend fun getRecentLogs(): List<PersistedLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(entity: PersistedLogEntity)

    @Query("DELETE FROM persisted_logs WHERE createdAtMillis < :cutoffMillis")
    suspend fun deleteLogsOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM persisted_logs")
    suspend fun clearAllLogs()
}

@Database(
    entities = [
        ScheduledTask::class,
        TaskExecutionHistory::class,
        PersistedLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(RoomConverters::class)
abstract class AgentDatabase : RoomDatabase() {
    abstract fun scheduledTaskDao(): ScheduledTaskDao
    abstract fun persistedLogDao(): PersistedLogDao

    companion object {
        @Volatile
        private var INSTANCE: AgentDatabase? = null

        fun getInstance(context: Context): AgentDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AgentDatabase::class.java,
                    "offline_ai_agent.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
