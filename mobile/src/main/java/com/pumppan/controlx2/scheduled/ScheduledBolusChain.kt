package com.pumppan.controlx2.scheduled

import com.pumppan.controlx2.bolus.BolusTerminalStatus

/**
 * 定时大剂量「链」的纯状态机（设计 `定时大剂量-设计.md` §4 / R1–R23）。
 *
 * 本类**不发送胰岛素、不持有 Context、不碰通知**：所有输出都是新的不可变快照，
 * 由调用方决定是否真的去发 `-98`。这样链的全部安全规则可以先被 JVM 单测钉死，
 * 再接 UI 与发送链路。
 *
 * 取值口径（2026-11-20 按用户现场口径调整）：
 * - 倒数锚点是「泵确认本笔已开始输注」的时刻，不是点按时刻（R2）；
 * - **到点是唯一的发送触发点**：自动模式的 `NOTIFIED` 到点直接进 `SENDING`，
 *   确认模式的 `ARMED` 到点也直接进 `SENDING`，不再在到点后才弹框等用户；
 * - 确认模式（[Snapshot.requireConfirmation]）的两次确认必须在 T−N 到到点之间完成；
 *   到点仍未完成 → 整链作废（`CONFIRM_TIMEOUT`），不认晚确认；
 * - 任一环节终止即整链作废，剩余预约全部取消，已发出的那笔不撤回（R20）；
 * - 流水观测到非本链 bolusId 的开始证据 → 立即整链作废（R22）。
 */
object ScheduledBolusChain {

    /** 链状态。`DONE` / `CHAIN_ABORTED` 为终态，之后不再接受任何推进。 */
    enum class State {
        IDLE,
        COUNTING,
        /** 自动模式：T−N 已提醒，等到点直接发送。 */
        NOTIFIED,
        /** 确认模式：T−N 已提醒，等待第一次确认。 */
        ALERTING,
        /** 确认模式：第一次确认完成，等待第二次确认。 */
        WARNING,
        /** 确认模式：两次确认完成、已锁定，等到点自动发送。 */
        ARMED,
        SENDING,
        ACTIVE,
        DONE,
        CHAIN_ABORTED,
    }

    /** 终止原因；文案在 UI 层映射，本层只留机器可判定的枚举。 */
    enum class AbortReason {
        USER_CANCELLED,
        CONFIRM_TIMEOUT,
        MISSED,           // 进程/闹钟失效，发现时已过期（R10：只提醒，不补发）
        LINK_LOSS,        // 连续断连超过阈值（R22）
        FOREIGN_BOLUS,    // 泵上开始了另一笔（R17/R22）
        PUMP_ABORTED,     // 本链这笔被用户/报警/故障中止（STOPPED_*）
        SEND_FAILED,      // 权限失败 / 明确拒绝
        SEND_UNKNOWN,     // 发出后无开始证据（不重试，防加倍给药）
        GRACE_EXPIRED,    // 宽限期内未确认开始，已请求撤销本笔
        FEATURE_DISABLED, // 控制页入口开关关闭（强制关链，不是用户主动取消）
        CROSSES_MIDNIGHT, // 首笔晚开始导致后续笔落到次日（R19：不许跨天）
        PREFLIGHT_FAILED, // 执行前置检查不通过（链路不新鲜 / 有计划外大剂量）
        PREFLIGHT_TIMEOUT, // 首笔点执行后等待链路就绪超时（未发出首笔）
        INTERVAL_TOO_SHORT, // 首笔实际开始晚于计划，使后续笔落到不足 5 分钟的间隔
    }

    /**
     * 后续笔的独立提醒：不是胰岛素动作，不接确认，也不计入链长。
     * [absoluteAtMillis] 用于绝对钟点；[offsetAfterStartMs] 用于从该笔开始证据顺延。
     */
    data class Reminder(
        val absoluteAtMillis: Long? = null,
        val offsetAfterStartMs: Long? = null,
    )

    /**
     * 预约池里取出的单笔：剂量 + 相对上一笔开始证据的延迟。
     * [absoluteAtMillis] 非空表示用户按绝对钟点填写；运行时该笔仍按这个钟点走，
     * 不随首笔/上一笔实际开始时间漂移。
     */
    data class Link(
        val doseMilliunits: Long,
        val delayAfterPreviousMs: Long,
        val absoluteAtMillis: Long? = null,
        val reminder: Reminder? = null,
    )

    /** 该笔的真实到点：绝对时刻笔用钟点，相对笔用「上一笔真实开始 + 间隔」。 */
    private fun Link.dueAfter(anchorAtMillis: Long): Long =
        absoluteAtMillis ?: (anchorAtMillis + delayAfterPreviousMs)

    /** 每笔的运行记录（只在内存；设计 §8.0 明确不落库）。 */
    data class LinkRun(
        val link: Link,
        val startedAtMillis: Long? = null,
        /** 本机交出 `-98` 的时刻；宽限期从这里起算，不能用到点时刻（连接晚恢复时会被误判）。 */
        val sentAtMillis: Long? = null,
        val bolusId: Int? = null,
        val deliveredMilliunits: Long? = null,
        val terminalStatusId: Int? = null,
    )

    /**
     * 单条链快照。字段只在本进程内存中使用：
     * `chainId / state / nextDueAt / dose / chainCount / bolusIds / lastNotifiedAt`。
     */
    data class Snapshot(
        val chainId: String,
        val state: State,
        val runs: List<LinkRun>,
        val index: Int = 0,
        val anchorAtMillis: Long = 0,
        val dueAtMillis: Long = 0,
        /**
         * 是否需要用户在 T−N 到到点之间完成两次确认。
         *
         * `false`（默认自动路径）：T−N 只提醒，到点由运行时直接发 `−94/−98`；
         * `true`（可选确认闸）：T−N 进 `ALERTING`，两次确认后进 `ARMED`，到点自动发送；
         * 到点仍未确认即作废。模式在链启动时固定，链内不切换。
         */
        val requireConfirmation: Boolean = false,
        /** 确认截止时刻 = 本笔到点；仅 ALERTING/WARNING 有意义（不认晚确认）。 */
        val confirmDeadlineAtMillis: Long? = null,
        /** 已登记为 pending 的 bolusId，用于 R17/R22 的白名单判定。 */
        val pendingBolusIds: Set<Int> = emptySet(),
        /** 链外但已知属于本链历史的 bolusId（首笔）——它的重复回放不算外来大剂量。 */
        val knownBolusIds: Set<Int> = emptySet(),
        /**
         * 首笔本机交出 `-98` 的时刻。只保存在内存链中，不依赖内存流水；
         * 用于在本进程内显示真实首笔时刻，而不是被推进后的 anchor。
         */
        val firstSentAtMillis: Long? = null,
        /**
         * 首笔泵侧开始证据的时刻。用于「第 1 笔 · 已开始」；
         * 必须在首笔的 [onStartObservation] 里写入，否则只能退回首笔发出时刻。
         */
        val firstStartedAtMillis: Long? = null,
        val lastNotifiedAtMillis: Long? = null,
        val abortReason: AbortReason? = null,
        /** 倒数期间是否改过剂量；R23 免确认仅对「未改」生效。 */
        val doseEdited: Boolean = false,
    ) {
        val currentRun: LinkRun? get() = runs.getOrNull(index)

    /** 从锚点起推算的「最后一笔应付时刻」，用于运行时跨天拦截。 */
    fun projectedLastDueAtMillis(): Long {
        var at = anchorAtMillis
        runs.forEach { run ->
            at = run.link.absoluteAtMillis ?: (at + run.link.delayAfterPreviousMs)
        }
        return at
    }
        val isTerminal: Boolean get() = state == State.DONE || state == State.CHAIN_ABORTED
        val remainingCount: Int get() = (runs.size - index - 1).coerceAtLeast(0)
        val currentDoseMilliunits: Long get() = currentRun?.link?.doseMilliunits ?: 0L
    }

    // ---- 生命周期 ----

    /**
     * 首笔已确认开始输注后启动链。
     *
     * @param links 后续要自动发起的笔（不含已完成的第一笔），条数须在 `1..config.maxChainCount`
     * @param anchorAtMillis 首笔的**开始证据**时刻（R2）
     * @param requireConfirmation 是否在 T−N 到到点之间要求两次确认（默认 false = 直接自动）
     */
    fun start(
        chainId: String,
        links: List<Link>,
        anchorAtMillis: Long,
        config: ScheduledBolusConfig,
        now: Long = anchorAtMillis,
        /** 首笔自己的 bolusId：泵会回放它，登记后不会被当作外来大剂量。 */
        firstBolusId: Int? = null,
        /** 首笔本机交出 `-98` 的时刻；与 [anchorAtMillis]（开始证据）分开保存。 */
        firstSentAtMillis: Long? = null,
        /** 首笔泵侧开始证据的时刻；只在已有开始证据时传入，不要拿发送时刻冒充。 */
        firstStartedAtMillis: Long? = null,
        requireConfirmation: Boolean = false,
    ): Snapshot {
        require(links.isNotEmpty()) { "链至少需要 1 笔后续预约" }
        // 链长上限含**首笔**（R3：整条链最多 3 笔），因此后续笔最多 maxChainCount - 1。
        require(links.size + 1 <= config.maxChainCount) {
            "链总笔数 ${links.size + 1} 超过上限 ${config.maxChainCount}"
        }
        require(links.all { it.doseMilliunits > 0 }) { "剂量必须为正" }
        val first = links.first()
        return Snapshot(
            chainId = chainId,
            state = State.COUNTING,
            runs = links.map { LinkRun(it) },
            anchorAtMillis = anchorAtMillis,
            dueAtMillis = first.dueAfter(anchorAtMillis),
            lastNotifiedAtMillis = null,
            knownBolusIds = firstBolusId?.let { setOf(it) } ?: emptySet(),
            firstSentAtMillis = firstSentAtMillis,
            firstStartedAtMillis = firstStartedAtMillis,
            requireConfirmation = requireConfirmation,
        )
    }

    /**
     * 首笔拿到「泵确认已开始」的证据后，把整条链锚到真实开始时刻。
     *
     * 发出 `-98` 时只能先拿发送时刻当临时锚点；如果首笔实际开始得晚，
     * 后续相对笔必须一起顺延，绝对时刻笔则重新计算与真实锚点的差值。
     * 这个更新只做时间重排，不改已经发出的首笔，也不碰 bolusId / 宽限信息。
     */
    fun rebaseFirstStart(
        snapshot: Snapshot,
        startedAtMillis: Long,
        resolvedLinks: List<Link>,
        config: ScheduledBolusConfig,
    ): Snapshot {
        if (snapshot.isTerminal) return snapshot
        if (resolvedLinks.size != snapshot.runs.size) return snapshot
        val runs = snapshot.runs.mapIndexed { index, run ->
            run.copy(link = resolvedLinks[index])
        }
        val current = runs.getOrNull(snapshot.index) ?: return snapshot
        val due = current.link.dueAfter(startedAtMillis)
        val shouldReturnToCounting = snapshot.state in setOf(
            State.NOTIFIED,
            State.ALERTING,
            State.WARNING,
        ) && due > startedAtMillis + config.advanceNoticeMs
        return snapshot.copy(
            runs = runs,
            anchorAtMillis = startedAtMillis,
            dueAtMillis = due,
            firstStartedAtMillis = snapshot.firstStartedAtMillis ?: startedAtMillis,
            state = if (shouldReturnToCounting) State.COUNTING else snapshot.state,
            confirmDeadlineAtMillis = if (shouldReturnToCounting) null else snapshot.confirmDeadlineAtMillis,
            lastNotifiedAtMillis = if (shouldReturnToCounting) null else snapshot.lastNotifiedAtMillis,
        )
    }

    /**
     * 时间推进：
     * - 自动模式：`COUNTING → NOTIFIED`（T−N 只提醒）→ `SENDING`（到点直接发）；
     * - 确认模式：`COUNTING → ALERTING`（T−N 提醒并等确认）→ `WARNING` → `ARMED`，
     *   `ARMED` 到点 → `SENDING`；到点仍未完成两次确认 → `CONFIRM_TIMEOUT`。
     *
     * 只做状态推进，**不发送**；进入 `SENDING` 后由运行时调发送器执行。
     */
    fun tick(snapshot: Snapshot, now: Long, config: ScheduledBolusConfig): Snapshot {
        if (snapshot.isTerminal) return snapshot
        return when (snapshot.state) {
            State.COUNTING -> when {
                now >= snapshot.dueAtMillis -> atDue(snapshot)
                snapshot.requireConfirmation &&
                    now >= snapshot.dueAtMillis - config.advanceNoticeMs ->
                    prompting(snapshot, now)
                now >= snapshot.dueAtMillis - config.advanceNoticeMs ->
                    snapshot.copy(state = State.NOTIFIED, lastNotifiedAtMillis = now)
                else -> snapshot
            }

            State.NOTIFIED -> if (now >= snapshot.dueAtMillis) atDue(snapshot) else snapshot

            State.ALERTING, State.WARNING -> {
                val deadline = snapshot.confirmDeadlineAtMillis ?: snapshot.dueAtMillis
                if (now >= deadline) abort(snapshot, AbortReason.CONFIRM_TIMEOUT)
                else snapshot
            }

            State.ARMED -> if (now >= snapshot.dueAtMillis) atDue(snapshot) else snapshot

            else -> snapshot
        }
    }

    /** 到点：自动/已确认 → 发送；确认模式还没确认完 → 作废（不认晚确认）。 */
    private fun atDue(snapshot: Snapshot): Snapshot = when (snapshot.state) {
        State.ARMED -> snapshot.copy(state = State.SENDING, confirmDeadlineAtMillis = null)
        State.COUNTING, State.NOTIFIED ->
            if (snapshot.requireConfirmation) abort(snapshot, AbortReason.CONFIRM_TIMEOUT)
            else snapshot.copy(state = State.SENDING, confirmDeadlineAtMillis = null)
        else -> snapshot
    }

    /** T−N 提醒：确认模式直接进 ALERTING，确认截止就是到点。 */
    private fun prompting(snapshot: Snapshot, now: Long): Snapshot =
        snapshot.copy(
            state = State.ALERTING,
            confirmDeadlineAtMillis = snapshot.dueAtMillis,
            lastNotifiedAtMillis = snapshot.lastNotifiedAtMillis ?: now,
        )

    /**
     * 剂量只能在 T−N 之前改（用户 2026-11-20 口径：进入 2 分钟倒计时即锁定修改）。
     * 链状态机本身不接收运行期改剂量；计划期/倒数期的修改统一走
     * `ScheduledBolusRuntime.editPending`，避免两个入口各写一份锁定条件。
     */
    fun confirm(snapshot: Snapshot, now: Long, config: ScheduledBolusConfig): Snapshot {
        if (snapshot.state != State.ALERTING) return snapshot
        val deadline = snapshot.confirmDeadlineAtMillis ?: snapshot.dueAtMillis
        if (now >= deadline) return abort(snapshot, AbortReason.CONFIRM_TIMEOUT)
        return snapshot.copy(state = State.WARNING)
    }

    /**
     * 第二次确认（R8）：确认完只进 `ARMED`，**不立即发送**；
     * 到点由 [tick] 统一转 `SENDING`，这样「确认后到点自动执行」与自动模式共用同一个发送触发点。
     */
    fun secondConfirm(snapshot: Snapshot, now: Long, config: ScheduledBolusConfig): Snapshot {
        if (snapshot.state != State.WARNING) return snapshot
        val deadline = snapshot.confirmDeadlineAtMillis ?: snapshot.dueAtMillis
        if (now >= deadline) return abort(snapshot, AbortReason.CONFIRM_TIMEOUT)
        return snapshot.copy(state = State.ARMED)
    }

    /**
     * `-94` 已拿到 bolusId：**发送前**登记白名单（R22 的时序要求），再发 `-98`。
     */
    fun registerPermission(snapshot: Snapshot, bolusId: Int, now: Long = System.currentTimeMillis()): Snapshot {
        if (snapshot.state != State.SENDING || bolusId <= 0) return snapshot
        val run = snapshot.currentRun ?: return snapshot
        val runs = snapshot.runs.toMutableList()
        runs[snapshot.index] = run.copy(
            bolusId = bolusId,
            sentAtMillis = run.sentAtMillis ?: now,
        )
        return snapshot.copy(runs = runs, pendingBolusIds = snapshot.pendingBolusIds + bolusId)
    }

    /** `-98` 已发出（不等于已开始）。 */
    fun onSent(snapshot: Snapshot): Snapshot =
        if (snapshot.state == State.SENDING) snapshot else snapshot

    /** 发送前检查失败 / 明确拒绝：整链作废，不重试。 */
    fun onSendFailure(snapshot: Snapshot, reason: AbortReason = AbortReason.SEND_FAILED): Snapshot =
        abort(snapshot, reason)

    /**
     * 流水观测到一笔的开始证据（R22）。
     *
     * - 属于本链 pending 白名单 → 进入 ACTIVE，记录开始时刻（下一笔的倒数锚点）；
     * - 不属于白名单 → 立即整链作废（含延展、泵发起；判据是「开始」不是「请求」）。
     */
    fun onStartObservation(
        snapshot: Snapshot,
        observation: com.pumppan.controlx2.ledger.BolusStartObservation,
    ): Snapshot {
        if (snapshot.isTerminal) return snapshot
        val bolusId = observation.bolusId
        if (bolusId <= 0) return snapshot
        // 首笔（不在 runs 里）的重复回放：已知、不是外来笔。
        // 但第一次看到它进入「开始」时必须留下时刻，否则 UI 只能退回到已推进的 anchor。
        if (bolusId in snapshot.knownBolusIds) {
            if (snapshot.firstStartedAtMillis != null) return snapshot
            return snapshot.copy(firstStartedAtMillis = observation.observedAtMillis)
        }

        if (bolusId in snapshot.pendingBolusIds) {
            val run = snapshot.currentRun ?: return snapshot
            if (run.startedAtMillis != null) return snapshot
            val runs = snapshot.runs.toMutableList()
            runs[snapshot.index] = run.copy(
                bolusId = bolusId,
                startedAtMillis = observation.observedAtMillis,
            )
            return snapshot.copy(
                state = State.ACTIVE,
                runs = runs,
                anchorAtMillis = observation.observedAtMillis,
            )
        }

        // 白名单外的任何开始证据都判死；但同链已开始的那笔重复上报不算外来。
        if (snapshot.runs.any { it.bolusId == bolusId }) return snapshot
        return abort(snapshot, AbortReason.FOREIGN_BOLUS)
    }

    /**
     * 本链某笔的终态。
     *
     * - `COMPLETE(3)` 且还有剩余 → 取下一笔，倒数为「上一笔开始时刻 + 下一笔延迟」；
     * - `STOPPED_*` → 整链作废（PUMP_ABORTED）；
     * - 最后一笔完成 → DONE。
     */
    fun onTerminal(snapshot: Snapshot, bolusId: Int, terminalStatusId: Int): Snapshot {
        if (snapshot.isTerminal) return snapshot
        val index = snapshot.runs.indexOfFirst { it.bolusId == bolusId }
        if (index < 0) return snapshot
        if (snapshot.runs[index].terminalStatusId != null) return snapshot

        val runs = snapshot.runs.toMutableList()
        runs[index] = runs[index].copy(terminalStatusId = terminalStatusId)

        if (terminalStatusId != STATUS_COMPLETE) {
            return abort(snapshot.copy(runs = runs), AbortReason.PUMP_ABORTED)
        }
        if (index != snapshot.index) return snapshot.copy(runs = runs)

        val nextIndex = index + 1
        if (nextIndex >= runs.size) {
            return snapshot.copy(state = State.DONE, runs = runs, index = nextIndex)
        }
        val startedAt = runs[index].startedAtMillis ?: snapshot.anchorAtMillis
        return snapshot.copy(
            state = State.COUNTING,
            runs = runs,
            index = nextIndex,
            anchorAtMillis = startedAt,
            dueAtMillis = runs[nextIndex].link.dueAfter(startedAt),
            confirmDeadlineAtMillis = null,
            lastNotifiedAtMillis = null,
        )
    }

    /** 用户主动取消 / 外部断连 / 进程错过等统一入口（R20）。 */
    fun abort(snapshot: Snapshot, reason: AbortReason): Snapshot {
        if (snapshot.isTerminal) return snapshot
        return snapshot.copy(
            state = State.CHAIN_ABORTED,
            abortReason = reason,
            confirmDeadlineAtMillis = null,
        )
    }

    /** 发现链已过期（闹钟错过 / 超时对账）→ 标记 MISSED，只提醒不发送（R10）。 */
    fun reconcileMissed(snapshot: Snapshot, now: Long, config: ScheduledBolusConfig): Snapshot {
        if (snapshot.isTerminal) return snapshot
        if (snapshot.state == State.COUNTING && now > snapshot.dueAtMillis + config.confirmTimeoutMs) {
            return abort(snapshot, AbortReason.MISSED)
        }
        return snapshot
    }

    const val STATUS_COMPLETE = BolusTerminalStatus.COMPLETE
}
