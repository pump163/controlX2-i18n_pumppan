package com.pumppan.controlx2.scheduled

import android.content.Context
import com.jwoglom.controlx2.R
import com.pumppan.controlx2.PumppanPrefs
import com.pumppan.controlx2.bolus.state.BolusDoseIssue
import com.pumppan.controlx2.bolus.state.BolusDoseRules
import com.pumppan.controlx2.bolus.state.BolusDoseSegment
import com.pumppan.controlx2.bolus.state.BolusLimits
import com.pumppan.controlx2.bolus.state.PumpSafetyLimits
import com.pumppan.controlx2.ledger.BolusStartObservation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID

/**
 * 定时大剂量的运行时外壳：把纯状态机 [ScheduledBolusChain] 接到
 * 闹钟（[ScheduledBolusAlarms]）与通知。活跃链只存在于本进程内存。
 *
 * **发送触发点只有一个**：状态机进入 `SENDING` 后由这里调用
 * [installSender] 注册的发送器（[ScheduledBolusSender.preflightAndSend]）。
 * 因此「自动模式到点」与「确认模式确认完、等到点」走完全相同的执行路径，
 * UI 不再自己判断到点、也不再自己发 `-98`。
 */
object ScheduledBolusRuntime {

    private val lock = Any()
    private var planValue: ScheduledPlan? = null
    private var snapshotValue: ScheduledBolusChain.Snapshot? = null

    /** 进程级发送器；由 Application 注册，保证闹钟唤醒进程时也能发。 */
    private var senderScope: CoroutineScope? = null
    private var senderAction: (suspend (Long) -> ScheduledBolusSender.SendResult)? = null
    private var cancelAction: ((Int) -> Unit)? = null
    private var sendInFlight = false
    /** 上一次发送尝试时刻；宽限期内按固定间隔重试，避免界面 1s tick 把 BLE 打满。 */
    private var lastSendAttemptAtMillis = 0L

    /**
     * 已排程的事后提醒：链内下标 → 触发时刻。
     *
     * 事后提醒（进食 / 测餐后血糖）锚到本笔自己的开始证据；本笔开始前锚点未知，
     * 开始证据到来后再排。用这个表避免每秒 tick 把已贴出的提醒通知撤掉、
     * 也避免提醒闹钟每秒取消重排造成抖动。
     */
    private val reminderArmedAtMillis = mutableMapOf<Int, Long>()

    private const val SEND_RETRY_INTERVAL_MS = 30_000L

    fun currentPlan(): ScheduledPlan? = synchronized(lock) { planValue }

    fun currentSnapshot(): ScheduledBolusChain.Snapshot? = synchronized(lock) { snapshotValue }

    /**
     * 注册到点发送器。只负责「进入 SENDING 后怎么发」，不改变状态机口径。
     * 重复注册直接覆盖（Activity 重建时不会堆出第二条发送链）。
     */
    fun installSender(
        scope: CoroutineScope,
        action: suspend (doseMilliunits: Long) -> ScheduledBolusSender.SendResult,
    ) {
        synchronized(lock) {
            senderScope = scope
            senderAction = action
        }
    }

    fun clearSender() {
        synchronized(lock) {
            senderScope = null
            senderAction = null
            cancelAction = null
        }
    }

    /** 宽限结束撤销本笔用；与发送器分开注册，避免把「发送」和「撤销」混成一个入口。 */
    fun installCancelAction(action: (bolusId: Int) -> Unit) {
        synchronized(lock) { cancelAction = action }
    }

    private fun shouldRetrySend(
        snapshot: ScheduledBolusChain.Snapshot,
        now: Long,
        config: ScheduledBolusConfig,
    ): Boolean {
        if (snapshot.state != ScheduledBolusChain.State.SENDING) return false
        val run = snapshot.currentRun ?: return false
        // 已经登记 bolusId / 已交出 -98 / 已有开始证据，任何情况都不再重发。
        if (run.bolusId != null || run.sentAtMillis != null || run.startedAtMillis != null) return false
        if (sendInFlight || now < snapshot.dueAtMillis) return false
        if (now >= snapshot.dueAtMillis + config.reconnectGraceMs) return false
        return now - lastSendAttemptAtMillis >= SEND_RETRY_INTERVAL_MS
    }

    private fun requestCancel(bolusId: Int) {
        val action = synchronized(lock) { cancelAction }
        action?.invoke(bolusId)
    }

    /**
     * 进程重启/被杀后只清理升级前遗留的闹钟、通知和链现场；不恢复、不补发、不续跑后续胰岛素笔。
     */
    fun resetAfterProcessDeath(context: Context) {
        val existingState = synchronized(lock) { snapshotValue?.state?.name }
        synchronized(lock) {
            planValue = null
            snapshotValue = null
        }
        Timber.w("scheduled reset: reason=process-start existingState=%s", existingState)
        PumppanPrefs.clearLegacyScheduledChainState(context)
        reminderArmedAtMillis.clear()
        ScheduledBolusAlarms.cancel(context)
        ScheduledBolusAlarms.cancelReminders(context)
        ScheduledBolusNotifications.cancel(context)
        ScheduledBolusNotifications.cancelReminders(context)
        ScheduledBolusNotifications.cancelLegacyDue(context)
    }

    /**
     * 建立预约（首笔仍由用户手动打）：只在内存建立链并安排闹钟，不进入倒数的链状态。
     * 返回校验问题；非空即未建立。
     */
    fun arm(
        context: Context,
        plan: ScheduledPlan,
        now: Long = System.currentTimeMillis(),
    ): List<PlanIssue> {
        val config = ScheduledBolusConfig.load(context)
        val limits = limitsFor(context)
        val issues = plan.validate(config, limits, now)
        if (issues.isNotEmpty()) return issues

        val resolved = plan.resolvedLinks()
        val idle = ScheduledBolusChain.Snapshot(
            chainId = UUID.randomUUID().toString(),
            state = ScheduledBolusChain.State.IDLE,
            runs = resolved.map { ScheduledBolusChain.LinkRun(it) },
            // 槽位口径：IDLE 时 due/anchor 都指「首笔的计划时刻」，
            // runs[0] 是第 2 笔，不能拿它当基准（否则第 2/3 行整体前移一格）。
            anchorAtMillis = plan.firstAtMillis,
            dueAtMillis = plan.firstAtMillis,
        )
        synchronized(lock) {
            planValue = plan
            snapshotValue = idle
        }
        Timber.i(
            "scheduled armed: chainId=%s firstAt=%d firstDose=%d links=%d",
            idle.chainId,
            plan.firstAtMillis,
            plan.firstDoseMilliunits,
            plan.links.size,
        )
        scheduleNext(context, now)
        return emptyList()
    }

    /**
     * 首笔 `-98` 已经交出（拿到 bolusId）后立刻把链从 IDLE 起进 COUNTING。
     *
     * 为什么不依赖 `onStartObservation`：小剂量（0.05 U）可能在两次状态轮询之间就输完，
     * 泵侧永远不出现 DELIVERING，链收不到「开始证据」就会一直 IDLE，最后被判 MISSED
     * （真机 2026-11-13 23:04 复现：首笔实际已成功，界面却「未开始 0/3」并中止）。
     *
     * 口径：锚点 = 本机交出 `-98` 的时刻（已发出），不是泵的输注开始时刻；
     * 首笔 bolusId 记入 `knownBolusIds`，泵回放这笔时不会被判外来大剂量。
     */
    fun startAfterFirstSend(
        context: Context,
        firstBolusId: Int,
        sentAtMillis: Long = System.currentTimeMillis(),
        expectedDoseMilliunits: Long? = null,
    ): Boolean {
        val config = ScheduledBolusConfig.load(context)
        var crossingMidnight = false
        synchronized(lock) {
            val snapshot = snapshotValue ?: return false
            val plan = planValue ?: return false
            if (snapshot.state != ScheduledBolusChain.State.IDLE) return false
            // 发送器在交出 `-98` 前先认领首笔：只有真正发出去的那笔剂量与计划一致，
            // 才允许把链推进到 COUNTING。剂量对不上时保持 IDLE，让流水按外来笔处理。
            if (expectedDoseMilliunits != null && expectedDoseMilliunits != plan.firstDoseMilliunits) {
                return false
            }
            val resolved = plan.resolvedLinks()
            if (resolved.isEmpty()) return false
            // 2026-11-20：默认走「到点自动输注」；调试页开关打开 = 免确认自动，
            // 关闭 = 在 T−N 到到点之间要求两次确认，确认完仍由到点统一触发发送。
            val requireConfirmation = !PumppanPrefs.scheduledAutoSend(context)
            val started = ScheduledBolusChain.start(
                chainId = snapshot.chainId,
                links = resolved,
                anchorAtMillis = sentAtMillis,
                config = config,
                now = sentAtMillis,
                firstBolusId = firstBolusId,
                firstSentAtMillis = sentAtMillis,
                requireConfirmation = requireConfirmation,
            )
            val nextMidnight = java.time.Instant.ofEpochMilli(sentAtMillis)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault())
                .toInstant().toEpochMilli()
            if (started.projectedLastDueAtMillis() >= nextMidnight) {
                crossingMidnight = true
            } else {
                snapshotValue = started
                scheduleNext(context, sentAtMillis)
            }
        }
        if (crossingMidnight) {
            cancel(context, ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT)
            return false
        }
        // 用户 2026-11-20：整条链只保留一条通知，文案随状态变化；
        // 发起后先显示「第 2 笔将在 HH:mm 输注 X U」。
        refreshNotification(context)
        return true
    }

    /** 用户主动取消（通知上的「取消」也走这里）：整链作废并说清剩余笔数。 */
    fun cancel(
        context: Context,
        reason: ScheduledBolusChain.AbortReason = ScheduledBolusChain.AbortReason.USER_CANCELLED,
        now: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            val snapshot = snapshotValue ?: return
            if (snapshot.isTerminal) return
            val aborted = ScheduledBolusChain.abort(snapshot, reason)
            snapshotValue = aborted
            Timber.w(
                "scheduled abort: reason=%s chainId=%s index=%d",
                reason,
                snapshot.chainId,
                snapshot.index,
            )
            reminderArmedAtMillis.clear()
            ScheduledBolusAlarms.cancel(context)
            ScheduledBolusAlarms.cancelReminders(context)
            ScheduledBolusNotifications.cancelReminders(context)
            notifyAbort(context, aborted, reason)
        }
    }

    /** 第一次确认；只在该笔处于提醒态时有效。确认后刷新同一条通知。 */
    fun confirm(context: Context, now: Long = System.currentTimeMillis()) {
        val config = ScheduledBolusConfig.load(context)
        mutate(context) { snapshot ->
            ScheduledBolusChain.confirm(snapshot, now, config).also { after ->
                if (after.state == ScheduledBolusChain.State.WARNING) scheduleNext(context, now)
            }
        }
        refreshNotification(context)
    }

    /** 第二次确认：确认后进入 ARMED，等到点再自动发送。 */
    fun secondConfirm(context: Context, now: Long = System.currentTimeMillis()) {
        val config = ScheduledBolusConfig.load(context)
        mutate(context) { snapshot ->
            ScheduledBolusChain.secondConfirm(snapshot, now, config).also { after ->
                // 两次确认后进入 ARMED：不再改期，直接按当前 due 排到点闹钟，
                // 到点由 dispatchDue 自动发送（不再需要用户第三次操作）。
                if (after.state == ScheduledBolusChain.State.ARMED) scheduleNext(context, now)
            }
        }
        refreshNotification(context)
    }

    /** `-94` 已拿到 bolusId：登记白名单，供流水观测认领。 */
    fun registerPermission(context: Context, bolusId: Int, now: Long = System.currentTimeMillis()) {
        mutate(context) { snapshot -> ScheduledBolusChain.registerPermission(snapshot, bolusId, now) }
    }

    /**
     * 运行中修改**尚未开始**的后续笔（剂量 / 相对间隔 / 绝对时刻）。
     *
     * 只允许在 IDLE / COUNTING / NOTIFIED：一旦进入 ALERTING（到点提醒）就锁死，
     * 避免「界面改了、链还按老值发」。改到当前这笔时重算 due 并重排闹钟。
     *
     * @return 是否真的写入了变更
     */
    fun editPending(
        context: Context,
        linkIndex: Int,
        doseMilliunits: Long? = null,
        intervalMs: Long? = null,
        absoluteAtMillis: Long? = null,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        synchronized(lock) {
            val plan = planValue ?: return false
            val snapshot = snapshotValue ?: return false
            if (snapshot.isTerminal) return false
            // linkIndex = -1 是首笔：只有 IDLE（首笔还没交出去）时允许改剂量。
            // 以前这里直接按 runs 下标校验，首笔修改永远被拒，界面输入框和
            // plan.firstDoseMilliunits 会各说各话——首笔按旧剂量发出去后，
            // 流水拿真实回显和旧计划比对，就会误判 FOREIGN_BOLUS。
            val firstSlot = linkIndex == -1
            if (!firstSlot && linkIndex !in plan.links.indices) return false
            // 已开始/已执行过的笔不改。
            if (!firstSlot && linkIndex < snapshot.index) return false

            // 锁定期按「这一笔自己的通知时刻」算，而不是整条链的状态：
            // 第 2 笔进入提醒/确认时，第 3 笔只要还没到 (due - advanceNotice) 就仍可改
            // （真机 23:27 复现：第 2 笔输注中时第 3 笔被整体灰化，用户还没到锁定期）。
            val config = ScheduledBolusConfig.load(context)
            val dueOfLink = if (firstSlot) {
                // 首笔一旦开始（COUNTING 及之后）就锁死，不能再改。
                if (snapshot.state != ScheduledBolusChain.State.IDLE) return false
                snapshot.dueAtMillis
            } else if (linkIndex == snapshot.index) {
                snapshot.dueAtMillis
            } else {
                var due = snapshot.dueAtMillis
                for (i in (snapshot.index + 1)..linkIndex) {
                    due = snapshot.runs[i].link.absoluteAtMillis
                        ?: (due + snapshot.runs[i].link.delayAfterPreviousMs)
                }
                due
            }
            if (now + config.advanceNoticeMs >= dueOfLink) return false

            // 已 arm 的计划也必须重新守上限：界面/预设/外部调用传进来的剂量
            // 不能绕过泵实际 Max Bolus（如 20U），也要守机型最小剂量与输注步进。
            val limits = limitsFor(context)
            if (doseMilliunits != null && !isValidBolusDose(doseMilliunits, limits)) {
                return false
            }

            var updatedPlan = plan
            if (doseMilliunits != null) {
                updatedPlan = updatedPlan.withDose(linkIndex, doseMilliunits)
            }
            if (intervalMs != null && intervalMs >= 0) {
                updatedPlan = updatedPlan.withInterval(linkIndex, intervalMs)
            }
            if (absoluteAtMillis != null) {
                updatedPlan = updatedPlan.withAbsoluteAt(linkIndex, absoluteAtMillis)
            }
            if (updatedPlan == plan) return false

            return applyPlanLocked(context, updatedPlan, now).isEmpty()
        }
    }

    /**
     * 第三阶段「应用」：把整条草稿链一次性落到运行时。
     *
     * 和逐字 `editPending` 不同，这里先对**整条链**做一次校验：
     * - 首笔与已完成/已锁定笔不允许改（`LinkLocked`）；
     * - 当前笔与后续笔从真实锚点顺推，相邻仍必须 ≥ `minLinkIntervalMs`；
     * - 任何一笔非法都不写入，界面保持原状。
     */
    fun applyPendingPlan(
        context: Context,
        updatedPlan: ScheduledPlan,
        now: Long = System.currentTimeMillis(),
    ): List<PlanIssue> = synchronized(lock) {
        applyPlanLocked(context, updatedPlan, now)
    }

    private fun applyPlanLocked(
        context: Context,
        updatedPlan: ScheduledPlan,
        now: Long,
    ): List<PlanIssue> {
        val plan = planValue ?: return emptyList()
        val snapshot = snapshotValue ?: return emptyList()
        if (snapshot.isTerminal) return emptyList()
        val config = ScheduledBolusConfig.load(context)
        val limits = limitsFor(context)

        val issues = validatePendingChanges(
            plan = plan,
            updatedPlan = updatedPlan,
            snapshot = snapshot,
            config = config,
            limits = limits,
            now = now,
        )
        if (issues.isNotEmpty()) return issues

        val anchoredPlan = if (snapshot.state == ScheduledBolusChain.State.IDLE) {
            updatedPlan
        } else {
            updatedPlan.copy(
                firstAtMillis = snapshot.firstStartedAtMillis ?: snapshot.anchorAtMillis,
            )
        }
        val chainAnchor = if (snapshot.index == 0) {
            snapshot.firstStartedAtMillis ?: snapshot.anchorAtMillis
        } else {
            snapshot.anchorAtMillis
        }
        val resolved = anchoredPlan.resolvedLinks()
        val runs = snapshot.runs.mapIndexed { index, run ->
            if (index >= snapshot.index) run.copy(link = resolved[index]) else run
        }
        val due = if (snapshot.state == ScheduledBolusChain.State.IDLE) {
            snapshot.dueAtMillis
        } else {
            val current = resolved[snapshot.index]
            current.absoluteAtMillis ?: (chainAnchor + current.delayAfterPreviousMs)
        }
        val next = snapshot.copy(
            runs = runs,
            dueAtMillis = due,
            state = if (snapshot.state == ScheduledBolusChain.State.NOTIFIED &&
                due > now + config.advanceNoticeMs
            ) {
                ScheduledBolusChain.State.COUNTING
            } else {
                snapshot.state
            },
            lastNotifiedAtMillis = if (snapshot.state == ScheduledBolusChain.State.NOTIFIED &&
                due > now + config.advanceNoticeMs
            ) {
                null
            } else {
                snapshot.lastNotifiedAtMillis
            },
        )
        planValue = anchoredPlan
        snapshotValue = next
        reminderArmedAtMillis.clear()
        scheduleNext(context, now)
        refreshNotification(context)
        return emptyList()
    }

    private fun validatePendingChanges(
        plan: ScheduledPlan,
        updatedPlan: ScheduledPlan,
        snapshot: ScheduledBolusChain.Snapshot,
        config: ScheduledBolusConfig,
        limits: BolusLimits,
        now: Long,
    ): List<PlanIssue> {
        if (updatedPlan.totalCount != plan.totalCount) {
            return listOf(
                if (updatedPlan.totalCount < plan.totalCount) {
                    PlanIssue.TooFewLinks(plan.totalCount)
                } else {
                    PlanIssue.TooManyLinks(plan.totalCount)
                },
            )
        }
        if (updatedPlan.firstDoseMilliunits != plan.firstDoseMilliunits) {
            if (snapshot.state != ScheduledBolusChain.State.IDLE) {
                return listOf(PlanIssue.LinkLocked(1))
            }
            if (updatedPlan.firstDoseMilliunits > Int.MAX_VALUE.toLong()) {
                return listOf(PlanIssue.DoseOutOfRange(1))
            }
            val check = BolusDoseRules.check(
                milliunits = updatedPlan.firstDoseMilliunits.toInt(),
                segment = BolusDoseSegment.TOTAL,
                limits = limits,
            )
            when (check.issue) {
                null -> Unit
                BolusDoseIssue.NEGATIVE,
                BolusDoseIssue.BELOW_MINIMUM,
                BolusDoseIssue.ABOVE_MAXIMUM -> return listOf(PlanIssue.DoseOutOfRange(1))
                BolusDoseIssue.NOT_ALIGNED ->
                    return listOf(PlanIssue.DoseOffIncrement(1, limits.bolusIncrementMilliunits))
            }
        }

        // 已完成的笔（下标 < snapshot.index）一个字节都不许动。
        for (index in 0 until snapshot.index) {
            if (updatedPlan.links[index] != plan.links[index]) {
                return listOf(PlanIssue.LinkLocked(index + 2))
            }
        }

        val chainAnchor = if (snapshot.index == 0) {
            snapshot.firstStartedAtMillis ?: snapshot.anchorAtMillis
        } else {
            snapshot.anchorAtMillis
        }
        // 改动是否已经进入 T−N 锁定期：原时刻或改后时刻任一落入锁定期都拒绝。
        // 只改剂量、不改时刻也算修改；前一笔改动把后续笔整体推远也算后续笔被改。
        if (snapshot.state != ScheduledBolusChain.State.IDLE) {
            var originalAt = chainAnchor
            var updatedAt = chainAnchor
            for (index in snapshot.index until plan.links.size) {
                val original = plan.links[index]
                originalAt = original.absoluteAtMillis ?: (originalAt + original.delayAfterPreviousMs)
                val link = updatedPlan.links[index]
                val at = link.absoluteAtMillis ?: (updatedAt + link.delayAfterPreviousMs)
                val changed = link != original || at != originalAt
                if (changed &&
                    isScheduledEditLocked(originalAt, at, now, config.advanceNoticeMs)
                ) {
                    return listOf(PlanIssue.LinkLocked(index + 2))
                }
                updatedAt = at
            }
        }

        return updatedPlan.validateLocked(
            config = config,
            limits = limits,
            anchorAtMillis = chainAnchor,
            now = now,
            fromLinkIndex = snapshot.index,
        )
    }

    /** 提前结束（权限失败 / 明确拒绝）：整链作废。 */
    fun abort(context: Context, reason: ScheduledBolusChain.AbortReason) {
        cancel(context, reason)
    }

    /**
     * 收尾已终止的链（中止 / 完成），让界面回到可新建计划的状态。
     *
     * 终止快照若留在内存里，界面会一直显示红卡，而「下一步」只在 snapshot == null 时渲染，
     * 于是用户被锁在终止态、无法开始新的一条链（真机 23:29 复现）。这里把内存也清掉。
     */
    fun dismiss(context: Context) {
        synchronized(lock) {
            snapshotValue = null
            planValue = null
        }
        PumppanPrefs.clearLegacyScheduledChainState(context)
        reminderArmedAtMillis.clear()
        ScheduledBolusAlarms.cancel(context)
        ScheduledBolusAlarms.cancelReminders(context)
        ScheduledBolusNotifications.cancel(context)
        ScheduledBolusNotifications.cancelReminders(context)
        ScheduledBolusNotifications.cancelLegacyDue(context)
    }

    private inline fun mutate(
        context: Context,
        block: (ScheduledBolusChain.Snapshot) -> ScheduledBolusChain.Snapshot,
    ) {
        synchronized(lock) {
            val snapshot = snapshotValue ?: return
            if (snapshot.isTerminal) return
            val after = block(snapshot)
            if (after == snapshot) return
            snapshotValue = after
                if (after.isTerminal) {
                reminderArmedAtMillis.clear()
                ScheduledBolusAlarms.cancel(context)
                ScheduledBolusAlarms.cancelReminders(context)
                ScheduledBolusNotifications.cancelReminders(context)
                notifyAbort(context, after, after.abortReason)
            }
        }
    }

    /** 闹钟/界面的统一推进入口；只有状态发生变化才发通知。 */
    fun tick(context: Context, now: Long = System.currentTimeMillis()) {
        val config = ScheduledBolusConfig.load(context)
        var dispatch = false
        synchronized(lock) {
            val snapshot = snapshotValue ?: return
            if (snapshot.isTerminal) return
            val plan = planValue ?: return
            val before = snapshot

            // 已进入 SENDING（-98 已发出 / 正在重试）但迟迟等不到泵的「开始」证据：
            // 宽限期内保持链，允许重连后由流水认领；宽限结束仍无证据才撤销本笔并作废。
            // 宽限从「本机交出 -98」起算：连接晚恢复时按到点起算会把刚发出的笔误判死。
            val sendingRun = snapshot.currentRun
            val graceDeadline = (sendingRun?.sentAtMillis ?: snapshot.dueAtMillis) + config.reconnectGraceMs
            if (snapshot.state == ScheduledBolusChain.State.SENDING &&
                sendingRun?.startedAtMillis == null &&
                now >= graceDeadline &&
                !sendInFlight
            ) {
                // 只撤销「已交出 -98」的笔；从未发出的不需要取消。
                sendingRun?.bolusId?.let { requestCancel(it) }
                val expired = ScheduledBolusChain.abort(
                    snapshot,
                    ScheduledBolusChain.AbortReason.GRACE_EXPIRED,
                )
                snapshotValue = expired
                        reminderArmedAtMillis.clear()
                ScheduledBolusAlarms.cancel(context)
                ScheduledBolusAlarms.cancelReminders(context)
                ScheduledBolusNotifications.cancelReminders(context)
                ScheduledBolusNotifications.cancelLegacyDue(context)
                notifyAbort(context, expired, expired.abortReason)
                return@synchronized
            }

            val after = when (snapshot.state) {
                // 首笔尚未开始：只负责「该打了」提醒与过期作废。
                ScheduledBolusChain.State.IDLE -> {
                    when {
                        now >= plan.firstAtMillis + config.confirmTimeoutMs ->
                            ScheduledBolusChain.abort(snapshot, ScheduledBolusChain.AbortReason.MISSED)

                        now >= plan.firstAtMillis - config.advanceNoticeMs &&
                            snapshot.lastNotifiedAtMillis == null ->
                            snapshot.copy(lastNotifiedAtMillis = now)

                        else -> snapshot
                    }
                }

                else -> ScheduledBolusChain.reconcileMissed(
                    ScheduledBolusChain.tick(snapshot, now, config),
                    now,
                    config,
                )
            }

            if (after == before) {
                // 状态没变也要保证下一条闹钟在（防厂商清理后丢失）。
                // SENDING 且还没发出：宽限期内按 30s 节奏重试，不因一次断连就把链判死。
                dispatch = shouldRetrySend(after, now, config)
                scheduleNext(context, now)
                return@synchronized
            }
            snapshotValue = after
    
            if (after.isTerminal) {
                reminderArmedAtMillis.clear()
                ScheduledBolusAlarms.cancel(context)
                ScheduledBolusAlarms.cancelReminders(context)
                ScheduledBolusNotifications.cancelReminders(context)
                ScheduledBolusNotifications.cancelLegacyDue(context)
                notifyAbort(context, after, after.abortReason)
                return@synchronized
            }

            // 状态切换（倒计时 / 已锁定 / 待确认 / 已确认 / 发送中 / 已开始）
            // 只改同一条通知的文案，不再另发一条；仅在状态真正变化时写一次，避免每秒重复 notify。
            if (after.state != before.state) {
                ScheduledBolusNotifications.showChain(context, after)
            }

            // 到点：状态机已进入 SENDING，触发唯一发送入口；通知文案由上方统一刷新。
            // 已进入 SENDING 但一次 preflight 因断连失败，也在宽限内按节奏重试。
            if (after.state == ScheduledBolusChain.State.SENDING &&
                (before.state != ScheduledBolusChain.State.SENDING ||
                    shouldRetrySend(after, now, config))
            ) {
                dispatch = true
            }
            scheduleNext(context, now)
        }
        if (dispatch) dispatchDue(context)
    }

    /**
     * 把链快照同步到唯一一条通知。
     *
     * 终态/IDLE 直接撤通知；其余状态由 [ScheduledBolusNotifications.showChain] 选文案。
     */
    private fun refreshNotification(context: Context) {
        val snapshot = synchronized(lock) { snapshotValue } ?: return
        ScheduledBolusNotifications.showChain(context, snapshot)
    }

    /**
     * 进入 `SENDING` 后的唯一发送入口。
     *
     * `-94` 拿到 bolusId 后先登记白名单（R22 时序），再等流水认领；
     * 已交出 `-98` 后绝不重发（防重复给药）；只有「还没交出去」的链路/权限失败
     * 才在宽限期内按 [SEND_RETRY_INTERVAL_MS] 重试。
     */
    private fun dispatchDue(context: Context) {
        val action: suspend (Long) -> ScheduledBolusSender.SendResult
        val scope: CoroutineScope
        val dose: Long
        synchronized(lock) {
            val snapshot = snapshotValue ?: return
            if (snapshot.state != ScheduledBolusChain.State.SENDING) return
            if (snapshot.currentRun?.bolusId != null) return
            if (sendInFlight) return
            action = senderAction ?: return
            scope = senderScope ?: return
            dose = snapshot.currentDoseMilliunits
            if (dose <= 0L) {
                snapshotValue = ScheduledBolusChain.abort(snapshot, ScheduledBolusChain.AbortReason.SEND_FAILED)
                        return
            }
            sendInFlight = true
            lastSendAttemptAtMillis = System.currentTimeMillis()
        }
        scope.launch {
            val result = runCatching { action(dose) }.getOrElse {
                ScheduledBolusSender.SendResult.Failed(R.string.bolus_v2_send_build_failed)
            }
            when (result) {
                is ScheduledBolusSender.SendResult.Sent -> {
                    val sentAt = System.currentTimeMillis()
                    registerPermission(context, result.bolusId, sentAt)
                    // 宽限期从 sentAt 起算；成功登记后立即把兜底闹钟改到宽限截止。
                    scheduleNext(context, sentAt)
                }

                is ScheduledBolusSender.SendResult.Failed -> {
                    // 只有「还没交出 -98」的链路/权限失败可以重试；
                    // 明确失败（外来大剂量 / 延展冲突等）立即作废，绝不下第二刀。
                    if (!result.retryable) {
                        abort(context, ScheduledBolusChain.AbortReason.SEND_FAILED)
                    }
                }
            }
            synchronized(lock) { sendInFlight = false }
        }
    }

    /** 中止诊断只进 Timber/文件日志；活跃链现场不写持久化。 */
    private fun recordAbortDiagnostic(
        reason: String,
        expectedMilliunits: Long?,
        observedMilliunits: Long?,
        bolusId: Int,
    ) {
        Timber.w(
            "scheduled abort: reason=%s expected=%s observed=%s bolusId=%s",
            reason,
            expectedMilliunits,
            observedMilliunits,
            bolusId,
        )
    }

    /** 流水观测到的「任何一笔开始证据」。链内白名单 → ACTIVATE；白名单外 → 整链作废。 */
    fun onStartObservation(context: Context, observation: BolusStartObservation) {
        val config = ScheduledBolusConfig.load(context)
        var terminal: Pair<ScheduledBolusChain.Snapshot, ScheduledBolusChain.AbortReason?>? = null
        synchronized(lock) {
            val snapshot = snapshotValue ?: return
            if (snapshot.isTerminal) return
            val plan = planValue ?: return

            if (snapshot.state == ScheduledBolusChain.State.IDLE) {
                val expected = plan.firstDoseMilliunits
                val observed = observation.requestedMilliunits
                // 剂量对不上（且泵确实回显了剂量）→ 用户打的是另一笔，预约按 R22 作废。
                if (observed != null && observed != expected) {
                    recordAbortDiagnostic(
                        reason = "FOREIGN_BOLUS",
                        expectedMilliunits = expected,
                        observedMilliunits = observed,
                        bolusId = observation.bolusId,
                    )
                    val aborted = ScheduledBolusChain.abort(
                        snapshot,
                        ScheduledBolusChain.AbortReason.FOREIGN_BOLUS,
                    )
                    snapshotValue = aborted
                                terminal = aborted to ScheduledBolusChain.AbortReason.FOREIGN_BOLUS
                } else {
                    // 单笔预约在校验层就被拒绝（R21），运行时不再保留「首笔无后续就清状态」的守卫。
                    // 首笔实际开始可能晚于计划：先按真实时刻重排，再看是否会挤进 5 分钟下限。
                    val actualPlan = plan.moveFirstTo(observation.observedAtMillis)
                    val resolved = actualPlan.resolvedLinks()
                    val lockedIssues = actualPlan.validateLocked(
                        config = config,
                        limits = limitsFor(context),
                        anchorAtMillis = observation.observedAtMillis,
                        now = observation.observedAtMillis,
                        fromLinkIndex = 0,
                    )
                    if (lockedIssues.isNotEmpty()) {
                        val reason = if (lockedIssues.any { it is PlanIssue.CrossesMidnight }) {
                            ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT
                        } else {
                            ScheduledBolusChain.AbortReason.INTERVAL_TOO_SHORT
                        }
                        val aborted = ScheduledBolusChain.abort(snapshot, reason)
                        planValue = actualPlan
                        snapshotValue = aborted
                                        terminal = aborted to reason
                        return@synchronized
                    }
                    val started = ScheduledBolusChain.start(
                        chainId = snapshot.chainId,
                        links = resolved,
                        anchorAtMillis = observation.observedAtMillis,
                        config = config,
                        now = observation.observedAtMillis,
                        // 首笔自己的 bolusId 也登记：泵会回放这一笔的状态，
                        // 不登记就会被后续重复报文当成「外来大剂量」。
                        firstBolusId = observation.bolusId,
                        firstStartedAtMillis = observation.observedAtMillis,
                        requireConfirmation = !PumppanPrefs.scheduledAutoSend(context),
                    )
                    planValue = actualPlan
                    snapshotValue = started
                                // R19：首笔晚开始可能把后续笔推过 24:00，运行时立刻终止（界面只显示 HH:mm）。
                    val nextMidnight = java.time.Instant.ofEpochMilli(observation.observedAtMillis)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                        .plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    if (started.projectedLastDueAtMillis() >= nextMidnight) {
                        val aborted = ScheduledBolusChain.abort(
                            started,
                            ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT,
                        )
                        snapshotValue = aborted
                                        terminal = aborted to ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT
                    } else {
                        scheduleNext(context, observation.observedAtMillis)
                    }
                }
                return@synchronized
            }

            val beforeFirstStarted = snapshot.firstStartedAtMillis
            val after = ScheduledBolusChain.onStartObservation(snapshot, observation)
            if (after == snapshot) return
            if (beforeFirstStarted == null && after.firstStartedAtMillis != null) {
                // 首笔的真实开始证据晚于发出时刻：整条链改锚，不能让第 2 笔
                // 还按「发出 -98」的旧时刻起算，否则会悄悄挤进不足 5 分钟的间隔。
                val actualPlan = plan.moveFirstTo(after.firstStartedAtMillis)
                val resolved = actualPlan.resolvedLinks()
                val lockedIssues = actualPlan.validateLocked(
                    config = config,
                    limits = limitsFor(context),
                    anchorAtMillis = after.firstStartedAtMillis,
                    now = observation.observedAtMillis,
                    fromLinkIndex = snapshot.index,
                )
                if (lockedIssues.isNotEmpty()) {
                    val reason = if (lockedIssues.any { it is PlanIssue.CrossesMidnight }) {
                        ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT
                    } else {
                        ScheduledBolusChain.AbortReason.INTERVAL_TOO_SHORT
                    }
                    val aborted = ScheduledBolusChain.abort(after, reason)
                    planValue = actualPlan
                    snapshotValue = aborted
                                terminal = aborted to reason
                    return@synchronized
                }
                planValue = actualPlan
                snapshotValue = ScheduledBolusChain.rebaseFirstStart(
                    snapshot = after,
                    startedAtMillis = after.firstStartedAtMillis,
                    resolvedLinks = resolved,
                    config = config,
                )
            } else {
                snapshotValue = after
            }
                if (after.isTerminal) {
                terminal = after to after.abortReason
            } else {
                scheduleNext(context, observation.observedAtMillis)
            }
        }
        terminal?.let { (snapshot, reason) ->
            reminderArmedAtMillis.clear()
            ScheduledBolusAlarms.cancel(context)
            ScheduledBolusAlarms.cancelReminders(context)
            ScheduledBolusNotifications.cancelReminders(context)
            notifyAbort(context, snapshot, reason)
        }
        // 非终态（首笔已开始 / 本链某笔开始）也要把同一条通知切到新文案。
        refreshNotification(context)
    }

    /** 本链某笔的终态（COMPLETE 推进下一笔，STOPPED_* 作废）。 */
    fun onTerminal(context: Context, bolusId: Int, terminalStatusId: Int, now: Long = System.currentTimeMillis()) {
        val config = ScheduledBolusConfig.load(context)
        synchronized(lock) {
            val snapshot = snapshotValue ?: return
            if (snapshot.isTerminal) return
            val after = ScheduledBolusChain.onTerminal(snapshot, bolusId, terminalStatusId)
            if (after == snapshot) return
            snapshotValue = after
                if (after.isTerminal) {
                reminderArmedAtMillis.clear()
                ScheduledBolusAlarms.cancel(context)
                ScheduledBolusAlarms.cancelReminders(context)
                ScheduledBolusNotifications.cancelReminders(context)
                notifyAbort(context, after, after.abortReason)
            } else {
                scheduleNext(context, now)
            }
        }
        refreshNotification(context)
    }

    // ---- 内部 ----

    /** 下一条闹钟：IDLE→首笔提醒；COUNTING→提前量；NOTIFIED/ARMED→到点；ALERTING→确认截止。 */
    private fun scheduleNext(context: Context, now: Long) {
        val config = ScheduledBolusConfig.load(context)
        val plan = planValue ?: return
        val snapshot = snapshotValue ?: return
        scheduleReminders(context, snapshot, now)
        val at = when (snapshot.state) {
            ScheduledBolusChain.State.IDLE -> plan.firstAtMillis - config.advanceNoticeMs
            ScheduledBolusChain.State.COUNTING -> snapshot.dueAtMillis - config.advanceNoticeMs
            ScheduledBolusChain.State.NOTIFIED,
            ScheduledBolusChain.State.ARMED -> snapshot.dueAtMillis
            ScheduledBolusChain.State.ALERTING,
            ScheduledBolusChain.State.WARNING -> snapshot.confirmDeadlineAtMillis ?: snapshot.dueAtMillis
            // 已发出但还没等到开始证据：宽限期内复查；未发出则按重试节奏再试，
            // 兜底时刻到仍无证据就按 GRACE_EXPIRED 撤销并作废。
            ScheduledBolusChain.State.SENDING -> {
                val run = snapshot.currentRun
                val deadline = (run?.sentAtMillis ?: snapshot.dueAtMillis) + config.reconnectGraceMs
                if (run?.bolusId == null && run?.sentAtMillis == null) {
                    val retryAt = maxOf(now + 1_000L, lastSendAttemptAtMillis + SEND_RETRY_INTERVAL_MS)
                    minOf(deadline, retryAt)
                } else {
                    deadline
                }
            }
            else -> null
        } ?: return
        ScheduledBolusAlarms.schedule(context, at, now)
    }

    /**
     * 幂等地安排后续笔的事后提醒闹钟。
     *
     * 事后提醒锚到本笔自己的开始证据（进食 / 测餐后血糖）：本笔尚未开始时锚点未知，
     * 先跳过，等开始证据到来、下一次调度再排。已经贴出的提醒通知不在这里撤销——
     * 它由自身 TTL / 用户手动清除；每秒 tick 只在闹钟确实需要安排时才写一次。
     */
    private fun scheduleReminders(
        context: Context,
        snapshot: ScheduledBolusChain.Snapshot,
        now: Long,
    ) {
        snapshot.runs.forEachIndexed { index, run ->
            val reminder = run.link.reminder ?: return@forEachIndexed
            val atMillis = reminder.absoluteAtMillis
                ?: reminder.offsetAfterStartMs?.let { offset ->
                    run.startedAtMillis?.let { it + offset }
                } ?: run {
                    reminderArmedAtMillis.remove(index)
                    return@forEachIndexed
                }
            // 已过期的事后提醒不补排，避免把「餐后/进食提醒」变成到点提醒。
            if (atMillis <= now) {
                reminderArmedAtMillis.remove(index)
                return@forEachIndexed
            }
            if (reminderArmedAtMillis[index] == atMillis) return@forEachIndexed
            ScheduledBolusAlarms.scheduleReminder(context, index, atMillis, now)
            reminderArmedAtMillis[index] = atMillis
        }
    }

    /** 独立提醒闹钟入口：只展示非胰岛素通知，不确认、不发送。 */
    fun showReminder(context: Context, index: Int) {
        val snapshot = synchronized(lock) { snapshotValue } ?: return
        reminderArmedAtMillis.remove(index)
        ScheduledBolusNotifications.showReminder(context, snapshot, index)
    }

    private fun notifyAbort(
        context: Context,
        snapshot: ScheduledBolusChain.Snapshot,
        reason: ScheduledBolusChain.AbortReason?,
    ) {
        Timber.w(
            "scheduled terminal: chainId=%s state=%s reason=%s index=%d dueAt=%d",
            snapshot.chainId,
            snapshot.state,
            reason,
            snapshot.index,
            snapshot.dueAtMillis,
        )
        // 终态保留一条完成/中止提示；旧的每笔到点通知仍清理。
        ScheduledBolusNotifications.showTerminal(context, snapshot, reason)
        ScheduledBolusNotifications.cancelLegacyDue(context)
    }

    private fun isValidBolusDose(doseMilliunits: Long, limits: BolusLimits): Boolean {
        if (doseMilliunits > Int.MAX_VALUE.toLong()) return false
        return BolusDoseRules.check(
            milliunits = doseMilliunits.toInt(),
            segment = BolusDoseSegment.TOTAL,
            limits = limits,
        ).isValid
    }

    private fun limitsFor(context: Context): BolusLimits =
        PumpSafetyLimits.effectiveBolusLimits(
            context,
            BolusLimits.forModel(PumppanPrefs.pumpModel(context).model),
        )
}
