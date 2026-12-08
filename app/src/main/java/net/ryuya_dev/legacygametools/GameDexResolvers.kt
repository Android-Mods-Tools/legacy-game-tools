package net.ryuya_dev.legacygametools

import android.content.Context

/**
 * LegacyGameTools の機能別 DexKit リゾルバー群。
 * UnityPlayer のウィンドウフォーカス通知フック対象を APK から動的に解決する。
 */
internal object GameDexResolvers {
    private const val FEATURE_UNITY_WINDOW_FOCUS = "unity_window_focus"

    data class UnityFocusBindings(val unityPlayerClass: String, val focusMethodName: String)

    /** キャッシュ照会結果。 */
    internal sealed class CachedFocusResult {
        data object Miss : CachedFocusResult()
        data object Missing : CachedFocusResult()
        data class Ready(val bindings: UnityFocusBindings) : CachedFocusResult()
    }

    /** キャッシュからのみ高速に Unity フォーカス通知メソッドを照会する（メインスレッド安全）。 */
    fun lookupUnityFocusCached(context: Context): CachedFocusResult =
        when (val lookup = DexFeatureCache.lookupCached(context, FEATURE_UNITY_WINDOW_FOCUS)) {
            DexFeatureCache.CacheLookup.Miss -> CachedFocusResult.Miss
            DexFeatureCache.CacheLookup.HitMissing -> CachedFocusResult.Missing
            is DexFeatureCache.CacheLookup.HitReady -> {
                val cls = lookup.bindings["class"]
                val method = lookup.bindings["method"]
                if (cls != null && method != null) {
                    CachedFocusResult.Ready(UnityFocusBindings(cls, method))
                } else {
                    CachedFocusResult.Missing
                }
            }
        }

    /** 機能: unity_window_focus（バックグラウンドスレッドからの DexKit 解析・キャッシュ保存用） */
    fun resolveUnityFocus(context: Context): UnityFocusBindings? {
        val raw = DexFeatureCache.resolve(context, FEATURE_UNITY_WINDOW_FOCUS) { bridge ->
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
