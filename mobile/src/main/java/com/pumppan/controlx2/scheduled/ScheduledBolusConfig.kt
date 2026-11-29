package com.pumppan.controlx2.scheduled

import android.content.Context
import com.pumppan.controlx2.PumppanPrefs
import org.json.JSONObject

/**
 * 定时大剂量的全部数值参数（设计 `定时大剂量-设计.md` §3 / §3.1）。
 *
 * 优先级：**用户覆盖（prefs） > JSON 默认（`assets/pump-capabilities.json` 的 `limits`） > 代码兜底**。
 * 读取点只有一个：链启动时取一次快照，链内不再改，避免半途参数漂移。
 */
data class ScheduledBolusConfig(
    /** 链最多笔数（R3）；不含预约池。 */
    val maxChainCount: Int = DEFAULT_MAX_CHAIN_COUNT,
    /** 预约池模板上限（R3/R21）。 */
    val maxPresetCount: Int = DEFAULT_MAX_PRESET_COUNT,
    /** 链运行中连续断连超过该值即整链作废（R22）。 */
    val linkLossAbortMs: Long = DEFAULT_LINK_LOSS_ABORT_MS,
    /** T−N 提前通知（R5/R12），只发通知、不弹框。 */
    val advanceNoticeMs: Long = DEFAULT_ADVANCE_NOTICE_MS,
    /** 提前量上限（R5）：大于该值不接受。 */
    val advanceNoticeMaxMs: Long = DEFAULT_ADVANCE_NOTICE_MAX_MS,
    /** 血糖读数年龄标注阈值；**纯提示**，不参与任何判定（§5.3）。 */
    val maxBgAgeMs: Long = DEFAULT_MAX_BG_AGE_MS,
    /** 到点后仍未二次确认的放弃时限（R13）；超时即整链作废。 */
    val confirmTimeoutMs: Long = DEFAULT_CONFIRM_TIMEOUT_MS,
    /** 到点后等待重连/开始证据的宽限；宽限内不判死，宽限结束仍无证据才撤销本笔。 */
    val reconnectGraceMs: Long = DEFAULT_RECONNECT_GRACE_MS,
    /**
     * 相邻两笔的最小间隔（从上一笔**开始证据**算起）。防止把两笔排得太近。
     * 初始值 5 分钟，属待实测校准的可配项。
     */
    val minLinkIntervalMs: Long = DEFAULT_MIN_LINK_INTERVAL_MS,
    /** 相邻两笔的最大间隔；默认 24 小时，避免误填出跨天链路。 */
    val maxLinkIntervalMs: Long = DEFAULT_MAX_LINK_INTERVAL_MS,
    /**
     * 链的**最少**笔数（含首笔）。默认 2：单笔请直接用普通大剂量，
     * 定时功能存在的意义是「第二笔起」。
     */
    val minChainLinks: Int = DEFAULT_MIN_CHAIN_LINKS,
    /** 执行前置检查的「链路新鲜度」容忍度：最近一条成功报文不得超过该年龄。 */
    val preflightLinkFreshMs: Long = DEFAULT_PREFLIGHT_LINK_FRESH_MS,
    /**
     * 用户点「执行」后，首笔等待链路就绪的最长时间。用户 2026-11-22 口径：
     * 首笔是点击触发，人就在手机旁，最多等 1 分钟；超时判负，不补发。
     * 后续第 2/3 笔不走这个等待，沿用 [reconnectGraceMs]（默认 3 分钟，
     * 相对 5 分钟链间隔留 2 分钟余量）。
     */
    val firstSendLinkWaitMs: Long = DEFAULT_FIRST_SEND_LINK_WAIT_MS,
    /** 首笔等待链路时的轮询间隔。 */
    val linkWaitPollMs: Long = DEFAULT_LINK_WAIT_POLL_MS,
    /** 后续笔提醒的默认相对偏移（从该笔开始证据起算）。 */
    val reminderDefaultOffsetMs: Long = DEFAULT_REMINDER_OFFSET_MS,
    /** 后续笔提醒相对偏移下限；不能为 0 或负数。 */
    val reminderMinOffsetMs: Long = DEFAULT_REMINDER_MIN_OFFSET_MS,
    /** 后续笔提醒相对偏移上限。 */
    val reminderMaxOffsetMs: Long = DEFAULT_REMINDER_MAX_OFFSET_MS,
    /** 提醒通知响过后自动清除的存活时间。 */
    val reminderTtlMs: Long = DEFAULT_REMINDER_TTL_MS,
) {
    /** 夹取到合法区间：提前量 0–上限；链长至少 1。 */
    fun normalized(): ScheduledBolusConfig = copy(
        maxChainCount = maxChainCount.coerceAtLeast(1),
        maxPresetCount = maxPresetCount.coerceAtLeast(1),
        advanceNoticeMs = advanceNoticeMs.coerceIn(0L, advanceNoticeMaxMs),
        confirmTimeoutMs = confirmTimeoutMs.coerceAtLeast(0L),
        linkLossAbortMs = linkLossAbortMs.coerceAtLeast(0L),
        reconnectGraceMs = reconnectGraceMs.coerceAtLeast(0L),
        minLinkIntervalMs = minLinkIntervalMs.coerceAtLeast(1L),
        maxLinkIntervalMs = maxLinkIntervalMs.coerceAtLeast(minLinkIntervalMs.coerceAtLeast(1L)),
        minChainLinks = minChainLinks.coerceIn(1, maxChainCount.coerceAtLeast(1)),
        preflightLinkFreshMs = preflightLinkFreshMs.coerceAtLeast(1_000L),
        firstSendLinkWaitMs = firstSendLinkWaitMs.coerceIn(0L, 5L * 60 * 1000),
        linkWaitPollMs = linkWaitPollMs.coerceIn(200L, 5_000L),
        reminderMinOffsetMs = reminderMinOffsetMs.coerceAtLeast(1_000L),
        reminderDefaultOffsetMs = reminderDefaultOffsetMs.coerceIn(reminderMinOffsetMs, reminderMaxOffsetMs),
        reminderMaxOffsetMs = reminderMaxOffsetMs.coerceAtLeast(reminderMinOffsetMs),
        reminderTtlMs = reminderTtlMs.coerceAtLeast(1_000L),
    )

    companion object {
        const val DEFAULT_MAX_CHAIN_COUNT = 3
        const val DEFAULT_MAX_PRESET_COUNT = 6
        const val DEFAULT_LINK_LOSS_ABORT_MS = 120_000L
        /** 用户 2026-11-22 口径：后续第 2/3 笔到点后最多等 3 分钟（5 分钟间隔留 2 分钟余量）。 */
        const val DEFAULT_RECONNECT_GRACE_MS = 180_000L
        const val DEFAULT_ADVANCE_NOTICE_MS = 120_000L
        const val DEFAULT_ADVANCE_NOTICE_MAX_MS = 300_000L
        const val DEFAULT_MAX_BG_AGE_MS = 600_000L
        const val DEFAULT_CONFIRM_TIMEOUT_MS = 300_000L
        const val DEFAULT_MIN_LINK_INTERVAL_MS = 300_000L
        const val DEFAULT_MAX_LINK_INTERVAL_MS = 24L * 60 * 60 * 1000
        const val DEFAULT_MIN_CHAIN_LINKS = 2
        const val DEFAULT_PREFLIGHT_LINK_FRESH_MS = 15_000L
        /** 用户 2026-11-22 口径：首笔等人/等链最多 1 分钟，超时判负。 */
        const val DEFAULT_FIRST_SEND_LINK_WAIT_MS = 60_000L
        const val DEFAULT_LINK_WAIT_POLL_MS = 1_000L
        const val DEFAULT_REMINDER_OFFSET_MS = 5L * 60 * 1000
        const val DEFAULT_REMINDER_MIN_OFFSET_MS = 1L * 60 * 1000
        const val DEFAULT_REMINDER_MAX_OFFSET_MS = 120L * 60 * 1000
        const val DEFAULT_REMINDER_TTL_MS = 5L * 60 * 1000

        private const val ASSET_NAME = "pump-capabilities.json"

        /** 唯一读取入口。缺文件/解析失败一律回落代码兜底，不阻断启动。 */
        fun load(context: Context): ScheduledBolusConfig {
            val json = runCatching {
                context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            }.getOrNull()?.let { runCatching { parse(it) }.getOrNull() }
            return (json ?: ScheduledBolusConfig()).let { base ->
                base.copy(
                    maxChainCount = PumppanPrefs.scheduledMaxChainCount(context) ?: base.maxChainCount,
                    maxPresetCount = PumppanPrefs.scheduledMaxPresetCount(context) ?: base.maxPresetCount,
                    linkLossAbortMs = PumppanPrefs.scheduledLinkLossAbortMs(context) ?: base.linkLossAbortMs,
                    reconnectGraceMs = PumppanPrefs.scheduledReconnectGraceMs(context) ?: base.reconnectGraceMs,
                    advanceNoticeMs = PumppanPrefs.scheduledAdvanceNoticeMs(context) ?: base.advanceNoticeMs,
                    maxBgAgeMs = PumppanPrefs.scheduledMaxBgAgeMs(context) ?: base.maxBgAgeMs,
                    confirmTimeoutMs = PumppanPrefs.scheduledConfirmTimeoutMs(context) ?: base.confirmTimeoutMs,
                    preflightLinkFreshMs = PumppanPrefs.scheduledLinkFreshMs(context),
                    firstSendLinkWaitMs = PumppanPrefs.scheduledFirstSendLinkWaitMs(context) ?: base.firstSendLinkWaitMs,
                    linkWaitPollMs = PumppanPrefs.scheduledLinkWaitPollMs(context) ?: base.linkWaitPollMs,
                    reminderDefaultOffsetMs = PumppanPrefs.scheduledReminderDefaultOffsetMs(context) ?: base.reminderDefaultOffsetMs,
                    reminderMinOffsetMs = PumppanPrefs.scheduledReminderMinOffsetMs(context) ?: base.reminderMinOffsetMs,
                    reminderMaxOffsetMs = PumppanPrefs.scheduledReminderMaxOffsetMs(context) ?: base.reminderMaxOffsetMs,
                    reminderTtlMs = PumppanPrefs.scheduledReminderTtlMs(context) ?: base.reminderTtlMs,
                )
            }.normalized()
        }

        /** 只读 `default.limits`；型号档案不重复配置这些与机型无关的阈值。 */
        internal fun parse(raw: String): ScheduledBolusConfig {
            val limits = JSONObject(raw)
                .optJSONObject("default")
                ?.optJSONObject("limits")
                ?: return ScheduledBolusConfig()
            return ScheduledBolusConfig(
                maxChainCount = limits.optInt("scheduledMaxChainCount", DEFAULT_MAX_CHAIN_COUNT),
                maxPresetCount = limits.optInt("scheduledMaxPresetCount", DEFAULT_MAX_PRESET_COUNT),
                linkLossAbortMs = limits.optLong("scheduledLinkLossAbortMs", DEFAULT_LINK_LOSS_ABORT_MS),
                advanceNoticeMs = limits.optLong("scheduledAdvanceNoticeMs", DEFAULT_ADVANCE_NOTICE_MS),
                advanceNoticeMaxMs = limits.optLong("scheduledAdvanceNoticeMaxMs", DEFAULT_ADVANCE_NOTICE_MAX_MS),
                maxBgAgeMs = limits.optLong("scheduledMaxBgAgeMs", DEFAULT_MAX_BG_AGE_MS),
                confirmTimeoutMs = limits.optLong("scheduledConfirmTimeoutMs", DEFAULT_CONFIRM_TIMEOUT_MS),
                reconnectGraceMs = limits.optLong("scheduledReconnectGraceMs", DEFAULT_RECONNECT_GRACE_MS),
                minLinkIntervalMs = limits.optLong("scheduledMinLinkIntervalMs", DEFAULT_MIN_LINK_INTERVAL_MS),
                maxLinkIntervalMs = limits.optLong("scheduledMaxLinkIntervalMs", DEFAULT_MAX_LINK_INTERVAL_MS),
                minChainLinks = limits.optInt("scheduledMinChainLinks", DEFAULT_MIN_CHAIN_LINKS),
                preflightLinkFreshMs = limits.optLong("scheduledPreflightLinkFreshMs", DEFAULT_PREFLIGHT_LINK_FRESH_MS),
                firstSendLinkWaitMs = limits.optLong("scheduledFirstSendLinkWaitMs", DEFAULT_FIRST_SEND_LINK_WAIT_MS),
                linkWaitPollMs = limits.optLong("scheduledLinkWaitPollMs", DEFAULT_LINK_WAIT_POLL_MS),
                reminderDefaultOffsetMs = limits.optLong("scheduledReminderDefaultOffsetMs", DEFAULT_REMINDER_OFFSET_MS),
                reminderMinOffsetMs = limits.optLong("scheduledReminderMinOffsetMs", DEFAULT_REMINDER_MIN_OFFSET_MS),
                reminderMaxOffsetMs = limits.optLong("scheduledReminderMaxOffsetMs", DEFAULT_REMINDER_MAX_OFFSET_MS),
                reminderTtlMs = limits.optLong("scheduledReminderTtlMs", DEFAULT_REMINDER_TTL_MS),
            )
        }
    }
}
