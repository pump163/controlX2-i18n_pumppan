package com.pumppan.controlx2.scheduled

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 首笔认领的时序回归：发送器必须在交出 `-98` 之前登记 bolusId，
 * 但只能登记「剂量确实等于计划首笔」的那一笔；剂量不符仍保持 IDLE，
 * 让流水按外来大剂量处理（安全阀不放宽）。
 */
@RunWith(RobolectricTestRunner::class)
class ScheduledBolusRuntimeFirstDoseTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun at(hour: Int, minute: Int): Long {
        // 固定一个白天钟点，避免依赖当前时钟；时刻落在当天日间，
        // 跨天判断在 UTC 与 UTC+8 下都不会误触发。
        return java.time.LocalDateTime.of(2026, 11, 12, hour, minute)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    private val firstAtMillis = at(12, 0)
    private val nowMillis = at(11, 59)

    private fun plan(firstDose: Long) = ScheduledPlan(
        firstAtMillis = firstAtMillis,
        firstDoseMilliunits = firstDose,
        links = listOf(
            ScheduledBolusChain.Link(1_000L, 300_000L),
            ScheduledBolusChain.Link(1_000L, 600_000L),
        ),
    )

    @After
    fun tearDown() {
        ScheduledBolusRuntime.cancel(context)
        ScheduledBolusRuntime.resetAfterProcessDeath(context)
    }

    @Test
    fun `dose mismatch cannot claim the first slot`() {
        assertTrue(ScheduledBolusRuntime.arm(context, plan(50L), now = nowMillis).isEmpty())

        // 发送器拿到 -94 的 bolusId，但本地要发的剂量不是计划首笔 → 不认领。
        assertFalse(
            ScheduledBolusRuntime.startAfterFirstSend(
                context = context,
                firstBolusId = 7023,
                sentAtMillis = firstAtMillis,
                expectedDoseMilliunits = 500L,
            ),
        )
        assertEquals(
            ScheduledBolusChain.State.IDLE,
            ScheduledBolusRuntime.currentSnapshot()!!.state,
        )
        assertTrue(ScheduledBolusRuntime.currentSnapshot()!!.knownBolusIds.isEmpty())
    }

    @Test
    fun `matching dose claims the first slot before the pump can echo a start`() {
        assertTrue(ScheduledBolusRuntime.arm(context, plan(50L), now = nowMillis).isEmpty())

        // 模拟 sendBolus：拿到 -94 后、交出 -98 前先认领。
        assertTrue(
            ScheduledBolusRuntime.startAfterFirstSend(
                context = context,
                firstBolusId = 7023,
                sentAtMillis = firstAtMillis,
                expectedDoseMilliunits = 50L,
            ),
        )

        val snapshot = ScheduledBolusRuntime.currentSnapshot()!!
        assertEquals(ScheduledBolusChain.State.COUNTING, snapshot.state)
        assertTrue(snapshot.knownBolusIds.contains(7023))

        // 泵随后回出同一笔的开始帧：白名单内，不中止。
        ScheduledBolusRuntime.onStartObservation(
            context,
            com.pumppan.controlx2.ledger.BolusStartObservation(
                bolusId = 7023,
                statusId = 2,
                phase = com.pumppan.controlx2.ledger.BolusLedgerPhase.REQUESTING,
                observedAtMillis = firstAtMillis + 2_000L,
                requestedMilliunits = 50L,
            ),
        )
        assertEquals(
            ScheduledBolusChain.State.COUNTING,
            ScheduledBolusRuntime.currentSnapshot()!!.state,
        )
    }
}
