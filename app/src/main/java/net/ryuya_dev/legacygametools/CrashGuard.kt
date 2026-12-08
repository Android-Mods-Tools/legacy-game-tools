package net.ryuya_dev.legacygametools

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

/**
 * ゲーム起動時の連続クラッシュを検知して互換フックを自動停止するバージョン認識型クラッシュガード。
 * モジュール・対象ゲーム・OS ビルドのいずれかが更新されるとブロック状態を自動的にリセットする。
 * また、一定時間窓（10 分）を超えた古い未完了試行は累積対象から除外し、長期の誤発動を防ぐ。
 */
internal object CrashGuard {
    private const val TAG = "LegacyGameTools"
    private const val FILE_NAME = "legacygametools_crash_guard.properties"
    internal const val MAX_STRIKES = 3
    internal const val STRIKE_WINDOW_MS = 10 * 60 * 1000L

    internal data class State(
        val moduleVersion: Int = 0,
        val hostSignature: String = "",
        val strikes: Int = 0,
        val disabled: Boolean = false,
        val resetEpoch: Long = 0L,
        val lastAttemptAtMs: Long = 0L,
    )

    internal fun evaluateBegin(
        current: State,
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Boolean, State> {
        val versionChanged = current.moduleVersion != moduleVersion ||
            current.hostSignature != hostSignature
        val epochReset = resetEpoch > 0L && current.resetEpoch != resetEpoch
        val base = if (versionChanged || epochReset) {
            State(
                moduleVersion = moduleVersion,
                hostSignature = hostSignature,
                resetEpoch = resetEpoch,
            )
        } else {
            current
        }
        if (base.disabled || base.strikes >= MAX_STRIKES) {
            return false to base.copy(disabled = true)
        }
        // 時間窓を超過した古い試行は累積させずカウントをリセットする
        val withinWindow = base.lastAttemptAtMs <= 0L ||
            (nowMs >= base.lastAttemptAtMs && (nowMs - base.lastAttemptAtMs) <= STRIKE_WINDOW_MS)
        val effectiveStrikes = if (withinWindow) base.strikes else 0
        val nextStrikes = effectiveStrikes + 1
        return true to base.copy(
            moduleVersion = moduleVersion,
            hostSignature = hostSignature,
            strikes = nextStrikes,
            disabled = nextStrikes >= MAX_STRIKES,
            resetEpoch = if (resetEpoch > 0L) resetEpoch else base.resetEpoch,
            lastAttemptAtMs = nowMs,
        )
    }

    internal fun evaluateHealthy(
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
    ): State = State(
        moduleVersion = moduleVersion,
        hostSignature = hostSignature,
        strikes = 0,
        disabled = false,
        resetEpoch = resetEpoch,
        lastAttemptAtMs = 0L,
    )

    fun hostSignature(context: Context): String {
        val fp = runCatching { Build.FINGERPRINT }.getOrNull().orEmpty()
        val hostCode = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrDefault(0L)
        return "$fp|${context.packageName}|$hostCode"
    }

    @Synchronized
    fun beginAttempt(
        context: Context,
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val file = File(context.filesDir, FILE_NAME)
        val signature = hostSignature(context)
        val current = readState(file)
        val (allowed, next) = evaluateBegin(current, moduleVersion, signature, resetEpoch, nowMs)
        if (!allowed) {
            logWarn("CRASH_GUARD_BLOCKED package=${context.packageName} module=$moduleVersion strikes=${current.strikes}")
            return false
        }
        writeState(file, next)
        return true
    }

    @Synchronized
    fun markHealthy(
        context: Context,
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
    ) {
        val file = File(context.filesDir, FILE_NAME)
        val signature = hostSignature(context)
        val effectiveEpoch = if (resetEpoch > 0L) resetEpoch else readState(file).resetEpoch
        writeState(file, evaluateHealthy(moduleVersion, signature, effectiveEpoch))
    }

    internal fun readState(file: File): State {
        if (!file.isFile) return State()
        return runCatching {
            val props = Properties()
            FileInputStream(file).use { props.load(it) }
            State(
                moduleVersion = props.getProperty("moduleVersion", "0").toIntOrNull() ?: 0,
                hostSignature = props.getProperty("hostSignature", ""),
                strikes = props.getProperty("strikes", "0").toIntOrNull() ?: 0,
                disabled = props.getProperty("disabled", "false").toBoolean(),
                resetEpoch = props.getProperty("resetEpoch", "0").toLongOrNull() ?: 0L,
                lastAttemptAtMs = props.getProperty("lastAttemptAtMs", "0").toLongOrNull() ?: 0L,
            )
        }.onFailure { error ->
            logWarn("CRASH_GUARD_READ_FAILED file=${file.absolutePath}", error)
        }.getOrDefault(State())
    }

    /**
     * 一時ファイルへの書込・fd.sync()・原子リネームで永続化する。
     * リネーム失敗や I/O 例外は警告ログへ記録する。
     */
    internal fun writeState(file: File, state: State): Boolean {
        return runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                logWarn("CRASH_GUARD_MKDIR_FAILED dir=${parent.absolutePath}")
                return@runCatching false
            }
            val props = Properties().apply {
                setProperty("moduleVersion", state.moduleVersion.toString())
                setProperty("hostSignature", state.hostSignature)
                setProperty("strikes", state.strikes.toString())
                setProperty("disabled", state.disabled.toString())
                setProperty("resetEpoch", state.resetEpoch.toString())
                setProperty("lastAttemptAtMs", state.lastAttemptAtMs.toString())
            }
            val temp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
            FileOutputStream(temp).use { fos ->
                props.store(fos, "LegacyGameTools CrashGuard")
                fos.flush()
                fos.fd.sync()
            }
            if (!temp.renameTo(file)) {
                logWarn("CRASH_GUARD_RENAME_FAILED from=${temp.absolutePath} to=${file.absolutePath}")
                temp.delete()
                return@runCatching false
            }
            true
        }.onFailure { error ->
            logWarn("CRASH_GUARD_WRITE_FAILED file=${file.absolutePath}", error)
        }.getOrDefault(false)
    }

    private fun logWarn(message: String, error: Throwable? = null) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }
}
