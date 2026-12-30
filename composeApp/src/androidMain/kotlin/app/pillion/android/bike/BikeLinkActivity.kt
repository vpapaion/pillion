package app.pillion.android.bike

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.pillion.android.AndroidSettingsStore
import app.pillion.android.AppPermissions
import app.pillion.android.DiagnosticLog
import app.pillion.core.AppInfo
import app.pillion.core.bike.BikeLinkState
import app.pillion.core.bike.PairingCode
import app.pillion.core.tr
import app.pillion.ui.InfoCard
import app.pillion.ui.PillionTheme
import app.pillion.ui.ScreenTitle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Set-up of the bike's native call, message, music and weather screens. */
class BikeLinkActivity : ComponentActivity() {
    private val store by lazy { BikeLinkStore(this) }
    private var ccuId by mutableStateOf("")
    private var passkey by mutableStateOf("")
    private var saved by mutableStateOf(false)
    private var bikeName by mutableStateOf<String?>(null)
    private var useCode by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val code = store.code
        saved = code != null && !store.fromBike
        useCode = saved
        if (saved) { ccuId = code?.ccuId.orEmpty(); passkey = code?.passkey.orEmpty() }
        else ccuId = store.pairedBikeId().orEmpty()
        val theme = AndroidSettingsStore(this).themeMode()
        setContent {
            // A typed code must not reach the dash or a screenshot; the connection steps may, they help to find a fault.
            LaunchedEffect(useCode) {
                window.setFlags(if (useCode) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE)
            }
            PillionTheme(theme) { Screen() }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshBike() // the rider may be back from Android's Bluetooth settings
    }

    private fun refreshBike() {
        bikeName = store.pairedBikeName()
        if (ccuId.isEmpty()) ccuId = store.pairedBikeId().orEmpty()
    }

    private fun openBluetoothSettings() {
        runCatching { startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }

    private fun scan() {
        message = null
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode -> read(barcode.rawValue.orEmpty()) }
            .addOnFailureListener {
                message = tr("The scanner could not open. Type the code instead.", "Δεν άνοιξε ο σαρωτής. Πληκτρολόγησε τον κωδικό.")
            }
    }

    private fun read(text: String) {
        val known = store.pairedBikeId()
        val code = PairingCode.read(text, known)
        if (code == null) {
            message = if (known == null)
                tr("This QR code is not in a form I can read. Type the ID and the code.", "Δεν αναγνωρίζεται αυτό το QR. Πληκτρολόγησε το ID και τον κωδικό.")
            else tr("This QR code does not contain your bike's ID (…${known.takeLast(4)}).", "Το QR δεν περιέχει το ID της μηχανής σου (…${known.takeLast(4)}).")
            return
        }
        ccuId = code.ccuId
        passkey = code.passkey
        message = tr("Code read. Tap Connect.", "Ο κωδικός διαβάστηκε. Πάτησε «Σύνδεση».")
    }

    private fun askOrConnect() {
        message = null
        if (BikeLinkStore.missing(this).isEmpty()) connect() else AppPermissions.open(this)
    }

    private fun connect() {
        refreshBike()
        if (useCode) {
            val code = PairingCode(ccuId.trim(), passkey.trim())
            if (!code.valid) {
                message = tr("The ID has 14 characters and the code has 6.", "Το ID έχει 14 χαρακτήρες και ο κωδικός 6.")
                return
            }
            store.code = code
            saved = true
        } else {
            if (!store.fromBike) store.code = null
            saved = false
            if (bikeName == null) {
                message = tr("No paired bike was found. Pair it first, as described above.", "Δεν βρέθηκε συζευγμένη μηχανή. Κάνε πρώτα σύζευξη, όπως περιγράφεται παραπάνω.")
                return
            }
        }
        store.enabled = true
        BikeLinkService.clearResult()
        BikeLinkService.startIfEnabled(this)
    }

    /** Everything needed to see where a connection stops. No bike ID, no code, no names or messages. */
    private fun diagnosis(): String {
        val steps = BikeLinkService.progress.value
        fun mark(done: Boolean) = if (done) "✓" else "–"
        val location = getSystemService(LocationManager::class.java)?.let { Build.VERSION.SDK_INT < 28 || it.isLocationEnabled }
        return buildString {
            appendLine("Synodos ${AppInfo.VERSION} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
            appendLine("state=${BikeLinkService.state.value} paired=${bikeName != null} nameLength=${bikeName?.length} location=$location missing=${AppPermissions.missing(this@BikeLinkActivity)}")
            appendLine("listening ${mark(steps.listening)} called ${mark(steps.called)} details ${mark(steps.introduced)} connected ${mark(steps.connected)} accepted ${mark(steps.accepted)}")
            append(DiagnosticLog.tail(this@BikeLinkActivity, "bike link"))
        }
    }

    private fun copyDiagnosis() {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Synodos", diagnosis()))
        message = tr("Copied. Paste it in a message.", "Αντιγράφηκε. Κάνε επικόλληση σε ένα μήνυμα.")
    }

    private fun disconnect() {
        store.enabled = false
        stopService(Intent(this, BikeLinkService::class.java))
    }

    private fun forget() {
        disconnect()
        store.code = null
        saved = false
        passkey = ""
        useCode = false
        BikeLinkService.clearResult()
    }

    @Composable
    private fun Screen() {
        val state by BikeLinkService.state.collectAsState()
        val progress by BikeLinkService.progress.collectAsState()
        val on = state.running
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScreenTitle(tr("Bike screens", "Οθόνες μηχανής"), onBack = ::finish)
            Text(tr("Calls, messages, music and weather on the bike's own screens, without the Yamaha app. Works with the phone locked.",
                "Κλήσεις, μηνύματα, μουσική και καιρός στις οθόνες της ίδιας της μηχανής, χωρίς την εφαρμογή της Yamaha. Λειτουργεί και με κλειδωμένο κινητό."),
                style = MaterialTheme.typography.bodyMedium)

            InfoCard(highlight = state == BikeLinkState.CONNECTED, warning = state.failed) {
                Text(state.label(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (on && state != BikeLinkState.BLUETOOTH_OFF) {
                    Step(progress.listening, tr("The phone is ready for the bike", "Το κινητό είναι έτοιμο για τη μηχανή"))
                    Step(progress.called, tr("The bike called the phone", "Η μηχανή κάλεσε το κινητό"))
                    Step(progress.introduced, tr("The bike's ID and code", "Στοιχεία της μηχανής (τα δίνει η ίδια)"))
                    Step(progress.connected, tr("Bluetooth connection", "Σύνδεση Bluetooth"))
                    Step(progress.accepted, tr("The bike accepted the phone", "Η μηχανή δέχτηκε το κινητό"))
                    if (progress.accepted && progress.shared) Text(tr("Yamaha's app is connected too; both share the same link.",
                        "Είναι συνδεδεμένη και η εφαρμογή της Yamaha· μοιράζονται την ίδια σύνδεση."), style = MaterialTheme.typography.bodySmall)
                    progress.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (!progress.accepted) Text(tr(
                        "Close the Yamaha app completely, then turn the bike off, wait 20 seconds and turn it on again with this screen open.",
                        "Κλείσε τελείως την εφαρμογή της Yamaha. Μετά σβήσε τη μηχανή, περίμενε 20 δευτερόλεπτα και άναψέ την ξανά με αυτή την οθόνη ανοιχτή."),
                        style = MaterialTheme.typography.bodySmall)
                }
                val advice = when (state) {
                    BikeLinkState.UNSUPPORTED -> tr("Share the log below: it shows which link your bike offers.",
                        "Κοινοποίησε το αρχείο καταγραφής πιο κάτω: δείχνει ποια σύνδεση προσφέρει η μηχανή σου.")
                    BikeLinkState.NOT_PAIRED -> tr("Select Discovery Mode on the bike and tap Connect again. You have 30 seconds to confirm the number.",
                        "Επίλεξε «Discovery Mode» στη μηχανή και πάτησε ξανά «Σύνδεση». Έχεις 30 δευτερόλεπτα για να επιβεβαιώσεις τον αριθμό.")
                    else -> null
                }
                advice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (on) OutlinedButton(onClick = ::disconnect) { Text(tr("Disconnect", "Αποσύνδεση")) }
            }

            if (!on) {
                if (!useCode) {
                    val name = bikeName
                    if (name != null) Text(tr("Paired bike: $name", "Συζευγμένη μηχανή: $name"), style = MaterialTheme.typography.titleMedium)
                    else if (BikeLinkStore.missing(this@BikeLinkActivity).isEmpty()) InfoCard {
                        Text(tr("Pair the bike first", "Κάνε πρώτα σύζευξη"), fontWeight = FontWeight.SemiBold)
                        Text(tr("On the bike: Applications → Connectivity Settings → Connection → Bluetooth → Discovery Mode. Then choose YCCU… in the phone's Bluetooth settings and confirm the number on both.",
                            "Στη μηχανή: Applications → Connectivity Settings → Connection → Bluetooth → Discovery Mode. Μετά διάλεξε το YCCU… στις ρυθμίσεις Bluetooth του κινητού και επιβεβαίωσε τον αριθμό και στα δύο."),
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = ::openBluetoothSettings) { Text(tr("Bluetooth settings", "Ρυθμίσεις Bluetooth")) }
                    }
                } else CodeFields()
                Button(onClick = ::askOrConnect, modifier = Modifier.fillMaxWidth().height(52.dp),
                    enabled = !useCode || (ccuId.length == PairingCode.ID_LENGTH && passkey.length == PairingCode.PASSKEY_LENGTH)) {
                    Text(tr("Connect", "Σύνδεση"))
                }
                TextButton(onClick = { useCode = !useCode; message = null }) {
                    Text(if (useCode) tr("Connect without a code", "Σύνδεση χωρίς κωδικό")
                        else tr("I have the bike's QR or code", "Έχω QR ή κωδικό της μηχανής"))
                }
            }
            OutlinedButton(onClick = ::copyDiagnosis, modifier = Modifier.fillMaxWidth()) { Text(tr("Copy diagnosis", "Αντιγραφή διάγνωσης")) }
            TextButton(onClick = { DiagnosticLog.share(this@BikeLinkActivity) }) { Text(tr("Share the log", "Κοινοποίηση αρχείου καταγραφής")) }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }

            Text(tr("What is shown is chosen in Calls & messages. Music needs notification access. For weather, your approximate position is sent to open-meteo.com. The code stays on this phone.",
                "Το τι εμφανίζεται το επιλέγεις στις «Κλήσεις και μηνύματα». Η μουσική χρειάζεται πρόσβαση στις ειδοποιήσεις. Για τον καιρό στέλνεται η κατά προσέγγιση θέση σου στο open-meteo.com. Ο κωδικός μένει σε αυτό το κινητό."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (saved && !on) TextButton(onClick = ::forget) { Text(tr("Forget the code", "Διαγραφή κωδικού")) }
            Spacer(Modifier.height(8.dp))
        }
    }

    @Composable
    private fun Step(done: Boolean, text: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                contentDescription = if (done) tr("Done", "Έγινε") else tr("Waiting", "Σε αναμονή"),
                tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }

    /** Models whose unit has a printed QR code (it is on the unit itself, under the seat). */
    @Composable
    private fun CodeFields() {
        Text(tr("On models with a QR code, it is printed on the connectivity unit (CCU) under the seat.",
            "Στα μοντέλα με QR, βρίσκεται πάνω στη μονάδα συνδεσιμότητας (CCU), κάτω από τη σέλα."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = ::scan, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
            Text(tr("Scan QR code", "Σάρωση QR"), Modifier.padding(start = 10.dp))
        }
        val keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)
        OutlinedTextField(ccuId, { ccuId = it.trim().take(PairingCode.ID_LENGTH) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(tr("Bike ID", "ID μηχανής")) }, keyboardOptions = keyboard,
            supportingText = { Text(tr("What follows YCCU_ in the Bluetooth name", "Ό,τι ακολουθεί το YCCU_ στο όνομα Bluetooth")) })
        OutlinedTextField(passkey, { passkey = it.trim().take(PairingCode.PASSKEY_LENGTH) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(tr("6-character code", "Κωδικός 6 χαρακτήρων")) }, keyboardOptions = keyboard)
    }
}
