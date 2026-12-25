package vn.offlineai.agent.core

import java.util.concurrent.ConcurrentHashMap

/**
 * Bộ quản lý chống spam (Cooldown) cho từng người gửi / cuộc trò chuyện.
 * Mặc định giữ khoảng nghỉ 30 giây giữa 2 lần trả lời tự động cho cùng một hội thoại.
 */
class CooldownManager(
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val lastReplyTimestamps = ConcurrentHashMap<String, Long>()

    /**
     * Kiểm tra xem cuộc trò chuyện [conversationKey] có đang trong thời gian chờ cooldown không.
     * @return Số giây còn lại nếu đang bị giới hạn (> 0), hoặc 0 nếu được phép trả lời.
     */
    fun remainingCooldownSeconds(conversationKey: String, cooldownSeconds: Int): Long {
        val lastTime = lastReplyTimestamps[conversationKey] ?: return 0L
        val elapsedMs = clockMillis() - lastTime
        val requiredMs = cooldownSeconds.coerceAtLeast(1) * 1000L
        val remainingMs = requiredMs - elapsedMs
        return if (remainingMs > 0L) (remainingMs + 999L) / 1000L else 0L
    }

    /**
     * Đánh dấu vừa phản hồi cho [conversationKey].
     */
    fun recordReply(conversationKey: String) {
        lastReplyTimestamps[conversationKey] = clockMillis()
    }

    fun clearAll() {
        lastReplyTimestamps.clear()
    }
}
