package app.pillion

import app.pillion.core.bike.*
import app.pillion.core.nowMs
import app.pillion.core.sleepMs
import kotlin.test.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async

@OptIn(ExperimentalCoroutinesApi::class)
class BikeHandshakeTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private val code = PairingCode("ABCDEF12345678", "XY1234")

    private fun frame(content: ByteArray) = bytes(1, 0, 0, 0, content.size) + content + bytes(4)
    private fun introduction(command: Int = 0x3A) = bytes(1, command) + (code.ccuId + code.passkey).encodeToByteArray()

    private fun read(stream: ByteArray): List<ByteArray> =
        HandoffReader().let { reader -> stream.toList().mapNotNull { reader.add(it)?.copyOf() } }

    @Test fun theBikesOwnIntroductionGivesTheCode() {
        val messages = read(bytes(4, 0, 9) + frame(introduction()) + frame(bytes(2, 0x35)))
        assertEquals(2, messages.size)
        assertEquals(code, HandoffReader.pairingCode(messages[0]))
        assertNull(HandoffReader.pairingCode(messages[1]))
        assertNull(HandoffReader.pairingCode(introduction(command = 0x3B)))
        assertNull(HandoffReader.pairingCode(introduction().copyOf(21)))
    }

    @Test fun theQuestionIsFramedLikeTheAnswer() {
        assertContentEquals(bytes(1, 0, 0, 0, 2, 1, 0x39, 4), HandoffReader.frame(HandoffReader.QUESTION))
        assertContentEquals(HandoffReader.QUESTION, read(HandoffReader.frame(HandoffReader.QUESTION)).single())
    }

    /** Seen on a 2026 Tracer 7 GT: Yamaha's app was accepted first, on the Bluetooth connection both share. */
    @Test fun anotherAppMayAlreadyHaveOpenedTheDoor() {
        val bike = FakeBike(emptyMap())
        bike.handshake = BikeHandshake(bike, verdictMs = 100, signMs = 100) { 1 }
        bike.handshake.received(bytes(1, 2, 1))
        assertTrue(bike.handshake.sharedLink)
        val result = CoroutineScope(Dispatchers.Default).async { bike.handshake.run(code) }
        val end = nowMs() + 5_000
        while (!result.isCompleted && nowMs() < end) sleepMs(10)
        assertEquals(BikeHandshake.Result.ACCEPTED, result.getCompleted())
        assertEquals(listOf(0x0002), bike.got) // introduces itself, but does not authenticate again
    }

    @Test fun anImpossibleLengthIsSkipped() {
        val messages = read(bytes(1, 0x7F, 0xFF, 0xFF, 0xFF) + frame(introduction()))
        assertEquals(code, HandoffReader.pairingCode(messages.single()))
    }

    /** A bike that answers with [reply] to every message whose command number it knows. */
    private class FakeBike(private val replies: Map<Int, ByteArray>) : BikePort {
        lateinit var handshake: BikeHandshake
        val got = ArrayList<Int>()
        override suspend fun send(message: ByteArray) = take(message)
        override suspend fun sendLong(message: ByteArray) = take(message)
        private fun take(message: ByteArray) {
            val command = YccuPackets.command(message)
            got += command
            replies[command]?.let { handshake.received(it) }
        }
    }

    private fun run(bike: FakeBike, code: PairingCode?): BikeHandshake.Result {
        bike.handshake = BikeHandshake(bike, verdictMs = 100, signMs = 100) { 1 }
        val result = CoroutineScope(Dispatchers.Default).async { bike.handshake.run(code) }
        val end = nowMs() + 5_000
        while (!result.isCompleted && nowMs() < end) sleepMs(10)
        return result.getCompleted()
    }

    @Test fun handshakeFollowsWhatTheBikeAnswers() {
        val accepting = FakeBike(mapOf(0x0101 to bytes(1, 2, 1)))
        assertEquals(BikeHandshake.Result.ACCEPTED, run(accepting, code))
        assertEquals(listOf(0x0101, 0x0002), accepting.got)

        val refusing = FakeBike(mapOf(0x0101 to bytes(1, 2, 0)))
        assertEquals(BikeHandshake.Result.REFUSED, run(refusing, code))
        assertEquals(listOf(0x0101), refusing.got)

        // Some answers get lost; the version message or a question afterwards also means "accepted".
        assertEquals(BikeHandshake.Result.ACCEPTED, run(FakeBike(mapOf(0x0002 to bytes(0, 1, 3, 1, 1))), code))
        assertEquals(BikeHandshake.Result.ACCEPTED, run(FakeBike(mapOf(0x0002 to bytes(0, 0x0B))), null))
        assertEquals(BikeHandshake.Result.NO_ANSWER, run(FakeBike(emptyMap()), code))
    }
}
