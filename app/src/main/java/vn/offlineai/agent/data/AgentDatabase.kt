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

enum class RepeatMode(val labelVi: String) {
    ONCE("Một lần"),
    DAILY("Hàng ngày"),
    WEEKLY("Hàng tuần")
}

/**
 * Phân loại dữ liệu bóc tách tự động bởi Offline Notification Parser hoặc Bong bóng nổi.
 */
enum class QuickNoteCategory(val labelVi: String) {
    TRACKING("Mã vận đơn"),
    DELIVERY_OTP("OTP Giao hàng"),
    APPOINTMENT("Lịch hẹn"),
    CLIPBOARD_NOTE("Ghi chú AI")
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

    @TypeConverter
    fun fromQuickNoteCategory(value: QuickNoteCategory): String = value.name

    @TypeConverter
    fun toQuickNoteCategory(value: String): QuickNoteCategory =
        runCatching { QuickNoteCategory.valueOf(value) }.getOrDefault(QuickNoteCategory.CLIPBOARD_NOTE)
}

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

/**
 * Bảng lưu trữ Ghi chú nhanh: mã vận đơn (Shopee, Lazada, GHTK, J&T...), OTP giao hàng và lịch hẹn.
 */
@Entity(tableName = "quick_notes")
data class QuickNoteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val category: QuickNoteCategory,
    val extractedCodeOrTitle: String,
    val carrierOrSource: String,
    val rawSummary: String,
    val eventTimeMillis: Long? = null,
    val eventLocation: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Bảng lưu trữ các thông báo đáng chú ý bị bỏ lỡ khi đang đi đường / trong giờ Focus Mode,
 * phục vụ tóm tắt khi về tới Wi-Fi nhà hoặc truy vấn `#TOMTAT` qua SMS từ xa.
 */
@Entity(tableName = "missed_notifications")
data class MissedNotificationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val packageName: String,
    val sender: String,
    val content: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isReviewed: Boolean = false
)

/**
 * Bảng lưu Từ vựng Tiếng Anh kèm phiên âm IPA, nghĩa tiếng Việt, câu ví dụ & tiến độ Spaced Repetition.
 */
@Entity(tableName = "english_vocab_cards")
data class VocabCardEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val wordOrPhrase: String,
    val ipa: String,
    val meaningVi: String,
    val exampleEn: String,
    val sourceTag: String = "Giao tiếp",
    val boxLevel: Int = 1,
    val nextReviewAtMillis: Long = System.currentTimeMillis(),
    val reviewCount: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis()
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

@Dao
interface QuickNoteDao {
    @Query("SELECT * FROM quick_notes ORDER BY createdAtMillis DESC LIMIT 150")
    fun observeAllNotes(): Flow<List<QuickNoteEntity>>

    @Query("SELECT COUNT(*) FROM quick_notes WHERE extractedCodeOrTitle = :code AND createdAtMillis > :sinceMillis")
    suspend fun countRecentDuplicate(code: String, sinceMillis: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: QuickNoteEntity): Long

    @Delete
    suspend fun deleteNote(note: QuickNoteEntity)

    @Query("DELETE FROM quick_notes")
    suspend fun clearAllNotes()
}

@Dao
interface MissedNotificationDao {
    @Query("SELECT * FROM missed_notifications WHERE isReviewed = 0 ORDER BY createdAtMillis DESC LIMIT 50")
    fun observeUnreviewed(): Flow<List<MissedNotificationEntity>>

    @Query("SELECT * FROM missed_notifications WHERE isReviewed = 0 ORDER BY createdAtMillis DESC LIMIT :limit")
    suspend fun getLatestUnreviewed(limit: Int = 10): List<MissedNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMissed(entity: MissedNotificationEntity)

    @Query("UPDATE missed_notifications SET isReviewed = 1")
    suspend fun markAllReviewed()

    @Query("DELETE FROM missed_notifications WHERE createdAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)
}

@Dao
interface VocabCardDao {
    @Query("SELECT * FROM english_vocab_cards ORDER BY nextReviewAtMillis ASC, id DESC")
    fun observeAllCards(): Flow<List<VocabCardEntity>>

    @Query("SELECT COUNT(*) FROM english_vocab_cards")
    suspend fun countCards(): Int

    @Query("SELECT * FROM english_vocab_cards WHERE LOWER(wordOrPhrase) = LOWER(:word) LIMIT 1")
    suspend fun findByWord(word: String): VocabCardEntity?

    @Query("SELECT * FROM english_vocab_cards ORDER BY RANDOM() LIMIT :limit")
    suspend fun getRandomCards(limit: Int = 5): List<VocabCardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCard(card: VocabCardEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(cards: List<VocabCardEntity>)

    @Update
    suspend fun updateCard(card: VocabCardEntity)

    @Delete
    suspend fun deleteCard(card: VocabCardEntity)
}

@Database(
    entities = [
        ScheduledTask::class,
        TaskExecutionHistory::class,
        PersistedLogEntity::class,
        QuickNoteEntity::class,
        MissedNotificationEntity::class,
        VocabCardEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(RoomConverters::class)
abstract class AgentDatabase : RoomDatabase() {
    abstract fun scheduledTaskDao(): ScheduledTaskDao
    abstract fun persistedLogDao(): PersistedLogDao
    abstract fun quickNoteDao(): QuickNoteDao
    abstract fun missedNotificationDao(): MissedNotificationDao
    abstract fun vocabCardDao(): VocabCardDao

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
