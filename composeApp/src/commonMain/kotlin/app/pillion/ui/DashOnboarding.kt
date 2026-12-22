package app.pillion.ui

import app.pillion.core.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import app.pillion.core.DashSetup
import app.pillion.core.DashStage
import app.pillion.resources.Res
import app.pillion.resources.dash_step_dialog
import app.pillion.resources.dash_step_toggle
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * Guided setup for "dedicated dash display" mode — one idea per screen, value first, with an
 * opt-out on the welcome step ([onOptOut]). Depends only on the [DashSetup] abstraction; it drives
 * pairing/connecting and reflects progress from its state.
 *
 * Screens: welcome (+ opt-out) → enable Wireless debugging → pair → ready.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashOnboarding(
    dash: DashSetup,
    onOptOut: () -> Unit,
    onFinish: () -> Unit,
    onClose: () -> Unit,
) {
    val state by dash.state.collectAsState()
    androidx.compose.runtime.DisposableEffect(dash) { onDispose { dash.finishSetup() } }
    var step by remember { mutableStateOf(0) }
    var code by remember { mutableStateOf("") }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Box(Modifier.fillMaxSize()) {
        when (step) {
            0 -> Page(
                hero = { IconHero(Icons.Filled.TwoWheeler) },
                title = tr("Your nav, on the dash", "Πλοήγηση στο καντράν"),
                subtitle = tr("Use Google Maps with the phone screen off. Pairing gives Pillion powerful Android shell access. Use a trusted network.", "Χρησιμοποίησε το Google Maps με σβηστή οθόνη. Η σύζευξη δίνει στο Pillion εκτεταμένη πρόσβαση στο κέλυφος του Android. Χρησιμοποίησε έμπιστο δίκτυο."),
                step = 0,
                primary = tr("Get started", "Έναρξη") to { step = 1 },
                secondary = tr("Maybe later", "Ίσως αργότερα") to onOptOut,
            )
            1 -> Page(
                hero = { ScreenshotHero(Res.drawable.dash_step_toggle) },
                title = tr("Turn on Wireless debugging", "Ενεργοποίηση ασύρματου εντοπισμού σφαλμάτων"),
                subtitle = tr("In Settings → System → Developer options, switch on Wireless debugging. Pillion will keep a notification open so you can enter the pairing code without leaving Settings.", "Στις Ρυθμίσεις → Σύστημα → Επιλογές προγραμματιστή, ενεργοποίησε τον ασύρματο εντοπισμό σφαλμάτων. Πληκτρολόγησε τον κωδικό σύζευξης στην ειδοποίηση του Pillion χωρίς να φύγεις από τις Ρυθμίσεις."),
                step = 1,
                primary = tr("Open settings", "Άνοιγμα ρυθμίσεων") to {
                    dash.startPairingAssistant()
                    dash.openWirelessDebuggingSettings()
                    step = 2
                },
                secondary = tr("Back", "Πίσω") to { step = 0 },
            )
            2 -> Page(
                hero = { ScreenshotHero(Res.drawable.dash_step_dialog) },
                title = tr("Pair with the code", "Σύζευξη με κωδικό"),
                subtitle = tr("In Wireless debugging, tap \"Pair device with pairing code\" and keep that dialog open. Pull down notifications, tap Pillion's \"Enter code\", and type only the 6-digit code. If Pillion asks for the port too, type both like \"35465 854874\".", "Πάτησε «Σύζευξη συσκευής με κωδικό σύζευξης» και άφησε το παράθυρο ανοιχτό. Κατέβασε τις ειδοποιήσεις, πάτησε «Εισαγωγή κωδικού» στο Pillion και γράψε τα 6 ψηφία. Αν ζητηθεί και η θύρα, γράψε π.χ. «35465 854874»."),
                step = 2,
                primary = (if (state.stage == DashStage.Connected) tr("Next", "Επόμενο") else tr("Pair", "Σύζευξη")) to {
                    if (state.stage == DashStage.Connected) step = 3
                    else dash.pair(code.trim())
                },
                secondary = tr("Open settings again", "Άνοιγμα ρυθμίσεων ξανά") to {
                    dash.startPairingAssistant()
                    dash.openWirelessDebuggingSettings()
                },
            ) {
                Spacer(Modifier.height(20.dp))
                OutlinedTextField(
                    code, { code = it }, label = { Text(tr("Code, or port and code", "Κωδικός ή θύρα και κωδικός")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                PairProgress(state.stage, state.message)
                if (state.stage == DashStage.Idle || state.stage == DashStage.Error) {
                    TextButton(onClick = { dash.connect() }) { Text(tr("Already paired? Reconnect", "Έχεις ήδη κάνει σύζευξη; Επανασύνδεση")) }
                }
            }
            else -> Page(
                hero = { IconHero(Icons.Filled.CheckCircle) },
                title = tr("You're all set", "Όλα έτοιμα"),
                subtitle = tr("Start Pillion, open Google Maps and begin navigation. Lock the phone to move Maps to the dash. Unlock to return Maps to the phone. If the helper stops, reconnect on Wi-Fi. Disable this mode to use the standalone route.", "Ξεκίνησε την προβολή στο Pillion και την πλοήγηση στο Google Maps. Κλείδωσε το κινητό για να μεταφερθεί ο χάρτης στο καντράν. Ξεκλείδωσέ το για να επιστρέψει. Αν σταματήσει η βοηθητική υπηρεσία, συνδέσου ξανά με Wi-Fi. Για αυτόνομη πλοήγηση απενεργοποίησε αυτή τη λειτουργία."),
                step = 3,
                primary = tr("Done", "Τέλος") to onFinish,
            )
        }
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(4.dp),
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = tr("Close setup", "Κλείσιμο ρυθμίσεων"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
      }
    }
}

// ---- one-screen scaffold ----

@Composable
private fun Page(
    hero: @Composable () -> Unit,
    title: String,
    subtitle: String,
    step: Int,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 24.dp),
    ) {
        // Content fills the available height and scrolls if needed; the actions stay pinned below.
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            hero()
            Spacer(Modifier.height(36.dp))
            Text(
                title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                subtitle, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            content()
        }
        Spacer(Modifier.height(20.dp))
        PageDots(step, total = 4)
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = primary.second,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
        ) { Text(primary.first, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        if (secondary != null) {
            TextButton(onClick = secondary.second, modifier = Modifier.fillMaxWidth()) { Text(secondary.first) }
        }
    }
}

@Composable
private fun IconHero(icon: ImageVector) {
    Box(
        Modifier.size(180.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(88.dp))
    }
}

@Composable
private fun ScreenshotHero(image: DrawableResource) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Image(
            painter = painterResource(image),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(12.dp)),
        )
    }
}

@Composable
private fun PageDots(current: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(total) { i ->
            val active = i == current
            Box(
                Modifier.height(8.dp).width(if (active) 24.dp else 8.dp).clip(CircleShape)
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
            )
        }
    }
}

@Composable
private fun PairProgress(stage: DashStage, message: String?) {
    val (text, color) = when (stage) {
        DashStage.Pairing, DashStage.Connecting -> tr("Pairing…", "Σύζευξη…") to MaterialTheme.colorScheme.onSurfaceVariant
        DashStage.Connected -> tr("✅ Connected", "✅ Συνδέθηκε") to MaterialTheme.colorScheme.primary
        DashStage.Error -> "⚠ ${message ?: tr("Pairing failed — check the code and try again", "Η σύζευξη απέτυχε. Έλεγξε τον κωδικό και δοκίμασε ξανά.")}" to MaterialTheme.colorScheme.error
        else -> return
    }
    Spacer(Modifier.height(12.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color, textAlign = TextAlign.Center)
}
