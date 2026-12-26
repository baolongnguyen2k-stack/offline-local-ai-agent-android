package vn.offlineai.agent.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.offlineai.agent.AgentApp
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.data.QuickNoteCategory
import vn.offlineai.agent.data.QuickNoteEntity
import kotlin.math.abs

/**
 * Dịch vụ Bong bóng nổi (Floating Bubble Overlay - tùy chọn):
 * - Chạm vào quả cầu AI nổi trên màn hình để mở bảng công cụ nhanh:
 *   1. Dịch nhanh & Lưu từ vựng Tiếng Anh vừa copy vào Flashcard IPA.
 *   2. Tóm tắt nhanh đoạn văn bản vừa copy lưu vào Ghi chú nhanh.
 *   3. Đọc & tóm tắt màn hình hiện tại (tự động từ chối nếu đang mở app Ngân hàng trong SafetyGuard).
 */
class FloatingBubbleService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var rootContainer: LinearLayout? = null
    private var panelContainer: LinearLayout? = null
    private var resultTextView: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            AgentLogBus.error("FloatingBubble", "Chưa có quyền Hiển thị trên ứng dụng khác (Overlay).")
            stopSelf()
            return
        }
        isRunning = true
        setupFloatingOverlay()
        AgentLogBus.info("FloatingBubble", "Đã bật Bong bóng nổi AI.")
    }

    override fun onDestroy() {
        isRunning = false
        runCatching {
            rootContainer?.let { windowManager?.removeView(it) }
        }
        rootContainer = null
        serviceScope.cancel()
        AgentLogBus.info("FloatingBubble", "Đã tắt Bong bóng nổi AI.")
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatingOverlay() {
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 360
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Quả cầu AI nổi (Emerald -> Cyan Gradient)
        val bubbleOrb = TextView(this).apply {
            text = "✦ AI"
            setTextColor(Color.parseColor("#032217"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            val sizePx = dp(52)
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#34D399"), Color.parseColor("#38BDF8"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#E0F2FE"))
            }
            elevation = dp(8).toFloat()
        }

        // Bảng mini mở rộng khi chạm vào bong bóng
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(250), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F20B1324"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#3338BDF8"))
            }
        }

        val titleTv = TextView(this).apply {
            text = "Offline AI Quick Tools"
            setTextColor(Color.parseColor("#6EE7B7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        panel.addView(titleTv)

        val outputTv = TextView(this).apply {
            text = "Chạm tính năng bên dưới để xử lý nhanh tại chỗ (100% Offline)."
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, dp(6), 0, dp(8))
        }
        resultTextView = outputTv
        panel.addView(outputTv)

        panel.addView(createActionButton("🇬🇧 Dịch & Lưu từ vựng Clipboard") {
            handleTranslateAndSaveClipboard()
        })
        panel.addView(createActionButton("📝 Tóm tắt đoạn văn vừa Copy") {
            handleSummarizeClipboard()
        })
        panel.addView(createActionButton("📱 Đọc nhanh màn hình hiện tại") {
            handleReadCurrentScreen()
        })
        panel.addView(createActionButton("✕ Đóng Bong bóng nổi", isDanger = true) {
            AgentApp.instance.configRepository.setFloatingBubbleEnabled(false)
            stopSelf()
        })

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        bubbleOrb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                else -> false
            }
        }

        container.addView(bubbleOrb)
        container.addView(panel)
        rootContainer = container
        panelContainer = panel

        runCatching {
            wm.addView(container, params)
        }.onFailure { err ->
            AgentLogBus.error("FloatingBubble", "Lỗi gắn cửa sổ nổi: ${err.message}")
            stopSelf()
        }
    }

    private fun createActionButton(
        label: String,
        isDanger: Boolean = false,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(if (isDanger) Color.parseColor("#FDA4AF") else Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(5)
            }
            background = GradientDrawable().apply {
                setColor(if (isDanger) Color.parseColor("#4D881337") else Color.parseColor("#FF17223B"))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun readClipboardText(): String {
        val cm = getSystemService(ClipboardManager::class.java) ?: return ""
        val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return ""
        return item.coerceToText(this)?.toString()?.trim().orEmpty()
    }

    private fun handleTranslateAndSaveClipboard() {
        val clip = readClipboardText()
        if (clip.isBlank()) {
            resultTextView?.text = "Clipboard đang trống (Android 10+ chỉ cho phép đọc clipboard khi ứng dụng mở hoặc vừa copy văn bản công khai)."
            return
        }
        resultTextView?.text = "Đang dịch & tra phiên âm IPA offline..."
        serviceScope.launch {
            val app = AgentApp.instance
            val card = app.englishCoachModule.captureAndSaveWordOrPhrase(clip)
            resultTextView?.text = "Đã lưu Flashcard:\n• ${card.wordOrPhrase} ${card.ipa}\n• Nghĩa: ${card.meaningVi}"
        }
    }

    private fun handleSummarizeClipboard() {
        val clip = readClipboardText()
        if (clip.isBlank()) {
            resultTextView?.text = "Chưa có văn bản trong Clipboard để tóm tắt."
            return
        }
        resultTextView?.text = "Đang tóm tắt offline..."
        serviceScope.launch {
            val app = AgentApp.instance
            val summary = app.aiEngine.quickSummarizeOrTranslate(
                sourceText = clip,
                translateToVietnamese = false,
                offlineLookupFallback = { it.take(150) },
                batteryThermalGuardEnabled = app.configRepository.settings.value.batteryThermalGuardEnabled
            )
            withContext(Dispatchers.IO) {
                app.database.quickNoteDao().insertNote(
                    QuickNoteEntity(
                        category = QuickNoteCategory.CLIPBOARD_NOTE,
                        extractedCodeOrTitle = clip.take(36),
                        carrierOrSource = "Bong bóng nổi • Clipboard",
                        rawSummary = summary.take(220)
                    )
                )
            }
            resultTextView?.text = summary.take(200)
        }
    }

    private fun handleReadCurrentScreen() {
        resultTextView?.text = "Đang đọc & nén màn hình hiện tại..."
        serviceScope.launch {
            val screenText = AgentAccessibilityService.readCurrentScreenSafe()
            val preview = screenText.lines().take(6).joinToString("\n")
            resultTextView?.text = preview.take(220)
            AgentLogBus.info("FloatingBubble", "Đọc nhanh màn hình:\n$preview")
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            runCatching {
                context.startService(Intent(context, FloatingBubbleService::class.java))
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FloatingBubbleService::class.java))
            }
        }
    }
}
