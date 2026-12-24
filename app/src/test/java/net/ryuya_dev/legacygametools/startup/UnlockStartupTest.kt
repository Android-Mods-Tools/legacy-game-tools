package net.ryuya_dev.legacygametools.startup

import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.UnlockGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class UnlockStartupTest {
    private var unlocked = false
    private var calls = 0
    private var disposed = 0
    private lateinit var signal: () -> Unit

    private fun waitForUnlock(duringRegistration: () -> Unit = {}): CancelHandle =
        UnlockGate.run(
            isUnlocked = { unlocked },
            subscribe = { check ->
                signal = check
                duringRegistration()
                CancelHandle { disposed++ }
            },
            onUnlocked = { calls++ },
        )

    @Test
    fun unlockedHostInstallsImmediatelyWithoutAReceiver() {
        unlocked = true
        val handle = waitForUnlock { error("アンロック済みのため登録は不要") }
        assertSame(CancelHandle.NO_OP, handle)
        assertEquals(1, calls)
    }

    @Test
    fun lockedHostWaitsAndDuplicateSignalsInstallOnlyOnce() {
        val handle = waitForUnlock()
        signal()
        assertEquals(0, calls)
        assertEquals(0, disposed)
        unlocked = true
        signal()
        signal()
        handle.cancel()
        assertEquals(1, calls)
        assertEquals(1, disposed)
    }

    @Test
    fun unlockBetweenCheckAndRegistrationDoesNotLoseStartup() {
        waitForUnlock { unlocked = true }
        assertEquals(1, calls)
        assertEquals(1, disposed)
    }

    @Test
    fun synchronousSignalDuringRegistrationDisposesTheNewReceiverOnce() {
        waitForUnlock {
            unlocked = true
            signal()
            signal()
        }
        assertEquals(1, calls)
        assertEquals(1, disposed)
    }

    @Test
    fun cancellationUnsubscribesOnceAndIgnoresLateUnlock() {
        val handle = waitForUnlock()
        handle.cancel()
        handle.cancel()
        unlocked = true
        signal()
        assertEquals(0, calls)
        assertEquals(1, disposed)
    }
}
