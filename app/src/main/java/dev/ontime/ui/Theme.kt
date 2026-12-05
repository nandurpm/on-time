package dev.ontime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
    val dark: Boolean,
)

internal val LightPalette = OnTimePalette(
    ink = Color(0xFF14213D),
    blue = Color(0xFF1D4ED8),
    muted = Color(0xFF42586E),
    paper = Color(0xFFF4F6FA),
    surface = Color.White,
    blueWash = Color(0xFFE4F0FF),
    line = Color(0xFFD5E4F4),
    green = Color(0xFF126E43),
    orange = Color(0xFF92520A),
    purple = Color(0xFF6D28D9),
    rose = Color(0xFFB91C1C),
    mint = Color(0xFFE4F6EE),
    dark = false,
)
internal val DarkPalette = OnTimePalette(
    ink = Color(0xFFE8F0FA),
    blue = Color(0xFF8FC4FF),
    muted = Color(0xFFAFC3D8),
    paper = Color(0xFF0B1120),
    surface = Color(0xFF172235),
    blueWash = Color(0xFF203856),
    line = Color(0xFF607996),
    green = Color(0xFF7DDEA9),
    orange = Color(0xFFF5C47B),
    purple = Color(0xFFC7B6FF),
    rose = Color(0xFFFFABAD),
    mint = Color(0xFF193D32),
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
fun OnTimeTheme(dynamicColors: Boolean = false, appearance: String? = null, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        "Light" -> false
        "Dark" -> true
        else -> isSystemInDarkTheme()
    }
    val palette = if (dark) DarkPalette else LightPalette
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
            primary = Color(0xFF2563EB),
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
    )
    CompositionLocalProvider(LocalOnTimePalette provides activePalette) {
        MaterialTheme(
            colorScheme = active,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(20.dp),
                extraLarge = RoundedCornerShape(24.dp),
            ),
            content = content,
        )
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (LocalOnTimePalette.current.dark) 0.dp else 2.dp, border = BorderStroke(1.dp, Line),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (title.isNotBlank()) Text(title, modifier = Modifier.semantics { heading() },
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
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = value, role = Role.Switch, onValueChange = set),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = null)
    }
}

fun human(value: String) = value.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

fun duration(minutes: Int) = "${minutes / 60}h ${minutes % 60}m"

@Composable
internal fun BrandHeader(action: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_ontime), contentDescription = null, modifier = Modifier.size(34.dp))
        Text("ON TIME", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Ink, fontWeight = FontWeight.Bold)
        action()
    }
}

@Composable
internal fun ScreenHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, color = Ink, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PeriodControl(label: String, previous: () -> Unit, next: () -> Unit, nextEnabled: Boolean = true) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = previous) {
                Icon(Icons.Outlined.KeyboardArrowLeft, "Previous period")
            }
            Text(label, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = next, enabled = nextEnabled) {
                Icon(Icons.Outlined.KeyboardArrowRight, "Next period")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TwoChoices(first: String, second: String, firstSelected: Boolean, choose: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(firstSelected, { choose(true) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(first) }
        SegmentedButton(!firstSelected, { choose(false) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(second) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoiceRow(options: List<String>, selected: String, choose: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected == option,
                { choose(option) },
                SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(option, maxLines = 1) }
        }
    }
}

@Composable
internal fun MetricTile(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    Surface(
        modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Line),
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(7.dp).background(tint, RoundedCornerShape(50)))
            Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.ExtraBold)
            if (detail != null) Text(detail, color = Muted, style = MaterialTheme.typography.labelMedium)
        }
    }
}

internal val PunchOutRed: Color
    @Composable get() = if (LocalOnTimePalette.current.dark) Color(0xFFFF9B9F) else Color(0xFFA7252E)

@Composable
internal fun PunchMetric(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = tint.copy(alpha = .10f)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(3.dp)) {
            Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
            Text(value, color = tint, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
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
    opensPage: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (expanded) tint.copy(alpha = .36f) else Line),
    ) {
        Column(Modifier.animateContentSize(animationSpec = tween(durationMillis = 180))) {
            Row(
                Modifier.fillMaxWidth()
                    .semantics { if (!opensPage) stateDescription = if (expanded) "Expanded" else "Collapsed" }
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
                val arrowRotation by animateFloatAsState(
                    targetValue = if (opensPage || !expanded) 0f else 180f,
                    animationSpec = tween(durationMillis = 180),
                    label = "Settings section arrow",
                )
                Canvas(Modifier.size(15.dp).graphicsLayer { rotationZ = arrowRotation }) {
                    val w = size.width
                    val h = size.height
                    val stroke = 1.8.dp.toPx()
                    if (opensPage) {
                        drawLine(tint, Offset(w * .35f, h * .20f), Offset(w * .65f, h * .50f), stroke)
                        drawLine(tint, Offset(w * .65f, h * .50f), Offset(w * .35f, h * .80f), stroke)
                    } else {
                        drawLine(tint, Offset(w * .15f, h * .38f), Offset(w * .50f, h * .65f), stroke)
                        drawLine(tint, Offset(w * .50f, h * .65f), Offset(w * .85f, h * .38f), stroke)
                    }
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(durationMillis = 180)) +
                    fadeIn(animationSpec = tween(durationMillis = 140)),
                exit = shrinkVertically(animationSpec = tween(durationMillis = 140)) +
                    fadeOut(animationSpec = tween(durationMillis = 100)),
            ) {
                HorizontalDivider(color = Line)
                Column(Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
        }
    }
}
