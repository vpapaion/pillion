package app.pillion

import app.pillion.core.*
import app.pillion.nav.NavFormat
import kotlin.test.*

class LanguageTest {
    @Test fun switchAndRestore() {
        var saved = false
        val alert = listOf(RideAlert(AlertKind.CALL, "Alex", 0))
        try {
            Language.initialize(false) { saved = it }
            assertEquals("Center", MirrorFocus.CENTER.label)
            Language.select(true)
            assertTrue(saved)
            Language.initialize(saved) { saved = it }
            assertEquals("Κέντρο", MirrorFocus.CENTER.label)
            assertEquals("ΚΛΗΣΗ", selectRideBanner(alert, 10, false))
            assertEquals("150 μ.", NavFormat.distance(150.0))
            Language.select(false)
            assertFalse(saved)
            assertEquals("CALL", selectRideBanner(alert, 10, false))
            assertEquals("150 m", NavFormat.distance(150.0))
        } finally {
            Language.initialize(false) {}
        }
    }
}
