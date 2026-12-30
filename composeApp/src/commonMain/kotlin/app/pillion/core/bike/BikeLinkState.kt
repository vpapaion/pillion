package app.pillion.core.bike

import app.pillion.core.tr

/** Connection to the bike's own call, message, music and weather screens. */
enum class BikeLinkState {
    OFF, BLUETOOTH_OFF, SEARCHING, PAIRING, CONNECTING, CONNECTED, NOT_PAIRED, WRONG_CODE, UNSUPPORTED;

    /** The attempt is over and only the rider can change the outcome. */
    val failed get() = this == NOT_PAIRED || this == WRONG_CODE || this == UNSUPPORTED
    val running get() = this != OFF && !failed

    fun label(): String = when (this) {
        OFF -> tr("Off", "Ανενεργή")
        BLUETOOTH_OFF -> tr("Turn on Bluetooth", "Ενεργοποίησε το Bluetooth")
        SEARCHING -> tr("Waiting for the bike…", "Περιμένω τη μηχανή…")
        CONNECTING -> tr("Connecting…", "Σύνδεση…")
        CONNECTED -> tr("Connected", "Συνδεδεμένη")
        PAIRING -> tr("Confirm the number on the bike and the phone", "Επιβεβαίωσε τον αριθμό στη μηχανή και στο κινητό")
        NOT_PAIRED -> tr("Pairing was not completed", "Η σύζευξη δεν ολοκληρώθηκε")
        UNSUPPORTED -> tr("This bike uses a different link", "Η μηχανή χρησιμοποιεί άλλη σύνδεση")
        WRONG_CODE -> tr("The bike refused the code", "Η μηχανή δεν δέχτηκε τον κωδικό")
    }
}

/** How far the connection got, so the rider sees where it stops instead of one endless "searching". */
data class BikeLinkProgress(
    /** The phone is ready for the bike to dial in. */ val listening: Boolean = false,
    /** The bike dialled the phone over classic Bluetooth in this run. */ val called: Boolean = false,
    /** The bike sent its ID and code, now or at an earlier connection. */ val introduced: Boolean = false,
    val connected: Boolean = false,
    val accepted: Boolean = false,
    /** Yamaha's app is connected too and opened the door for both. */ val shared: Boolean = false,
    /** Why the last attempt ended. */ val problem: String? = null,
)
