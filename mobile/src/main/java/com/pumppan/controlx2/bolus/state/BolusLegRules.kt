package com.pumppan.controlx2.bolus.state

/**
 * 一笔大剂量的**程序形态**。与「当前腿」分开：
 * - 形态是会话身份，整个会话期间不变；
 * - 当前腿会从立即段翻到延展段。
 */
enum class BolusProgramKind {
    /** 普通立即大剂量。 */
    NORMAL,

    /** 双波：立即段 + 延展段。 */
    TWIN,

    /** 纯方波：只有延展段。 */
    PURE_EXTENDED,

    /** 证据不足，泵上发起的会话常见。 */
    UNKNOWN,
}

/** 当前在跑（或刚刚结束）的那条腿。 */
enum class BolusRunningLeg {
    NONE,
    IMMEDIATE,
    EXTENDED,
    UNKNOWN,
}

/**
 * `-91` / `-92` / `-69` 的一条终态证据。
 *
 * 关键点：X2 的 `-91` 是**按腿返回「最近完成的那条腿」**，同一个 `bolusId` 会先后返回
 * 立即腿（`extendedBolusDuration=0`）和延展腿（`extendedBolusDuration>0`）。
 * 因此判定不能只看 id/status，必须带上 duration、requested 和明确腿。
 */
data class LastBolusEvidence(
    val bolusId: Int,
    val statusId: Int,
    val deliveredMilliUnits: Long = 0L,
    val requestedMilliUnits: Long? = null,
    val extendedDurationSec: Long = 0L,
    val bolusTypeBitmask: Int? = null,
    val timestampSeconds: Long? = null,
    /** 泵侧时间换算成本机毫秒；null 表示报文没带可用时间。 */
    val reportedAtMillis: Long? = null,
    /** V3 才有的明确腿；V1/V2 为 null，由 duration/形态推断。 */
    val explicitLeg: BolusRunningLeg? = null,
) {
    val hasExtendedDuration: Boolean get() = extendedDurationSec > 0L
}

/** 一条终态证据对当前会话意味着什么。 */
enum class LastBolusMeaning {
    /** 整笔结束（普通大剂量，或冷启动时唯一证据）。 */
    WHOLE,

    /** 双波/纯方波的立即腿结束，整笔仍在延展段。 */
    IMMEDIATE_LEG,

    /** 延展腿结束，整笔到此收尾。 */
    EXTENDED_LEG,

    /** 与当前会话无关或无法使用，不改状态。 */
    IGNORE,
}

/**
 * 大剂量 / 延展的统一纯判定层。
 *
 * 这个文件不允许依赖 Android / Compose / PumpX2 报文类型；状态机、流水、调度器、细条、
 * 通知都只调用这里的函数，避免同一语义在七八个文件里各写一遍。
 */
object BolusLegRules {

    fun programKind(hasImmediateLeg: Boolean, hasExtendedLeg: Boolean?): BolusProgramKind = when {
        hasExtendedLeg == false -> BolusProgramKind.NORMAL
        hasExtendedLeg == true && hasImmediateLeg -> BolusProgramKind.TWIN
        hasExtendedLeg == true -> BolusProgramKind.PURE_EXTENDED
        !hasImmediateLeg -> BolusProgramKind.PURE_EXTENDED
        else -> BolusProgramKind.UNKNOWN
    }

    /**
     * `-91/-92/-69` 归属判定。
     *
     * 规则（7011 真机）：
     * - 明确延展腿 → [LastBolusMeaning.EXTENDED_LEG]；
     * - `extendedBolusDuration > 0` → 延展腿；
     * - 已知有延展腿 + `extendedBolusDuration == 0` → 立即腿，**不得结束整笔**；
     * - 明确普通（`hasExtendedLeg=false`）→ 整笔；
     * - 未知（冷启动只收到一条立即腿终态）→ 整笔，之后 47 仍可把会话重新点亮。
     */
    fun classifyLastBolus(
        evidence: LastBolusEvidence,
        hasImmediateLeg: Boolean,
        hasExtendedLeg: Boolean?,
    ): LastBolusMeaning {
        if (evidence.bolusId == 0) return LastBolusMeaning.IGNORE
        if (evidence.explicitLeg == BolusRunningLeg.EXTENDED) return LastBolusMeaning.EXTENDED_LEG
        if (evidence.explicitLeg == BolusRunningLeg.IMMEDIATE) {
            // V3 双记录时，标准子记录只是立即腿；纯标准记录才是整笔。
            return if (hasExtendedLeg == true) LastBolusMeaning.IMMEDIATE_LEG
            else LastBolusMeaning.WHOLE
        }
        if (evidence.hasExtendedDuration) return LastBolusMeaning.EXTENDED_LEG
        return when (hasExtendedLeg) {
            true -> LastBolusMeaning.IMMEDIATE_LEG
            false -> LastBolusMeaning.WHOLE
            null -> LastBolusMeaning.WHOLE
        }
    }

    fun mayHaveExtendedLeg(
        hasImmediateLeg: Boolean,
        immediateLegDoneAtMillis: Long?,
        hasExtendedLeg: Boolean?,
        expectedEndAtMillis: Long?,
        endObservedAtMillis: Long?,
    ): Boolean {
        if (endObservedAtMillis != null) return false
        return when (hasExtendedLeg) {
            true -> true
            false -> false
            null -> !hasImmediateLeg ||
                immediateLegDoneAtMillis != null ||
                expectedEndAtMillis != null
        }
    }

    fun isExtendedRunning(
        state: BolusDeliveryState,
        hasImmediateLeg: Boolean,
        immediateLegDoneAtMillis: Long?,
        hasExtendedLeg: Boolean?,
        endObservedAtMillis: Long?,
    ): Boolean =
        state == BolusDeliveryState.ACTIVE &&
            endObservedAtMillis == null &&
            // null 只对「没有立即段」的纯方波可视为延展；普通大剂量立即段结束后的
            // 未知形态不能直接翻成「扩展正在输注」，否则 UI 会把普通笔显示成延展。
            (hasExtendedLeg == true || (hasExtendedLeg == null && !hasImmediateLeg)) &&
            (!hasImmediateLeg || immediateLegDoneAtMillis != null)

    fun isImmediateLegLive(
        state: BolusDeliveryState,
        hasImmediateLeg: Boolean,
        immediateLegDoneAtMillis: Long?,
    ): Boolean = hasImmediateLeg && immediateLegDoneAtMillis == null && when (state) {
        BolusDeliveryState.CONFIRMING,
        BolusDeliveryState.UNCONFIRMED,
        BolusDeliveryState.ACTIVE,
        BolusDeliveryState.CANCELLING,
        -> true

        else -> false
    }

    fun legPhase(
        state: BolusDeliveryState,
        hasImmediateLeg: Boolean,
        immediateLegDoneAtMillis: Long?,
        hasExtendedLeg: Boolean?,
        endObservedAtMillis: Long?,
    ): BolusLegPhase = when {
        isExtendedRunning(
            state,
            hasImmediateLeg,
            immediateLegDoneAtMillis,
            hasExtendedLeg,
            endObservedAtMillis,
        ) -> BolusLegPhase.EXTENDED

        isImmediateLegLive(state, hasImmediateLeg, immediateLegDoneAtMillis) ->
            BolusLegPhase.IMMEDIATE

        state == BolusDeliveryState.CONFIRMING ||
            state == BolusDeliveryState.UNCONFIRMED ||
            state == BolusDeliveryState.ACTIVE ||
            state == BolusDeliveryState.CANCELLING ||
            state == BolusDeliveryState.UNKNOWN -> BolusLegPhase.UNKNOWN

        else -> BolusLegPhase.NONE
    }

    /** 细条 / 大剂量页是否应把这一槽当成「正在输注」。 */
    fun isStripVisible(
        bolusId: Int?,
        isFinished: Boolean,
        state: BolusDeliveryState,
    ): Boolean = bolusId != null &&
        !isFinished &&
        (state == BolusDeliveryState.ACTIVE || state == BolusDeliveryState.CANCELLING)

    /** 44（当前大剂量状态）是否值得按立即段高频轮询。 */
    fun needsCurrentPoll(
        state: BolusDeliveryState,
        legPhase: BolusLegPhase,
        endObservedAtMillis: Long?,
    ): Boolean = when (state) {
        BolusDeliveryState.CONFIRMING,
        BolusDeliveryState.UNCONFIRMED,
        BolusDeliveryState.CANCELLING,
        -> legPhase == BolusLegPhase.IMMEDIATE

        BolusDeliveryState.ACTIVE ->
            legPhase == BolusLegPhase.IMMEDIATE && endObservedAtMillis == null

        else -> false
    }
}
