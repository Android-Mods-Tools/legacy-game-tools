package net.ryuya_dev.legacygametools

import android.content.Context
import android.content.pm.PackageInfo

/**
 * LegacyGameTools の機能別 DexKit リゾルバー群。
 * UnityPlayer のウィンドウフォーカス通知フック対象を APK から動的に解決する。
 */
internal object GameDexResolvers {
    private const val FEATURE_UNITY_WINDOW_FOCUS = "unity_window_focus"

    data class UnityFocusBindings(val unityPlayerClass: String, val focusMethodName: String)

    /** キャッシュ照会結果。 */
    internal sealed class CachedFocusResult {
        data class Miss(val resolution: DexFeatureCache.Resolution) : CachedFocusResult()
        data object Missing : CachedFocusResult()
        data class Ready(val bindings: UnityFocusBindings, val key: String) : CachedFocusResult()
    }

    fun lookupUnityFocusCached(context: Context, info: PackageInfo): CachedFocusResult {
        val lookup = DexFeatureCache.lookupCached(context, FEATURE_UNITY_WINDOW_FOCUS, info)
            ?: return CachedFocusResult.Missing
        val entry = lookup.entry ?: return CachedFocusResult.Miss(lookup.resolution)
        if (entry.state != DexFeatureCache.STATE_READY) return CachedFocusResult.Missing
        val playerClass = entry.bindings["class"]
        val method = entry.bindings["method"]
        if (playerClass.isNullOrBlank() || method.isNullOrBlank()) {
            DexFeatureCache.invalidate(context, lookup.resolution.key)
            return CachedFocusResult.Missing
        }
        return CachedFocusResult.Ready(UnityFocusBindings(playerClass, method), lookup.resolution.key)
    }

    fun resolveUnityFocus(
        context: Context,
        resolution: DexFeatureCache.Resolution,
        isCurrent: () -> Boolean,
    ): UnityFocusBindings? {
        val raw = DexFeatureCache.resolve(context, resolution, isCurrent) { bridge ->
            val method = bridge.findMethod {
                searchPackages("com.unity3d.player")
                matcher {
                    name = "windowFocusChanged"
                    paramTypes("boolean")
                    returnType = "void"
                }
            }.singleOrNull() ?: return@resolve null
            mapOf("class" to method.declaredClassName, "method" to method.methodName)
        } ?: return null
        return UnityFocusBindings(
            unityPlayerClass = raw["class"] ?: return null,
            focusMethodName = raw["method"] ?: return null,
        )
    }
}
