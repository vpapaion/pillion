package app.pillion.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pillion.core.Language

@Composable
internal fun LanguagePicker() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(true to "Ελληνικά", false to "English").forEach { (greek, title) ->
            FilterChip(selected = Language.greek == greek,
                onClick = { Language.select(greek) },
                label = { Text(if (Language.greek == greek) "✓ $title" else title) })
        }
    }
}
