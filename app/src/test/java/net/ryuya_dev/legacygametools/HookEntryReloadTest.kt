package net.ryuya_dev.legacygametools

import dev.ryuya.xposedkit.PendingOldHooks
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Proxy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HookEntryReloadTest {
    // メタデータの解析には先頭 5 要素の内容や Android の実行環境を必要としない。
    private val legacyState = arrayOfNulls<Any>(5)

    @Test
    fun reloadDuringStartupWaitsOnlyUntilOriginalDeadline() {
        val state = arrayOf(*legacyState, 42L, true, 115_000L)
        val meta = parseHealthyReloadMeta(state, nowElapsedMs = 106_000L)
        assertEquals(42L, meta.resetEpoch)
        assertTrue(meta.healthyPending)
        assertEquals(115_000L, meta.healthyDeadlineElapsedMs)
        assertEquals(9_000L, computeRemainingHealthyDelayMs(meta.healthyDeadlineElapsedMs, 106_000L))
    }

    @Test
    fun elapsedDeadlineSchedulesImmediateConfirmation() {
        assertEquals(0L, computeRemainingHealthyDelayMs(115_000L, 115_000L))
        assertEquals(0L, computeRemainingHealthyDelayMs(115_000L, 116_000L))
    }

    @Test
    fun delayNeverExceedsStartupWindow() {
        assertEquals(HEALTHY_DELAY_MS, computeRemainingHealthyDelayMs(150_000L, 100_000L))
    }

    @Test
    fun completedStartupDoesNotBecomePendingAgain() {
        val state = arrayOf(*legacyState, 77L, false, 0L)
        val meta = parseHealthyReloadMeta(state, nowElapsedMs = 106_000L)
        assertEquals(77L, meta.resetEpoch)
        assertFalse(meta.healthyPending)
        assertEquals(0L, meta.healthyDeadlineElapsedMs)
    }

    @Test
    fun legacyStatePreservesStoredEpochAndStartsANewWait() {
        val meta = parseHealthyReloadMeta(legacyState, nowElapsedMs = 106_000L)
        assertEquals(0L, meta.resetEpoch)
        assertTrue(meta.healthyPending)
        assertEquals(121_000L, meta.healthyDeadlineElapsedMs)
    }

    @Test
    fun failedRestoreReleasesEveryOldHookOnceDespiteUnhookFailure() {
        val attempts = IntArray(3)
        val errors = mutableListOf<Throwable>()
        val unhookFailure = IllegalStateException("フックの解除に失敗")
        val restoreFailure = IllegalArgumentException("復元に失敗")
        val pending = PendingOldHooks { errors.add(it) }
        pending.track(attempts.indices.map { index ->
            hookHandle {
                attempts[index]++
                if (index == 1) throw unhookFailure
            }
        })

        val thrown = assertThrows(IllegalArgumentException::class.java) {
            pending.unhookAfter<Unit> { throw restoreFailure }
        }
        assertSame(restoreFailure, thrown)
        assertSame(unhookFailure, errors.single())
        assertArrayEquals(intArrayOf(1, 1, 1), attempts)
        assertEquals(0, pending.unhookAll())
    }

    @Test
    fun successfulMainThreadReleaseIsNotRepeatedByFinally() {
        var attempts = 0
        val pending = PendingOldHooks()
        pending.track(listOf(hookHandle { attempts++ }))
        pending.unhookAfter {
            assertEquals(1, pending.unhookAll())
            assertEquals(1, attempts)
        }
        assertEquals(1, attempts)
        assertEquals(0, pending.pendingCount)
    }

    private fun hookHandle(onUnhook: () -> Unit): HookHandle =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(HookHandle::class.java)) { _, method, _ ->
            check(method.name == "unhook")
            onUnhook()
            null
        } as HookHandle
}
