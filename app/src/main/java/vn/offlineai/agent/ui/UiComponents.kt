package vn.offlineai.agent.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.offlineai.agent.core.LogEntry
import vn.offlineai.agent.core.LogLevel
import vn.offlineai.agent.ui.theme.AgentAmber
import vn.offlineai.agent.ui.theme.AgentBorderSubtle
import vn.offlineai.agent.ui.theme.AgentCyan
import vn.offlineai.agent.ui.theme.AgentEmerald
import vn.offlineai.agent.ui.theme.AgentEmeraldSoft
import vn.offlineai.agent.ui.theme.AgentRose
import vn.offlineai.agent.ui.theme.AgentSurfaceCard
import vn.offlineai.agent.ui.theme.AgentSurfaceElevated

/**
 * Biểu tượng Khiên Neural AI vẽ bằng Vector Canvas đồng bộ với App Icon mới.
 */
@Composable
fun BrandShieldLogo(size: Dp = 36.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(11.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF0A192F), Color(0xFF06322C))
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(listOf(AgentEmeraldSoft, AgentCyan)),
                shape = RoundedCornerShape(11.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.68f)) {
            val w = this.size.width
            val h = this.size.height
            val shield = Path().apply {
                moveTo(w * 0.5f, h * 0.06f)
                lineTo(w * 0.88f, h * 0.24f)
                lineTo(w * 0.88f, h * 0.56f)
                cubicTo(w * 0.88f, h * 0.78f, w * 0.70f, h * 0.90f, w * 0.5f, h * 0.96f)
                cubicTo(w * 0.30f, h * 0.90f, w * 0.12f, h * 0.78f, w * 0.12f, h * 0.56f)
                lineTo(w * 0.12f, h * 0.24f)
                close()
            }
            drawPath(
                path = shield,
                brush = Brush.linearGradient(listOf(AgentEmeraldSoft, AgentCyan)),
                style = Stroke(width = 2.2.dp.toPx())
            )
            drawCircle(
                color = Color.White,
                radius = 2.6.dp.toPx(),
                center = Offset(w * 0.5f, h * 0.50f)
            )
            drawLine(
                color = AgentCyan,
                start = Offset(w * 0.5f, h * 0.26f),
                end = Offset(w * 0.5f, h * 0.72f),
                strokeWidth = 1.5.dp.toPx()
            )
            drawLine(
                color = AgentEmeraldSoft,
                start = Offset(w * 0.30f, h * 0.58f),
                end = Offset(w * 0.70f, h * 0.58f),
                strokeWidth = 1.5.dp.toPx()
            )
        }
    }
}

/**
 * Thẻ Card chuyên nghiệp với viền mảnh tinh tế và biểu tượng tiêu đề rõ ràng.
 */
@Composable
fun ProCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = AgentEmerald,
    trailingHeader: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AgentSurfaceCard),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, AgentBorderSubtle, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(15.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(accentColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (trailingHeader != null) {
                    trailingHeader()
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

/**
 * Nhãn viên thuốc hiển thị trạng thái trực tiếp trên thanh TopBar (bấm để đổi nhanh DRY_RUN).
 */
@Composable
fun ModeStatusPill(
    killSwitchActive: Boolean,
    dryRun: Boolean,
    onClick: () -> Unit
) {
    val (bg, border, fg, label) = when {
        killSwitchActive -> Quad(Color(0xFF4C0519), AgentRose, Color(0xFFFECDD3), "KILL LOCKED")
        dryRun -> Quad(Color(0xFF0C4A6E), AgentCyan, Color(0xFFBAE6FD), "DRY-RUN")
        else -> Quad(Color(0xFF064E3B), AgentEmerald, Color(0xFFA7F3D0), "LIVE THẬT")
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, border.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(border)
        )
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private data class Quad(val bg: Color, val border: Color, val fg: Color, val label: String)

@Composable
fun CompactPermissionItem(
    title: String,
    granted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AgentSurfaceElevated)
            .border(
                width = 1.dp,
                color = if (granted) AgentEmerald.copy(alpha = 0.35f) else AgentAmber.copy(alpha = 0.4f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (granted) AgentEmerald else AgentAmber)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = if (granted) "Đã bật" else "Chạm để cấp",
                fontSize = 10.5.sp,
                color = if (granted) AgentEmeraldSoft else Color(0xFFFCD34D)
            )
        }
        if (granted) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = AgentEmerald,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun ProToggleRow(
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
fun LogLineText(entry: LogEntry) {
    val color = when (entry.level) {
        LogLevel.SECURITY -> Color(0xFFFDA4AF)
        LogLevel.DRY_RUN -> AgentCyan
        LogLevel.ACTION -> AgentEmeraldSoft
        LogLevel.ERROR -> AgentRose
        LogLevel.INFO -> Color(0xFFCBD5E1)
    }
    Text(
        text = "[${entry.timestamp}][${entry.level.badge}][${entry.tag}] ${entry.message}",
        color = color,
        fontSize = 11.sp,
        lineHeight = 15.5.sp,
        fontFamily = FontFamily.Monospace
    )
}
