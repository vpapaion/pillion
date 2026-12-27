package app.pillion.android.bike

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.pillion.android.AndroidSettingsStore
import app.pillion.android.DiagnosticLog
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

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (BikeLinkStore.missing(this).isEmpty()) { refreshBike(); if (bikeName != null || useCode) connect() }
        else message = tr("Allow Bluetooth access so the bike can be found.", "Επίτρεψε την πρόσβαση Bluetooth για να βρεθεί η μηχανή.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) // the code must not reach the dash or screenshots
        val code = store.code
        saved = code != null && !store.fromBike
        useCode = saved
        if (saved) { ccuId = code?.ccuId.orEmpty(); passkey = code?.passkey.orEmpty() }
        else ccuId = store.pairedBikeId().orEmpty()
        val theme = AndroidSettingsStore(this).themeMode()
        setContent { PillionTheme(theme) { Screen() } }
        // Asked once, together, on arrival: without it not even the paired bike's name can be read.
        if (savedInstanceState == null && BikeLinkStore.missing(this).isNotEmpty()) askOrConnect()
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
        val wanted = BikeLinkStore.missing(this).toMutableList()
        if (wanted.isEmpty()) return connect()
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        permissions.launch(wanted.toTypedArray())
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
        var answering by remember {
            mutableStateOf(Build.VERSION.SDK_INT >= 26 &&
                checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED)
        }
        val askAnswering = androidx.activity.compose.rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()) { answering = it }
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
                    Step(progress.introduced, tr("The bike's ID and code", "Στοιχεία της μηχανής (τα στέλνει μόνη της)"))
                    Step(progress.connected, tr("Bluetooth connection", "Σύνδεση Bluetooth"))
                    Step(progress.accepted, tr("The bike accepted the phone", "Η μηχανή δέχτηκε το κινητό"))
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
            TextButton(onClick = { DiagnosticLog.share(this@BikeLinkActivity) }) { Text(tr("Share the log", "Κοινοποίηση αρχείου καταγραφής")) }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }

            if (Build.VERSION.SDK_INT >= 26 && !answering) InfoCard {
                Text(tr("Answer from the handlebar", "Απάντηση από το τιμόνι"), fontWeight = FontWeight.SemiBold)
                Text(tr("Lets the bike's buttons answer and end calls.", "Τα κουμπιά της μηχανής θα απαντούν και θα τερματίζουν κλήσεις."),
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { askAnswering.launch(Manifest.permission.ANSWER_PHONE_CALLS) }) { Text(tr("Allow", "Να επιτρέπεται")) }
                }
            }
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
