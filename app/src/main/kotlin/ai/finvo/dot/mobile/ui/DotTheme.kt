package ai.finvo.dot.mobile.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import ai.finvo.dot.mobile.R
import ai.finvo.dot.mobile.core.DotAgentToolStep
import ai.finvo.dot.mobile.core.DotAppearancePreference
import ai.finvo.dot.mobile.core.DotChatAttachment
import ai.finvo.dot.mobile.core.DotChatMarkdownBlock
import ai.finvo.dot.mobile.core.DotChatMarkdownParser
import ai.finvo.dot.mobile.core.DotChatMessage
import ai.finvo.dot.mobile.core.DotChoiceOption
import ai.finvo.dot.mobile.core.DotLiveStreamState
import ai.finvo.dot.mobile.core.DotStoreViewModel
import ai.finvo.dot.mobile.core.DotUIWidget
import kotlinx.coroutines.launch

val DotEditorialSerifFamily = FontFamily(
    Font(R.font.dot_editorial_serif_regular, FontWeight.Normal),
    Font(R.font.dot_editorial_serif_regular, FontWeight.Medium)
)

@Immutable
data class DotPalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val cardFront: Color,
    val subtleFill: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val inkGhost: Color,
    val borderStrong: Color,
    val hairline: Color,
    val tabInactive: Color,
    val statusRun: Color,
    val statusWait: Color,
    val statusDone: Color,
    val statusOverdue: Color,
    val proactiveInk: Color,
    val proactiveInkDim: Color,
    val proactiveBorder: Color,
    val proactiveSurface: Color,
    val proactiveHalo: Color,
    val cardShadow: Color,
    val capsuleBg: Color,
    val capsuleText: Color
) {
    fun statusColor(state: String): Color = when (state.lowercase()) {
        "ai-focus", "ai-inline", "proactive" -> proactiveInk
        "wait", "paused", "pending", "stuck" -> statusWait
        "run", "running", "active" -> statusRun
        "done", "connected", "ready", "executed", "confirmed" -> statusDone
        "overdue", "error", "failed" -> statusOverdue
        else -> inkTertiary
    }

    val wisteriaGlowStops: List<Color>
        get() = listOf(
            Color(0xFF7E57C2),
            Color(0xFFC46D9E),
            Color(0xFFD99B52),
            Color(0xFF5E54B8),
            Color(0xFF7E57C2)
        )

    companion object {
        val XuanLight = DotPalette(
            isDark = false,
            canvas = Color(0xFFF6F4EF),
            card = Color(0xFFFDFCF9),
            cardFront = Color(0xFFFFFFFF),
            subtleFill = Color(0x0D1A1916),
            inkPrimary = Color(0xFF1A1916),
            inkSecondary = Color(0xFF5B5852),
            inkTertiary = Color(0xFF88847C),
            inkGhost = Color(0x471A1916),
            borderStrong = Color(0x1C1A1916),
            hairline = Color(0x121A1916),
            tabInactive = Color(0xFF9C9890),
            statusRun = Color(0xFF2B5B8C),
            statusWait = Color(0xFFA66318),
            statusDone = Color(0xFF2E7250),
            statusOverdue = Color(0xFFB43B2E),
            proactiveInk = Color(0xFF5E4799),
            proactiveInkDim = Color(0x8C5E4799),
            proactiveBorder = Color(0x425E4799),
            proactiveSurface = Color(0x0E5E4799),
            proactiveHalo = Color(0x3D5E4799),
            cardShadow = Color(0x141A1916),
            capsuleBg = Color(0xFF1A1916),
            capsuleText = Color(0xFFF6F4EF)
        )

        val NightStudy = DotPalette(
            isDark = true,
            canvas = Color(0xFF141413),
            card = Color(0xFF1D1C1A),
            cardFront = Color(0xFF23221F),
            subtleFill = Color(0x12F0EDE6),
            inkPrimary = Color(0xFFF0EDE6),
            inkSecondary = Color(0xFFA8A39A),
            inkTertiary = Color(0xFF6E6A63),
            inkGhost = Color(0x47F0EDE6),
            borderStrong = Color(0x1FF0EDE6),
            hairline = Color(0x12F0EDE6),
            tabInactive = Color(0xFF6E6A63),
            statusRun = Color(0xFF649CD4),
            statusWait = Color(0xFFD49546),
            statusDone = Color(0xFF58A878),
            statusOverdue = Color(0xFFE06558),
            proactiveInk = Color(0xFF9D82E0),
            proactiveInkDim = Color(0x949D82E0),
            proactiveBorder = Color(0x479D82E0),
            proactiveSurface = Color(0x179D82E0),
            proactiveHalo = Color(0x429D82E0),
            cardShadow = Color(0x52000000),
            capsuleBg = Color(0xFFF0EDE6),
            capsuleText = Color(0xFF141413)
        )
    }
}

@Composable
fun rememberDotPalette(preference: DotAppearancePreference): DotPalette {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (preference) {
        DotAppearancePreference.LIGHT -> false
        DotAppearancePreference.DARK -> true
        DotAppearancePreference.SYSTEM -> systemDark
    }
    return if (useDark) DotPalette.NightStudy else DotPalette.XuanLight
}

fun dotEditorialTextStyle(size: TextUnit, color: Color, lineHeight: TextUnit = TextUnit.Unspecified): TextStyle =
    TextStyle(
        fontFamily = DotEditorialSerifFamily,
        fontSize = size,
        fontWeight = FontWeight.Normal,
        color = color,
        lineHeight = if (lineHeight == TextUnit.Unspecified) size * 1.32f else lineHeight,
        fontFeatureSettings = "tnum"
    )

fun dotBodyStyle(
    size: TextUnit = 13.5.sp,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    tabular: Boolean = true,
    lineHeight: TextUnit = TextUnit.Unspecified
): TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = size,
    fontWeight = weight,
    color = color,
    lineHeight = if (lineHeight == TextUnit.Unspecified) size * 1.42f else lineHeight,
    fontFeatureSettings = if (tabular) "tnum" else null
)

// MARK: - Lightweight Canvas Glyphs (Zero Material Icons dependency bloat)

@Composable
fun DotIconClose(tint: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.24f
        val sw = (size.toPx() * 0.11f).coerceAtLeast(1.3.dp.toPx())
        drawLine(tint, Offset(pad, pad), Offset(w - pad, h - pad), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w - pad, pad), Offset(pad, h - pad), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DotIconCheck(tint: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (size.toPx() * 0.12f).coerceAtLeast(1.3.dp.toPx())
        val path = Path().apply {
            moveTo(w * 0.20f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.76f)
            lineTo(w * 0.82f, h * 0.26f)
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DotIconChevronRight(tint: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (size.toPx() * 0.11f).coerceAtLeast(1.2.dp.toPx())
        val path = Path().apply {
            moveTo(w * 0.36f, h * 0.22f)
            lineTo(w * 0.68f, h * 0.50f)
            lineTo(w * 0.36f, h * 0.78f)
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DotIconChevronDown(tint: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (size.toPx() * 0.11f).coerceAtLeast(1.2.dp.toPx())
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.78f, h * 0.36f)
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DotIconBack(tint: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.6.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.64f, h * 0.22f)
            lineTo(w * 0.32f, h * 0.50f)
            lineTo(w * 0.64f, h * 0.78f)
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DotIconPlus(tint: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.4.dp.toPx()
        drawLine(tint, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DotIconMic(tint: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.35f, h * 0.14f),
            size = Size(w * 0.30f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.15f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.23f, h * 0.32f),
            size = Size(w * 0.54f, h * 0.38f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.86f), Offset(w * 0.66f, h * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
fun DotIconPhoto(tint: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.20f),
            size = Size(w * 0.72f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.12f),
            style = stroke
        )
        drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.36f, h * 0.40f))
        val ridge = Path().apply {
            moveTo(w * 0.22f, h * 0.72f)
            lineTo(w * 0.44f, h * 0.52f)
            lineTo(w * 0.58f, h * 0.64f)
            lineTo(w * 0.70f, h * 0.46f)
            lineTo(w * 0.80f, h * 0.72f)
        }
        drawPath(ridge, tint, style = stroke)
    }
}

@Composable
fun DotIconSend(tint: Color, size: Dp = 15.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arrow = Path().apply {
            moveTo(w * 0.50f, h * 0.80f)
            lineTo(w * 0.50f, h * 0.20f)
            moveTo(w * 0.24f, h * 0.44f)
            lineTo(w * 0.50f, h * 0.20f)
            lineTo(w * 0.76f, h * 0.44f)
        }
        drawPath(arrow, tint, style = stroke)
    }
}

@Composable
fun DotIconQr(tint: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(tint, Offset(w * 0.14f, h * 0.14f), Size(w * 0.28f, h * 0.28f), CornerRadius(2.dp.toPx()), style = stroke)
        drawRoundRect(tint, Offset(w * 0.58f, h * 0.14f), Size(w * 0.28f, h * 0.28f), CornerRadius(2.dp.toPx()), style = stroke)
        drawRoundRect(tint, Offset(w * 0.14f, h * 0.58f), Size(w * 0.28f, h * 0.28f), CornerRadius(2.dp.toPx()), style = stroke)
        drawLine(tint, Offset(w * 0.60f, h * 0.60f), Offset(w * 0.84f, h * 0.60f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.60f, h * 0.82f), Offset(w * 0.84f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.72f, h * 0.60f), Offset(w * 0.72f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
fun DotIconOutlineCircle(tint: Color, size: Dp = 11.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        drawCircle(
            color = tint,
            radius = this.size.minDimension * 0.34f,
            style = Stroke(width = 1.1.dp.toPx())
        )
    }
}

// MARK: - Scheme A 6-state 2D Dot Indicator & Category Glyphs

@Composable
fun DotPulseIndicator(
    state: String,
    size: Dp = 6.5.dp,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val normalized = state.lowercase()
    val isAiFocus = normalized == "ai-focus" || normalized == "proactive"
    val isAiInline = normalized == "ai-inline"
    val isPulsing = normalized == "run" || normalized == "running" || normalized == "active" ||
        normalized == "wait" || normalized == "paused" || normalized == "pending" || isAiFocus

    val infiniteTransition = rememberInfiniteTransition(label = "dotPulse")
    val pulsePhase by if (isPulsing) {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isAiFocus) 2200 else 1900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulse"
        )
    } else {
        remember { mutableStateOf(0f) }
    }

    val spinDeg by if (isAiFocus || isAiInline) {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "spin"
        )
    } else {
        remember { mutableStateOf(0f) }
    }

    val solidColor = palette.statusColor(normalized)
    val glowStops = palette.wisteriaGlowStops

    Canvas(modifier = modifier.size(size * 2.1f)) {
        val radius = size.toPx() / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)

        if (isPulsing) {
            val ringRadius = radius * (1.1f + pulsePhase * 1.0f)
            val ringAlpha = (1f - pulsePhase) * if (isAiFocus) 0.42f else 0.34f
            val ringColor = if (isAiFocus) Color(0xFF9D82E0) else solidColor
            drawCircle(
                color = ringColor.copy(alpha = ringAlpha),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        if (isAiFocus || isAiInline) {
            rotate(degrees = spinDeg, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(colors = glowStops, center = center),
                    radius = radius,
                    center = center
                )
            }
        } else {
            drawCircle(
                color = solidColor,
                radius = radius,
                center = center
            )
        }
    }
}

@Composable
fun DotScheduleCategoryIcon(
    iconKey: String,
    tint: Color,
    size: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (iconKey.lowercase()) {
            "work", "briefcase" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.30f),
                    size = Size(w * 0.72f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.10f),
                    style = stroke
                )
                val handle = Path().apply {
                    moveTo(w * 0.36f, h * 0.30f)
                    lineTo(w * 0.36f, h * 0.18f)
                    lineTo(w * 0.64f, h * 0.18f)
                    lineTo(w * 0.64f, h * 0.30f)
                }
                drawPath(handle, tint, style = stroke)
            }
            "life", "coffee" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, h * 0.34f),
                    size = Size(w * 0.50f, h * 0.44f),
                    cornerRadius = CornerRadius(w * 0.10f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.84f), Offset(w * 0.76f, h * 0.84f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                val ear = Path().apply {
                    moveTo(w * 0.70f, h * 0.42f)
                    lineTo(w * 0.84f, h * 0.42f)
                    lineTo(w * 0.84f, h * 0.64f)
                    lineTo(w * 0.70f, h * 0.64f)
                }
                drawPath(ear, tint, style = stroke)
            }
            "birthday", "gift" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.18f, h * 0.36f),
                    size = Size(w * 0.64f, h * 0.48f),
                    cornerRadius = CornerRadius(w * 0.08f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.36f), Offset(w * 0.86f, h * 0.36f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.36f), Offset(w * 0.50f, h * 0.84f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                val bow = Path().apply {
                    moveTo(w * 0.34f, h * 0.20f)
                    lineTo(w * 0.50f, h * 0.36f)
                    lineTo(w * 0.66f, h * 0.20f)
                }
                drawPath(bow, tint, style = stroke)
            }
            "admin", "doc" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.22f, h * 0.14f),
                    size = Size(w * 0.56f, h * 0.72f),
                    cornerRadius = CornerRadius(w * 0.08f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.36f, h * 0.38f), Offset(w * 0.64f, h * 0.38f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.56f), Offset(w * 0.60f, h * 0.56f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            else -> {
                drawCircle(color = tint, radius = w * 0.14f, center = Offset(w * 0.5f, h * 0.36f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.50f, h * 0.84f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
    }
}

// MARK: - Editorial Typography & Controls

@Composable
fun DotEditorialGreeting(
    leadMuted: String,
    mainLine: String,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { heading() },
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = leadMuted,
            style = dotEditorialTextStyle(size = 18.sp, color = palette.inkTertiary, lineHeight = 25.sp)
        )
        Text(
            text = mainLine,
            style = dotEditorialTextStyle(size = 22.5.sp, color = palette.inkPrimary, lineHeight = 31.sp)
        )
    }
}

data class DotInlineDotsSegment(
    val state: String,
    val dotCount: Int,
    val text: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DotInlineStatusGreeting(
    leadMuted: String,
    segments: List<DotInlineDotsSegment>,
    emptyMainLine: String,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { heading() },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = leadMuted,
            style = dotEditorialTextStyle(size = 18.sp, color = palette.inkTertiary, lineHeight = 25.sp)
        )
        val active = segments.filter { it.dotCount > 0 && it.text.isNotBlank() }
        if (active.isEmpty()) {
            Text(
                text = emptyMainLine,
                style = dotEditorialTextStyle(size = 22.5.sp, color = palette.inkPrimary, lineHeight = 31.sp)
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                active.forEachIndexed { idx, seg ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(seg.dotCount.coerceIn(1, 3)) {
                                DotPulseIndicator(state = seg.state, size = 5.5.dp, palette = palette)
                            }
                        }
                        Text(
                            text = if (idx < active.lastIndex) "${seg.text}，" else "${seg.text}。",
                            style = dotEditorialTextStyle(size = 21.sp, color = palette.inkPrimary, lineHeight = 29.sp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DotSectionHeader(
    title: String,
    palette: DotPalette,
    trailing: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary, weight = FontWeight.Medium)
        )
        if (!trailing.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = trailing,
                style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
            )
        }
        Spacer(Modifier.weight(1f))
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Text(
                text = actionLabel,
                style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary, weight = FontWeight.Medium),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun Modifier.dotPrimarySurfaceCard(palette: DotPalette, cornerRadius: Dp = 18.dp): Modifier =
    this
        .shadow(
            elevation = if (palette.isDark) 4.dp else 2.dp,
            shape = RoundedCornerShape(cornerRadius),
            spotColor = palette.cardShadow
        )
        .clip(RoundedCornerShape(cornerRadius))
        .background(palette.cardFront)
        .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(cornerRadius))

@Composable
fun DotPrimaryCapsule(
    title: String,
    enabled: Boolean = true,
    palette: DotPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = { if (enabled) onClick() },
        enabled = enabled,
        shape = CircleShape,
        color = if (enabled) palette.capsuleBg else palette.subtleFill,
        modifier = modifier
    ) {
        Text(
            text = title,
            style = dotBodyStyle(
                size = 13.sp,
                color = if (enabled) palette.capsuleText else palette.inkTertiary,
                weight = FontWeight.Medium
            ),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun DotSecondaryCapsule(
    title: String,
    palette: DotPalette,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = { if (enabled) onClick() },
        enabled = enabled,
        shape = CircleShape,
        color = palette.card,
        border = BorderStroke(1.dp, palette.borderStrong),
        modifier = modifier
    ) {
        Text(
            text = title,
            style = dotBodyStyle(
                size = 12.5.sp,
                color = if (enabled) palette.inkPrimary else palette.inkTertiary,
                weight = FontWeight.Normal
            ),
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
        )
    }
}

@Composable
fun DotLinkButton(
    title: String,
    palette: DotPalette,
    color: Color = palette.inkSecondary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = dotBodyStyle(size = 12.5.sp, color = color, weight = FontWeight.Medium),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp)
    )
}

@Composable
fun DotSwitchControl(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: DotPalette,
    onText: String = "已开启",
    offText: String = "暂不连",
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.statusDone.copy(alpha = 0.16f) else palette.subtleFill,
        label = "switchTrack"
    )
    val dotColor by animateColorAsState(
        targetValue = if (checked) palette.statusDone else palette.inkTertiary,
        label = "switchDot"
    )
    Surface(
        onClick = { onCheckedChange(!checked) },
        shape = CircleShape,
        color = trackColor,
        border = BorderStroke(1.dp, if (checked) palette.statusDone.copy(alpha = 0.4f) else palette.borderStrong),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = if (checked) onText else offText,
                style = dotBodyStyle(
                    size = 11.5.sp,
                    color = if (checked) palette.statusDone else palette.inkSecondary,
                    weight = FontWeight.Medium
                )
            )
        }
    }
}

@Composable
fun DotInlineBlankDropdown(
    value: String,
    options: List<Pair<String, String>>,
    palette: DotPalette,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = options.firstOrNull { it.first == value }?.second ?: value

    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(palette.subtleFill)
                .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Text(
                text = currentLabel,
                style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
            )
            DotIconChevronDown(tint = palette.inkTertiary, size = 12.dp)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(palette.cardFront)
        ) {
            options.forEach { (key, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = dotBodyStyle(
                                size = 13.sp,
                                color = palette.inkPrimary,
                                weight = if (key == value) FontWeight.SemiBold else FontWeight.Normal
                            )
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(key)
                    }
                )
            }
        }
    }
}

@Composable
fun DotOperationFeedbackBanner(
    hint: String?,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !hint.isNullOrBlank(),
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(180)),
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = palette.cardFront,
            border = BorderStroke(1.dp, palette.borderStrong),
            shadowElevation = 4.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                DotPulseIndicator(state = "done", size = 5.5.dp, palette = palette)
                Text(
                    text = hint.orEmpty(),
                    style = dotBodyStyle(size = 12.sp, color = palette.inkPrimary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// MARK: - Tool Strip, Rich Markdown, Widgets & Chat Message Rows

@Composable
fun DotToolPulseStrip(
    steps: List<DotAgentToolStep>,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val summary = remember(steps) { ai.finvo.dot.mobile.core.DotColleagueToolSummary.summarize(steps) }
    val indicatorState = when {
        summary.isRunning -> "run"
        summary.hasWait -> "wait"
        else -> "done"
    }
    val canExpand = steps.size > 1 || steps.any { !it.detail.isNullOrBlank() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.subtleFill)
            .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(12.dp))
            .clickable(enabled = canExpand) { expanded = !expanded }
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            DotPulseIndicator(state = indicatorState, size = 5.5.dp, palette = palette)
            Text(
                text = summary.headline,
                style = dotBodyStyle(
                    size = 11.5.sp,
                    color = if (summary.isRunning) palette.inkSecondary else palette.inkTertiary,
                    weight = if (summary.isRunning) FontWeight.Medium else FontWeight.Normal
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (summary.isRunning && steps.size > 1) {
                Text(
                    text = "${steps.size} 步",
                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                )
            }
            if (canExpand) {
                if (expanded) {
                    DotIconChevronDown(tint = palette.inkTertiary, size = 10.dp)
                } else {
                    DotIconChevronRight(tint = palette.inkTertiary, size = 10.dp)
                }
            }
        }

        AnimatedVisibility(visible = expanded && canExpand) {
            Column(
                modifier = Modifier.padding(top = 3.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                steps.forEach { step ->
                    val state = when (step.status.lowercase()) {
                        "done", "completed" -> "done"
                        "error", "failed" -> "overdue"
                        "waiting", "wait" -> "wait"
                        else -> "run"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        DotPulseIndicator(state = state, size = 4.5.dp, palette = palette)
                        Text(
                            text = step.label.ifBlank { "执行中" },
                            style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val detail = step.detail
                        if (!detail.isNullOrBlank()) {
                            Text(
                                text = detail,
                                style = dotBodyStyle(size = 10.5.sp, color = palette.inkTertiary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

fun buildRichInlineText(
    raw: String,
    inkPrimary: Color,
    linkColor: Color,
    subtleFill: Color,
    onOpenUrl: ((String) -> Unit)? = null
): AnnotatedString {
    val clean = raw.trimEnd()
    return buildAnnotatedString {
        var i = 0
        val urlRegex = Regex("""https?://[^\s\)\]>]+""")
        while (i < clean.length) {
            if (clean.startsWith("**", i)) {
                val end = clean.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = inkPrimary))
                    append(clean.substring(i + 2, end))
                    pop()
                    i = end + 2
                    continue
                }
            }
            if (clean.startsWith("~~", i)) {
                val end = clean.indexOf("~~", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    append(clean.substring(i + 2, end))
                    pop()
                    i = end + 2
                    continue
                }
            }
            if (clean[i] == '`') {
                val end = clean.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(background = subtleFill, color = inkPrimary, fontWeight = FontWeight.Medium))
                    append(" ${clean.substring(i + 1, end)} ")
                    pop()
                    i = end + 1
                    continue
                }
            }
            if (clean[i] == '[') {
                val closeBracket = clean.indexOf("](", i + 1)
                if (closeBracket > i + 1) {
                    val closeParen = clean.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = clean.substring(i + 1, closeBracket)
                        val url = clean.substring(closeBracket + 2, closeParen)
                        pushLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                                linkInteractionListener = onOpenUrl?.let { cb -> { cb(url) } }
                            )
                        )
                        append(label)
                        pop()
                        i = closeParen + 1
                        continue
                    }
                }
            }
            if (clean[i] == '*') {
                val end = clean.indexOf('*', i + 1)
                if (end > i + 1 && clean.getOrNull(i + 1) != ' ') {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(clean.substring(i + 1, end))
                    pop()
                    i = end + 1
                    continue
                }
            }
            val urlMatch = urlRegex.matchAt(clean, i)
            if (urlMatch != null) {
                val url = urlMatch.value.trimEnd('.', ',', ';', '。', '，')
                pushLink(
                    LinkAnnotation.Url(
                        url = url,
                        styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                        linkInteractionListener = onOpenUrl?.let { cb -> { cb(url) } }
                    )
                )
                append(url)
                pop()
                i += url.length
                continue
            }
            append(clean[i])
            i++
        }
    }
}

@Composable
fun DotChatMarkdownView(
    markdown: String,
    isStreaming: Boolean = false,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val openUrl: (String) -> Unit = remember(context) {
        { url ->
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    val blocks = remember(markdown, isStreaming) { DotChatMarkdownParser.parseBlocks(markdown, isStreaming) }

    SelectionContainer {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEachIndexed { idx, block ->
                when (block) {
                    is DotChatMarkdownBlock.Heading -> {
                        val size = when (block.level) {
                            1 -> 18.sp
                            2 -> 16.sp
                            else -> 14.5.sp
                        }
                        Text(
                            text = buildRichInlineText(block.text, palette.inkPrimary, palette.statusRun, palette.subtleFill, openUrl),
                            style = dotEditorialTextStyle(size = size, color = palette.inkPrimary)
                        )
                    }
                    is DotChatMarkdownBlock.Callout -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.subtleFill)
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.5.dp)
                                    .height(18.dp)
                                    .background(palette.proactiveInk, CircleShape)
                            )
                            Text(
                                text = buildRichInlineText(block.text, palette.inkPrimary, palette.statusRun, palette.subtleFill, openUrl),
                                style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary)
                            )
                        }
                    }
                    is DotChatMarkdownBlock.ListGroup -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            block.items.forEach { item ->
                                Row(
                                    modifier = Modifier.padding(start = (item.indentLevel * 14).dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = if (item.bullet.isBlank()) "•" else item.bullet,
                                        style = dotBodyStyle(size = 13.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium)
                                    )
                                    Text(
                                        text = buildRichInlineText(item.text, palette.inkPrimary, palette.statusRun, palette.subtleFill, openUrl),
                                        style = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, lineHeight = 20.sp),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                    is DotChatMarkdownBlock.CodeBlock -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.card,
                            border = BorderStroke(1.dp, palette.hairline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = block.text,
                                style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 18.sp),
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(11.dp)
                            )
                        }
                    }
                    is DotChatMarkdownBlock.Divider -> {
                        HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(vertical = 2.dp))
                    }
                    is DotChatMarkdownBlock.Paragraph -> {
                        val annotated = buildRichInlineText(
                            block.text,
                            palette.inkPrimary,
                            palette.statusRun,
                            palette.subtleFill,
                            openUrl
                        )
                        val isLast = idx == blocks.lastIndex
                        Text(
                            text = if (isStreaming && isLast) buildAnnotatedString {
                                append(annotated)
                                append(" ▍")
                            } else {
                                annotated
                            },
                            style = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, lineHeight = 20.5.sp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DotMessageWidgetsStack(
    messageId: String?,
    dossierId: String?,
    widgets: List<DotUIWidget>,
    store: DotStoreViewModel,
    palette: DotPalette
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        widgets.forEach { widget ->
            when (widget.kind) {
                "choice_chips" -> {
                    val options = widget.options.orEmpty()
                    val selectedId = widget.selectedOptionId
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        options.forEach { opt ->
                            val isPicked = selectedId == opt.id
                            Surface(
                                onClick = { store.selectChoiceChip(messageId, dossierId, widget.id, opt) },
                                shape = CircleShape,
                                color = if (isPicked) palette.capsuleBg else palette.card,
                                border = BorderStroke(1.dp, if (isPicked) palette.capsuleBg else palette.borderStrong)
                            ) {
                                Text(
                                    text = opt.label,
                                    style = dotBodyStyle(
                                        size = 12.sp,
                                        color = if (isPicked) palette.capsuleText else palette.inkPrimary,
                                        weight = if (isPicked) FontWeight.Medium else FontWeight.Normal
                                    ),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                "checklist" -> {
                    val items = widget.items.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items.forEach { step ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (step.isInProgress) {
                                        DotPulseIndicator(state = "run", size = 5.dp, palette = palette)
                                    } else if (step.checked) {
                                        DotIconCheck(tint = palette.statusDone, size = 12.dp)
                                    } else {
                                        DotIconOutlineCircle(tint = palette.inkGhost, size = 12.dp)
                                    }
                                    Text(
                                        text = step.text,
                                        style = dotBodyStyle(
                                            size = 12.5.sp,
                                            color = if (step.checked) palette.inkTertiary else palette.inkPrimary
                                        ).copy(textDecoration = if (step.checked) TextDecoration.LineThrough else null)
                                    )
                                }
                            }
                        }
                    }
                }
                "draft_tuner" -> {
                    val presets = widget.presets ?: listOf(
                        DotChoiceOption(id = "short", label = "更短一点"),
                        DotChoiceOption(id = "warm", label = "再温和些"),
                        DotChoiceOption(id = "direct", label = "更果断")
                    )
                    val targetDossierId = dossierId ?: widget.dossierId
                    if (!targetDossierId.isNullOrBlank()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            presets.forEach { preset ->
                                DotSecondaryCapsule(
                                    title = preset.label,
                                    palette = palette,
                                    onClick = { store.tuneDraft(targetDossierId, preset.id) }
                                )
                            }
                        }
                    }
                }
                "action_confirm" -> {
                    val status = widget.status ?: "pending"
                    val actionId = widget.actionId.orEmpty()
                    val uiState by store.uiState.collectAsState()
                    val isExecuting = actionId.isNotEmpty() && actionId in uiState.executingActionIds
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.cardFront,
                        border = BorderStroke(
                            1.dp,
                            when {
                                status == "executed" || status == "confirmed" -> palette.statusDone.copy(alpha = 0.35f)
                                status == "pending" -> palette.statusWait.copy(alpha = 0.45f)
                                else -> palette.borderStrong
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                DotPulseIndicator(
                                    state = when {
                                        status == "executed" || status == "confirmed" -> "done"
                                        status == "cancelled" -> "quiet"
                                        isExecuting -> "run"
                                        else -> "wait"
                                    },
                                    size = 6.dp,
                                    palette = palette
                                )
                                Text(
                                    text = if (isExecuting) "正在本机落盘…" else (widget.title ?: "需要你拍板执行"),
                                    style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium)
                                )
                            }
                            if (!widget.subtitle.isNullOrBlank()) {
                                Text(
                                    text = widget.subtitle,
                                    style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary)
                                )
                            }
                            val fields = widget.fields.orEmpty()
                            if (fields.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    fields.forEach { f ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(f.label, style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                                            Text(f.value, style = dotBodyStyle(size = 11.5.sp, color = palette.inkPrimary))
                                        }
                                    }
                                }
                            }
                            if (status == "pending") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DotPrimaryCapsule(
                                        title = if (isExecuting) "落盘中…" else (widget.primaryLabel ?: "准奏执行"),
                                        enabled = !isExecuting,
                                        palette = palette,
                                        onClick = { store.confirmActionWidget(widget) }
                                    )
                                    DotSecondaryCapsule(
                                        title = "取消",
                                        enabled = !isExecuting,
                                        palette = palette,
                                        onClick = { store.cancelActionWidget(widget) }
                                    )
                                }
                            } else {
                                Text(
                                    text = widget.receiptText ?: if (status == "cancelled") "已取消" else "已核验落盘",
                                    style = dotBodyStyle(
                                        size = 11.5.sp,
                                        color = if (status == "executed" || status == "confirmed") palette.statusDone else palette.inkTertiary,
                                        weight = FontWeight.Medium
                                    )
                                )
                            }
                        }
                    }
                }
                "routine_card" -> {
                    val rid = widget.routineId
                    val isActive = widget.active ?: true
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.proactiveBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DotPulseIndicator(state = if (isActive) "ai-inline" else "quiet", size = 6.dp, palette = palette)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(widget.title ?: "贴身例行", style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                                val sub = widget.scheduleLabel ?: widget.nextRunLabel ?: "每日守候"
                                Text(sub, style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
                            }
                            if (!rid.isNullOrBlank()) {
                                DotSecondaryCapsule(
                                    title = "试跑",
                                    palette = palette,
                                    onClick = { store.runRoutineNow(rid) }
                                )
                            }
                        }
                    }
                }
                "map_handoff" -> {
                    val p = widget.payload.orEmpty()
                    val links = listOfNotNull(
                        p["amapUrl"]?.let { "高德地图" to it },
                        p["baiduUrl"]?.let { "百度地图" to it },
                        p["appleMapsUrl"]?.let { "系统地图" to it },
                        p["googleUrl"]?.let { "Google 地图" to it }
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("位置与路线接力", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium))
                            Text(widget.title ?: p["name"] ?: "目的地", style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary))
                            widget.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary))
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                links.forEach { (label, url) ->
                                    DotSecondaryCapsule(title = label, palette = palette, onClick = { store.deviceHub.openExternalUri(url) })
                                }
                            }
                        }
                    }
                }
                "music_card" -> {
                    val p = widget.payload.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("音乐播放接力", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium))
                            Text(widget.title ?: p["songTitle"] ?: "音乐", style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary))
                            widget.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary))
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                p["neteaseUrl"]?.let { u ->
                                    DotSecondaryCapsule(title = "网易云音乐", palette = palette, onClick = { store.deviceHub.openExternalUri(u) })
                                }
                                p["qqMusicUrl"]?.let { u ->
                                    DotSecondaryCapsule(title = "QQ 音乐", palette = palette, onClick = { store.deviceHub.openExternalUri(u) })
                                }
                            }
                        }
                    }
                }
                "alarm_card" -> {
                    val p = widget.payload.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(widget.subtitle ?: "系统闹钟", style = dotBodyStyle(size = 11.5.sp, color = palette.statusDone, weight = FontWeight.Medium))
                                Spacer(Modifier.weight(1f))
                                p["timeLabel"]?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
                                }
                            }
                            Text(widget.title ?: "Dot 闹钟", style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary))
                        }
                    }
                }
                "contact_card" -> {
                    val p = widget.payload.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("联系人快捷卡", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium))
                            Text(widget.title ?: p["displayName"] ?: "联系人", style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary))
                            widget.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                p["callUrl"]?.let { u ->
                                    DotPrimaryCapsule(title = "拨打电话", palette = palette, onClick = { store.deviceHub.openExternalUri(u) })
                                }
                                p["smsUrl"]?.let { u ->
                                    DotSecondaryCapsule(title = "发短信", palette = palette, onClick = { store.deviceHub.openExternalUri(u) })
                                }
                                p["mailUrl"]?.let { u ->
                                    DotSecondaryCapsule(title = "发邮件", palette = palette, onClick = { store.deviceHub.openExternalUri(u) })
                                }
                            }
                        }
                    }
                }
                "health_insight" -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.cardFront,
                        border = BorderStroke(1.dp, palette.proactiveBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(widget.title ?: "健康节律洞察", style = dotBodyStyle(size = 12.sp, color = palette.proactiveInk, weight = FontWeight.Medium))
                            widget.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = dotEditorialTextStyle(size = 15.5.sp, color = palette.inkPrimary))
                            }
                        }
                    }
                }
                "shortcut_card" -> {
                    val p = widget.payload.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.card,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("快捷指令联动", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, weight = FontWeight.Medium))
                            Text(p["shortcutName"] ?: widget.title ?: "快捷联动", style = dotEditorialTextStyle(size = 16.5.sp, color = palette.inkPrimary))
                            widget.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary))
                            }
                            p["shortcutUrl"]?.takeIf { it.isNotBlank() }?.let { u ->
                                DotPrimaryCapsule(title = widget.primaryLabel ?: "运行联动", palette = palette, onClick = { store.deviceHub.openExternalUri(u) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DotConversationMessageRow(
    message: DotChatMessage,
    dossierId: String?,
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == "user"
    val hasText = message.text.trim().isNotEmpty()
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!isUser && !message.toolSteps.isNullOrEmpty()) {
            DotToolPulseStrip(steps = message.toolSteps, palette = palette)
        }
        val attachments = message.attachments.orEmpty()
        if (attachments.isNotEmpty()) {
            DotMediaAttachmentsSection(
                attachments = attachments,
                isUser = isUser,
                store = store,
                palette = palette
            )
        }
        if (hasText) {
            if (isUser) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.subtleFill,
                    modifier = Modifier.padding(start = 44.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = message.text,
                            style = dotBodyStyle(size = 14.sp, color = palette.inkPrimary, lineHeight = 20.sp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            } else {
                DotChatMarkdownView(markdown = message.text, isStreaming = false, palette = palette)
                val uiState by store.uiState.collectAsState()
                if (uiState.standaloneConfig.isReady && uiState.standaloneConfig.supportsStandardToolSuite) {
                    val isSpeaking = uiState.speakingMessageId == message.id
                    DotLinkButton(
                        title = if (isSpeaking) "停止朗读" else "朗读",
                        palette = palette,
                        color = if (isSpeaking) palette.statusRun else palette.inkTertiary,
                        onClick = { store.toggleSpeakMessage(message.id, message.text) }
                    )
                }
            }
        }
        if (!isUser && !message.widgets.isNullOrEmpty()) {
            DotMessageWidgetsStack(
                messageId = message.id,
                dossierId = dossierId,
                widgets = message.widgets,
                store = store,
                palette = palette
            )
        }
    }
}

@Composable
fun DotStreamingMessageRow(
    live: DotLiveStreamState,
    dossierId: String?,
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier,
    fallbackLabel: String = "正在回复…"
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (live.toolSteps.isNotEmpty()) {
            DotToolPulseStrip(steps = live.toolSteps, palette = palette)
        }
        if (live.text.isNotEmpty()) {
            DotChatMarkdownView(markdown = live.text, isStreaming = true, palette = palette)
        } else if (live.toolSteps.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DotPulseIndicator(state = "run", size = 6.dp, palette = palette)
                Text(fallbackLabel, style = dotBodyStyle(size = 13.sp, color = palette.inkTertiary))
            }
        }
        if (live.widgets.isNotEmpty()) {
            DotMessageWidgetsStack(
                messageId = null,
                dossierId = dossierId,
                widgets = live.widgets,
                store = store,
                palette = palette
            )
        }
    }
}

@Composable
fun DotTrailingChevron(palette: DotPalette, modifier: Modifier = Modifier) {
    DotIconChevronRight(tint = palette.inkTertiary, size = 14.dp, modifier = modifier)
}

@Composable
fun DotClearDialogDim() {
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
    }
}
