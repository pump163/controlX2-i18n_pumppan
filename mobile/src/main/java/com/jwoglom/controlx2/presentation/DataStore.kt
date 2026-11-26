package com.jwoglom.controlx2.presentation

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.MutableLiveData
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcCondition
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalculatorBuilder
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteBgEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CgmStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.controlStream.DetectingCartridgeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.ExitFillTubingModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillTubingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.PumpingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import timber.log.Timber
import java.time.Instant

class DataStore {
    val pumpConnected = MutableLiveData<Boolean>()
    val pumpLastConnectionTimestamp = MutableLiveData<Instant>()
    val pumpLastMessageTimestamp = MutableLiveData<Instant>()
    val watchConnected = MutableLiveData<Boolean>()

    val pumpSetupStage = MutableLiveData<PumpSetupStage>(PumpSetupStage.WAITING_PUMP_FINDER_INIT)
    val pumpFinderPumps = MutableLiveData<List<Pair<String, String>>>() // pump name, pump MAC
    val setupDeviceName = MutableLiveData<String>()
    val pumpReadyState = MutableLiveData<PumpReadyState>()
    val setupPairingCodeType = MutableLiveData<PairingCodeType>()
    val pumpSid = MutableLiveData<Int>()
    val setupDeviceModel = MutableLiveData<String>()
    val pumpCriticalError = MutableLiveData<PumpCriticalErrorState?>()

    val notificationBundle = MutableLiveData<NotificationBundle>(NotificationBundle())
    val batteryPercent = MutableLiveData<Int>()
    val batteryCharging = MutableLiveData<Boolean>()
    val iobUnits = MutableLiveData<Double>()
    /** 最近一条 `ControlIQIOBResponse` 的本地到达时刻；用于向导判定 IOB 是否在有效窗口内。 */
    val iobUpdatedAtMillis = MutableLiveData<Long>()
    /** 最近一次输注记录的时刻（本机发送的，或泵历史里新增的）；向导据此判「近 5 分钟有输注」。 */
    val lastInfusionAtMillis = MutableLiveData<Long>()
    /** 泵真相层：`45` 显示大剂量正在输注（REQUESTING / DELIVERING 且带 bolusId）。 */
    val bolusDelivering = MutableLiveData<Boolean>()
    /** 最近一条大剂量当前状态（`45`）的本地到达时刻。 */
    val bolusStatusUpdatedAtMillis = MutableLiveData<Long>()
    /** 泵真相层：`47` / `-73` 显示**延展**正在输注（bolusStatus≠0 且带 bolusId、duration>0）。 */
    val extendedBolusActive = MutableLiveData<Boolean>()
    /** 最近一条延展状态（`47` / `-73`）的本地到达时刻。 */
    val extendedBolusUpdatedAtMillis = MutableLiveData<Long>()
    val cartridgeRemainingUnits = MutableLiveData<Int>()
    val cartridgeRemainingEstimate = MutableLiveData<Boolean>()
    val lastBolusStatus = MutableLiveData<String>()
    val controlIQStatus = MutableLiveData<String>()
    val controlIQMode = MutableLiveData<UserMode>()
    val controlIQEnabled = MutableLiveData<Boolean>()
    val controlIQWeight = MutableLiveData<Int>()
    val controlIQWeightUnit = MutableLiveData<String>()
    val controlIQTotalDailyInsulin = MutableLiveData<Int>()
    val basalRate = MutableLiveData<String>()
    /**
     * 当前 Personal Profile 段的基础率（不是被 Temp Rate / Control-IQ 调整后的实际输注率）。
     *
     * Temp Rate 的百分比口径是“相对 programmed basal rate”，所以临基校验必须优先用它；
     * [basalRate] 保留给页面展示“当前实际基础率”，两者不能混用。
     */
    val profileBasalRate = MutableLiveData<String>()
    var basalStatus = MutableLiveData<BasalStatus>()
    var tempRateActive = MutableLiveData<Boolean>()
    var tempRateDetails = MutableLiveData<TempRateResponse>()
    val pumpGlobalsResponse = MutableLiveData<PumpGlobalsResponse>()
    val controlIQInfoResponse = MutableLiveData<ControlIQInfoAbstractResponse>()
    val controlIQSleepScheduleResponse = MutableLiveData<ControlIQSleepScheduleResponse>()
    val globalMaxBolusSettingsResponse = MutableLiveData<GlobalMaxBolusSettingsResponse>()
    val basalLimitSettingsResponse = MutableLiveData<BasalLimitSettingsResponse>()
    val cgmSessionState = MutableLiveData<CGMSessionState>()
    val cgmSessionExpireRelative = MutableLiveData<String>()
    val cgmSessionExpireExact = MutableLiveData<String>()
    /** 激活 CGM 的探头型号；X2 的 CGMStatusResponse 不含此字段，仅在 Mobi 的 V2 回包写入。 */
    val cgmSensorType = MutableLiveData<CgmStatusV2Response.CgmSensorType>()
    /** 当前会话启动时刻（泵 2008 epoch 秒）；用于判断历史日志里的探头型号是否属于本会话。 */
    val cgmSessionStartedPumpTimeSec = MutableLiveData<Long>()
    val cgmTransmitterStatus = MutableLiveData<String>()
    /** Pump-side CGM high/low alert thresholds, mg/dL. Null when disabled or unavailable. */
    val cgmHighAlertThreshold = MutableLiveData<Int>()
    val cgmLowAlertThreshold = MutableLiveData<Int>()
    val cgmReading = MutableLiveData<Int>()
    /** 实时 CGM 读数**收到**的本地时间；EGV 状态不可用时置空。向导据此判「读不到 / 过期」。 */
    val cgmReadingAt = MutableLiveData<Long>()
    val cgmDelta = MutableLiveData<Int>()
    val cgmStatusText = MutableLiveData<String>()
    val cgmHighLowState = MutableLiveData<String>()
    val cgmDeltaArrow = MutableLiveData<String>()
    val cgmSetupG6TxId = MutableLiveData<String>()
    val cgmSetupG6SensorCode = MutableLiveData<String>()
    val cgmSetupG7SensorCode = MutableLiveData<String>()
    val savedG7PairingCode = MutableLiveData<Int>()
    val idpManager = MutableLiveData<IDPManager>(IDPManager())

    val bolusCalcDataSnapshot = MutableLiveData<BolusCalcDataSnapshotResponse>()
    /** 泵参数快照**收到**的本地时间（只在非缓存回包时写入）；向导据此判过期。 */
    val bolusCalcDataSnapshotAt = MutableLiveData<Long>()
    val bolusCalcLastBG = MutableLiveData<LastBGResponse>()
    val maxBolusAmount = MutableLiveData<Int>()

    val landingBasalDisplayedText = MutableLiveData<String>()
    val landingControlIQDisplayedText = MutableLiveData<String>()

    val bolusCalculatorBuilder = MutableLiveData<BolusCalculatorBuilder>()
    val bolusCurrentParameters = MutableLiveData<BolusParameters>()
    val bolusCurrentConditions = MutableLiveData<List<BolusCalcCondition>>()
    val bolusConditionsPrompt = MutableLiveData<MutableList<BolusCalcCondition>>()
    val bolusConditionsPromptAcknowledged = MutableLiveData<MutableList<BolusCalcCondition>>()
    val bolusConditionsExcluded = MutableLiveData<MutableSet<BolusCalcCondition>>()
    val bolusFinalParameters = MutableLiveData<BolusParameters>()
    val bolusFinalCalcUnits = MutableLiveData<BolusCalcUnits>()
    val bolusFinalConditions = MutableLiveData<Set<BolusCalcCondition>>()

    val bolusUnitsRawValue = MutableLiveData<String?>()
    val bolusCarbsRawValue = MutableLiveData<String?>()
    val bolusGlucoseRawValue = MutableLiveData<String?>()

    val tempRatePercentRawValue = MutableLiveData<String?>()
    val tempRateMinutesRawValue = MutableLiveData<String?>()
    val tempRateHoursRawValue = MutableLiveData<String?>()

    val timeSinceResetResponse = MutableLiveData<TimeSinceResetResponse>()
    /** TimeSinceResetResponse **收到**的本地时间；校准发送前据此判断泵时间是否够新。 */
    val timeSinceResetResponseAt = MutableLiveData<Long>()
    val loadStatusResponse = MutableLiveData<LoadStatusResponse>()
    val bolusPermissionResponse = MutableLiveData<BolusPermissionResponse>()
    val bolusCarbEntryResponse = MutableLiveData<RemoteCarbEntryResponse>()
    /** 独立 CGM 校准（RemoteBgEntry，-73）的回包；页面据此区分 accepted / failed。 */
    val remoteBgEntryResponse = MutableLiveData<RemoteBgEntryResponse>()
    val remoteBgEntryResponseAt = MutableLiveData<Long>()
    val bolusInitiateResponse = MutableLiveData<InitiateBolusResponse>()
    val bolusCancelResponse = MutableLiveData<CancelBolusResponse>()
    val lastBolusStatusResponse = MutableLiveData<LastBolusStatusAbstractResponse>()
    val bolusCurrentResponse = MutableLiveData<CurrentBolusStatusResponse>()

    val inChangeCartridgeMode = MutableLiveData<Boolean>()
    val inFillTubingMode = MutableLiveData<Boolean>()
    val enterChangeCartridgeState = MutableLiveData<EnterChangeCartridgeModeStateStreamResponse>()
    val detectingCartridgeState = MutableLiveData<DetectingCartridgeStateStreamResponse>()
    val fillTubingState = MutableLiveData<FillTubingStateStreamResponse>()
    val exitFillTubingState = MutableLiveData<ExitFillTubingModeStateStreamResponse>()
    val fillCannulaState = MutableLiveData<FillCannulaStateStreamResponse>()
    val pumpingState = MutableLiveData<PumpingStateStreamResponse>()

    val historyLogStatus = MutableLiveData<HistoryLogStatusResponse>()

    val historyLogCache = MutableLiveData<MutableMap<Long, HistoryLog>>(mutableMapOf())
    val debugMessageCache = MutableLiveData<List<Pair<Message, Instant>>>()
    val debugPromptAwaitingResponses = MutableLiveData<MutableSet<String>>()

    val glucoseUnitPreference = MutableLiveData<GlucoseUnit>()

    /**
     * 日志观察者只做调试输出，但 `observeForever` 必须在主线程注册。
     *
     * `dataStore` 是顶层懒初始化对象：闹钟冷启动、后台发送器或查询协程可能先于
     * Activity 触碰它，此时构造发生在工作线程。直接注册会抛
     * 「Cannot invoke observeForever on a background thread」并带崩进程；
     * 这里把注册切回主线程，DataStore 本身仍可在任意线程安全构造。
     */
    private fun <T> MutableLiveData<T>.logOnChange(fieldName: String) {
        val register = {
            var initialized = false
            var previous: Any? = null
            observeForever { current ->
                if (!initialized || previous != current) {
                    Timber.d("DataStore.$fieldName=$current")
                    previous = current
                    initialized = true
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            register()
        } else {
            Handler(Looper.getMainLooper()).post(register)
        }
    }

    init {
        pumpConnected.logOnChange("pumpConnected")
        pumpLastConnectionTimestamp.logOnChange("pumpLastConnectionTimestamp")
        pumpLastMessageTimestamp.logOnChange("pumpLastMessageTimestamp")
        watchConnected.logOnChange("watchConnected")

        pumpSetupStage.logOnChange("setupStage")
        pumpFinderPumps.logOnChange("pumpFinderPumps")
        setupDeviceName.logOnChange("setupDeviceName")
        setupPairingCodeType.logOnChange("setupPairingCodeType")
        pumpSid.logOnChange("pumpSid")
        setupDeviceModel.logOnChange("setupDeviceModel")
        pumpCriticalError.logOnChange("pumpCriticalError")

        notificationBundle.logOnChange("notificationBundle")
        batteryPercent.logOnChange("batteryPercent")
        batteryCharging.logOnChange("batteryCharging")
        iobUnits.logOnChange("iobUnits")
        iobUpdatedAtMillis.logOnChange("iobUpdatedAtMillis")
        lastInfusionAtMillis.logOnChange("lastInfusionAtMillis")
        bolusDelivering.logOnChange("bolusDelivering")
        bolusStatusUpdatedAtMillis.logOnChange("bolusStatusUpdatedAtMillis")
        extendedBolusActive.logOnChange("extendedBolusActive")
        extendedBolusUpdatedAtMillis.logOnChange("extendedBolusUpdatedAtMillis")
        cartridgeRemainingUnits.logOnChange("cartridgeRemainingUnits")
        cartridgeRemainingEstimate.logOnChange("cartridgeRemainingEstimate")
        lastBolusStatus.logOnChange("lastBolusStatus")
        controlIQStatus.logOnChange("controlIQStatus")
        controlIQMode.logOnChange("controlIQMode")
        controlIQEnabled.logOnChange("controlIQEnabled")
        controlIQWeight.logOnChange("controlIQWeight")
        controlIQWeightUnit.logOnChange("controlIQWeightUnit")
        controlIQTotalDailyInsulin.logOnChange("controlIQTotalDailyInsulin")
        basalRate.logOnChange("basalRate")
        basalStatus.logOnChange("basalStatus")
        tempRateActive.logOnChange("tempRateActive")
        tempRateDetails.logOnChange("tempRateDetails")
        pumpGlobalsResponse.logOnChange("pumpGlobalsResponse")
        controlIQInfoResponse.logOnChange("controlIQInfoResponse")
        controlIQSleepScheduleResponse.logOnChange("controlIQSleepScheduleResponse")
        globalMaxBolusSettingsResponse.logOnChange("globalMaxBolusSettingsResponse")
        basalLimitSettingsResponse.logOnChange("basalLimitSettingsResponse")
        cgmSessionState.logOnChange("cgmSessionState")
        cgmSessionExpireRelative.logOnChange("cgmSessionExpireRelative")
        cgmSessionExpireExact.logOnChange("cgmSessionExpireExact")
        cgmSensorType.logOnChange("cgmSensorType")
        cgmSessionStartedPumpTimeSec.logOnChange("cgmSessionStartedPumpTimeSec")
        cgmTransmitterStatus.logOnChange("cgmTransmitterStatus")
        cgmHighAlertThreshold.logOnChange("cgmHighAlertThreshold")
        cgmLowAlertThreshold.logOnChange("cgmLowAlertThreshold")
        cgmReading.logOnChange("cgmReading")
        cgmReadingAt.logOnChange("cgmReadingAt")
        cgmDelta.logOnChange("cgmDelta")
        cgmStatusText.logOnChange("cgmStatusText")
        cgmHighLowState.logOnChange("cgmHighLowState")
        cgmDeltaArrow.logOnChange("cgmDeltaArrow")
        cgmSetupG6TxId.logOnChange("cgmSetupG6TxId")
        cgmSetupG6SensorCode.logOnChange("cgmSetupG6SensorId")
        cgmSetupG7SensorCode.logOnChange("cgmSetupG7SensorId")
        savedG7PairingCode.logOnChange("savedG7PairingCode")
        idpManager.logOnChange("idpManager")


        bolusCalcDataSnapshot.logOnChange("bolusCalcDataSnapshot")
        bolusCalcDataSnapshotAt.logOnChange("bolusCalcDataSnapshotAt")
        bolusCalcLastBG.logOnChange("bolusCalcLastBG")
        maxBolusAmount.logOnChange("maxBolusAmount")

        landingBasalDisplayedText.logOnChange("landingBasalDisplayedText")
        landingControlIQDisplayedText.logOnChange("landingControlIQDisplayedText")

        bolusCalculatorBuilder.logOnChange("bolusCalculatorBuilder")
        bolusCurrentParameters.logOnChange("bolusCurrentParameters")
        bolusCurrentConditions.logOnChange("bolusCurrentConditions")
        bolusConditionsPrompt.logOnChange("bolusConditionsPrompt")
        bolusConditionsPromptAcknowledged.logOnChange("bolusConditionsPromptAcknowledged")
        bolusConditionsExcluded.logOnChange("bolusConditionsExcluded")
        bolusFinalParameters.logOnChange("bolusFinalParameters")
        bolusFinalCalcUnits.logOnChange("bolusFinalCalcUnits")
        bolusFinalConditions.logOnChange("bolusFinalConditions")

        bolusUnitsRawValue.logOnChange("bolusUnitsRawValue")
        bolusCarbsRawValue.logOnChange("bolusCarbsRawValue")
        bolusGlucoseRawValue.logOnChange("bolusGlucoseRawValue")

        tempRatePercentRawValue.logOnChange("tempRatePercentRawValue")
        tempRateMinutesRawValue.logOnChange("tempRateMinutesRawValue")
        tempRateHoursRawValue.logOnChange("tempRateHoursRawValue")

        timeSinceResetResponse.logOnChange("timeSinceResetResponse")
        timeSinceResetResponseAt.logOnChange("timeSinceResetResponseAt")
        remoteBgEntryResponse.logOnChange("remoteBgEntryResponse")
        remoteBgEntryResponseAt.logOnChange("remoteBgEntryResponseAt")
        loadStatusResponse.logOnChange("loadStatusResponse")
        bolusPermissionResponse.logOnChange("bolusPermissionResponse")
        bolusCarbEntryResponse.logOnChange("bolusCarbEntryResponse")
        bolusInitiateResponse.logOnChange("bolusInitiateResponse")
        bolusCancelResponse.logOnChange("bolusCancelResponse")
        bolusCurrentResponse.logOnChange("bolusCurrentResponse")

        inChangeCartridgeMode.logOnChange("inChangeCartridgeMode")
        inFillTubingMode.logOnChange("inFillTubingMode")
        enterChangeCartridgeState.logOnChange("enterChangeCartridgeState")
        detectingCartridgeState.logOnChange("detectingCartridgeState")
        fillTubingState.logOnChange("fillTubingState")
        exitFillTubingState.logOnChange("exitFillTubingState")
        fillCannulaState.logOnChange("fillCannulaState")
        pumpingState.logOnChange("pumpingState")

        historyLogStatus.logOnChange("historyLogStatus")

        historyLogCache.logOnChange("historyLogCache")
        debugMessageCache.logOnChange("debugMessageCache")
        debugPromptAwaitingResponses.logOnChange("debugPromptAwaitingResponses")

        glucoseUnitPreference.logOnChange("glucoseUnitPreference")
    }


}

/**
 * Coalesced pump-critical-error state held by [DataStore.pumpCriticalError].
 * Same `presentation.name` arriving repeatedly bumps `occurrences`/`lastSeenAt`
 * rather than replacing — see MainActivity's FROM_PUMP_PUMP_CRITICAL_ERROR handler.
 */
data class PumpCriticalErrorState(
    val presentation: ErrorPresentation,
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
    val occurrences: Int,
    val errorStage: PumpSetupStage?,
)
