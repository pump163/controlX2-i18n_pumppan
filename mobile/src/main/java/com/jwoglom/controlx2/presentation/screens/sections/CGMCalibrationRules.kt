package com.jwoglom.controlx2.presentation.screens.sections

import com.jwoglom.controlx2.shared.capability.Capability
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.util.canControlPump
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CgmStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyStatusHistoryLog
import com.pumppan.controlx2.bolus.state.CgmCalibrationConfig
import kotlin.math.abs

/** 校准页识别到的探头型号。`LIBRE2` 对应 Tandem 口径的 “2 Plus / FSL2”。 */
enum class CgmCalibrationSensor(val configKey: String) {
    DEXCOM_G6("DEXCOM_G6"),
    DEXCOM_G7("DEXCOM_G7"),
    LIBRE2("LIBRE2"),
    LIBRE3("LIBRE3"),
    NONE("NONE"),
    UNKNOWN("UNKNOWN"),
}

enum class CgmCalibrationSensorSource {
    /** Mobi 的 `CgmStatusV2Response` 直接给出的当前会话型号。 */
    STATUS,

    /** X2 没有状态型号，退到会话开始后的最近一条 `DailyStatusHistoryLog`。 */
    HISTORY,

    /** 日状态记录早于本次会话启动：只能作为“最近一次已知型号”兜底，UI 会标注。 */
    HISTORY_RECENT,

    NONE,
}

data class CgmCalibrationSensorResolution(
    val sensor: CgmCalibrationSensor,
    val source: CgmCalibrationSensorSource,
)

/**
 * 话题：先判断“当前激活探头”。
 *
 * 顺序固定：
 * 1. 状态响应（仅 Mobi 等支持 `CgmStatusV2Response` 的机型）优先；
 * 2. X2 用最近日状态日志，但**只接受会话开始之后**的记录——否则昨天 G6、今天 G7
 *    会把旧型号当当前型号；
 * 3. 都没有则 `UNKNOWN`，校准页不给执行。
 */
fun resolveCgmCalibrationSensor(
    statusType: CgmStatusV2Response.CgmSensorType?,
    historySensor: DailyStatusHistoryLog.SensorType?,
    historyPumpTimeSec: Long?,
    sessionStartedPumpTimeSec: Long?,
): CgmCalibrationSensorResolution {
    statusType?.toCalibrationSensor()?.let {
        return CgmCalibrationSensorResolution(it, CgmCalibrationSensorSource.STATUS)
    }

    if (historySensor != null) {
        val currentForSession = sessionStartedPumpTimeSec != null &&
            historyPumpTimeSec != null &&
            historyPumpTimeSec >= sessionStartedPumpTimeSec
        val mapped = historySensor.toCalibrationSensor()
        if (mapped != CgmCalibrationSensor.UNKNOWN) {
            return CgmCalibrationSensorResolution(
                mapped,
                when {
                    mapped == CgmCalibrationSensor.NONE -> CgmCalibrationSensorSource.NONE
                    currentForSession -> CgmCalibrationSensorSource.HISTORY
                    // 日状态日志可能只在每天零点写一条；会话启动后还没有新记录时，
                    // 用“最近一次已知型号”兜底，但 UI 必须标注它不是本次会话证据。
                    else -> CgmCalibrationSensorSource.HISTORY_RECENT
                },
            )
        }
    }

    return CgmCalibrationSensorResolution(
        CgmCalibrationSensor.UNKNOWN,
        CgmCalibrationSensorSource.NONE,
    )
}

private fun CgmStatusV2Response.CgmSensorType.toCalibrationSensor(): CgmCalibrationSensor? =
    when (this) {
        CgmStatusV2Response.CgmSensorType.DEXCOM_G6 -> CgmCalibrationSensor.DEXCOM_G6
        CgmStatusV2Response.CgmSensorType.DEXCOM_G7 -> CgmCalibrationSensor.DEXCOM_G7
        CgmStatusV2Response.CgmSensorType.FSL2 -> CgmCalibrationSensor.LIBRE2
        CgmStatusV2Response.CgmSensorType.NOT_APPLICABLE,
        CgmStatusV2Response.CgmSensorType.UNKNOWN -> null
    }

private fun DailyStatusHistoryLog.SensorType.toCalibrationSensor(): CgmCalibrationSensor =
    when (this) {
        DailyStatusHistoryLog.SensorType.CGM_TYPE_DEXCOM_G6 -> CgmCalibrationSensor.DEXCOM_G6
        DailyStatusHistoryLog.SensorType.CGM_TYPE_DEXCOM_G7 -> CgmCalibrationSensor.DEXCOM_G7
        DailyStatusHistoryLog.SensorType.CGM_TYPE_LIBRE2 -> CgmCalibrationSensor.LIBRE2
        DailyStatusHistoryLog.SensorType.CGM_TYPE_LIBRE3 -> CgmCalibrationSensor.LIBRE3
        DailyStatusHistoryLog.SensorType.CGM_TYPE_NONE -> CgmCalibrationSensor.NONE
    }

/**
 * CGM 校准的控制闸门。
 *
 * 2026-11-26 用户拍板：X2 先开放校准，等下次活跃 CGM 会话真机实测。
 * 实测成功就保持开放；失败则直接把 X2 分支删掉、写死“不支持”，不做运行时开关。
 * 其余控制项仍受 `canControlPump` 的 X2 只读总闸约束，这里只放开校准这一条路径。
 */
fun cgmCalibrationControlSupported(model: KnownDeviceModel?): Boolean =
    model == KnownDeviceModel.TSLIM_X2 ||
        canControlPump(model, Capability.CGM_MANAGEMENT)

enum class CgmCalibrationIssue {
    SERVICE_DISABLED,
    CONTROL_UNSUPPORTED,
    CONFIG_DISABLED,
    SESSION_INACTIVE,
    SENSOR_UNKNOWN,
    SENSOR_UNSUPPORTED,
    SGV_UNAVAILABLE,
    SGV_OUT_OF_RANGE,
    SGV_STALE,
    TREND_TOO_FAST,
    BG_EMPTY,
    BG_INVALID,
    BG_OUT_OF_RANGE,
    BG_NOT_CONFIRMED,
}

/**
 * 校准安全闸门。所有阈值来自 `pump-capabilities.json` 的 `wizard.cgmCalibration`，
 * 这里不写死任何数值。
 */
fun cgmCalibrationIssues(
    sessionState: CGMSessionState?,
    sensor: CgmCalibrationSensor,
    sgvMgdl: Int?,
    sgvAtMillis: Long?,
    trendArrowText: String?,
    trendRateMgdlPerMin: Int?,
    bgText: String,
    bgUnit: GlucoseUnit,
    bgConfirmed: Boolean,
    nowMillis: Long,
    serviceEnabled: Boolean,
    controlSupported: Boolean,
    config: CgmCalibrationConfig,
): List<CgmCalibrationIssue> {
    val issues = mutableListOf<CgmCalibrationIssue>()

    if (!serviceEnabled) issues += CgmCalibrationIssue.SERVICE_DISABLED
    if (!controlSupported) issues += CgmCalibrationIssue.CONTROL_UNSUPPORTED
    if (!config.enabled) issues += CgmCalibrationIssue.CONFIG_DISABLED
    if (sessionState != CGMSessionState.ACTIVE) issues += CgmCalibrationIssue.SESSION_INACTIVE

    when (sensor) {
        CgmCalibrationSensor.UNKNOWN,
        CgmCalibrationSensor.NONE -> issues += CgmCalibrationIssue.SENSOR_UNKNOWN

        else -> if (sensor.configKey !in config.supportedSensors) {
            issues += CgmCalibrationIssue.SENSOR_UNSUPPORTED
        }
    }

    if (sgvMgdl == null || sgvMgdl <= 0) {
        issues += CgmCalibrationIssue.SGV_UNAVAILABLE
    } else if (sgvMgdl !in config.sgvMinMgdl..config.sgvMaxMgdl) {
        issues += CgmCalibrationIssue.SGV_OUT_OF_RANGE
    }

    if (sgvAtMillis == null ||
        nowMillis - sgvAtMillis > config.sgvMaxAgeMillis ||
        nowMillis < sgvAtMillis
    ) {
        issues += CgmCalibrationIssue.SGV_STALE
    }

    // 手册 23.1：趋势箭头向上/向下/双向上/双向下时不要校准。
    // 箭头文本来自 `HomeScreenMirrorResponse.CGMTrendIcon.arrow()`，与泵主屏一致。
    val fastArrow = trendArrowText?.trim() in setOf("▲▲", "▲", "▼▼", "▼")
    val fastRate = trendRateMgdlPerMin != null &&
        abs(trendRateMgdlPerMin.toDouble()) > config.maxTrendRateMgdlPerMin
    if (fastArrow || fastRate) {
        issues += CgmCalibrationIssue.TREND_TOO_FAST
    }

    val parsedBg = GlucoseConverter.parseToMgdl(bgText, bgUnit)
    if (bgText.isBlank()) {
        issues += CgmCalibrationIssue.BG_EMPTY
    } else if (parsedBg == null) {
        issues += CgmCalibrationIssue.BG_INVALID
    } else if (parsedBg !in config.bgMinMgdl..config.bgMaxMgdl) {
        issues += CgmCalibrationIssue.BG_OUT_OF_RANGE
    }

    if (config.requireRecentBgConfirmation && !bgConfirmed) {
        issues += CgmCalibrationIssue.BG_NOT_CONFIRMED
    }

    return issues
}
