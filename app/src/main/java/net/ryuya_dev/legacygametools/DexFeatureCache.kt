package net.ryuya_dev.legacygametools

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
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
    const val METHOD_INVALIDATE = "dexkit_cache_invalidate"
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

    /** 起動時に一度だけ取得した APK とキーを解析ワーカーへ渡す。 */
    data class Resolution(val apk: File, val key: String, val feature: String)
    data class CacheLookup(val resolution: Resolution, val entry: CachedEntry?)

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

    internal fun isCurrentKey(key: String): Boolean {
        val prefix = extractPackageFeaturePrefix(key) ?: return false
        return key.startsWith("$prefix$CACHE_SCHEMA_VERSION|${BuildConfig.VERSION_CODE}|")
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
        if (!isCurrentKey(key)) return false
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

    fun lookupCached(context: Context, feature: String, packageInfo: PackageInfo): CacheLookup? {
        val appInfo = context.applicationInfo
        val apk = appInfo.sourceDir?.let(::File)?.takeIf { it.isFile && it.canRead() }
            ?: return null
        val splits = appInfo.splitSourceDirs?.filter { it.isNotBlank() }.orEmpty()
        val key = buildCacheKey(
            packageName = context.packageName,
            feature = feature,
            apkPath = apk.path,
            apkLength = apk.length(),
            apkLastModified = apk.lastModified(),
            hostVersionCode = packageInfo.longVersionCode,
            lastUpdateTime = packageInfo.lastUpdateTime,
            splitSourceDirs = splits,
        )
        val cached = memory[key] ?: readRemote(context, key)?.also { memory[key] = it }
        return CacheLookup(Resolution(apk, key, feature), cached)
    }

    fun invalidate(context: Context, key: String) {
        memory.remove(key)
        context.contentResolver.call(
            ConfigProvider.URI, METHOD_INVALIDATE, context.packageName,
            Bundle().apply { putString(KEY_CACHE_KEY, key) },
        )
    }

    /** 照会済みの未解決項目だけを解析し、終了した世代の結果は破棄する。 */
    fun resolve(
        context: Context,
        resolution: Resolution,
        isCurrent: () -> Boolean,
        scan: (DexKitBridge) -> Map<String, String>?,
    ): Map<String, String>? {
        if (!isCurrent()) return null
        val (apk, key, feature) = resolution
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

        return publish(key, entry, isCurrent) { writeRemote(context, key, entry, isCurrent) }
    }

    internal fun publish(
        key: String,
        entry: CachedEntry,
        isCurrent: () -> Boolean,
        persist: () -> Unit,
    ): Map<String, String>? {
        if (!isCurrent()) return null
        persist()
        if (!isCurrent()) return null
        memory[key] = entry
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

    private fun writeRemote(context: Context, key: String, entry: CachedEntry, isCurrent: () -> Boolean) {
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
                if (!isCurrent()) return@runCatching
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
        }.onFailure { Log.w(TAG, "DEXKIT_CACHE_WRITE_FAILED", it) }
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
    fun invalidateInStore(context: Context, key: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(key).apply()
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
        if (!isCurrentKey(key) || keys.size != values.size) return false
        if (state != STATE_READY && state != STATE_MISSING) return false
        val prefix = extractPackageFeaturePrefix(key) ?: return false
        val existingKeys = prefs.all.keys
        val obsolete = existingKeys.filter { it != key && it.startsWith(prefix) }
        if (key !in existingKeys && existingKeys.size - obsolete.size >= MAX_STORED_ENTRIES) return false
        val edit = prefs.edit()
        obsolete.forEach { edit.remove(it) }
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
