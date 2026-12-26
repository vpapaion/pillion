package app.pillion.core

/**
 * The link cannot come up until the rider changes something (Bluetooth off, dash not paired), as
 * opposed to a bike that is merely switched off. Before the first connection it is reported at once.
 */
class DashSetupException(message: String) : Exception(message)

/**
 * How long to wait before dialling the dash again. Quick at first (a tunnel, an ignition cycle),
 * then relaxed, so a fuel or coffee stop neither ends the session nor drains the phone.
 */
internal object ReconnectPolicy {
    const val FAST_MS = 1_500L
    const val SLOW_MS = 8_000L
    private const val FAST_ATTEMPTS = 40

    fun delayMs(consecutiveFailures: Int): Long =
        if (consecutiveFailures <= FAST_ATTEMPTS) FAST_MS else SLOW_MS
}
