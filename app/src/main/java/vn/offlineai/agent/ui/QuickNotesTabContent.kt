package vn.offlineai.agent.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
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
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import vn.offlineai.agent.data.MissedNotificationEntity
import vn.offlineai.agent.data.QuickNoteCategory
import vn.offlineai.agent.data.QuickNoteEntity
import vn.offlineai.agent.ui.theme.AgentAmber
import vn.offlineai.agent.ui.theme.AgentCyan
import vn.offlineai.agent.ui.theme.AgentEmerald
import vn.offlineai.agent.ui.theme.AgentIndigo
import vn.offlineai.agent.ui.theme.AgentSurfaceElevated
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickNotesTabContent(
    notes: List<QuickNoteEntity>,
    missedNotifications: List<MissedNotificationEntity>,
    onDeleteNote: (QuickNoteEntity) -> Unit,
    onClearAllNotes: () -> Unit,
    onMarkMissedReviewed: () -> Unit,
    onSimulateTrackingNotif: () -> Unit,
    onSimulateAppointmentNotif: () -> Unit
) {
    val context = LocalContext.current
    var selectedCategory by rememberSaveable { mutableStateOf<QuickNoteCategory?>(null) }

    val filteredNotes = remember(notes, selectedCategory) {
        if (selectedCategory == null) notes else notes.filter { it.category == selectedCategory }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ProCard(
            title = "Ghi chú nhanh & Offline Parser",
            subtitle = "Tự động tách mã vận đơn (Shopee, Lazada, GHTK, J&T...), OTP giao hàng và lịch hẹn từ thông báo.",
            icon = Icons.Default.LocalShipping,
            accentColor = AgentCyan,
            trailingHeader = {
                if (notes.isNotEmpty()) {
                    TextButton(onClick = onClearAllNotes) {
                        Text("Xóa hết", fontSize = 11.5.sp)
                    }
                }
            }
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(onClick = onSimulateTrackingNotif) {
                    Text("Test bắt Đơn Shopee & OTP", fontSize = 11.5.sp)
                }
                OutlinedButton(onClick = onSimulateAppointmentNotif) {
                    Text("Test bắt Lịch hẹn 19h30", fontSize = 11.5.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("Tất cả (${notes.size})", fontSize = 11.5.sp) }
                )
                QuickNoteCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.labelVi, fontSize = 11.5.sp) }
                    )
                }
            }
        }

        if (filteredNotes.isEmpty()) {
            ProCard(
                title = "Chưa có mục nào được lưu",
                subtitle = "Khi có tin nhắn giao hàng hoặc hẹn lịch gửi tới điện thoại, Agent sẽ tự tách mã tại đây.",
                icon = Icons.Default.BookmarkAdded,
                accentColor = AgentEmerald
            ) {
                Text(
                    text = "Mẹo: Bạn có thể bấm 2 nút 'Test bắt Đơn Shopee' hoặc 'Test bắt Lịch hẹn' phía trên để xem cách Offline Parser hoạt động ngay lập tức.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
            filteredNotes.forEach { item ->
                val accent = when (item.category) {
                    QuickNoteCategory.TRACKING -> AgentEmerald
                    QuickNoteCategory.DELIVERY_OTP -> AgentAmber
                    QuickNoteCategory.APPOINTMENT -> AgentCyan
                    QuickNoteCategory.CLIPBOARD_NOTE -> AgentIndigo
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(13.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.category.labelVi.uppercase(),
                            color = accent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(accent.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = item.carrierOrSource,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = fmt.format(Date(item.createdAtMillis)),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = item.extractedCodeOrTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (item.category == QuickNoteCategory.TRACKING ||
                            item.category == QuickNoteCategory.DELIVERY_OTP
                        ) FontFamily.Monospace else FontFamily.Default
                    )

                    if (item.rawSummary.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = item.rawSummary,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("QuickNote", item.extractedCodeOrTitle))
                                Toast.makeText(context, "Đã sao chép: ${item.extractedCodeOrTitle}", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Copy", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val begin = item.eventTimeMillis ?: (System.currentTimeMillis() + 3600_000L)
                                    val calIntent = Intent(Intent.ACTION_INSERT).apply {
                                        data = CalendarContract.Events.CONTENT_URI
                                        putExtra(CalendarContract.Events.TITLE, item.extractedCodeOrTitle)
                                        putExtra(CalendarContract.Events.DESCRIPTION, item.rawSummary)
                                        if (item.eventLocation.isNotBlank()) {
                                            putExtra(CalendarContract.Events.EVENT_LOCATION, item.eventLocation)
                                        }
                                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 3600_000L)
                                    }
                                    context.startActivity(calIntent)
                                }.onFailure {
                                    Toast.makeText(context, "Không tìm thấy ứng dụng Lịch trên máy.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Thêm vào Lịch", fontSize = 12.sp)
                        }

                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteNote(item) }) {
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

        // Bảng tóm tắt các tin nhắn đã bỏ lỡ (khi đi đường / Focus Mode / về Wi-Fi nhà)
        ProCard(
            title = "Tin nhắn chờ xem lại (${missedNotifications.size})",
            subtitle = "Gom tự động trong giờ Focus Mode (20:00–22:00) hoặc trước khi về Wi-Fi nhà.",
            icon = Icons.Default.NotificationsPaused,
            accentColor = AgentIndigo,
            trailingHeader = {
                if (missedNotifications.isNotEmpty()) {
                    TextButton(onClick = onMarkMissedReviewed) {
                        Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Đã xem", fontSize = 11.5.sp)
                    }
                }
            }
        ) {
            if (missedNotifications.isEmpty()) {
                Text(
                    "Không có tin nhắn tồn đọng nào chưa xem.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                missedNotifications.take(15).forEachIndexed { idx, m ->
                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(AgentSurfaceElevated)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${m.sender} (${fmt.format(Date(m.createdAtMillis))})", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text(m.content, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
