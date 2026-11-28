package com.pumppan.controlx2.bolus.wizard

import com.pumppan.controlx2.bolus.state.BolusLimits
import com.pumppan.controlx2.bolus.state.WizardConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 多步状态容器：脱离页面组合存活，跨标签保留；只有 X / 完成 / 成功发送才清空。
 * 血糖只保留一个 canonical mg/dL 值，换单位从它重排，来回切换不走样。
 */
class BolusWizardSessionTest {

    private val config = WizardConfig.Default
    private val limits = BolusLimits.Default
    private val now = 1_000_000L

    private val params = WizardPumpParams(
        carbRatioGramsPerUnit = 6.0,
        isfMgdlPerUnit = 50,
        targetBgMgdl = 120,
        maxBolusMilliunits = 25_000,
        carbEntryEnabled = true,
        atMillis = now,
    )

    @Before
    @After
    fun resetRuntime() {
        BolusWizardRuntime.clear()
    }

    @Test
    fun inputsSurviveWithoutPageComposition() {
        // 状态在单例容器里，不在组合里：模拟「离开页面」后依旧读到原输入
        BolusWizardRuntime.update { it.withCarbs("45") }
        BolusWizardRuntime.update { it.withBg("180", config) }
        assertEquals("45", BolusWizardRuntime.state.carbsText)
        assertEquals("180", BolusWizardRuntime.state.bgText)
        assertEquals(180, BolusWizardRuntime.state.bgMgdl)
    }

    @Test
    fun unitSwitch_roundTripKeepsCanonicalValue() {
        // 100 mg/dL → 5.6 mmol/L → 100 mg/dL（不能变成 101）
        var state = BolusWizardState().withBg("100", config)
        assertEquals(100, state.bgMgdl)

        state = state.withBgUnit(GlucoseUnit.MMOL_L, config)
        assertEquals("5.6", state.bgText)
        assertEquals(100, state.bgMgdl)

        state = state.withBgUnit(GlucoseUnit.MG_DL, config)
        assertEquals("100", state.bgText)
        assertEquals(100, state.bgMgdl)
    }

    @Test
    fun unitSwitch_editingInMmolKeepsUserText() {
        var state = BolusWizardState().withBgUnit(GlucoseUnit.MMOL_L, config)
        state = state.withBg("13.0", config)
        assertEquals(234, state.bgMgdl)
        assertEquals("13.0", state.bgText)

        state = state.withBgUnit(GlucoseUnit.MG_DL, config)
        assertEquals("234", state.bgText)
    }

    @Test
    fun unitSwitch_invalidTextIsPreserved() {
        val state = BolusWizardState().withBg("abc", config)
        assertNull(state.bgMgdl)
        val switched = state.withBgUnit(GlucoseUnit.MMOL_L, config)
        assertEquals("abc", switched.bgText)
        assertEquals(GlucoseUnit.MMOL_L, switched.bgUnit)
    }

    @Test
    fun manualEdit_detachesFromCgm() {
        var state = BolusWizardState().prefillFromCgm(WizardGlucose(150, now, stale = false))
        assertTrue(state.bgFromCgm)
        assertEquals(150, state.bgMgdl)

        state = state.withBg("160", config)
        assertFalse(state.bgFromCgm)
        assertTrue(state.bgTouched)
        assertEquals(160, state.bgMgdl)
    }

    @Test
    fun prefillDoesNotOverwriteTouchedField() {
        val touched = BolusWizardState().withBg("160", config)
        val after = touched.prefillFromCgm(WizardGlucose(200, now, stale = false))
        assertEquals("160", after.bgText)
        assertEquals(160, after.bgMgdl)
    }

    @Test
    fun prefillIgnoresUnavailableGlucose() {
        val after = BolusWizardState().prefillFromCgm(WizardGlucose(null, null, stale = true))
        assertEquals("", after.bgText)
        assertNull(after.bgMgdl)
    }

    @Test
    fun prefillClearsAutoValueWhenCgmBecomesUnavailable() {
        // 先有实时值，随后断流 / 过期：旧预填不能留在框里冒充当前读数。
        val prefilled = BolusWizardState()
            .prefillFromCgm(WizardGlucose(149, now, stale = false))
        assertEquals("149", prefilled.bgText)
        assertTrue(prefilled.bgFromCgm)

        val stale = WizardSnapshots.glucoseOf(
            mgdl = 149,
            atMillis = now - config.cgmStaleMillis - 1,
            nowMillis = now,
            config = config,
            sensorKey = "DEXCOM_G7",
        )
        val after = prefilled.prefillFromCgm(stale)

        assertEquals("", after.bgText)
        assertNull(after.bgMgdl)
        assertNull(after.bgCgmAtMillis)
        assertFalse(after.bgFromCgm)
        // 仍视为「没动过」：下一次实时值到达时可以重新预填。
        assertFalse(after.bgTouched)
    }

    @Test
    fun prefillUnavailableDoesNotClearManualInput() {
        val touched = BolusWizardState().withBg("160", config)
        val after = touched.prefillFromCgm(WizardGlucose(null, null, stale = true))
        assertEquals("160", after.bgText)
        assertEquals(160, after.bgMgdl)
        assertFalse(after.bgFromCgm)
        assertTrue(after.bgTouched)
    }

    @Test
    fun capturedG7ReadingsPrefillInOrderAndConvertToMmol() {
        // 2026-11-26 抓包中的连续实时 EGV：149 → 147 → 153 mg/dL，间隔 299s / 297s。
        // 用同一组真实值核对「按当前单位预填」和 mmol 显示（149/18=8.3、147/18=8.2、153/18=8.5）。
        val captured = listOf(149 to 0L, 147 to 299_000L, 153 to 597_000L)
        var state = BolusWizardState().withBgUnit(GlucoseUnit.MMOL_L, config)

        for ((mgdl, offset) in captured) {
            val glucose = WizardSnapshots.glucoseOf(
                mgdl = mgdl,
                atMillis = now + offset,
                nowMillis = now + offset,
                config = config,
                sensorKey = "DEXCOM_G7",
            )
            state = state.prefillFromCgm(glucose)
            assertEquals(BolusWizardGlucose.format(mgdl, GlucoseUnit.MMOL_L), state.bgText)
            assertEquals(mgdl, state.bgMgdl)
            assertTrue(state.bgFromCgm)
        }

        assertEquals("8.5", state.bgText)
        assertEquals(153, state.bgMgdl)
    }

    @Test
    fun prefillUsesCurrentUnit() {
        val state = BolusWizardState()
            .withBgUnit(GlucoseUnit.MMOL_L, config)
            .prefillFromCgm(WizardGlucose(234, now, stale = false))
        assertEquals("13.0", state.bgText)
        assertEquals(234, state.bgMgdl)
    }

    @Test
    fun resultFreezesInputsAndBackKeepsThem() {
        val result = WizardCalcResult(
            totalMilliunits = 10_000,
            foodMilliunits = 10_000,
            correctionMilliunits = 0,
            iobMilliunits = 0,
            belowLow = false,
            clampedToZero = false,
            carbsGrams = 60,
        )
        val state = BolusWizardState()
            .withCarbs("60")
            .withBg("120", config)
            .showResult(
                result = result,
                bgMgdl = 120,
                params = params,
                atMillis = now,
            )
        assertEquals(BolusWizardStep.RESULT, state.step)
        assertEquals(120, state.resultBgMgdl)
        assertEquals(60, state.resultCarbsGrams)
        assertEquals(params, state.resultParams)

        // 返回输入页：原输入仍在（核对填错项的前提）
        val back = state.backToInput()
        assertEquals(BolusWizardStep.INPUT, back.step)
        assertEquals("60", back.carbsText)
        assertEquals("120", back.bgText)
        assertEquals(120, back.bgMgdl)
    }

    @Test
    fun clearedOnlyByExplicitClear() {
        BolusWizardRuntime.update { it.withCarbs("60") }
        BolusWizardRuntime.update { it.withBg("120", config) }
        BolusWizardRuntime.update { it.withBgUnit(GlucoseUnit.MMOL_L, config) }
        BolusWizardRuntime.update { it.withUnitLock(true) }
        BolusWizardRuntime.update { it.copy(bgFromCgm = true, bgCgmAtMillis = now) }
        assertEquals("60", BolusWizardRuntime.state.carbsText)

        // 切标签不调用 clear：状态仍在
        assertEquals("6.7", BolusWizardRuntime.state.bgText)

        BolusWizardRuntime.clear()
        assertEquals("", BolusWizardRuntime.state.carbsText)
        assertEquals("", BolusWizardRuntime.state.bgText)
        assertEquals(120, BolusWizardRuntime.state.bgMgdl)
        assertEquals(GlucoseUnit.MMOL_L, BolusWizardRuntime.state.bgUnit)
        assertTrue(BolusWizardRuntime.state.unitLocked)
        assertFalse(BolusWizardRuntime.state.bgFromCgm)
        assertNull(BolusWizardRuntime.state.bgCgmAtMillis)
        assertEquals(BolusWizardStep.INPUT, BolusWizardRuntime.state.step)
    }

    @Test
    fun calcPayload_reflectsFrozenResult() {
        val result = WizardCalcResult(
            totalMilliunits = 8_800,
            foodMilliunits = 10_000,
            correctionMilliunits = -1_200,
            iobMilliunits = 0,
            belowLow = true,
            clampedToZero = false,
            carbsGrams = 60,
        )
        val payload = BolusWizardState()
            .showResult(result, 60, params, now)
            .calcPayload
        assertEquals(10_000, payload?.foodMilliunits)
        assertEquals(-1_200, payload?.correctionMilliunits)
        assertEquals(60, payload?.carbsGrams)
        assertEquals(60, payload?.bgMgdl)
    }

    @Test
    fun calcPayload_isNullBeforeCalculation() {
        assertNull(BolusWizardState().calcPayload)
    }

    @Test
    fun editedTotalKeepsSuggestedForComparison() {
        val result = WizardCalcResult(
            totalMilliunits = 3_600,
            foodMilliunits = 3_000,
            correctionMilliunits = 600,
            iobMilliunits = 0,
            belowLow = false,
            clampedToZero = false,
        )
        val state = BolusWizardState()
            .showResult(result, null, params, now)
            .withEditedTotal("4.00", limits)

        assertEquals(4_000, state.actualTotalMilliunits)
        assertEquals(3_600, state.result?.totalMilliunits) // 建议值不被覆盖
        assertTrue(state.totalEdited)
    }

    @Test
    fun blankEditFallsBackToSuggestion() {
        val result = WizardCalcResult(
            totalMilliunits = 3_600,
            foodMilliunits = 3_600,
            correctionMilliunits = 0,
            iobMilliunits = 0,
            belowLow = false,
            clampedToZero = false,
        )
        val state = BolusWizardState()
            .showResult(result, null, params, now)
            .withEditedTotal("", limits)

        assertEquals(3_600, state.actualTotalMilliunits)
        assertFalse(state.totalEdited)
    }

    @Test
    fun invalidEditDoesNotBecomeActual() {
        val result = WizardCalcResult(
            totalMilliunits = 3_600,
            foodMilliunits = 3_600,
            correctionMilliunits = 0,
            iobMilliunits = 0,
            belowLow = false,
            clampedToZero = false,
        )
        val state = BolusWizardState()
            .showResult(result, null, params, now)
            .withEditedTotal("4.03", limits)

        // 非法输入不推进：实际值仍是建议值，界面靠三态拦住确认
        assertEquals(3_600, state.actualTotalMilliunits)
        assertFalse(state.totalEdited)
    }

    @Test
    fun newCalculationResetsPreviousEdit() {
        val first = WizardCalcResult(
            totalMilliunits = 3_600,
            foodMilliunits = 3_600,
            correctionMilliunits = 0,
            iobMilliunits = 0,
            belowLow = false,
            clampedToZero = false,
        )
        val state = BolusWizardState()
            .showResult(first, null, params, now)
            .withEditedTotal("4.00", limits)
            .showResult(first, null, params, now)

        assertEquals("", state.editedTotalText)
        assertNull(state.editedTotalMilliunits)
    }
}
