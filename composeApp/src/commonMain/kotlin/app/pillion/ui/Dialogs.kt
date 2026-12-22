package app.pillion.ui

import app.pillion.core.tr
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pillion.core.UpdateInfo

/** Shown on every launch — a safety acknowledgement for experimental, ride-time software. */
@Composable
internal fun ExperimentalDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
        title = { Text(tr("Experimental software", "Πειραματική εφαρμογή")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                LanguagePicker()
                Text(
                    tr("Pillion is experimental and provided as-is — use it entirely at your own risk. Set your route before you ride and keep your eyes on the road; never interact with your phone while moving. Not affiliated with, or endorsed by, Yamaha or Garmin.", "Το Pillion είναι πειραματικό και παρέχεται ως έχει. Το χρησιμοποιείς με δική σου ευθύνη. Ρύθμισε τη διαδρομή πριν ξεκινήσεις. Κράτα την προσοχή σου στον δρόμο και μη χειρίζεσαι το κινητό εν κινήσει. Η εφαρμογή δεν συνδέεται με τη Yamaha ή την Garmin και δεν έχει την έγκρισή τους."),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("I understand", "Κατάλαβα")) }
        },
    )
}

/** Shown once per launch when a newer release is available. */
@Composable
internal fun UpdateDialog(update: UpdateInfo, onUpdate: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.SystemUpdate, contentDescription = null) },
        title = { Text(tr("Update available", "Διαθέσιμη ενημέρωση")) },
        text = {
            Column {
                Text(tr("Pillion ${update.version} is available.", "Διατίθεται το Pillion ${update.version}."))
                if (update.notes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        update.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onUpdate) { Text(tr("Get update", "Ενημέρωση")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Later", "Αργότερα")) } },
    )
}
