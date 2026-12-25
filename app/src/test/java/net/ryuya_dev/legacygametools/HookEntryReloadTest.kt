package net.ryuya_dev.legacygametools

import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import net.ryuya_dev.legacygametools.GameDexResolvers.CachedFocusResult
import net.ryuya_dev.legacygametools.GameDexResolvers.UnityFocusBindings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HookEntryReloadTest {
    // タイマー情報を持たない初期版の保存形式を再現する。
    private val legacyState = arrayOfNulls<Any>(5)

    @Test
    fun reloadDuringStartupWaitsOnlyUntilOriginalDeadline() {
        val state = arrayOf<Any?>(null, null, null, UPTIME_STATE, true, 42L, true, 115_000L, true)
        val meta = parseHealthyReloadMeta(state, nowUptimeMs = 106_000L)
        assertEquals(42L, meta.resetEpoch)
        assertTrue(meta.healthyPending)
        assertEquals(115_000L, meta.healthyDeadlineUptimeMs)
        assertEquals(9_000L, computeRemainingHealthyDelayMs(meta.healthyDeadlineUptimeMs, 106_000L))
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
        val meta = parseHealthyReloadMeta(state, nowUptimeMs = 106_000L)
        assertEquals(77L, meta.resetEpoch)
        assertFalse(meta.healthyPending)
        assertEquals(0L, meta.healthyDeadlineUptimeMs)
    }

    @Test
    fun legacyStatePreservesStoredEpochAndStartsANewWait() {
        val meta = parseHealthyReloadMeta(legacyState, nowUptimeMs = 106_000L)
        assertEquals(0L, meta.resetEpoch)
        assertTrue(meta.healthyPending)
        assertEquals(121_000L, meta.healthyDeadlineUptimeMs)
    }

    @Test
    fun oldElapsedDeadlineIsNeverTreatedAsUptime() {
        val state = arrayOf(*legacyState, 42L, true, 100_000L)
        val meta = parseHealthyReloadMeta(state, nowUptimeMs = 106_000L)
        assertEquals(42L, meta.resetEpoch)
        assertEquals(121_000L, meta.healthyDeadlineUptimeMs)
    }

    @Test
    fun loadedLibraryRequiresRestartEvenIfItsBinaryIsUnchanged() {
        assertTrue(canHotReload(null))
        assertFalse(canHotReload(javaClass.classLoader))
    }

    @Test
    fun requiredWorkerMustStopBeforeTheGateCanRetire() {
        val worker = BackgroundExecutors.serial("retire-test")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        worker.execute {
            entered.countDown()
            while (release.count != 0L) {
                try {
                    release.await()
                } catch (_: InterruptedException) {
                    // 中断に応答できないネイティブ走査を再現する。
                }
            }
        }
        val gate = HotReloadGate()
        gate.track()
        gate.addRequiredRetireAction { BackgroundExecutors.stop(worker, timeoutMs = 10L) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(gate.tryRetire {})
            assertFalse(gate.isFullyRetired)
        } finally {
            release.countDown()
            worker.shutdownNow()
        }
        assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))
        assertTrue(gate.tryRetire {})
        assertTrue(gate.isFullyRetired)
    }

    @Test
    fun titleDisabledSkipsEvenCacheLookupAndDeoptimization() {
        var calls = 0
        installTitleFocus(
            titleTap = false,
            lookup = {
                calls++
                CachedFocusResult.Missing
            },
            install = { calls++ },
            invalidate = { calls++ },
            scan = { calls++ },
            warn = { calls++ },
        )
        assertEquals(0, calls)
    }

    @Test
    fun failedReadyHookInvalidatesOnlyItsKeyAndFallsBackWithoutAbortingStartup() {
        for (fallbackFails in listOf(true, false)) {
            val events = mutableListOf<String>()
            installTitleFocus(
                titleTap = true,
                lookup = { CachedFocusResult.Ready(UnityFocusBindings("OldPlayer", "oldFocus"), "old-key") },
                install = {
                    events.add(it.focusMethodName)
                    if (it.focusMethodName == "oldFocus" || fallbackFails) error("登録失敗")
                },
                invalidate = { events.add(it) },
                scan = { events.add("scan") },
                warn = {},
            )
            events.add("continue")
            assertEquals(listOf("oldFocus", "old-key", "windowFocusChanged", "continue"), events)
        }
    }

    @Test
    fun missPassesTheSameApkAndKeyToTheWorker() {
        val resolution = DexFeatureCache.Resolution(java.io.File("base.apk"), "key", "feature")
        var received: DexFeatureCache.Resolution? = null
        installTitleFocus(
            titleTap = true, lookup = { CachedFocusResult.Miss(resolution) },
            install = {}, invalidate = {}, scan = { received = it }, warn = { throw it },
        )
        assertSame(resolution, received)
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
