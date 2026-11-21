package com.pumppan.controlx2.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 双波/延展的按腿展示：进行中只报当前腿，不能用两腿合计（7017 曾显示 3.00 U）。 */
class LedgerEntryLegTest {

    private fun entry(
        phase: BolusLedgerPhase,
        immediateRequested: Long? = null,
        extendedRequested: Long? = null,
        extendedDoneAt: Long? = null,
    ) = LedgerEntry(
        key = "7017",
        bolusId = 7017,
        phase = phase,
        startedAtMillis = 1_000L,
        lastSeenAtMillis = 2_000L,
        extendedDurationSec = 7_200L,
        immediateRequestedMilliUnits = immediateRequested,
        extendedRequestedMilliUnits = extendedRequested,
        extendedLegDoneAtMillis = extendedDoneAt,
    )

    @Test
    fun twinBolus_immediateLegFinished_reportsExtendedLegOnly() {
        // 7017 现场：立即 0.75 U、延展 2.25 U；合计 3.00 U 不是任何一条腿的量。
        val entry = entry(
            BolusLedgerPhase.DELIVERING,
            immediateRequested = 750L,
            extendedRequested = 2_250L,
        )

        assertTrue(entry.hasBothLegs)
        assertTrue(entry.runningExtendedLeg)
        assertEquals(750L, entry.requestedForLeg(extended = false))
        assertEquals(2_250L, entry.requestedForLeg(extended = true))
    }

    @Test
    fun twinBolus_beforeExtendedReported_runsImmediateLeg() {
        val entry = entry(BolusLedgerPhase.DELIVERING, immediateRequested = 750L)

        assertFalse(entry.hasBothLegs)
        assertFalse(entry.runningExtendedLeg)
    }

    @Test
    fun pureExtendedBolus_isNotTwin_andRunsExtendedLeg() {
        val entry = entry(BolusLedgerPhase.DELIVERING, extendedRequested = 1_500L)

        assertFalse(entry.hasBothLegs)
        assertTrue(entry.isExtended)
        assertTrue(entry.runningExtendedLeg)
        assertEquals(1_500L, entry.requestedForLeg(extended = true))
        assertNull(entry.requestedForLeg(extended = false))
    }

    @Test
    fun twinBolus_finished_reportsBothLegs() {
        val entry = entry(
            BolusLedgerPhase.FINISHED,
            immediateRequested = 750L,
            extendedRequested = 2_250L,
            extendedDoneAt = 9_000L,
        )

        assertTrue(entry.hasBothLegs)
        assertFalse(entry.runningExtendedLeg)
    }
}
