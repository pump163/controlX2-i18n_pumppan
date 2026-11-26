@file:OptIn(ExperimentalMaterial3Api::class)

package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.components.HeaderLine
import com.jwoglom.controlx2.presentation.components.input.GlucoseUnitToggle
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.icons.filled.SensorAlert
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.BloodGlucoseReadingSource
import com.jwoglom.pumpx2.pump.messages.models.BloodGlucoseReadingType
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusCRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CgmStatusV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyStatusHistoryLog
import com.pumppan.controlx2.bolus.state.CgmCalibrationConfig
import com.pumppan.controlx2.bolus.state.PumpCapabilities
import com.pumppan.controlx2.query.QueryCoordinatorHolder
import com.pumppan.controlx2.query.QueryDomainRequests
import kotlinx.coroutines.delay

private sealed interface CalibrationOutcome {
    data object Idle : CalibrationOutcome
    data object WaitingPumpTime : CalibrationOutcome
    data object Sending : CalibrationOutcome
    data object Success : CalibrationOutcome
    data class Rejected(val status: Int) : CalibrationOutcome
    data object Timeout : CalibrationOutcome
    data object PumpTimeTimeout : CalibrationOutcome
}

/**
 * 控制页 → CGM 设置 → “校准 CGM” 独立页。
 *
 * 页面只做三件事：判断当前探头是否可校准、把 SGV/单位/BG 摆清楚、把执行结果如实回报。
 * 单位换算与锁定统一走 [GlucoseConverter] + [Prefs] + [GlucoseUnitToggle]，
 * 不在这里复制大剂量向导的 `GlucoseUnit` / `bolus_wizard_prefs`。
 */
@Composable
fun CGMCalibration(
    innerPadding: PaddingValues = PaddingValues(),
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    navigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current

    val sessionState = ds.cgmSessionState.observeAsState()
    val statusSensor = ds.cgmSensorType.observeAsState()
    val sessionStartedPumpTimeSec = ds.cgmSessionStartedPumpTimeSec.observeAsState()
    val sgv = ds.cgmReading.observeAsState()
    val sgvAt = ds.cgmReadingAt.observeAsState()
    val trendArrowText = ds.cgmDeltaArrow.observeAsState()
    val trendRate = ds.cgmDelta.observeAsState()
    val timeResponse = ds.timeSinceResetResponse.observeAsState()
    val timeResponseAt = ds.timeSinceResetResponseAt.observeAsState()
    val remoteBgResponse = ds.remoteBgEntryResponse.observeAsState()
    val remoteBgResponseAt = ds.remoteBgEntryResponseAt.observeAsState()

    val dailyItemState = historyLogViewModel
        ?.latestItemsForType(DailyStatusHistoryLog::class.java, 1)
        ?.observeAsState(initial = emptyList<HistoryLogItem>())
    val dailyItem = dailyItemState?.value?.firstOrNull()
    val dailyStatus = remember(dailyItem?.seqId, dailyItem?.pumpTimeSec) {
        runCatching { dailyItem?.parse() as? DailyStatusHistoryLog }.getOrNull()
    }

    val model = determinePumpModel(ds.setupDeviceName.value ?: "")
    val config = PumpCapabilities.forModel(model).wizard.cgmCalibration
    val controlSupported = cgmCalibrationControlSupported(model)
    val serviceEnabled = Prefs(context).serviceEnabled()

    val resolution = remember(
        statusSensor.value,
        dailyStatus?.sensorTypeEnum,
        sessionStartedPumpTimeSec.value,
        dailyItem?.pumpTimeSec,
    ) {
        resolveCgmCalibrationSensor(
            statusType = statusSensor.value,
            historySensor = dailyStatus?.sensorTypeEnum,
            historyPumpTimeSec = dailyItem?.pumpTimeSec,
            sessionStartedPumpTimeSec = sessionStartedPumpTimeSec.value,
        )
    }

    var bgUnit by remember {
        mutableStateOf(
            ds.glucoseUnitPreference.value
                ?: Prefs(context).glucoseUnit()
                ?: GlucoseUnit.MGDL,
        )
    }
    var unitLocked by remember { mutableStateOf(Prefs(context).glucoseUnitLocked()) }
    var bgText by remember { mutableStateOf("") }
    var bgConfirmed by remember { mutableStateOf(false) }

    var pendingBgMgdl by remember { mutableStateOf<Int?>(null) }
    var pumpTimeWaitStartedAt by remember { mutableStateOf<Long?>(null) }
    var requestAt by remember { mutableStateOf<Long?>(null) }
    var inProgress by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<CalibrationOutcome>(CalibrationOutcome.Idle) }

    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            nowMillis = System.currentTimeMillis()
        }
    }

    val api = apiVersion()
    fun calibrationQueries(type: SendType) {
        sendPumpCommands(type, cgmCalibrationQueries(model, api))
    }

    DisposableEffect(Unit) {
        QueryCoordinatorHolder.setVisible(QueryDomainRequests.CGM_STATUS, true)
        onDispose { QueryCoordinatorHolder.setVisible(QueryDomainRequests.CGM_STATUS, false) }
    }

    LaunchedEffect(Unit) {
        calibrationQueries(SendType.STANDARD)
    }

    val activeCgm = sessionState.value == CGMSessionState.ACTIVE
    val bgMgdl = GlucoseConverter.parseToMgdl(bgText, bgUnit)
    val issues = cgmCalibrationIssues(
        sessionState = sessionState.value,
        sensor = resolution.sensor,
        sgvMgdl = sgv.value,
        sgvAtMillis = sgvAt.value,
        trendArrowText = trendArrowText.value,
        trendRateMgdlPerMin = trendRate.value,
        bgText = bgText,
        bgUnit = bgUnit,
        bgConfirmed = bgConfirmed,
        nowMillis = nowMillis,
        serviceEnabled = serviceEnabled,
        controlSupported = controlSupported,
        config = config,
    )

    // 先取一次新鲜泵时间，再带着 pumpTime 发校准；不拿缓存时间凑。
    LaunchedEffect(pendingBgMgdl, timeResponseAt, timeResponse.value) {
        val bg = pendingBgMgdl ?: return@LaunchedEffect
        val fetchedAt = timeResponseAt.value ?: return@LaunchedEffect
        val waitStarted = pumpTimeWaitStartedAt ?: return@LaunchedEffect
        val pumpTime = timeResponse.value?.pumpTimeSecondsSinceReset ?: return@LaunchedEffect
        if (fetchedAt <= waitStarted || pumpTime <= 0L) return@LaunchedEffect

        pendingBgMgdl = null
        pumpTimeWaitStartedAt = null
        requestAt = System.currentTimeMillis()
        inProgress = true
        outcome = CalibrationOutcome.Sending
        sendPumpCommands(
            SendType.STANDARD,
            listOf(
                RemoteBgEntryRequest(
                    bg,
                    true,
                    BloodGlucoseReadingType.MANUAL,
                    BloodGlucoseReadingSource.REMOTE,
                    pumpTime,
                    0,
                ),
            ),
        )
    }

    LaunchedEffect(pendingBgMgdl, pumpTimeWaitStartedAt) {
        if (pendingBgMgdl == null) return@LaunchedEffect
        delay(5_000)
        if (pendingBgMgdl != null) {
            pendingBgMgdl = null
            pumpTimeWaitStartedAt = null
            outcome = CalibrationOutcome.PumpTimeTimeout
        }
    }

    LaunchedEffect(inProgress, remoteBgResponseAt.value, remoteBgResponse.value) {
        val sentAt = requestAt ?: return@LaunchedEffect
        val responseAt = remoteBgResponseAt.value ?: return@LaunchedEffect
        if (!inProgress || responseAt <= sentAt) return@LaunchedEffect
        val response = remoteBgResponse.value ?: return@LaunchedEffect
        inProgress = false
        outcome = if (response.isSuccess) {
            CalibrationOutcome.Success
        } else {
            CalibrationOutcome.Rejected(response.status)
        }
        if (response.isSuccess) {
            bgConfirmed = false
            calibrationQueries(SendType.BUST_CACHE)
        }
    }

    LaunchedEffect(inProgress, requestAt) {
        if (!inProgress) return@LaunchedEffect
        delay(config.requestTimeoutMillis)
        if (inProgress) {
            inProgress = false
            outcome = CalibrationOutcome.Timeout
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = innerPadding,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.cgm_calibration_title)) },
                trailingContent = {
                    IconButton(
                        onClick = { calibrationQueries(SendType.BUST_CACHE) },
                        enabled = serviceEnabled,
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.cgm_calibration_refresh),
                        )
                    }
                },
            )
            Divider()
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.cgm_calibration_intro),
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (!activeCgm) {
                    InactiveCgmBanner()
                }

                SensorBlock(
                    resolution = resolution,
                    sessionState = sessionState.value,
                    config = config,
                )

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val sgvValue = sgv.value?.takeIf { it > 0 }
                    Text(
                        text = stringResource(R.string.cgm_calibration_current_sgv),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = sgvValue?.let { GlucoseConverter.format(it, bgUnit) } ?: "--",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = bgUnit.abbreviation,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (!trendArrowText.value.isNullOrBlank()) {
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = trendArrowText.value.orEmpty(),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                    }
                    Text(
                        text = sgvAgeText(if (sgvValue != null) sgvAt.value else null, nowMillis)
                            + if (sgvValue != null && trendRate.value != null) {
                                " · " + stringResource(
                                    R.string.cgm_calibration_trend_rate,
                                    GlucoseConverter.format(trendRate.value!!, bgUnit),
                                    bgUnit.abbreviation,
                                )
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.cgm_calibration_unit_row),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    GlucoseUnitToggle(
                        unit = bgUnit,
                        locked = unitLocked,
                        enabled = activeCgm,
                        onUnitChange = { newUnit ->
                            if (newUnit != bgUnit) {
                                val fromText = GlucoseConverter.parseToMgdl(bgText, bgUnit)
                                bgText = when {
                                    fromText != null -> GlucoseConverter.format(fromText, newUnit)
                                    else -> ""
                                }
                                bgUnit = newUnit
                                Prefs(context).setGlucoseUnit(newUnit)
                                ds.glucoseUnitPreference.value = newUnit
                                // 首页/CGM 图表与手表共用同一单位；只同步，不触发 app reload。
                                sendMessage(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, newUnit.name.toByteArray())
                            }
                        },
                        onLockChange = {
                            unitLocked = it
                            Prefs(context).setGlucoseUnitLocked(it)
                        },
                    )
                }

                val bgRangeIssues = setOf(
                    CgmCalibrationIssue.BG_INVALID,
                    CgmCalibrationIssue.BG_OUT_OF_RANGE,
                )
                val bgFieldError = bgText.isNotBlank() && issues.any { it in bgRangeIssues }
                OutlinedTextField(
                    value = bgText,
                    onValueChange = { raw ->
                        if (activeCgm) bgText = sanitizeGlucoseInput(raw, bgUnit)
                    },
                    enabled = activeCgm,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.cgm_calibration_bg_label)) },
                    singleLine = true,
                    isError = bgFieldError,
                    supportingText = {
                        Text(
                            when {
                                CgmCalibrationIssue.BG_INVALID in issues ->
                                    stringResource(R.string.cgm_calibration_bg_invalid)
                                CgmCalibrationIssue.BG_OUT_OF_RANGE in issues ->
                                    stringResource(
                                        R.string.cgm_calibration_bg_range,
                                        GlucoseConverter.format(config.bgMinMgdl, bgUnit),
                                        GlucoseConverter.format(config.bgMaxMgdl, bgUnit),
                                        bgUnit.abbreviation,
                                    )
                                else -> stringResource(R.string.cgm_calibration_bg_hint)
                            },
                        )
                    },
                    suffix = { Text(bgUnit.abbreviation) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (bgUnit == GlucoseUnit.MGDL) {
                            KeyboardType.Number
                        } else {
                            KeyboardType.Decimal
                        },
                    ),
                )

                if (config.requireRecentBgConfirmation) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = activeCgm) { bgConfirmed = !bgConfirmed },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = bgConfirmed,
                            enabled = activeCgm,
                            onCheckedChange = { bgConfirmed = it },
                        )
                        Text(
                            text = stringResource(R.string.cgm_calibration_bg_confirm),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                val displayIssues = if (activeCgm) visibleCalibrationIssues(issues) else emptyList()
                if (displayIssues.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        displayIssues.forEach { issue ->
                            Text(
                                text = "• " + calibrationIssueText(issue, config, bgUnit),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (issue == CgmCalibrationIssue.CONTROL_UNSUPPORTED) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }

                val pending = pendingBgMgdl != null || inProgress
                Button(
                    onClick = {
                        val bg = bgMgdl
                        if (bg != null) {
                            outcome = CalibrationOutcome.WaitingPumpTime
                            bgConfirmed = false
                            pendingBgMgdl = bg
                            pumpTimeWaitStartedAt = System.currentTimeMillis()
                            sendPumpCommands(
                                SendType.BUST_CACHE,
                                listOf(TimeSinceResetRequest()),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    enabled = activeCgm && issues.isEmpty() && !pending,
                ) {
                    if (pending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.size(10.dp))
                    }
                    Text(
                        when {
                            !activeCgm -> stringResource(R.string.cgm_calibration_no_active_cgm)
                            pendingBgMgdl != null -> stringResource(R.string.cgm_calibration_waiting_pump_time)
                            inProgress -> stringResource(R.string.cgm_calibration_sending)
                            else -> stringResource(R.string.cgm_calibration_execute)
                        },
                    )
                }

                CalibrationOutcomeText(outcome)
            }
        }

        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.cgm_back)) },
                leadingContent = {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cgm_back),
                    )
                },
                modifier = Modifier.clickable { navigateBack() },
            )
            Divider()
        }
    }
}

@Composable
private fun InactiveCgmBanner() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.SensorAlert,
                contentDescription = stringResource(R.string.cgm_no_cgm_sensor_active),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.cgm_no_cgm_sensor_active),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.cgm_calibration_issue_session),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SensorBlock(
    resolution: CgmCalibrationSensorResolution,
    sessionState: CGMSessionState?,
    config: CgmCalibrationConfig,
) {
    val sensorText = sensorLabel(resolution.sensor)
    val sourceText = when (resolution.source) {
        CgmCalibrationSensorSource.STATUS -> stringResource(R.string.cgm_calibration_source_status)
        CgmCalibrationSensorSource.HISTORY -> stringResource(R.string.cgm_calibration_source_history)
        CgmCalibrationSensorSource.HISTORY_RECENT ->
            stringResource(R.string.cgm_calibration_source_history_recent)
        CgmCalibrationSensorSource.NONE -> stringResource(R.string.cgm_calibration_source_none)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.cgm_calibration_sensor_row, sensorText),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(
                R.string.cgm_calibration_session_row,
                when (sessionState) {
                    CGMSessionState.ACTIVE -> stringResource(R.string.cgm_calibration_session_active)
                    CGMSessionState.STOPPED -> stringResource(R.string.cgm_calibration_session_stopped)
                    CGMSessionState.STARTING -> stringResource(R.string.cgm_calibration_session_starting)
                    CGMSessionState.STOPPING -> stringResource(R.string.cgm_calibration_session_stopping)
                    null -> stringResource(R.string.cgm_calibration_session_unknown)
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = sourceText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                R.string.cgm_calibration_supported_sensors,
                config.supportedSensors.joinToString(" / ") { sensorLabelForConfigKey(it) },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CalibrationOutcomeText(outcome: CalibrationOutcome) {
    val text = when (outcome) {
        CalibrationOutcome.Idle -> null
        CalibrationOutcome.WaitingPumpTime -> stringResource(R.string.cgm_calibration_waiting_pump_time)
        CalibrationOutcome.Sending -> stringResource(R.string.cgm_calibration_sending)
        CalibrationOutcome.Success -> stringResource(R.string.cgm_calibration_success)
        is CalibrationOutcome.Rejected -> stringResource(
            R.string.cgm_calibration_rejected,
            outcome.status,
        )
        CalibrationOutcome.Timeout -> stringResource(R.string.cgm_calibration_timeout)
        CalibrationOutcome.PumpTimeTimeout ->
            stringResource(R.string.cgm_calibration_pump_time_timeout)
    } ?: return

    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = when (outcome) {
            CalibrationOutcome.Success -> MaterialTheme.colorScheme.primary
            is CalibrationOutcome.Rejected,
            CalibrationOutcome.Timeout,
            CalibrationOutcome.PumpTimeTimeout -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

@Composable
private fun sgvAgeText(sgvAtMillis: Long?, nowMillis: Long): String {
    if (sgvAtMillis == null) return stringResource(R.string.cgm_calibration_age_none)
    val ageMillis = (nowMillis - sgvAtMillis).coerceAtLeast(0L)
    val minutes = ageMillis / 60_000L
    return if (minutes <= 0L) {
        stringResource(R.string.cgm_calibration_age_now)
    } else {
        stringResource(R.string.cgm_calibration_age_minutes, minutes)
    }
}

private fun sensorLabel(sensor: CgmCalibrationSensor): String = when (sensor) {
    CgmCalibrationSensor.DEXCOM_G6 -> "Dexcom G6"
    CgmCalibrationSensor.DEXCOM_G7 -> "Dexcom G7"
    CgmCalibrationSensor.LIBRE2 -> "FreeStyle Libre 2 / 2 Plus"
    CgmCalibrationSensor.LIBRE3 -> "FreeStyle Libre 3"
    CgmCalibrationSensor.NONE -> "—"
    CgmCalibrationSensor.UNKNOWN -> "?"
}

private fun sensorLabelForConfigKey(key: String): String =
    CgmCalibrationSensor.entries
        .firstOrNull { it.configKey == key }
        ?.let(::sensorLabel)
        ?: key

private fun sanitizeGlucoseInput(raw: String, unit: GlucoseUnit): String =
    when (unit) {
        GlucoseUnit.MGDL -> raw.filter(Char::isDigit).take(3)
        GlucoseUnit.MMOL -> {
            val filtered = raw.filter { it.isDigit() || it == '.' }
            val firstDot = filtered.indexOf('.')
            if (firstDot < 0) {
                filtered.take(3)
            } else {
                filtered.substring(0, firstDot + 1) +
                    filtered.substring(firstDot + 1).filter(Char::isDigit).take(1)
            }
        }
    }

@Composable
private fun calibrationIssueText(
    issue: CgmCalibrationIssue,
    config: CgmCalibrationConfig,
    unit: GlucoseUnit,
): String = when (issue) {
    CgmCalibrationIssue.SERVICE_DISABLED -> stringResource(R.string.cgm_calibration_issue_service)
    CgmCalibrationIssue.CONTROL_UNSUPPORTED -> stringResource(R.string.cgm_calibration_issue_model)
    CgmCalibrationIssue.CONFIG_DISABLED -> stringResource(R.string.cgm_calibration_issue_config)
    CgmCalibrationIssue.SESSION_INACTIVE -> stringResource(R.string.cgm_calibration_issue_session)
    CgmCalibrationIssue.SENSOR_UNKNOWN -> stringResource(R.string.cgm_calibration_issue_sensor_unknown)
    CgmCalibrationIssue.SENSOR_UNSUPPORTED ->
        stringResource(R.string.cgm_calibration_issue_sensor_unsupported)
    CgmCalibrationIssue.SGV_UNAVAILABLE -> stringResource(R.string.cgm_calibration_issue_sgv_missing)
    CgmCalibrationIssue.SGV_OUT_OF_RANGE ->
        stringResource(
            R.string.cgm_calibration_issue_sgv_range,
            GlucoseConverter.format(config.sgvMinMgdl, unit),
            GlucoseConverter.format(config.sgvMaxMgdl, unit),
            unit.abbreviation,
        )
    CgmCalibrationIssue.SGV_STALE -> stringResource(R.string.cgm_calibration_issue_sgv_stale)
    CgmCalibrationIssue.TREND_TOO_FAST ->
        stringResource(R.string.cgm_calibration_issue_trend, config.maxTrendRateMgdlPerMin)
    CgmCalibrationIssue.BG_EMPTY -> stringResource(R.string.cgm_calibration_issue_bg_empty)
    CgmCalibrationIssue.BG_INVALID -> stringResource(R.string.cgm_calibration_bg_invalid)
    CgmCalibrationIssue.BG_OUT_OF_RANGE ->
        stringResource(
            R.string.cgm_calibration_bg_range,
            GlucoseConverter.format(config.bgMinMgdl, unit),
            GlucoseConverter.format(config.bgMaxMgdl, unit),
            unit.abbreviation,
        )
    CgmCalibrationIssue.BG_NOT_CONFIRMED ->
        stringResource(R.string.cgm_calibration_bg_confirm)
}

/**
 * 只收起“被更强问题覆盖”的重复提示：没有 SGV 时不再说“过期”，
 * 探头未知时不再说“不在白名单”。
 */
private fun visibleCalibrationIssues(issues: List<CgmCalibrationIssue>): List<CgmCalibrationIssue> {
    val hidden = mutableSetOf<CgmCalibrationIssue>()
    if (CgmCalibrationIssue.SGV_UNAVAILABLE in issues) hidden += CgmCalibrationIssue.SGV_STALE
    if (CgmCalibrationIssue.SENSOR_UNKNOWN in issues) hidden += CgmCalibrationIssue.SENSOR_UNSUPPORTED
    hidden += CgmCalibrationIssue.BG_EMPTY
    hidden += CgmCalibrationIssue.BG_INVALID
    hidden += CgmCalibrationIssue.BG_OUT_OF_RANGE
    hidden += CgmCalibrationIssue.BG_NOT_CONFIRMED
    return issues.filterNot { it in hidden }.distinct()
}

private fun cgmCalibrationQueries(
    model: KnownDeviceModel?,
    api: ApiVersion,
): List<Message> {
    val commands = mutableListOf<Message>(
        HomeScreenMirrorRequest(),
        CGMStatusRequest(),
        CurrentEGVGuiDataRequest(),
    )
    if (!KnownApiVersion.MOBI_API_V3_8.get().greaterThan(api)) {
        commands += CGMStatusCRequest()
    } else if (model == KnownDeviceModel.MOBI &&
        !KnownApiVersion.MOBI_API_V3_5.get().greaterThan(api)
    ) {
        // X2 最高 API 3.4，不能发 V2/C 状态请求；只有 Mobi 有机会读探头型号。
        commands += CgmStatusV2Request()
    }
    commands += TimeSinceResetRequest()
    return commands
}
