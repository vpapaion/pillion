package app.pillion.core.bike

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** What the handshake needs from the Bluetooth connection. */
internal interface BikePort {
    suspend fun send(message: ByteArray)
    suspend fun sendLong(message: ByteArray)
}

internal class BikeLinkClosed : Exception("connection ended")

/** Introduces the phone after the Bluetooth connection is up. */
internal class BikeHandshake(
    private val port: BikePort,
    private val verdictMs: Long = 8_000L,
    private val signMs: Long = 12_000L,
    private val nextId: () -> Int,
) {
    enum class Result { ACCEPTED, REFUSED, NO_ANSWER }

    private val verdict = CompletableDeferred<Boolean>()
    /** An accepted phone is told the unit's version and asked for the time, language and so on. */
    private val request = CompletableDeferred<Unit>()

    private var started = false
    /** The bike said "accepted" before this app introduced itself: Yamaha's app holds the same Bluetooth connection. */
    var sharedLink = false
        private set

    fun received(message: ByteArray) {
        val event = YccuPackets.parse(message)
        if (event is BikeEvent.Authenticated) {
            if (event.accepted && !started) sharedLink = true
            verdict.complete(event.accepted)
        }
        else if (event != null || YccuPackets.command(message) == VERSION) request.complete(Unit)
    }

    fun closed() {
        verdict.completeExceptionally(BikeLinkClosed())
        request.completeExceptionally(BikeLinkClosed())
    }

    suspend fun run(code: PairingCode?): Result {
        started = true
        var accepted = sharedLink
        if (code != null && !accepted) {
            port.sendLong(YccuPackets.authenticate(code.ccuId, code.passkey))
            val answer = withTimeoutOrNull(verdictMs) { verdict.await() }
            if (answer == false) return Result.REFUSED
            accepted = answer == true
        }
        port.send(YccuPackets.identify(nextId()))
        if (accepted) return Result.ACCEPTED
        // No verdict is not a refusal: what the bike does next tells.
        return if (withTimeoutOrNull(signMs) { request.await() } != null) Result.ACCEPTED else Result.NO_ANSWER
    }

    private companion object { const val VERSION = 0x0001 }
}
