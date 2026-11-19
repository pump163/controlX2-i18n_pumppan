@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterialApi::class)

package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.components.HeaderLine
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.screens.TempRatePreview
import com.jwoglom.controlx2.presentation.screens.sections.components.DecimalOutlinedText
import com.jwoglom.controlx2.presentation.screens.sections.components.IntegerOutlinedText
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import timber.log.Timber
import kotlin.math.floor
import kotlin.math.roundToInt
import com.pumppan.controlx2.bolus.state.PumpSafetyLimits
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

@Composable
fun TempRateWindow(
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    prefill: TempRateInputPrefill? = null,
    onPrefillConsumed: () -> Unit = {},
    closeWindow: () -> Unit,
) {
    val dataStore = LocalDataStore.current
    val context = LocalContext.current

    val refreshScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }

    val percentRawValue = dataStore.tempRatePercentRawValue.observeAsState()
    val hoursRawValue = dataStore.tempRateHoursRawValue.observeAsState()
    val minutesRawValue = dataStore.tempRateMinutesRawValue.observeAsState()
    val currentBasalRateRaw = dataStore.basalRate.observeAsState()
    val profileBasalRateRaw = dataStore.profileBasalRate.observeAsState()
    val basalLimitResponse = dataStore.basalLimitSettingsResponse.observeAsState()

    val focusManager = LocalFocusManager.current
    val durationHoursFocusRequester = remember { FocusRequester() }
    val durationMinutesFocusRequester = remember { FocusRequester() }

    var percentSubtitle by remember { mutableStateOf<String>("percent") }
    var hoursSubtitle by remember { mutableStateOf<String>("hours") }
    var minutesSubtitle by remember { mutableStateOf<String>("mins") }

    var inputMode by remember { mutableStateOf(TempRateInputMode.PERCENT) }
    var percentHumanEntered by remember { mutableStateOf<Int?>(null) }
    var unitsRawValue by remember { mutableStateOf<String?>(null) }
    var unitsHumanEntered by remember { mutableStateOf<Double?>(null) }
    var hoursHumanEntered by remember { mutableStateOf<Int?>(null) }
    var minutesHumanEntered by remember { mutableStateOf<Int?>(null) }

    var tempRateButtonEnabled by remember { mutableStateOf(false) }
    var tempRate by remember { mutableStateOf<SetTempRateRequest?>(null) }
    var tempRateError by remember { mutableStateOf<String?>(null) }
    var tempRateNotice by remember { mutableStateOf<String?>(null) }
    var effectiveBasalPreview by remember { mutableStateOf<String?>(null) }
    var effectivePercentPreview by remember { mutableStateOf<String?>(null) }
    var pendingPrefill by remember(prefill) { mutableStateOf(prefill) }

    var showPermissionCheckDialog by remember { mutableStateOf(false) }

    // Max Basal 平时走启动缓存；只有缓存和 DataStore 响应都缺失时才补查一次。
    // 不把安全上限变成周期查询，也不在每次临基提交前重复发请求。
    val needsBasalLimitQuery =
        PumpSafetyLimits.maxBasalMilliunits(context) == null &&
            basalLimitResponse.value == null
    val commands = if (needsBasalLimitQuery) {
        listOf(TempRateRequest(), BasalLimitSettingsRequest())
    } else {
        listOf(TempRateRequest())
    }

    val baseFields = if (needsBasalLimitQuery) {
        listOf(
            dataStore.tempRateActive,
            dataStore.tempRateDetails,
            dataStore.basalLimitSettingsResponse,
        )
    } else {
        listOf(
            dataStore.tempRateActive,
            dataStore.tempRateDetails,
        )
    }

    @Synchronized
    fun waitForLoaded() = refreshScope.launch {
        if (!refreshing) return@launch;
        var sinceLastFetchTime = 0
        while (true) {
            val nullBaseFields = baseFields.filter { field -> field.value == null }.toSet()
            if (nullBaseFields.isEmpty()) {
                break
            }

            Timber.i("TempRateWindow loading: remaining ${nullBaseFields.size}: ${baseFields.map { it.value }}")
            if (sinceLastFetchTime >= 2500) {
                Timber.i("TempRateWindow loading re-fetching")
                // for safety reasons, NEVER CACHE.
                sendPumpCommands(SendType.STANDARD, commands)
                sinceLastFetchTime = 0
            }

            delay(250)
            sinceLastFetchTime += 250
        }
        Timber.i("TempRateWindow base loading done: ${baseFields.map { it.value }}")
        if (sinceLastFetchTime == 0) {
            delay(250)
        }
        refreshing = false
    }

    fun refresh() = refreshScope.launch {
        refreshing = true

        sendPumpCommands(SendType.BUST_CACHE, commands)
    }

    fun applyPrefill(prefillValues: TempRateInputPrefill) {
        dataStore.tempRatePercentRawValue.value = prefillValues.percentRawValue
        dataStore.tempRateHoursRawValue.value = prefillValues.hoursRawValue
        dataStore.tempRateMinutesRawValue.value = prefillValues.minutesRawValue
        percentHumanEntered = prefillValues.percentRawValue?.toIntOrNull()
        hoursHumanEntered = prefillValues.hoursRawValue?.toIntOrNull()
        minutesHumanEntered = prefillValues.minutesRawValue?.toIntOrNull()
    }

    LifecycleStateObserver(
        lifecycleOwner = LocalLifecycleOwner.current,
        onStop = {
            resetTempRateDataStoreState(dataStore)
        }
    ) {
        resetTempRateDataStoreState(dataStore)
        pendingPrefill?.let {
            applyPrefill(it)
            pendingPrefill = null
            onPrefillConsumed()
        }
        refresh()
    }

    LaunchedEffect (refreshing, Unit) {
        waitForLoaded()
    }

    fun recalculate() {
        percentHumanEntered = if (percentRawValue.value != null) rawToInt(percentRawValue.value) else null
        hoursHumanEntered = if (hoursRawValue.value != null) rawToInt(hoursRawValue.value) else null
        minutesHumanEntered = if (minutesRawValue.value != null) rawToInt(minutesRawValue.value) else null
        unitsHumanEntered = if (unitsRawValue != null) unitsRawValue?.toDoubleOrNull() else null
    }

    fun parseBasalRateValue(raw: String?): Double? {
        if (raw == null) return null
        val numeric = raw.filter { it.isDigit() || it == '.' }
        return numeric.toDoubleOrNull()
    }

    /**
     * Temp Rate 的 100% 基准是 Personal Profile 基础率。
     *
     * 旧字段 [DataStore.basalRate] 是当前实际输注率，叠加 Temp Rate 后会被改写；
     * 只在 profile 字段还没到达时兜底，避免把“已有临基”当成新的 100% 基准。
     */
    fun parseProfileBasalRate(): Double? =
        parseBasalRateValue(profileBasalRateRaw.value)?.takeIf { it > 0.0 }
            ?: parseBasalRateValue(currentBasalRateRaw.value)?.takeIf { it > 0.0 }

    fun parseMaxBasalRate(): Double? =
        PumpSafetyLimits.effectiveMaxBasalMilliunits(
            context,
            basalLimitResponse.value?.basalLimit,
        )?.div(1000.0)

    fun buildTempRateValidationResult(
        mode: TempRateInputMode,
        rawPercent: Int?,
        rawUnits: Double?,
        rawHours: Int?,
        rawMinutes: Int?,
        profileBasalRate: Double?,
        maxBasalRate: Double?,
    ): TempRateValidationResult {
        val derivedPercent = when (mode) {
            TempRateInputMode.PERCENT -> rawPercent
            TempRateInputMode.UNITS -> {
                if (rawUnits == null) {
                    null
                } else if (profileBasalRate == null || profileBasalRate <= 0.0) {
                    return TempRateValidationResult(error = context.getString(R.string.temp_basal_current_profile_rate_unavailable))
                } else {
                    ((rawUnits / profileBasalRate) * 100.0).roundToInt()
                }
            }
        }

        if (mode == TempRateInputMode.PERCENT) {
            if (rawPercent == null) {
                return TempRateValidationResult(error = context.getString(R.string.temp_basal_enter_temp_basal_percent))
            }
            if (rawPercent < 0 || rawPercent > 250) {
                return TempRateValidationResult(error = context.getString(R.string.temp_basal_percent_must_be_between_0_and_250))
            }
        }

        if (mode == TempRateInputMode.UNITS) {
            if (rawUnits == null) {
                return TempRateValidationResult(error = context.getString(R.string.temp_basal_enter_temp_basal_rate_in_u_hr))
            }
            if (rawUnits < 0.0) {
                return TempRateValidationResult(error = context.getString(R.string.temp_basal_units_must_be_0_or_greater))
            }
            if (rawUnits != 0.0 && rawUnits < 0.05) {
                return TempRateValidationResult(error = context.getString(R.string.temp_basal_units_min_0_05_or_zero))
            }
        }

        val hours = rawHours ?: 0
        val minutes = rawMinutes ?: 0
        if (rawHours == null && rawMinutes == null) {
            return TempRateValidationResult(error = context.getString(R.string.temp_basal_enter_temp_basal_duration))
        }
        if (hours < 0 || hours > 72 || minutes < 0 || minutes >= 60) {
            return TempRateValidationResult(error = context.getString(R.string.temp_basal_duration_must_be_0_72h_and_0_59m))
        }

        val totalMinutes = (60 * hours) + minutes
        if (totalMinutes < 15) {
            return TempRateValidationResult(error = context.getString(R.string.temp_basal_duration_min_15_mins))
        }
        if (totalMinutes > 72 * 60) {
            return TempRateValidationResult(error = context.getString(R.string.temp_basal_duration_cannot_exceed_72_hours))
        }

        var effectivePercent = derivedPercent
            ?: return TempRateValidationResult(error = context.getString(R.string.temp_basal_percent_between_0_and))
        if (effectivePercent < 0) {
            return TempRateValidationResult(error = context.getString(R.string.temp_basal_percent_between_0_and))
        }

        var adjustedByPercentCap = false
        // U/hr 输入允许被自动收敛；百分比输入超过 250 仍按协议错误处理。
        if (mode == TempRateInputMode.UNITS && effectivePercent > 250) {
            effectivePercent = 250
            adjustedByPercentCap = true
        }

        var adjustedByMaxBasal = false
        if (profileBasalRate != null && profileBasalRate > 0.0 &&
            maxBasalRate != null && maxBasalRate > 0.0
        ) {
            if (maxBasalRate + 0.0001 < profileBasalRate) {
                // 泵不允许把 Basal Limit 设得低于已有 profile 基础率；出现这种情况只可能是
                // 缓存来自另一台泵或读取异常。此时不要据此下调，避免把临基压到 0。
                Timber.w(
                    "TempRateWindow: ignored stale Max Basal %.3f < profile basal %.3f",
                    maxBasalRate,
                    profileBasalRate,
                )
            } else {
                // 请求只接受整数百分比，所以取“不超过 Max Basal 的最大整数百分比”。
                val maxPercentByBasal = floor(
                    (maxBasalRate / profileBasalRate) * 100.0 + 1e-9
                ).toInt().coerceIn(0, 250)
                if (effectivePercent > maxPercentByBasal) {
                    effectivePercent = maxPercentByBasal
                    adjustedByMaxBasal = true
                }
            }
        }

        return try {
            TempRateValidationResult(
                request = SetTempRateRequest(totalMinutes, effectivePercent),
                effectivePercent = effectivePercent.toDouble(),
                effectiveBasalRate = profileBasalRate?.times(effectivePercent / 100.0),
                adjustedByMaxBasal = adjustedByMaxBasal,
                adjustedByPercentCap = adjustedByPercentCap,
                maxBasalRate = maxBasalRate,
            )
        } catch (e: IllegalArgumentException) {
            TempRateValidationResult(error = context.getString(R.string.temp_basal_invalid_temp_basal_request))
        }
    }

    fun adjustmentNotice(result: TempRateValidationResult): String? {
        val percent = result.effectivePercent?.toInt() ?: return null
        val effectiveRate = result.effectiveBasalRate?.let { "%.2f".format(it) } ?: "—"
        val maxBasal = result.maxBasalRate?.let { "%.2f".format(it) } ?: "—"
        return when {
            result.adjustedByMaxBasal && result.adjustedByPercentCap ->
                context.getString(
                    R.string.temp_basal_auto_reduced_by_max_basal_and_cap,
                    maxBasal,
                    percent,
                    effectiveRate,
                )
            result.adjustedByMaxBasal ->
                context.getString(
                    R.string.temp_basal_auto_reduced_by_max_basal,
                    maxBasal,
                    percent,
                    effectiveRate,
                )
            result.adjustedByPercentCap ->
                context.getString(
                    R.string.temp_basal_auto_reduced_by_percent_cap,
                    percent,
                    effectiveRate,
                )
            else -> null
        }
    }

    fun submitIfValid() {
        val result = buildTempRateValidationResult(
            mode = inputMode,
            rawPercent = percentHumanEntered,
            rawUnits = unitsHumanEntered,
            rawHours = hoursHumanEntered,
            rawMinutes = minutesHumanEntered,
            profileBasalRate = parseProfileBasalRate(),
            maxBasalRate = parseMaxBasalRate(),
        )
        tempRateError = result.error
        tempRate = result.request
        tempRateNotice = adjustmentNotice(result)
        if (result.request != null) {
            showPermissionCheckDialog = true
            focusManager.clearFocus()
        }
    }

    LaunchedEffect (
        percentRawValue.value,
        unitsRawValue,
        hoursRawValue.value,
        minutesRawValue.value,
        inputMode,
        currentBasalRateRaw.value,
        profileBasalRateRaw.value,
        basalLimitResponse.value,
    ) {
        recalculate()
        val result = buildTempRateValidationResult(
            mode = inputMode,
            rawPercent = percentHumanEntered,
            rawUnits = unitsHumanEntered,
            rawHours = hoursHumanEntered,
            rawMinutes = minutesHumanEntered,
            profileBasalRate = parseProfileBasalRate(),
            maxBasalRate = parseMaxBasalRate(),
        )
        tempRateButtonEnabled = result.request != null
        tempRateError = result.error
        tempRateNotice = adjustmentNotice(result)
        effectiveBasalPreview = result.effectiveBasalRate?.let { "Effective basal rate: ${"%.2f".format(it)} U/hr" }
        effectivePercentPreview = result.effectivePercent?.let { "Effective percent: ${"%.0f".format(it)}%" }
    }

    HeaderLine(stringResource(R.string.temp_basal_temp_rate))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        FilterChip(
            selected = inputMode == TempRateInputMode.PERCENT,
            onClick = { inputMode = TempRateInputMode.PERCENT },
            label = { Text(stringResource(R.string.temp_basal_percent_2)) },
            modifier = Modifier.padding(end = 8.dp)
        )
        FilterChip(
            selected = inputMode == TempRateInputMode.UNITS,
            onClick = { inputMode = TempRateInputMode.UNITS },
            label = { Text(stringResource(R.string.temp_basal_units_u_hr)) }
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.weight(0.75f)) {}
        Column(Modifier.weight(1f)) {
            if (inputMode == TempRateInputMode.PERCENT) {
                IntegerOutlinedText(
                    title = percentSubtitle,
                    value = percentRawValue.value,
                    onValueChange = {
                        dataStore.tempRatePercentRawValue.value = it
                        percentHumanEntered = if (it == "") null else it.toIntOrNull()
                    },
                    imeAction = ImeAction.Next,
                    keyboardActions = KeyboardActions(
                        onNext = {
                            durationHoursFocusRequester.requestFocus()
                        }
                    )
                )
            } else {
                DecimalOutlinedText(
                    title = "U/hr",
                    value = unitsRawValue,
                    onValueChange = {
                        unitsRawValue = it
                        unitsHumanEntered = if (it == "") null else it.toDoubleOrNull()
                    },
                    imeAction = ImeAction.Next,
                    keyboardActions = KeyboardActions(
                        onNext = {
                            durationHoursFocusRequester.requestFocus()
                        }
                    )
                )
            }
        }
        Column(Modifier.weight(0.75f)) {}
    }
    
    Row(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.weight(0.5f)) {}
        Column(
            Modifier
                .weight(0.75f)
                .padding(all = 8.dp)) {
            IntegerOutlinedText(
                title = hoursSubtitle,
                value = hoursRawValue.value,
                onValueChange = { dataStore.tempRateHoursRawValue.value = it },
                imeAction = ImeAction.Next,
                keyboardActions = KeyboardActions(
                    onNext = {
                        durationMinutesFocusRequester.requestFocus()
                    }
                ),
                modifier = Modifier.focusRequester(durationHoursFocusRequester)
            )
        }

        Column(
            Modifier
                .weight(0.75f)
                .padding(all = 8.dp)) {
            IntegerOutlinedText(
                title = minutesSubtitle,
                value = minutesRawValue.value,
                onValueChange = {
                    dataStore.tempRateMinutesRawValue.value = it
                    minutesHumanEntered = if (it == "") null else it.toIntOrNull()
                },
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(
                    onDone = {
                        submitIfValid()
                    }
                ),
                modifier = Modifier.focusRequester(durationMinutesFocusRequester)
            )
        }
        Column(Modifier.weight(0.5f)) {}
    }

    tempRateError?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        )
    }

    val modePreviewText = when (inputMode) {
        TempRateInputMode.PERCENT -> effectiveBasalPreview
        TempRateInputMode.UNITS -> effectivePercentPreview
    }
    modePreviewText?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        )
    }

    // 自动收敛不是错误：用正文色提示，红色只留给真正无法提交的校验错误。
    tempRateNotice?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
        )
    }


    Box(
        Modifier
            .fillMaxSize()
            .padding(top = 16.dp)) {
        if (refreshing) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else if (sending) {
            /* */
        } else {

            Button(
                onClick = {
                    submitIfValid()
                },
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                enabled = tempRateButtonEnabled,
                colors = ButtonDefaults.filledTonalButtonColors(),
                modifier = Modifier.align(Alignment.Center)

            ) {
                Image(
                    painterResource(R.drawable.bolus_icon),
                    stringResource(R.string.temp_basal_bolus_icon),
                    Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(
                    stringResource(R.string.temp_basal_set_temp_rate),
                    fontSize = 18.sp
                )
            }
        }
    }

    if (showPermissionCheckDialog) {
        fun sendTempRateRequest() {
            if (tempRate == null) {
                Timber.w("sendTempRateRequest: null parameter")
                return
            }

            sendPumpCommands(SendType.BUST_CACHE, listOf(tempRate as Message))

        }

        fun prettyDuration(minutes: Int?): String {
            return "${minutes?.div(60)}h${minutes?.rem(60)}m"
        }

        AlertDialog(
            onDismissRequest = {
                showPermissionCheckDialog = false
            },
            title = {
                Text(stringResource(R.string.temp_basal_set_temp_rate_for_query, (tempRate?.percent ?: ""), (prettyDuration(tempRate?.minutes) ?: "")))
            },
            icon = {
                Image(
                    if (isSystemInDarkTheme()) painterResource(R.drawable.bolus_icon_secondary)
                    else painterResource(R.drawable.bolus_icon),
                    stringResource(R.string.temp_basal_bolus_icon),
                    Modifier.size(ButtonDefaults.IconSize)
                )
            },
            text = {
                tempRateNotice?.let { Text(it) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPermissionCheckDialog = false
                        resetTempRateDataStoreState(dataStore)
                    },
                ) {
                    Text(stringResource(R.string.temp_basal_cancel))
                }

            },
            confirmButton = {
                TextButton(
                    onClick = {
                        refreshScope.launch {
                            showPermissionCheckDialog = false
                            sending = true
                            sendTempRateRequest()
                            closeWindow()
                        }
                        refreshScope.launch {
                            delay(250)
                        }
                        refreshScope.launch {
                            sendPumpCommands(
                                SendType.BUST_CACHE, listOf(
                                    TempRateRequest()
                                )
                            )
                        }
                    },
                    enabled = (
                        tempRate != null
                    )
                ) {
                    Text(stringResource(R.string.temp_basal_set_temp_rate))
                }
            }
        )
    }
}

fun resetTempRateDataStoreState(dataStore: DataStore) {
    Timber.d("tempRate resetTempRateDataStoreState")
    dataStore.tempRatePercentRawValue.value = null
    dataStore.tempRateHoursRawValue.value = null
    dataStore.tempRateMinutesRawValue.value = null
}

private enum class TempRateInputMode {
    PERCENT,
    UNITS
}

private data class TempRateValidationResult(
    val request: SetTempRateRequest? = null,
    val error: String? = null,
    val effectiveBasalRate: Double? = null,
    val effectivePercent: Double? = null,
    val adjustedByMaxBasal: Boolean = false,
    val adjustedByPercentCap: Boolean = false,
    val maxBasalRate: Double? = null,
)

@Preview
@Composable
fun DefaultTempRateWindow() {
    TempRatePreview()
}

@Preview
@Composable
fun DefaultTempRateWindow_Filled() {
    LocalDataStore.current.tempRatePercentRawValue.value = "150"
    LocalDataStore.current.tempRateHoursRawValue.value = "1"
    LocalDataStore.current.tempRateMinutesRawValue.value = "30"
    TempRatePreview()
}
