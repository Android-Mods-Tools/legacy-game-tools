package net.ryuya_dev.legacygametools

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import dev.ryuya.xposedkit.CrashGuardPolicy
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

/**
 * ゲームの起動時と起動後の連続クラッシュを検知して互換フックを自動停止する。
 * モジュール・対象ゲーム・OS ビルドのいずれかが更新されるとブロック状態を自動的にリセットする。
 * また、一定時間窓（10 分）を超えた古い未完了試行は累積対象から除外し、長期の誤発動を防ぐ。
 */
internal object CrashGuard {
    private const val TAG = "LegacyGameTools"
    private const val FILE_NAME = "legacygametools_crash_guard.properties"
    private const val MAX_EXIT_RECORDS = 16
    internal const val MAX_STRIKES = CrashGuardPolicy.DEFAULT_MAX_STRIKES
    internal const val STRIKE_WINDOW_MS = CrashGuardPolicy.DEFAULT_STRIKE_WINDOW_MS

    internal data class ExitRecord(
        val pid: Int,
        val reason: Int,
        val importance: Int,
        val timestampMs: Long,
    )

    internal data class State(
        val moduleVersion: Int = 0,
        val hostSignature: String = "",
        val strikes: Int = 0,
        val disabled: Boolean = false,
        val resetEpoch: Long = 0L,
        val lastAttemptAtMs: Long = 0L,
        val lastPid: Int = 0,
        val lastExitTimestamp: Long = 0L,
        val inFlight: Boolean = false,
    )

    private fun isForegroundImportance(importance: Int): Boolean =
        importance in 1..ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE

    internal fun isCrashExit(record: ExitRecord): Boolean = when (record.reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE -> true
        ApplicationExitInfo.REASON_ANR -> isForegroundImportance(record.importance)
        else -> false
    }

    internal fun isBenignExit(record: ExitRecord): Boolean = when (record.reason) {
        ApplicationExitInfo.REASON_EXIT_SELF,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_USER_REQUESTED,
        ApplicationExitInfo.REASON_USER_STOPPED,
        ApplicationExitInfo.REASON_DEPENDENCY_DIED,
        ApplicationExitInfo.REASON_PERMISSION_CHANGE,
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
        ApplicationExitInfo.REASON_PACKAGE_UPDATED,
        ApplicationExitInfo.REASON_OTHER,
        ApplicationExitInfo.REASON_FREEZER,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true
        ApplicationExitInfo.REASON_ANR -> !isForegroundImportance(record.importance)
        else -> false
    }

    internal fun collectExitRecords(context: Context): List<ExitRecord> = runCatching {
        val manager = checkNotNull(context.getSystemService(ActivityManager::class.java))
        val packageName = context.packageName
        manager.getHistoricalProcessExitReasons(packageName, 0, MAX_EXIT_RECORDS)
            .filter { it.processName.isNullOrEmpty() || it.processName == packageName }
            .map { ExitRecord(it.pid, it.reason, it.importance, it.timestamp) }
    }.onFailure { error ->
        logWarn("CRASH_GUARD_EXIT_HISTORY_FAILED", error)
    }.getOrDefault(emptyList())

    private fun State.forConfiguration(moduleVersion: Int, hostSignature: String, resetEpoch: Long): State {
        val versionChanged = this.moduleVersion != moduleVersion || this.hostSignature != hostSignature
        val epochReset = resetEpoch > 0L && this.resetEpoch != resetEpoch
        return if (versionChanged || epochReset) {
            val healthy = CrashGuardPolicy.evaluateHealthy(moduleVersion, hostSignature, resetEpoch)
            State(
                moduleVersion = healthy.moduleVersion,
                hostSignature = healthy.scopeSignature,
                strikes = healthy.strikes,
                disabled = healthy.disabled,
                resetEpoch = healthy.resetEpoch,
            )
        } else {
            this
        }
    }

    // 未完了の起動試行には暫定の 1 回が含まれる。
    private val State.confirmedStrikes: Int
        get() = if (inFlight) (strikes - 1).coerceAtLeast(0) else strikes

    internal fun evaluateBegin(
        current: State,
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
        currentPid: Int = 0,
        exits: List<ExitRecord> = emptyList(),
    ): Pair<Boolean, State> {
        val base = current.forConfiguration(moduleVersion, hostSignature, resetEpoch)
        if (base.disabled) return false to base

        val withinWindow = base.lastAttemptAtMs <= 0L ||
            (nowMs >= base.lastAttemptAtMs && (nowMs - base.lastAttemptAtMs) <= STRIKE_WINDOW_MS)
        val baseConfirmed = if (withinWindow) base.confirmedStrikes else 0
        val priorInFlight = withinWindow && base.inFlight

        // 長時間稼働した後のクラッシュも拾うため、起動時刻と終了時刻は別々に判定する。
        val matchedExit = if (base.lastPid > 0 && base.lastPid != currentPid) {
            exits.filter {
                it.pid == base.lastPid && (base.lastExitTimestamp <= 0L || it.timestampMs > base.lastExitTimestamp)
            }.maxByOrNull { it.timestampMs }
        } else {
            null
        }
        val nextLastExitTimestamp = matchedExit?.let { maxOf(base.lastExitTimestamp, it.timestampMs) }
            ?: base.lastExitTimestamp
        val previousCrashDelta = when {
            matchedExit != null && isCrashExit(matchedExit) -> {
                val timestamp = matchedExit.timestampMs
                val exitWithinWindow = timestamp <= 0L || nowMs < timestamp || nowMs - timestamp <= STRIKE_WINDOW_MS
                if (exitWithinWindow) 1 else 0
            }
            matchedExit != null && isBenignExit(matchedExit) -> 0
            // 履歴がない場合や終了理由が不明な場合は未完了の試行だけを数える。
            priorInFlight -> 1
            else -> 0
        }
        val confirmedStrikes = baseConfirmed + previousCrashDelta
        val allowed = confirmedStrikes < MAX_STRIKES
        return allowed to base.copy(
            strikes = if (allowed) confirmedStrikes + 1 else confirmedStrikes,
            disabled = !allowed,
            lastAttemptAtMs = nowMs,
            lastPid = if (currentPid > 0) currentPid else base.lastPid,
            lastExitTimestamp = nextLastExitTimestamp,
            inFlight = allowed,
        )
    }

    internal fun evaluateHealthy(
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
        current: State = State(),
        currentPid: Int = current.lastPid,
    ): State {
        val base = current.forConfiguration(moduleVersion, hostSignature, resetEpoch)
        val confirmedStrikes = base.confirmedStrikes
        return base.copy(
            strikes = confirmedStrikes,
            disabled = false,
            lastAttemptAtMs = if (confirmedStrikes > 0) base.lastAttemptAtMs else 0L,
            lastPid = if (currentPid > 0) currentPid else base.lastPid,
            inFlight = false,
        )
    }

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
        val (allowed, next) = evaluateBegin(
            current = current,
            moduleVersion = moduleVersion,
            hostSignature = signature,
            resetEpoch = resetEpoch,
            nowMs = nowMs,
            currentPid = Process.myPid(),
            exits = collectExitRecords(context),
        )
        if (next != current) writeState(file, next)
        if (!allowed) {
            logWarn("CRASH_GUARD_BLOCKED package=${context.packageName} module=$moduleVersion strikes=${next.strikes}")
        }
        return allowed
    }

    @Synchronized
    fun markHealthy(
        context: Context,
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
    ) {
        val file = File(context.filesDir, FILE_NAME)
        val signature = hostSignature(context)
        val current = readState(file)
        val effectiveEpoch = if (resetEpoch > 0L) resetEpoch else current.resetEpoch
        writeState(file, evaluateHealthy(moduleVersion, signature, effectiveEpoch, current, Process.myPid()))
    }

    internal fun readState(file: File): State {
        if (!file.isFile) return State()
        return runCatching {
            val props = Properties()
            FileInputStream(file).use { props.load(it) }
            val strikes = props.getProperty("strikes", "0").toIntOrNull() ?: 0
            val disabled = props.getProperty("disabled", "false").toBoolean()
            State(
                moduleVersion = props.getProperty("moduleVersion", "0").toIntOrNull() ?: 0,
                hostSignature = props.getProperty("hostSignature", ""),
                strikes = strikes,
                disabled = disabled,
                resetEpoch = props.getProperty("resetEpoch", "0").toLongOrNull() ?: 0L,
                lastAttemptAtMs = props.getProperty("lastAttemptAtMs", "0").toLongOrNull() ?: 0L,
                lastPid = props.getProperty("lastPid")?.toIntOrNull() ?: 0,
                lastExitTimestamp = props.getProperty("lastExitTimestamp")?.toLongOrNull() ?: 0L,
                inFlight = props.getProperty("inFlight")?.toBoolean() ?: (strikes > 0 && !disabled),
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
                setProperty("lastPid", state.lastPid.toString())
                setProperty("lastExitTimestamp", state.lastExitTimestamp.toString())
                setProperty("inFlight", state.inFlight.toString())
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
