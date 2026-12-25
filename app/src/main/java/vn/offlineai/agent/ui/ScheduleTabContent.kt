package vn.offlineai.agent.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.offlineai.agent.data.RepeatMode
import vn.offlineai.agent.data.ScheduledTask
import vn.offlineai.agent.data.TaskExecutionHistory
import vn.offlineai.agent.data.TaskType
import vn.offlineai.agent.scheduler.ScheduledTaskManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleTabContent(
    tasks: List<ScheduledTask>,
    history: List<TaskExecutionHistory>,
    onSaveTask: (ScheduledTask) -> Unit,
    onToggleTask: (ScheduledTask, Boolean) -> Unit,
    onDeleteTask: (ScheduledTask) -> Unit,
    onRunNow: (ScheduledTask) -> Unit,
    onClearHistory: () -> Unit
) {
    var selectedFilter by rememberSaveable { mutableStateOf(ScheduleFilter.ALL) }
    var editingTask by remember { mutableStateOf<ScheduledTask?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }

    val filteredTasks = remember(tasks, selectedFilter) {
        when (selectedFilter) {
            ScheduleFilter.ALL -> tasks
            ScheduleFilter.CALLS -> tasks.filter { it.taskType.isCall }
            ScheduleFilter.MESSAGES -> tasks.filter { !it.taskType.isCall }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Thanh tiêu đề + nút thêm lịch hẹn mới
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hẹn giờ Gọi điện & Gửi tin nhắn", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            "Lưu Room/SQLite bền vững qua khởi động lại • Đếm ngược trước 15 giây.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            editingTask = null
                            showEditorDialog = true
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Thêm mới", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Bộ lọc nhanh: Tất cả / Gọi điện / Tin nhắn
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScheduleFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.labelVi, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Danh sách lịch hẹn
        if (filteredTasks.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Chưa có lịch hẹn nào trong mục '${selectedFilter.labelVi}'. Bấm 'Thêm mới' để tạo lịch gọi SIM/Zalo/Messenger hoặc gửi SMS/Zalo/Messenger.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            filteredTasks.forEach { task ->
                ScheduledTaskItemCard(
                    task = task,
                    onToggle = { onToggleTask(task, it) },
                    onEdit = {
                        editingTask = task
                        showEditorDialog = true
                    },
                    onDelete = { onDeleteTask(task) },
                    onRunNow = { onRunNow(task) }
                )
            }
        }

        // Khối Lịch sử đã chạy
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Lịch sử đã chạy (${history.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (history.isNotEmpty()) {
                        TextButton(onClick = onClearHistory) {
                            Text("Xóa lịch sử", fontSize = 12.sp)
                        }
                    }
                }

                if (history.isEmpty()) {
                    Text(
                        text = "Chưa có lịch sử thực thi.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }
                    history.take(25).forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        val badgeColor = when (item.status) {
                            "SUCCESS" -> Color(0xFF34D399)
                            "DRY_RUN" -> Color(0xFF38BDF8)
                            "LOCKED_SKIPPED" -> Color(0xFFFBBF24)
                            "CANCELLED" -> Color(0xFF94A3B8)
                            else -> Color(0xFFF87171)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "[${item.status}]",
                                color = badgeColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${item.taskType.labelVi} -> ${item.targetNameOrPhone}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = fmt.format(Date(item.executedAtMillis)),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = item.detail,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showEditorDialog) {
        ScheduleEditorDialog(
            initialTask = editingTask,
            onDismiss = { showEditorDialog = false },
            onConfirm = { task ->
                onSaveTask(task)
                showEditorDialog = false
            }
        )
    }
}

@Composable
private fun ScheduledTaskItemCard(
    task: ScheduledTask,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRunNow: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (task.taskType.isCall) Icons.Default.Call else Icons.Default.Message,
                    contentDescription = null,
                    tint = if (task.isEnabled) MaterialTheme.colorScheme.primary else Color(0xFF64748B),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${task.taskType.labelVi} • ${task.targetNameOrPhone}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Giờ hẹn: ${formatter.format(Date(task.scheduledTimeMillis))} (${task.repeatMode.labelVi})",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Switch(checked = task.isEnabled, onCheckedChange = onToggle)
            }

            if (task.taskType.requiresMessageContent && task.messageContent.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Nội dung: \"${task.messageContent}\"" +
                        if (task.aiRewrite) " (✨ AI viết lại trước 15s)" else "",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(8.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onRunNow) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Chạy ngay", fontSize = 12.sp)
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Sửa", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete) {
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorDialog(
    initialTask: ScheduledTask?,
    onDismiss: () -> Unit,
    onConfirm: (ScheduledTask) -> Unit
) {
    val context = LocalContext.current
    var taskType by remember { mutableStateOf(initialTask?.taskType ?: TaskType.SMS_SEND) }
    var target by remember { mutableStateOf(initialTask?.targetNameOrPhone ?: "") }
    var message by remember { mutableStateOf(initialTask?.messageContent ?: "") }
    var repeatMode by remember { mutableStateOf(initialTask?.repeatMode ?: RepeatMode.ONCE) }
    var aiRewrite by remember { mutableStateOf(initialTask?.aiRewrite ?: false) }
    var scheduledMillis by remember {
        mutableLongStateOf(initialTask?.scheduledTimeMillis ?: (System.currentTimeMillis() + 5 * 60_000L))
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialTask == null) "Tạo lịch hẹn mới" else "Chỉnh sửa lịch hẹn",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Loại tác vụ:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TaskType.entries.forEach { type ->
                        FilterChip(
                            selected = taskType == type,
                            onClick = { taskType = type },
                            label = { Text(type.labelVi, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = {
                        Text(
                            if (taskType == TaskType.SIM_CALL || taskType == TaskType.SMS_SEND)
                                "Số điện thoại người nhận *"
                            else
                                "Tên hiển thị hoặc SĐT trên Zalo/Messenger *"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (taskType.requiresMessageContent) {
                    val smsSegments = if (taskType == TaskType.SMS_SEND) {
                        ScheduledTaskManager.estimateSmsSegments(message)
                    } else 0

                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = {
                            val suffix = if (taskType == TaskType.SMS_SEND && message.isNotEmpty()) {
                                " (${message.length} ký tự • $smsSegments tin SMS)"
                            } else ""
                            Text("Nội dung tin nhắn *$suffix")
                        },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "AI viết lại tự nhiên hơn trước 15 giây",
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = aiRewrite, onCheckedChange = { aiRewrite = it })
                    }
                }

                Text(
                    text = "Thời điểm chạy: ${fmt.format(Date(scheduledMillis))}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(
                        onClick = { scheduledMillis = System.currentTimeMillis() + 25_000L },
                        label = { Text("+25 giây (Test 15s)", fontSize = 11.sp) }
                    )
                    AssistChip(
                        onClick = { scheduledMillis = System.currentTimeMillis() + 60_000L },
                        label = { Text("+1 phút", fontSize = 11.sp) }
                    )
                    AssistChip(
                        onClick = { scheduledMillis = System.currentTimeMillis() + 15 * 60_000L },
                        label = { Text("+15 phút", fontSize = 11.sp) }
                    )
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = scheduledMillis }
                            DatePickerDialog(
                                context,
                                { _, year, month, dayOfMonth ->
                                    TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            cal.set(year, month, dayOfMonth, hourOfDay, minute, 0)
                                            scheduledMillis = cal.timeInMillis
                                        },
                                        cal.get(Calendar.HOUR_OF_DAY),
                                        cal.get(Calendar.MINUTE),
                                        true
                                    ).show()
                                },
                                cal.get(Calendar.YEAR),
                                cal.get(Calendar.MONTH),
                                cal.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        }
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Chọn Ngày/Giờ", fontSize = 11.sp)
                    }
                }

                Text("Lặp lại:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RepeatMode.entries.forEach { mode ->
                        FilterChip(
                            selected = repeatMode == mode,
                            onClick = { repeatMode = mode },
                            label = { Text(mode.labelVi, fontSize = 11.sp) }
                        )
                    }
                }

                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (target.isBlank()) {
                        validationError = "Vui lòng nhập Tên liên hệ hoặc Số điện thoại."
                        return@Button
                    }
                    if (taskType.requiresMessageContent && message.isBlank()) {
                        validationError = "Nội dung tin nhắn là bắt buộc với nhóm gửi tin."
                        return@Button
                    }
                    onConfirm(
                        ScheduledTask(
                            id = initialTask?.id ?: 0L,
                            taskType = taskType,
                            targetNameOrPhone = target.trim(),
                            messageContent = if (taskType.requiresMessageContent) message.trim() else "",
                            scheduledTimeMillis = scheduledMillis,
                            repeatMode = repeatMode,
                            aiRewrite = if (taskType.requiresMessageContent) aiRewrite else false,
                            isEnabled = initialTask?.isEnabled ?: true
                        )
                    )
                }
            ) {
                Text("Lưu lịch hẹn")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
