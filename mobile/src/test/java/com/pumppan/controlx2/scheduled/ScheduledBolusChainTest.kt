package com.pumppan.controlx2.scheduled

import com.pumppan.controlx2.ledger.BolusLedgerPhase
import com.pumppan.controlx2.ledger.BolusStartObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 链状态机的规则回归。
 *
 * 核心口径（2026-11-20 修正）：**到点是唯一发送触发点**。
 * - 自动模式（requireConfirmation=false）：T−N 只提醒，到点直接 SENDING，旁人不用再点。
 * - 确认模式（requireConfirmation=true）：T−N 进 ALERTING，两次确认后 ARMED，等到点才发送；
 *   到点仍未确认即作废，不再有「到点后 5 分钟确认窗」。
 */
class ScheduledBolusChainTest {

    private val config = ScheduledBolusConfig(
        maxChainCount = 3,
        advanceNoticeMs = 120_000L,
        confirmTimeoutMs = 300_000L,
    )

    private fun chainOfTwo(requireConfirmation: Boolean = false) = ScheduledBolusChain.start(
        chainId = "c1",
        links = listOf(
            ScheduledBolusChain.Link(1_000L, 600_000L),
            ScheduledBolusChain.Link(2_000L, 900_000L),
        ),
        anchorAtMillis = 10_000L,
        config = config,
        requireConfirmation = requireConfirmation,
    )

    private fun started(id: Int, at: Long) =
        BolusStartObservation(id, 2, BolusLedgerPhase.REQUESTING, at)

    @Test
    fun `auto mode notifies at advance notice then sends at due time`() {
        val base = chainOfTwo()

        // T−2min 之前不动
        assertEquals(ScheduledBolusChain.State.COUNTING, ScheduledBolusChain.tick(base, 400_000L, config).state)

        // 到 T−2min → 只提醒，状态是 NOTIFIED，不是 ALERTING
        val notified = ScheduledBolusChain.tick(base, 490_000L, config)
        assertEquals(ScheduledBolusChain.State.NOTIFIED, notified.state)
        assertEquals(490_000L, notified.lastNotifiedAtMillis)

        // 到点 → 直接 SENDING，没有任何确认闸门，也没有确认截止
        val sending = ScheduledBolusChain.tick(notified, 610_000L, config)
        assertEquals(ScheduledBolusChain.State.SENDING, sending.state)
        assertNull(sending.confirmDeadlineAtMillis)
    }

    @Test
    fun `auto mode sends even if the tick arrives late`() {
        // 闹钟晚到：到点后第一次 tick 仍应进入 SENDING，而不是要求确认或直接作废。
        val late = ScheduledBolusChain.tick(chainOfTwo(), 620_000L, config)
        assertEquals(ScheduledBolusChain.State.SENDING, late.state)
        assertNull(late.abortReason)
    }

    @Test
    fun `confirm mode prompts at advance notice and uses due time as deadline`() {
        val prompting = ScheduledBolusChain.tick(chainOfTwo(requireConfirmation = true), 490_000L, config)
        assertEquals(ScheduledBolusChain.State.ALERTING, prompting.state)
        // 确认截止就是到点，不是到点后 5 分钟
        assertEquals(610_000L, prompting.confirmDeadlineAtMillis)
    }

    @Test
    fun `confirm mode aborts when not confirmed by the due time`() {
        val alerting = ScheduledBolusChain.tick(chainOfTwo(true), 490_000L, config)
        val expired = ScheduledBolusChain.tick(alerting, 610_000L, config)

        assertEquals(ScheduledBolusChain.State.CHAIN_ABORTED, expired.state)
        assertEquals(ScheduledBolusChain.AbortReason.CONFIRM_TIMEOUT, expired.abortReason)

        // 晚确认不认：状态已是终态，confirm 原样返回
        assertEquals(
            ScheduledBolusChain.State.CHAIN_ABORTED,
            ScheduledBolusChain.confirm(expired, 620_000L, config).state,
        )
    }

    @Test
    fun `confirm mode still waits for due time after two confirmations`() {
        var chain = ScheduledBolusChain.tick(chainOfTwo(true), 490_000L, config)
        chain = ScheduledBolusChain.confirm(chain, 500_000L, config)
        assertEquals(ScheduledBolusChain.State.WARNING, chain.state)

        chain = ScheduledBolusChain.secondConfirm(chain, 510_000L, config)
        assertEquals(ScheduledBolusChain.State.ARMED, chain.state)

        // 已确认也不提前发：T−1 分钟仍然是 ARMED
        assertEquals(ScheduledBolusChain.State.ARMED, ScheduledBolusChain.tick(chain, 550_000L, config).state)

        // 到点才进 SENDING
        assertEquals(ScheduledBolusChain.State.SENDING, ScheduledBolusChain.tick(chain, 610_000L, config).state)
    }

    @Test
    fun `foreign bolus start evidence kills the chain`() {
        val foreign = ScheduledBolusChain.onStartObservation(chainOfTwo(), started(777, 100_000L))

        assertEquals(ScheduledBolusChain.State.CHAIN_ABORTED, foreign.state)
        assertEquals(ScheduledBolusChain.AbortReason.FOREIGN_BOLUS, foreign.abortReason)
        assertFalse(foreign.pendingBolusIds.contains(777))
    }

    @Test
    fun `replay of the first bolus after the chain started is not foreign`() {
        // 首笔打完 → 链按它的开始时刻起算；泵之后还会回放首笔状态，
        // 这个回放不能被判成「外来大剂量」把整链作废（2026-11-13 真机问题的回归）。
        val chain = ScheduledBolusChain.start(
            chainId = "c2",
            links = listOf(ScheduledBolusChain.Link(1_000L, 600_000L)),
            anchorAtMillis = 10_000L,
            config = config,
            firstBolusId = 6939,
        )

        val after = ScheduledBolusChain.onStartObservation(chain, started(6939, 20_000L))
        assertEquals(ScheduledBolusChain.State.COUNTING, after.state)
        assertNull(after.abortReason)
        // 首笔回放要留下真实开始时刻；否则进程重启后 UI 会退回到已推进的 anchor。
        assertEquals(20_000L, after.firstStartedAtMillis)
    }

    @Test
    fun `absolute link keeps its clock time after first start rebase`() {
        val link = ScheduledBolusChain.Link(
            doseMilliunits = 1_000L,
            delayAfterPreviousMs = 0L,
            absoluteAtMillis = 20_000L,
        )
        val chain = ScheduledBolusChain.start(
            chainId = "c4",
            links = listOf(link),
            anchorAtMillis = 10_000L,
            config = config,
        )
        assertEquals(20_000L, chain.dueAtMillis)
        val rebased = ScheduledBolusChain.rebaseFirstStart(
            snapshot = chain,
            startedAtMillis = 15_000L,
            resolvedLinks = listOf(link.copy(delayAfterPreviousMs = 5_000L)),
            config = config,
        )
        assertEquals(20_000L, rebased.dueAtMillis)
    }

    @Test
    fun `rebase after first bolus actually starts shifts the next relative due`() {
        val chain = ScheduledBolusChain.start(
            chainId = "c3",
            links = listOf(
                ScheduledBolusChain.Link(1_000L, 300_000L),
                ScheduledBolusChain.Link(2_000L, 300_000L),
            ),
            anchorAtMillis = 10_000L,
            config = config,
            firstBolusId = 7001,
        )
        val replayed = ScheduledBolusChain.onStartObservation(chain, started(7001, 20_000L))
        val rebased = ScheduledBolusChain.rebaseFirstStart(
            snapshot = replayed,
            startedAtMillis = 20_000L,
            resolvedLinks = chain.runs.map { it.link },
            config = config,
        )
        assertEquals(20_000L, rebased.anchorAtMillis)
        assertEquals(20_000L + 300_000L, rebased.dueAtMillis)
        assertEquals(20_000L, rebased.firstStartedAtMillis)
        assertEquals(ScheduledBolusChain.State.COUNTING, rebased.state)
    }

    @Test
    fun `auto mode delivers then start evidence advances to next link anchored at start time`() {
        var chain = ScheduledBolusChain.tick(chainOfTwo(), 610_000L, config)
        assertEquals(ScheduledBolusChain.State.SENDING, chain.state)

        // 发送前先登记 bolusId（R22：先登记，防止报文先于本地状态）
        chain = ScheduledBolusChain.registerPermission(chain, 8801, now = 620_000L)
        assertTrue(chain.pendingBolusIds.contains(8801))
        // 宽限期锚点是「本机交出 -98」的时刻，不是到点时刻。
        assertEquals(620_000L, chain.currentRun?.sentAtMillis)

        // 泵确认开始 → ACTIVE，锚点为开始时刻
        chain = ScheduledBolusChain.onStartObservation(chain, started(8801, 700_000L))
        assertEquals(ScheduledBolusChain.State.ACTIVE, chain.state)
        assertEquals(700_000L, chain.anchorAtMillis)

        // 本笔完成 → 下一笔倒数，锚点仍是「本笔开始时刻」
        chain = ScheduledBolusChain.onTerminal(chain, 8801, ScheduledBolusChain.STATUS_COMPLETE)
        assertEquals(ScheduledBolusChain.State.COUNTING, chain.state)
        assertEquals(1, chain.index)
        assertEquals(700_000L, chain.anchorAtMillis)
        assertEquals(700_000L + 900_000L, chain.dueAtMillis)
        assertTrue(chain.pendingBolusIds.contains(8801))
    }

    @Test
    fun `pump aborted bolus terminates the chain instead of counting again`() {
        var chain = ScheduledBolusChain.tick(chainOfTwo(), 610_000L, config)
        chain = ScheduledBolusChain.registerPermission(chain, 8801)

        val aborted = ScheduledBolusChain.onTerminal(chain, 8801, 0) // STOPPED_USER_TERMINATED
        assertEquals(ScheduledBolusChain.State.CHAIN_ABORTED, aborted.state)
        assertEquals(ScheduledBolusChain.AbortReason.PUMP_ABORTED, aborted.abortReason)
        assertNull(aborted.confirmDeadlineAtMillis)
    }

    @Test
    fun `two bolus chain is done after first and its single link`() {
        var chain = ScheduledBolusChain.start(
            chainId = "c5",
            links = listOf(ScheduledBolusChain.Link(1_000L, 600_000L)),
            anchorAtMillis = 10_000L,
            config = config,
            firstBolusId = 8803,
        )
        // 首笔的终态不在 runs 里，不能推进链。
        chain = ScheduledBolusChain.onTerminal(chain, 8803, ScheduledBolusChain.STATUS_COMPLETE)
        assertEquals(ScheduledBolusChain.State.COUNTING, chain.state)
        assertEquals(0, chain.index)

        chain = ScheduledBolusChain.tick(chain, 610_000L, config)
        assertEquals(ScheduledBolusChain.State.SENDING, chain.state)
        chain = ScheduledBolusChain.registerPermission(chain, 8804)
        chain = ScheduledBolusChain.onStartObservation(chain, started(8804, 700_000L))
        chain = ScheduledBolusChain.onTerminal(chain, 8804, ScheduledBolusChain.STATUS_COMPLETE)

        assertEquals(ScheduledBolusChain.State.DONE, chain.state)
        assertTrue(chain.isTerminal)
        assertEquals(0, chain.remainingCount)
    }

    @Test
    fun `last link completes and chain is done`() {
        var chain = ScheduledBolusChain.tick(chainOfTwo(), 610_000L, config)
        chain = ScheduledBolusChain.registerPermission(chain, 8801)
        chain = ScheduledBolusChain.onStartObservation(chain, started(8801, 700_000L))
        chain = ScheduledBolusChain.onTerminal(chain, 8801, ScheduledBolusChain.STATUS_COMPLETE)

        // 第二笔：到点自动发送，同样不需要确认
        chain = ScheduledBolusChain.tick(chain, 1_600_000L, config)
        assertEquals(ScheduledBolusChain.State.SENDING, chain.state)
        chain = ScheduledBolusChain.registerPermission(chain, 8802)
        chain = ScheduledBolusChain.onStartObservation(chain, started(8802, 1_800_000L))
        chain = ScheduledBolusChain.onTerminal(chain, 8802, ScheduledBolusChain.STATUS_COMPLETE)

        assertEquals(ScheduledBolusChain.State.DONE, chain.state)
        assertTrue(chain.isTerminal)
        assertEquals(0, chain.remainingCount)
    }

    @Test
    fun `missed chain only reconciles to aborted and never to alerting`() {
        val missed = ScheduledBolusChain.reconcileMissed(chainOfTwo(), 10_000_000L, config)
        assertEquals(ScheduledBolusChain.State.CHAIN_ABORTED, missed.state)
        assertEquals(ScheduledBolusChain.AbortReason.MISSED, missed.abortReason)
    }
}
