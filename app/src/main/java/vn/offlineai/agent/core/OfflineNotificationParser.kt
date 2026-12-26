package vn.offlineai.agent.core

import vn.offlineai.agent.data.QuickNoteCategory
import vn.offlineai.agent.data.QuickNoteEntity
import java.util.Calendar

/**
 * Bộ phân tích thông báo Offline (Regex + Luật ngữ nghĩa tiếng Việt) chạy 100% trên thiết bị.
 *
 * Tự động bóc tách:
 * 1. Mã vận đơn: Shopee Express (SPXVN...), Lazada (LXAD/LEX...), GHTK, GHN, Viettel Post, VNPost, J&T...
 * 2. Mã OTP / PIN nhận hàng từ shipper hoặc tủ đồ thông minh (chỉ quét trên các app hợp lệ ngoài SafetyGuard).
 * 3. Thời gian & Địa điểm hẹn gặp / họp để lưu sang Tab "Ghi chú nhanh" kèm nút Copy & Thêm vào Lịch.
 */
object OfflineNotificationParser {

    private data class CarrierPattern(val carrierName: String, val regex: Regex)

    private val CARRIER_PATTERNS = listOf(
        CarrierPattern("Shopee Express", Regex("\\b(SPXVN[0-9A-Z]{8,16})\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern("Lazada Express", Regex("\\b((?:LXAD|LEXVN|LEXPU)[0-9A-Z]{7,16})\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern("Giao Hàng Nhanh", Regex("\\b(GHN[0-9A-Z]{6,15}|G8[0-9A-Z]{7,13})\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern("GHTK", Regex("\\b(S\\d{6,10}\\.[A-Z0-9.]{4,15}|GHTK[0-9A-Z]{6,14})\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern("Viettel Post", Regex("\\b(VTP[0-9A-Z]{7,15})\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern("VNPost EMS", Regex("\\b(E[A-Z]\\d{9}VN)\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern("J&T Express", Regex("(?:J&T|JT\\s*Express)[^0-9]{0,25}\\b(84\\d{10,13})\\b", RegexOption.IGNORE_CASE)),
        CarrierPattern(
            "Vận đơn giao hàng",
            Regex("(?:mã\\s*vận\\s*đơn|vận\\s*đơn|tracking)[:\\s#-]+([A-Z0-9]{8,20})\\b", RegexOption.IGNORE_CASE)
        )
    )

    private val DELIVERY_CONTEXT_KEYWORDS = listOf(
        "giao hàng", "nhận hàng", "lấy hàng", "shipper", "đơn hàng", "bưu kiện", "tủ đồ", "vận chuyển", "lazada", "shopee"
    )

    private val DELIVERY_OTP_REGEX = Regex(
        "(?:mã\\s*(?:nhận|lấy|giao|xác\\s*nhận|otp|pin)|otp\\s*(?:giao|nhận))[^0-9]{0,18}\\b(\\d{4,6})\\b",
        RegexOption.IGNORE_CASE
    )

    private val APPOINTMENT_KEYWORDS = listOf(
        "hẹn", "họp", "gặp", "lịch", "phỏng vấn", "nhắc", "mời", "cafe", "cà phê", "ăn tối", "ăn trưa"
    )

    // Bắt định dạng giờ kiểu Việt Nam: 19h30, 19:30, 8h, 14 giờ 15
    private val TIME_REGEX = Regex(
        "\\b([01]?\\d|2[0-3])\\s*(?:h|:|giờ)\\s*([0-5]\\d)?\\b",
        RegexOption.IGNORE_CASE
    )

    private val LOCATION_REGEX = Regex(
        "(?:tại|ở|địa\\s*điểm[:\\s]|phòng)\\s+([^.,;\\n]{3,45})",
        RegexOption.IGNORE_CASE
    )

    /**
     * Phân tích một thông báo và trả về danh sách [QuickNoteEntity] bóc tách được (nếu có).
     */
    fun parseNotification(
        sourceLabel: String,
        title: String,
        message: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<QuickNoteEntity> {
        val fullText = "$title. $message".trim()
        if (fullText.length < 6) return emptyList()

        val results = mutableListOf<QuickNoteEntity>()

        // 1. Quét mã vận đơn các hãng vận chuyển phổ biến tại Việt Nam
        for (pattern in CARRIER_PATTERNS) {
            val match = pattern.regex.find(fullText)
            if (match != null) {
                val code = (match.groups[1]?.value ?: match.value).uppercase()
                results.add(
                    QuickNoteEntity(
                        category = QuickNoteCategory.TRACKING,
                        extractedCodeOrTitle = code,
                        carrierOrSource = "${pattern.carrierName} • $sourceLabel",
                        rawSummary = message.trim().take(180),
                        createdAtMillis = nowMillis
                    )
                )
                break
            }
        }

        // 2. Quét mã OTP / mã PIN nhận hàng shipper
        val lowerText = fullText.lowercase()
        if (DELIVERY_CONTEXT_KEYWORDS.any { lowerText.contains(it) }) {
            val otpMatch = DELIVERY_OTP_REGEX.find(fullText)
            if (otpMatch != null) {
                val otpCode = otpMatch.groupValues[1]
                results.add(
                    QuickNoteEntity(
                        category = QuickNoteCategory.DELIVERY_OTP,
                        extractedCodeOrTitle = otpCode,
                        carrierOrSource = "Mã nhận hàng • $sourceLabel",
                        rawSummary = message.trim().take(180),
                        createdAtMillis = nowMillis
                    )
                )
            }
        }

        // 3. Quét lịch hẹn (giờ + địa điểm)
        if (APPOINTMENT_KEYWORDS.any { lowerText.contains(it) }) {
            val timeMatch = TIME_REGEX.find(fullText)
            if (timeMatch != null) {
                val rawHour = timeMatch.groupValues[1].toIntOrNull() ?: 9
                val minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
                val adjustedHour = if (rawHour in 1..11 &&
                    (lowerText.contains("tối") || lowerText.contains("chiều"))
                ) {
                    (rawHour + 12).coerceAtMost(23)
                } else {
                    rawHour
                }

                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowMillis
                    if (lowerText.contains("ngày mai") || lowerText.contains("sáng mai") ||
                        lowerText.contains("chiều mai") || lowerText.contains("tối mai")
                    ) {
                        add(Calendar.DAY_OF_YEAR, 1)
                    }
                    set(Calendar.HOUR_OF_DAY, adjustedHour)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    if (timeInMillis < nowMillis - 15 * 60_000L) {
                        add(Calendar.DAY_OF_YEAR, 1)
                    }
                }

                val location = LOCATION_REGEX.find(fullText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val timeStr = "%02d:%02d".format(adjustedHour, minute)
                val titleSummary = if (location.isNotEmpty()) {
                    "Hẹn $timeStr tại $location"
                } else {
                    "Lịch hẹn lúc $timeStr ($title)"
                }

                results.add(
                    QuickNoteEntity(
                        category = QuickNoteCategory.APPOINTMENT,
                        extractedCodeOrTitle = titleSummary,
                        carrierOrSource = sourceLabel,
                        rawSummary = message.trim().take(180),
                        eventTimeMillis = cal.timeInMillis,
                        eventLocation = location,
                        createdAtMillis = nowMillis
                    )
                )
            }
        }

        return results
    }
}
