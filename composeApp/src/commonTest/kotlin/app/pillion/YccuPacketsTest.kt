package app.pillion

import app.pillion.core.bike.*
import kotlin.test.*

class YccuPacketsTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Test fun authenticationIsExactlyTwentyTwoBytes() {
        val packet = YccuPackets.authenticate("ABCDEF12345678", "ABC123")
        assertEquals(22, packet.size)
        assertEquals("01 01 41 42", hex(packet.copyOf(4)))
    }

    @Test fun shortMessagesMatchTheDocumentedBytes() {
        assertEquals("00 02 01 00 00 12 34", hex(YccuPackets.identify(1)))
        assertEquals("00 0c 05 08", hex(YccuPackets.language(5, greek = true)))
        assertEquals("01 1e 48 01", hex(YccuPackets.volume(72, media = true)))
        assertEquals("00 0a 03 00 00 00 00 6a 00 00 00", hex(YccuPackets.clock(3, 0x6A000000L)))
        assertEquals("00 05 00 00 00 00 fa 01 18 00 c8 02",
            hex(YccuPackets.weather(0, 0, BikeWeather(0, 25, 28, 20, 10))))
        assertEquals("01 3c e4 b2 c8 47", hex(YccuPackets.phoneState(
            PhoneState(100, true, 50, 72, signalBars = 3, heat = 1, inCall = true))))
        assertEquals("ff ce", hex(YccuPackets.weather(0, 0, BikeWeather(4, -5, 0, 0, 0)).copyOfRange(5, 7)))
    }

    @Test fun notificationMatchesTheDocumentedExample() {
        assertEquals(
            "01 2f 00 00 22 18 01 20 00 28 e9 0f 30 06 38 1d 40 00 48 00 50 00 5a 04 54 65 73 74 " +
                "6a 09 49 74 20 77 6f 72 6b 73 21",
            hex(YccuPackets.notification(1, BikeTime(2025, 6, 29, 0, 0, 0), "Test", "It works!")),
        )
    }

    @Test fun musicAndCallsCarryLengthPrefixedText() {
        val music = YccuPackets.music(MusicTrack("Ab", "C", "", playing = true, durationSeconds = 200, positionSeconds = 5))
        assertEquals("01 16 01 43 00 02 41 62 00 00 c8 02 00 0a 00 00 05", hex(music))
        assertEquals("01 18 03 41 6e 61 02 36 39 01", hex(YccuPackets.call("Ana", "69", missed = true)))
    }

    @Test fun longGreekTextIsNeverCutInTheMiddleOfALetter() {
        val cut = YccuPackets.utf8("α".repeat(40), 63)
        assertEquals(62, cut.size)
        assertEquals("α".repeat(31), cut.decodeToString())
    }

    @Test fun readsButtonsAndRequestsFromTheBike() {
        fun parse(vararg v: Int) = YccuPackets.parse(ByteArray(v.size) { v[it].toByte() })
        assertEquals(BikeEvent.Authenticated(true), parse(1, 2, 1))
        assertEquals(BikeEvent.Authenticated(false), parse(1, 2, 0))
        assertEquals(BikeEvent.Media(MediaButton.NEXT), parse(1, 0x17, 1))
        assertEquals(BikeEvent.Media(MediaButton.PAUSE), parse(1, 0x17, 4))
        assertEquals(BikeEvent.Call(CallButton.REJECT), parse(1, 0x19, 0))
        assertEquals(BikeEvent.Call(CallButton.ANSWER), parse(1, 0x19, 1))
        assertEquals(BikeEvent.Volume(up = false, media = true), parse(1, 0x1D, 6))
        assertEquals(BikeEvent.NotificationDismissed(258), parse(0, 0x13, 0, 0, 1, 2))
        assertNull(parse(0, 0x13, 1))
        assertNull(parse(1, 0x19))
        assertNull(parse(1, 0x17, 9))
        assertNull(parse(7))
    }

    @Test fun pairingCodeIsReadOnlyWhenItBelongsToTheBike() {
        val id = "ABCDEF12345678"
        assertEquals(id, PairingCode.idFromDeviceName("YCCU_$id"))
        assertNull(PairingCode.idFromDeviceName("Headset"))
        assertNull(PairingCode.idFromDeviceName(null))
        assertEquals(PairingCode(id, "XY1234"), PairingCode.read("${id}XY1234", id))
        assertEquals(PairingCode(id, "XY1234"), PairingCode.read("${id}XY1234".reversed(), id))
        assertEquals(PairingCode(id, "XY1234"), PairingCode.read(" ${id}XY1234\n", null))
        assertNull(PairingCode.read("https://example.com/something", id))
        assertNull(PairingCode.read("https://example.com/something", null))
        assertFalse(PairingCode(id, "XY1234").toString().contains("XY1234"))
    }

    @Test fun theBikeIsFoundByNameWithoutKnowingItsId() {
        assertTrue(PairingCode.isBikeName("YCCU_ABCDEF12345678"))
        assertTrue(PairingCode.isBikeName("YSCCU_1"))
        assertFalse(PairingCode.isBikeName("Galaxy Buds"))
        assertFalse(PairingCode.isBikeName(null))
    }

    @Test fun failedStatesAreNotRunning() {
        assertFalse(BikeLinkState.CODE_NEEDED.running)
        assertFalse(BikeLinkState.OFF.running)
        assertTrue(BikeLinkState.SEARCHING.running)
        assertTrue(BikeLinkState.CONNECTED.running)
    }
}
