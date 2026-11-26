package com.pumppan.controlx2.query

import java.util.concurrent.ConcurrentHashMap

/**
 * 设置页查询的「变化驱动退避」。
 *
 * 只作用于三个慢变配置域：[QueryDomainRequests.PROFILE]、
 * [QueryDomainRequests.PUMP_GLOBALS]、[QueryDomainRequests.CONTROL_IQ_SETTINGS]。
 *
 * 语义：
 * - 刚启动 / 刚进页面：按 `adaptive.baseIntervalMs` 查，先把首帧和用户可见状态拿准；
 * - 连续 `adaptive.stableObservations` 次回包签名完全相同：退到
 *   `adaptive.maxIntervalMs`；
 * - 任何一次签名变化：立刻回到基准周期；
 * - 进程重启：本对象随进程重建，计数归零，重新从基准开始；
 * - 页面重新可见 / 用户主动 kick：[reset] 该域，重新给几拍快查。
 *
 * 参数已外置到 `query-policy/base.json` 的 `adaptive` 段，业务层不再写死字面量。
 */
object SettingsQueryBackoff {
    private val adaptiveDomains = setOf(
        QueryDomainRequests.PROFILE,
        QueryDomainRequests.PUMP_GLOBALS,
        QueryDomainRequests.CONTROL_IQ_SETTINGS,
    )

    /**
     * 同一域两次「计入稳定」的最小间隔（来自策略 `adaptive.minObserveGapMs`）。
     *
     * 一个 PROFILE 刷新轮会连续回多条 IDPSegment/Settings；如果不做时间闸，
     * 一轮就会被记成好几次「没变」，过早退到上限。
     */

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
        val minGap = QueryPolicyLoader.current().adaptive.minObserveGapMs
        if (nowMillis - lastAt < minGap) return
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
        val adaptive = QueryPolicyLoader.current().adaptive
        val stable = stableObservations[domain] ?: 0
        return if (stable >= adaptive.stableObservations) {
            adaptive.maxIntervalMs
        } else {
            adaptive.baseIntervalMs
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
