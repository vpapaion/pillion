package app.pillion.ui

import app.pillion.core.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pillion.core.AppInfo
import app.pillion.core.DashResolution
import app.pillion.core.MirrorFocus
import app.pillion.core.MirrorZoom
import app.pillion.core.ThemeMode
import app.pillion.core.UpdateInfo
import app.pillion.resources.Res
import app.pillion.resources.app_icon
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    quality: Int,
    onQuality: (Int) -> Unit,
    maxFps: Int,
    onMaxFps: (Int) -> Unit,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    dashSupported: Boolean = false,
    dashEnabled: Boolean = false,
    dashResolution: DashResolution = DashResolution.DEFAULT,
    onDashResolution: (DashResolution) -> Unit = {},
    mirrorZoomPercent: Int = MirrorZoom.DEFAULT_PERCENT,
    onMirrorZoomPercent: (Int) -> Unit = {},
    mirrorFocus: MirrorFocus = MirrorFocus.DEFAULT,
    onMirrorFocus: (MirrorFocus) -> Unit = {},
    googleMapsOverlaySupported: Boolean = false,
    googleMapsOverlayEnabled: Boolean = false,
    onGoogleMapsOverlayEnabled: (Boolean) -> Unit = {},
    screenOffDirectionsEnabled: Boolean = false,
    onScreenOffDirectionsEnabled: (Boolean) -> Unit = {},
    onOpenNotificationAccess: () -> Unit = {},
    onExportDiagnosticLog: () -> Unit = {},
    onSetUpDash: () -> Unit = {},
    onDisableDash: () -> Unit = {},
    bikeName: String = "",
    onChangeBike: () -> Unit = {},
    update: UpdateInfo?,
    onBack: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier.fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = tr("Back", "Πίσω"),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(tr("Settings", "Ρυθμίσεις"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        SectionHeader(tr("Language", "Γλώσσα"))
        LanguagePicker()
        Spacer(Modifier.height(16.dp))
        if (update != null) {
            SectionHeader(tr("Updates", "Ενημερώσεις"))
            SettingsGroup {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(update.version, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            tr("A new version is available", "Διαθέσιμη νέα έκδοση"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = { uriHandler.openUri(update.url) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Text(tr("Get", "Λήψη"), fontWeight = FontWeight.SemiBold)
                    }
                }
                if (update.notes.isNotBlank()) {
                    GroupDivider()
                    Text(
                        update.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        SectionHeader(tr("Appearance", "Εμφάνιση"))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            val options = listOf(
                ThemeMode.SYSTEM to tr("System", "Σύστημα"),
                ThemeMode.LIGHT to tr("Light", "Φωτεινό"),
                ThemeMode.DARK to tr("Dark", "Σκούρο"),
            )
            options.forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = themeMode == mode,
                    onClick = { onThemeMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                ) {
                    Text(label)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionHeader(tr("Motorcycle", "Μοτοσικλέτα"))
        SettingsGroup {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onChangeBike).padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(bikeName.ifEmpty { tr("Not selected", "Χωρίς επιλογή") }, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        tr("Tap to switch head unit", "Πάτησε για αλλαγή συστήματος"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    tr("Change", "Αλλαγή"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionHeader(tr("Mirroring", "Προβολή οθόνης"))
        SettingsGroup {
            SettingSlider(tr("Image quality", "Ποιότητα εικόνας"), "$quality", quality.toFloat(), 10f, 80f) { onQuality(it.roundToInt()) }
            GroupDivider()
            SettingSlider(tr("Max frame rate", "Μέγιστος ρυθμός καρέ"), tr("$maxFps fps", "$maxFps καρέ/δ."), maxFps.toFloat(), 5f, 30f) { onMaxFps(it.roundToInt()) }
            GroupDivider()
            SettingSlider(
                label = tr("Dashboard zoom", "Μεγέθυνση στο καντράν"),
                value = "$mirrorZoomPercent%",
                current = mirrorZoomPercent.toFloat(),
                min = MirrorZoom.MIN_PERCENT.toFloat(),
                max = MirrorZoom.MAX_PERCENT.toFloat(),
                steps = (MirrorZoom.MAX_PERCENT - MirrorZoom.MIN_PERCENT) / MirrorZoom.STEP_PERCENT - 1,
            ) {
                val stepped = (it / MirrorZoom.STEP_PERCENT).roundToInt() * MirrorZoom.STEP_PERCENT
                onMirrorZoomPercent(stepped)
            }
            GroupDivider()
            MirrorFocusSelector(mirrorFocus, onMirrorFocus)
        }
        Text(
            tr("Higher quality looks sharper but makes the picture less smooth (about 15–25 fps at 40% on a fast phone). The cap keeps the frame rate down to save battery and reduce heat. Zoom enlarges maps and text by cropping the outer edges. Visible area chooses which part of the app remains on the Tracer 7 display: a corner or the centre. 100% shows the complete phone image, while 160–180% gives a much larger close-up.", "Η υψηλότερη ποιότητα δίνει πιο καθαρή εικόνα με λιγότερο ομαλή κίνηση. Στο 40% ένα γρήγορο κινητό δίνει περίπου 15–25 καρέ/δ. Το όριο μειώνει την κατανάλωση και τη θερμότητα. Η μεγέθυνση κόβει τα άκρα της εικόνας. Στην «Ορατή περιοχή» επίλεξε γωνία ή κέντρο. Στο 100% βλέπεις ολόκληρη την οθόνη, ενώ στο 160–180% οι ενδείξεις φαίνονται πολύ μεγαλύτερες."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, top = 8.dp, end = 6.dp),
        )

        if (googleMapsOverlaySupported) {
            Spacer(Modifier.height(24.dp))
            SectionHeader(tr("Google Maps directions", "Οδηγίες Google Maps"))
            SettingsGroup {
                GoogleMapsOverlaySetting(
                    enabled = googleMapsOverlayEnabled,
                    onEnabled = onGoogleMapsOverlayEnabled,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                )
                GroupDivider()
                ScreenOffDirectionsSetting(
                    enabled = screenOffDirectionsEnabled,
                    onEnabled = onScreenOffDirectionsEnabled,
                )
            }
            Text(
                tr("When Google Maps has active turn-by-turn navigation, Pillion adds a large manoeuvre arrow, distance and instruction on the left of the Tracer display. Notification access reads the current Google Maps instruction locally. With screen-off mode enabled, Pillion draws a GPS-positioned OpenStreetMap location map and optional turn hints over Bluetooth even while the display is locked, without ADB pairing or Wireless Debugging. Grant precise location when starting. Map tiles require mobile data and reveal the approximate viewed area to OpenStreetMap; only on-screen tiles are requested and locally cached. This is NOT the Google Maps route line or a replacement for StreetCross turn-by-turn navigation. Without GPS permission, the older turn card remains.", "Κατά την πλοήγηση το Pillion δείχνει αριστερά ένα μεγάλο βέλος, την απόσταση και την οδηγία που διαβάζει τοπικά από τις ειδοποιήσεις του Google Maps. Με κλειστή οθόνη μπορεί να μεταδίδει μέσω Bluetooth τον χάρτη OpenStreetMap με τη θέση GPS και προαιρετικές οδηγίες, χωρίς ADB ή ασύρματο εντοπισμό σφαλμάτων. Επίτρεψε την ακριβή τοποθεσία κατά την έναρξη. Τα ορατά τμήματα του χάρτη απαιτούν δεδομένα, αποθηκεύονται προσωρινά και αποκαλύπτουν στο OpenStreetMap την περιοχή που βλέπεις. Η λειτουργία δεν εμφανίζει τη γραμμή διαδρομής του Google Maps ούτε υποκαθιστά το StreetCross. Χωρίς άδεια GPS εμφανίζεται μόνο η κάρτα οδηγιών."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, top = 8.dp, end = 6.dp),
            )

            Spacer(Modifier.height(24.dp))
            SectionHeader(tr("Diagnostics", "Διαγνωστικά"))
            SettingsGroup {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Export diagnostic log", "Εξαγωγή αρχείου καταγραφής"), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            tr("Share a log of this app's activity — useful for a bug report from the bike, no computer needed.", "Κοινοποίησε την καταγραφή λειτουργίας για αναφορά προβλήματος χωρίς υπολογιστή."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = onExportDiagnosticLog, shape = RoundedCornerShape(12.dp)) {
                        Text(tr("Share", "Κοινοποίηση"))
                    }
                }
            }
        }

        if (dashSupported) {
            Spacer(Modifier.height(24.dp))
            SectionHeader(tr("Dedicated dash display (experimental)", "Ανεξάρτητη οθόνη καντράν (πειραματική)"))
            SettingsGroup {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (dashEnabled) tr("On", "Ενεργή") else tr("Off", "Ανενεργή"),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        )
                        Text(
                            tr("Google Maps when locked. Overrides the standalone map.", "Google Maps με κλειδωμένο κινητό αντί του αυτόνομου χάρτη."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (dashEnabled) {
                        OutlinedButton(onClick = onDisableDash, shape = RoundedCornerShape(12.dp)) { Text(tr("Disable", "Απενεργοποίηση")) }
                    } else {
                        Button(onClick = onSetUpDash, shape = RoundedCornerShape(12.dp)) { Text(tr("Set up", "Ρύθμιση")) }
                    }
                }
                if (dashEnabled) {
                    GroupDivider()
                    LinkRow(tr("Re-run setup (after a restart)", "Νέα ρύθμιση μετά από επανεκκίνηση")) { onSetUpDash() }
                }
                GroupDivider()
                DashResolutionSelector(dashResolution, onDashResolution)
            }
            Text(
                tr("Requires Wireless debugging for setup and helper restarts. Set up on trusted Wi-Fi. Start, open Maps, then lock. Disable to return to regular mirroring and GPS.", "Για τη ρύθμιση και την επανεκκίνηση της υπηρεσίας χρειάζεται ασύρματος εντοπισμός σφαλμάτων σε έμπιστο Wi-Fi. Ξεκίνησε την προβολή, άνοιξε το Google Maps και κλείδωσε το κινητό. Απενεργοποίησε τη λειτουργία για επιστροφή στην προβολή οθόνης και το GPS."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, top = 8.dp, end = 6.dp),
            )
        }

        Spacer(Modifier.height(24.dp))
        SectionHeader(tr("About", "Πληροφορίες"))
        SettingsGroup {
            AppRow()
            GroupDivider()
            LinkRow(tr("Source code", "Πηγαίος κώδικας")) { uriHandler.openUri(REPO_URL) }
            GroupDivider()
            LinkRow(tr("Report an issue", "Αναφορά προβλήματος")) { uriHandler.openUri("$REPO_URL/issues") }
            GroupDivider()
            LinkRow(tr("Changelog", "Ιστορικό αλλαγών")) { uriHandler.openUri("$REPO_URL/blob/main/CHANGELOG.md") }
        }

        Spacer(Modifier.height(28.dp))
        MadeByCredit { uriHandler.openUri("https://github.com/alexandrevega") }
        Spacer(Modifier.height(4.dp))
        ForkCredit { uriHandler.openUri("https://github.com/vpapaion") }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), content = content)
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun SettingSlider(
    label: String,
    value: String,
    current: Float,
    min: Float,
    max: Float,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(value = current, onValueChange = onChange, valueRange = min..max, steps = steps)
    }
}

@Composable
private fun MirrorFocusSelector(
    selected: MirrorFocus,
    onSelect: (MirrorFocus) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(tr("Visible area", "Ορατή περιοχή"), style = MaterialTheme.typography.bodyMedium)
        Text(
            tr("Choose the part of the app kept in view when zoom crops the image.", "Επίλεξε ποιο τμήμα της εικόνας θα παραμένει ορατό κατά τη μεγέθυνση."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MirrorFocusButton(MirrorFocus.TOP_LEFT, selected, onSelect, Modifier.weight(1f))
            MirrorFocusButton(MirrorFocus.TOP_RIGHT, selected, onSelect, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            MirrorFocusButton(MirrorFocus.CENTER, selected, onSelect, Modifier.fillMaxWidth(0.58f))
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MirrorFocusButton(MirrorFocus.BOTTOM_LEFT, selected, onSelect, Modifier.weight(1f))
            MirrorFocusButton(MirrorFocus.BOTTOM_RIGHT, selected, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MirrorFocusButton(
    option: MirrorFocus,
    selected: MirrorFocus,
    onSelect: (MirrorFocus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = when (option) {
        MirrorFocus.TOP_LEFT -> tr("↖ Top left", "↖ Πάνω αριστερά")
        MirrorFocus.TOP_RIGHT -> tr("Top right ↗", "Πάνω δεξιά ↗")
        MirrorFocus.CENTER -> tr("Center", "Κέντρο")
        MirrorFocus.BOTTOM_LEFT -> tr("↙ Bottom left", "↙ Κάτω αριστερά")
        MirrorFocus.BOTTOM_RIGHT -> tr("Bottom right ↘", "Κάτω δεξιά ↘")
    }
    if (option == selected) {
        Button(onClick = { onSelect(option) }, modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp), shape = RoundedCornerShape(12.dp)) {
            Text(label, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    } else {
        OutlinedButton(onClick = { onSelect(option) }, modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp), shape = RoundedCornerShape(12.dp)) {
            Text(label, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun GoogleMapsOverlaySetting(
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onEnabled(!enabled) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("Large turn panel", "Μεγάλη κάρτα στροφής"), style = MaterialTheme.typography.bodyLarge)
            Text(
                if (enabled) tr("Enabled for active Google Maps navigation", "Κατά την πλοήγηση με Google Maps") else tr("Off", "Ανενεργή"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = onEnabled)
    }
    if (enabled) {
        GroupDivider()
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Notification access", "Πρόσβαση στις ειδοποιήσεις"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr("Allow Pillion, then return here.", "Επίτρεψε την πρόσβαση στο Pillion και επέστρεψε εδώ."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onOpenNotificationAccess, shape = RoundedCornerShape(12.dp)) {
                Text(tr("Open", "Άνοιγμα"))
            }
        }
    }
}


@Composable
private fun ScreenOffDirectionsSetting(
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onEnabled(!enabled) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("Live GPS map with screen off", "Ζωντανός χάρτης GPS με κλειστή οθόνη"), style = MaterialTheme.typography.bodyLarge)
            Text(
                if (enabled) tr("OSM map + Google Maps turn hints via Bluetooth", "Χάρτης OSM και οδηγίες Google Maps μέσω Bluetooth") else tr("Off", "Ανενεργή"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = onEnabled)
    }
}

@Composable
private fun DashResolutionSelector(
    selected: DashResolution,
    onSelect: (DashResolution) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().clickable { choosing = true }.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("Map layout size", "Ανάλυση χάρτη"), style = MaterialTheme.typography.bodyLarge)
            Text(
                "${selected.label} - ${resolutionDetail(selected)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            tr("Change", "Αλλαγή"),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(tr("Map layout size", "Ανάλυση χάρτη")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        tr("Controls how much of the map fits on the dash. The dash always receives a 480 × 240 image — a larger layout just shows more at once.", "Καθορίζει πόση περιοχή φαίνεται στο καντράν. Η εικόνα εξόδου είναι πάντα 480 × 240. Η μεγαλύτερη ανάλυση επιτρέπει να φαίνονται περισσότερα στοιχεία."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    DashResolution.values().forEachIndexed { index, option ->
                        ResolutionDialogRow(
                            option = option,
                            selected = option == selected,
                            onClick = {
                                onSelect(option)
                                choosing = false
                            },
                        )
                        if (index != DashResolution.values().lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosing = false }) {
                    Text(tr("Cancel", "Ακύρωση"))
                }
            },
        )
    }
}

@Composable
private fun ResolutionDialogRow(
    option: DashResolution,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                option.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                resolutionDetail(option),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun resolutionDetail(option: DashResolution): String {
    val tenths = option.width * 10 / DashResolution.Native.width
    val scale = if (tenths % 10 == 0) "${tenths / 10}x" else "${tenths / 10}.${tenths % 10}x"
    return when (option) {
        DashResolution.Native -> tr("Matches the dash panel", "Φυσική ανάλυση καντράν")
        DashResolution.Balanced -> tr("Recommended", "Προτεινόμενη")
        DashResolution.R1920 -> tr("Most detail · heaviest on battery", "Μέγιστη λεπτομέρεια και κατανάλωση")
        else -> tr("$scale · more detail", "$scale · περισσότερη λεπτομέρεια")
    }
}

@Composable
private fun AppRow() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(Res.drawable.app_icon),
            contentDescription = "Pillion",
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)),
        )
        Spacer(Modifier.width(14.dp))
        Column {
            Text("Pillion", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                tr("Version ${AppInfo.VERSION}", "Έκδοση ${AppInfo.VERSION}"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LinkRow(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Icon(
            Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun MadeByCredit(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Made with ", "Δημιουργήθηκε με "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(
            Icons.Filled.Favorite,
            contentDescription = null,
            tint = Color(0xFFFF5C8A),
            modifier = Modifier.size(13.dp),
        )
        Text(tr(" by ", " από "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "@alexandrevega",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ForkCredit(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            tr("Tracer 7 / Pillion Zoom fork by ", "Έκδοση Tracer 7 / Pillion Zoom από "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "@vpapaion",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
