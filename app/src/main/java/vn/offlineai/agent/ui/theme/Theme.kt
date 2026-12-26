package vn.offlineai.agent.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// Bảng màu chuyên nghiệp: Obsidian Midnight + Emerald AI + Sky Cyan + Indigo Coach
val AgentEmerald = Color(0xFF10B981)
val AgentEmeraldSoft = Color(0xFF34D399)
val AgentCyan = Color(0xFF38BDF8)
val AgentIndigo = Color(0xFF818CF8)
val AgentAmber = Color(0xFFF59E0B)
val AgentRose = Color(0xFFF43F5E)
val AgentBgDeep = Color(0xFF070B14)
val AgentSurfaceCard = Color(0xFF0F1626)
val AgentSurfaceElevated = Color(0xFF172033)
val AgentBorderSubtle = Color(0xFF1E2B42)

private val ProfessionalDarkScheme = darkColorScheme(
    primary = AgentEmerald,
    onPrimary = Color(0xFF022417),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = AgentCyan,
    onSecondary = Color(0xFF06253A),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = AgentIndigo,
    onTertiary = Color(0xFF13163B),
    tertiaryContainer = Color(0xFF312E81),
    onTertiaryContainer = Color(0xFFE0E7FF),
    error = AgentRose,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF4C0519),
    onErrorContainer = Color(0xFFFECDD3),
    background = AgentBgDeep,
    onBackground = Color(0xFFF1F5F9),
    surface = AgentSurfaceCard,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = AgentSurfaceElevated,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = AgentBorderSubtle
)

private val AgentTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 11.5.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 15.sp
    )
)

@Composable
fun OfflineAgentTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = AgentBgDeep.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color(0xFF0A101E).toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = ProfessionalDarkScheme,
        typography = AgentTypography,
        content = content
    )
}
