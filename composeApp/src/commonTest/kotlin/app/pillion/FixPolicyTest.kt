package app.pillion

import app.pillion.core.FixPolicy
import app.pillion.core.MirrorSettings
import kotlin.test.*

class FixPolicyTest {
    @Test fun normalStartStillMirrors() = assertFalse(MirrorSettings().mapOnly)

    @Test fun expireWithoutNewCallbacks() {
        assertTrue(FixPolicy.fresh(40_000, 10_000))
        assertFalse(FixPolicy.fresh(40_001, 10_000))
        assertFalse(FixPolicy.fresh(10_000, 11_000))
    }

    @Test fun discardOldFixes() {
        assertFalse(FixPolicy.accept(50_000, 49_000, 3f, 49_500, 7f))
        assertFalse(FixPolicy.accept(50_000, 10_000, 3f, null, null))
    }

    @Test fun preferRecentGpsButRecoverFromLoss() {
        assertFalse(FixPolicy.accept(50_000, 50_000, 300f, 49_000, 5f))
        assertTrue(FixPolicy.accept(50_000, 50_000, 300f, 41_000, 5f))
        assertTrue(FixPolicy.accept(50_000, 50_000, 5f, 49_000, 300f))
    }
}
