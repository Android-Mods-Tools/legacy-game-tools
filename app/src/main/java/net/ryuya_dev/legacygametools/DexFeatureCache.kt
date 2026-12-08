package net.ryuya_dev.legacygametools

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.luckypray.dexkit.DexKitBridge

/**
 * ゲームプロセス内で機能別の DexKit 解析結果を永続キャッシュするヘルパー。
 * APK・分割 APK・OS・ホスト版・モジュール versionCode の世代キーが一致すれば
 * libdexkit.so をロードせずキャッシュから高速復元する。
 */
internal object DexFeatureCache {
    private const val TAG = "LegacyGameTools"
    const val METHOD_READ = "dexkit_cache_read"
    const val METHOD_WRITE = "dexkit_cache_write"
    const val KEY_CACHE_KEY = "dexkit_cache_key"
    const val KEY_HIT = "dexkit_hit"
    const val KEY_STATE = "dexkit_state"
    const val KEY_KEYS = "dexkit_keys"
    const val KEY_VALUES = "dexkit_values"

    internal const val STATE_READY = "ready"
    internal const val STATE_MISSING = "missing"
    internal const val CACHE_SCHEMA_VERSION = 2
    private const val PREFS_NAME = "dexkit_feature_cache"
    private const val MAX_STORED_ENTRIES = 32
    internal const val MAX_CACHE_KEY_LENGTH = 2048
    internal const val MAX_BINDINGS_PER_ENTRY = 32
    internal const val MAX_BINDING_KEY_LENGTH = 128
    internal const val MAX_BINDING_VALUE_LENGTH = 512

    internal data class CachedEntry(val state: String, val bindings: Map<String, String>)

    /** キャッシュ照会結果（未ヒット / 解決済みヒット / 未検出ヒットを区別する）。 */
    internal sealed class CacheLookup {
        data object Miss : CacheLookup()
        data class HitReady(val bindings: Map<String, String>) : CacheLookup()
        data object HitMissing : CacheLookup()
    }

    private val memory = ConcurrentHashMap<String, CachedEntry>()
    @Volatile private var moduleInfo: ApplicationInfo? = null
    @Volatile private var nativeLoaded = false

    /** モジュール APK 情報を登録し、対象ゲームプロセス内から libdexkit.so をロード可能にする。 */
    fun configureModule(info: ApplicationInfo) {
        moduleInfo = info
    }

    private fun resolveActiveModuleInfo(context: Context?): ApplicationInfo? {
        val cached = moduleInfo
        if (cached != null) {
            val nativeOk = cached.nativeLibraryDir?.let { File(it, "libdexkit.so").isFile } == true
            val apkOk = cached.sourceDir?.let { File(it).isFile } == true
            if (nativeOk || apkOk) return cached
        }
        val refreshed = runCatching {
            context?.packageManager?.getApplicationInfo(BuildConfig.APPLICATION_ID, 0)
        }.getOrNull()
        if (refreshed != null) {
            moduleInfo = refreshed
            return refreshed
        }
        return cached
    }

    @Synchronized
    private fun loadNative(context: Context?) {
        if (nativeLoaded) return
        val info = resolveActiveModuleInfo(context)
        if (info == null) {
            System.loadLibrary("dexkit")
        } else {
            val extracted = File(info.nativeLibraryDir, "libdexkit.so")
            if (extracted.isFile) {
                System.load(extracted.absolutePath)
            } else {
                val abis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
                val entry = ZipFile(info.sourceDir).use { zip ->
                    abis.map { "lib/$it/libdexkit.so" }.firstOrNull { name ->
                        zip.getEntry(name)?.method == ZipEntry.STORED
                    }
                }
                if (entry != null) System.load("${info.sourceDir}!/$entry")
                else System.loadLibrary("dexkit")
            }
        }
        nativeLoaded = true
    }

    /** 分割 APK パス群からサイズ・更新時刻を含む正規化シグネチャを構築する。 */
    internal fun buildSplitSignature(splitSourceDirs: List<String>): String =
        splitSourceDirs
            .filter { it.isNotBlank() }
            .sorted()
            .joinToString(",") { path ->
                val split = File(path)
                if (split.isFile) "$path:${split.length()}:${split.lastModified()}" else path
            }

    /**
     * ゲーム・機能ごとのキャッシュキーを構築する。
     * 先頭を `$packageName|$feature|` に統一し、複数ゲーム間での旧キャッシュ削除競合を防ぐ。
     */
    internal fun buildCacheKey(
        packageName: String,
        feature: String,
        apkPath: String,
        apkLength: Long,
        apkLastModified: Long,
        hostVersionCode: Long,
        lastUpdateTime: Long,
        splitSourceDirs: List<String> = emptyList(),
        fingerprint: String = safeFingerprint(),
        sdkInt: Int = safeSdkInt(),
        schemaVersion: Int = CACHE_SCHEMA_VERSION,
        moduleVersion: Int = BuildConfig.VERSION_CODE,
    ): String {
        val splitSig = buildSplitSignature(splitSourceDirs)
        return "$packageName|$feature|$schemaVersion|$moduleVersion|$fingerprint|$sdkInt|$hostVersionCode|$lastUpdateTime|$apkPath|$apkLength|$apkLastModified|$splitSig"
    }

    /** `$packageName|$feature|` プレフィックスを抽出する（形式不正時は null）。 */
    internal fun extractPackageFeaturePrefix(key: String): String? {
        val first = key.indexOf('|')
        if (first <= 0) return null
        val second = key.indexOf('|', first + 1)
        if (second <= first + 1) return null
        return key.substring(0, second + 1)
    }

    /** ConfigProvider の METHOD_WRITE 入力を検証し、不正な state・サイズ超過・他ゲーム汚染を防ぐ。 */
    internal fun isValidWritePayload(
        callerPackage: String,
        key: String,
        state: String,
        keys: List<String>,
        values: List<String>,
    ): Boolean {
        if (callerPackage.isBlank()) return false
        if (key.isEmpty() || key.length > MAX_CACHE_KEY_LENGTH) return false
        if (key.contains('\n') || key.contains('\r')) return false
        if (!key.startsWith("$callerPackage|")) return false
        if (extractPackageFeaturePrefix(key) == null) return false
        if (state != STATE_READY && state != STATE_MISSING) return false
        if (keys.size != values.size || keys.size > MAX_BINDINGS_PER_ENTRY) return false
        if (state == STATE_MISSING && keys.isNotEmpty()) return false
        for (i in keys.indices) {
            val k = keys[i]
            val v = values[i]
            if (k.isEmpty() || k.length > MAX_BINDING_KEY_LENGTH) return false
            if (k.contains('=') || k.contains('\n') || k.contains('\r')) return false
            if (v.length > MAX_BINDING_VALUE_LENGTH) return false
            if (v.contains('\n') || v.contains('\r')) return false
        }
        return true
    }

    /** ConfigProvider の METHOD_READ 用キーが呼び出し元ゲームに属する妥当なキーか検証する。 */
    internal fun isValidReadKey(callerPackage: String, key: String): Boolean {
        if (callerPackage.isBlank()) return false
        if (key.isEmpty() || key.length > MAX_CACHE_KEY_LENGTH) return false
        if (key.contains('\n') || key.contains('\r')) return false
        return key.startsWith("$callerPackage|") && extractPackageFeaturePrefix(key) != null
    }

    private fun buildContextCacheKey(context: Context, feature: String): Pair<File, String>? {
        val appInfo = context.applicationInfo
        val apk = appInfo.sourceDir?.let(::File)?.takeIf { it.isFile && it.canRead() }
            ?: return null
        val pkgInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val hostVersionCode = pkgInfo?.longVersionCode ?: 0L
        val lastUpdateTime = pkgInfo?.lastUpdateTime ?: 0L
        val splits = appInfo.splitSourceDirs?.filter { it.isNotBlank() }.orEmpty()
        val key = buildCacheKey(
            packageName = context.packageName,
            feature = feature,
            apkPath = apk.path,
            apkLength = apk.length(),
            apkLastModified = apk.lastModified(),
            hostVersionCode = hostVersionCode,
            lastUpdateTime = lastUpdateTime,
            splitSourceDirs = splits,
        )
        return apk to key
    }

    /**
     * キャッシュからのみ高速に機能解決結果を照会する（DexKit のネイティブロードや DEX 走査は行わない）。
     * メインスレッドをブロックせずに起動時キャッシュヒット判定を行うために使用する。
     */
    fun lookupCached(context: Context, feature: String): CacheLookup {
        val (_, key) = buildContextCacheKey(context, feature) ?: return CacheLookup.Miss
        memory[key]?.let { cached ->
            return if (cached.state == STATE_READY) CacheLookup.HitReady(cached.bindings)
            else CacheLookup.HitMissing
        }
        readRemote(context, key)?.let { persisted ->
            memory[key] = persisted
            return if (persisted.state == STATE_READY) CacheLookup.HitReady(persisted.bindings)
            else CacheLookup.HitMissing
        }
        return CacheLookup.Miss
    }

    /** 機能単位で DexKit 解析を実行または ConfigProvider 永続キャッシュから復元する（バックグラウンド実行前提）。 */
    fun resolve(
        context: Context,
        feature: String,
        scan: (DexKitBridge) -> Map<String, String>?,
    ): Map<String, String>? {
        val (apk, key) = buildContextCacheKey(context, feature) ?: return null

        memory[key]?.let { cached ->
            return cached.bindings.takeIf { cached.state == STATE_READY }
        }
        readRemote(context, key)?.let { persisted ->
            memory[key] = persisted
            return persisted.bindings.takeIf { persisted.state == STATE_READY }
        }

        val entry = runCatching {
            loadNative(context)
            val found = DexKitBridge.create(apk.path).use { bridge ->
                bridge.setThreadNum(2)
                scan(bridge)
            }
            if (found != null && found.isNotEmpty()) {
                Log.i(TAG, "DEXKIT_RESOLVED feature=$feature bindings=${found.size}")
                CachedEntry(STATE_READY, found)
            } else {
                Log.w(TAG, "DEXKIT_UNMATCHED feature=$feature apk=${apk.name}")
                CachedEntry(STATE_MISSING, emptyMap())
            }
        }.onFailure { error ->
            Log.w(TAG, "DEXKIT_FAILED feature=$feature ${error.javaClass.simpleName}: ${error.message}")
        }.getOrNull() ?: return null

        memory[key] = entry
        writeRemote(context, key, entry)
        return entry.bindings.takeIf { entry.state == STATE_READY }
    }

    private fun readRemote(context: Context, key: String): CachedEntry? {
        val reply = runCatching {
            val client = context.contentResolver.acquireUnstableContentProviderClient(ConfigProvider.URI)
                ?: return@runCatching null
            try {
                client.call(
                    METHOD_READ,
                    context.packageName,
                    Bundle().apply { putString(KEY_CACHE_KEY, key) },
                )
            } finally {
                client.close()
            }
        }.getOrNull() ?: return null
        if (!reply.getBoolean(KEY_HIT, false)) return null
        val state = reply.getString(KEY_STATE) ?: return null
        val keys = reply.getStringArrayList(KEY_KEYS).orEmpty()
        val values = reply.getStringArrayList(KEY_VALUES).orEmpty()
        if (keys.size != values.size) return null
        val map = LinkedHashMap<String, String>(keys.size)
        for (i in keys.indices) map[keys[i]] = values[i]
        return CachedEntry(state, map)
    }

    private fun writeRemote(context: Context, key: String, entry: CachedEntry) {
        runCatching {
            val client = context.contentResolver.acquireUnstableContentProviderClient(ConfigProvider.URI)
                ?: return@runCatching
            try {
                val keys = ArrayList<String>(entry.bindings.size)
                val values = ArrayList<String>(entry.bindings.size)
                for ((k, v) in entry.bindings) {
                    keys.add(k)
                    values.add(v)
                }
                client.call(
                    METHOD_WRITE,
                    context.packageName,
                    Bundle().apply {
                        putString(KEY_CACHE_KEY, key)
                        putString(KEY_STATE, entry.state)
                        putStringArrayList(KEY_KEYS, keys)
                        putStringArrayList(KEY_VALUES, values)
                    },
                )
            } finally {
                client.close()
            }
        }
    }

    @Synchronized
    fun readFromStore(context: Context, key: String): Bundle {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(key, null) ?: return Bundle().apply { putBoolean(KEY_HIT, false) }
        val decoded = decode(raw) ?: return Bundle().apply { putBoolean(KEY_HIT, false) }
        val keys = ArrayList<String>(decoded.bindings.size)
        val values = ArrayList<String>(decoded.bindings.size)
        for ((k, v) in decoded.bindings) {
            keys.add(k)
            values.add(v)
        }
        return Bundle().apply {
            putBoolean(KEY_HIT, true)
            putString(KEY_STATE, decoded.state)
            putStringArrayList(KEY_KEYS, keys)
            putStringArrayList(KEY_VALUES, values)
        }
    }

    @Synchronized
    fun writeToStore(context: Context, key: String, state: String, keys: List<String>, values: List<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        writeToPreferences(prefs, key, state, keys, values)
    }

    /**
     * `$packageName|$feature|` 単位で旧キャッシュのみを削除し、commit() で同期永続化する。
     * 他ゲームのキャッシュエントリを削除しない。
     */
    internal fun writeToPreferences(
        prefs: SharedPreferences,
        key: String,
        state: String,
        keys: List<String>,
        values: List<String>,
    ): Boolean {
        if (keys.size != values.size) return false
        if (state != STATE_READY && state != STATE_MISSING) return false
        val prefix = extractPackageFeaturePrefix(key) ?: return false
        val edit = prefs.edit()
        for (existing in prefs.all.keys) {
            if (existing != key && existing.startsWith(prefix)) edit.remove(existing)
        }
        if (prefs.all.size >= MAX_STORED_ENTRIES) edit.clear()
        val map = LinkedHashMap<String, String>(keys.size)
        for (i in keys.indices) map[keys[i]] = values[i]
        return edit.putString(key, encode(CachedEntry(state, map))).commit()
    }

    internal fun encode(entry: CachedEntry): String = buildString {
        append(entry.state)
        for ((k, v) in entry.bindings) append('\n').append(k).append('=').append(v)
    }

    internal fun decode(raw: String): CachedEntry? {
        val lines = raw.split('\n')
        val state = lines.firstOrNull()?.takeIf { it == STATE_READY || it == STATE_MISSING } ?: return null
        val bindings = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val sep = line.indexOf('=')
            if (sep <= 0) continue
            bindings[line.substring(0, sep)] = line.substring(sep + 1)
        }
        return CachedEntry(state, bindings)
    }

    private fun safeFingerprint(): String = runCatching { Build.FINGERPRINT }.getOrNull().orEmpty()

    private fun safeSdkInt(): Int = runCatching { Build.VERSION.SDK_INT }.getOrDefault(0)
}
