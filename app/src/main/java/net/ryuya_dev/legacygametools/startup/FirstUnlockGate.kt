package net.ryuya_dev.legacygametools.startup

import android.content.Context
import android.util.Log
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.UnlockGate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 初回アンロックまで認証情報に依存する初期化を保留し、世代交代時には待機を取り消す。 */
internal class FirstUnlockGate {
    private val waiting = AtomicBoolean()
    private val pending = AtomicReference<CancelHandle?>()

    fun run(context: Context, ready: () -> Unit): CancelHandle {
        val host = context.applicationContext ?: context
        if (UnlockGate.isUnlocked(host)) {
            ready()
            return CancelHandle.NO_OP
        }
        if (!waiting.compareAndSet(false, true)) return CancelHandle.NO_OP
        val handle = try {
            UnlockGate.whenUnlocked(host) {
                // 通知はフックの例外保護の外で届くため、初期化の失敗をホストへ伝播させない。
                try {
                    ready()
                } catch (error: Throwable) {
                    Log.e("FirstUnlockGate", "Deferred initialization stopped", error)
                }
            }
        } catch (error: Throwable) {
            waiting.set(false)
            throw error
        }
        // 登録中に世代が終了していた場合は、受け取ったハンドルを直ちに解除する。
        if (!pending.compareAndSet(null, handle)) {
            handle.cancel()
            return CancelHandle.NO_OP
        }
        return handle
    }

    fun cancel() {
        pending.getAndSet(CancelHandle.NO_OP)?.cancel()
    }
}
