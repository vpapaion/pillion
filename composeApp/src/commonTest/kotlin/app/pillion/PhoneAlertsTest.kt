package app.pillion

import app.pillion.core.*
import app.pillion.protocol.ServiceType
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class PhoneAlertsTest {
    private val call = RideAlert(AlertKind.CALL, "Alex", 100L)
    private val message = RideAlert(AlertKind.MESSAGE, "Νίκος", 120L)

    @Test fun callsWinOverRecentMessagesAndNamesAreOptional() {
        assertEquals("CALL", selectRideBanner(listOf(message, call), 200L, false))
        assertEquals("CALL  ·  Alex", selectRideBanner(listOf(message, call), 200L, true))
        assertEquals("MESSAGE", selectRideBanner(listOf(message), 200L, false))
        assertEquals("MESSAGE  ·  Νίκος", selectRideBanner(listOf(message), 200L, true))
    }

    @Test fun bannerExpiresEvenWhenTheFrameIsStatic() {
        assertNull(selectRideBanner(listOf(message), 8120L, true))
        assertNull(selectRideBanner(listOf(call), 30100L, true))
        assertNull(selectRideBanner(emptyList(), 300L, true))
        assertNull(selectRideBanner(listOf(message), 10L, true))
    }

    @Test fun zoomCommandsDoNotConsumeOrFakeTheImageAck() = runBlocking {
        val frames = Channel<NaviFrameView>(Channel.UNLIMITED)
        val moves = mutableListOf<Int>()
        val ignored = mutableListOf<Int?>()
        frames.send(NaviFrameView(ServiceType.MAP_ZOOM_IN_REQUEST, byteArrayOf()))
        frames.send(NaviFrameView(ServiceType.IMAGE_ACK, byteArrayOf(2, 0)))
        frames.send(NaviFrameView(ServiceType.MAP_ZOOM_OUT_REQUEST, byteArrayOf()))
        frames.send(NaviFrameView(ServiceType.IMAGE_ACK, byteArrayOf(3, 1)))
        assertTrue(awaitImageAck(frames, 259, 1000, { moves.add(it) }, { ignored.add(it) }))
        assertEquals(listOf(1, -1), moves)
        assertEquals(listOf<Int?>(2), ignored)
    }
}
