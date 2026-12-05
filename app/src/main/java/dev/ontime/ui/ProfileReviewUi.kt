package dev.ontime.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun EditablePolicyRow(label: String, value: String, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "Edit $label", onClick = onEdit)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = Ink)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
        Icon(Icons.Outlined.KeyboardArrowRight, contentDescription = null, tint = Muted)
    }
    HorizontalDivider(color = Line)
}

@Composable
internal fun SyncConflictCard(
    copy: SyncConflictCopy,
    entry: String,
    details: List<String>,
    onReview: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Line),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(copy.heading, fontWeight = FontWeight.SemiBold, color = Ink)
            Text(entry, style = MaterialTheme.typography.bodyMedium, color = Ink)
            Text(copy.summary, style = MaterialTheme.typography.bodySmall, color = Muted)
            details.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
            OutlinedButton(onClick = onReview) { Text(copy.reviewAction) }
        }
    }
}
