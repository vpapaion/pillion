package app.pillion.core

/** Static facts about this build. */
object AppInfo {
    /** The product name shown to riders. The code keeps the name of the project it is based on, Pillion. */
    const val NAME = "Synodos"

    /**
     * The user-facing version, sourced from **each platform's own build config** — Android's
     * `versionName` (via `BuildConfig`) and iOS's `CFBundleShortVersionString`. So the platforms
     * version independently (Android and iOS can be at different versions), each set in one place.
     */
    val VERSION: String get() = platformAppVersion()

    /** GitHub "owner/repo" used for the in-app update check and the source link. */
    const val REPO = "vpapaion/pillion"

    val CREATORS get() = listOf(
        Creator("Vaios Papaioannou", tr("Creator of Synodos", "Δημιουργός του Synodos"), "https://github.com/vpapaion"),
        Creator("Alexandre Vega", tr("Creator of Pillion, the app Synodos is built on", "Δημιουργός του Pillion, της εφαρμογής στην οποία βασίζεται το Synodos"),
            "https://github.com/alexandrevega/pillion"),
        Creator("C0Newb", tr("Creator of YammiC, whose research made the bike screens possible", "Δημιουργός του YammiC, στην έρευνα του οποίου βασίζονται οι «Οθόνες μηχανής»"),
            "https://github.com/C0Newb/YammiC"),
    )
}

/** Someone whose work this app is. */
class Creator(val name: String, val role: String, val url: String)

/** The platform build's user-facing version string. */
internal expect fun platformAppVersion(): String
