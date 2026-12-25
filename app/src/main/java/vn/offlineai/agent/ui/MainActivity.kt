package vn.offlineai.agent.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import vn.offlineai.agent.core.AgentLogBus
import vn.offlineai.agent.service.AgentMonitorService
import vn.offlineai.agent.ui.theme.OfflineAgentTheme

/**
 * Activity chính điều phối cấp quyền nhanh, chọn Model từ `Documents/Models/`
 * và Export/Import cấu hình `.json`.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AgentViewModel by viewModels()

    // Bộ chọn tệp Model mở thẳng vào thư mục Documents/Models/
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

    // Xuất cấu hình ra file .json
    private val exportConfigLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportConfigToUri(this, uri)
        }
    }

    // Nhập cấu hình từ file .json
    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importConfigFromUri(this, uri)
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && viewModel.settings.value.persistentNotificationEnabled) {
            AgentMonitorService.start(this)
        }
        viewModel.refreshSystemStatus(this)
    }

    private val runtimePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.refreshSystemStatus(this)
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
                    onRequestCallPhonePermission = {
                        runtimePermLauncher.launch(Manifest.permission.CALL_PHONE)
                    },
                    onRequestSendSmsPermission = {
                        runtimePermLauncher.launch(Manifest.permission.SEND_SMS)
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
            AgentLogBus.error("Settings", "Không mở được cài đặt Notification Access: ${err.message}")
        }
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure { err ->
            AgentLogBus.error("Settings", "Không mở được cài đặt Accessibility: ${err.message}")
        }
    }

    private fun openExactAlarmSettings() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val intent = Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }.onFailure { err ->
            AgentLogBus.error("Settings", "Không mở được cài đặt Alarms & Reminders: ${err.message}")
        }
    }
}
