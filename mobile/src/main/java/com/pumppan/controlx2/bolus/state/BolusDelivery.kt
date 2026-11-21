package com.pumppan.controlx2.bolus.state

/**
 * 输注期唯一状态（设计 §4.9）。横幅、通知、页面都只读这一个字段，不再各自维护相位。
 *
 * **不区分立即与延展**：是否还有延展段看 [BolusDelivery.isExtendedRunning]（不看预计结束时刻），
 * [BolusDelivery.expectedEndAtMillis] 只用于文案。
 * 结束后的「完成 / 停止 / 失败」不占用状态位，由同一份快照里的 [BolusDelivery.outcome] 区分：
 * - 正常打完 → `IDLE` + `Success`（没有进行中的大剂量）；
 * - 被取消 → `CANCELLED` + `Cancelled`；
 * - 被泵拒绝 / 报警 → `IDLE` + `Failed`；
 * - 无法确认 → `UNKNOWN`（不给重试入口，但保留取消入口）。
 */
enum class BolusDeliveryState {
    /** 没有进行中的大剂量。 */
    IDLE,

    /** 已发出 `-98`，等待 `-97 status=0` 或 `45 bolusId≠0` 确认开始（0–10s）。 */
    CONFIRMING,

    /** 超过 10s 仍未确认；继续等，到 60s 才落 UNKNOWN。 */
    UNCONFIRMED,

    /** 泵已确认在输注；延展段是否还在跑见 [BolusDelivery.isExtendedRunning]。 */
    ACTIVE,

    /** 无法确认是否仍在输注（对账失败 / 60s 阶梯耗尽 / 延展超时无证据）。 */
    UNKNOWN,

    /** 已发出 `-96`，等待泵确认停止。 */
    CANCELLING,

    /** 泵已确认停止。 */
    CANCELLED,
}

/**
 * 当前实际在输的那一段。细条、通知、向导 / 表单、大剂量入口统一读
 * [BolusDelivery.legPhase]，不再各自用 `hasImmediateLeg + immediateLegDoneAtMillis` 拼条件。
 *
 * 注意：这是**当前相位**，会随立即段结束翻到 [BolusLegPhase.EXTENDED]；会话身份（普通 / 扩展）
 * 要看 [BolusDelivery.isExtendedBolus]，后者不随相位翻转。
 */
enum class BolusLegPhase {
    /** 没有进行中的输注，或已经落定。 */
    NONE,

    /** 立即段仍在输注（含申请中 / 未确认 / 取消中）。 */
    IMMEDIATE,

    /** 立即段已结束，延展段正在输注（纯方波也落这里）。 */
    EXTENDED,

    /** 仍在活跃态，但现有证据不足以区分立即段 / 延展段。 */
    UNKNOWN,
}

/**
 * 一次大剂量会话的完整快照（单一真相）。
 *
 * @param hasImmediateLeg 本次是否含立即段（双波 / 普通为 true，纯方波为 false）。
 * @param hasExtendedLeg 本次是否含延展段；**null 表示未知**（泵上发起的会话在只看到 45 时无法
 *   仅凭证据区分普通与双波，等 47 或明确腿终态收敛）。普通大剂量显式写 false。
 * @param extendedLegDoneAtMillis 延展腿终态（`-91 extendedBolusDuration>0` / V3 延展子记录）时刻。
 * @param startedAtMillis 发起时刻（`-98` 发出时写入）；确认阶梯从这里起算。
 * @param expectedEndAtMillis 延展段预计结束时刻（`46`/`47` 报文带入）；**只用于展示，不参与「延展是否在跑」的判定**，可能为 null。
 * @param immediateLegDoneAtMillis 立即段结束证据（`45 bolusId=0`）到达时刻。
 * @param endObservedAtMillis 整次输注的结束证据（立即段的 45 归零 / 延展段的 47 归零）到达时刻；
 *        只代表「已经结束」，不代表「全部输完」，判决仍等 `-91`。
 * @param finishedAtMillis 已落定结局的时刻（完成 / 取消 / 失败）；null 表示仍在等待判决。
 */
data class BolusDelivery(
    val state: BolusDeliveryState = BolusDeliveryState.IDLE,
    val bolusId: Int? = null,
    val hasImmediateLeg: Boolean = true,
    val hasExtendedLeg: Boolean? = null,
    val startedAtMillis: Long? = null,
    val expectedEndAtMillis: Long? = null,
    val lastEvidenceAtMillis: Long = 0L,
    val immediateLegDoneAtMillis: Long? = null,
    val extendedLegDoneAtMillis: Long? = null,
    val endObservedAtMillis: Long? = null,
    val finishedAtMillis: Long? = null,
    /** 结局（与状态同一快照，页面/通知都从这里读）。 */
    val outcome: BolusOutcome = BolusOutcome.Pending,
) {
    val isFinished: Boolean get() = finishedAtMillis != null

    /**
     * 延展段是否真的在跑（纯方波，或双波的立即段已结束且整次输注尚无结束证据）。
     *
     * 判据**不含** [expectedEndAtMillis]：泵发起的延展常常拿不到预计结束时刻，
     * 若要求该字段非空，会把「正在打的延展」误判成不存在 —— 表现为「扩展」开关不置灰、
     * 第二步不打回延展形态，最终放行泵会拒绝的延展大剂量。
     * [expectedEndAtMillis] 只用于展示（预计结束时刻、剩余量）。
     */
    val isExtendedRunning: Boolean
        get() = BolusLegRules.isExtendedRunning(
            state = state,
            hasImmediateLeg = hasImmediateLeg,
            immediateLegDoneAtMillis = immediateLegDoneAtMillis,
            hasExtendedLeg = hasExtendedLeg,
            endObservedAtMillis = endObservedAtMillis,
        )

    /** 会话形态：普通 / 双波 / 纯方波 / 未知。 */
    val programKind: BolusProgramKind
        get() = BolusLegRules.programKind(hasImmediateLeg, hasExtendedLeg)

    /**
     * 这一笔的**会话身份**：纯延展（方波）为 true，普通 / 双波为 false。
     *
     * 只按 [hasImmediateLeg] 判，**不随当前在跑哪一段翻转**：双波的立即段输完后仍是普通会话，
     * 不能因为 [immediateLegDoneAtMillis] 有值就改叫「扩展」。
     */
    val isExtendedBolus: Boolean
        get() = !hasImmediateLeg

    /**
     * 当前实际在输哪一段（细条 / 通知 / 表单 / 入口的统一判据）。
     *
     * 顺序不能反：先判延展（纯方波，或双波立即段已结束），再判立即；两者互斥。
     */
    val legPhase: BolusLegPhase
        get() = BolusLegRules.legPhase(
            state = state,
            hasImmediateLeg = hasImmediateLeg,
            immediateLegDoneAtMillis = immediateLegDoneAtMillis,
            hasExtendedLeg = hasExtendedLeg,
            endObservedAtMillis = endObservedAtMillis,
        )

    /**
     * 查询调度用：这一笔是否仍**可能**存在延展段（不代表正在输）。
     *
     * - 纯方波：始终可能；
     * - 双波：立即段结束，或已经拿到 [expectedEndAtMillis]（即使立即段还没结束，46 也值得问一次）；
     * - 整次已有结束证据（[endObservedAtMillis] 非空）：不再问。
     *
     * 与 [isExtendedRunning] 的区别：后者要求 `state == ACTIVE` 且尚未结束，用于展示；
     * 本属性只回答「还要不要发 46 兜底」，所以确认阶梯 / 取消中也要算。
     */
    val mayHaveExtendedLeg: Boolean
        get() = BolusLegRules.mayHaveExtendedLeg(
            hasImmediateLeg = hasImmediateLeg,
            immediateLegDoneAtMillis = immediateLegDoneAtMillis,
            hasExtendedLeg = hasExtendedLeg,
            expectedEndAtMillis = expectedEndAtMillis,
            endObservedAtMillis = endObservedAtMillis,
        )

    /**
     * 立即段是否仍在输注（含申请中 / 未确认 / 取消中）。
     *
     * 泵的硬约束：立即段在打时不能发起任何形态的新大剂量；立即段结束后只剩延展段在跑时，
     * 只允许再发起**立即**大剂量（延展进行中不能再开一段延展）。
     *
     * 判据只用「立即段结束证据是否到达」（`45 bolusId=0` 归零），**不依赖**
     * [expectedEndAtMillis]：后者是 App 侧估算值，重启或对账缺证据时可能为 null，
     * 用它判「延展在跑」会把「正在打的延展」误判成不存在。
     */
    val isImmediateLegLive: Boolean
        get() = BolusLegRules.isImmediateLegLive(
            state = state,
            hasImmediateLeg = hasImmediateLeg,
            immediateLegDoneAtMillis = immediateLegDoneAtMillis,
        )

    /** 是否处于「可能还在输注」的活跃态。 */
    val isLive: Boolean
        get() = !isFinished && when (state) {
            BolusDeliveryState.CONFIRMING,
            BolusDeliveryState.UNCONFIRMED,
            BolusDeliveryState.ACTIVE,
            BolusDeliveryState.CANCELLING,
            -> true

            BolusDeliveryState.IDLE,
            BolusDeliveryState.UNKNOWN,
            BolusDeliveryState.CANCELLED,
            -> false
        }
}
