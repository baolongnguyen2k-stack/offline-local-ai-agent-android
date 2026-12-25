package vn.offlineai.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.offlineai.agent.core.AgentConfigRepository
import vn.offlineai.agent.core.AgentSettings
import vn.offlineai.agent.core.LogEntry
import vn.offlineai.agent.core.LogLevel
import vn.offlineai.agent.security.SafetyGuard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentDashboardScreen(
    viewModel: AgentViewModel,
    onOpenNotificationSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestExactAlarmSettings: () -> Unit,
    onRequestCallPhonePermission: () -> Unit,
    onRequestSendSmsPermission: () -> Unit,
    onPickModelFile: () -> Unit,
    onExportConfigJson: () -> Unit,
    onImportConfigJson: () -> Unit,
    onTogglePersistentMonitor: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val deviceHealth by viewModel.deviceHealth.collectAsStateWithLifecycle()
    val discoveredModels by viewModel.discoveredModels.collectAsStateWithLifecycle()
    val scheduledTasks by viewModel.scheduledTasks.collectAsStateWithLifecycle()
    val taskHistory by viewModel.taskHistory.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Offline Local AI Agent",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        Text(
                            text = "100% Offline • Không Internet • Pin ${deviceHealth.batteryPercent}% (${"%.1f".format(deviceHealth.batteryTempCelsius)}°C)",
                            fontSize = 11.sp,
                            color = if (deviceHealth.heavyAiBypassReason == null)
                                MaterialTheme.colorScheme.primary
                            else Color(0xFFFBBF24)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                    label = { Text("Tổng quan", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Schedule, contentDescription = null) },
                    label = { Text("Lịch hẹn", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.SmartToy, contentDescription = null) },
                    label = { Text("Auto-Reply", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("An toàn", fontSize = 11.sp) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                0 -> OverviewTabContent(
                    settings = settings,
                    permissions = permissions,
                    logs = logs,
                    bypassWarning = deviceHealth.heavyAiBypassReason,
                    onTriggerKillSwitch = viewModel::triggerKillSwitch,
                    onResetKillSwitch = viewModel::resetKillSwitch,
                    onTogglePersistent = onTogglePersistentMonitor,
                    onSetDryRun = viewModel::setDryRun,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onRequestExactAlarmSettings = onRequestExactAlarmSettings,
                    onRequestCallPhonePermission = onRequestCallPhonePermission,
                    onRequestSendSmsPermission = onRequestSendSmsPermission,
                    onExecuteJson = viewModel::executeTestJsonCommand,
                    onClearLogs = viewModel::clearLogs
                )

                1 -> ScheduleTabContent(
                    tasks = scheduledTasks,
                    history = taskHistory,
                    onSaveTask = { viewModel.saveScheduledTask(it) },
                    onToggleTask = viewModel::toggleScheduledTask,
                    onDeleteTask = viewModel::deleteScheduledTask,
                    onRunNow = viewModel::runScheduledTaskNow,
                    onClearHistory = viewModel::clearTaskHistory
                )

                2 -> AutoReplyAiTabContent(
                    settings = settings,
                    aiState = aiState,
                    discoveredModels = discoveredModels,
                    onPickModelFile = onPickModelFile,
                    onScanModels = viewModel::scanModelsDirectory,
                    onLoadModelPath = viewModel::selectAndLoadModel,
                    onUnloadModel = viewModel::unloadModel,
                    onSetAutoReply = viewModel::setAutoReply,
                    onSetRuleFirst = viewModel::setRuleFirst,
                    onSetGroupSummary = viewModel::setGroupSummary,
                    onSetHumanApproval = viewModel::setHumanApproval,
                    onSetBatteryThermalGuard = viewModel::setBatteryThermalGuard,
                    onSetCooldownSeconds = viewModel::setCooldownSeconds,
                    onSetAppAutoReply = viewModel::setAppAutoReply,
                    onSaveSystemPrompt = viewModel::saveSystemPrompt,
                    onSimulateZalo = {
                        viewModel.simulateNotification(
                            context = context,
                            packageName = "com.zing.zalo",
                            sender = "Nguyễn Văn A",
                            text = "Chiều nay mấy giờ họp dự án vậy bạn ơi?"
                        )
                    }
                )

                3 -> SafetyAndSettingsTabContent(
                    settings = settings,
                    onAddBlockedPkg = viewModel::addBlockedPackage,
                    onRemoveBlockedPkg = viewModel::removeBlockedPackage,
                    onExportConfigJson = onExportConfigJson,
                    onImportConfigJson = onImportConfigJson,
                    onSetAutoClean7Days = viewModel::setAutoCleanLogs7Days,
                    onCleanOldLogsNow = viewModel::cleanOldLogs7DaysNow
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewTabContent(
    settings: AgentSettings,
    permissions: PermissionStatus,
    logs: List<LogEntry>,
    bypassWarning: String?,
    onTriggerKillSwitch: () -> Unit,
    onResetKillSwitch: () -> Unit,
    onTogglePersistent: (Boolean) -> Unit,
    onSetDryRun: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestExactAlarmSettings: () -> Unit,
    onRequestCallPhonePermission: () -> Unit,
    onRequestSendSmsPermission: () -> Unit,
    onExecuteJson: (String) -> Unit,
    onClearLogs: () -> Unit
) {
    var jsonCommandDraft by rememberSaveable {
        mutableStateOf("""{"action":"OPEN_APP","packageName":"com.zing.zalo"}""")
    }

    // Cảnh báo Pin/Nhiệt nếu đang tạm ngưng AI nặng
    if (bypassWarning != null && settings.batteryThermalGuardEnabled) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF451A03)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.BatteryAlert, contentDescription = null, tint = Color(0xFFFBBF24))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Bảo vệ Pin/Nhiệt đang kích hoạt ($bypassWarning): Tự chuyển sang xử lý theo luật/mẫu có sẵn.",
                    fontSize = 12.sp,
                    color = Color(0xFFFDE68A)
                )
            }
        }
    }

    // Khối Kill Switch & DRY_RUN
    KillSwitchAndDryRunCard(
        settings = settings,
        onTriggerKillSwitch = onTriggerKillSwitch,
        onResetKillSwitch = onResetKillSwitch,
        onTogglePersistent = onTogglePersistent,
        onSetDryRun = onSetDryRun
    )

    // Khối cấp quyền nhanh (5 quyền cốt lõi)
    SectionCard(
        title = "Cấp quyền hệ thống nhanh",
        subtitle = "Cấp đủ các quyền tương ứng với tính năng bạn muốn tự động hóa."
    ) {
        PermissionRow(
            label = "1. Notification Access (Đọc & Trả lời ngầm)",
            granted = permissions.notificationAccessGranted,
            onClick = onOpenNotificationSettings
        )
        Spacer(modifier = Modifier.height(6.dp))
        PermissionRow(
            label = "2. Accessibility Service (Điều khiển tự động)",
            granted = permissions.accessibilityAccessGranted,
            onClick = onOpenAccessibilitySettings
        )
        Spacer(modifier = Modifier.height(6.dp))
        PermissionRow(
            label = "3. Alarms & Reminders (Hẹn giờ chính xác)",
            granted = permissions.exactAlarmGranted,
            onClick = onRequestExactAlarmSettings
        )
        Spacer(modifier = Modifier.height(6.dp))
        PermissionRow(
            label = "4. Quyền Gọi điện SIM (CALL_PHONE)",
            granted = permissions.callPhoneGranted,
            onClick = onRequestCallPhonePermission
        )
        Spacer(modifier = Modifier.height(6.dp))
        PermissionRow(
            label = "5. Quyền Gửi tin nhắn SMS (SEND_SMS)",
            granted = permissions.sendSmsGranted,
            onClick = onRequestSendSmsPermission
        )
    }

    // Khối kiểm thử nhanh Accessibility & SafetyGuard
    SectionCard(
        title = "Kiểm thử lệnh JSON Accessibility",
        subtitle = "Giới hạn an toàn: Timeout tối đa 15 giây & tối đa 8 bước."
    ) {
        OutlinedTextField(
            value = jsonCommandDraft,
            onValueChange = { jsonCommandDraft = it },
            label = { Text("Lệnh JSON") },
            minLines = 2,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(onClick = { onExecuteJson(jsonCommandDraft) }) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Chạy lệnh JSON", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = {
                    val momoTest = """{"action":"OPEN_APP","packageName":"com.mservice.momotransfer"}"""
                    jsonCommandDraft = momoTest
                    onExecuteJson(momoTest)
                }
            ) {
                Text("Test SafetyGuard (Thử mở MoMo)", fontSize = 12.sp)
            }
        }
    }

    // Khung xem Log trực tiếp
    SectionCard(
        title = "Nhật ký hoạt động trực tiếp (Live Logs)",
        subtitle = "Lưu bền vững trên SQLite • Hiển thị tức thời DRY_RUN, AI và SafetyGuard."
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Đang hiển thị: ${logs.size} dòng",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onClearLogs) {
                Text("Xóa Log", fontSize = 12.sp)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF050811))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            if (logs.isEmpty()) {
                Text(
                    text = "Chưa có log nào.",
                    fontSize = 12.sp,
                    color = Color(0xFF64748B),
                    fontFamily = FontFamily.Monospace
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(logs, key = { it.id }) { entry ->
                        LogLineItem(entry)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoReplyAiTabContent(
    settings: AgentSettings,
    aiState: vn.offlineai.agent.ai.AiEngineState,
    discoveredModels: List<java.io.File>,
    onPickModelFile: () -> Unit,
    onScanModels: () -> Unit,
    onLoadModelPath: (String) -> Unit,
    onUnloadModel: () -> Unit,
    onSetAutoReply: (Boolean) -> Unit,
    onSetRuleFirst: (Boolean) -> Unit,
    onSetGroupSummary: (Boolean) -> Unit,
    onSetHumanApproval: (Boolean) -> Unit,
    onSetBatteryThermalGuard: (Boolean) -> Unit,
    onSetCooldownSeconds: (Int) -> Unit,
    onSetAppAutoReply: (String, Boolean) -> Unit,
    onSaveSystemPrompt: (String) -> Unit,
    onSimulateZalo: () -> Unit
) {
    var manualModelPath by rememberSaveable(settings.selectedModelPath) {
        mutableStateOf(
            settings.selectedModelPath.ifBlank {
                "${AgentConfigRepository.defaultModelsDirectory().absolutePath}/gemma-2b-it-gpu-int4.bin"
            }
        )
    }
    var promptDraft by rememberSaveable(settings.systemPrompt) {
        mutableStateOf(settings.systemPrompt)
    }
    var cooldownDraft by rememberSaveable(settings.cooldownSeconds) {
        mutableStateOf(settings.cooldownSeconds.toString())
    }

    // 1. Model Offline MediaPipe
    SectionCard(
        title = "Bộ não AI Offline (MediaPipe LLM)",
        subtitle = "Thư mục chuẩn: ${AgentConfigRepository.defaultModelsDirectory().absolutePath}"
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Memory,
                contentDescription = null,
                tint = if (aiState.isLoaded) MaterialTheme.colorScheme.primary else Color(0xFFF59E0B)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(aiState.loadedModelName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(
                    aiState.statusMessage,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (aiState.isLoading || aiState.isGenerating) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onPickModelFile, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Chọn file Model", fontSize = 13.sp)
            }
            OutlinedButton(onClick = onScanModels) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Quét thư mục", fontSize = 13.sp)
            }
        }

        if (discoveredModels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Model phát hiện trong máy (chạm để nạp):",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            discoveredModels.forEach { file ->
                val sizeMb = file.length() / (1024 * 1024)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable {
                            manualModelPath = file.absolutePath
                            onLoadModelPath(file.absolutePath)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${file.name} (${sizeMb} MB)",
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                        fontFamily = FontFamily.Monospace
                    )
                    Text("Nạp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = manualModelPath,
            onValueChange = { manualModelPath = it },
            label = { Text("Đường dẫn file Model (.task / .bin)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onLoadModelPath(manualModelPath) },
                enabled = !aiState.isLoading
            ) {
                Text("Nạp theo đường dẫn", fontSize = 12.sp)
            }
            if (aiState.isLoaded) {
                TextButton(onClick = onUnloadModel) {
                    Text("Giải phóng RAM", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        ToggleOptionRow(
            title = "Bảo vệ Pin (< 15%) & Nhiệt độ (>= 41°C)",
            subtitle = "Tự động ngưng chạy model AI nặng và chuyển sang xử lý theo mẫu khi pin yếu/nóng máy.",
            checked = settings.batteryThermalGuardEnabled,
            onCheckedChange = onSetBatteryThermalGuard
        )
    }

    // 2. System Prompt
    SectionCard(
        title = "System Prompt (Quy tắc trả lời AI)",
        subtitle = "Hướng dẫn văn phong và giới hạn độ dài cho AI khi phản hồi tin nhắn."
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AssistChip(
                onClick = {
                    promptDraft = "Đang chạy xe/bận, trả lời ngắn gọn lịch sự bằng tiếng Việt dưới 20 từ."
                    onSaveSystemPrompt(promptDraft)
                },
                label = { Text("Mẫu: Đang chạy xe", fontSize = 11.sp) }
            )
            AssistChip(
                onClick = {
                    promptDraft = "Đang trong cuộc họp, hẹn nhắn lại sau 30 phút, lịch sự dưới 20 từ."
                    onSaveSystemPrompt(promptDraft)
                },
                label = { Text("Mẫu: Đang họp", fontSize = 11.sp) }
            )
        }

        OutlinedTextField(
            value = promptDraft,
            onValueChange = { promptDraft = it },
            label = { Text("Nội dung System Prompt") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSaveSystemPrompt(promptDraft) }) {
                Text("Lưu System Prompt", fontSize = 12.sp)
            }
            OutlinedButton(onClick = onSimulateZalo) {
                Text("Mô phỏng tin Zalo", fontSize = 12.sp)
            }
        }
    }

    // 3. Chiến lược Auto-Reply & Từng ứng dụng
    SectionCard(
        title = "Kịch bản Auto-Reply thông minh",
        subtitle = "Phản hồi ngầm qua RemoteInput kèm chống spam và duyệt trước."
    ) {
        ToggleOptionRow(
            title = "Bật Tự động trả lời (Auto-Reply)",
            subtitle = "Lắng nghe thông báo tin nhắn mới (trừ danh sách chặn SafetyGuard).",
            checked = settings.autoReplyEnabled,
            enabled = !settings.killSwitchActive,
            onCheckedChange = onSetAutoReply
        )
        ToggleOptionRow(
            title = "Rule-based trước, AI sau",
            subtitle = "Phản hồi tức thì bằng luật cho các câu chào ngắn để tiết kiệm pin.",
            checked = settings.ruleFirstEnabled,
            onCheckedChange = onSetRuleFirst
        )
        ToggleOptionRow(
            title = "Gom & tóm tắt thông báo dài từ nhóm chat",
            subtitle = "Tự động gom cụm tin nhắn nhóm chat dài để tóm tắt gọn vào nhật ký.",
            checked = settings.groupSummaryEnabled,
            onCheckedChange = onSetGroupSummary
        )
        ToggleOptionRow(
            title = "Duyệt trước (Human-in-the-loop)",
            subtitle = "Hiện thông báo có 2 nút [GỬI] và [BỎ QUA] thay vì gửi thẳng.",
            checked = settings.humanApprovalRequired,
            onCheckedChange = onSetHumanApproval
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = cooldownDraft,
                onValueChange = { cooldownDraft = it.filter(Char::isDigit) },
                label = { Text("Cooldown chống spam (giây)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val sec = cooldownDraft.toIntOrNull() ?: AgentSettings.DEFAULT_COOLDOWN_SECONDS
                    onSetCooldownSeconds(sec)
                }
            ) {
                Text("Lưu (${settings.cooldownSeconds}s)")
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Text("Ứng dụng cho phép Auto-Reply:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(4.dp))
        AgentSettings.KNOWN_MESSAGING_APPS.forEach { appOption ->
            val checked = appOption.packageName in settings.enabledMessagingApps
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(appOption.displayName, fontSize = 13.sp)
                    Text(
                        appOption.packageName,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = { onSetAppAutoReply(appOption.packageName, it) }
                )
            }
        }
    }
}

@Composable
private fun SafetyAndSettingsTabContent(
    settings: AgentSettings,
    onAddBlockedPkg: (String) -> Unit,
    onRemoveBlockedPkg: (String) -> Unit,
    onExportConfigJson: () -> Unit,
    onImportConfigJson: () -> Unit,
    onSetAutoClean7Days: (Boolean) -> Unit,
    onCleanOldLogsNow: () -> Unit
) {
    var newBlockedPkg by rememberSaveable { mutableStateOf("") }
    var showHardcodedList by rememberSaveable { mutableStateOf(false) }

    // 1. Quản lý Blocklist SafetyGuard
    SectionCard(
        title = "SafetyGuard Blocklist (Ngân hàng & Ví điện tử VN)",
        subtitle = "Khóa cứng ${SafetyGuard.HARDCODED_BLOCKLIST.size} package tài chính VN + danh sách người dùng tự thêm."
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = newBlockedPkg,
                onValueChange = { newBlockedPkg = it },
                label = { Text("Thêm packageName cần chặn") },
                placeholder = { Text("vd: com.example.wallet") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            )
            Button(
                onClick = {
                    onAddBlockedPkg(newBlockedPkg)
                    newBlockedPkg = ""
                }
            ) {
                Icon(Icons.Default.Add, contentDescription = "Thêm")
            }
        }

        if (settings.customBlockedPackages.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("Danh sách chặn tùy chỉnh:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            settings.customBlockedPackages.sorted().forEach { pkg ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = pkg,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onRemoveBlockedPkg(pkg) }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Xóa",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        TextButton(onClick = { showHardcodedList = !showHardcodedList }) {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                if (showHardcodedList) "Ẩn danh sách chặn cứng (${SafetyGuard.HARDCODED_BLOCKLIST.size} app)"
                else "Xem danh sách chặn cứng Ngân hàng/Ví VN (${SafetyGuard.HARDCODED_BLOCKLIST.size} app)",
                fontSize = 12.sp
            )
        }

        if (showHardcodedList) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF090D16))
                    .padding(8.dp)
            ) {
                LazyColumn {
                    items(SafetyGuard.HARDCODED_BLOCKLIST.sorted()) { pkg ->
                        Text(
                            text = "🔒 $pkg",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFFCA5A5),
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    // 2. Sao lưu Export / Import cấu hình JSON
    SectionCard(
        title = "Sao lưu & Khôi phục cấu hình (.json)",
        subtitle = "Xuất hoặc nhập toàn bộ thiết lập System Prompt, Auto-Reply và Blocklist ra tệp .json offline."
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onExportConfigJson,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export .json", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onImportConfigJson,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import .json", fontSize = 13.sp)
            }
        }
    }

    // 3. Tự dọn dẹp log cũ sau 7 ngày
    SectionCard(
        title = "Quản lý dung lượng & Dọn dẹp Log",
        subtitle = "Giữ cơ sở dữ liệu SQLite gọn nhẹ, không lưu tồn đọng thông tin cũ quá 7 ngày."
    ) {
        ToggleOptionRow(
            title = "Tự động dọn dẹp log cũ sau 7 ngày",
            subtitle = "Tự xóa các bản ghi nhật ký và lịch sử đã quá hạn 7 ngày mỗi khi khởi động.",
            checked = settings.autoCleanLogs7Days,
            onCheckedChange = onSetAutoClean7Days
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(onClick = onCleanOldLogsNow) {
            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Dọn dẹp log cũ (> 7 ngày) ngay bây giờ", fontSize = 12.sp)
        }
    }
}

@Composable
private fun KillSwitchAndDryRunCard(
    settings: AgentSettings,
    onTriggerKillSwitch: () -> Unit,
    onResetKillSwitch: () -> Unit,
    onTogglePersistent: (Boolean) -> Unit,
    onSetDryRun: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (settings.killSwitchActive) Color(0xFF450A0A) else MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.5.dp,
                color = if (settings.killSwitchActive) Color(0xFFEF4444) else Color(0xFF1E293B),
                shape = RoundedCornerShape(14.dp)
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (settings.killSwitchActive) Icons.Default.Warning else Icons.Default.Security,
                    contentDescription = null,
                    tint = if (settings.killSwitchActive) Color(0xFFFCA5A5) else MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (settings.killSwitchActive) "ĐANG KHÓA KHẨN CẤP (KILL SWITCH)"
                        else "Chốt an toàn: DRY_RUN & Kill Switch",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (settings.killSwitchActive)
                            "Toàn bộ AI, Lịch hẹn, Auto-Reply và Accessibility đều đã bị khóa."
                        else
                            "Dừng tức thì toàn bộ Agent trong mọi tình huống khẩn cấp.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (settings.killSwitchActive) {
                Button(
                    onClick = onResetKillSwitch,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("MỞ KHÓA KILL SWITCH (Giữ DRY_RUN = BẬT)", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onTriggerKillSwitch,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("KILL SWITCH — DỪNG KHẨN CẤP NGAY", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Công tắc DRY_RUN ngay trên Dashboard
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (settings.dryRun) Color(0xFF064E3B).copy(alpha = 0.5f)
                        else Color(0xFF7F1D1D).copy(alpha = 0.45f)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (settings.dryRun) "CHẾ ĐỘ DRY_RUN: BẬT (An toàn)"
                        else "CHẾ ĐỘ DRY_RUN: TẮT (Chạy THẬT)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = if (settings.dryRun) Color(0xFF6EE7B7) else Color(0xFFFCA5A5)
                    )
                    Text(
                        text = if (settings.dryRun) "Chỉ ghi log dự kiến làm lên màn hình, không gửi/bấm/gọi thật."
                        else "Agent sẽ gửi tin nhắn, quay số gọi và chạm màn hình thật!",
                        fontSize = 11.sp
                    )
                }
                Switch(checked = settings.dryRun, onCheckedChange = onSetDryRun)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.secondary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Ghim nút Kill Switch trên Persistent Notification",
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.persistentNotificationEnabled,
                    onCheckedChange = onTogglePersistent
                )
            }
        }
    }
}

@Composable
private fun ToggleOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Text(
                subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(if (granted) Color(0xFF10B981) else Color(0xFFF59E0B))
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                text = if (granted) "Đã cấp quyền" else "Chưa cấp quyền",
                fontSize = 11.sp,
                color = if (granted) Color(0xFF6EE7B7) else Color(0xFFFCD34D)
            )
        }
        if (granted) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Đã cấp",
                tint = Color(0xFF10B981),
                modifier = Modifier.clickable { onClick() }
            )
        } else {
            OutlinedButton(onClick = onClick) {
                Text("Cấp quyền", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun LogLineItem(entry: LogEntry) {
    val color = when (entry.level) {
        LogLevel.SECURITY -> Color(0xFFF87171)
        LogLevel.DRY_RUN -> Color(0xFF38BDF8)
        LogLevel.ACTION -> Color(0xFF34D399)
        LogLevel.ERROR -> Color(0xFFFB7185)
        LogLevel.INFO -> Color(0xFFCBD5E1)
    }
    Text(
        text = "[${entry.timestamp}][${entry.level.badge}][${entry.tag}] ${entry.message}",
        color = color,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFamily = FontFamily.Monospace
    )
}
