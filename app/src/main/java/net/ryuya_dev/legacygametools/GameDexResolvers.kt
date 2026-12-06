package net.ryuya_dev.legacygametools

import android.content.Context

/**
 * LegacyGameTools の機能別 DexKit リゾルバー群。
 * UnityPlayer のウィンドウフォーカス通知フック対象を APK から動的に解決する。
 */
internal object GameDexResolvers {
    data class UnityFocusBindings(val unityPlayerClass: String, val focusMethodName: String)

    /** 機能: unity_window_focus */
    fun resolveUnityFocus(context: Context): UnityFocusBindings? {
        val raw = DexFeatureCache.resolve(context, "unity_window_focus") { bridge ->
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
