package app.pillion.core.bike

/**
 * The bike introduces itself: once the phone listens for it on classic Bluetooth, the control unit dials
 * in, and when asked it tells its own ID and code. Each message there is 0x01, a 4-byte length, the content and 0x04.
 */
internal class HandoffReader {
    private val header = ByteArray(4)
    private var headerSize = -1 // -1: waiting for the start byte
    private var content = ByteArray(0)
    private var received = 0

    /** Feeds one byte; returns the content of a message when this byte completes it. */
    fun add(value: Byte): ByteArray? {
        if (headerSize < 0) {
            if (value.toInt() == START) { headerSize = 0; received = 0 }
            return null
        }
        if (headerSize < header.size) {
            header[headerSize++] = value
            if (headerSize == header.size) {
                val size = header.fold(0) { sum, b -> (sum shl 8) or (b.toInt() and 0xFF) }
                if (size in 1..MAX_CONTENT) content = ByteArray(size) else headerSize = -1
            }
            return null
        }
        content[received++] = value
        if (received < content.size) return null
        headerSize = -1
        return content
    }

    companion object {
        private const val START = 1
        private const val END: Byte = 4
        private const val MAX_CONTENT = 65_536
        private const val INTRODUCTION = 0x013A

        /** "What do I need to connect to you?" The bike answers with [INTRODUCTION]. */
        val QUESTION = byteArrayOf(0x01, 0x39)
        /** "Which unit are you?" Only the ID comes back; it shows whether the bike answers a stranger at all. */
        val WHO = byteArrayOf(0x01, 0x30)

        /** Wraps [content] for the classic link. */
        fun frame(content: ByteArray): ByteArray = byteArrayOf(START.toByte()) +
            ByteArray(4) { (content.size ushr (24 - 8 * it)).toByte() } + content + byteArrayOf(END)

        /** The bike's ID and code, or null when the message is about something else. */
        fun pairingCode(content: ByteArray): PairingCode? {
            val end = 2 + PairingCode.ID_LENGTH
            if (YccuPackets.command(content) != INTRODUCTION || content.size < end + PairingCode.PASSKEY_LENGTH) return null
            return PairingCode(
                content.decodeToString(2, end),
                content.decodeToString(end, end + PairingCode.PASSKEY_LENGTH),
            ).takeIf { it.valid }
        }
    }
}
