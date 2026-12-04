package dev.ontime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.ontime.R
import androidx.compose.ui.unit.dp

@Immutable
internal data class OnTimePalette(
    val ink: Color,
    val blue: Color,
    val muted: Color,
    val paper: Color,
    val surface: Color,
    val blueWash: Color,
    val line: Color,
    val green: Color,
    val orange: Color,
    val purple: Color,
    val rose: Color,
    val mint: Color,
    val skyline: Color,
    val dark: Boolean,
)

internal val LightPalette = OnTimePalette(
    ink = Color(0xFF101F41),
    blue = Color(0xFF075CCF),
    muted = Color(0xFF42586E),
    paper = Color(0xFFF0F6FD),
    surface = Color.White,
    blueWash = Color(0xFFE4F0FF),
    line = Color(0xFFD5E4F4),
    green = Color(0xFF126E43),
    orange = Color(0xFF92520A),
    purple = Color(0xFF6A46BA),
    rose = Color(0xFFA83258),
    mint = Color(0xFFE4F6EE),
    skyline = Color(0xFFD8EBFF),
    dark = false,
)
internal val DarkPalette = OnTimePalette(
    ink = Color(0xFFE8F0FA),
    blue = Color(0xFF8FC4FF),
    muted = Color(0xFFAFC3D8),
    paper = Color(0xFF0C1522),
    surface = Color(0xFF142237),
    blueWash = Color(0xFF203856),
    line = Color(0xFF607996),
    green = Color(0xFF7DDEA9),
    orange = Color(0xFFF5C47B),
    purple = Color(0xFFC7B6FF),
    rose = Color(0xFFFFAAC1),
    mint = Color(0xFF193D32),
    skyline = Color(0xFF1A3454),
    dark = true,
)

private val LocalOnTimePalette = staticCompositionLocalOf { LightPalette }
val Ink: Color @Composable get() = LocalOnTimePalette.current.ink
val Blue: Color @Composable get() = LocalOnTimePalette.current.blue
val Muted: Color @Composable get() = LocalOnTimePalette.current.muted
val Paper: Color @Composable get() = LocalOnTimePalette.current.paper
val PaleBlue: Color @Composable get() = LocalOnTimePalette.current.blueWash
val Line: Color @Composable get() = LocalOnTimePalette.current.line
val Green: Color @Composable get() = LocalOnTimePalette.current.green
val Orange: Color @Composable get() = LocalOnTimePalette.current.orange
val Purple: Color @Composable get() = LocalOnTimePalette.current.purple
val Rose: Color @Composable get() = LocalOnTimePalette.current.rose
val Mint: Color @Composable get() = LocalOnTimePalette.current.mint

@Composable
fun OnTimeTheme(dynamicColors: Boolean = false, content: @Composable () -> Unit) {
    val palette = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    val scheme = if (palette.dark) {
        darkColorScheme(
            primary = palette.blue,
            onPrimary = Color(0xFF092B53),
            secondary = palette.green,
            onSecondary = Color(0xFF093522),
            primaryContainer = palette.blueWash,
            onPrimaryContainer = palette.ink,
            secondaryContainer = palette.mint,
            onSecondaryContainer = palette.ink,
            background = palette.paper,
            surface = palette.surface,
            onSurface = palette.ink,
            onBackground = palette.ink,
            surfaceVariant = palette.blueWash,
            onSurfaceVariant = palette.muted,
            outline = palette.line,
            outlineVariant = palette.line,
        )
    } else {
        lightColorScheme(
            primary = palette.blue,
            onPrimary = Color.White,
            secondary = Color(0xFF216657),
            onSecondary = Color.White,
            primaryContainer = Color(0xFFDEEDFF),
            onPrimaryContainer = palette.ink,
            secondaryContainer = palette.mint,
            onSecondaryContainer = palette.ink,
            background = palette.paper,
            surface = palette.surface,
            onSurface = palette.ink,
            onBackground = palette.ink,
            surfaceVariant = palette.blueWash,
            onSurfaceVariant = palette.muted,
            outline = Color(0xFF657B92),
            outlineVariant = palette.line,
        )
    }
    val context = LocalContext.current
    val active = if (dynamicColors && Build.VERSION.SDK_INT >= 31) {
        if (palette.dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else scheme
    val activePalette = if (active === scheme) palette else palette.copy(
        ink = active.onSurface,
        blue = active.primary,
        muted = active.onSurfaceVariant,
        paper = active.background,
        surface = active.surface,
        blueWash = active.primaryContainer,
        line = active.outlineVariant,
        skyline = active.surfaceVariant,
    )
    CompositionLocalProvider(LocalOnTimePalette provides activePalette) {
        MaterialTheme(colorScheme = active, content = content)
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, border = BorderStroke(1.dp, Line),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun Detail(label: String, value: String) {
    if (LocalDensity.current.fontScale >= 1.4f) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Muted)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = Ink)
        }
        return
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Muted)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End, color = Ink)
    }
}

@Composable
fun PageTitle(title: String) {
    Text(title, color = Ink, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
}

@Composable
fun Toggle(label: String, value: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = set)
    }
}

fun human(value: String) = value.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

fun duration(minutes: Int) = "${minutes / 60}h ${minutes % 60}m"

@Composable
internal fun BrandHeader() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_ontime), contentDescription = null, modifier = Modifier.size(34.dp))
        Text("ON TIME", style = MaterialTheme.typography.titleLarge, color = Ink, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
internal fun SkylineHeader(
    title: String,
    subtitle: String,
    detail: String? = null,
    eyebrow: String? = null,
    person: String = "",
    company: String = "",
) {
    val palette = LocalOnTimePalette.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(palette.surface, palette.skyline))),
    ) {
        val showSkyline = maxWidth >= 300.dp && LocalDensity.current.fontScale < 1.35f
        if (showSkyline) Canvas(Modifier.align(Alignment.BottomEnd).size(126.dp, 102.dp)) {
            val w = size.width
            val h = size.height
            drawCircle(if (palette.dark) Color(0xFF6B819B) else Color(0xFFFFE6B2), h * .22f, Offset(w * .60f, h * .43f))
            drawOval(if (palette.dark) Color(0xFF234666) else Color(0xFFD0E7FF), Offset(0f, h * .69f), Size(w, h * .38f))
            listOf(.43f, .76f, .53f).forEachIndexed { i, height ->
                val x = w * (.24f + i * .23f)
                val top = h * (1 - height)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        if (palette.dark) listOf(Color(0xFF466B9A), Color(0xFF27415F))
                        else listOf(Color(0xFF78B7FF), Color(0xFF246CDC)), top, h,
                    ),
                    topLeft = Offset(x, top), size = Size(w * .20f, h - top),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
                repeat(3) { floor ->
                    drawRoundRect(
                        (if (palette.dark) Color(0xFF91ABC8) else Color(0xFFDFF2FF)), Offset(x + w * .071f, top + h * (.09f + floor * .1f)),
                        Size(w * .049f, h * .047f), CornerRadius(1.dp.toPx()),
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth(if (showSkyline) .72f else 1f).padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (eyebrow != null) StatusPill(eyebrow, Blue)
            if (person.isNotBlank()) Text(person.trim(), color = Ink,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (company.isNotBlank()) Text(company.trim(), color = Muted,
                style = MaterialTheme.typography.bodyMedium)
            if (detail != null) Text(detail, color = Muted, style = MaterialTheme.typography.labelLarge)
            Text(title, modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium, color = Ink, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun MetricTile(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Line),
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(7.dp).background(tint, RoundedCornerShape(50)))
            Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
internal fun StatusPill(label: String, tint: Color) {
    Surface(color = tint.copy(alpha = .11f), shape = RoundedCornerShape(50)) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = tint,
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SettingsSection(
    title: String,
    description: String,
    badge: String,
    tint: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (expanded) tint.copy(alpha = .36f) else Line),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth()
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(color = tint.copy(alpha = .12f), shape = RoundedCornerShape(12.dp)) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(21.dp)) {
                            val w = size.width
                            val h = size.height
                            val stroke = 1.7.dp.toPx()
                            when (badge) {
                                "person" -> {
                                    drawCircle(tint, w * .17f, Offset(w * .5f, h * .28f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                                    drawArc(tint, 190f, 160f, false, Offset(w * .15f, h * .55f),
                                        Size(w * .7f, h * .48f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                                }
                                "clock" -> {
                                    drawCircle(tint, w * .4f, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                                    drawLine(tint, Offset(w * .5f, h * .25f), Offset(w * .5f, h * .5f), stroke)
                                    drawLine(tint, Offset(w * .5f, h * .5f), Offset(w * .67f, h * .60f), stroke)
                                }
                                else -> {
                                    drawRoundRect(tint, Offset(w * .09f, h * .14f), Size(w * .82f, h * .72f),
                                        CornerRadius(4.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                                    drawLine(tint, Offset(w * .30f, h * .40f), Offset(w * .70f, h * .40f), stroke)
                                    drawLine(tint, Offset(w * .30f, h * .60f), Offset(w * .58f, h * .60f), stroke)
                                }
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = Ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(description, color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Canvas(Modifier.size(15.dp)) {
                    val w = size.width
                    val h = size.height
                    val stroke = 1.8.dp.toPx()
                    val edge = if (expanded) h * .63f else h * .37f
                    val center = h - edge
                    drawLine(tint, Offset(w * .15f, edge), Offset(w * .50f, center), stroke)
                    drawLine(tint, Offset(w * .50f, center), Offset(w * .85f, edge), stroke)
                }
            }
            if (expanded) {
                HorizontalDivider(color = Line)
                Column(Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
        }
    }
}
