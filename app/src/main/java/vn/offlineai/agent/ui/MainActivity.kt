package vn.offlineai.agent.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.service.AgentMonitorService
import vn.offlineai.agent.ui.theme.OfflineAgentTheme

/**
 * Activity chính điều phối giao diện 5 Tab, cấp quyền hệ thống nhanh,
 * nhận dạng giọng nói luyện phát âm Tiếng Anh và Export/Import `.json`.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AgentViewModel by viewModels()
    private var pendingPronunciationTarget: String = ""

    private val pickModelLauncher = registerForActivityResult(
        object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>): Intent {
                val intent = super.createIntent(context, input)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val initialUri = Uri.parse(
                        "content://com.android.externalstorage.documents/document/primary%3ADocuments%2FModels"
                    )
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
                }
                return intent
            }
        }
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.onModelUriPicked(uri)
        }
    }

    private val exportConfigLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportConfigToUri(this, uri)
    }

    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importConfigFromUri(this, uri)
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && viewModel.settings.value.persistentNotificationEnabled) {
            AgentMonitorService.start(this)
        }
        viewModel.refreshSystemStatus(this)
    }

    private val multiPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.refreshSystemStatus(this)
    }

    private val micPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus(this)
        if (granted && pendingPronunciationTarget.isNotBlank()) {
            launchSpeechRecognizerIntent(pendingPronunciationTarget)
        }
    }

    private val speechRecognizerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                viewModel.onSpeechRecognizedForPronunciation(pendingPronunciationTarget, spoken)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ensurePersistentMonitorStartedIfPermitted()

        setContent {
            OfflineAgentTheme {
                AgentDashboardScreen(
                    viewModel = viewModel,
                    onOpenNotificationSettings = ::openNotificationListenerSettings,
                    onOpenAccessibilitySettings = ::openAccessibilitySettings,
                    onRequestExactAlarmSettings = ::openExactAlarmSettings,
                    onOpenOverlaySettings = ::openOverlaySettings,
                    onOpenAppInfoSettings = ::openAppInfoSettings,
                    onRequestCallPhonePermission = {
                        multiPermLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
                    },
                    onRequestSmsPermissions = {
                        multiPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.SEND_SMS,
                                Manifest.permission.RECEIVE_SMS
                            )
                        )
                    },
                    onRequestMicPermissionAndListen = { targetSentence ->
                        pendingPronunciationTarget = targetSentence
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            launchSpeechRecognizerIntent(targetSentence)
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onPickModelFile = {
                        runCatching { pickModelLauncher.launch(arrayOf("*/*")) }
                            .onFailure { AgentLogBus.error("ModelPicker", "Lỗi mở trình chọn file: ${it.message}") }
                    },
                    onExportConfigJson = {
                        runCatching { exportConfigLauncher.launch("offline_ai_agent_config.json") }
                            .onFailure { AgentLogBus.error("Export", "Lỗi mở hộp thoại lưu .json: ${it.message}") }
                    },
                    onImportConfigJson = {
                        runCatching { importConfigLauncher.launch(arrayOf("application/json", "*/*")) }
                            .onFailure { AgentLogBus.error("Import", "Lỗi mở hộp thoại đọc .json: ${it.message}") }
                    },
                    onTogglePersistentMonitor = { enabled ->
                        if (enabled) {
                            requestNotificationPermAndStartMonitor()
                        } else {
                            viewModel.setPersistentNotification(this, false)
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatus(this)
    }

    private fun launchSpeechRecognizerIntent(targetSentence: String) {
        val accent = viewModel.settings.value.englishAccent
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, accent)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Đọc câu mẫu:\n\"$targetSentence\"")
        }
        runCatching {
            speechRecognizerLauncher.launch(intent)
        }.onFailure {
            Toast.makeText(this, "Thiết bị chưa cài gói nhận dạng giọng nói hệ thống.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun ensurePersistentMonitorStartedIfPermitted() {
        if (!viewModel.settings.value.persistentNotificationEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                AgentMonitorService.start(this)
            } else {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            AgentMonitorService.start(this)
        }
    }

    private fun requestNotificationPermAndStartMonitor() {
        viewModel.setPersistentNotification(this, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openNotificationListenerSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.onFailure { err ->
            AgentLogBus.error("Settings", "Lỗi mở cài đặt Notification Access: ${err.message}")
        }
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure { err ->
            AgentLogBus.error("Settings", "Lỗi mở cài đặt Accessibility: ${err.message}")
        }
    }

    private fun openExactAlarmSettings() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }.onFailure { err ->
            AgentLogBus.error("Settings", "Lỗi mở cài đặt Alarms & Reminders: ${err.message}")
        }
    }

    private fun openOverlaySettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }.onFailure { err ->
            AgentLogBus.error("Settings", "Lỗi mở cài đặt Overlay Bong bóng nổi: ${err.message}")
        }
    }

    private fun openAppInfoSettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }
}
