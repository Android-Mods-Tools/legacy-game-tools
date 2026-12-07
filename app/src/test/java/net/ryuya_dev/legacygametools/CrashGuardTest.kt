package net.ryuya_dev.legacygametools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LegacyGameTools の CrashGuard 動作とバージョン変更時リセットを検証する単体テスト。 */
class CrashGuardTest {
    @Test
    fun blocksAfterThreeStrikesAndResetsOnModuleOrHostChange() {
        var state = CrashGuard.State()
        repeat(CrashGuard.MAX_STRIKES) {
            val (allowed, next) = CrashGuard.evaluateBegin(
                state,
                moduleVersion = 26,
                hostSignature = "fp1|com.sega.pjsekai.re|200005",
            )
            assertTrue(allowed)
            state = next
        }
        val (blocked, blockedState) = CrashGuard.evaluateBegin(
            state,
            moduleVersion = 26,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
        )
        assertFalse(blocked)
        assertTrue(blockedState.disabled)

        val (afterUpgrade, upgraded) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 27,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
        )
        assertTrue(afterUpgrade)
        assertEquals(1, upgraded.strikes)
        assertFalse(upgraded.disabled)

        val (afterHostChange, hostChanged) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 26,
            hostSignature = "fp2|com.sega.pjsekai.re|200005",
        )
        assertTrue(afterHostChange)
        assertEquals(1, hostChanged.strikes)

        val (afterEpochReset, epochResetState) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 26,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
            resetEpoch = 1796650000000L,
        )
        assertTrue(afterEpochReset)
        assertEquals(1, epochResetState.strikes)
        assertEquals(1796650000000L, epochResetState.resetEpoch)
        assertFalse(epochResetState.disabled)
    }

    @Test
    fun markHealthyResetsStrikes() {
        val healthy = CrashGuard.evaluateHealthy(
            moduleVersion = 26,
            hostSignature = "fp1|com.bushiroad.d4djddedition|100",
        )
        assertEquals(0, healthy.strikes)
        assertFalse(healthy.disabled)
    }
}
