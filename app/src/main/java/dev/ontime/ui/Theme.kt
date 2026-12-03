package dev.ontime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import dev.ontime.R
import androidx.compose.ui.unit.dp

val Ink = Color(0xFF101F41)
val Blue = Color(0xFF075CCF)
val Muted = Color(0xFF42586E)
val Paper = Color(0xFFF0F6FD)
val PaleBlue = Color(0xFFE4F0FF)
val Line = Color(0xFFD5E4F4)
val Green = Color(0xFF127747)
val Orange = Color(0xFFA45A0C)
val Purple = Color(0xFF6A46BA)
val Rose = Color(0xFFA83258)
val Mint = Color(0xFFE4F6EE)

@Composable
fun OnTimeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme =
            lightColorScheme(
                primary = Blue,
                onPrimary = Color.White,
                secondary = Color(0xFF216657),
                onSecondary = Color.White,
                primaryContainer = Color(0xFFDEEDFF),
                onPrimaryContainer = Ink,
                background = Paper,
                surface = Color.White,
                onSurface = Ink,
                onBackground = Ink,
            ),
        content = content,
    )
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = Color.White, shadowElevation = 1.dp, border = BorderStroke(1.dp, Line),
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
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Muted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Ink)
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
) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color.White, Color(0xFFD8EBFF)))),
    ) {
        Canvas(Modifier.align(Alignment.BottomEnd).size(126.dp, 102.dp)) {
            val w = size.width
            val h = size.height
            drawCircle(Color(0xFFFFE6B2), h * .22f, Offset(w * .60f, h * .43f))
            drawOval(Color(0xFFD0E7FF), Offset(0f, h * .69f), Size(w, h * .38f))
            listOf(.43f, .76f, .53f).forEachIndexed { i, height ->
                val x = w * (.24f + i * .23f)
                val top = h * (1 - height)
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color(0xFF78B7FF), Color(0xFF246CDC)), top, h),
                    topLeft = Offset(x, top), size = Size(w * .20f, h - top),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
                repeat(3) { floor ->
                    drawRoundRect(
                        Color(0xFFDFF2FF), Offset(x + w * .071f, top + h * (.09f + floor * .1f)),
                        Size(w * .049f, h * .047f), CornerRadius(1.dp.toPx()),
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth(.72f).padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (eyebrow != null) StatusPill(eyebrow, Blue)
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
        modifier, shape = RoundedCornerShape(16.dp), color = Color.White,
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
        color = Color.White,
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
