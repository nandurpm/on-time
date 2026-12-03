package dev.ontime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Ink = Color(0xFF102741)
val Blue = Color(0xFF175CB0)
val Muted = Color(0xFF42586E)
val Paper = Color(0xFFF7FAFD)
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
    Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 1.dp) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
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
    Text(title, color = Ink, style = MaterialTheme.typography.headlineMedium)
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
