package app.pillion.ui

import app.pillion.core.AppInfo
import app.pillion.core.MirrorState
import app.pillion.core.UpdateInfo
import app.pillion.core.bike.BikeLinkState
import app.pillion.core.tr
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One thing still missing from the phone's settings, with the way to fix it. */
class SetupItem(val title: String, val detail: String, val onFix: () -> Unit)

/** What the platform adds to the home screen; everything is optional so iOS can leave it out. */
class HomeExtras(
    val setup: List<SetupItem> = emptyList(),
    val bikeLink: BikeLinkState = BikeLinkState.OFF,
    val onOpenBikeLink: (() -> Unit)? = null,
    val onOpenPhone: (() -> Unit)? = null,
    val onOpenRoutePlanner: (() -> Unit)? = null,
    val onResumeCapture: (() -> Unit)? = null,
    val routeName: String? = null,
    val onOpenPermissions: (() -> Unit)? = null,
)

@Composable
internal fun HomeScreen(
    state: MirrorState,
    update: UpdateInfo?,
    extras: HomeExtras,
    dedicated: Boolean,
    mapFirst: Boolean,
    onMapFirst: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onStart: () -> Unit,
    onMapOnly: (() -> Unit)?,
    onStop: () -> Unit,
) {
    val stopped = state is MirrorState.Idle || state is MirrorState.Error
    val useMap = mapFirst && onMapOnly != null
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(AppInfo.NAME, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.Settings, contentDescription = tr("Settings", "Ρυθμίσεις"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusCard(state, extras.onResumeCapture)
            if (stopped) {
                if (dedicated) InfoCard {
                    Text(tr("Google Maps with the phone locked", "Google Maps με κλειδωμένο κινητό"), style = MaterialTheme.typography.titleMedium)
                    Text(tr("Tap Start, open Google Maps, then lock the phone.", "Πάτησε «Έναρξη», άνοιξε το Google Maps και κλείδωσε το κινητό."),
                        style = MaterialTheme.typography.bodyMedium)
                } else if (onMapOnly != null) ModeChoice(useMap, onMapFirst)
            } else if (state is MirrorState.Streaming && !useMap && !dedicated) {
                Text(tr("To keep your app on the dash, don't lock the phone: tap \"Black screen\" in the notification.",
                    "Για να μείνει η εφαρμογή στο καντράν, μην κλειδώσεις το κινητό: πάτησε «Μαύρη οθόνη» στην ειδοποίηση."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (extras.setup.isNotEmpty()) SetupCard(extras.setup)
            Column {
                if (extras.onOpenRoutePlanner != null && !dedicated) ActionRow(Icons.Filled.Route, tr("Destination", "Προορισμός"),
                    extras.routeName ?: tr("Search, or share a place from Google Maps", "Αναζήτηση ή κοινοποίηση από το Google Maps"),
                    active = extras.routeName != null, onClick = extras.onOpenRoutePlanner)
                if (extras.onOpenBikeLink != null) ActionRow(Icons.Filled.TwoWheeler, tr("Bike screens", "Οθόνες μηχανής"),
                    if (extras.bikeLink == BikeLinkState.OFF) tr("Calls, music and weather without the Yamaha app", "Κλήσεις, μουσική και καιρός χωρίς την εφαρμογή της Yamaha")
                    else extras.bikeLink.label(), active = extras.bikeLink == BikeLinkState.CONNECTED, onClick = extras.onOpenBikeLink)
                if (extras.onOpenPhone != null) ActionRow(Icons.Filled.Phone, tr("Calls & messages", "Κλήσεις και μηνύματα"),
                    tr("Choose what is shown", "Επίλεξε τι θα εμφανίζεται"), onClick = extras.onOpenPhone)
                if (update != null) ActionRow(Icons.Filled.Notifications, tr("Update available", "Διαθέσιμη ενημέρωση"),
                    update.version, active = true, onClick = onOpenSettings)
            }
            if (stopped) Expandable(tr("First-time help", "Βοήθεια για την πρώτη φορά")) { HelpSteps(useMap, dedicated) }
        }
        PrimaryButton(stopped, useMap, dedicated, if (!stopped) onStop else if (useMap) onMapOnly!! else onStart)
    }
}

@Composable
private fun StatusCard(state: MirrorState, onResumeCapture: (() -> Unit)?) {
    val live = state is MirrorState.Streaming || state is MirrorState.Broadcasting
    val (title, detail) = when (state) {
        MirrorState.Idle -> tr("Ready", "Έτοιμο") to
            tr("Turn the bike on and choose Navigation on the dash.", "Άναψε τη μηχανή και διάλεξε «Πλοήγηση» στο καντράν.")
        MirrorState.Connecting -> tr("Connecting to the dash…", "Σύνδεση με το καντράν…") to
            tr("Keep the phone near the bike.", "Κράτα το κινητό κοντά στη μηχανή.")
        MirrorState.Reconnecting -> tr("Waiting for the bike…", "Αναμονή για τη μηχανή…") to
            tr("It connects by itself when the bike is on and the dash shows Navigation.", "Συνδέεται μόνο του όταν ανάψει η μηχανή και το καντράν είναι στην «Πλοήγηση».")
        is MirrorState.Streaming -> tr("On the dash", "Στο καντράν") to
            tr("${state.fps.toInt()} frames per second", "${state.fps.toInt()} καρέ το δευτερόλεπτο")
        MirrorState.Broadcasting -> tr("On the dash", "Στο καντράν") to tr("Open your navigation app.", "Άνοιξε την εφαρμογή πλοήγησης.")
        is MirrorState.Error -> tr("Not connected", "Χωρίς σύνδεση") to state.message
    }
    InfoCard(highlight = live && onResumeCapture == null, warning = state is MirrorState.Error) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state is MirrorState.Connecting || state is MirrorState.Reconnecting)
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
            else Box(Modifier.size(12.dp).clip(CircleShape).background(when {
                live -> MaterialTheme.colorScheme.primary
                state is MirrorState.Error -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (onResumeCapture != null) tr("Your app is paused", "Η εφαρμογή σου είναι σε παύση") else title,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(if (onResumeCapture != null) tr("Android stopped sharing when the phone locked.", "Το Android σταμάτησε την κοινή χρήση όταν κλείδωσε το κινητό.") else detail,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (onResumeCapture != null) Button(onClick = onResumeCapture, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(tr("Show it on the dash again", "Επαναφορά στο καντράν"))
        }
    }
}

@Composable
private fun ModeChoice(map: Boolean, onMap: (Boolean) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("What should the dash show?", "Τι θέλεις στο καντράν;"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        ModeCard(Icons.Filled.PhoneAndroid, tr("An app from the phone", "Μια εφαρμογή του κινητού"),
            tr("Waze, Google Maps or any other. The phone stays unlocked.", "Waze, Google Maps ή όποια θέλεις. Το κινητό μένει ξεκλείδωτο."), !map) { onMap(false) }
        ModeCard(Icons.Filled.Map, tr("Map and route", "Χάρτης και διαδρομή"),
            tr("Works with the phone locked in your pocket.", "Λειτουργεί με το κινητό κλειδωμένο στην τσέπη."), map) { onMap(true) }
    }
}

@Composable
private fun ModeCard(icon: ImageVector, title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).selectable(selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, Modifier.size(28.dp),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RadioButton(selected, onClick = null)
        }
    }
}

@Composable
private fun SetupCard(items: List<SetupItem>) {
    var all by rememberSaveable { mutableStateOf(false) }
    InfoCard {
        Text(tr("Finish setting up (${items.size})", "Ολοκλήρωσε τη ρύθμιση (${items.size})"),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        (if (all) items else items.take(1)).forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.bodyLarge)
                    Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = item.onFix) { Text(tr("Fix", "Ρύθμιση")) }
            }
        }
        if (!all && items.size > 1) TextButton(onClick = { all = true }) { Text(tr("Show all", "Εμφάνιση όλων")) }
    }
}

@Composable
private fun HelpSteps(map: Boolean, dedicated: Boolean) {
    val steps = buildList {
        add(tr("Pair the phone with the bike in Android's Bluetooth settings, once.", "Κάνε μία φορά σύζευξη του κινητού με τη μηχανή από τις ρυθμίσεις Bluetooth."))
        add(tr("Turn the bike on and choose Navigation on the dash.", "Άναψε τη μηχανή και διάλεξε «Πλοήγηση» στο καντράν."))
        when {
            dedicated -> add(tr("Tap Start, open Google Maps, lock the phone.", "Πάτησε «Έναρξη», άνοιξε το Google Maps, κλείδωσε το κινητό."))
            map -> {
                add(tr("Set a destination if you want directions.", "Βάλε προορισμό, αν θέλεις οδηγίες."))
                add(tr("Tap Start and lock the phone.", "Πάτησε «Έναρξη» και κλείδωσε το κινητό."))
            }
            else -> {
                add(tr("Tap Start, choose \"A single app\" and pick your navigation app.", "Πάτησε «Έναρξη», επίλεξε «Μία εφαρμογή» και διάλεξε την εφαρμογή πλοήγησης."))
                add(tr("Turn the phone sideways so the picture fills the dash.", "Γύρισε το κινητό οριζόντια για να γεμίσει η εικόνα το καντράν."))
                add(tr("Don't lock the phone. Tap \"Black screen\" in the notification; hold the screen to return.", "Μην κλειδώσεις το κινητό. Πάτησε «Μαύρη οθόνη» στην ειδοποίηση. Κράτα πατημένη την οθόνη για επαναφορά."))
            }
        }
    }
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        steps.forEachIndexed { index, step ->
            Row {
                Text("${index + 1}.", Modifier.width(26.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(step, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PrimaryButton(stopped: Boolean, map: Boolean, dedicated: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).height(62.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (stopped) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Text(when {
            !stopped -> tr("Stop", "Διακοπή")
            dedicated -> tr("Start", "Έναρξη")
            map -> tr("Start map", "Έναρξη χάρτη")
            else -> tr("Choose app and start", "Επιλογή εφαρμογής και έναρξη")
        }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}
