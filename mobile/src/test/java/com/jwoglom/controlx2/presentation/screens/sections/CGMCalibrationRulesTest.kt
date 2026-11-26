package com.jwoglom.controlx2.presentation.screens.sections

import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CgmStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyStatusHistoryLog
import com.pumppan.controlx2.bolus.state.WizardConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CGMCalibrationRulesTest {
    private val config = WizardConfig.Default.cgmCalibration

    @Test
    fun `mobi status sensor wins over history`() {
        val resolution = resolveCgmCalibrationSensor(
            statusType = CgmStatusV2Response.CgmSensorType.DEXCOM_G7,
            historySensor = DailyStatusHistoryLog.SensorType.CGM_TYPE_DEXCOM_G6,
            historyPumpTimeSec = 1000L,
            sessionStartedPumpTimeSec = 900L,
        )

        assertEquals(CgmCalibrationSensor.DEXCOM_G7, resolution.sensor)
        assertEquals(CgmCalibrationSensorSource.STATUS, resolution.source)
    }

    @Test
    fun `history after session start is treated as current`() {
        val resolution = resolveCgmCalibrationSensor(
            statusType = null,
            historySensor = DailyStatusHistoryLog.SensorType.CGM_TYPE_DEXCOM_G6,
            historyPumpTimeSec = 1200L,
            sessionStartedPumpTimeSec = 900L,
        )

        assertEquals(CgmCalibrationSensor.DEXCOM_G6, resolution.sensor)
        assertEquals(CgmCalibrationSensorSource.HISTORY, resolution.source)
    }

    @Test
    fun `history before session start is marked as recent only`() {
        val resolution = resolveCgmCalibrationSensor(
            statusType = null,
            historySensor = DailyStatusHistoryLog.SensorType.CGM_TYPE_DEXCOM_G7,
            historyPumpTimeSec = 800L,
            sessionStartedPumpTimeSec = 900L,
        )

        assertEquals(CgmCalibrationSensor.DEXCOM_G7, resolution.sensor)
        assertEquals(CgmCalibrationSensorSource.HISTORY_RECENT, resolution.source)
    }

    @Test
    fun `history without session start is marked as recent only`() {
        val resolution = resolveCgmCalibrationSensor(
            statusType = null,
            historySensor = DailyStatusHistoryLog.SensorType.CGM_TYPE_LIBRE2,
            historyPumpTimeSec = 1200L,
            sessionStartedPumpTimeSec = null,
        )

        assertEquals(CgmCalibrationSensor.LIBRE2, resolution.sensor)
        assertEquals(CgmCalibrationSensorSource.HISTORY_RECENT, resolution.source)
    }

    @Test
    fun `no sensor evidence is unknown`() {
        val resolution = resolveCgmCalibrationSensor(
            statusType = CgmStatusV2Response.CgmSensorType.UNKNOWN,
            historySensor = null,
            historyPumpTimeSec = null,
            sessionStartedPumpTimeSec = 900L,
        )

        assertEquals(CgmCalibrationSensor.UNKNOWN, resolution.sensor)
        assertEquals(CgmCalibrationSensorSource.NONE, resolution.source)
    }

    @Test
    fun `all gates pass when session sgv bg and confirmation are valid`() {
        val now = 1_000_000L
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.DEXCOM_G7,
            sgvMgdl = 150,
            sgvAtMillis = now - 60_000L,
            trendArrowText = "▶",
            trendRateMgdlPerMin = 0,
            bgText = "120",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = true,
            nowMillis = now,
            serviceEnabled = true,
            controlSupported = true,
            config = config,
        )

        assertTrue(issues.isEmpty())
    }

    @Test
    fun `fast trend arrow blocks calibration`() {
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.DEXCOM_G6,
            sgvMgdl = 150,
            sgvAtMillis = 999_000L,
            trendArrowText = "▼",
            trendRateMgdlPerMin = 0,
            bgText = "120",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = true,
            nowMillis = 1_000_000L,
            serviceEnabled = true,
            controlSupported = true,
            config = config,
        )

        assertEquals(listOf(CgmCalibrationIssue.TREND_TOO_FAST), issues)
    }

    @Test
    fun `stale sgv blocks calibration`() {
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.DEXCOM_G6,
            sgvMgdl = 150,
            sgvAtMillis = 1_000_000L - 301_000L,
            trendArrowText = "▶",
            trendRateMgdlPerMin = 0,
            bgText = "120",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = true,
            nowMillis = 1_000_000L,
            serviceEnabled = true,
            controlSupported = true,
            config = config,
        )

        assertEquals(listOf(CgmCalibrationIssue.SGV_STALE), issues)
    }

    @Test
    fun `bg outside pump range blocks calibration`() {
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.DEXCOM_G6,
            sgvMgdl = 150,
            sgvAtMillis = 999_000L,
            trendArrowText = "▶",
            trendRateMgdlPerMin = 0,
            bgText = "401",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = true,
            nowMillis = 1_000_000L,
            serviceEnabled = true,
            controlSupported = true,
            config = config,
        )

        assertEquals(listOf(CgmCalibrationIssue.BG_OUT_OF_RANGE), issues)
    }

    @Test
    fun `mmol bg is converted to canonical mgdl before range check`() {
        assertEquals(101, GlucoseConverter.parseToMgdl("5.6", GlucoseUnit.MMOL))
        assertEquals(40, GlucoseConverter.parseToMgdl("2.2", GlucoseUnit.MMOL))
        assertEquals(400, GlucoseConverter.parseToMgdl("22.2", GlucoseUnit.MMOL))
    }

    @Test
    fun `unsupported sensor blocks calibration`() {
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.LIBRE2,
            sgvMgdl = 150,
            sgvAtMillis = 999_000L,
            trendArrowText = "▶",
            trendRateMgdlPerMin = 0,
            bgText = "120",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = true,
            nowMillis = 1_000_000L,
            serviceEnabled = true,
            controlSupported = true,
            config = config,
        )

        assertTrue(CgmCalibrationIssue.SENSOR_UNSUPPORTED in issues)
    }

    @Test
    fun `unconfirmed bg blocks calibration`() {
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.DEXCOM_G6,
            sgvMgdl = 150,
            sgvAtMillis = 999_000L,
            trendArrowText = "▶",
            trendRateMgdlPerMin = 0,
            bgText = "120",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = false,
            nowMillis = 1_000_000L,
            serviceEnabled = true,
            controlSupported = true,
            config = config,
        )

        assertEquals(listOf(CgmCalibrationIssue.BG_NOT_CONFIRMED), issues)
    }

    @Test
    fun `control unsupported blocks remote calibration`() {
        val issues = cgmCalibrationIssues(
            sessionState = CGMSessionState.ACTIVE,
            sensor = CgmCalibrationSensor.DEXCOM_G6,
            sgvMgdl = 150,
            sgvAtMillis = 999_000L,
            trendArrowText = "▶",
            trendRateMgdlPerMin = 0,
            bgText = "120",
            bgUnit = GlucoseUnit.MGDL,
            bgConfirmed = true,
            nowMillis = 1_000_000L,
            serviceEnabled = true,
            controlSupported = false,
            config = config,
        )

        assertFalse(issues.isEmpty())
        assertEquals(listOf(CgmCalibrationIssue.CONTROL_UNSUPPORTED), issues)
    }

    @Test
    fun `x2 opens calibration for the pending real-device trial`() {
        assertTrue(cgmCalibrationControlSupported(KnownDeviceModel.TSLIM_X2))
    }

    @Test
    fun `mobi keeps calibration enabled`() {
        assertTrue(cgmCalibrationControlSupported(KnownDeviceModel.MOBI))
    }

    @Test
    fun `unknown pump blocks calibration`() {
        assertFalse(cgmCalibrationControlSupported(null))
    }
}
