package com.pumppan.controlx2.ledger

import com.pumppan.controlx2.bolus.BolusDeliveryEvidence
import com.pumppan.controlx2.bolus.bolusDeliveryEvidence

/** 流水条目类型。第一刀只有大剂量，报警消除条目留待下一轮。 */
enum class LedgerKind {
    BOLUS,
}

/**
 * 一笔大剂量的相位。
 *
 * 与 `com.pumppan.controlx2.bolus.state.BolusStatusKind` 不合并：那个枚举描述的是
 * 「本机发起的一笔」的会话状态（含取消在途、待确认），这里描述的是「泵上观测到的一笔」
 * 的客观生命周期，来源只有 [CurrentBolusStatusResponse] 与 [LastBolusStatusAbstractResponse]。
 */
enum class BolusLedgerPhase {
    /** 泵已受理、尚未开始输注（`CurrentBolusStatus.REQUESTING`）。 */
    REQUESTING,

    /** 正在输注（`CurrentBolusStatus.DELIVERING`）。 */
    DELIVERING,

    /** 已收到终态（`BolusStatus` 0..6）。 */
    FINISHED,

    /** 空态宽限期满仍无终态，只能记「未确认结束」；迟到的终态可回填为 [FINISHED]。 */
    UNKNOWN,
}

/**
 * 流水里的一条记录。**只在内存**，不写库、不写 DataStore、不写文件（设计 §4.1 硬规则）。
 *
 * 量的单位统一为「毫单位」（1 U = 1000），与 PumpX2 的 `requestedVolume` / `deliveredVolume` 一致，
 * 避免在数据层做浮点舍入；只在渲染时转成 U。
 */
data class LedgerEntry(
    val key: String,
    val kind: LedgerKind = LedgerKind.BOLUS,
    /** 笔主键：协议里的 bolusId。实测同一笔的开始与完成一致（6939 / 6941）。 */
    val bolusId: Int,
    val phase: BolusLedgerPhase,
    /** 泵受理时声明的总量；V1 终态没有这个字段，可能为 null。 */
    val requestedMilliUnits: Long? = null,
    /** 已交付量；只来自终态。 */
    val deliveredMilliUnits: Long? = null,
    /** 首次观测到这笔的时刻（本机毫秒）。 */
    val startedAtMillis: Long,
    /** 最后一次收到这笔报文的时刻。 */
    val lastSeenAtMillis: Long,
    /** 终态时刻；[phase] 为 UNKNOWN 时为宽限期满的时刻。 */
    val terminalAtMillis: Long? = null,
    /** `BolusStatus` 的 id（0..6）；null = 未确认结束。 */
    val terminalStatusId: Int? = null,
    /** 延展段的持续秒数；> 0 才判定为延展大剂量。 */
    val extendedDurationSec: Long = 0L,
    /** 重复到达的终态/状态报文条数（轮询噪声，用于诊断，不展示为主信息）。 */
    val repeatCount: Int = 0,
    /** 首次观测到空态的时刻；用于宽限期判定。 */
    val emptySinceMillis: Long? = null,
    /** 立即腿：请求量 / 已交付 / 终态时刻。X2 双波先返回立即腿终态，不能当成整笔结束。 */
    val immediateRequestedMilliUnits: Long? = null,
    val immediateDeliveredMilliUnits: Long? = null,
    val immediateLegDoneAtMillis: Long? = null,
    /** 延展腿：请求量 / 已交付 / 终态时刻；`extendedBolusDuration>0` 的 -91 才写这里。 */
    val extendedRequestedMilliUnits: Long? = null,
    val extendedDeliveredMilliUnits: Long? = null,
    val extendedLegDoneAtMillis: Long? = null,
) {
    val isOngoing: Boolean
        get() = phase == BolusLedgerPhase.REQUESTING || phase == BolusLedgerPhase.DELIVERING

    val isExtended: Boolean
        get() = extendedDurationSec > 0L

    /** 立即 + 延展两条腿都已知：双波。单看 `extendedDurationSec` 会把双波也叫成“延展”。 */
    val hasBothLegs: Boolean
        get() = (immediateRequestedMilliUnits != null || immediateDeliveredMilliUnits != null) &&
            extendedRequestedMilliUnits != null

    /**
     * 当前在跑的是不是延展腿。47 只在延展真正开始后才报活跃，因此
     * “有延展请求量、还没有延展终态”即可认定当前腿已翻到延展；
     * 不再依赖立即腿的空包证据，避免页面在 45 丢失时一直停在立即段。
     */
    val runningExtendedLeg: Boolean
        get() = isOngoing && extendedRequestedMilliUnits != null && extendedLegDoneAtMillis == null

    fun requestedForLeg(extended: Boolean): Long? =
        if (extended) extendedRequestedMilliUnits else immediateRequestedMilliUnits

    fun deliveredForLeg(extended: Boolean): Long? =
        if (extended) extendedDeliveredMilliUnits else immediateDeliveredMilliUnits

    /** 排序用时刻：已终态按终态时刻，进行中按最近一次上报。 */
    val sortAtMillis: Long
        get() = terminalAtMillis ?: lastSeenAtMillis

    /** 两条腿的请求量合计；腿字段缺失时回落到总量字段（兼容旧条目/旧测试）。 */
    val legRequestedTotal: Long?
        get() {
            val sum = listOfNotNull(immediateRequestedMilliUnits, extendedRequestedMilliUnits).sum()
            return if (sum > 0) sum else requestedMilliUnits
        }

    /** 两条腿的已交付合计；X2 终态是按腿返回，单腿的 delivered 不能当整笔。 */
    val legDeliveredTotal: Long?
        get() {
            val sum = listOfNotNull(immediateDeliveredMilliUnits, extendedDeliveredMilliUnits).sum()
            return if (sum > 0) sum else deliveredMilliUnits
        }

    /** 行上展示的开始时刻：双波取立即腿开始；纯延展取延展腿开始。 */
    val startedAtForRowMillis: Long
        get() = immediateLegDoneAtMillis?.let { startedAtMillis } ?: startedAtMillis

    /** 行上展示的结束时刻：延展腿终态优先，其次整笔终态。 */
    val endedAtForRowMillis: Long?
        get() = extendedLegDoneAtMillis ?: terminalAtMillis
}

/**
 * 流水条目 → 交付证据。**判定只在** [bolusDeliveryEvidence] 一处做；
 * 这里只负责把「流水相位」翻译成该函数的输入，避免界面各自解释终态。
 */
fun LedgerEntry.deliveryEvidence(): BolusDeliveryEvidence = when (phase) {
    BolusLedgerPhase.FINISHED -> bolusDeliveryEvidence(
        activeStatusId = null,
        terminalStatusId = terminalStatusId,
        hasSendRecord = true,
    )
    BolusLedgerPhase.DELIVERING, BolusLedgerPhase.REQUESTING -> BolusDeliveryEvidence.DELIVERING
    BolusLedgerPhase.UNKNOWN -> BolusDeliveryEvidence.SENT
}