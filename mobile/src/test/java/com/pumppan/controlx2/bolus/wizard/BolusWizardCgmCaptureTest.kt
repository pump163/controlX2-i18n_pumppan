package com.pumppan.controlx2.bolus.wizard

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.pumppan.controlx2.bolus.state.WizardConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用 2026-11-26 真机抓包里的 EGV 原始 cargo 走一遍向导预填。
 *
 * 抓包设备：tslim X2 ***627；报文 opCode 35（CurrentEGVGuiData）。
 * 这里不重造报文，只把原始字节交给 pumpx2 解析，再喂给向导状态层。
 */
class BolusWizardCgmCaptureTest {

    private val config = WizardConfig.Default
    private val now = 1_000_000L

    private fun parse(hex: String): CurrentEGVGuiDataResponse {
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return CurrentEGVGuiDataResponse().apply { parse(bytes) }
    }

    @Test
    fun capturedValidReading_prefills149As83Mmol() {
        // 11:17 的实时 EGV：149 mg/dL，VALID，泵时间 596546226。
        val response = parse("b2928e23950001f1")
        assertEquals(CurrentEGVGuiDataResponse.EGVStatus.VALID, response.egvStatus)
        assertEquals(149, response.cgmReading)
        assertEquals(596546226L, response.bgReadingTimestampSeconds)
        assertTrue(
            "UNAVAILABLE / 0 值不应被当成读数",
            response.cgmReading > 0,
        )

        val glucose = WizardSnapshots.glucoseOf(
            mgdl = response.cgmReading,
            atMillis = now - 1_000L,
            nowMillis = now,
            config = config,
            sensorKey = "DEXCOM_G7",
        )
        assertTrue(glucose.available)
        assertEquals(149, glucose.mgdl)

        val state = BolusWizardState()
            .withBgUnit(GlucoseUnit.MMOL_L, config)
            .prefillFromCgm(glucose)
        assertEquals("8.3", state.bgText)
        assertEquals(149, state.bgMgdl)
        assertTrue(state.bgFromCgm)
    }

    @Test
    fun capturedUnavailableReading_doesNotPrefillOrClearsOldAutoValue() {
        // 同一抓包里的 UNAVAILABLE：0 值、0 时间，不能被当成低血糖 / 预填。
        val response = parse("0000000000000400")
        assertEquals(CurrentEGVGuiDataResponse.EGVStatus.UNAVAILABLE, response.egvStatus)
        assertEquals(0, response.cgmReading)

        val glucose = WizardSnapshots.glucoseOf(
            mgdl = response.cgmReading,
            atMillis = null,
            nowMillis = now,
            config = config,
            sensorKey = "DEXCOM_G7",
        )
        assertFalse(glucose.available)
        assertNull(glucose.mgdl)

        val prefilled = BolusWizardState()
            .prefillFromCgm(WizardGlucose(149, now, stale = false))
        val after = prefilled.prefillFromCgm(glucose)
        assertEquals("", after.bgText)
        assertNull(after.bgMgdl)
        assertFalse(after.bgFromCgm)
    }
}
