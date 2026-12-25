package net.ryuya_dev.legacygametools

import net.ryuya_dev.legacygametools.GameDexResolvers.CachedFocusResult
import net.ryuya_dev.legacygametools.GameDexResolvers.UnityFocusBindings

internal const val HEALTHY_DELAY_MS = 15_000L
internal const val UPTIME_STATE = "uptime-v1"

internal data class HealthyReloadMeta(
    val resetEpoch: Long,
    val healthyPending: Boolean,
    val healthyDeadlineUptimeMs: Long,
)

internal fun computeRemainingHealthyDelayMs(deadlineUptimeMs: Long, nowUptimeMs: Long): Long =
    (deadlineUptimeMs - nowUptimeMs).coerceIn(0L, HEALTHY_DELAY_MS)

internal fun parseHealthyReloadMeta(state: Array<*>, nowUptimeMs: Long): HealthyReloadMeta {
    val resetEpoch = state.getOrNull(5) as? Long ?: 0L
    val pending = state.getOrNull(6) as? Boolean ?: true
    // 旧版の期限にはスリープ時間が含まれるため、未確定の場合だけ待機をやり直す。
    val deadline = when {
        !pending -> 0L
        state.getOrNull(3) == UPTIME_STATE -> state.getOrNull(7) as? Long
        else -> null
    }
    return HealthyReloadMeta(resetEpoch, pending, deadline ?: (nowUptimeMs + HEALTHY_DELAY_MS))
}

internal fun canHotReload(nativeLoader: ClassLoader?): Boolean = nativeLoader == null

private val defaultFocus = UnityFocusBindings("com.unity3d.player.UnityPlayer", "windowFocusChanged")

/** フォーカス通知だけの失敗で他の機能の初期化を止めない。 */
internal fun installTitleFocus(
    titleTap: Boolean,
    lookup: () -> CachedFocusResult,
    install: (UnityFocusBindings) -> Unit,
    invalidate: (String) -> Unit,
    scan: (DexFeatureCache.Resolution) -> Unit,
    warn: (Throwable) -> Unit,
) {
    if (!titleTap) return
    val cached = runCatching(lookup).onFailure(warn).getOrNull()
    if (cached is CachedFocusResult.Ready) {
        if (runCatching { install(cached.bindings) }.onFailure(warn).isSuccess) return
        runCatching { invalidate(cached.key) }.onFailure(warn)
    }
    runCatching { install(defaultFocus) }.onFailure(warn)
    if (cached is CachedFocusResult.Miss) runCatching { scan(cached.resolution) }.onFailure(warn)
}
