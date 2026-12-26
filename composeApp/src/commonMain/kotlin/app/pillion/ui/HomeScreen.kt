package app.pillion.ui

import app.pillion.core.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pillion.core.MirrorState
import app.pillion.core.UpdateInfo

@Composable
internal fun HomeScreen(
    state: MirrorState,
    update: UpdateInfo?,
    onOpenSettings: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onMapOnly: (() -> Unit)? = null,
    onOpenRoutePlanner: (() -> Unit)? = null,
    onOpenPhone: (() -> Unit)? = null,
    dedicated: Boolean = false,
    onResumeCapture: (() -> Unit)? = null,
    onBlackScreen: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (update != null) {
            UpdateReminder(update.version, onClick = onOpenSettings)
            Spacer(Modifier.height(12.dp))
        }
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.TopCenter)) { Wordmark() }
            IconButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = tr("Settings", "Ρυθμίσεις"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state is MirrorState.Idle) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (onMapOnly != null) {
                        androidx.compose.material3.OutlinedButton(onClick = onMapOnly, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Start GPS map", "Χάρτης GPS"))
                        }
                        Text(tr("Works when locked. Uses location and online maps without screen sharing.",
                            "Λειτουργεί με κλειδωμένο κινητό. Χρειάζεται τοποθεσία και Internet, χωρίς κοινή χρήση οθόνης."),
                            style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                    }
                    ConnectGuide()
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    StatusDisplay(state)
                }
            }
        }
        if (dedicated) {
            Text(tr("Dedicated display  ·  Start, open Google Maps, then lock the phone.", "Ανεξάρτητη οθόνη · Ξεκίνησε την προβολή, άνοιξε το Google Maps και κλείδωσε το κινητό."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (onResumeCapture != null) {
            Button(onClick = onResumeCapture, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Show my app on the dash again", "Επαναφορά εφαρμογής στο καντράν"))
            }
            Spacer(Modifier.height(6.dp))
        }
        if (onBlackScreen != null) {
            androidx.compose.material3.OutlinedButton(onClick = onBlackScreen, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Allow black screen & quick resume", "Ενεργοποίηση μαύρης οθόνης και επαναφοράς"))
            }
            Text(tr("Lets the app stay on the dash with the phone screen black, and asks to share again right after you unlock.",
                "Η εφαρμογή μένει στο καντράν με μαύρη την οθόνη του κινητού. Μετά από ξεκλείδωμα ζητά αμέσως ξανά κοινή χρήση."),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
        }
        if (onOpenPhone != null) {
            androidx.compose.material3.OutlinedButton(onClick = onOpenPhone, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Calls & messages", "Κλήσεις και μηνύματα"))
            }
            Spacer(Modifier.height(6.dp))
        }
        if (onOpenRoutePlanner != null) {
            androidx.compose.material3.OutlinedButton(
                onClick = onOpenRoutePlanner,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Plan a route", "Σχεδιασμός διαδρομής")) }
            Spacer(Modifier.height(10.dp))
        }
        PrimaryButton(state, onStart, onStop)
    }
}

@Composable
private fun UpdateReminder(version: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                tr("Update available — $version", "Διαθέσιμη ενημέρωση — $version"),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun Wordmark() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Pillion",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
        )
        Text(
            tr("your screen, on the bike dash", "η οθόνη σου στο καντράν"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusDisplay(state: MirrorState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        when (state) {
            MirrorState.Idle -> Unit
            MirrorState.Connecting -> {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(34.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(tr("Connecting to dash…", "Σύνδεση με το καντράν…"), style = MaterialTheme.typography.titleMedium)
            }
            MirrorState.Reconnecting -> {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(34.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(tr("Waiting for the bike…", "Αναμονή για τη μηχανή…"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("It reconnects by itself when the bike is on and the dash shows Navigation.",
                        "Συνδέεται μόνο του όταν ανάψει η μηχανή και το καντράν είναι στην Πλοήγηση."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            is MirrorState.Streaming -> {
                Text(
                    formatFps(state.fps),
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    tr("fps", "καρέ/δ."),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    tr("mirroring • ${state.kbPerFrame} KB per frame", "προβολή • ${state.kbPerFrame} KB ανά καρέ"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MirrorState.Broadcasting -> {
                StatusDot(MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(14.dp))
                Text(tr("Broadcasting", "Μετάδοση"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Open Waze or Google Maps — it's on your dash.", "Άνοιξε το Waze ή το Google Maps για προβολή στο καντράν."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            is MirrorState.Error -> {
                StatusDot(MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(14.dp))
                Text(tr("Disconnected", "Αποσυνδέθηκε"), style = MaterialTheme.typography.titleMedium)
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(Modifier.size(12.dp).clip(CircleShape).background(color))
}

@Composable
private fun ConnectGuide() {
    val steps = listOf(
        tr("Pair your phone with the bike in your Bluetooth settings (one time only).", "Κάνε μία φορά σύζευξη του κινητού με τη μηχανή από τις ρυθμίσεις Bluetooth."),
        tr("Mount the phone in landscape and turn on auto-rotate, so the map fills the dash.", "Τοποθέτησε το κινητό οριζόντια και ενεργοποίησε την αυτόματη περιστροφή για να γεμίσει ο χάρτης την οθόνη."),
        tr("On the bike, switch the dash to Navigation mode.", "Επίλεξε τη λειτουργία πλοήγησης στο καντράν της μηχανής."),
        tr("Tap Start mirroring, choose \"A single app\" and pick your navigation app.", "Πάτησε «Έναρξη προβολής», επίλεξε «Μία εφαρμογή» και διάλεξε την εφαρμογή πλοήγησης."),
        tr("Don't lock the phone: tap \"Black screen\" in Pillion's notification. Hold the screen to bring it back.", "Μην κλειδώσεις το κινητό: πάτησε «Μαύρη οθόνη» στην ειδοποίηση του Pillion. Κράτα πατημένη την οθόνη για επαναφορά."),
    )
    Column(Modifier.fillMaxWidth()) {
        Text(
            tr("Before you ride", "Πριν ξεκινήσεις"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        steps.forEachIndexed { index, step -> StepRow(index + 1, step) }
    }
}

@Composable
private fun StepRow(number: Int, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Spacer(Modifier.size(14.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PrimaryButton(state: MirrorState, onStart: () -> Unit, onStop: () -> Unit) {
    val active = state is MirrorState.Streaming || state is MirrorState.Connecting ||
        state is MirrorState.Broadcasting || state is MirrorState.Reconnecting
    Button(
        onClick = if (active) onStop else onStart,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Text(
            if (active) tr("Stop mirroring", "Διακοπή προβολής") else tr("Start mirroring", "Έναρξη προβολής"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun formatFps(fps: Double): String {
    val rounded = (fps * 10).toInt()
    return tr("${rounded / 10}.${rounded % 10}", "${rounded / 10},${rounded % 10}")
}
