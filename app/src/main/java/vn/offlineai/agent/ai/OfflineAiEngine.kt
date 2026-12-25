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

/**
 * Trạng thái nạp model của AI Engine.
 */
data class AiEngineState(
    val isLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val isGenerating: Boolean = false,
    val loadedModelName: String = "Chưa nạp model (Đang dùng Rule Engine Offline)",
    val loadedModelPath: String = "",
    val statusMessage: String = "Sẵn sàng (Offline 100%)"
)

/**
 * Bộ não AI Offline chạy hoàn toàn trên điện thoại bằng MediaPipe LLM Inference API.
 *
 * Tính năng cốt lõi:
 * 1. Nạp trực tiếp model lượng tử hóa nhẹ (`.task`, `.bin`, `.litertlm`) từ `Documents/Models/`.
 * 2. Bộ lọc bảo vệ Pin & Nhiệt độ: tự động tạm ngưng chạy model AI nặng khi pin < 15% hoặc
 *    máy quá nóng (>= 41°C / Thermal SEVERE), chuyển mượt sang xử lý theo luật/mẫu có sẵn.
 * 3. Hỗ trợ Rule-based trước, AI sau để tiết kiệm pin, tóm tắt nhóm chat dài, và viết lại
 *    câu chữ lịch hẹn tự nhiên hơn trước giờ gửi 15 giây (`aiRewrite`).
 */
class OfflineAiEngine(context: Context) {

    private val appContext: Context = context.applicationContext
    private val inferenceMutex = Mutex()
    private val abortRequested = AtomicBoolean(false)

    @Volatile
    private var llmInference: LlmInference? = null

    private val _state = MutableStateFlow(AiEngineState())
    val state: StateFlow<AiEngineState> = _state.asStateFlow()

    /**
     * Quét danh sách các file model khả dụng trong `Documents/Models/` và `filesDir/models/`.
     */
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

    /**
     * Nhập file model từ trình chọn tệp SAF vào bộ nhớ ứng dụng để tương thích Scoped Storage Android 11-16.
     */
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

    /**
     * Nạp file model lượng tử hóa vào MediaPipe [LlmInference].
     */
    suspend fun loadModel(modelPath: String): Result<Unit> = withContext(Dispatchers.Default) {
        inferenceMutex.withLock {
            runCatching {
                abortRequested.set(false)
                val file = File(modelPath)
                require(file.exists() && file.isFile) {
                    "Không tìm thấy file model tại: $modelPath"
                }
                require(file.canRead()) {
                    "Không có quyền đọc file: $modelPath (Hãy dùng nút 'Chọn file Model' để cấp quyền SAF)."
                }

                if (file.extension.equals("gguf", ignoreCase = true)) {
                    throw IllegalArgumentException(
                        "File '${file.name}' có định dạng .gguf (llama.cpp). Engine MediaPipe yêu cầu định dạng .task / .bin / .litertlm (ví dụ Gemma 2B/3B INT4)."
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

    /**
     * Kiểm tra bộ lọc bảo vệ Pin (< 15%) và Nhiệt độ trước khi chạy tác vụ AI nặng.
     * @return Lý do tạm ngưng nếu không an toàn, hoặc `null` nếu đủ điều kiện chạy LLM.
     */
    private fun checkBatteryThermalBypass(guardEnabled: Boolean): String? {
        if (!guardEnabled) return null
        val health = DeviceHealthMonitor.readSnapshot(appContext)
        return health.heavyAiBypassReason
    }

    /**
     * Sinh câu trả lời tự động theo chiến lược:
     * 1. Rule-based trước (nếu `ruleFirstEnabled = true` và tin nhắn khớp mẫu đơn giản).
     * 2. Kiểm tra bảo vệ Pin/Nhiệt (`batteryThermalGuardEnabled`): nếu pin < 15% hoặc nóng máy -> trả về mẫu Rule.
     * 3. Gọi MediaPipe LLM offline để hiểu ngữ cảnh sâu khi cần thiết.
     */
    suspend fun generateAutoReply(
        systemPrompt: String,
        appLabel: String,
        sender: String,
        incomingMessage: String,
        ruleFirstEnabled: Boolean = true,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        if (abortRequested.get()) return@withContext ""

        // BƯỚC 1: Rule-based trước, AI sau (tiết kiệm pin cho các câu chào/hỏi nhanh phổ biến)
        if (ruleFirstEnabled) {
            val quickRuleReply = matchSimpleRuleReply(incomingMessage, systemPrompt)
            if (quickRuleReply != null) {
                AgentLogBus.info(
                    "RuleEngine",
                    "Xử lý nhanh bằng Rule-based (tiết kiệm pin, không cần gọi LLM)."
                )
                return@withContext quickRuleReply
            }
        }

        // BƯỚC 2: Bộ lọc bảo vệ Pin (< 15%) & Nhiệt độ
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        if (bypassReason != null) {
            AgentLogBus.security(
                "ThermalGuard",
                "Tạm ngưng chạy model AI nặng do [$bypassReason] -> chuyển về trả lời theo mẫu có sẵn."
            )
            return@withContext buildRuleFallbackReply(systemPrompt)
        }

        // BƯỚC 3: Gọi Offline LLM khi đã nạp model
        val activeEngine = llmInference
        if (activeEngine == null) {
            AgentLogBus.info(
                "OfflineAI",
                "Model LLM chưa nạp -> sử dụng phản hồi quy tắc Offline."
            )
            return@withContext buildRuleFallbackReply(systemPrompt)
        }

        val formattedPrompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Bạn là trợ lý trả lời tin nhắn tự động trên điện thoại của người dùng.")
            appendLine("Quy tắc bắt buộc: $systemPrompt")
            appendLine("Chỉ trả về ĐÚNG nội dung câu trả lời gửi cho người nhắn, không giải thích thêm, không dùng ngoặc kép.")
            appendLine("Ứng dụng: $appLabel")
            appendLine("Người gửi: $sender")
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
     * Tóm tắt cụm thông báo dài từ nhóm chat để người dùng nắm nhanh nội dung chính.
     */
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
            return@withContext "Nhóm '$groupTitle' (${messages.size} tin mới): ${combined.take(160)}..."
        }

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Hãy tóm tắt ngắn gọn dưới 25 từ bằng tiếng Việt nội dung chính của các tin nhắn nhóm '$groupTitle' sau:")
            messages.takeLast(8).forEach { appendLine("- $it") }
            append("<end_of_turn>\n<start_of_turn>model\n")
        }
        runInferencePrompt(activeEngine, prompt, temperature = 0.3f)
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(180)
            ?: "Nhóm '$groupTitle' (${messages.size} tin mới): ${combined.take(160)}..."
    }

    /**
     * Viết lại nội dung tin nhắn hẹn giờ tự nhiên, lịch sự hơn trước giờ gửi 15 giây (`aiRewrite = true`).
     */
    suspend fun rewriteScheduledMessage(
        originalMessage: String,
        targetNameOrPhone: String,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        if (originalMessage.isBlank() || abortRequested.get()) return@withContext originalMessage

        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        if (bypassReason != null) {
            AgentLogBus.security(
                "ThermalGuard",
                "Bỏ qua AI viết lại tin nhắn hẹn giờ do [$bypassReason] -> giữ nguyên nội dung gốc."
            )
            return@withContext originalMessage
        }

        val activeEngine = llmInference ?: return@withContext originalMessage

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Hãy viết lại tin nhắn sau cho tự nhiên, lịch sự bằng tiếng Việt nhưng giữ nguyên 100% ý chính và thông tin quan trọng.")
            appendLine("Chỉ trả về đúng câu tin nhắn đã viết lại, không thêm lời giải thích.")
            appendLine("Người nhận: $targetNameOrPhone")
            appendLine("Tin nhắn gốc: $originalMessage")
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
     * Sinh lệnh điều khiển giao diện ở định dạng JSON chuẩn cho [vn.offlineai.agent.service.AgentAccessibilityService].
     */
    suspend fun generateAccessibilityCommandJson(
        userInstruction: String,
        screenSummary: String,
        batteryThermalGuardEnabled: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        val bypassReason = checkBatteryThermalBypass(batteryThermalGuardEnabled)
        if (bypassReason != null) {
            AgentLogBus.security("ThermalGuard", "Tạm ngưng sinh lệnh AI do [$bypassReason].")
            return@withContext """{"action":"NONE","reason":"Tạm ngưng AI nặng do $bypassReason"}"""
        }

        val activeEngine = llmInference
            ?: return@withContext """{"action":"READ_SCREEN","reason":"Chưa nạp file model .task/.bin"}"""

        val prompt = buildString {
            appendLine("<start_of_turn>user")
            appendLine("Bạn là Android Accessibility AI Agent chạy offline.")
            appendLine("Chỉ xuất ra DUY NHẤT 1 đối tượng JSON hợp lệ:")
            appendLine("""- Mở app: {"action":"OPEN_APP","packageName":"com.zing.zalo"}""")
            appendLine("""- Bấm nút: {"action":"CLICK","text":"Gửi","viewId":"","contentDesc":""}""")
            appendLine("""- Nhập chữ: {"action":"SET_TEXT","text":"Xin chào","targetText":"Nhập tin nhắn"}""")
            appendLine("""- Vuốt: {"action":"SWIPE","startX":500,"startY":1400,"endX":500,"endY":400,"durationMs":350}""")
            appendLine("""- Phím hệ thống: {"action":"BACK"} hoặc {"action":"HOME"}""")
            appendLine("Cây giao diện đã nén:")
            appendLine(screenSummary.take(1500))
            appendLine("Yêu cầu: $userInstruction")
            append("<end_of_turn>\n<start_of_turn>model\n")
        }

        val raw = runInferencePrompt(activeEngine, prompt, temperature = 0.1f)
        extractFirstJsonObject(raw)
            ?: """{"action":"NONE","reason":"Model không trả về JSON hợp lệ"}"""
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
        private val SIMPLE_GREETING_TOKENS = setOf(
            "alo", "hi", "hello", "chào", "chao", "ê", "ơi", "oi", "ping",
            "bạn ơi", "ban oi", "anh ơi", "chị ơi", "em ơi", "đâu rồi", "rảnh không"
        )

        /**
         * Bộ lọc Rule-based xử lý nhanh các tin nhắn chào hỏi ngắn hoặc ping đơn giản
         * mà không cần đánh thức LLM (tiết kiệm pin đáng kể).
         * Trả về `null` nếu tin nhắn dài/có ngữ cảnh riêng cần LLM suy luận.
         */
        fun matchSimpleRuleReply(incomingMessage: String, systemPrompt: String): String? {
            val cleaned = incomingMessage.trim().lowercase()
                .trimEnd('?', '!', '.', ',')
            if (cleaned.isEmpty()) return null

            if (cleaned.length <= 18 && (cleaned in SIMPLE_GREETING_TOKENS ||
                    SIMPLE_GREETING_TOKENS.any { cleaned == it })
            ) {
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
