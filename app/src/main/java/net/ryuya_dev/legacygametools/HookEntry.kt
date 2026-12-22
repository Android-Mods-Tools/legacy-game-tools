package net.ryuya_dev.legacygametools

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import dalvik.system.PathClassLoader
import dev.ryuya.xposedkit.AutoDeoptSession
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

/** JNI ブリッジを一度だけ起動し、稼働中のネイティブライブラリ上で Java 側のホットリロードを可能にするエントリ。 */
class HookEntry : XposedModule() {
    private var processName: String? = null
    private val firstUnlock = FirstUnlockGate()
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
        if (!param.isFirstPackage || !Games.supported(game) || game != processName) return
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        hook(attach).intercept { chain ->
            val context = chain.args[0] as Context
            if (context.packageName == game && host == null) {
                firstUnlock.run(context) { configureAtStartup(context, param.classLoader) }
            }
            chain.proceed()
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
            // ホットリロード前に遅延タイマーおよび進行中のバックグラウンド DexKit 探索世代を無効化する
            reloadGeneration.incrementAndGet()
            deoptSession?.retire()
            deoptSession = null
            param.setSavedInstanceState(arrayOf(current.context, current.gameLoader,
                current.nativeLoader, current.nativeDigest, current.sekaiBpm))
            main.removeCallbacksAndMessages(null)
            true
        }
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        val state = requireNotNull(param.savedInstanceState as? Array<*>)
        val context = requireNotNull(state.getOrNull(0) as? Context)
        val gameLoader = requireNotNull(state.getOrNull(1) as? ClassLoader)
        val nativeLoader = requireNotNull(state.getOrNull(2) as? ClassLoader)
        val digest = requireNotNull(state.getOrNull(3) as? String)
        val bpm = requireNotNull(state.getOrNull(4) as? Boolean)
        check(context.packageName == param.processName && Games.supported(context.packageName))
        // ネイティブライブラリは独立ローダーにマップされたまま維持される
        check(nativeDigest(moduleApplicationInfo) == digest)
        onModuleLoaded(param)
        val current = Host(context, gameLoader, nativeLoader, digest, bpm)
        host = current
        focusHookTarget = null
        focusHookHandle = null
        deoptSession = null
        check(MainThreadReload.run(main) {
            installFocusHook(current)
            param.oldHookHandles.forEach { it.unhook() }
            report(context, current.bindings.getMethod("nativeStatus").invoke(null) as? String)
            log(Log.INFO, TAG, "ONEUI_MODS_HOT_RELOAD package=${BuildConfig.APPLICATION_ID} " +
                "version=${BuildConfig.VERSION_CODE} pid=${Process.myPid()}")
            true
        }) { "Game main thread was unavailable" }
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
            val current = Host(context, gameLoader, loader, nativeDigest(info), bpm)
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
                // オフ時でもネイティブロードおよび configure(false) の成功後にのみ markHealthy を記録する
                CrashGuard.markHealthy(context, resetEpoch = resetEpoch)
                main.postDelayed({
                    runCatching { report(context, current.bindings.getMethod("nativeStatus").invoke(null) as? String) }
                }, STATUS_REPORT_DELAY_MS)
            } else {
                // UI 向け状態報告は速やかに行い、CrashGuard の正常確定は十分な稼働安定待機後に実行する
                main.postDelayed({
                    runCatching { report(context, current.bindings.getMethod("nativeStatus").invoke(null) as? String) }
                }, STATUS_REPORT_DELAY_MS)
                main.postDelayed({
                    CrashGuard.markHealthy(context, resetEpoch = resetEpoch)
                    runCatching { report(context, current.bindings.getMethod("nativeStatus").invoke(null) as? String) }
                }, HEALTHY_DELAY_MS)
            }
            Log.i(TAG, "$game compatibility=$enabled")
        } catch (error: Throwable) {
            log(Log.ERROR, TAG, "Could not initialize compatibility", error)
            report(context, "load_failed")
        }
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
                        if (reloadGeneration.get() != expectedGen) return@post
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
        val handle = hook(focus).setId("legacy-game-window-focus").intercept { chain ->
            setFocus.invoke(null, chain.args[0] as Boolean)
            chain.proceed()
        }
        focusHookTarget = className to methodName
        focusHookHandle = handle

        deoptSession?.retire()
        val session = AutoDeoptSession(
            module = this,
            loader = current.gameLoader,
            moduleInfo = runCatching { moduleApplicationInfo }.getOrNull(),
            moduleVersion = BuildConfig.VERSION_CODE,
            feature = "unity_focus_${current.context.packageName}",
            logTag = TAG,
        )
        session.record(focus)
        session.deoptimizeClassesSync(unity)
        deoptSession = session
        session.scheduleCallGraph(current.context)
    }

    private class Host(
        val context: Context,
        val gameLoader: ClassLoader,
        val nativeLoader: ClassLoader,
        val nativeDigest: String,
        val sekaiBpm: Boolean,
    ) {
        val bindings: Class<*> = nativeLoader.loadClass("net.ryuya_dev.legacygametools.nativebridge.NativeBindings")
    }

    private companion object {
        const val TAG = "LegacyGameTools"
        const val LIBRARY = "liblegacycompat.so"
        const val STATUS_REPORT_DELAY_MS = 1_500L
        const val HEALTHY_DELAY_MS = 15_000L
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
