package app.pillion.android

import app.pillion.core.tr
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
                    Text(tr("Calls & messages", "Κλήσεις και μηνύματα"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = { finish() }) { Text(tr("Done", "Τέλος")) }
                }
                Text(tr("Use these controls while parked. Only active Android notifications appear here.", "Χειρίσου την εφαρμογή μόνο όταν είσαι σταθμευμένος. Εδώ εμφανίζονται οι ενεργές ειδοποιήσεις του Android."),
                    style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(if (online) tr("Notification access connected", "Η πρόσβαση στις ειδοποιήσεις είναι ενεργή") else tr("Notification access required", "Απαιτείται πρόσβαση στις ειδοποιήσεις"),
                            fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(tr("Android grants access to all notifications. Synodos filters calls, messages and Maps on this phone. No inbox history is saved.", "Το Android παρέχει πρόσβαση σε όλες τις ειδοποιήσεις. Το Synodos φιλτράρει τοπικά κλήσεις, μηνύματα και οδηγίες Google Maps. Δεν αποθηκεύει ιστορικό μηνυμάτων."),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                                .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                        }) { Text(if (online) tr("Manage access", "Διαχείριση πρόσβασης") else tr("Grant access", "Παραχώρηση πρόσβασης")) }
                    }
                }
            }
            item {
                Preference(tr("Calls", "Κλήσεις"), prefs.calls) { save(prefs.copy(calls = it)) }
                Preference(tr("Messages", "Μηνύματα"), prefs.messages) { save(prefs.copy(messages = it)) }
                Preference(tr("Message text on the bike's own screen", "Κείμενο μηνυμάτων στην οθόνη της μηχανής"), prefs.bodies, prefs.messages) { save(prefs.copy(bodies = it)) }
                HorizontalDivider()
                Preference(tr("Banners on Tracer 7", "Ειδοποιήσεις στο Tracer 7"), prefs.dashboard) { save(prefs.copy(dashboard = it)) }
                Preference(tr("Show notification titles", "Εμφάνιση τίτλων ειδοποιήσεων"), prefs.names, prefs.dashboard) {
                    save(prefs.copy(names = it))
                }
                Text(tr("Banners are generic by default. Titles may reveal a name, number or other private text. Full-screen sharing can also show system pop-ups.", "Από προεπιλογή φαίνεται μόνο το είδος της ειδοποίησης. Ο τίτλος μπορεί να περιέχει όνομα, αριθμό ή ιδιωτικό κείμενο. Η κοινή χρήση ολόκληρης της οθόνης μπορεί να εμφανίσει και αναδυόμενες ειδοποιήσεις του συστήματος."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Text(tr("Active notifications (", "Ενεργές ειδοποιήσεις (") + active.size + ")", style = MaterialTheme.typography.titleMedium)
                Text(if (!prefs.calls && !prefs.messages) tr("Enable calls or messages above.", "Ενεργοποίησε τις κλήσεις ή τα μηνύματα παραπάνω.")
                    else if (!online) tr("Allow notification access for Synodos.", "Επίτρεψε στο Synodos την πρόσβαση στις ειδοποιήσεις.")
                    else if (active.isEmpty()) tr("No active calls or messages.", "Δεν υπάρχουν ενεργές κλήσεις ή μηνύματα.")
                    else tr("Available actions are supplied by each app. Swipe the buttons to see more.", "Οι ενέργειες εξαρτώνται από την εφαρμογή. Σύρε τα κουμπιά οριζόντια για περισσότερες επιλογές."),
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
            if (!ok) Toast.makeText(this, tr("Action unavailable. Open the original app.", "Μη διαθέσιμη ενέργεια. Άνοιξε την αρχική εφαρμογή."), Toast.LENGTH_SHORT).show()
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                val kind = if (entry.alert.kind == AlertKind.CALL) tr("CALL", "ΚΛΗΣΗ") else tr("MESSAGE", "ΜΗΝΥΜΑ")
                Text(kind + "  ·  " + entry.source, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text(entry.alert.title.ifBlank { kind }, style = MaterialTheme.typography.titleMedium)
                if (entry.body.isNotBlank()) Text(entry.body, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (entry.reply != null) {
                        Button(onClick = { typing = !typing }) { Text(if (typing) tr("Cancel", "Ακύρωση") else tr("Reply", "Απάντηση")) }
                    }
                    entry.actions.forEach { action ->
                        OutlinedButton(onClick = { report(PhoneCenter.perform(this@PhoneActivity, entry, action)) }) {
                            Text(action.title.toString().take(36))
                        }
                    }
                    if (entry.open != null) TextButton(onClick = {
                        report(PhoneCenter.perform(this@PhoneActivity, entry))
                    }) { Text(tr("Open", "Άνοιγμα")) }
                    if (entry.clearable) TextButton(onClick = {
                        report(PhoneCenter.perform(this@PhoneActivity, entry, dismiss = true))
                    }) { Text(tr("Dismiss", "Απόρριψη ειδοποίησης")) }
                }
                if (typing && entry.reply != null) {
                    OutlinedTextField(value = draft, onValueChange = { draft = it.take(300) },
                        label = { Text(tr("Reply to ", "Απάντηση σε ") + entry.alert.title.take(32)) },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4)
                    Button(onClick = {
                        val sent = PhoneCenter.perform(this@PhoneActivity, entry, reply = draft.trim())
                        report(sent)
                        if (sent) {
                            draft = ""
                            typing = false
                        }
                    }, enabled = draft.isNotBlank(), modifier = Modifier.align(Alignment.End)) { Text(tr("Send", "Αποστολή")) }
                }
            }
        }
    }
}
