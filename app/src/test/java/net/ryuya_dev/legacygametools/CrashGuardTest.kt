package net.ryuya_dev.legacygametools

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import java.io.File
import java.io.IOException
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

    private val firstStartMs = 1_000_000L
    private val initialState = CrashGuard.State(moduleVersion = 32, hostSignature = "host")

    private fun exit(reason: Int, importance: Int = RunningAppProcessInfo.IMPORTANCE_FOREGROUND) =
        CrashGuard.ExitRecord(pid = 100, reason = reason, importance = importance, timestampMs = firstStartMs + 1_000L)

    private val benignExits = listOf(
        exit(ApplicationExitInfo.REASON_OTHER),
        exit(ApplicationExitInfo.REASON_FREEZER),
        exit(ApplicationExitInfo.REASON_USER_REQUESTED),
        exit(ApplicationExitInfo.REASON_USER_STOPPED),
        exit(ApplicationExitInfo.REASON_LOW_MEMORY),
        exit(ApplicationExitInfo.REASON_EXIT_SELF),
        exit(ApplicationExitInfo.REASON_DEPENDENCY_DIED),
        exit(ApplicationExitInfo.REASON_PERMISSION_CHANGE),
        exit(ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE),
        exit(ApplicationExitInfo.REASON_PACKAGE_UPDATED),
        exit(ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE),
        exit(ApplicationExitInfo.REASON_ANR, RunningAppProcessInfo.IMPORTANCE_CACHED),
    )
    private val crashExits = listOf(
        exit(ApplicationExitInfo.REASON_CRASH),
        exit(ApplicationExitInfo.REASON_CRASH_NATIVE),
        exit(ApplicationExitInfo.REASON_ANR),
        exit(ApplicationExitInfo.REASON_ANR, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE),
    )

    private fun begin(
        current: CrashGuard.State = initialState,
        pid: Int = 100,
        nowMs: Long = firstStartMs,
        exits: List<CrashGuard.ExitRecord> = emptyList(),
    ) = CrashGuard.evaluateBegin(current, 32, "host", nowMs = nowMs, currentPid = pid, exits = exits)

    @Test
    fun classifiesExitReasonsWithoutOverlap() {
        val backgroundAnrs = listOf(
            exit(ApplicationExitInfo.REASON_ANR, 0),
            exit(ApplicationExitInfo.REASON_ANR, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE + 1),
        )
        for (record in benignExits + backgroundAnrs) {
            assertTrue(record.toString(), CrashGuard.isBenignExit(record))
            assertFalse(record.toString(), CrashGuard.isCrashExit(record))
        }
        for (record in crashExits + exit(ApplicationExitInfo.REASON_ANR, 1)) {
            assertTrue(record.toString(), CrashGuard.isCrashExit(record))
            assertFalse(record.toString(), CrashGuard.isBenignExit(record))
        }
        for (reason in listOf(ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)) {
            assertFalse(CrashGuard.isCrashExit(exit(reason)))
            assertFalse(CrashGuard.isBenignExit(exit(reason)))
        }
    }

    @Test
    fun repeatedShortBenignSessionsNeverAccumulateStrikes() {
        for (record in benignExits) {
            var state = begin().second
            repeat(10) { index ->
                val nowMs = firstStartMs + (index + 1) * 5_000L
                val previous = record.copy(pid = state.lastPid, timestampMs = nowMs - 1_000L)
                val (allowed, next) = begin(state, 101 + index, nowMs, listOf(previous))
                assertTrue(previous.toString(), allowed)
                assertEquals(previous.toString(), 1, next.strikes)
                assertFalse(next.disabled)
                assertTrue(next.inFlight)
                assertEquals(previous.timestampMs, next.lastExitTimestamp)
                state = next
            }
        }
    }

    @Test
    fun blocksFourthStartAfterThreeStartupCrashes() {
        verifyThreeCrashes(markHealthy = false)
    }

    @Test
    fun blocksFourthStartAfterThreeRuntimeCrashes() {
        verifyThreeCrashes(markHealthy = true)
    }

    private fun verifyThreeCrashes(markHealthy: Boolean) {
        val intervalMs = if (markHealthy) 30_000L else 5_000L
        for (record in crashExits) {
            var state = begin().second
            repeat(3) { index ->
                val startedAt = firstStartMs + index * intervalMs
                assertEquals(index + 1, state.strikes)
                assertFalse(state.disabled)
                assertTrue(state.inFlight)
                if (markHealthy) {
                    val healthy = CrashGuard.evaluateHealthy(32, "host", current = state)
                    assertEquals(index, healthy.strikes)
                    assertEquals(if (index == 0) 0L else startedAt, healthy.lastAttemptAtMs)
                    assertEquals(state.lastExitTimestamp, healthy.lastExitTimestamp)
                    assertEquals(100 + index, healthy.lastPid)
                    assertFalse(healthy.inFlight)
                    state = healthy
                }
                val nowMs = startedAt + intervalMs
                val previous = record.copy(pid = 100 + index, timestampMs = nowMs - 1_000L)
                val (allowed, next) = begin(state, 101 + index, nowMs, listOf(previous))
                assertEquals(previous.toString(), index < 2, allowed)
                assertEquals(previous.timestampMs, next.lastExitTimestamp)
                state = next
            }
            assertTrue(state.disabled)
            assertFalse(state.inFlight)
            assertEquals(3, state.strikes)
        }
    }

    @Test
    fun benignThirdExitKeepsTwoConfirmedCrashesUntilFourthExit() {
        var state = begin().second
        val crash = ApplicationExitInfo.REASON_CRASH
        val reasons = listOf(crash, crash, ApplicationExitInfo.REASON_USER_REQUESTED, crash)
        for ((index, reason) in reasons.withIndex()) {
            val nowMs = firstStartMs + (index + 1) * 5_000L
            val previous = exit(reason).copy(pid = 100 + index, timestampMs = nowMs - 1_000L)
            val (allowed, next) = begin(state, 101 + index, nowMs, listOf(previous))
            assertEquals(index < 3, allowed)
            assertEquals(index == 3, next.disabled)
            assertEquals(if (index == 0) 2 else 3, next.strikes)
            state = next
        }
    }

    @Test
    fun missingOrUnclassifiedExitCountsOnlyForUnfinishedAttempts() {
        val pending = begin().second
        val healthy = CrashGuard.evaluateHealthy(32, "host", current = pending)
        val records = listOf(
            exit(ApplicationExitInfo.REASON_CRASH).copy(pid = 999),
            exit(ApplicationExitInfo.REASON_SIGNALED),
            exit(ApplicationExitInfo.REASON_INITIALIZATION_FAILURE),
        )
        for (record in records) {
            val exits = listOf(record)
            assertEquals(2, begin(pending, 101, firstStartMs + 5_000L, exits).second.strikes)
            assertEquals(1, begin(healthy, 101, firstStartMs + 5_000L, exits).second.strikes)
        }
        assertEquals(1, begin(healthy, 101, firstStartMs + 5_000L).second.strikes)
    }

    @Test
    fun matchesOnlyLatestUnprocessedExitOfPreviousPid() {
        val crash = exit(ApplicationExitInfo.REASON_CRASH)
        val newer = exit(ApplicationExitInfo.REASON_OTHER).copy(timestampMs = firstStartMs + 2_000L)
        val history = listOf(crash, newer, crash.copy(timestampMs = firstStartMs + 1_500L))
        val next = begin(begin().second, 101, firstStartMs + 5_000L, history).second
        assertEquals(1, next.strikes)
        assertEquals(newer.timestampMs, next.lastExitTimestamp)

        // 以前と同じ PID が再利用されても処理済みの履歴を再加算しない。
        val reused = CrashGuard.evaluateHealthy(32, "host", current = next, currentPid = 100)
        assertEquals(100, reused.lastPid)
        val duplicates = listOf(crash, crash.copy(timestampMs = newer.timestampMs))
        val result = begin(reused, 102, firstStartMs + 10_000L, duplicates).second
        assertEquals(1, result.strikes)
        assertEquals(newer.timestampMs, result.lastExitTimestamp)
        val recent = crash.copy(timestampMs = firstStartMs + 8_000L)
        val samePid = begin(reused, 100, firstStartMs + 10_000L, listOf(recent)).second
        assertEquals(1, samePid.strikes)
        assertEquals(newer.timestampMs, samePid.lastExitTimestamp)
    }

    @Test
    fun checksCrashAgeIndependentlyOfAttemptAge() {
        val previous = begin().second.copy(strikes = 3)
        val crash = exit(ApplicationExitInfo.REASON_CRASH)
        val boundary = crash.timestampMs + CrashGuard.STRIKE_WINDOW_MS
        val (allowed, recent) = begin(previous, 101, boundary, listOf(crash))
        assertTrue(allowed)
        assertEquals(2, recent.strikes)
        val (afterExpiry, expired) = begin(previous, 101, boundary + 1L, listOf(crash))
        assertTrue(afterExpiry)
        assertEquals(1, expired.strikes)
        assertEquals(crash.timestampMs, expired.lastExitTimestamp)
    }

    @Test
    fun readsLegacyPropertiesAndPreservesExitTrackingOnRoundTrip() {
        val file = Files.createTempFile("crash_guard", ".properties").toFile()
        try {
            file.writeText("moduleVersion=32\nhostSignature=host\nstrikes=2\ndisabled=false\n")
            val legacy = CrashGuard.readState(file)
            assertEquals(initialState.copy(strikes = 2, inFlight = true), legacy)
            file.writeText("strikes=3\ndisabled=true\n")
            assertEquals(CrashGuard.State(strikes = 3, disabled = true), CrashGuard.readState(file))
            file.writeText("strikes=0\n")
            assertEquals(CrashGuard.State(), CrashGuard.readState(file))

            val pending = legacy.copy(lastPid = 123, lastAttemptAtMs = firstStartMs, lastExitTimestamp = 950_000L)
            for (state in listOf(pending, pending.copy(inFlight = false))) {
                assertTrue(CrashGuard.writeState(file, state))
                assertEquals(state, CrashGuard.readState(file))
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun disabledSessionsIgnoreCrashHistoryEvenWhenReusingTheLastTrackedPid() {
        val file = Files.createTempFile("guard", ".properties").toFile()
        try {
            var state = begin().second
            repeat(4) { index ->
                val off = CrashGuard.untracked(state)
                assertTrue(CrashGuard.writeState(file, off))
                state = CrashGuard.readState(file)
                assertFalse(state.tracked)
                assertFalse(state.inFlight)
                val time = firstStartMs + (index + 1) * 5_000L
                val crash = exit(ApplicationExitInfo.REASON_CRASH_NATIVE).copy(timestampMs = time - 1)
                val (allowed, on) = begin(state, 101, time, listOf(crash))
                assertTrue(allowed)
                assertTrue(on.tracked)
                assertEquals(1, on.strikes)
                assertEquals(0L, on.lastExitTimestamp)
            }
            val blocked = initialState.copy(strikes = CrashGuard.MAX_STRIKES, disabled = true)
            assertFalse(begin(CrashGuard.untracked(blocked)).first)
        } finally {
            file.delete()
        }
    }

    @Test
    fun healthyPidKeepsItsOwnStartTimeAndRejectsOlderHistory() {
        val healthy = CrashGuard.evaluateHealthy(32, "host", current = begin().second)
        assertEquals(0L, healthy.lastAttemptAtMs)
        assertEquals(firstStartMs, healthy.lastPidStartedAtMs)
        val crash = exit(ApplicationExitInfo.REASON_CRASH_NATIVE)
        val old = crash.copy(timestampMs = firstStartMs - 1)
        val ignored = begin(healthy, 101, firstStartMs + 5_000L, listOf(old)).second
        assertEquals(1, ignored.strikes)
        assertEquals(0L, ignored.lastExitTimestamp)
        val atStart = crash.copy(timestampMs = firstStartMs)
        assertEquals(2, begin(healthy, 101, firstStartMs + 5_000L, listOf(atStart)).second.strikes)
    }

    @Test
    fun failedSaveRemovesTempAndHealthyReturnsActualWriteResult() {
        val dir = Files.createTempDirectory("guard").toFile()
        try {
            val target = File(dir, "guard.properties")
            assertTrue(target.mkdir())
            assertEquals(CrashGuard.Attempt.SAVE_FAILED,
                CrashGuard.saveAttempt(target, initialState, true, begin().second))
            assertFalse(CrashGuard.markHealthy(target, "host", 0L, 100))
            assertEquals(listOf(target), dir.listFiles()?.toList())
            assertTrue(target.delete())
            val pending = begin().second.copy(moduleVersion = BuildConfig.VERSION_CODE)
            assertTrue(CrashGuard.writeState(target, pending))
            var syncCalled = false
            assertFalse(CrashGuard.writeState(target, initialState) {
                syncCalled = true
                throw IOException("同期失敗")
            })
            assertTrue(syncCalled)
            assertEquals(pending, CrashGuard.readState(target))
            assertEquals(listOf(target), dir.listFiles()?.toList())
            assertTrue(CrashGuard.markHealthy(target, "host", 0L, 100))
            val saved = CrashGuard.readState(target)
            assertFalse(saved.inFlight)
            assertTrue(saved.tracked)
            assertEquals(firstStartMs, saved.lastPidStartedAtMs)
            assertEquals(listOf(target), dir.listFiles()?.toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
