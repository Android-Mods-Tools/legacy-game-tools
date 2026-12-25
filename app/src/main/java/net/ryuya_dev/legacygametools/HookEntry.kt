package net.ryuya_dev.legacygametools

import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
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
import java.util.concurrent.atomic.AtomicInteger
import net.ryuya_dev.legacygametools.startup.FirstUnlockGate

/** ネイティブの読み込み後は旧世代を保持し、ゲームの次回起動で更新する。 */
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
    private val statusWorker = BackgroundExecutors.serial("LegacyGameTools-Status", daemon = true)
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
        trackGeneration()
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

    private fun trackGeneration() {
        hotReloadGate.track()
        hotReloadGate.addRequiredRetireAction {
            firstUnlock.cancel()
            true
        }
        hotReloadGate.addRequiredRetireAction {
            val dexStopped = BackgroundExecutors.stop(dexWorker)
            val statusStopped = BackgroundExecutors.stop(statusWorker, drain = true)
            // ワーカーが最後に投稿した処理も含め、専用ハンドラーの予約をすべて外す。
            main.removeCallbacksAndMessages(null)
            dexStopped && statusStopped && !main.hasMessages(0)
        }
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val current = host ?: return false
        // ネイティブのロード通知自体を解除する手段がない。拒否時はタイマーも解析も維持する。
        if (!canHotReload(current.nativeLoader)) return false
        return MainThreadReload.run(main) {
            if (host !== current) return@run false
            // 必須処理がタイムアウトした後の再試行でも、新しい要求に状態を渡す。
            runCatching {
                param.setSavedInstanceState(
                    arrayOf(
                        current.context, current.gameLoader, null, UPTIME_STATE,
                        current.sekaiBpm, current.resetEpoch, current.healthyPending,
                        current.healthyDeadlineUptimeMs, current.titleTap, current.signature,
                    ),
                )
            }.getOrElse {
                logCleanupFailure("Failed to save reload state", it)
                return@run false
            }
            hotReloadGate.tryRetire { reloadGeneration.incrementAndGet() }
        }
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        pendingOldHooks.track(param.oldHookHandles)
        var completed = false
        var pendingHealth: (() -> Unit)? = null
        try {
            pendingOldHooks.unhookAfter {
                trackGeneration()
                val state = requireNotNull(param.savedInstanceState as? Array<*>)
                val context = requireNotNull(state.getOrNull(0) as? Context)
                check(context.packageName == param.processName && Games.supported(context.packageName))
                val meta = parseHealthyReloadMeta(state, SystemClock.uptimeMillis())
                if (meta.healthyPending) {
                    // 旧形式の復元に失敗しても、正常確定の予約を失った試行を残さない。
                    pendingHealth = {
                        runCatching {
                            val signature = state.getOrNull(9) as? String
                                ?: CrashGuard.hostSignature(context, packageInfo(context))
                            check(CrashGuard.markHealthy(context, signature, meta.resetEpoch))
                        }.onFailure { logCleanupFailure("Failed to clear pending startup after reload", it) }
                    }
                }
                val gameLoader = requireNotNull(state.getOrNull(1) as? ClassLoader)
                // 旧版から渡されたローダーは再ロードせず保持し、以降の世代交代を禁止する。
                val nativeLoader = state.getOrNull(2) as? ClassLoader
                val bpm = nativeLoader != null && state.getOrNull(4) == true
                val titleTap = bpm && (state.getOrNull(8) as? Boolean
                    ?: (readSettings(context)?.getBoolean("title_tap", true) == true))
                val info = if (nativeLoader != null) packageInfo(context) else null
                val signature = info?.let { CrashGuard.hostSignature(context, it) } ?: state.getOrNull(9) as? String
                onModuleLoaded(param)
                val current = Host(
                    context, gameLoader, nativeLoader, bpm, titleTap, signature,
                    meta.resetEpoch, meta.healthyPending, meta.healthyDeadlineUptimeMs,
                )
                check(MainThreadReload.run(main) {
                    if (titleTap && info != null) installFocusHook(current, info)
                    pendingOldHooks.unhookAll()
                    host = current
                    if (current.healthyPending) scheduleMarkHealthy(current)
                    enqueueReport(current)
                    log(Log.INFO, TAG, "ONEUI_MODS_HOT_RELOAD package=${BuildConfig.APPLICATION_ID} " +
                        "version=${BuildConfig.VERSION_CODE} pid=${Process.myPid()}")
                    true
                }) { "Game main thread was unavailable" }
                completed = true
            }
        } finally {
            if (!completed) discardFailedReload(pendingHealth)
        }
    }

    private fun discardFailedReload(pendingHealth: (() -> Unit)?) {
        reloadGeneration.incrementAndGet()
        if (pendingHealth != null) {
            runCatching { statusWorker.execute(pendingHealth) }
                .onFailure { logCleanupFailure("Failed to schedule startup cleanup", it) }
        }
        runCatching { focusHookHandle?.unhook() }
            .onFailure { logCleanupFailure("Failed to unhook new focus hook", it) }
        focusHookTarget = null
        focusHookHandle = null
        if (!hotReloadGate.tryRetire {}) logCleanupFailure("Reload cleanup incomplete", IllegalStateException())
        deoptSession = null
        host = null
    }

    private fun logCleanupFailure(message: String, error: Throwable) {
        // ログ出力の失敗で後続の解除処理や元の復元例外を失わないようにする。
        try {
            log(Log.WARN, TAG, message, error)
        } catch (_: Throwable) {
            return
        }
    }

    private fun readSettings(context: Context): Bundle? = runCatching {
        context.contentResolver.call(ConfigProvider.URI, "read", context.packageName, null)
            ?.takeIf { it.containsKey("enabled") }
    }.onFailure { logCleanupFailure("Failed to read compatibility settings", it) }.getOrNull()

    @Suppress("DEPRECATION")
    private fun packageInfo(context: Context): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, 0)

    private fun configureAtStartup(context: Context, gameLoader: ClassLoader) {
        try {
            val game = context.packageName
            val settings = readSettings(context)
            if (settings == null || !settings.getBoolean("enabled")) {
                // 設定の取得失敗を明示的な無効設定と区別し、いずれも追跡やロードを開始しない。
                val saved = CrashGuard.markUntracked(context)
                if (settings == null || !saved) {
                    reportFailure(context, "load_failed")
                    return
                }
                val current = Host(context, gameLoader)
                host = current
                enqueueReport(current)
                return
            }
            val info = packageInfo(context)
            val signature = CrashGuard.hostSignature(context, info)
            val resetEpoch = settings.getLong(ConfigProvider.GUARD_RESET_EPOCH, 0L)
            when (CrashGuard.beginAttempt(context, signature, resetEpoch)) {
                CrashGuard.Attempt.BLOCKED -> return reportFailure(context, "crash_guard")
                CrashGuard.Attempt.SAVE_FAILED -> return reportFailure(context, "load_failed")
                CrashGuard.Attempt.ALLOWED -> Unit
            }

            val module = moduleApplicationInfo
            val path = File(module.nativeLibraryDir, LIBRARY)
            val libraries = if (path.isFile) module.nativeLibraryDir else "${module.sourceDir}!/lib/arm64-v8a"
            val loader = PathClassLoader(module.sourceDir, libraries, ClassLoader.getSystemClassLoader())
            // 検証済みのセカイ 1.0.0 (200005) だけに IL2CPP のオフセットを適用する。
            val bpm = game == Games.SEKAI && info.longVersionCode == 200005L && info.versionName == "1.0.0"
            val titleTap = bpm && settings.getBoolean("title_tap", true)
            val current = Host(
                context, gameLoader, loader, bpm, titleTap, signature, resetEpoch,
                healthyPending = true,
                healthyDeadlineUptimeMs = SystemClock.uptimeMillis() + HEALTHY_DELAY_MS,
            )
            val bindings = current.bindings
            check(bindings.classLoader === loader)
            val boolean = Boolean::class.javaPrimitiveType
            bindings.getMethod("load").invoke(null)
            val configure = bindings.getMethod("configure", boolean, Runnable::class.java)
            try {
                val onTerminal = Runnable { main.post { if (host === current) enqueueReport(current) } }
                configure.invoke(null, true, onTerminal)
                bindings.getMethod("configureSekaiBpm", boolean).invoke(null, bpm)
                bindings.getMethod("configureSekaiLife", boolean)
                    .invoke(null, bpm && settings.getBoolean("prevent_life_loss", true))
                bindings.getMethod("configureSekaiFlow", boolean, boolean)
                    .invoke(null, titleTap, bpm && settings.getBoolean("fast_transition", true))
                if (game == Games.D4U) {
                    val ca = context.getExternalFilesDir(null)?.let { File(it, "local-grpc-ca.pem") }
                    if (ca?.isFile == true) {
                        bindings.getMethod("configureGrpcCa", String::class.java).invoke(null, ca.absolutePath)
                    }
                }
                if (titleTap) installFocusHook(current, info)
                host = current
                scheduleMarkHealthy(current)
                enqueueReport(current)
            } catch (error: Throwable) {
                host = null
                runCatching { configure.invoke(null, false, null) }
                    .onFailure { logCleanupFailure("Failed to clear status callback", it) }
                throw error
            }
        } catch (error: Throwable) {
            log(Log.ERROR, TAG, "Could not initialize compatibility", error)
            reportFailure(context, "load_failed")
        }
    }

    private fun reportFailure(context: Context, state: String) {
        val expectedGen = reloadGeneration.get()
        statusWorker.execute {
            if (reloadGeneration.get() != expectedGen) return@execute
            runCatching { report(context, state) }
                .onFailure { logCleanupFailure("Failed to report startup failure", it) }
        }
    }

    private fun enqueueReport(current: Host, markHealthy: Boolean = false) {
        val expectedGen = reloadGeneration.get()
        statusWorker.execute {
            if (reloadGeneration.get() != expectedGen || host !== current) return@execute
            if (markHealthy && current.healthyPending) {
                val saved = runCatching {
                    CrashGuard.markHealthy(current.context, requireNotNull(current.signature), current.resetEpoch)
                }.onFailure { logCleanupFailure("Failed to mark startup healthy", it) }.getOrDefault(false)
                if (saved) {
                    current.healthyPending = false
                } else if (!current.retriedHealthSave) {
                    // 一過性の書き込み失敗だけを救済するため、再試行は一度に限る。
                    current.retriedHealthSave = true
                    main.postDelayed({
                        if (reloadGeneration.get() == expectedGen && host === current) {
                            enqueueReport(current, markHealthy = true)
                        }
                    }, 1_500L)
                }
            }
            if (reloadGeneration.get() != expectedGen || host !== current) return@execute
            runCatching {
                val state = if (current.nativeLoader == null) "disabled"
                    else current.bindings.getMethod("nativeStatus").invoke(null) as? String
                if (current.lastReported != state) {
                    report(current.context, state)
                    current.lastReported = state
                }
            }.onFailure { logCleanupFailure("Failed to report compatibility status", it) }
        }
    }

    private fun scheduleMarkHealthy(current: Host) {
        val expectedGen = reloadGeneration.get()
        val delayMs = computeRemainingHealthyDelayMs(current.healthyDeadlineUptimeMs, SystemClock.uptimeMillis())
        val scheduled = main.postDelayed({
            if (reloadGeneration.get() == expectedGen && host === current && current.healthyPending) {
                enqueueReport(current, markHealthy = true)
            }
        }, delayMs)
        check(scheduled) { "Could not schedule startup health confirmation" }
    }

    private fun installFocusHook(current: Host, info: PackageInfo) {
        installTitleFocus(
            titleTap = current.titleTap,
            lookup = { GameDexResolvers.lookupUnityFocusCached(current.context, info) },
            install = { applyFocusHook(current, it.unityPlayerClass, it.focusMethodName) },
            invalidate = { DexFeatureCache.invalidate(current.context, it) },
            scan = { scanFocus(current, it) },
            warn = { logCleanupFailure("Unity focus hook unavailable", it) },
        )
    }

    private fun scanFocus(current: Host, resolution: DexFeatureCache.Resolution) {
        val expectedGen = reloadGeneration.get()
        val isCurrent = { reloadGeneration.get() == expectedGen && !hotReloadGate.isRetired }
        dexWorker.execute {
            val resolved = GameDexResolvers.resolveUnityFocus(current.context, resolution, isCurrent) ?: return@execute
            if (!isCurrent()) return@execute
            main.post {
                if (!isCurrent() || host !== current) return@post
                if (focusHookTarget == (resolved.unityPlayerClass to resolved.focusMethodName)) return@post
                val previousHandle = focusHookHandle
                runCatching {
                    applyFocusHook(current, resolved.unityPlayerClass, resolved.focusMethodName)
                }.onSuccess {
                    runCatching { previousHandle?.unhook() }
                        .onFailure { logCleanupFailure("Failed to unhook previous focus target", it) }
                }.onFailure { error ->
                    logCleanupFailure("Background Unity focus hook failed", error)
                    runCatching { DexFeatureCache.invalidate(current.context, resolution.key) }
                        .onFailure { logCleanupFailure("Failed to invalidate focus cache", it) }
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
            hotReloadGate.addRequiredRetireAction(session.asRetireHandle())
            transaction.addCleanup { session.requestRetire() }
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
        previousSession?.requestRetire()
        runCatching { session.scheduleCallGraph(current.context) }
            .onFailure { logCleanupFailure("Could not schedule focus deoptimization", it) }
    }

    private class Host(
        val context: Context,
        val gameLoader: ClassLoader,
        val nativeLoader: ClassLoader? = null,
        val sekaiBpm: Boolean = false,
        val titleTap: Boolean = false,
        val signature: String? = null,
        val resetEpoch: Long = 0L,
        @Volatile var healthyPending: Boolean = false,
        val healthyDeadlineUptimeMs: Long = 0L,
    ) {
        private val nativeBindings = nativeLoader?.loadClass("net.ryuya_dev.legacygametools.nativebridge.NativeBindings")
        val bindings: Class<*> get() = requireNotNull(nativeBindings)
        var lastReported: String? = null
        var retriedHealthSave = false
    }

    private companion object {
        const val TAG = "LegacyGameTools"
        const val LIBRARY = "liblegacycompat.so"

        fun report(context: Context, state: String?) {
            val extras = Bundle().apply { putString("status", state) }
            checkNotNull(context.contentResolver.call(ConfigProvider.URI, "report", context.packageName, extras))
        }
    }
}
