package com.pumppan.controlx2.debug

import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.PumpClock
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 调试旁路：在没有真机泵/手表的模拟器里，向 DataStore 与历史日志库灌入一组静态 mock 状态，
 * 用于调通 Dashboard 的 CGM 图表与状态卡片。仅由 PumppanPrefs.debugMockPumpEnabled 开关触发，
 * 不接入 CommService、不发 BLE、不下发任何泵指令；关闭开关后重启即回到空态。
 */
internal object MockPumpState {

    // ── mock 默认值（调试用，集中在此便于调整；非业务阈值，不进真机链路） ──
    internal const val DEFAULT_PUMP_SID = 627
    private const val MOCK_BATTERY_PERCENT = 82
    private const val MOCK_CARTRIDGE_UNITS = 125
    private const val MOCK_IOB_UNITS = 0.45
    private const val MOCK_BASAL_RATE = "0.85u"
    private const val MOCK_CGM_READING = 128
    private const val MOCK_CGM_DELTA = 2              // 0.1 mg/dL/min
    private const val MOCK_HIGH_THRESHOLD = 180
    private const val MOCK_LOW_THRESHOLD = 70
    private const val MOCK_BASAL_LIMIT_MILLIUNITS = 5000L // 5.0 U/hr
    private const val CGM_POINT_COUNT = 72           // 近 6h，5 分钟一点
    private const val CGM_INTERVAL_SEC = 300L
    private const val CGM_BASELINE_MGDL = 120
    private const val CGM_AMPLITUDE_MGDL = 35

    fun seed(dataStore: DataStore, pumpSid: Int) {
        val sid = if (pumpSid > 0) pumpSid else DEFAULT_PUMP_SID
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val pumpNow = PumpClock.expectedPumpTimeSec(now, zone)

        // 泵连接 / 状态面
        dataStore.pumpConnected.value = true
        dataStore.pumpLastConnectionTimestamp.value = now
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_CONNECTED
        dataStore.pumpSid.value = sid
        dataStore.setupDeviceName.value = "t:slim X2 ***789"
        dataStore.setupDeviceModel.value = "X2"

        dataStore.batteryPercent.value = MOCK_BATTERY_PERCENT
        dataStore.batteryCharging.value = false
        dataStore.cartridgeRemainingUnits.value = MOCK_CARTRIDGE_UNITS
        dataStore.cartridgeRemainingEstimate.value = false

        dataStore.iobUnits.value = MOCK_IOB_UNITS
        dataStore.iobUpdatedAtMillis.value = now.toEpochMilli()

        dataStore.basalRate.value = MOCK_BASAL_RATE
        dataStore.profileBasalRate.value = MOCK_BASAL_RATE
        dataStore.basalStatus.value = BasalStatus.ON
        dataStore.controlIQMode.value = UserMode.NONE
        dataStore.controlIQStatus.value = "On"
        dataStore.lastBolusStatus.value = "2.50u at 10:24"

        // 实时 CGM 状态
        dataStore.cgmReading.value = MOCK_CGM_READING
        dataStore.cgmDelta.value = MOCK_CGM_DELTA
        dataStore.cgmReadingAt.value = now.toEpochMilli()
        dataStore.cgmDeltaArrow.value = "↗"
        dataStore.cgmHighLowState.value = "IN_RANGE"
        dataStore.cgmStatusText.value = ""
        dataStore.cgmHighAlertThreshold.value = MOCK_HIGH_THRESHOLD
        dataStore.cgmLowAlertThreshold.value = MOCK_LOW_THRESHOLD

        dataStore.cgmSessionState.value = CGMSessionState.ACTIVE
        dataStore.cgmSessionExpireRelative.value = "5 days left"
        dataStore.cgmTransmitterStatus.value = "OK"
        dataStore.cgmSessionStartedPumpTimeSec.value = pumpNow - 2L * 24 * 3600

        // 图表 / 基础率上限依赖的两个 Response 对象
        dataStore.timeSinceResetResponse.value =
            TimeSinceResetResponse(pumpNow, 30L * 24 * 3600)
        dataStore.timeSinceResetResponseAt.value = now.toEpochMilli()
        dataStore.basalLimitSettingsResponse.value =
            BasalLimitSettingsResponse(MOCK_BASAL_LIMIT_MILLIUNITS, MOCK_BASAL_LIMIT_MILLIUNITS)

        Timber.i("MockPumpState: seeded pump state for sid=$sid")
    }

    suspend fun seedHistoryLogs(repo: HistoryLogRepo, pumpSid: Int) = withContext(Dispatchers.IO) {
        val sid = if (pumpSid > 0) pumpSid else DEFAULT_PUMP_SID
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val pumpNow = PumpClock.expectedPumpTimeSec(now, zone)

        repeat(CGM_POINT_COUNT) { index ->
            val ageSec = (CGM_POINT_COUNT - 1 - index) * CGM_INTERVAL_SEC
            val pumpTimeSec = pumpNow - ageSec
            val wave = CGM_BASELINE_MGDL +
                (CGM_AMPLITUDE_MGDL * sin(index / 4.0)).roundToInt()
            val mgdl = wave.coerceIn(70, 180)
            val log = DexcomG6CGMHistoryLog(
                pumpTimeSec,
                (index + 1).toLong(),
                0,   // glucoseValueStatus: PRECISE_VALUE
                1,   // cgmDataType: FIVE_MINUTE_READING
                0,   // rate (0.1 mg/dL/min)
                6,   // algorithmState
                -89, // rssi
                mgdl,
                pumpTimeSec, // EGV timestamp（泵时钟域）
                481, // egvInfo bitmask（沿用 preview 取值）
                0    // interval
            )
            repo.insert(log, sid)
        }
        Timber.i("MockPumpState: inserted $CGM_POINT_COUNT mock CGM logs for sid=$sid")
    }
}
