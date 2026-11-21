package com.pumppan.controlx2.ledger

import com.pumppan.controlx2.bolus.BolusTerminalStatus

/**
 * 大剂量「笔级状态机」。
 *
 * 设计依据 `docs/feature/通知页-流水账-设计.md` §19，全部规则来自 2026-11-12 两笔真机取证：
 * - 一笔 6 U 会产生 **57 条** `CurrentBolusStatusResponse`，直接入流水会变成 57 张卡；
 * - 输注期间泵会**持续回放上一笔的 `COMPLETE`**（陈旧终态）；
 * - 终态先以 **V1**（无 requestedVolume）到达，V2 稍后才到；
 * - 空态不是中止证据（实测空态→终态 20 s / 35 s）。
 *
 * 本类不做任何 Android / Compose 依赖，可直接用 JVM 单测覆盖上述三种陷阱。
 */
class BolusEpisodeTracker(
    private val terminalGraceMs: Long = DEFAULT_TERMINAL_GRACE_MS,
    private val maxEpisodes: Int = DEFAULT_MAX_EPISODES,
    /** 只收「最近这么久内结束」的补录笔；防止启动时回放几天前的旧终态被当成本次流水。 */
    private val adoptTerminalWithinMs: Long = DEFAULT_ADOPT_TERMINAL_MS,
    /** 已终态条目的保留时长；超过即丢弃，避免长期不重启时内存无限增长。 */
    private val retentionMs: Long = DEFAULT_RETENTION_MS,
    /** 过期清理的最小间隔，避免每条报文都做一次全表扫描。 */
    private val purgeIntervalMs: Long = DEFAULT_PURGE_INTERVAL_MS,
    /** 新笔「开始证据」回调：R22 的外来大剂量判定只订阅这里，不自行解析报文。 */
    private val onStart: ((BolusStartObservation) -> Unit)? = null,
) {
    private var lastPurgeAtMillis: Long = 0L
    private val episodes = LinkedHashMap<Int, LedgerEntry>()
    /**
     * 最近一笔由 `47` 证实的延展笔 id。
     *
     * `47` 的结束报文把 `bolusId` 归零，单看这一帧无法知道结束的是哪一笔；
     * 这里只记住最近一个 active id，供归零时收口。新的 active `47` 会覆盖它。
     */
    private var activeExtendedBolusId: Int? = null

    /**
     * 喂入 `CurrentBolusStatusResponse`。
     *
     * @param statusId `CurrentBolusStatus` 的 id：2=REQUESTING，1=DELIVERING，0=无活动大剂量
     * @param bolusId  协议里的 bolusId；0 表示空态
     * @param requestedMilliUnits `requestedVolume`，毫单位
     */
    fun onCurrentBolusStatus(
        statusId: Int,
        bolusId: Int,
        requestedMilliUnits: Long,
        now: Long,
    ) {
        // 空态：只是「当前没有活动大剂量」，不是中止证据（§19.2 规则 3）。
        if (bolusId == 0) {
            val ongoing = episodes.values.firstOrNull { it.isOngoing } ?: return
            if (ongoing.emptySinceMillis == null) {
                episodes[ongoing.bolusId] = ongoing.copy(emptySinceMillis = now)
            }
            return
        }

        val phase: BolusLedgerPhase? = when (statusId) {
            STATUS_REQUESTING -> BolusLedgerPhase.REQUESTING
            STATUS_DELIVERING -> BolusLedgerPhase.DELIVERING
            else -> null
        }

        // statusId = 0（ALREADY_DELIVERED_OR_INVALID）：泵在输注期间会**持续回放上一笔的
        // COMPLETE**，报文 bolusId 非 0 却没有「开始」语义。它绝不能当作新笔的开始证据——
        // 否则定时大剂量链会拿上一笔的剂量去比对首笔计划，误判 FOREIGN_BOLUS 整链作废。
        if (phase == null) {
            val replay = episodes[bolusId] ?: return
            episodes[bolusId] = replay.copy(
                lastSeenAtMillis = now,
                requestedMilliUnits = replay.requestedMilliUnits
                    ?: requestedMilliUnits.takeIf { it > 0 },
            )
            return
        }

        val existing = episodes[bolusId]
        if (existing == null) {
            episodes[bolusId] = LedgerEntry(
                key = keyOf(bolusId),
                bolusId = bolusId,
                phase = phase,
                requestedMilliUnits = requestedMilliUnits.takeIf { it > 0 },
                startedAtMillis = now,
                lastSeenAtMillis = now,
            )
            // 只在「第一次见到这笔」时通知；同 id 后续 57 条轮询不重复触发。
            onStart?.invoke(
                BolusStartObservation(
                    bolusId = bolusId,
                    statusId = statusId,
                    phase = phase,
                    observedAtMillis = now,
                    requestedMilliunits = requestedMilliUnits.takeIf { it > 0 },
                ),
            )
            evictIfNeeded()
            return
        }

        // 同 id 的重复报文只更新状态与时间，不新增条目。
        episodes[bolusId] = existing.copy(
            phase = phase,
            lastSeenAtMillis = now,
            requestedMilliUnits = existing.requestedMilliUnits
                ?: requestedMilliUnits.takeIf { it > 0 },
            emptySinceMillis = null,
        )
    }

    /**
     * 喂入延展大剂量状态：`ExtendedBolusStatusResponse`（`47`）或
     * `ExtendedBolusStatusV2Response`（`-73`）。
     *
     * 为什么必须单独接：纯延展时 `45` 的 `bolusId` 全程为 0（D14 / E7），
     * 只靠 `45` 永远不会产生流水条目；双波在立即段结束后 `45` 也会归零，
     * 若不接 `47`，60 秒宽限到期就会把仍在输的延展笔误收成「未确认结束」。
     *
     * 本方法只负责「在输」这一半：`47` 归零只收成 [BolusLedgerPhase.UNKNOWN]，
     * 完成 / 取消的最终判决仍只认 `-91`（D6）。
     *
     * @param bolusStatus `47` 的 `bolusStatus`：2=REQUESTING，1=DELIVERING，0=已结束
     * @param requestedMilliUnits `47` 的 `requestedVolume`，只代表延展段
     * @param durationSec `47` 的 `duration`，秒
     */
    fun onExtendedBolusStatus(
        bolusStatus: Int,
        bolusId: Int,
        requestedMilliUnits: Long,
        durationSec: Long,
        now: Long,
    ) {
        // 47 的结束帧把 bolusId 归零；status=0 / duration=0 同样没有「在输」语义。
        if (bolusId == 0 || bolusStatus == STATUS_ALREADY_DELIVERED_OR_INVALID || durationSec <= 0) {
            val endedId = activeExtendedBolusId ?: return
            activeExtendedBolusId = null
            val ended = episodes[endedId] ?: return
            // 终态可能已经由 -91 先落定；47 归零只补「最后见到」，不得把 FINISHED 降级。
            if (!ended.isOngoing) {
                episodes[endedId] = ended.copy(lastSeenAtMillis = now)
                return
            }
            // 47 归零只说明延展段不再报「在跑」，不是终态。留 60s 宽限等 -91：
            // 双波 7011 在 05:00:47 结束、05:01:31 才看到 47 归零，若当场收 UNKNOWN，
            // 迟到几十秒的终态就会把整笔写成「未确认结束」。
            episodes[endedId] = ended.copy(
                lastSeenAtMillis = now,
                emptySinceMillis = now,
            )
            return
        }

        activeExtendedBolusId = bolusId
        val phase: BolusLedgerPhase = when (bolusStatus) {
            STATUS_REQUESTING -> BolusLedgerPhase.REQUESTING
            STATUS_DELIVERING -> BolusLedgerPhase.DELIVERING
            else -> return
        }

        val existing = episodes[bolusId]
        if (existing == null) {
            episodes[bolusId] = LedgerEntry(
                key = keyOf(bolusId),
                bolusId = bolusId,
                phase = phase,
                requestedMilliUnits = requestedMilliUnits.takeIf { it > 0 },
                startedAtMillis = now,
                lastSeenAtMillis = now,
                extendedDurationSec = durationSec,
            )
            // `47` 与 `45 statusId=2` 同为设计承认的开笔证据；同 id 后续轮询不会再触发。
            onStart?.invoke(
                BolusStartObservation(
                    bolusId = bolusId,
                    statusId = bolusStatus,
                    phase = phase,
                    observedAtMillis = now,
                    requestedMilliunits = requestedMilliUnits.takeIf { it > 0 },
                ),
            )
            evictIfNeeded()
            return
        }

        // 47 只能把笔往前推：REQUESTING → DELIVERING；已经 FINISHED 的不得被迟到帧改回在输。
        // 例外：只有立即腿终态（extendedLegDoneAt 为空）时，47 活跃是「延展腿还在跑」的直接证据，
        // 必须复活为 DELIVERING；7011 的 01:00 误判就是死在这条。
        val extendedTerminalLanded = existing.extendedLegDoneAtMillis != null
        val nextPhase = when {
            existing.phase == BolusLedgerPhase.FINISHED && extendedTerminalLanded -> existing.phase
            existing.phase == BolusLedgerPhase.DELIVERING ||
                phase == BolusLedgerPhase.DELIVERING ||
                existing.phase == BolusLedgerPhase.FINISHED -> BolusLedgerPhase.DELIVERING
            else -> phase
        }
        val stillFinished = existing.phase == BolusLedgerPhase.FINISHED && extendedTerminalLanded
        episodes[bolusId] = existing.copy(
            phase = nextPhase,
            lastSeenAtMillis = now,
            requestedMilliUnits = existing.requestedMilliUnits
                ?: requestedMilliUnits.takeIf { it > 0 },
            extendedDurationSec = durationSec,
            extendedRequestedMilliUnits = requestedMilliUnits.takeIf { it > 0 }
                ?: existing.extendedRequestedMilliUnits,
            // 47 证明延展还在输；必须清掉 45 立即段结束留下的空态计时，
            // 否则 60 秒后会把一笔数小时的延展误收成「未确认结束」。
            emptySinceMillis = null,
            terminalAtMillis = if (stillFinished) existing.terminalAtMillis else null,
            terminalStatusId = if (stillFinished) existing.terminalStatusId else null,
        )
    }

    /**
     * 喂入 `LastBolusStatusResponse`（V1）或 `LastBolusStatusV2Response`（V2）。
     *
     * @param requestedMilliUnits 仅 V2 提供；V1 传 null
     * @param extendedDurationSec `extendedBolusDuration`，> 0 才判定延展
     * @param reportedAtMillis 泵侧记录的完成时刻（已换算本地时区）；用于补录窗口判定与展示。
     *   null 表示调用方拿不到泵时间，按 [now] 处理。
     */
    fun onLastBolusStatus(
        bolusId: Int,
        bolusStatusId: Int,
        deliveredMilliUnits: Long,
        requestedMilliUnits: Long?,
        extendedDurationSec: Long,
        now: Long,
        reportedAtMillis: Long? = null,
    ) {
        if (bolusId == 0) return

        val existing = episodes[bolusId]
        val endedAt = reportedAtMillis ?: now
        val isExtendedLeg = extendedDurationSec > 0L

        // 只有延展腿终态才清「47 活跃 id」；立即腿的 -91（ext=0）在双波里先到，
        // 绝不能把仍在跑的延展段当成已结束（真机 7011）。
        if (activeExtendedBolusId == bolusId && isExtendedLeg) {
            activeExtendedBolusId = null
        }

        // 从未见过开笔（App 中途启动 / 抓取晚到）：只在「刚结束」时补录。
        if (existing == null) {
            if (reportedAtMillis != null && now - reportedAtMillis > adoptTerminalWithinMs) return
            episodes[bolusId] = LedgerEntry(
                key = keyOf(bolusId),
                bolusId = bolusId,
                phase = BolusLedgerPhase.FINISHED,
                requestedMilliUnits = requestedMilliUnits?.takeIf { it > 0 },
                deliveredMilliUnits = deliveredMilliUnits.takeIf { it > 0 },
                startedAtMillis = endedAt,
                lastSeenAtMillis = now,
                terminalAtMillis = endedAt,
                terminalStatusId = bolusStatusId.takeIf { isKnownTerminal(it) },
                extendedDurationSec = extendedDurationSec,
                immediateRequestedMilliUnits = requestedMilliUnits?.takeIf { !isExtendedLeg && it > 0 },
                immediateDeliveredMilliUnits = deliveredMilliUnits.takeIf { !isExtendedLeg && it > 0 },
                immediateLegDoneAtMillis = endedAt.takeIf { !isExtendedLeg },
                extendedRequestedMilliUnits = requestedMilliUnits?.takeIf { isExtendedLeg && it > 0 },
                extendedDeliveredMilliUnits = deliveredMilliUnits.takeIf { isExtendedLeg && it > 0 },
                extendedLegDoneAtMillis = endedAt.takeIf { isExtendedLeg },
            )
            evictIfNeeded()
            return
        }

        // 已经落定过：重复立即腿不改变终态；迟到的延展腿终态要纠正
        // terminalAt / delivered / isExtended（流水原来停在 01:00 的直接原因）。
        if (existing.terminalStatusId != null) {
            val correctExtendedTerminal = isExtendedLeg &&
                existing.extendedDurationSec > 0 &&
                existing.extendedLegDoneAtMillis == null
            episodes[bolusId] = existing.copy(
                lastSeenAtMillis = now,
                deliveredMilliUnits = maxOfNullable(existing.deliveredMilliUnits, deliveredMilliUnits),
                requestedMilliUnits = existing.requestedMilliUnits
                    ?: requestedMilliUnits?.takeIf { it > 0 },
                terminalAtMillis = if (correctExtendedTerminal) endedAt else existing.terminalAtMillis,
                extendedLegDoneAtMillis = if (correctExtendedTerminal) endedAt else existing.extendedLegDoneAtMillis,
                extendedDeliveredMilliUnits = if (isExtendedLeg) {
                    maxOfNullable(existing.extendedDeliveredMilliUnits, deliveredMilliUnits)
                } else {
                    existing.extendedDeliveredMilliUnits
                },
                extendedRequestedMilliUnits = if (isExtendedLeg) {
                    existing.extendedRequestedMilliUnits ?: requestedMilliUnits?.takeIf { it > 0 }
                } else {
                    existing.extendedRequestedMilliUnits
                },
                repeatCount = existing.repeatCount + 1,
            )
            return
        }

        val knownTerminal = isKnownTerminal(bolusStatusId)
        if (!knownTerminal) {
            episodes[bolusId] = existing.copy(
                phase = BolusLedgerPhase.UNKNOWN,
                lastSeenAtMillis = now,
                terminalAtMillis = endedAt,
                terminalStatusId = null,
                emptySinceMillis = null,
            )
            return
        }

        // 双波立即腿：只更新立即段，episode 保持 DELIVERING，等延展腿终态再 FINISHED。
        if (!isExtendedLeg && existing.extendedDurationSec > 0L) {
            episodes[bolusId] = existing.copy(
                phase = BolusLedgerPhase.DELIVERING,
                lastSeenAtMillis = now,
                immediateRequestedMilliUnits = requestedMilliUnits?.takeIf { it > 0 }
                    ?: existing.immediateRequestedMilliUnits,
                immediateDeliveredMilliUnits = deliveredMilliUnits.takeIf { it > 0 }
                    ?: existing.immediateDeliveredMilliUnits,
                immediateLegDoneAtMillis = endedAt,
                emptySinceMillis = null,
            )
            return
        }

        // 延展腿终态 / 普通大剂量终态：整笔到此收尾。
        episodes[bolusId] = existing.copy(
            phase = BolusLedgerPhase.FINISHED,
            lastSeenAtMillis = now,
            terminalAtMillis = endedAt,
            terminalStatusId = bolusStatusId,
            deliveredMilliUnits = maxOfNullable(existing.deliveredMilliUnits, deliveredMilliUnits),
            requestedMilliUnits = existing.requestedMilliUnits
                ?: requestedMilliUnits?.takeIf { it > 0 },
            extendedDurationSec = if (extendedDurationSec > 0) extendedDurationSec else existing.extendedDurationSec,
            emptySinceMillis = null,
            immediateRequestedMilliUnits = if (isExtendedLeg) existing.immediateRequestedMilliUnits else
                (requestedMilliUnits?.takeIf { it > 0 } ?: existing.immediateRequestedMilliUnits),
            immediateDeliveredMilliUnits = if (isExtendedLeg) existing.immediateDeliveredMilliUnits else
                (deliveredMilliUnits.takeIf { it > 0 } ?: existing.immediateDeliveredMilliUnits),
            immediateLegDoneAtMillis = if (isExtendedLeg) existing.immediateLegDoneAtMillis else endedAt,
            extendedRequestedMilliUnits = if (isExtendedLeg) {
                requestedMilliUnits?.takeIf { it > 0 } ?: existing.extendedRequestedMilliUnits
            } else {
                existing.extendedRequestedMilliUnits
            },
            extendedDeliveredMilliUnits = if (isExtendedLeg) {
                deliveredMilliUnits.takeIf { it > 0 } ?: existing.extendedDeliveredMilliUnits
            } else {
                existing.extendedDeliveredMilliUnits
            },
            extendedLegDoneAtMillis = if (isExtendedLeg) endedAt else existing.extendedLegDoneAtMillis,
        )
    }

    /**
     * 宽限期扫描：空态后 [terminalGraceMs] 内没有终态 → 收成「未确认结束」。
     * 迟到的终态在 [onLastBolusStatus] 里回填同一笔（phase 由 UNKNOWN 升为 FINISHED）。
     */
    fun sweep(now: Long) {
        val changed = episodes.values
            .filter { entry ->
                val emptySince = entry.emptySinceMillis
                entry.isOngoing && emptySince != null && now - emptySince >= terminalGraceMs
            }
        changed.forEach { entry ->
            episodes[entry.bolusId] = entry.copy(
                phase = BolusLedgerPhase.UNKNOWN,
                terminalAtMillis = now,
                terminalStatusId = null,
                lastSeenAtMillis = maxOf(entry.lastSeenAtMillis, entry.emptySinceMillis ?: now),
                emptySinceMillis = null,
            )
        }

        // 过期清理：半小时一次即可；进行中的笔永不删除。
        if (now - lastPurgeAtMillis >= purgeIntervalMs) {
            lastPurgeAtMillis = now
            purgeExpired(now)
        }
    }

    /** 丢弃结束时间早于 `now - retentionMs` 的已终态条目。 */
    private fun purgeExpired(now: Long) {
        val cutoff = now - retentionMs
        episodes.values
            .filterNot { it.isOngoing }
            .filter { it.sortAtMillis < cutoff }
            .forEach { episodes.remove(it.bolusId) }
    }

    /** 已终态的按终态时刻倒序；进行中的由 UI 另行置顶。 */
    fun snapshot(): List<LedgerEntry> = episodes.values.sortedByDescending { it.sortAtMillis }

    fun hasEpisode(bolusId: Int): Boolean = episodes.containsKey(bolusId)

    private fun isKnownTerminal(statusId: Int): Boolean = statusId in KNOWN_TERMINALS

    private fun evictIfNeeded() {
        if (episodes.size <= maxEpisodes) return
        // 永不淘汰进行中的笔；其余按终态时刻从旧到新淘汰。
        val finished = episodes.values.filterNot { it.isOngoing }
        finished.sortedBy { it.sortAtMillis }
            .take(episodes.size - maxEpisodes)
            .forEach { episodes.remove(it.bolusId) }
    }

    private fun maxOfNullable(current: Long?, candidate: Long): Long? {
        if (candidate <= 0) return current
        return if (current == null) candidate else maxOf(current, candidate)
    }

    companion object {
        /** `CurrentBolusStatus` 的 id。 */
        const val STATUS_ALREADY_DELIVERED_OR_INVALID = 0
        const val STATUS_DELIVERING = 1
        const val STATUS_REQUESTING = 2

        /** `BolusStatus` 的全部已知终态。 */
        val KNOWN_TERMINALS = BolusTerminalStatus.USER_CANCELLED..BolusTerminalStatus.PLGS

        /** 空态→终态的实测值：20 s（6 U）与 35 s（14 U）；60 s 留两倍余量。 */
        const val DEFAULT_TERMINAL_GRACE_MS = 60_000L

        const val DEFAULT_MAX_EPISODES = 20

        /** 补录窗口：只认 10 分钟内结束、但没看到开笔的笔。 */
        const val DEFAULT_ADOPT_TERMINAL_MS = 600_000L

        /** 保留窗口：72 小时；超过即从内存丢弃。 */
        const val DEFAULT_RETENTION_MS = 72L * 60 * 60 * 1000

        /** 过期清理间隔：30 分钟。 */
        const val DEFAULT_PURGE_INTERVAL_MS = 30L * 60 * 1000

        fun keyOf(bolusId: Int) = "BOLUS:$bolusId"
    }
}
