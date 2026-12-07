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
 */
internal object CrashGuard {
    private const val TAG = "LegacyGameTools"
    private const val FILE_NAME = "legacygametools_crash_guard.properties"
    internal const val MAX_STRIKES = 3

    internal data class State(
        val moduleVersion: Int = 0,
        val hostSignature: String = "",
        val strikes: Int = 0,
        val disabled: Boolean = false,
        val resetEpoch: Long = 0L,
    )

    internal fun evaluateBegin(
        current: State,
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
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
        val nextStrikes = base.strikes + 1
        return true to base.copy(
            moduleVersion = moduleVersion,
            hostSignature = hostSignature,
            strikes = nextStrikes,
            disabled = nextStrikes >= MAX_STRIKES,
            resetEpoch = if (resetEpoch > 0L) resetEpoch else base.resetEpoch,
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
    )

    fun hostSignature(context: Context): String {
        val fp = Build.FINGERPRINT ?: ""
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
    ): Boolean {
        val file = File(context.filesDir, FILE_NAME)
        val signature = hostSignature(context)
        val current = readState(file)
        val (allowed, next) = evaluateBegin(current, moduleVersion, signature, resetEpoch)
        if (!allowed) {
            Log.w(TAG, "CRASH_GUARD_BLOCKED package=${context.packageName} module=$moduleVersion strikes=${current.strikes}")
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

    internal fun readState(file: File): State = runCatching {
        if (!file.isFile || !file.canRead()) return@runCatching State()
        val props = Properties()
        FileInputStream(file).use { props.load(it) }
        State(
            moduleVersion = props.getProperty("moduleVersion", "0").toIntOrNull() ?: 0,
            hostSignature = props.getProperty("hostSignature", ""),
            strikes = props.getProperty("strikes", "0").toIntOrNull() ?: 0,
            disabled = props.getProperty("disabled", "false").toBoolean(),
            resetEpoch = props.getProperty("resetEpoch", "0").toLongOrNull() ?: 0L,
        )
    }.getOrDefault(State())

    internal fun writeState(file: File, state: State) {
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val props = Properties().apply {
                setProperty("moduleVersion", state.moduleVersion.toString())
                setProperty("hostSignature", state.hostSignature)
                setProperty("strikes", state.strikes.toString())
                setProperty("disabled", state.disabled.toString())
                setProperty("resetEpoch", state.resetEpoch.toString())
            }
            val temp = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(temp).use { props.store(it, "LegacyGameTools CrashGuard") }
            if (!temp.renameTo(file)) temp.delete()
        }
    }
}
