package app.pillion.core.bike

import app.pillion.core.tr

/** Connection to the bike's own call, message, music and weather screens. */
enum class BikeLinkState {
    OFF, BLUETOOTH_OFF, SEARCHING, CONNECTING, CONNECTED, WRONG_CODE;

    fun label(): String = when (this) {
        OFF -> tr("Off", "Ανενεργή")
        BLUETOOTH_OFF -> tr("Turn on Bluetooth", "Ενεργοποίησε το Bluetooth")
        SEARCHING -> tr("Looking for the bike…", "Αναζήτηση της μηχανής…")
        CONNECTING -> tr("Connecting…", "Σύνδεση…")
        CONNECTED -> tr("Connected", "Συνδεδεμένη")
        WRONG_CODE -> tr("The bike refused the code", "Η μηχανή δεν δέχτηκε τον κωδικό")
    }
}
