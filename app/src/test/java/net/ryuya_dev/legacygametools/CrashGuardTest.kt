package net.ryuya_dev.legacygametools

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LegacyGameTools の CrashGuard 動作・時間窓・永続化・リセットを検証する単体テスト。 */
class CrashGuardTest {
    @Test
    fun blocksAfterThreeStrikesAndResetsOnModuleOrHostChange() {
        var state = CrashGuard.State()
        val t0 = 1_000_000L
        repeat(CrashGuard.MAX_STRIKES) { index ->
            val (allowed, next) = CrashGuard.evaluateBegin(
                state,
                moduleVersion = 26,
                hostSignature = "fp1|com.sega.pjsekai.re|200005",
                nowMs = t0 + index * 10_000L,
            )
            assertTrue(allowed)
            state = next
        }
        val (blocked, blockedState) = CrashGuard.evaluateBegin(
            state,
            moduleVersion = 26,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
            nowMs = t0 + 40_000L,
        )
        assertFalse(blocked)
        assertTrue(blockedState.disabled)

        // ブロック発動済みの状態は時間窓経過後でも自動解除されない
        val (stillBlocked, _) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 26,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
            nowMs = t0 + CrashGuard.STRIKE_WINDOW_MS + 60_000L,
        )
        assertFalse(stillBlocked)

        val (afterUpgrade, upgraded) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 27,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
            nowMs = t0 + 50_000L,
        )
        assertTrue(afterUpgrade)
        assertEquals(1, upgraded.strikes)
        assertFalse(upgraded.disabled)

        val (afterHostChange, hostChanged) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 26,
            hostSignature = "fp2|com.sega.pjsekai.re|200005",
            nowMs = t0 + 50_000L,
        )
        assertTrue(afterHostChange)
        assertEquals(1, hostChanged.strikes)

        val (afterEpochReset, epochResetState) = CrashGuard.evaluateBegin(
            blockedState,
            moduleVersion = 26,
            hostSignature = "fp1|com.sega.pjsekai.re|200005",
            resetEpoch = 1796650000000L,
            nowMs = t0 + 50_000L,
        )
        assertTrue(afterEpochReset)
        assertEquals(1, epochResetState.strikes)
        assertEquals(1796650000000L, epochResetState.resetEpoch)
        assertFalse(epochResetState.disabled)
    }

    @Test
    fun resetsStrikesWhenAttemptsExceedTimeWindow() {
        val sig = "fp1|com.sega.pjsekai.re|200005"
        val t0 = 10_000_000L

        val (ok1, s1) = CrashGuard.evaluateBegin(CrashGuard.State(), 27, sig, nowMs = t0)
        assertTrue(ok1)
        assertEquals(1, s1.strikes)

        val (ok2, s2) = CrashGuard.evaluateBegin(s1, 27, sig, nowMs = t0 + 5 * 60_000L)
        assertTrue(ok2)
        assertEquals(2, s2.strikes)
        assertFalse(s2.disabled)

        // 10 分の時間窓を超過した後の試行はストライク累積をリセットして 1 から数え直す
        val (okAfterWindow, s3) = CrashGuard.evaluateBegin(
            s2,
            27,
            sig,
            nowMs = t0 + 5 * 60_000L + CrashGuard.STRIKE_WINDOW_MS + 1L,
        )
        assertTrue(okAfterWindow)
        assertEquals(1, s3.strikes)
        assertFalse(s3.disabled)
    }

    @Test
    fun writeStateAndReadStateRoundTripWithLastAttemptTimestamp() {
        val tempDir = Files.createTempDirectory("lgt_guard_test").toFile()
        try {
            val file = File(tempDir, "legacygametools_crash_guard.properties")
            val original = CrashGuard.State(
                moduleVersion = 27,
                hostSignature = "fp1|com.sega.pjsekai.re|200005",
                strikes = 2,
                disabled = false,
                resetEpoch = 123456L,
                lastAttemptAtMs = 987654321L,
            )
            assertTrue(CrashGuard.writeState(file, original))
            val loaded = CrashGuard.readState(file)
            assertEquals(original, loaded)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun markHealthyResetsStrikesAndTimestamp() {
        val healthy = CrashGuard.evaluateHealthy(
            moduleVersion = 26,
            hostSignature = "fp1|com.bushiroad.d4djddedition|100",
        )
        assertEquals(0, healthy.strikes)
        assertFalse(healthy.disabled)
        assertEquals(0L, healthy.lastAttemptAtMs)
    }
}
