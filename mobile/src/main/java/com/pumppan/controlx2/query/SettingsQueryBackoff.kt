package com.pumppan.controlx2.query

import java.util.concurrent.ConcurrentHashMap

/**
 * 设置页查询的「变化驱动退避」。
 *
 * 只作用于三个慢变配置域：[QueryDomainRequests.PROFILE]、
 * [QueryDomainRequests.PUMP_GLOBALS]、[QueryDomainRequests.CONTROL_IQ_SETTINGS]。
 *
 * 语义：
 * - 刚启动 / 刚进页面：按 [BASE_INTERVAL_MS] 查，先把首帧和用户可见状态拿准；
 * - 连续 [STABLE_OBSERVATIONS_BEFORE_BACKOFF] 次回包签名完全相同：退到
 *   [MAX_INTERVAL_MS]；
 * - 任何一次签名变化：立刻回到基准周期；
 * - 进程重启：本对象随进程重建，计数归零，重新从基准开始；
 * - 页面重新可见 / 用户主动 kick：[reset] 该域，重新给几拍快查。
 *
 * 这里先不把参数写进 query-policy：用户已明确「调度时间可以以后确定」。
 * 等节拍定稿后，再把三个常量迁到 `base.json` 的 default.adaptive 段。
 */
object SettingsQueryBackoff {

    /** 活跃期的基准周期：先按 60 秒把值读稳。 */
    const val BASE_INTERVAL_MS = 60_000L

    /** 值长期不变后的上限：15 分钟。 */
    const val MAX_INTERVAL_MS = 900_000L

    /**
     * 连续多少次「相同签名」后退到上限。
     *
     * 首次回包只建立基线，不计数；再连续 2 次不变即退避。
     * 也就是启动/进页后大约 3 次读取（约 2 分钟）进入 15 分钟档。
     */
    const val STABLE_OBSERVATIONS_BEFORE_BACKOFF = 2

    private val adaptiveDomains = setOf(
        QueryDomainRequests.PROFILE,
        QueryDomainRequests.PUMP_GLOBALS,
        QueryDomainRequests.CONTROL_IQ_SETTINGS,
    )

    /**
     * 同一域两次「计入稳定」的最小间隔。
     *
     * 一个 PROFILE 刷新轮会连续回多条 IDPSegment/Settings；如果不做时间闸，
     * 一轮就会被记成好几次「没变」，过早退到 15 分钟。基准周期是 60s，
     * 30s 足够把同一轮的多条回包收在一起。
     */
    private const val MIN_OBSERVE_GAP_MS = 30_000L

    private val lastSignature = ConcurrentHashMap<String, String>()
    private val lastObservedAt = ConcurrentHashMap<String, Long>()
    private val stableObservations = ConcurrentHashMap<String, Int>()

    /** 是否由本对象接管该域的周期。 */
    fun appliesTo(domain: String): Boolean = domain in adaptiveDomains

    /**
     * 记录一次回包签名。
     *
     * 只在数据完整时调用：Profile 要 `isComplete`，CIQ 要 info + sleep 两份都到齐。
     * 传 null / 空串表示「这次还不完整」，既不建立也不推进基线。
     */
    fun observe(domain: String, signature: String?, nowMillis: Long = System.currentTimeMillis()) {
        if (domain !in adaptiveDomains || signature.isNullOrBlank()) return

        val previous = lastSignature[domain]
        if (previous != signature) {
            // 首次建立基线，或值真的变了：都从 0 重新计。
            lastSignature[domain] = signature
            stableObservations[domain] = 0
            lastObservedAt[domain] = nowMillis
            return
        }

        val lastAt = lastObservedAt[domain] ?: 0L
        if (nowMillis - lastAt < MIN_OBSERVE_GAP_MS) return
        lastObservedAt[domain] = nowMillis
        stableObservations[domain] = (stableObservations[domain] ?: 0) + 1
    }

    /**
     * 当前该域应使用的周期。
     *
     * 非自适应域原样返回 [defaultIntervalMs]。
     */
    fun intervalFor(domain: String, defaultIntervalMs: Long): Long {
        if (domain !in adaptiveDomains) return defaultIntervalMs
        val stable = stableObservations[domain] ?: 0
        return if (stable >= STABLE_OBSERVATIONS_BEFORE_BACKOFF) {
            MAX_INTERVAL_MS
        } else {
            BASE_INTERVAL_MS
        }
    }

    /** 页面重新可见 / 主动 kick / 用户改过设置后，重新给几拍快查。 */
    fun reset(domain: String) {
        if (domain !in adaptiveDomains) return
        stableObservations.remove(domain)
        lastObservedAt.remove(domain)
        // 连签名一起清掉：重新进页面后的第一次回包只建立新基线，
        // 不能拿上次会话的签名直接算一次「没变」。
        lastSignature.remove(domain)
    }

    /** 仅供测试与进程内整体重置。 */
    fun resetAll() {
        lastSignature.clear()
        lastObservedAt.clear()
        stableObservations.clear()
    }
}
