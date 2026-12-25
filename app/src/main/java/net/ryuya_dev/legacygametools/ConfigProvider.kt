package net.ryuya_dev.legacygametools

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import java.util.Arrays
import kotlin.jvm.JvmField

/** 対象ゲームが自身の設定参照・状態報告・DexKit キャッシュ読み書きを行う ContentProvider。 */
class ConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        return true
    }

    override fun call(method: String, game: String?, extras: Bundle?): Bundle {
        require(Games.supported(game)) { "Unknown game" }
        val targetGame = requireNotNull(game)
        val appContext = requireNotNull(context)
        val callers = appContext.packageManager.getPackagesForUid(Binder.getCallingUid())
        if (callers == null || !Arrays.asList<String?>(*callers).contains(targetGame)) {
            throw SecurityException("Target game required")
        }
        val preferences = appContext.getSharedPreferences("settings", 0)
        if (DexFeatureCache.METHOD_READ == method) {
            val cacheKey = extras?.getString(DexFeatureCache.KEY_CACHE_KEY).orEmpty()
            return if (DexFeatureCache.isValidReadKey(targetGame, cacheKey)) {
                DexFeatureCache.readFromStore(appContext, cacheKey)
            } else {
                Bundle()
            }
        }
        if (DexFeatureCache.METHOD_INVALIDATE == method) {
            val cacheKey = extras?.getString(DexFeatureCache.KEY_CACHE_KEY).orEmpty()
            if (DexFeatureCache.isValidReadKey(targetGame, cacheKey) && DexFeatureCache.isCurrentKey(cacheKey)) {
                DexFeatureCache.invalidateInStore(appContext, cacheKey)
            }
            return Bundle()
        }
        if (DexFeatureCache.METHOD_WRITE == method && extras != null) {
            val cacheKey = extras.getString(DexFeatureCache.KEY_CACHE_KEY).orEmpty()
            val state = extras.getString(DexFeatureCache.KEY_STATE).orEmpty()
            val keys = extras.getStringArrayList(DexFeatureCache.KEY_KEYS).orEmpty()
            val values = extras.getStringArrayList(DexFeatureCache.KEY_VALUES).orEmpty()
            if (DexFeatureCache.isValidWritePayload(targetGame, cacheKey, state, keys, values)) {
                DexFeatureCache.writeToStore(appContext, cacheKey, state, keys, values)
            }
            return Bundle()
        }
        val result = Bundle()
        if ("read" == method) {
            result.putBoolean("enabled", preferences.getBoolean(targetGame, true))
            result.putLong(
                GUARD_RESET_EPOCH,
                preferences.getLong("$targetGame.$GUARD_RESET_EPOCH", 0L),
            )
            result.putBoolean(
                "prevent_life_loss",
                Games.SEKAI == targetGame && preferences.getBoolean("sekai.prevent_life_loss", true),
            )
            result.putBoolean(
                "title_tap",
                Games.SEKAI == targetGame && preferences.getBoolean("sekai.title_tap", true),
            )
            result.putBoolean(
                "fast_transition",
                Games.SEKAI == targetGame && preferences.getBoolean("sekai.fast_transition", true),
            )
        } else if ("report" == method && extras != null) {
            var state = extras.getString("status", "unknown")
            if (
                !Arrays.asList<String?>(
                        "active",
                        "ready",
                        "waiting",
                        "disabled",
                        "crash_guard",
                        "unsupported_engine",
                        "signature_mismatch",
                        "hook_failed",
                        "load_failed",
                    )
                    .contains(state)
            ) {
                state = "unknown"
            }
            preferences
                .edit()
                .putString("$targetGame.status", state)
                .putLong("$targetGame.updated", System.currentTimeMillis())
                .apply()
        } else {
            throw IllegalArgumentException("Unknown operation")
        }
        return result
    }

    override fun query(
        uri: Uri,
        projection: Array<String?>?,
        selection: String?,
        args: Array<String?>?,
        sort: String?,
    ): Cursor? {
        return null
    }

    override fun getType(uri: Uri): String? {
        return null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        throw UnsupportedOperationException()
    }

    override fun delete(uri: Uri, selection: String?, args: Array<String?>?): Int {
        throw UnsupportedOperationException()
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        args: Array<String?>?,
    ): Int {
        throw UnsupportedOperationException()
    }

    companion object {
        const val AUTHORITY: String = "net.ryuya_dev.legacygametools.config"
        const val GUARD_RESET_EPOCH: String = "guard_reset_epoch"
        @JvmField val URI: Uri = Uri.parse("content://" + AUTHORITY)
    }
}
