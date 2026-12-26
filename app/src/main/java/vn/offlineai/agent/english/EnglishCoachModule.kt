package vn.offlineai.agent.english

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import vn.offlineai.agent.R
import vn.offlineai.agent.ai.EnglishRoleplayReply
import vn.offlineai.agent.ai.OfflineAiEngine
import vn.offlineai.agent.core.AgentConfigRepository
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.data.VocabCardDao
import vn.offlineai.agent.data.VocabCardEntity
import vn.offlineai.agent.scheduler.ScheduledTaskReceiver
import vn.offlineai.agent.ui.MainActivity
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class ChatTurn(
    val id: Long,
    val isUser: Boolean,
    val textEn: String,
    val grammarFix: String = "",
    val naturalSuggestion: String = ""
)

data class PronunciationScore(
    val accuracyPercent: Int,
    val spokenText: String,
    val targetText: String,
    val feedbackVi: String
)

enum class RoleplayTopic(val titleVi: String, val starterEn: String) {
    DAILY_LIFE(
        "Đời sống & Cà phê",
        "Hey there! Welcome to Morning Brew Café. What can I get started for you today?"
    ),
    WORK_MEETING(
        "Công sở & Họp dự án",
        "Good morning! Let's do a quick stand-up update. How is your current project progressing?"
    ),
    JOB_INTERVIEW(
        "Phỏng vấn xin việc",
        "Thanks for coming in today! Could you tell me a little bit about yourself and your strengths?"
    ),
    TRAVEL_AIRPORT(
        "Du lịch & Sân bay",
        "Good evening! May I see your passport and boarding pass, please? Are you checking any bags?"
    )
}

/**
 * Module Hỗ trợ học Tiếng Anh giao tiếp Offline (`EnglishCoachModule`):
 * 1. Luyện giao tiếp (Roleplay / Chat) + sửa lỗi ngữ pháp & gợi ý câu tự nhiên.
 * 2. Từ vựng & Phiên âm IPA lưu SQLite + Flashcard Spaced Repetition (5 hộp nhớ).
 * 3. Luyện nghe & Phát âm với Android `TextToSpeech` (`en-US` / `en-GB`, tốc độ `0.7x`–`1.2x`) + chấm độ khớp phát âm.
 * 4. Nhắc lịch học tự động mỗi tối lúc `20:00` (tự động kích hoạt Focus Mode 2 tiếng & gửi 5 từ vựng ngẫu nhiên).
 */
class EnglishCoachModule(
    context: Context,
    private val vocabDao: VocabCardDao,
    private val aiEngine: OfflineAiEngine,
    private val configRepository: AgentConfigRepository
) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ttsReady = false

    val allVocabCards: Flow<List<VocabCardEntity>> = vocabDao.observeAllCards()

    private var turnIdSeq = 1L
    private val _chatHistory = MutableStateFlow(
        listOf(
            ChatTurn(
                id = turnIdSeq++,
                isUser = false,
                textEn = RoleplayTopic.DAILY_LIFE.starterEn,
                grammarFix = "Hãy nhập câu trả lời tiếng Anh của bạn để AI sửa ngữ pháp và đối thoại tiếp nhé!"
            )
        )
    )
    val chatHistory: StateFlow<List<ChatTurn>> = _chatHistory.asStateFlow()

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
            }
        }
    }

    /**
     * Khởi tạo bộ 18 từ/cụm từ giao tiếp thông dụng kèm phiên âm IPA chuẩn ở lần chạy đầu tiên.
     */
    suspend fun ensureDefaultVocabularySeeded() = withContext(Dispatchers.IO) {
        if (vocabDao.countCards() == 0) {
            vocabDao.insertAll(DEFAULT_SEED_VOCAB)
        }
    }

    fun selectRoleplayTopic(topic: RoleplayTopic) {
        _chatHistory.value = listOf(
            ChatTurn(
                id = ++turnIdSeq,
                isUser = false,
                textEn = topic.starterEn,
                grammarFix = "Chủ đề: ${topic.titleVi} • Hãy phản hồi bằng tiếng Anh."
            )
        )
    }

    suspend fun sendUserRoleplayMessage(topic: RoleplayTopic, userMessageEn: String) {
        val clean = userMessageEn.trim()
        if (clean.isEmpty()) return

        _chatHistory.value = _chatHistory.value + ChatTurn(
            id = ++turnIdSeq,
            isUser = true,
            textEn = clean
        )

        val settings = configRepository.settings.value
        val coachReply = aiEngine.chatEnglishRoleplay(
            topic = topic.titleVi,
            userEnglishText = clean,
            fallbackCoach = { _, input -> buildOfflineRoleplayCoach(topic, input) },
            batteryThermalGuardEnabled = settings.batteryThermalGuardEnabled
        )

        _chatHistory.value = _chatHistory.value + ChatTurn(
            id = ++turnIdSeq,
            isUser = false,
            textEn = coachReply.aiReplyEn,
            grammarFix = coachReply.grammarFix,
            naturalSuggestion = coachReply.naturalSuggestion
        )
    }

    /**
     * Đọc mẫu câu/từ vựng Tiếng Anh với giọng `en-US` hoặc `en-GB` và tốc độ `0.7x`–`1.2x`.
     */
    fun speakEnglish(text: String, accentTag: String? = null, rateOverride: Float? = null) {
        if (text.isBlank()) return
        val engine = tts ?: return
        if (!ttsReady) return

        val settings = configRepository.settings.value
        val chosenAccent = accentTag ?: settings.englishAccent
        val locale = if (chosenAccent.equals("en-GB", ignoreCase = true)) Locale.UK else Locale.US
        val rate = (rateOverride ?: settings.englishSpeechRate).coerceIn(0.7f, 1.2f)

        runCatching {
            engine.language = locale
            engine.setSpeechRate(rate)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "en_coach_${System.currentTimeMillis()}")
        }
    }

    /**
     * Đọc thông báo tiếng Việt khi người dùng đeo tai nghe Bluetooth.
     */
    fun speakVietnamese(text: String) {
        if (text.isBlank()) return
        val engine = tts ?: return
        if (!ttsReady) return

        runCatching {
            engine.language = Locale("vi", "VN")
            engine.setSpeechRate(1.0f)
            engine.speak(text, TextToSpeech.QUEUE_ADD, null, "vi_bt_${System.currentTimeMillis()}")
        }
    }

    /**
     * Lưu một từ/cụm từ mới vào SQLite (từ giao diện học hoặc bắt từ Bong bóng nổi).
     * Tự động tra phiên âm IPA trong từ điển tích hợp offline nếu người dùng để trống.
     */
    suspend fun saveVocabularyCard(
        wordOrPhrase: String,
        customIpa: String = "",
        customMeaningVi: String = "",
        customExampleEn: String = "",
        sourceTag: String = "Sổ từ cá nhân"
    ): VocabCardEntity = withContext(Dispatchers.IO) {
        val cleanWord = wordOrPhrase.trim().take(60)
        val existing = vocabDao.findByWord(cleanWord)
        val dictHit = BUILTIN_IPA_DICTIONARY[cleanWord.lowercase()]

        val finalIpa = customIpa.trim().ifBlank {
            dictHit?.first ?: existing?.ipa ?: estimatePhoneticHint(cleanWord)
        }
        val finalMeaning = customMeaningVi.trim().ifBlank {
            dictHit?.second ?: existing?.meaningVi ?: "Cụm từ giao tiếp cần ôn tập"
        }
        val finalExample = customExampleEn.trim().ifBlank {
            dictHit?.third ?: existing?.exampleEn ?: "Let's use \"$cleanWord\" in a daily conversation."
        }

        val entity = VocabCardEntity(
            id = existing?.id ?: 0L,
            wordOrPhrase = cleanWord,
            ipa = finalIpa,
            meaningVi = finalMeaning,
            exampleEn = finalExample,
            sourceTag = sourceTag,
            boxLevel = existing?.boxLevel ?: 1,
            nextReviewAtMillis = System.currentTimeMillis(),
            reviewCount = existing?.reviewCount ?: 0
        )
        val id = vocabDao.insertCard(entity)
        AgentLogBus.action("EnglishCoach", "Đã lưu từ vựng '$cleanWord' ($finalIpa) vào Flashcard.")
        entity.copy(id = id)
    }

    suspend fun captureAndSaveWordOrPhrase(rawClipboardText: String): VocabCardEntity {
        val firstChunk = rawClipboardText
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.take(48)
            ?: "expression"
        return saveVocabularyCard(
            wordOrPhrase = firstChunk,
            sourceTag = "Bắt từ Bong bóng nổi"
        )
    }

    /**
     * Cập nhật tiến độ ôn tập Flashcard theo thuật toán lặp lại ngắt quãng (Spaced Repetition 5 mức).
     */
    suspend fun recordFlashcardReview(card: VocabCardEntity, remembered: Boolean) =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val newLevel = if (remembered) (card.boxLevel + 1).coerceAtMost(5) else 1
            val nextDelayMs = when {
                !remembered -> 10 * 60_000L // Ôn lại sau 10 phút
                newLevel == 2 -> 24L * 3600_000L // 1 ngày
                newLevel == 3 -> 3L * 24L * 3600_000L // 3 ngày
                newLevel == 4 -> 7L * 24L * 3600_000L // 7 ngày
                else -> 14L * 24L * 3600_000L // 14 ngày
            }
            vocabDao.updateCard(
                card.copy(
                    boxLevel = newLevel,
                    nextReviewAtMillis = now + nextDelayMs,
                    reviewCount = card.reviewCount + 1
                )
            )
        }

    suspend fun deleteVocabularyCard(card: VocabCardEntity) = withContext(Dispatchers.IO) {
        vocabDao.deleteCard(card)
    }

    /**
     * Đặt báo thức nhắc lịch học Tiếng Anh mỗi tối (mặc định 20:00).
     */
    fun scheduleDailyStudyReminder() {
        val settings = configRepository.settings.value
        val am = alarmManager ?: return
        val pi = buildStudyAlarmPendingIntent()

        if (!settings.englishReminderEnabled) {
            runCatching { am.cancel(pi) }
            return
        }

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, settings.englishReminderHour)
            set(Calendar.MINUTE, settings.englishReminderMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now + 2_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        }
    }

    /**
     * Kích hoạt phiên học Tiếng Anh 20:00–22:00:
     * 1. Tự động bật Focus Mode (chặn thông báo rác mạng xã hội/game).
     * 2. Lấy 5 từ vựng ngẫu nhiên trong SQLite kèm phiên âm IPA gửi qua thông báo để ôn nhanh.
     */
    suspend fun triggerEveningStudySessionAndSend5Words() = withContext(Dispatchers.IO) {
        ensureDefaultVocabularySeeded()
        val settings = configRepository.settings.value

        // Đảm bảo Focus Mode kích hoạt cho khung giờ học 2 tiếng (mặc định 20:00–22:00)
        if (!settings.focusModeEnabled) {
            configRepository.setFocusModeConfig(
                enabled = true,
                manualActive = false,
                startHour = settings.englishReminderHour,
                endHour = (settings.englishReminderHour + 2) % 24,
                priorityContacts = settings.priorityContacts
            )
        }

        val fiveWords = vocabDao.getRandomCards(limit = 5)
        val bodyLines = fiveWords.joinToString("\n") { card ->
            "• ${card.wordOrPhrase} ${card.ipa}: ${card.meaningVi}"
        }

        postStudyReminderNotification(fiveWords.size, bodyLines)
        AgentLogBus.action(
            "EnglishCoach",
            "Đến giờ học Tiếng Anh (${"%02d:%02d".format(settings.englishReminderHour, settings.englishReminderMinute)})! Đã bật Focus Mode & gửi ${fiveWords.size} từ vựng ôn nhanh."
        )

        // Đặt tiếp lịch cho tối hôm sau
        scheduleDailyStudyReminder()
    }

    private fun postStudyReminderNotification(wordCount: Int, vocabLines: String) {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val channelId = "english_coach_study_20h"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "Nhắc học Tiếng Anh 20:00 & 5 Từ vựng",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            9200,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val extras = Bundle().apply {
            putBoolean("vn.offlineai.agent.INTERNAL_NOTIF", true)
        }

        val notif = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_qs_ai_shield)
            .setContentTitle("🇬🇧 Giờ học Tiếng Anh (Focus Mode đã bật)")
            .setContentText("Ôn nhanh $wordCount từ vựng hôm nay & luyện giao tiếp Roleplay!")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("5 từ vựng ôn nhanh hôm nay:\n$vocabLines")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .addExtras(extras)
            .build()

        runCatching { nm.notify(9200, notif) }
    }

    private fun buildStudyAlarmPendingIntent(): PendingIntent {
        val intent = Intent(appContext, ScheduledTaskReceiver::class.java).apply {
            action = ScheduledTaskReceiver.ACTION_ENGLISH_STUDY_ALARM
        }
        return PendingIntent.getBroadcast(
            appContext,
            9201,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
    }

    companion object {
        /**
         * Chấm độ khớp phát âm cơ bản (0–100%) giữa câu mẫu [targetSentence] và văn bản nhận dạng giọng nói [spokenTranscript].
         */
        fun evaluatePronunciation(targetSentence: String, spokenTranscript: String): PronunciationScore {
            val normTarget = normalizeWords(targetSentence)
            val normSpoken = normalizeWords(spokenTranscript)

            if (normTarget.isEmpty() || normSpoken.isEmpty()) {
                return PronunciationScore(
                    accuracyPercent = 0,
                    spokenText = spokenTranscript,
                    targetText = targetSentence,
                    feedbackVi = "Chưa nghe rõ giọng đọc, bạn hãy thử phát âm lại gần micro hơn nhé."
                )
            }

            val distance = levenshteinWords(normTarget, normSpoken)
            val maxLen = max(normTarget.size, normSpoken.size)
            val wordScore = (((maxLen - distance).toFloat() / maxLen.toFloat()) * 100f).toInt().coerceIn(0, 100)

            val missedWords = normTarget.filterNot { it in normSpoken }
            val feedback = when {
                wordScore >= 90 -> "Phát âm rất chuẩn và rõ ràng! Tiếp tục phát huy nhé."
                wordScore >= 70 -> "Khá tốt! Chú ý phát âm rõ hơn từ: ${missedWords.take(3).joinToString(", ")}."
                else -> "Hãy bấm 'Nghe mẫu' ở tốc độ 0.8x rồi đọc chậm lại các từ: ${missedWords.take(4).joinToString(", ")}."
            }

            return PronunciationScore(
                accuracyPercent = wordScore,
                spokenText = spokenTranscript.trim(),
                targetText = targetSentence.trim(),
                feedbackVi = feedback
            )
        }

        private fun normalizeWords(text: String): List<String> =
            text.lowercase()
                .replace(Regex("[^a-z0-9'\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }

        private fun levenshteinWords(a: List<String>, b: List<String>): Int {
            val dp = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in 0..a.size) dp[i][0] = i
            for (j in 0..b.size) dp[0][j] = j
            for (i in 1..a.size) {
                for (j in 1..b.size) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    dp[i][j] = min(
                        min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                        dp[i - 1][j - 1] + cost
                    )
                }
            }
            return dp[a.size][b.size]
        }

        /**
         * Huấn luyện viên ngữ pháp & hội thoại Offline dự phòng (hoạt động ngay cả khi chưa nạp file .task).
         */
        fun buildOfflineRoleplayCoach(topic: RoleplayTopic, userText: String): EnglishRoleplayReply {
            var improved = userText.trim()
            val fixes = mutableListOf<String>()

            if (improved.isNotEmpty() && improved[0].isLowerCase()) {
                improved = improved.replaceFirstChar { it.uppercase() }
                fixes.add("Viết hoa chữ cái đầu câu")
            }
            if (Regex("\\bi very like\\b", RegexOption.IGNORE_CASE).containsMatchIn(improved)) {
                improved = improved.replace(Regex("\\bi very like\\b", RegexOption.IGNORE_CASE), "I really like")
                fixes.add("Dùng 'I really like' thay cho 'I very like'")
            }
            if (Regex("\\bi am agree\\b", RegexOption.IGNORE_CASE).containsMatchIn(improved)) {
                improved = improved.replace(Regex("\\bi am agree\\b", RegexOption.IGNORE_CASE), "I agree")
                fixes.add("'agree' là động từ thường -> dùng 'I agree'")
            }
            if (Regex("\\bdiscuss about\\b", RegexOption.IGNORE_CASE).containsMatchIn(improved)) {
                improved = improved.replace(Regex("\\bdiscuss about\\b", RegexOption.IGNORE_CASE), "discuss")
                fixes.add("'discuss' không đi kèm giới từ 'about'")
            }
            if (Regex("\\byesterday i go\\b", RegexOption.IGNORE_CASE).containsMatchIn(improved)) {
                improved = improved.replace(Regex("\\byesterday i go\\b", RegexOption.IGNORE_CASE), "Yesterday I went")
                fixes.add("Quá khứ 'yesterday' chia động từ 'go' -> 'went'")
            }
            if (!improved.endsWith('.') && !improved.endsWith('?') && !improved.endsWith('!')) {
                improved += "."
            }

            val nextQuestion = when (topic) {
                RoleplayTopic.DAILY_LIFE ->
                    "Sounds great! Would you like that iced or hot, and anything to eat on the side?"
                RoleplayTopic.WORK_MEETING ->
                    "Thanks for the clear update! Are there any blockers you need help resolving before Friday?"
                RoleplayTopic.JOB_INTERVIEW ->
                    "That's impressive experience. Could you share a challenging situation at work and how you solved it?"
                RoleplayTopic.TRAVEL_AIRPORT ->
                    "Perfect, you're all set with a window seat! Gate B12 boards in 30 minutes. Do you need directions to the lounge?"
            }

            val fixSummary = if (fixes.isEmpty()) {
                "Câu đúng cấu trúc cơ bản! Bạn có thể nối câu mềm mại hơn như gợi ý bên dưới."
            } else {
                fixes.joinToString("; ")
            }

            return EnglishRoleplayReply(
                aiReplyEn = nextQuestion,
                grammarFix = fixSummary,
                naturalSuggestion = improved
            )
        }

        private fun estimatePhoneticHint(word: String): String {
            val clean = word.lowercase().replace(Regex("[^a-z\\s]"), "").trim()
            return if (clean.isEmpty()) "/.../" else "/$clean/"
        }

        private val BUILTIN_IPA_DICTIONARY: Map<String, Triple<String, String, String>> = mapOf(
            "schedule" to Triple("/ˈʃed.juːl/", "Lịch trình, sắp xếp lịch", "Let's schedule a quick call tomorrow morning."),
            "colleague" to Triple("/ˈkɒl.iːɡ/", "Đồng nghiệp", "My colleagues are super supportive on this project."),
            "opportunity" to Triple("/ˌɒp.əˈtjuː.nə.ti/", "Cơ hội", "Thank you for giving me this great opportunity."),
            "deadline" to Triple("/ˈded.laɪn/", "Hạn chót hoàn thành", "We managed to finish the report before the deadline."),
            "negotiate" to Triple("/nɪˈɡəʊ.ʃi.eɪt/", "Đàm phán, thương lượng", "We need to negotiate a fair timeline with the client."),
            "itinerary" to Triple("/aɪˈtɪn.ər.ər.i/", "Lịch trình chuyến đi", "I'll send you our flight itinerary tonight."),
            "collaborate" to Triple("/kəˈlæb.ə.reɪt/", "Hợp tác làm việc", "Our teams collaborate closely every day."),
            "priority" to Triple("/praɪˈɒr.ə.ti/", "Sự ưu tiên hàng đầu", "Safety and privacy are always our top priorities."),
            "feedback" to Triple("/ˈfiːd.bæk/", "Ý kiến phản hồi, góp ý", "Could you give me some honest feedback on my draft?"),
            "fluent" to Triple("/ˈfluː.ənt/", "Trôi chảy, lưu loát", "She became fluent in English by practicing every evening."),
            "pronunciation" to Triple("/prəˌnʌn.siˈeɪ.ʃən/", "Cách phát âm", "Listening carefully improves your pronunciation quickly."),
            "convenient" to Triple("/kənˈviː.ni.ənt/", "Thuận tiện, tiện lợi", "What time would be most convenient for you?"),
            "confirm" to Triple("/kənˈfɜːm/", "Xác nhận lại", "Just calling to confirm our appointment at 7 PM."),
            "appreciate" to Triple("/əˈpriː.ʃi.eɪt/", "Trân trọng, cảm kích", "I really appreciate your help today!"),
            "follow up" to Triple("/ˈfɒl.əʊ ʌp/", "Theo dõi tiếp, nhắc lại", "Let's follow up on this issue after the meeting."),
            "catch up" to Triple("/kætʃ ʌp/", "Hàn huyên, cập nhật tình hình", "Let's grab a coffee and catch up this weekend!"),
            "figure out" to Triple("/ˈfɪɡ.ər aʊt/", "Tìm ra cách giải quyết", "We'll figure out the best solution together."),
            "on the way" to Triple("/ɒn ðə weɪ/", "Đang trên đường tới", "I'm on the way, I'll be there in ten minutes!")
        )

        val DEFAULT_SEED_VOCAB: List<VocabCardEntity> = BUILTIN_IPA_DICTIONARY.entries.map { (word, triple) ->
            VocabCardEntity(
                wordOrPhrase = word.replaceFirstChar { it.uppercase() },
                ipa = triple.first,
                meaningVi = triple.second,
                exampleEn = triple.third,
                sourceTag = "Giao tiếp cốt lõi"
            )
        }
    }
}
