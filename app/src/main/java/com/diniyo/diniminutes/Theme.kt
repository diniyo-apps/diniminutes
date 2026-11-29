package com.diniyo.diniminutes

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow

/** "dark" (default), "light" or "system". Changed from Settings. */
object ThemeState {
    val mode = MutableStateFlow("dark")
}

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF04201C),
    primaryContainer = Color(0xFF123F3B),
    onPrimaryContainer = Color(0xFFB8F5EA),
    secondary = Color(0xFF8B93FF),
    onSecondary = Color(0xFF0E1033),
    secondaryContainer = Color(0xFF24284F),
    onSecondaryContainer = Color(0xFFDDE0FF),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF2B1D00),
    background = Color(0xFF0B0F17),
    onBackground = Color(0xFFE6EAF2),
    surface = Color(0xFF121826),
    onSurface = Color(0xFFE6EAF2),
    surfaceVariant = Color(0xFF1B2333),
    onSurfaceVariant = Color(0xFF9AA6BC),
    outline = Color(0xFF3A465C),
    outlineVariant = Color(0xFF232C3D),
    error = Color(0xFFFF6B81),
    onError = Color(0xFF3A0510),
    errorContainer = Color(0xFF4A1824),
    onErrorContainer = Color(0xFFFFD9DE),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0D9488),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCF5EE),
    onPrimaryContainer = Color(0xFF04332E),
    secondary = Color(0xFF4F46E5),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E2FF),
    onSecondaryContainer = Color(0xFF14164F),
    tertiary = Color(0xFFB45309),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F7FB),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE8EDF5),
    onSurfaceVariant = Color(0xFF5B677D),
    outline = Color(0xFF9AA6BC),
    outlineVariant = Color(0xFFDDE3EE),
    error = Color(0xFFDC2646),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE0E5),
    onErrorContainer = Color(0xFF4A0A18),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.Light, fontSize = 56.sp),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun DiniTheme(content: @Composable () -> Unit) {
    val mode by ThemeState.mode.collectAsState()
    val dark = when (mode) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val scheme = if (dark) DarkColors else LightColors

    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            window.statusBarColor = scheme.background.toArgb()
            window.navigationBarColor = scheme.background.toArgb()
            val c = WindowCompat.getInsetsController(window, view)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }

    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}

/** A rounded card with a thin border. Clickable when onClick is given. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val colors = CardDefaults.cardColors(containerColor = container)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = shape, colors = colors, border = border, content = content)
    } else {
        Card(modifier = modifier, shape = shape, colors = colors, border = border, content = content)
    }
}

/** Small rounded label such as "Minutes ready". */
@Composable
fun Pill(text: String, color: Color) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.16f)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** A microphone drawn with shapes, so no icon library is needed. */
@Composable
fun MicGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bodyW = w * 0.32f
        val bodyH = h * 0.5f
        drawRoundRect(
            color = color,
            topLeft = Offset((w - bodyW) / 2f, h * 0.06f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW / 2f, bodyW / 2f),
        )
        val line = w * 0.07f
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.2f),
            size = Size(w * 0.56f, h * 0.5f),
            style = Stroke(width = line, cap = StrokeCap.Round),
        )
        drawLine(color, Offset(w / 2f, h * 0.7f), Offset(w / 2f, h * 0.88f), strokeWidth = line, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.36f, h * 0.9f), Offset(w * 0.64f, h * 0.9f), strokeWidth = line, cap = StrokeCap.Round)
    }
}
