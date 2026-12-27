package app.pillion.core.bike

/** What the bike asks for before it accepts a phone: its own 14-character ID and a 6-character code. */
internal data class PairingCode(val ccuId: String, val passkey: String) {
    val valid get() = ccuId.length == ID_LENGTH && passkey.length == PASSKEY_LENGTH && (ccuId + passkey).all { it in '!'..'~' }

    /** Never print the code: diagnostic logs get shared. */
    override fun toString() = "PairingCode(…${ccuId.takeLast(4)})"

    companion object {
        const val ID_LENGTH = 14
        const val PASSKEY_LENGTH = 6
        private val prefixes = listOf("YCCU_", "YSCCU_")

        fun isId(value: String) = value.length == ID_LENGTH && value.all(Char::isLetterOrDigit)
        fun isPasskey(value: String) = value.length == PASSKEY_LENGTH && value.all(Char::isLetterOrDigit)

        /** Same rule as the dash link, so whatever already works for the map is found here too. */
        fun isBikeName(name: String?) = name?.contains("CCU") == true

        /** "YCCU_ABCDEF12345678" -> "ABCDEF12345678"; null for devices that are not the bike. */
        fun idFromDeviceName(name: String?): String? {
            val prefix = prefixes.firstOrNull { name?.startsWith(it) == true } ?: return null
            return name!!.removePrefix(prefix).takeIf(::isId)
        }

        /**
         * Reads a scanned or pasted code: ID followed by passkey, possibly inside a longer text. With the
         * paired bike's ID known, the text must contain it, so an unrelated QR is never accepted.
         */
        fun read(text: String, knownId: String?): PairingCode? {
            val compact = text.filter(Char::isLetterOrDigit)
            if (knownId != null) {
                for (candidate in listOf(compact, compact.reversed())) {
                    val at = candidate.indexOf(knownId)
                    if (at < 0) continue
                    val passkey = candidate.drop(at + ID_LENGTH).take(PASSKEY_LENGTH)
                    if (isPasskey(passkey)) return PairingCode(knownId, passkey)
                }
                return null
            }
            if (text.trim().length != ID_LENGTH + PASSKEY_LENGTH) return null
            return PairingCode(compact.take(ID_LENGTH), compact.drop(ID_LENGTH)).takeIf { it.valid }
        }
    }
}
