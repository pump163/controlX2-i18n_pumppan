package com.pumppan.controlx2.bolus.state

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusV2Response
import com.pumppan.controlx2.query.PumpCommandPort
import timber.log.Timber

/**
 * 输注期查询调度器（设计 §4.9.3）。
 *
 * 第 2 步改造：**单飞 / 超时 / 节流已下沉到 [PumpCommandPort]**，本类只保留
 * 「这一 tick 该不该问」的业务判定（立即段 / 延展段 / 确认阶梯 / 页面可见性）。
 * 判定规则与改造前逐条等价，由 `BolusPollSchedulerTest` 的 12 条用例守住。
 *
 * 规则：
 * - 立即段：每 [immediatePollIntervalMs] 查一次 `44`（当前大剂量状态）。
 * - 延展段：连接时由 [BolusReconciler] 对账一次，运行期每 [extendedPollIntervalMs] 用 `46` 兜底；
 *   补证只在「大剂量」页开着时进行（由调用方传入 `extendedPollAllowed`），页面不开时不发。
 * - 纯方波（无立即段）不发 `44`（延展的 `45` 全程为零，没有信息量）。
 * - 确认阶梯期间（CONFIRMING / UNCONFIRMED）用立即段间隔取证据；落到 UNKNOWN 后停止。
 *
 * 所有时间都由调用方传入，便于单测注入时钟。
 */
class BolusPollScheduler(
    private val port: PumpCommandPort,
    private val currentRequest: () -> Message,
    private val extendedRequest: () -> Message,
    private val immediatePollIntervalMs: Long = 10_000L,
    private val extendedPollIntervalMs: Long = 300_000L,
    /** 延展段在跑但「大剂量」页不可见时的低频保活间隔；不能完全停，否则 47 归零无人收口。 */
    private val extendedOffPageIntervalMs: Long = 60_000L,
    private val requestTimeoutMs: Long = 10_000L,
    /**
     * `44` 是否已交由查询器代管（大剂量确认窗开着时为 true）。
     * 代管期间本类完全不发 44，避免「协调器 1s + 调度器 10s」同一秒撞两条。
     */
    private val currentPollDelegated: () -> Boolean = { false },
) {
    // opCode 只用于「清在飞」与「重设节流起点」，构造期算一次即可。
    private val currentOpCode: Int = currentRequest().opCode().toInt() and 0xFF
    private val extendedOpCode: Int = extendedRequest().opCode().toInt() and 0xFF

    /** 新会话开始：清空在飞并把节流起点设为 now，避免沿用上一笔的窗口。 */
    fun reset(now: Long) {
        port.markThrottle(currentOpCode, now)
        port.markThrottle(extendedOpCode, now)
    }

    /** 对账刚跑完：下一次兜底从对账结束时刻起算，避免立刻重复发。 */
    fun markReconciled(now: Long) = reset(now)

    /** 收到响应：对应 opCode 的请求不再算「在飞」（在飞记录归端口所有）。 */
    fun onMessage(message: Message) {
        when (message) {
            is CurrentBolusStatusResponse -> port.clearInFlight(currentOpCode)
            is ExtendedBolusStatusResponse,
            is ExtendedBolusStatusV2Response,
            -> port.clearInFlight(extendedOpCode)

            else -> Unit
        }
    }

    /**
     * 由协调器 ticker 每秒调用。未连接时直接不发（也不动节流窗口）。
     *
     * @param extendedPollAllowed 是否允许发延展补证（`46`）。只有「大剂量」页开着时才为 true：
     *   页面不开时不做无谓取证，避免加重 BLE 通信负担；立即段的 `44` 不受此门控。
     * @param idleProbeIntervalMs 无会话时用于发现「泵上直接发起的大剂量」的探测间隔。
     *   非空且 > 0 时，即使没有会话也按这个间隔发只读 `44` + `46`；null / 0 = 不探测。
     * @return 是否本次真的发出了请求（供单测/诊断）。
     */
    fun tick(
        delivery: BolusDelivery?,
        connected: Boolean,
        now: Long,
        extendedPollAllowed: Boolean = true,
        idleProbeIntervalMs: Long? = null,
    ): Boolean {
        if (delivery == null || delivery.isFinished) {
            if (!connected || idleProbeIntervalMs == null || idleProbeIntervalMs <= 0L) return false

            // 无会话兜底：只读查询。泵上直接开的纯方波 `45` 全程 bolusId=0，
            // 不主动问 `44/46` 就永远建不出流水、细条也看不到。
            var sent = false
            if (!currentPollDelegated()) {
                sent = port.request(
                    message = currentRequest(),
                    minIntervalMs = idleProbeIntervalMs,
                    timeoutMs = requestTimeoutMs,
                    now = now,
                ).sent || sent
            }
            sent = port.request(
                message = extendedRequest(),
                minIntervalMs = idleProbeIntervalMs,
                timeoutMs = requestTimeoutMs,
                now = now,
            ).sent || sent
            if (sent) Timber.d("bolus: 无会话探测 44/46（%dms）", idleProbeIntervalMs)
            return sent
        }
        if (!connected) return false

        var sent = false

        if (needsCurrentPoll(delivery) && !currentPollDelegated()) {
            val r = port.request(
                message = currentRequest(),
                minIntervalMs = immediatePollIntervalMs,
                timeoutMs = requestTimeoutMs,
                now = now,
            )
            if (r.sent) {
                sent = true
                Timber.d("bolus: 查询 44（%s）", delivery.state)
            }
        }

        val extendedInterval = extendedPollInterval(delivery, extendedPollAllowed)
        if (extendedInterval != null) {
            // 确认阶段还没证明「已经开始」，用立即段间隔拿 46 证据；进入 ACTIVE 后回到 5 分钟兜底。
            val r = port.request(
                message = extendedRequest(),
                minIntervalMs = extendedInterval,
                timeoutMs = requestTimeoutMs,
                now = now,
            )
            if (r.sent) {
                sent = true
                Timber.d("bolus: 查询 46（%s）", delivery.state)
            }
        }

        return sent
    }

    private fun needsCurrentPoll(delivery: BolusDelivery): Boolean = BolusLegRules.needsCurrentPoll(
        state = delivery.state,
        legPhase = delivery.legPhase,
        endObservedAtMillis = delivery.endObservedAtMillis,
    )

    /**
     * 返回本次 46 的节流间隔；null = 本次不查。
     *
     * 页面不可见时不再完全停 46：延展段仍在跑就用 [extendedOffPageIntervalMs] 低频保活，
     * 否则 47 归零后没有后续 48 可触发，会话会一直挂到宽限超时。
     */
    private fun extendedPollInterval(delivery: BolusDelivery, allowed: Boolean): Long? {
        if (!delivery.mayHaveExtendedLeg) return null
        val activeState = when (delivery.state) {
            BolusDeliveryState.CONFIRMING,
            BolusDeliveryState.UNCONFIRMED,
            BolusDeliveryState.ACTIVE,
            BolusDeliveryState.CANCELLING,
            -> true

            else -> false
        }
        if (!activeState) return null
        // 立即段已结束但形态仍未知（普通还是双波）：用立即段间隔尽快问出 46，
        // 不能按 5 分钟兜底，否则普通笔会在 45 归零后挂很久才敢收尾。
        val shapeUnresolved = delivery.hasExtendedLeg == null && !delivery.isExtendedRunning
        if (!allowed) {
            return if (delivery.isExtendedRunning || shapeUnresolved) {
                extendedOffPageIntervalMs
            } else {
                null
            }
        }
        return if (delivery.state == BolusDeliveryState.ACTIVE && !shapeUnresolved) {
            extendedPollIntervalMs
        } else {
            immediatePollIntervalMs
        }
    }
}
