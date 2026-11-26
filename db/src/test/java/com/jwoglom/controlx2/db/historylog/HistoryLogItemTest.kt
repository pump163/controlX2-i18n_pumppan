package com.jwoglom.controlx2.db.historylog

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HistoryLogItemTest {
    @Before
    fun clearHistoryLogCache() {
        itemLruCache.evictAll()
    }

    @Test
    fun parse_usesStoredTypeIdForBolusDeliveryHistoryLog() {
        val message = BolusDeliveryHistoryLog(
            1_000L,
            4_242L,
            123,
            1,
            setOf(BolusDeliveryHistoryLog.BolusType.CARB),
            BolusDeliveryHistoryLog.BolusSource.QUICK_BOLUS,
            0,
            1_500,
            0,
            0,
            0,
            1_500
        )

        val parsed = HistoryLogItem(message).parse()

        assertTrue(parsed is BolusDeliveryHistoryLog)
        assertEquals(1_500, (parsed as BolusDeliveryHistoryLog).deliveredTotal)
    }

    @Test
    fun parse_usesStoredTypeIdForBolusCompletedHistoryLog() {
        val message = BolusCompletedHistoryLog(
            1_000L,
            4_243L,
            321,
            1,
            1.2f,
            1.5f,
            0.4f
        )

        val parsed = HistoryLogItem(message).parse()

        assertTrue(parsed is BolusCompletedHistoryLog)
    }

    @Test
    fun g7Backfill_cgmTimestampUsesEgvTimeNotRecordWriteTime() {
        // Capture 2026-11-26: seq 2117848 was written at pumpTimeSec 596549228,
        // but its EGV timestamp is 596548928 (300s earlier).
        val message = DexcomG7CGMHistoryLog(
            596549228L,
            2117848L,
            0,
            2, // BACKFILL
            0,
            32, // REPORTABLE_PERIOD_VALID_EGV
            0,
            131,
            596548928,
            3 shl 11, // Dexcom G7 sensor type
            1,
            0
        )
        val item = HistoryLogItem(message)

        assertEquals(596548928L, item.cgmTimestampSeconds())
        assertEquals(596548928L, (item.parse() as DexcomG7CGMHistoryLog).egvTimestamp)
        assertTrue(item.cgmTimeLocal().isBefore(item.pumpTimeLocal()))
    }

    @Test
    fun nonG7_cgmTimestampFallsBackToPumpTime() {
        val message = BolusDeliveryHistoryLog(
            1_000L,
            4_244L,
            123,
            1,
            setOf(BolusDeliveryHistoryLog.BolusType.CARB),
            BolusDeliveryHistoryLog.BolusSource.QUICK_BOLUS,
            0,
            1_500,
            0,
            0,
            0,
            1_500
        )

        assertEquals(1_000L, HistoryLogItem(message).cgmTimestampSeconds())
    }
}
