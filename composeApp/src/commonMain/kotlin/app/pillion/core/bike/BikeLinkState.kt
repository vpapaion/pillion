package app.pillion.core.bike

import app.pillion.core.tr

/** Connection to the bike's own call, message, music and weather screens. */
enum class BikeLinkState {
    OFF, BLUETOOTH_OFF, SEARCHING, PAIRING, CONNECTING, CONNECTED, NOT_PAIRED, CODE_NEEDED, WRONG_CODE, UNSUPPORTED;

    /** The attempt is over and only the rider can change the outcome. */
    val failed get() = this == NOT_PAIRED || this == CODE_NEEDED || this == WRONG_CODE || this == UNSUPPORTED
    val running get() = this != OFF && !failed

    fun label(): String = when (this) {
        OFF -> tr("Off", "Ανενεργή")
        BLUETOOTH_OFF -> tr("Turn on Bluetooth", "Ενεργοποίησε το Bluetooth")
        SEARCHING -> tr("Looking for the bike…", "Αναζήτηση της μηχανής…")
        CONNECTING -> tr("Connecting…", "Σύνδεση…")
        CONNECTED -> tr("Connected", "Συνδεδεμένη")
        PAIRING -> tr("Confirm the number on the bike and the phone", "Επιβεβαίωσε τον αριθμό στη μηχανή και στο κινητό")
        NOT_PAIRED -> tr("Pairing was not completed", "Η σύζευξη δεν ολοκληρώθηκε")
        CODE_NEEDED -> tr("The bike did not accept a connection without a code", "Η μηχανή δεν δέχτηκε σύνδεση χωρίς κωδικό")
        UNSUPPORTED -> tr("This bike uses a different link", "Η μηχανή χρησιμοποιεί άλλη σύνδεση")
        WRONG_CODE -> tr("The bike refused the code", "Η μηχανή δεν δέχτηκε τον κωδικό")
    }
}
