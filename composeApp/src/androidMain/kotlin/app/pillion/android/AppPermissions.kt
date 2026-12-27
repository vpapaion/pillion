package app.pillion.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import app.pillion.core.tr

/** Everything the app may ask Android for. Asked in one place, [PermissionsActivity], and only checked elsewhere. */
internal enum class Access {
    BLUETOOTH, LOCATION, NOTIFICATIONS, CALLS, LISTENER, OVERLAY, BATTERY;

    val title get() = when (this) {
        BLUETOOTH -> tr("Nearby devices (Bluetooth)", "Συσκευές σε κοντινή απόσταση (Bluetooth)")
        LOCATION -> tr("Location", "Τοποθεσία")
        NOTIFICATIONS -> tr("Show notifications", "Εμφάνιση ειδοποιήσεων")
        CALLS -> tr("Phone calls", "Τηλεφωνικές κλήσεις")
        LISTENER -> tr("Read notifications", "Ανάγνωση ειδοποιήσεων")
        OVERLAY -> tr("Display over other apps", "Εμφάνιση πάνω από άλλες εφαρμογές")
        BATTERY -> tr("Battery without restrictions", "Μπαταρία χωρίς περιορισμούς")
    }

    val reason get() = when (this) {
        BLUETOOTH -> tr("Connects to the bike.", "Για τη σύνδεση με τη μηχανή.")
        LOCATION -> tr("For the map, the route and the weather.", "Για τον χάρτη, τη διαδρομή και τον καιρό.")
        NOTIFICATIONS -> tr("The Stop and Black screen buttons.", "Για τα κουμπιά «Διακοπή» και «Μαύρη οθόνη».")
        CALLS -> tr("Answer and end calls from the handlebar.", "Για απάντηση και τερματισμό κλήσης από το τιμόνι.")
        LISTENER -> tr("Messages, music and Google Maps directions.", "Για μηνύματα, μουσική και οδηγίες Google Maps.")
        OVERLAY -> tr("Black screen, and return to your app after unlocking.", "Για τη μαύρη οθόνη και την επαναφορά μετά το ξεκλείδωμα.")
        BATTERY -> tr("The ride is not cut off with the screen off.", "Για να μη διακόπτεται με κλειστή οθόνη.")
    }

    /** Asked with Android's own dialogs, all in one go; empty for those with a settings page instead. */
    val runtime: List<String> get() = when (this) {
        BLUETOOTH -> if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) else emptyList()
        LOCATION -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        CALLS -> if (Build.VERSION.SDK_INT >= 26) listOf(Manifest.permission.ANSWER_PHONE_CALLS) else emptyList()
        else -> emptyList()
    }
    val hasOwnPage get() = this == LISTENER || this == OVERLAY || this == BATTERY
}

internal object AppPermissions {
    /** What this phone knows about. */
    fun relevant(context: Context) = Access.entries.filter {
        when (it) {
            Access.CALLS -> it.runtime.isNotEmpty() && context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
            Access.OVERLAY -> PocketScreen.supported()
            Access.LISTENER, Access.BATTERY -> true
            else -> it.runtime.isNotEmpty()
        }
    }

    fun missing(context: Context) = relevant(context).filterNot { granted(context, it) }

    fun granted(context: Context, access: Access): Boolean = when (access) {
        Access.LISTENER -> Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            .split(':').any { it.substringBefore('/') == context.packageName }
        Access.OVERLAY -> PocketScreen.allowed(context)
        Access.BATTERY -> context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
        // An approximate position is enough to work; do not nag for the exact one.
        Access.LOCATION -> access.runtime.any { has(context, it) }
        else -> access.runtime.all { has(context, it) }
    }

    private fun has(context: Context, name: String) = context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    fun open(activity: Activity) = activity.startActivity(Intent(activity, PermissionsActivity::class.java))

    /** The page nearest to the switch, with broader ones for phones that lack it. */
    @SuppressLint("BatteryLife", "InlinedApi")
    fun pages(context: Context, access: Access): List<Intent> {
        val self = Uri.parse("package:${context.packageName}")
        return when (access) {
            Access.LISTENER -> listOf(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, GoogleMapsNavigationListenerService::class.java).flattenToString()),
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            Access.OVERLAY -> listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self))
            Access.BATTERY -> listOf(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, self),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            else -> emptyList()
        } + appPage(context)
    }

    fun appPage(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
}
