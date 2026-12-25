package net.ryuya_dev.legacygametools.nativebridge

/** 専用ローダーから一度だけ読み込み、ゲームの終了まで保持する。 */
object NativeBindings {
    @JvmStatic fun load() { System.loadLibrary("legacycompat") }
    @JvmStatic external fun configure(enabled: Boolean, onTerminal: Runnable?)
    @JvmStatic external fun nativeStatus(): String?
    @JvmStatic external fun configureGrpcCa(path: String?)
    @JvmStatic external fun configureSekaiBpm(allowed: Boolean)
    @JvmStatic external fun configureSekaiLife(enabled: Boolean)
    @JvmStatic external fun configureSekaiFlow(titleTap: Boolean, fastTransition: Boolean)
    @JvmStatic external fun setSekaiFocused(focused: Boolean)
}
