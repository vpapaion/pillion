package app.pillion.android

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.pillion.core.AlertKind
import app.pillion.ui.PillionTheme

/** Private control surface. Never mirror the inbox or a typed reply into the Bluetooth stream. */
class PhoneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        PhoneCenter.initialize(this)
        val theme = AndroidSettingsStore(this).themeMode()
        setContent {
            PillionTheme(theme) {
                Surface(Modifier.fillMaxSize()) { PhoneScreen() }
            }
        }
    }

    @Composable
    private fun PhoneScreen() {
        val prefs by PhoneCenter.settings.collectAsState()
        val online by PhoneCenter.online.collectAsState()
        val active by PhoneCenter.active.collectAsState()
        fun save(next: PhoneOptions) = PhoneCenter.configure(this, next)
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Calls & messages", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = { finish() }) { Text("Done") }
                }
                Text("Use these controls while parked. Only active Android notifications appear here.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(if (online) "Notification access connected" else "Notification access required",
                            fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("Android grants access to all notifications. Pillion filters calls, messages and Maps on this phone. No inbox history is saved.",
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                                .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                        }) { Text(if (online) "Manage access" else "Grant access") }
                    }
                }
            }
            item {
                Preference("Calls", prefs.calls) { save(prefs.copy(calls = it)) }
                Preference("Messages", prefs.messages) { save(prefs.copy(messages = it)) }
                HorizontalDivider()
                Preference("Banners on Tracer 7", prefs.dashboard) { save(prefs.copy(dashboard = it)) }
                Preference("Show notification titles", prefs.names, prefs.dashboard) {
                    save(prefs.copy(names = it))
                }
                Text("Banners are generic by default. Titles may reveal a name, number or other private text. Full-screen sharing can also show system pop-ups.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Text("Active notifications (" + active.size + ")", style = MaterialTheme.typography.titleMedium)
                Text(if (!prefs.calls && !prefs.messages) "Enable calls or messages above."
                    else if (!online) "Allow notification access for Pillion Zoom."
                    else if (active.isEmpty()) "No active calls or messages."
                    else "Available actions are supplied by each app. Swipe the buttons to see more.",
                    style = MaterialTheme.typography.bodySmall)
            }
            items(active, key = { it.key }) { notification -> PhoneCard(notification) }
        }
    }

    @Composable
    private fun Preference(label: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = change, enabled = enabled)
        }
    }

    @Composable
    private fun PhoneCard(entry: PhoneItem) {
        var typing by remember(entry.key) { mutableStateOf(false) }
        var draft by remember(entry.key, entry.alert.title) { mutableStateOf("") }
        fun report(ok: Boolean) {
            if (!ok) Toast.makeText(this, "Action unavailable. Open the original app.", Toast.LENGTH_SHORT).show()
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                val kind = if (entry.alert.kind == AlertKind.CALL) "CALL" else "MESSAGE"
                Text(kind + "  ·  " + entry.source, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text(entry.alert.title.ifBlank { kind }, style = MaterialTheme.typography.titleMedium)
                if (entry.body.isNotBlank()) Text(entry.body, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (entry.reply != null) {
                        Button(onClick = { typing = !typing }) { Text(if (typing) "Cancel" else "Reply") }
                    }
                    entry.actions.forEach { action ->
                        OutlinedButton(onClick = { report(PhoneCenter.perform(this@PhoneActivity, entry, action)) }) {
                            Text(action.title.toString().take(36))
                        }
                    }
                    if (entry.open != null) TextButton(onClick = {
                        report(PhoneCenter.perform(this@PhoneActivity, entry))
                    }) { Text("Open") }
                    if (entry.clearable) TextButton(onClick = {
                        report(PhoneCenter.perform(this@PhoneActivity, entry, dismiss = true))
                    }) { Text("Dismiss") }
                }
                if (typing && entry.reply != null) {
                    OutlinedTextField(value = draft, onValueChange = { draft = it.take(300) },
                        label = { Text("Reply to " + entry.alert.title.take(32)) },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4)
                    Button(onClick = {
                        val sent = PhoneCenter.perform(this@PhoneActivity, entry, reply = draft.trim())
                        report(sent)
                        if (sent) {
                            draft = ""
                            typing = false
                        }
                    }, enabled = draft.isNotBlank(), modifier = Modifier.align(Alignment.End)) { Text("Send") }
                }
            }
        }
    }
}
