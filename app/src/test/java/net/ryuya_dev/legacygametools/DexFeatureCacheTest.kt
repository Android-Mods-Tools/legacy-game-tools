package net.ryuya_dev.legacygametools

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DexFeatureCache のキー構成・複数ゲーム分離・commit 書込・入力検証をテストする。 */
class DexFeatureCacheTest {
    @Test
    fun cacheKeyIncludesSchemaFingerprintSdkHostVersionUpdateTimeAndSplits() {
        val base = DexFeatureCache.buildCacheKey(
            packageName = Games.SEKAI,
            feature = "unity_window_focus",
            apkPath = "/data/app/sekai/base.apk",
            apkLength = 1000L,
            apkLastModified = 2000L,
            hostVersionCode = 200005L,
            lastUpdateTime = 3000L,
            splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk"),
            fingerprint = "fp1",
            sdkInt = 36,
            schemaVersion = 2,
            moduleVersion = 27,
        )
        assertTrue(base.startsWith("${Games.SEKAI}|unity_window_focus|"))
        assertEquals("${Games.SEKAI}|unity_window_focus|", DexFeatureCache.extractPackageFeaturePrefix(base))

        assertNotEquals(
            base,
            DexFeatureCache.buildCacheKey(
                packageName = Games.SEKAI,
                feature = "unity_window_focus",
                apkPath = "/data/app/sekai/base.apk",
                apkLength = 1000L,
                apkLastModified = 2000L,
                hostVersionCode = 200006L,
                lastUpdateTime = 3000L,
                splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk"),
                fingerprint = "fp1",
                sdkInt = 36,
                schemaVersion = 2,
                moduleVersion = 27,
            ),
        )
        assertNotEquals(
            base,
            DexFeatureCache.buildCacheKey(
                packageName = Games.SEKAI,
                feature = "unity_window_focus",
                apkPath = "/data/app/sekai/base.apk",
                apkLength = 1000L,
                apkLastModified = 2000L,
                hostVersionCode = 200005L,
                lastUpdateTime = 4000L,
                splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk"),
                fingerprint = "fp1",
                sdkInt = 36,
                schemaVersion = 2,
                moduleVersion = 27,
            ),
        )
        assertNotEquals(
            base,
            DexFeatureCache.buildCacheKey(
                packageName = Games.SEKAI,
                feature = "unity_window_focus",
                apkPath = "/data/app/sekai/base.apk",
                apkLength = 1000L,
                apkLastModified = 2000L,
                hostVersionCode = 200005L,
                lastUpdateTime = 3000L,
                splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk", "/data/app/sekai/split_assets.apk"),
                fingerprint = "fp1",
                sdkInt = 36,
                schemaVersion = 2,
                moduleVersion = 27,
            ),
        )
        assertNotEquals(
            base,
            DexFeatureCache.buildCacheKey(
                packageName = Games.SEKAI,
                feature = "unity_window_focus",
                apkPath = "/data/app/sekai/base.apk",
                apkLength = 1000L,
                apkLastModified = 2000L,
                hostVersionCode = 200005L,
                lastUpdateTime = 3000L,
                splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk"),
                fingerprint = "fp2",
                sdkInt = 36,
                schemaVersion = 2,
                moduleVersion = 27,
            ),
        )
        assertNotEquals(
            base,
            DexFeatureCache.buildCacheKey(
                packageName = Games.SEKAI,
                feature = "unity_window_focus",
                apkPath = "/data/app/sekai/base.apk",
                apkLength = 1000L,
                apkLastModified = 2000L,
                hostVersionCode = 200005L,
                lastUpdateTime = 3000L,
                splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk"),
                fingerprint = "fp1",
                sdkInt = 37,
                schemaVersion = 2,
                moduleVersion = 27,
            ),
        )
        assertNotEquals(
            base,
            DexFeatureCache.buildCacheKey(
                packageName = Games.SEKAI,
                feature = "unity_window_focus",
                apkPath = "/data/app/sekai/base.apk",
                apkLength = 1000L,
                apkLastModified = 2000L,
                hostVersionCode = 200005L,
                lastUpdateTime = 3000L,
                splitSourceDirs = listOf("/data/app/sekai/split_arm64.apk"),
                fingerprint = "fp1",
                sdkInt = 36,
                schemaVersion = 3,
                moduleVersion = 27,
            ),
        )
    }

    @Test
    fun writeToPreferencesIsolatesGamesByPackageAndFeatureAndUsesCommit() {
        val prefs = FakeSharedPreferences()
        val sekaiOld = "${Games.SEKAI}|unity_window_focus|2|${BuildConfig.VERSION_CODE}|fp0|36|200005|1|/a|10|1|"
        val sekaiNew = "${Games.SEKAI}|unity_window_focus|2|${BuildConfig.VERSION_CODE}|fp1|36|200005|1|/a|10|1|"
        val d4uKey = "${Games.D4U}|unity_window_focus|2|${BuildConfig.VERSION_CODE}|fp1|36|100|1|/b|20|1|"

        assertTrue(
            DexFeatureCache.writeToPreferences(
                prefs,
                sekaiOld,
                DexFeatureCache.STATE_READY,
                listOf("class", "method"),
                listOf("com.unity3d.player.UnityPlayer", "windowFocusChanged"),
            ),
        )
        assertTrue(
            DexFeatureCache.writeToPreferences(
                prefs,
                d4uKey,
                DexFeatureCache.STATE_READY,
                listOf("class", "method"),
                listOf("com.unity3d.player.UnityPlayer", "windowFocusChanged"),
            ),
        )
        // Sekai の新キーを書き込むと Sekai の旧キーのみ削除され、D4U のキャッシュは維持される
        assertTrue(
            DexFeatureCache.writeToPreferences(
                prefs,
                sekaiNew,
                DexFeatureCache.STATE_READY,
                listOf("class", "method"),
                listOf("com.unity3d.player.UnityPlayer", "windowFocusChanged"),
            ),
        )

        assertNull(prefs.getString(sekaiOld, null))
        assertNotNull(prefs.getString(sekaiNew, null))
        assertNotNull(prefs.getString(d4uKey, null))
        assertEquals(3, prefs.commitCount)
        assertEquals(0, prefs.applyCount)
    }

    @Test
    fun configProviderWriteValidationRejectsInvalidStateOversizedArraysAndCrossGameKeys() {
        val validKey = "${Games.SEKAI}|unity_window_focus|2|${BuildConfig.VERSION_CODE}|fp1|36|200005|1|/a|10|1|"
        assertTrue(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.SEKAI,
                key = validKey,
                state = DexFeatureCache.STATE_READY,
                keys = listOf("class", "method"),
                values = listOf("com.unity3d.player.UnityPlayer", "windowFocusChanged"),
            ),
        )
        assertTrue(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.SEKAI,
                key = validKey,
                state = DexFeatureCache.STATE_MISSING,
                keys = emptyList(),
                values = emptyList(),
            ),
        )

        // 不正な state を拒否
        assertFalse(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.SEKAI,
                key = validKey,
                state = "injected_state",
                keys = emptyList(),
                values = emptyList(),
            ),
        )
        // STATE_MISSING にバインディングが含まれる場合は拒否
        assertFalse(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.SEKAI,
                key = validKey,
                state = DexFeatureCache.STATE_MISSING,
                keys = listOf("k"),
                values = listOf("v"),
            ),
        )
        // 配列サイズ上限超過を拒否
        val tooManyKeys = (1..(DexFeatureCache.MAX_BINDINGS_PER_ENTRY + 1)).map { "k$it" }
        val tooManyValues = (1..(DexFeatureCache.MAX_BINDINGS_PER_ENTRY + 1)).map { "v$it" }
        assertFalse(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.SEKAI,
                key = validKey,
                state = DexFeatureCache.STATE_READY,
                keys = tooManyKeys,
                values = tooManyValues,
            ),
        )
        // 他ゲーム宛てキーへの書込を拒否
        assertFalse(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.D4U,
                key = validKey,
                state = DexFeatureCache.STATE_READY,
                keys = listOf("class"),
                values = listOf("X"),
            ),
        )
        // 値への改行インジェクションを拒否
        assertFalse(
            DexFeatureCache.isValidWritePayload(
                callerPackage = Games.SEKAI,
                key = validKey,
                state = DexFeatureCache.STATE_READY,
                keys = listOf("class"),
                values = listOf("com.unity3d.player.UnityPlayer\nforged=1"),
            ),
        )
        // 読込キーも呼び出し元ゲーム一致を検証
        assertTrue(DexFeatureCache.isValidReadKey(Games.SEKAI, validKey))
        assertFalse(DexFeatureCache.isValidReadKey(Games.D4U, validKey))
    }

    @Test
    fun staleWorkerCannotReplaceOrEvictCurrentEntry() {
        val prefs = FakeSharedPreferences()
        val prefix = "${Games.SEKAI}|unity_window_focus|2|"
        val current = "$prefix${BuildConfig.VERSION_CODE}|fp|36|200005|1|/a|10|1|"
        val stale = "$prefix${BuildConfig.VERSION_CODE - 1}|fp|36|200005|1|/a|10|1|"
        val state = DexFeatureCache.STATE_READY
        val keys = listOf("class")
        assertTrue(DexFeatureCache.writeToPreferences(prefs, current, state, keys, listOf("Current")))
        assertFalse(DexFeatureCache.isValidWritePayload(Games.SEKAI, stale, state, keys, listOf("Stale")))
        assertFalse(DexFeatureCache.writeToPreferences(prefs, stale, state, keys, listOf("Stale")))
        assertEquals("ready\nclass=Current", prefs.getString(current, null))
        assertFalse(prefs.contains(stale))
        assertEquals(1, prefs.commitCount)

        val entry = DexFeatureCache.CachedEntry(state, mapOf("class" to "Stale"))
        var writes = 0
        assertNull(DexFeatureCache.publish(current, entry, { false }) { writes++ })
        assertEquals(0, writes)
        var active = true
        assertNull(DexFeatureCache.publish(current, entry, { active }) { active = false })
    }

    /** SharedPreferences の commit() / apply() 呼び出し回数を検証するテスト用フェイク実装。 */
    private class FakeSharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()
        var commitCount = 0
        var applyCount = 0

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private val removals = LinkedHashSet<String>()
            private var cleared = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
            override fun clear() = apply { cleared = true }

            private fun flush() {
                if (cleared) data.clear()
                removals.forEach { data.remove(it) }
                data.putAll(pending)
            }

            override fun commit(): Boolean {
                commitCount++
                flush()
                return true
            }

            override fun apply() {
                applyCount++
                flush()
            }
        }
    }
}
