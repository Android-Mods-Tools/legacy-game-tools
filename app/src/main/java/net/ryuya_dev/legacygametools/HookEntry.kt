package net.ryuya_dev.legacygametools

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import dalvik.system.PathClassLoader
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import dev.ryuya.xposedkit.ProcessGuards
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import net.ryuya_dev.legacygametools.startup.FirstUnlockGate

internal const val HEALTHY_DELAY_MS = 15_000L

internal data class HealthyReloadMeta(
    val resetEpoch: Long,
    val healthyPending: Boolean,
    val healthyDeadlineElapsedMs: Long,
)

internal fun computeRemainingHealthyDelayMs(healthyDeadlineElapsedMs: Long, nowElapsedMs: Long): Long =
    (healthyDeadlineElapsedMs - nowElapsedMs).coerceIn(0L, HEALTHY_DELAY_MS)

internal fun parseHealthyReloadMeta(state: Array<*>, nowElapsedMs: Long): HealthyReloadMeta {
    val resetEpoch = state.getOrNull(5) as? Long
    val pending = state.getOrNull(6) as? Boolean
    val deadline = state.getOrNull(7) as? Long
    if (resetEpoch != null && pending != null && deadline != null) {
        return HealthyReloadMeta(resetEpoch, pending, deadline)
    }
    // 旧形式では保存済みのリセット時刻を維持し、正常確定までの待機をやり直す。
    return HealthyReloadMeta(0L, true, nowElapsedMs + HEALTHY_DELAY_MS)
}

/** JNI ブリッジを一度だけ起動し、稼働中のネイティブライブラリ上で Java 側のホットリロードを可能にするエントリ。 */
class HookEntry : XposedModule() {
    private var processName: String? = null
    private val firstUnlock = FirstUnlockGate()
    private val hotReloadGate = HotReloadGate { error ->
        log(Log.WARN, TAG, "Hot reload retire action failed", error)
    }
    private val pendingOldHooks = PendingOldHooks { error ->
        log(Log.WARN, TAG, "Failed to unhook previous generation hook", error)
    }
    private val main = Handler(Looper.getMainLooper())
    private val dexWorker = BackgroundExecutors.serial("LegacyGameTools-Dex", daemon = true)
    private val reloadGeneration = AtomicInteger(0)
    @Volatile private var host: Host? = null
    @Volatile private var focusHookTarget: Pair<String, String>? = null
    @Volatile private var focusHookHandle: HookHandle? = null
    @Volatile private var deoptSession: AutoDeoptSession? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        DexFeatureCache.configureModule(moduleApplicationInfo)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val game = param.packageName
        if (
            !Games.supported(game) || !ProcessGuards.isEligibleAppProcess(
                packageName = game,
                processName = processName,
                isFirstPackage = param.isFirstPackage,
                requireMainProcess = true,
            )
        ) return
        hotReloadGate.track()
        hotReloadGate.addRetireAction { firstUnlock.cancel() }
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        hook(attach).intercept { chain ->
            hotReloadGate.invoke(chain) {
                val context = chain.args[0] as Context
                if (context.packageName == game && host == null) {
                    firstUnlock.run(context) { configureAtStartup(context, param.classLoader) }
                }
                chain.proceed()
            }
        }
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val current = host ?: return false
        val latestDigest = runCatching {
            @Suppress("DEPRECATION")
            val latest = current.context.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0)
            nativeDigest(latest)
        }.getOrElse {
            log(Log.WARN, TAG, "Cannot verify the native game engine for live update", it)
            return false
        }
        if (latestDigest != current.nativeDigest) {
            log(Log.INFO, TAG, "Native engine changed. Game must start again to use it.")
            return false
        }
        return MainThreadReload.run(main) {
            hotReloadGate.tryRetire {
                // 保存に失敗した場合は現在のフック、解析、正常確定の予約を維持する。
                param.setSavedInstanceState(
                    arrayOf(
                        current.context, current.gameLoader, current.nativeLoader, current.nativeDigest,
                        current.sekaiBpm, current.resetEpoch, current.healthyPending, current.healthyDeadlineElapsedMs,
                    ),
                )
                reloadGeneration.incrementAndGet()
                deoptSession?.retire()
                deoptSession = null
                main.removeCallbacksAndMessages(null)
            }
        }
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        pendingOldHooks.track(param.oldHookHandles)
        var completed = false
        var restoredContext: Context? = null
        var restoredResetEpoch = 0L
        var restoredHealthyPending = false
        try {
            pendingOldHooks.unhookAfter {
                // 新世代では onPackageReady が呼ばれないため、復元時にも実行中のフックを追跡する。
                hotReloadGate.track()
                val state = requireNotNull(param.savedInstanceState as? Array<*>)
                val context = requireNotNull(state.getOrNull(0) as? Context)
                restoredContext = context
                val meta = parseHealthyReloadMeta(state, SystemClock.elapsedRealtime())
                restoredResetEpoch = meta.resetEpoch
                restoredHealthyPending = meta.healthyPending
                val gameLoader = requireNotNull(state.getOrNull(1) as? ClassLoader)
                val nativeLoader = requireNotNull(state.getOrNull(2) as? ClassLoader)
                val digest = requireNotNull(state.getOrNull(3) as? String)
                val bpm = requireNotNull(state.getOrNull(4) as? Boolean)
                check(context.packageName == param.processName && Games.supported(context.packageName))
                // 独立ローダーに残るネイティブライブラリと同じ版に限り再接続する。
                check(nativeDigest(moduleApplicationInfo) == digest)
                onModuleLoaded(param)
                val current = Host(
                    context, gameLoader, nativeLoader, digest, bpm,
                    meta.resetEpoch, meta.healthyPending, meta.healthyDeadlineElapsedMs,
                )
                check(MainThreadReload.run(main) {
                    installFocusHook(current)
                    pendingOldHooks.unhookAll()
                    reportNativeStatus(current)
                    if (current.healthyPending) scheduleMarkHealthy(current)
                    log(Log.INFO, TAG, "ONEUI_MODS_HOT_RELOAD package=${BuildConfig.APPLICATION_ID} " +
                        "version=${BuildConfig.VERSION_CODE} pid=${Process.myPid()}")
                    host = current
                    true
                }) { "Game main thread was unavailable" }
                completed = true
            }
        } finally {
            if (!completed) {
                discardFailedReload()
                // フック解除後に正常確定を待つ世代がなくなるため、未完了の起動試行をここで閉じる。
                if (restoredHealthyPending) {
                    restoredContext?.let { ctx ->
                        runCatching { CrashGuard.markHealthy(ctx, resetEpoch = restoredResetEpoch) }
                            .onFailure { logCleanupFailure("Failed to clear pending startup after reload", it) }
                    }
                }
            }
        }
    }

    private fun discardFailedReload() {
        reloadGeneration.incrementAndGet()
        runCatching { main.removeCallbacksAndMessages(null) }
            .onFailure { logCleanupFailure("Failed to cancel new generation callbacks", it) }
        runCatching { focusHookHandle?.unhook() }
            .onFailure { logCleanupFailure("Failed to unhook new focus hook", it) }
        focusHookTarget = null
        focusHookHandle = null
        runCatching { deoptSession?.retire() }
            .onFailure { logCleanupFailure("Failed to retire new deoptimization session", it) }
        deoptSession = null
        host = null
    }

    private fun logCleanupFailure(message: String, error: Throwable) {
        // ログ出力の失敗で後続の解除処理や元の復元例外を失わないようにする。
        runCatching { log(Log.WARN, TAG, message, error) }
    }

    private fun configureAtStartup(context: Context, gameLoader: ClassLoader) {
        try {
            val game = context.packageName
            val settings = runCatching {
                context.contentResolver.call(ConfigProvider.URI, "read", game, null)
            }.getOrNull()
            val resetEpoch = settings?.getLong(ConfigProvider.GUARD_RESET_EPOCH, 0L) ?: 0L
            if (!CrashGuard.beginAttempt(context, resetEpoch = resetEpoch)) {
                report(context, "crash_guard")
                return
            }
            val enabled = settings?.getBoolean("enabled") == true
            val info = moduleApplicationInfo
            val path = File(info.nativeLibraryDir, LIBRARY)
            val libraries = if (path.isFile) info.nativeLibraryDir else "${info.sourceDir}!/lib/arm64-v8a"
            val loader = PathClassLoader(info.sourceDir, libraries, ClassLoader.getSystemClassLoader())
            // Sekai のネイティブ IL2CPP オフセットはバイナリ検証済みの 1.0.0 (200005) 専用のため安全ガードを維持する
            val bpm = if (enabled && game == Games.SEKAI) {
                @Suppress("DEPRECATION")
                val version = context.packageManager.getPackageInfo(game, 0)
                version.longVersionCode == 200005L && version.versionName == "1.0.0"
            } else {
                false
            }
            val current = Host(
                context, gameLoader, loader, nativeDigest(info), bpm,
                resetEpoch = resetEpoch,
                healthyPending = enabled,
                healthyDeadlineElapsedMs = if (enabled) SystemClock.elapsedRealtime() + HEALTHY_DELAY_MS else 0L,
            )
            check(current.bindings.classLoader === loader)
            val boolean = Boolean::class.javaPrimitiveType
            current.bindings.getMethod("load").invoke(null)
            current.bindings.getMethod("configure", boolean).invoke(null, enabled)
            installFocusHook(current)
            current.bindings.getMethod("configureSekaiBpm", boolean).invoke(null, bpm)
            current.bindings.getMethod("configureSekaiLife", boolean)
                .invoke(null, bpm && settings?.getBoolean("prevent_life_loss", true) == true)
            current.bindings.getMethod("configureSekaiFlow", boolean, boolean).invoke(null,
                bpm && settings?.getBoolean("title_tap", true) == true,
                bpm && settings?.getBoolean("fast_transition", true) == true)
            if (Games.D4U == game) {
                val ca = context.getExternalFilesDir(null)?.let { File(it, "local-grpc-ca.pem") }
                if (ca?.isFile == true) {
                    current.bindings.getMethod("configureGrpcCa", String::class.java)
                        .invoke(null, ca.absolutePath)
                }
            }
            host = current
            if (!enabled) {
                // 無効時もネイティブの読み込みと設定が成功してから正常確定する。
                CrashGuard.markHealthy(context, resetEpoch = resetEpoch)
            } else {
                scheduleMarkHealthy(current)
            }
            main.postDelayed({ runCatching { reportNativeStatus(current) } }, STATUS_REPORT_DELAY_MS)
            Log.i(TAG, "$game compatibility=$enabled")
        } catch (error: Throwable) {
            log(Log.ERROR, TAG, "Could not initialize compatibility", error)
            report(context, "load_failed")
        }
    }

    private fun reportNativeStatus(current: Host) {
        report(current.context, current.bindings.getMethod("nativeStatus").invoke(null) as? String)
    }

    private fun scheduleMarkHealthy(current: Host) {
        val expectedGen = reloadGeneration.get()
        val delayMs = computeRemainingHealthyDelayMs(current.healthyDeadlineElapsedMs, SystemClock.elapsedRealtime())
        val scheduled = main.postDelayed({
            if (reloadGeneration.get() != expectedGen || host !== current || !current.healthyPending) return@postDelayed
            current.healthyPending = false
            runCatching { CrashGuard.markHealthy(current.context, resetEpoch = current.resetEpoch) }
                .onFailure { log(Log.WARN, TAG, "Failed to mark startup healthy", it) }
            runCatching { reportNativeStatus(current) }
        }, delayMs)
        check(scheduled) { "Could not schedule startup health confirmation" }
    }

    /**
     * UnityPlayer のフォーカス通知フックを登録する。
     * キャッシュヒット時は即座に登録し、キャッシュミス時はメインスレッドで DexKit を走らせず、
     * 標準フォールバックを試行しつつバックグラウンドワーカーで解析・キャッシュ保存を行う。
     */
    private fun installFocusHook(current: Host) {
        if (!current.sekaiBpm) return
        when (val cached = GameDexResolvers.lookupUnityFocusCached(current.context)) {
            is GameDexResolvers.CachedFocusResult.Ready -> {
                applyFocusHook(current, cached.bindings.unityPlayerClass, cached.bindings.focusMethodName)
            }
            GameDexResolvers.CachedFocusResult.Missing -> {
                runCatching {
                    applyFocusHook(current, DEFAULT_UNITY_PLAYER_CLASS, DEFAULT_FOCUS_METHOD)
                }.onFailure { error ->
                    log(Log.WARN, TAG, "Default Unity focus hook unavailable", error)
                }
            }
            GameDexResolvers.CachedFocusResult.Miss -> {
                // キャッシュミス時は初回フォールバックを試し、DexKit 解析はバックグラウンドスレッドへ逃がす
                runCatching {
                    applyFocusHook(current, DEFAULT_UNITY_PLAYER_CLASS, DEFAULT_FOCUS_METHOD)
                }.onFailure { error ->
                    log(Log.WARN, TAG, "Deferred Unity focus hook until background DexKit scan", error)
                }
                val expectedGen = reloadGeneration.get()
                dexWorker.execute {
                    if (reloadGeneration.get() != expectedGen) return@execute
                    val resolved = GameDexResolvers.resolveUnityFocus(current.context) ?: return@execute
                    // ホットリロードによる停止と競合しないよう、世代確認とフックの差し替えをメインスレッドで行う。
                    main.post {
                        if (reloadGeneration.get() != expectedGen || host !== current) return@post
                        val discoveredTarget = resolved.unityPlayerClass to resolved.focusMethodName
                        if (focusHookTarget == discoveredTarget) return@post
                        runCatching {
                            val previousHandle = focusHookHandle
                            applyFocusHook(current, resolved.unityPlayerClass, resolved.focusMethodName)
                            previousHandle?.unhook()
                        }.onFailure { error ->
                            log(Log.WARN, TAG, "Background Unity focus hook failed", error)
                        }
                    }
                }
            }
        }
    }

    private fun applyFocusHook(current: Host, className: String, methodName: String) {
        val primitive = Boolean::class.javaPrimitiveType
        val unity = current.gameLoader.loadClass(className)
        val focus = unity.getDeclaredMethod(methodName, primitive)
        val setFocus = current.bindings.getMethod("setSekaiFocused", primitive)
        val transaction = HookTransaction { error ->
            log(Log.WARN, TAG, "Failed to roll back Unity focus hook", error)
        }
        val handle: HookHandle
        val session: AutoDeoptSession
        try {
            handle = transaction.addHook(
                hook(focus).setId("legacy-game-window-focus").intercept { chain ->
                    hotReloadGate.invoke(chain) {
                        setFocus.invoke(null, chain.args[0] as Boolean)
                        chain.proceed()
                    }
                },
            )
            session = AutoDeoptSession(
                module = this,
                loader = current.gameLoader,
                moduleInfo = runCatching { moduleApplicationInfo }.getOrNull(),
                moduleVersion = BuildConfig.VERSION_CODE,
                feature = "unity_focus_${current.context.packageName}",
                logTag = TAG,
            )
            transaction.addCleanup { session.retire() }
            session.record(focus)
            session.deoptimizeClassesSync(unity)
            transaction.commit()
        } catch (error: Throwable) {
            transaction.rollback()
            throw error
        }

        // 新しい登録が確定するまでは、差し替え前のフックと解析を維持する。
        val previousSession = deoptSession
        deoptSession = session
        focusHookTarget = className to methodName
        focusHookHandle = handle
        previousSession?.retire()
        session.scheduleCallGraph(current.context)
    }

    private class Host(
        val context: Context,
        val gameLoader: ClassLoader,
        val nativeLoader: ClassLoader,
        val nativeDigest: String,
        val sekaiBpm: Boolean,
        val resetEpoch: Long,
        @Volatile var healthyPending: Boolean,
        val healthyDeadlineElapsedMs: Long,
    ) {
        val bindings: Class<*> = nativeLoader.loadClass("net.ryuya_dev.legacygametools.nativebridge.NativeBindings")
    }

    private companion object {
        const val TAG = "LegacyGameTools"
        const val LIBRARY = "liblegacycompat.so"
        const val STATUS_REPORT_DELAY_MS = 1_500L
        const val DEFAULT_UNITY_PLAYER_CLASS = "com.unity3d.player.UnityPlayer"
        const val DEFAULT_FOCUS_METHOD = "windowFocusChanged"

        fun nativeDigest(info: ApplicationInfo): String = ZipFile(info.sourceDir).use { apk ->
            val entry = requireNotNull(apk.getEntry("lib/arm64-v8a/$LIBRARY"))
            val digest = MessageDigest.getInstance("SHA-256")
            apk.getInputStream(entry).use { input ->
                val buffer = ByteArray(32_768)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        }

        fun report(context: Context, state: String?) {
            runCatching {
                val extras = Bundle().apply { putString("status", state) }
                context.contentResolver.call(ConfigProvider.URI, "report", context.packageName, extras)
            }
        }
    }
}
