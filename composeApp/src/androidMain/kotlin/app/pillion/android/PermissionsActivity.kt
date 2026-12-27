package app.pillion.android

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.pillion.core.tr
import app.pillion.ui.InfoCard
import app.pillion.ui.LanguagePicker
import app.pillion.ui.PillionTheme

/**
 * The one place where the app asks for access. A single tap goes through everything: first Android's own
 * dialogs, then the few pages Android insists the rider visits, one after the other without coming back here.
 */
class PermissionsActivity : ComponentActivity() {
    private var missing by mutableStateOf<List<Access>>(emptyList())
    private var asked by mutableStateOf(false)
    /** Pages still to visit in this round. */
    private val queue = ArrayDeque<Access>()
    private var onPage = false
    /** Android resumes this screen once more right after its dialogs; only a real visit counts as "back". */
    private var left = false

    private val dialogs = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { nextPage() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { state ->
            asked = state.getBoolean("asked")
            onPage = state.getBoolean("onPage")
            left = onPage
            state.getStringArrayList("queue")?.forEach { queue.add(Access.valueOf(it)) }
        }
        AndroidSettingsStore(this).setPermissionsSeen()
        val theme = AndroidSettingsStore(this).themeMode()
        setContent { PillionTheme(theme) { Surface(Modifier.fillMaxSize()) { Screen() } } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("asked", asked)
        outState.putBoolean("onPage", onPage)
        outState.putStringArrayList("queue", ArrayList(queue.map { it.name }))
    }

    override fun onResume() {
        super.onResume()
        missing = AppPermissions.missing(this)
        if (onPage && left) { onPage = false; left = false; nextPage() }
    }

    override fun onPause() {
        super.onPause()
        if (onPage) left = true
    }

    private fun askAll() {
        val wanted = AppPermissions.missing(this)
        queue.clear()
        queue.addAll(wanted.filter { it.hasOwnPage })
        val names = wanted.flatMap { it.runtime }
        if (names.isEmpty()) nextPage() else dialogs.launch(names.toTypedArray())
    }

    private fun askOne(access: Access) {
        queue.clear()
        if (access.hasOwnPage) { queue.add(access); nextPage() } else dialogs.launch(access.runtime.toTypedArray())
    }

    private fun nextPage() {
        missing = AppPermissions.missing(this)
        asked = true
        while (queue.isNotEmpty()) {
            val access = queue.removeFirst()
            if (access in missing && openFirst(AppPermissions.pages(this, access))) return
        }
        if (missing.isEmpty()) finish()
    }

    private fun openFirst(pages: List<Intent>): Boolean = pages.any { page ->
        runCatching { startActivity(page) }.isSuccess
    }.also { onPage = it }

    @Composable
    private fun Screen() {
        val all = AppPermissions.relevant(this)
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LanguagePicker()
                Text(tr("Permissions", "Άδειες"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(if (missing.isEmpty()) tr("Everything is ready.", "Όλα είναι έτοιμα.")
                    else tr("All of them once, here. Android opens a page of its own for the last ones: turn the switch on and go back.",
                        "Όλες μαζί, μία φορά, εδώ. Για τις τελευταίες το Android ανοίγει δική του σελίδα: άναψε τον διακόπτη και πάτησε «Πίσω»."),
                    style = MaterialTheme.typography.bodyMedium)
                all.forEach { access ->
                    val done = access !in missing
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !done, role = Role.Button) { askOne(access) }.heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (done) tr("Allowed", "Επιτρέπεται") else tr("Missing", "Λείπει"),
                            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(access.title, style = MaterialTheme.typography.titleMedium)
                            Text(access.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (asked && missing.isNotEmpty()) InfoCard {
                    Text(tr("Is a switch greyed out, or does nothing happen?", "Ο διακόπτης είναι γκρι ή δεν γίνεται τίποτα;"), fontWeight = FontWeight.SemiBold)
                    Text(if (Build.VERSION.SDK_INT >= 33 && missing.any { it.hasOwnPage })
                        tr("Android blocks some switches for apps installed outside Google Play. Open App info, tap ⋮ at the top right, choose \"Allow restricted settings\" and try again.",
                            "Το Android μπλοκάρει κάποιους διακόπτες σε εφαρμογές εκτός Google Play. Άνοιξε τις «Πληροφορίες εφαρμογής», πάτησε ⋮ πάνω δεξιά, διάλεξε να επιτρέπονται οι περιορισμένες ρυθμίσεις και δοκίμασε ξανά.")
                        else tr("After two refusals Android stops asking. Open App info and choose Permissions.",
                            "Μετά από δύο αρνήσεις το Android δεν ξαναρωτάει. Άνοιξε τις «Πληροφορίες εφαρμογής» και διάλεξε «Άδειες»."),
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { openFirst(listOf(AppPermissions.appPage(this@PermissionsActivity))) }) {
                        Text(tr("App info", "Πληροφορίες εφαρμογής"))
                    }
                }
                Text(tr("Screen sharing is not a permission that lasts: Android asks for it at every start.",
                    "Η κοινή χρήση οθόνης δεν είναι μόνιμη άδεια: το Android τη ζητάει σε κάθε έναρξη."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Button(onClick = { if (missing.isEmpty()) finish() else askAll() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(if (missing.isEmpty()) tr("Continue", "Συνέχεια") else tr("Allow everything", "Να επιτρέπονται όλες"),
                        style = MaterialTheme.typography.titleMedium)
                }
                if (missing.isNotEmpty()) TextButton(onClick = ::finish) { Text(tr("Continue without them", "Συνέχεια χωρίς αυτές")) }
            }
        }
    }
}
