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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.graphics.Brush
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
import vn.offlineai.agent.core.QuickTileActionMode
import vn.offlineai.agent.security.SafetyGuard
import vn.offlineai.agent.ui.theme.AgentAmber
import vn.offlineai.agent.ui.theme.AgentBgDeep
import vn.offlineai.agent.ui.theme.AgentBorderSubtle
import vn.offlineai.agent.ui.theme.AgentCyan
import vn.offlineai.agent.ui.theme.AgentEmerald
import vn.offlineai.agent.ui.theme.AgentEmeraldSoft
import vn.offlineai.agent.ui.theme.AgentIndigo
import vn.offlineai.agent.ui.theme.AgentRose
import vn.offlineai.agent.ui.theme.AgentSurfaceCard
import vn.offlineai.agent.ui.theme.AgentSurfaceElevated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentDashboardScreen(
    viewModel: AgentViewModel,
    onOpenNotificationSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestExactAlarmSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onRequestCallPhonePermission: () -> Unit,
    onRequestSmsPermissions: () -> Unit,
    onRequestMicPermissionAndListen: (String) -> Unit,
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
    val quickNotes by viewModel.quickNotes.collectAsStateWithLifecycle()
    val missedNotifications by viewModel.missedNotifications.collectAsStateWithLifecycle()
    val vocabCards by viewModel.vocabCards.collectAsStateWithLifecycle()
    val englishChat by viewModel.englishChatHistory.collectAsStateWithLifecycle()
    val pronunciationScore by viewModel.pronunciationScore.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        containerColor = AgentBgDeep,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandShieldLogo(size = 36.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Offline AI Agent",
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = Color.White
                            )
                            Text(
                                text = "100% On-Device • Pin ${deviceHealth.batteryPercent}% (${"%.1f".format(deviceHealth.batteryTempCelsius)}°C)",
                                fontSize = 11.sp,
                                color = if (deviceHealth.heavyAiBypassReason == null)
                                    AgentEmeraldSoft
                                else AgentAmber
                            )
                        }
                        ModeStatusPill(
                            killSwitchActive = settings.killSwitchActive,
                            dryRun = settings.dryRun,
                            onClick = {
                                if (settings.killSwitchActive) {
                                    viewModel.resetKillSwitch()
                                } else {
                                    viewModel.setDryRun(!settings.dryRun)
                                }
                            }
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AgentBgDeep
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0A101E),
                tonalElevation = 0.dp,
                modifier = Modifier.border(0.5.dp, AgentBorderSubtle, RoundedCornerShape(0.dp))
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AgentEmeraldSoft,
                    selectedTextColor = AgentEmeraldSoft,
                    indicatorColor = Color(0xFF064E3B).copy(alpha = 0.65f),
                    unselectedIconColor = Color(0xFF64748B),
                    unselectedTextColor = Color(0xFF64748B)
                )
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    label = { Text("Tổng quan", fontSize = 10.5.sp) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    label = { Text("Lịch hẹn", fontSize = 10.5.sp) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    label = { Text("Ghi chú", fontSize = 10.5.sp) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    label = { Text("Tiếng Anh", fontSize = 10.5.sp) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    label = { Text("Cài đặt", fontSize = 10.5.sp) },
                    colors = navColors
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
                    onToggleFloatingBubble = { enabled ->
                        viewModel.toggleFloatingBubble(context, enabled, onOpenOverlaySettings)
                    },
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onRequestExactAlarmSettings = onRequestExactAlarmSettings,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onOpenAppInfoSettings = onOpenAppInfoSettings,
                    onRequestCallPhonePermission = onRequestCallPhonePermission,
                    onRequestSmsPermissions = onRequestSmsPermissions,
                    onExecuteJson = viewModel::executeTestJsonCommand,
                    onClearLogs = viewModel::clearLogs
                )

                1 -> ScheduleTabContent(
                    dryRunEnabled = settings.dryRun,
                    onDisableDryRunForRealRun = { viewModel.setDryRun(false) },
                    tasks = scheduledTasks,
                    history = taskHistory,
                    onSaveTask = viewModel::saveScheduledTask,
                    onToggleTask = viewModel::toggleScheduledTask,
                    onDeleteTask = viewModel::deleteScheduledTask,
                    onRunNow = viewModel::runScheduledTaskNow,
                    onClearHistory = viewModel::clearTaskHistory
                )

                2 -> QuickNotesTabContent(
                    notes = quickNotes,
                    missedNotifications = missedNotifications,
                    onDeleteNote = viewModel::deleteQuickNote,
                    onClearAllNotes = viewModel::clearAllQuickNotes,
                    onMarkMissedReviewed = viewModel::markAllMissedReviewed,
                    onSimulateTrackingNotif = {
                        viewModel.simulateNotification(
                            context = context,
                            packageName = "com.zing.zalo",
                            sender = "Shopee Express",
                            text = "Đơn hàng của bạn đang giao với mã vận đơn SPXVN068291452. Mã nhận hàng của bạn là 482910. Vui lòng giữ điện thoại!"
                        )
                    },
                    onSimulateAppointmentNotif = {
                        viewModel.simulateNotification(
                            context = context,
                            packageName = "com.zing.zalo",
                            sender = "Minh Trưởng nhóm",
                            text = "Tối nay hẹn 19h30 họp tổng kết dự án tại Highlands Coffee Nguyễn Huệ nhé mọi người!"
                        )
                    }
                )

                3 -> EnglishCoachTabContent(
                    settings = settings,
                    vocabCards = vocabCards,
                    chatHistory = englishChat,
                    lastPronunciationScore = pronunciationScore,
                    onSelectTopic = viewModel::selectEnglishTopic,
                    onSendChat = viewModel::sendEnglishRoleplayChat,
                    onSpeakEnglish = viewModel::speakEnglishSample,
                    onStartSpeechRecognition = onRequestMicPermissionAndListen,
                    onAddVocab = viewModel::addEnglishVocab,
                    onReviewFlashcard = viewModel::reviewEnglishFlashcard,
                    onDeleteVocab = viewModel::deleteEnglishVocab,
                    onUpdateStudyConfig = viewModel::updateEnglishStudyConfig,
                    onSend5WordsPreviewNow = viewModel::trigger5WordsStudyNotificationNow
                )

                4 -> SettingsAndSafetyTabContent(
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
                    onSetWatchRelay = viewModel::setWatchSmartRelay,
                    onSetOfflineParser = viewModel::setOfflineParser,
                    onSetBatteryThermalGuard = viewModel::setBatteryThermalGuard,
                    onSetBluetoothTts = viewModel::setBluetoothTts,
                    onSetQuickTileMode = viewModel::setQuickTileMode,
                    onSaveHomeWifi = viewModel::saveHomeWifiConfig,
                    onSimulateArrivedHome = viewModel::simulateArrivedHomeWifi,
                    onSaveFocusMode = viewModel::saveFocusModeConfig,
                    onSaveSmsRemote = viewModel::saveSmsRemoteConfig,
                    onSetCooldownSeconds = viewModel::setCooldownSeconds,
                    onSetAppAutoReply = viewModel::setAppAutoReply,
                    onSaveSystemPrompt = viewModel::saveSystemPrompt,
                    onAddBlockedPkg = viewModel::addBlockedPackage,
                    onRemoveBlockedPkg = viewModel::removeBlockedPackage,
                    onExportConfigJson = onExportConfigJson,
                    onImportConfigJson = onImportConfigJson,
                    onSetAutoClean7Days = viewModel::setAutoCleanLogs7Days,
                    onCleanOldLogsNow = viewModel::cleanOldLogs7DaysNow
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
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
    onToggleFloatingBubble: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestExactAlarmSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onRequestCallPhonePermission: () -> Unit,
    onRequestSmsPermissions: () -> Unit,
    onExecuteJson: (String) -> Unit,
    onClearLogs: () -> Unit
) {
    var jsonCommandDraft by rememberSaveable {
        mutableStateOf("""{"action":"OPEN_APP","target_pkg":"com.zing.zalo","reason":"Mở ứng dụng Zalo"}""")
    }

    if (bypassWarning != null && settings.batteryThermalGuardEnabled) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF451A03))
                .border(1.dp, AgentAmber.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.BatteryAlert, contentDescription = null, tint = AgentAmber)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Bảo vệ Pin/Nhiệt ($bypassWarning): Tạm dùng xử lý theo luật để bảo vệ điện thoại.",
                fontSize = 12.sp,
                color = Color(0xFFFDE68A)
            )
        }
    }

    // Hero Card: Kill Switch & DRY_RUN Control Center
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    colors = if (settings.killSwitchActive) {
                        listOf(Color(0xFF4C0519), Color(0xFF2A0713))
                    } else {
                        listOf(Color(0xFF0E1B31), Color(0xFF092221))
                    }
                )
            )
            .border(
                width = 1.2.dp,
                color = if (settings.killSwitchActive) AgentRose else AgentEmerald.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(16.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (settings.killSwitchActive) Icons.Default.Warning else Icons.Default.Security,
                    contentDescription = null,
                    tint = if (settings.killSwitchActive) Color(0xFFFDA4AF) else AgentEmeraldSoft,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (settings.killSwitchActive) "ĐANG KHÓA KHẨN CẤP (KILL SWITCH)"
                        else "Trung tâm Điều hành & Chốt an toàn",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp
                    )
                    Text(
                        text = "SafetyGuard đang chặn cứng ${SafetyGuard.HARDCODED_BLOCKLIST.size} ứng dụng Ngân hàng & Ví điện tử VN.",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Hộp điều khiển DRY_RUN rõ ràng
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (settings.dryRun) Color(0xFF0C4A6E).copy(alpha = 0.5f)
                        else Color(0xFF064E3B).copy(alpha = 0.6f)
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (settings.dryRun) "CHẾ ĐỘ DRY-RUN: ĐANG BẬT (Chạy thử)"
                        else "CHẾ ĐỘ THAO TÁC THẬT: ĐANG BẬT (LIVE)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = if (settings.dryRun) Color(0xFFBAE6FD) else AgentEmeraldSoft
                    )
                    Text(
                        text = if (settings.dryRun)
                            "Chỉ ghi log ra màn hình. Hãy gạt TẮT công tắc này để Agent mở Zalo/Messenger làm thật."
                        else
                            "Agent sẽ mở ứng dụng, gửi tin nhắn và gọi điện thật theo yêu cầu.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = settings.dryRun, onCheckedChange = onSetDryRun)
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (settings.killSwitchActive) {
                Button(
                    onClick = onResetKillSwitch,
                    colors = ButtonDefaults.buttonColors(containerColor = AgentAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("MỞ KHÓA KILL SWITCH (Giữ DRY-RUN = BẬT)", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onTriggerKillSwitch,
                    colors = ButtonDefaults.buttonColors(containerColor = AgentRose),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("KILL SWITCH — DỪNG KHẨN CẤP TOÀN BỘ", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            ProToggleRow(
                title = "Ghim nút Kill Switch trên thanh thông báo",
                subtitle = "Luôn hiển thị nút dừng khẩn cấp ngay khi kéo màn hình xuống.",
                checked = settings.persistentNotificationEnabled,
                onCheckedChange = onTogglePersistent
            )
            ProToggleRow(
                title = "Bong bóng nổi AI (Floating Bubble)",
                subtitle = "Quả cầu nổi dịch nhanh, lưu từ vựng IPA & tóm tắt văn bản vừa copy.",
                checked = settings.floatingBubbleEnabled,
                enabled = !settings.killSwitchActive,
                onCheckedChange = onToggleFloatingBubble
            )
        }
    }

    // Lưới Cấp quyền nhanh 2 cột gọn đẹp
    ProCard(
        title = "Cấp quyền hệ thống nhanh",
        subtitle = "Chạm vào từng ô để mở thẳng màn hình cấp quyền tương ứng.",
        icon = Icons.Default.VerifiedUser,
        accentColor = AgentCyan,
        trailingHeader = {
            TextButton(onClick = onOpenAppInfoSettings) {
                Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Mở khóa hạn chế", fontSize = 11.sp)
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPermissionItem(
                title = "Notification",
                granted = permissions.notificationAccessGranted,
                modifier = Modifier.weight(1f),
                onClick = onOpenNotificationSettings
            )
            CompactPermissionItem(
                title = "Accessibility",
                granted = permissions.accessibilityAccessGranted,
                modifier = Modifier.weight(1f),
                onClick = onOpenAccessibilitySettings
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPermissionItem(
                title = "Báo thức chính xác",
                granted = permissions.exactAlarmGranted,
                modifier = Modifier.weight(1f),
                onClick = onRequestExactAlarmSettings
            )
            CompactPermissionItem(
                title = "Overlay Bong bóng",
                granted = permissions.overlayGranted,
                modifier = Modifier.weight(1f),
                onClick = onOpenOverlaySettings
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPermissionItem(
                title = "Gọi SIM (CALL)",
                granted = permissions.callPhoneGranted,
                modifier = Modifier.weight(1f),
                onClick = onRequestCallPhonePermission
            )
            CompactPermissionItem(
                title = "Gửi & Nhận SMS",
                granted = permissions.sendSmsGranted && permissions.receiveSmsGranted,
                modifier = Modifier.weight(1f),
                onClick = onRequestSmsPermissions
            )
        }
    }

    // Kiểm thử nhanh lệnh JSON Accessibility
    ProCard(
        title = "Thực thi nhanh lệnh JSON Accessibility",
        subtitle = "Giới hạn an toàn 15 giây • Tắt DRY-RUN ở trên nếu muốn mở ứng dụng thật.",
        icon = Icons.Default.AutoFixHigh,
        accentColor = AgentEmerald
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
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(onClick = { onExecuteJson(jsonCommandDraft) }) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Thực thi JSON", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = {
                    val momoTest = """{"action":"OPEN_APP","target_pkg":"com.mservice.momotransfer","reason":"Test SafetyGuard"}"""
                    jsonCommandDraft = momoTest
                    onExecuteJson(momoTest)
                }
            ) {
                Text("Test chặn MoMo", fontSize = 12.sp)
            }
        }
    }

    // Khung xem Log trực tiếp kiểu Terminal chuyên nghiệp
    ProCard(
        title = "Nhật ký hoạt động trực tiếp (Live Logs)",
        subtitle = "Lưu trên SQLite • Tự động dọn sạch bản ghi cũ sau 7 ngày.",
        icon = Icons.Default.Terminal,
        accentColor = AgentIndigo,
        trailingHeader = {
            TextButton(onClick = onClearLogs) {
                Text("Xóa Log", fontSize = 11.5.sp)
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF04070F))
                .border(1.dp, AgentBorderSubtle, RoundedCornerShape(12.dp))
                .padding(10.dp)
        ) {
            if (logs.isEmpty()) {
                Text(
                    text = "Sẵn sàng ghi nhận hoạt động...",
                    fontSize = 12.sp,
                    color = Color(0xFF64748B),
                    fontFamily = FontFamily.Monospace
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(logs, key = { it.id }) { entry ->
                        LogLineText(entry)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndSafetyTabContent(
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
    onSetWatchRelay: (Boolean) -> Unit,
    onSetOfflineParser: (Boolean) -> Unit,
    onSetBatteryThermalGuard: (Boolean) -> Unit,
    onSetBluetoothTts: (Boolean) -> Unit,
    onSetQuickTileMode: (QuickTileActionMode) -> Unit,
    onSaveHomeWifi: (Boolean, String) -> Unit,
    onSimulateArrivedHome: () -> Unit,
    onSaveFocusMode: (Boolean, Boolean, Int, Int, String) -> Unit,
    onSaveSmsRemote: (Boolean, String, String, String) -> Unit,
    onSetCooldownSeconds: (Int) -> Unit,
    onSetAppAutoReply: (String, Boolean) -> Unit,
    onSaveSystemPrompt: (String) -> Unit,
    onAddBlockedPkg: (String) -> Unit,
    onRemoveBlockedPkg: (String) -> Unit,
    onExportConfigJson: () -> Unit,
    onImportConfigJson: () -> Unit,
    onSetAutoClean7Days: (Boolean) -> Unit,
    onCleanOldLogsNow: () -> Unit
) {
    var manualModelPath by rememberSaveable(settings.selectedModelPath) {
        mutableStateOf(
            settings.selectedModelPath.ifBlank {
                "${AgentConfigRepository.defaultModelsDirectory().absolutePath}/gemma-2b-it-gpu-int4.bin"
            }
        )
    }
    var promptDraft by rememberSaveable(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    var cooldownDraft by rememberSaveable(settings.cooldownSeconds) { mutableStateOf(settings.cooldownSeconds.toString()) }
    var wifiSsidDraft by rememberSaveable(settings.homeWifiSsid) { mutableStateOf(settings.homeWifiSsid) }
    var priorityDraft by rememberSaveable(settings.priorityContacts) { mutableStateOf(settings.priorityContacts) }
    var trustedPhoneDraft by rememberSaveable(settings.trustedRemotePhone) { mutableStateOf(settings.trustedRemotePhone) }
    var kwPinDraft by rememberSaveable(settings.smsKeywordBattery) { mutableStateOf(settings.smsKeywordBattery) }
    var kwSumDraft by rememberSaveable(settings.smsKeywordSummary) { mutableStateOf(settings.smsKeywordSummary) }
    var newBlockedPkg by rememberSaveable { mutableStateOf("") }
    var showHardcodedList by rememberSaveable { mutableStateOf(false) }

    // 1. Chọn Model Offline MediaPipe
    ProCard(
        title = "1. Bộ não AI Offline (Documents/Models/)",
        subtitle = aiState.statusMessage,
        icon = Icons.Default.Memory,
        accentColor = AgentEmerald
    ) {
        Text(
            text = "Đang dùng: ${aiState.loadedModelName}",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = AgentEmeraldSoft
        )
        if (aiState.isLoading || aiState.isGenerating) {
            Spacer(modifier = Modifier.height(6.dp))
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onPickModelFile, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Chọn file Model", fontSize = 12.5.sp)
            }
            OutlinedButton(onClick = onScanModels) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Quét máy", fontSize = 12.5.sp)
            }
        }

        if (discoveredModels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            discoveredModels.forEach { file ->
                val sizeMb = file.length() / (1024 * 1024)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AgentSurfaceElevated)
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
                    Text("Nạp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AgentEmeraldSoft)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = manualModelPath,
            onValueChange = { manualModelPath = it },
            label = { Text("Đường dẫn file (.task / .bin)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onLoadModelPath(manualModelPath) }, enabled = !aiState.isLoading) {
                Text("Nạp đường dẫn", fontSize = 12.sp)
            }
            if (aiState.isLoaded) {
                TextButton(onClick = onUnloadModel) {
                    Text("Giải phóng RAM", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        }

        ProToggleRow(
            title = "Bảo vệ Pin (< 15%) & Nhiệt độ (>= 41°C)",
            subtitle = "Tự động ngưng model nặng chuyển về chạy theo luật khi pin yếu/máy nóng.",
            checked = settings.batteryThermalGuardEnabled,
            onCheckedChange = onSetBatteryThermalGuard
        )
    }

    // 2. Auto-Reply, System Prompt & Huawei Watch Fit SE Smart Relay
    ProCard(
        title = "2. Auto-Reply, System Prompt & Đồng hồ",
        subtitle = "Tự động phản hồi ngầm, Smart Relay cho Huawei Watch Fit SE & Offline Parser.",
        icon = Icons.Default.Watch,
        accentColor = AgentCyan
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            label = { Text("System Prompt") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        Button(onClick = { onSaveSystemPrompt(promptDraft) }) {
            Text("Lưu System Prompt", fontSize = 12.sp)
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

        ProToggleRow(
            title = "Bật Tự động trả lời (Auto-Reply)",
            subtitle = "Trả lời ngầm qua RemoteInput (bỏ qua mọi app trong SafetyGuard).",
            checked = settings.autoReplyEnabled,
            enabled = !settings.killSwitchActive,
            onCheckedChange = onSetAutoReply
        )
        ProToggleRow(
            title = "Smart Relay cho Huawei Watch Fit SE",
            subtitle = "Tóm tắt tin nhắn dài thành 1–2 dòng (<60 ký tự) để đồng hồ dễ hiển thị khi di chuyển.",
            checked = settings.watchSmartRelayEnabled,
            onCheckedChange = onSetWatchRelay
        )
        ProToggleRow(
            title = "Offline Parser (Mã vận đơn & Lịch hẹn)",
            subtitle = "Tự tách mã Shopee, Lazada, GHTK, J&T, OTP giao hàng sang Tab Ghi chú.",
            checked = settings.offlineParserEnabled,
            onCheckedChange = onSetOfflineParser
        )
        ProToggleRow(
            title = "Rule-based trước, AI sau",
            subtitle = "Trả lời nhanh các câu chào đơn giản để tiết kiệm pin.",
            checked = settings.ruleFirstEnabled,
            onCheckedChange = onSetRuleFirst
        )
        ProToggleRow(
            title = "Gom & tóm tắt nhóm chat dài",
            subtitle = "Tóm tắt cụm tin nhắn nhóm dồn dập vào nhật ký.",
            checked = settings.groupSummaryEnabled,
            onCheckedChange = onSetGroupSummary
        )
        ProToggleRow(
            title = "Duyệt trước (Human-in-the-loop)",
            subtitle = "Hiện thông báo có 2 nút [GỬI] và [BỎ QUA] trước khi gửi.",
            checked = settings.humanApprovalRequired,
            onCheckedChange = onSetHumanApproval
        )

        Spacer(modifier = Modifier.height(6.dp))
        Row(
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
                    onSetCooldownSeconds(cooldownDraft.toIntOrNull() ?: AgentSettings.DEFAULT_COOLDOWN_SECONDS)
                }
            ) {
                Text("Lưu (${settings.cooldownSeconds}s)")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("Bật/tắt theo từng ứng dụng:", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
        AgentSettings.KNOWN_MESSAGING_APPS.forEach { appOption ->
            val checked = appOption.packageName in settings.enabledMessagingApps
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(appOption.displayName, fontSize = 12.5.sp)
                    Text(
                        appOption.packageName,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = checked, onCheckedChange = { onSetAppAutoReply(appOption.packageName, it) })
            }
        }
    }

    // 3. Context Triggers: Quick Tile, Bluetooth TTS, Wi-Fi Nhà & Focus Mode
    ProCard(
        title = "3. Context Triggers (Bluetooth, Wi-Fi, Focus, Tile)",
        subtitle = "Tự động chuyển trạng thái thông minh theo ngữ cảnh di chuyển & giờ học.",
        icon = Icons.Default.Tune,
        accentColor = AgentIndigo
    ) {
        Text("Chức năng của nút Quick Settings Tile trên thanh trạng thái:", fontSize = 12.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickTileActionMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.quickTileMode == mode,
                    onClick = { onSetQuickTileMode(mode) },
                    label = { Text(mode.labelVi, fontSize = 11.sp) }
                )
            }
        }

        ProToggleRow(
            title = "Tai nghe Bluetooth -> Đọc thông báo TTS Tiếng Việt",
            subtitle = "Trạng thái hiện tại: ${if (settings.bluetoothHeadsetConnected) "Đang kết nối tai nghe" else "Chưa kết nối"}",
            checked = settings.bluetoothTtsEnabled,
            onCheckedChange = onSetBluetoothTts
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        ProToggleRow(
            title = "Về tới Wi-Fi Nhà -> Tắt Auto-Reply & Tóm tắt tin lỡ",
            subtitle = "Nhập tên Wi-Fi nhà bên dưới (để trống nếu áp dụng cho mọi Wi-Fi).",
            checked = settings.homeWifiAutoOffEnabled,
            onCheckedChange = { onSaveHomeWifi(it, wifiSsidDraft) }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = wifiSsidDraft,
                onValueChange = { wifiSsidDraft = it },
                label = { Text("Tên Wi-Fi nhà (SSID)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { onSaveHomeWifi(settings.homeWifiAutoOffEnabled, wifiSsidDraft) }) {
                Text("Lưu")
            }
        }
        TextButton(onClick = onSimulateArrivedHome) {
            Icon(Icons.Default.Home, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Mô phỏng 'Về tới Wi-Fi nhà' ngay", fontSize = 12.sp)
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        ProToggleRow(
            title = "Chế độ Tập trung (Focus Mode ${settings.focusStartHour}:00–${settings.focusEndHour}:00)",
            subtitle = "Tạm giữ thông báo mạng xã hội/game trong giờ học tiếng Anh, chỉ giữ liên hệ ưu tiên.",
            checked = settings.focusModeEnabled,
            onCheckedChange = {
                onSaveFocusMode(it, settings.focusModeManualActive, settings.focusStartHour, settings.focusEndHour, priorityDraft)
            }
        )
        ProToggleRow(
            title = "Bật Focus Mode ngay bây giờ (Thủ công)",
            subtitle = "Kích hoạt ngay chế độ chống làm phiền ngoài khung giờ cố định.",
            checked = settings.focusModeManualActive,
            onCheckedChange = {
                onSaveFocusMode(settings.focusModeEnabled, it, settings.focusStartHour, settings.focusEndHour, priorityDraft)
            }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = priorityDraft,
                onValueChange = { priorityDraft = it },
                label = { Text("Liên hệ ưu tiên (phân tách bằng dấu phẩy)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    onSaveFocusMode(
                        settings.focusModeEnabled,
                        settings.focusModeManualActive,
                        settings.focusStartHour,
                        settings.focusEndHour,
                        priorityDraft
                    )
                }
            ) {
                Text("Lưu")
            }
        }
    }

    // 4. SMS Điều khiển từ xa (Fallback)
    ProCard(
        title = "4. SMS Điều khiển từ xa (Fallback)",
        subtitle = "Nhắn #PIN, #TOMTAT hoặc #KILL từ số điện thoại tin cậy khi để quên máy.",
        icon = Icons.Default.Sms,
        accentColor = AgentAmber
    ) {
        ProToggleRow(
            title = "Cho phép nhận lệnh SMS từ số tin cậy",
            subtitle = "Chỉ phản hồi đúng số điện thoại đã đăng ký bên dưới.",
            checked = settings.smsRemoteEnabled,
            onCheckedChange = {
                onSaveSmsRemote(it, trustedPhoneDraft, kwPinDraft, kwSumDraft)
            }
        )
        OutlinedTextField(
            value = trustedPhoneDraft,
            onValueChange = { trustedPhoneDraft = it },
            label = { Text("Số điện thoại tin cậy (vd: 0912345678)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = kwPinDraft,
                onValueChange = { kwPinDraft = it },
                label = { Text("Từ khóa xem Pin") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = kwSumDraft,
                onValueChange = { kwSumDraft = it },
                label = { Text("Từ khóa Tóm tắt") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                onSaveSmsRemote(settings.smsRemoteEnabled, trustedPhoneDraft, kwPinDraft, kwSumDraft)
            }
        ) {
            Text("Lưu cấu hình SMS từ xa", fontSize = 12.sp)
        }
    }

    // 5. SafetyGuard Blocklist
    ProCard(
        title = "5. SafetyGuard Blocklist (Ngân hàng & Ví VN)",
        subtitle = "Chặn cứng ${SafetyGuard.HARDCODED_BLOCKLIST.size} ứng dụng tài chính VN + danh sách người dùng thêm.",
        icon = Icons.Default.Lock,
        accentColor = AgentRose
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
            settings.customBlockedPackages.sorted().forEach { pkg ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(pkg, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onRemoveBlockedPkg(pkg) }) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        TextButton(onClick = { showHardcodedList = !showHardcodedList }) {
            Text(
                if (showHardcodedList) "Ẩn danh sách chặn cứng (${SafetyGuard.HARDCODED_BLOCKLIST.size} app)"
                else "Xem ${SafetyGuard.HARDCODED_BLOCKLIST.size} ứng dụng Ngân hàng/Ví VN bị chặn cứng",
                fontSize = 12.sp
            )
        }

        if (showHardcodedList) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF050811))
                    .padding(8.dp)
            ) {
                LazyColumn {
                    items(SafetyGuard.HARDCODED_BLOCKLIST.sorted()) { pkg ->
                        Text(
                            text = "🔒 $pkg",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFFDA4AF),
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    // 6. Export / Import JSON & Tự dọn log sau 7 ngày
    ProCard(
        title = "6. Sao lưu cấu hình (.json) & Dọn Log 7 ngày",
        subtitle = "Lưu trữ hoàn toàn offline trên bộ nhớ điện thoại.",
        icon = Icons.Default.CleaningServices,
        accentColor = AgentEmerald
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onExportConfigJson, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export .json", fontSize = 12.5.sp)
            }
            OutlinedButton(onClick = onImportConfigJson, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import .json", fontSize = 12.5.sp)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        ProToggleRow(
            title = "Tự dọn dẹp log cũ sau 7 ngày",
            subtitle = "Tự động xóa lịch sử log quá hạn 7 ngày để tiết kiệm bộ nhớ.",
            checked = settings.autoCleanLogs7Days,
            onCheckedChange = onSetAutoClean7Days
        )
        OutlinedButton(onClick = onCleanOldLogsNow) {
            Text("Dọn log cũ (> 7 ngày) ngay bây giờ", fontSize = 12.sp)
        }
    }
}
