package vn.offlineai.agent.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.offlineai.agent.core.AgentConfigRepository
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.core.DeviceHealthMonitor
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

data class AiEngineState(
    val isLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val isGenerating: Boolean = false,
    val loadedModelName: String = "Chưa nạp model (Đang dùng Rule Engine Offline)",
    val loadedModelPath: String = "",
    val statusMessage: String = "Sẵn sàng (Offline 100%)"
)

/**
 * Kết quả hội thoại Tiếng Anh giao tiếp từ [OfflineAiEngine]:
 * gồm lời đáp theo tình huống (Roleplay), sửa lỗi ngữ pháp ngắn gọn và gợi ý diễn đạt tự nhiên.
 */
data class EnglishRoleplayReply(
    val aiReplyEn: String,
    val grammarFix: String,
    val naturalSuggestion: String
)

/**
 * Bộ não AI Offline chạy hoàn toàn trên điện thoại bằng MediaPipe LLM Inference API.
 */
class OfflineAiEngine(context: Context) {

    private val appContext: Context = context.applicationContext
    private val inferenceMutex = Mutex()
    private val abortRequested = AtomicBoolean(false)

    @Volatile
    private var llmInference: LlmInference? = null

    private val _state = MutableStateFlow(AiEngineState())
    val state: StateFlow<AiEngineState> = _state.asStateFlow()

    fun scanAvailableModelFiles(): List<File> {
        val supportedExtensions = setOf("task", "bin", "litertlm", "gguf")
        val found = LinkedHashMap<String, File>()

        val publicModelsDir = AgentConfigRepository.defaultModelsDirectory()
        runCatching {
            if (publicModelsDir.exists() && publicModelsDir.canRead()) {
                publicModelsDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.extension.lowercase() in supportedExtensions) {
                        found[file.absolutePath] = file
                    }
                }
            }
        }

        val internalModelsDir = File(appContext.filesDir, "models")
        runCatching {
            if (internalModelsDir.exists()) {
                internalModelsDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.extension.lowercase() in supportedExtensions) {
                        found[file.absolutePath] = file
                    }
                }
            }
        }

        return found.values.sortedBy { it.name.lowercase() }
    }

    suspend fun importModelFromUri(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = resolveFileName(uri) ?: "offline_model.task"
            val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
            val destFile = File(modelsDir, fileName)

            _state.value = _state.value.copy(
                isLoading = true,
                statusMessage = "Đang sao chép model '$fileName' vào bộ nhớ ứng dụng..."
            )
            AgentLogBus.info("OfflineAI", "Đang nhập file model '$fileName' để chạy offline...")

            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output, bufferSize = 256 * 1024)
                }
            } ?: error("Không thể mở luồng đọc từ tệp đã chọn.")

            _state.value = _state.value.copy(
                isLoading = false,
                statusMessage = "Đã nhập '$fileName' (${destFile.length() / (1024 * 1024)} MB)"
            )
            AgentLogBus.info("OfflineAI", "Đã sẵn sàng file model tại: ${destFile.absolutePath}")
            destFile
        }.onFailure { err ->
            _state.value = _state.value.copy(
                isLoading = false,
                statusMessage = "Lỗi nhập file model: ${err.message}"
            )
            AgentLogBus.error("OfflineAI", "Không thể nhập model từ URI: ${err.message}")
        }
    }

    suspend fun loadModel(modelPath: String): Result<Unit> = withContext(Dispatchers.Default) {
        inferenceMutex.withLock {
            runCatching {
                abortRequested.set(false)
                val file = File(modelPath)
                require(file.exists() && file.isFile) {
                    "Không tìm thấy file model tại: $modelPath"
                }
                require(file.canRead()) {
                    "Không có quyền đọc file: $modelPath (Hãy dùng nút 'Chọn file Model')."
                }

                if (file.extension.equals("gguf", ignoreCase = true)) {
                    throw IllegalArgumentException(
                        "File '${file.name}' có định dạng .gguf. Engine MediaPipe yêu cầu định dạng .task / .bin / .litertlm (ví dụ Gemma 2B/3B INT4)."
                    )
                }

                _state.value = _state.value.copy(
                    isLoading = true,
                    statusMessage = "Đang nạp model '${file.name}' vào RAM/GPU..."
                )
                AgentLogBus.info("OfflineAI", "Đang khởi tạo MediaPipe LlmInference từ: ${file.name}")

                closeModelInternal()

                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(file.absolutePath)
                    .setMaxTokens(512)
                    .build()

                llmInference = LlmInference.createFromOptions(appContext, options)

                _state.value = AiEngineState(
                    isLoaded = true,
                    isLoading = false,
                    isGenerating = false,
                    loadedModelName = file.name,
                    loadedModelPath = file.absolutePath,
                    statusMessage = "Đã nạp '${file.name}' (Offline 100%)"
                )
                AgentLogBus.action("OfflineAI", "Nạp thành công model offline: ${file.name}")
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    isLoaded = false,
                    isLoading = false,
                    statusMessage = "Chưa nạp được model: ${err.message}"
                )
                AgentLogBus.error("OfflineAI", "Lỗi nạp model MediaPipe: ${err.message}")
            }
        }
    }

    private fun checkBatteryThermalBypass(guardEnabled: Boolean): String? {
        if (!guardEnabled) return null
        val health = DeviceHealthMonitor.readSnapshot(appContext)
        return health.heavyAiBypassReason
    }

    suspend fun generateAutoReply(
        systemPrompt: String,
        appLabel: String,
        sender: String,
        incomingMessage: String,
        ruleFirstEnabled: Boolean = true,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        if (abortRequested.get()) return@withContext ""

        if (ruleFirstEnabled) {
            val quickRuleReply = matchSimpleRuleReply(incomingMessage, systemPrompt)
            if (quickRuleReply != null) {
                AgentLogBus.info("RuleEngine", "Xử lý nhanh bằng Rule-based (tiết kiệm pin).")
                return@withContext quickRuleReply
            }
        }

        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        if (bypassReason != null) {
            AgentLogBus.security(
                "ThermalGuard",
                "Tạm ngưng model AI nặng do [$bypassReason] -> trả lời theo mẫu có sẵn."
            )
            return@withContext buildRuleFallbackReply(systemPrompt)
        }

        val activeEngine = llmInference ?: return@withContext buildRuleFallbackReply(systemPrompt)

        val formattedPrompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Bạn là trợ lý trả lời tin nhắn tự động trên điện thoại.")
            appendLine("Quy tắc bắt buộc: $systemPrompt")
            appendLine("Chỉ trả về ĐÚNG nội dung câu trả lời gửi cho người nhắn, không giải thích thêm.")
            appendLine("Ứng dụng: $appLabel | Người gửi: $sender")
            appendLine("Tin nhắn đến: $incomingMessage")
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        runInferencePrompt(activeEngine, formattedPrompt, temperature = 0.4f)
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.removeSurrounding("\"")
            ?.take(220)
            ?.ifBlank { buildRuleFallbackReply(systemPrompt) }
            ?: buildRuleFallbackReply(systemPrompt)
    }

    /**
     * Tóm tắt thông báo dài thành 1–2 dòng cực ngắn (< 60 ký tự) chuẩn hóa cho đồng hồ Huawei Watch Fit SE.
     */
    suspend fun summarizeForWatchUnder60Chars(
        sender: String,
        longMessage: String,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        val compactRule = compressForWatchDeterministic(longMessage)
        val activeEngine = llmInference
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)

        if (activeEngine == null || bypassReason != null || longMessage.length <= 85) {
            return@withContext compactRule
        }

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Tóm tắt tin nhắn sau thành 1 câu tiếng Việt DƯỚI 55 KÝ TỰ để hiển thị trên đồng hồ thông minh.")
            appendLine("Chỉ xuất đúng nội dung tóm tắt, giữ lại giờ hẹn/mã số quan trọng:")
            appendLine("Người gửi: $sender | Tin: ${longMessage.take(350)}")
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        val llmOut = runInferencePrompt(activeEngine, prompt, temperature = 0.2f)
            .lineSequence()
            .map { it.trim().removeSurrounding("\"") }
            .firstOrNull { it.isNotEmpty() }

        if (llmOut.isNullOrBlank()) {
            compactRule
        } else {
            truncateUnder60Chars(llmOut)
        }
    }

    suspend fun summarizeGroupMessages(
        groupTitle: String,
        messages: List<String>,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        if (messages.isEmpty()) return@withContext ""
        val combined = messages.joinToString(" | ") { it.trim() }

        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        val activeEngine = llmInference
        if (bypassReason != null || activeEngine == null) {
            return@withContext "Nhóm '$groupTitle' (${messages.size} tin): ${combined.take(140)}..."
        }

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Tóm tắt ngắn gọn dưới 25 từ bằng tiếng Việt nội dung chính của nhóm '$groupTitle':")
            messages.takeLast(8).forEach { appendLine("- $it") }
            append("<end_of_turn>\n<start_of_turn>model\n")
        }
        runInferencePrompt(activeEngine, prompt, temperature = 0.3f)
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(180)
            ?: "Nhóm '$groupTitle' (${messages.size} tin): ${combined.take(140)}..."
    }

    suspend fun rewriteScheduledMessage(
        originalMessage: String,
        targetNameOrPhone: String,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        if (originalMessage.isBlank() || abortRequested.get()) return@withContext originalMessage
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        val activeEngine = llmInference
        if (bypassReason != null || activeEngine == null) return@withContext originalMessage

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Viết lại tin nhắn sau cho tự nhiên, lịch sự bằng tiếng Việt, giữ nguyên 100% ý chính. Chỉ xuất đúng câu tin nhắn:")
            appendLine("Người nhận: $targetNameOrPhone | Gốc: $originalMessage")
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        runInferencePrompt(activeEngine, prompt, temperature = 0.5f)
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.removeSurrounding("\"")
            ?.ifBlank { originalMessage }
            ?: originalMessage
    }

    /**
     * Luyện giao tiếp Tiếng Anh (Roleplay + Sửa lỗi ngữ pháp + Gợi ý câu tự nhiên).
     * Hoạt động mượt cả khi đã nạp LLM MediaPipe lẫn khi chạy Offline Grammar Coach tích hợp sẵn.
     */
    suspend fun chatEnglishRoleplay(
        topic: String,
        userEnglishText: String,
        fallbackCoach: (String, String) -> EnglishRoleplayReply,
        batteryThermalGuardEnabled: Boolean = true
    ): EnglishRoleplayReply = withContext(Dispatchers.Default) {
        val cleanInput = userEnglishText.trim()
        val activeEngine = llmInference
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)

        if (activeEngine == null || bypassReason != null) {
            return@withContext fallbackCoach(topic, cleanInput)
        }

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("You are a friendly English speaking coach in a roleplay about '$topic'.")
            appendLine("User said: \"$cleanInput\"")
            appendLine("Respond in EXACTLY 3 lines starting with these prefixes:")
            appendLine("REPLY: <your natural 1-2 sentence English response continuing the roleplay>")
            appendLine("FIX: <concise grammar check in Vietnamese/English, or 'Câu của bạn đúng ngữ pháp!'>")
            appendLine("NATURAL: <a more native-sounding English way to say the user's sentence>")
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        val raw = runInferencePrompt(activeEngine, prompt, temperature = 0.45f)
        if (raw.isBlank()) return@withContext fallbackCoach(topic, cleanInput)

        var replyLine = ""
        var fixLine = ""
        var naturalLine = ""
        raw.lines().forEach { line ->
            val t = line.trim()
            when {
                t.startsWith("REPLY:", ignoreCase = true) -> replyLine = t.substringAfter(':').trim()
                t.startsWith("FIX:", ignoreCase = true) -> fixLine = t.substringAfter(':').trim()
                t.startsWith("NATURAL:", ignoreCase = true) -> naturalLine = t.substringAfter(':').trim()
            }
        }

        if (replyLine.isBlank()) {
            val fb = fallbackCoach(topic, cleanInput)
            EnglishRoleplayReply(
                aiReplyEn = raw.lineSequence().firstOrNull { it.isNotBlank() }?.take(200) ?: fb.aiReplyEn,
                grammarFix = fixLine.ifBlank { fb.grammarFix },
                naturalSuggestion = naturalLine.ifBlank { fb.naturalSuggestion }
            )
        } else {
            EnglishRoleplayReply(
                aiReplyEn = replyLine,
                grammarFix = fixLine.ifBlank { "Câu diễn đạt rõ ý!" },
                naturalSuggestion = naturalLine.ifBlank { cleanInput }
            )
        }
    }

    /**
     * Tóm tắt hoặc dịch nhanh đoạn văn bản từ Bong bóng nổi (Floating Bubble).
     */
    suspend fun quickSummarizeOrTranslate(
        sourceText: String,
        translateToVietnamese: Boolean,
        offlineLookupFallback: (String) -> String,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) return@withContext "Clipboard hoặc màn hình hiện đang trống."

        val activeEngine = llmInference
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)

        if (activeEngine == null || bypassReason != null) {
            return@withContext if (translateToVietnamese) {
                offlineLookupFallback(cleaned)
            } else {
                "Tóm tắt nhanh (${cleaned.split(Regex("\\s+")).size} từ): ${cleaned.replace("\n", " ").take(160)}..."
            }
        }

        val instruction = if (translateToVietnamese) {
            "Dịch ngắn gọn đoạn văn/từ tiếng Anh sau sang tiếng Việt tự nhiên (kèm giải thích ngắn nếu là cụm từ):"
        } else {
            "Tóm tắt ý chính của đoạn văn sau dưới 35 từ bằng tiếng Việt:"
        }

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine(instruction)
            appendLine(cleaned.take(800))
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        runInferencePrompt(activeEngine, prompt, temperature = 0.3f)
            .ifBlank { offlineLookupFallback(cleaned) }
    }

    suspend fun generateAccessibilityCommandJson(
        userInstruction: String,
        screenSummary: String,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        if (bypassReason != null) {
            return@withContext """{"action":"IGNORE","reason":"Tạm ngưng AI nặng do $bypassReason"}"""
        }

        val activeEngine = llmInference
            ?: return@withContext """{"action":"WAIT","reason":"Chưa nạp file model .task/.bin"}"""

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Bạn là Android Accessibility AI Agent chạy offline. Chỉ xuất DUY NHẤT 1 JSON hợp lệ theo schema AgentCommand:")
            appendLine("""- Mở app: {"action":"OPEN_APP","target_pkg":"com.zing.zalo","reason":"Mở Zalo"}""")
            appendLine("""- Bấm node theo target_id: {"action":"CLICK","target_id":2,"reason":"Bấm nút Gửi"}""")
            appendLine("""- Nhập chữ: {"action":"TYPE_TEXT","target_id":1,"text":"Xin chào","require_confirm":true,"reason":"Nhập tin nhắn"}""")
            appendLine("""- Tóm tắt lên đồng hồ (<60 ký tự): {"action":"SUMMARIZE_HUD","text":"Họp lúc 19h30","priority":"HIGH"}""")
            appendLine("""- Điều hướng: {"action":"SCROLL"}, {"action":"BACK"}, {"action":"HOME"}, {"action":"WAIT"}, {"action":"DONE"}""")
            appendLine("Cây giao diện đã nén (mỗi phần tử có #id):")
            appendLine(screenSummary.take(1500))
            appendLine("Yêu cầu: $userInstruction")
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        val raw = runInferencePrompt(activeEngine, prompt, temperature = 0.1f)
        extractFirstJsonObject(raw)
            ?: """{"action":"IGNORE","reason":"Model không trả về JSON hợp lệ"}"""
    }

    private suspend fun runInferencePrompt(
        engine: LlmInference,
        prompt: String,
        temperature: Float
    ): String = inferenceMutex.withLock {
        if (abortRequested.get()) return@withLock ""

        _state.value = _state.value.copy(
            isGenerating = true,
            statusMessage = "Đang suy luận AI trên thiết bị..."
        )

        var session: LlmInferenceSession? = null
        try {
            val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(temperature)
                .setTopK(40)
                .build()
            session = LlmInferenceSession.createFromOptions(engine, sessionOptions)
            session.addQueryChunk(prompt)
            val result = session.generateResponse()
            if (abortRequested.get()) "" else (result ?: "").trim()
        } catch (e: Exception) {
            AgentLogBus.error("OfflineAI", "Lỗi suy luận MediaPipe: ${e.message}")
            ""
        } finally {
            runCatching { session?.close() }
            _state.value = _state.value.copy(
                isGenerating = false,
                statusMessage = if (_state.value.isLoaded) {
                    "Đã nạp '${_state.value.loadedModelName}' (Offline 100%)"
                } else {
                    "Sẵn sàng (Offline 100%)"
                }
            )
        }
    }

    fun cancelAll() {
        abortRequested.set(true)
        AgentLogBus.security("OfflineAI", "Đã phát tín hiệu hủy tiến trình AI theo lệnh Kill Switch.")
    }

    fun resetAbortFlag() {
        abortRequested.set(false)
    }

    suspend fun unloadModel() = withContext(Dispatchers.Default) {
        inferenceMutex.withLock {
            closeModelInternal()
            _state.value = AiEngineState()
            AgentLogBus.info("OfflineAI", "Đã giải phóng model AI khỏi bộ nhớ RAM.")
        }
    }

    private fun closeModelInternal() {
        runCatching { llmInference?.close() }
        llmInference = null
    }

    private fun resolveFileName(uri: Uri): String? {
        if (uri.scheme == "content") {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    return cursor.getString(nameIndex)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        const val WATCH_MAX_CHARS = 58

        private val SIMPLE_GREETING_TOKENS = setOf(
            "alo", "hi", "hello", "chào", "chao", "ê", "ơi", "oi", "ping",
            "bạn ơi", "ban oi", "anh ơi", "chị ơi", "em ơi", "đâu rồi", "rảnh không"
        )

        fun matchSimpleRuleReply(incomingMessage: String, systemPrompt: String): String? {
            val cleaned = incomingMessage.trim().lowercase().trimEnd('?', '!', '.', ',')
            if (cleaned.isEmpty()) return null
            if (cleaned.length <= 18 && cleaned in SIMPLE_GREETING_TOKENS) {
                return buildRuleFallbackReply(systemPrompt)
            }
            return null
        }

        fun buildRuleFallbackReply(systemPrompt: String): String {
            val hint = systemPrompt.trim()
            return when {
                hint.contains("chạy xe", ignoreCase = true) ->
                    "Mình đang chạy xe ngoài đường nên chưa tiện xem máy, lát nữa mình nhắn lại nhé!"
                hint.contains("họp", ignoreCase = true) ->
                    "Hiện mình đang trong cuộc họp, mình sẽ nhắn lại ngay khi họp xong nhé!"
                else ->
                    "Hiện mình đang bận chút việc, mình sẽ phản hồi lại ngay khi rảnh nhé!"
            }
        }

        /**
         * Rút gọn thông báo dài thành chuỗi chuẩn hóa dưới 60 ký tự cho Huawei Watch Fit SE.
         */
        fun compressForWatchDeterministic(rawMessage: String): String {
            val oneLine = rawMessage
                .replace(Regex("\\s+"), " ")
                .trim()
            return truncateUnder60Chars(oneLine)
        }

        fun truncateUnder60Chars(text: String): String {
            val clean = text.replace(Regex("\\s+"), " ").trim()
            return if (clean.length <= WATCH_MAX_CHARS) {
                clean
            } else {
                clean.take(WATCH_MAX_CHARS - 1).trimEnd() + "…"
            }
        }

        fun extractFirstJsonObject(rawText: String): String? {
            val start = rawText.indexOf('{')
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until rawText.length) {
                val ch = rawText[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (ch == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (ch == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    if (ch == '{') depth++
                    else if (ch == '}') {
                        depth--
                        if (depth == 0) {
                            return rawText.substring(start, i + 1)
                        }
                    }
                }
            }
            return null
        }
    }
}
