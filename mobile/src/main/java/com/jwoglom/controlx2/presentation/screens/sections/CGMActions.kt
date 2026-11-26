@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3Api::class,
    ExperimentalMaterialApi::class
)

package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.components.HeaderLine
import com.jwoglom.controlx2.presentation.components.Line
import com.jwoglom.controlx2.presentation.components.input.DexcomG6SensorCode
import com.jwoglom.controlx2.presentation.components.input.DexcomG6TransmitterCode
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.presentation.util.currentQueryContext
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.capability.Capability
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.pumppan.controlx2.pumpModelDisplayName
import com.jwoglom.controlx2.shared.util.canControlPump
import com.pumppan.controlx2.query.QueryCoordinatorHolder
import com.pumppan.controlx2.query.QueryDomainRequests
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.SetDexcomG7PairingCodeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetG6TransmitterIdRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StartDexcomG6SensorSessionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopDexcomCGMSensorSessionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GetSavedG7PairingCodeRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import timber.log.Timber
import com.jwoglom.controlx2.R

@Composable
fun CGMActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    _startG6CgmSessionMenuState: Boolean = false,
    _stopG6CgmSessionMenuState: Boolean = false,
    _startG7CgmSessionMenuState: Boolean = false,
    _stopG7CgmSessionMenuState: Boolean = false,
    navigateToCalibration: () -> Unit = {},
    navigateBack: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()

    var showStartG6CgmSessionMenu by remember { mutableStateOf(_startG6CgmSessionMenuState) }
    var startG6CgmSessionInProgressTxId by remember { mutableStateOf<String?>(null) }
    var showStopG6CgmSessionMenu by remember { mutableStateOf(_stopG6CgmSessionMenuState) }

    var showStartG7CgmSessionMenu by remember { mutableStateOf(_startG7CgmSessionMenuState) }
    var showStopG7CgmSessionMenu by remember { mutableStateOf(_stopG7CgmSessionMenuState) }

    val context = LocalContext.current
    val ds = LocalDataStore.current
    val deviceName = ds.setupDeviceName.observeAsState()
    val canControl = canControlPump(determinePumpModel(deviceName.value ?: ""), Capability.CGM_MANAGEMENT)

    val refreshScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(true) }

    fun fetchDataStoreFields(type: SendType) {
        sendPumpCommands(type, cgmActionsCommands)
    }

    fun waitForLoaded() = refreshScope.launch {
        if (!Prefs(context).serviceEnabled()) return@launch
        var sinceLastFetchTime = 0
        while (true) {
            val nullFields = cgmActionsFields.filter { field -> field.value == null }.toSet()
            if (nullFields.isEmpty()) {
                break
            }

            Timber.i("CGMActions loading: remaining ${nullFields.size}: ${cgmActionsFields.map { it.value }}")
            if (sinceLastFetchTime >= 2500) {
                Timber.i("CGMActions loading re-fetching with cache")
                fetchDataStoreFields(SendType.CACHED)
                sinceLastFetchTime = 0
            }

            delay(250)
            sinceLastFetchTime += 250
        }
        Timber.i("Actions loading done: ${cgmActionsFields.map { it.value }}")
        refreshing = false
    }

    fun refresh() = refreshScope.launch {
        if (!Prefs(context).serviceEnabled()) return@launch
        Timber.i("reloading CGMActions with force")
        refreshing = true

        cgmActionsFields.forEach { field -> field.value = null }
        fetchDataStoreFields(SendType.BUST_CACHE)
    }

    val state = rememberPullRefreshState(refreshing, ::refresh)

    // 可见性订阅：周期由查询器按该域统一节拍，页面只保留首帧/下拉/连接补拉。
    DisposableEffect(Unit) {
        onDispose { QueryCoordinatorHolder.setVisible(QueryDomainRequests.CGM_STATUS, false) }
    }

    LifecycleStateObserver(lifecycleOwner = LocalLifecycleOwner.current, onStop = {
        QueryCoordinatorHolder.setVisible(QueryDomainRequests.CGM_STATUS, false)
        refreshScope.cancel()
    }) {
        Timber.i("reloading CGMActions from onStart lifecyclestate")
        QueryCoordinatorHolder.setVisible(QueryDomainRequests.CGM_STATUS, true)
        fetchDataStoreFields(SendType.STANDARD)
    }


    LaunchedEffect(refreshing) {
        waitForLoaded()
    }

    val cgmSessionState = ds.cgmSessionState.observeAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pullRefresh(state)
    ) {
        PullRefreshIndicator(
            refreshing, state,
            Modifier
                .align(Alignment.TopCenter)
                .zIndex(10f)
        )
        LazyColumn(
            contentPadding = innerPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 0.dp),
            content = {
                item {
                    HeaderLine(context.getString(R.string.cgm_actions))
                    Divider()

                    val model = determinePumpModel(deviceName.value ?: "")
                    if (model == KnownDeviceModel.TSLIM_X2) {
                        Line(context.getString(R.string.cgm_x2_calibration_only, pumpModelDisplayName(context, model)))
                        Line("")
                    }
                }

                item {
                    ListItem(
                        headlineContent = {
                            Text(context.getString(R.string.cgm_calibration_entry))
                        },
                        supportingContent = {
                            Text(context.getString(R.string.cgm_calibration_entry_summary))
                        },
                        trailingContent = {
                            Icon(
                                Icons.Filled.KeyboardArrowRight,
                                contentDescription = context.getString(R.string.cgm_calibration_entry),
                            )
                        },
                        modifier = Modifier.clickable { navigateToCalibration() },
                    )
                    Divider()
                }

                item {
                    Box(
                        modifier = Modifier
                            .wrapContentSize(Alignment.TopStart)
                    ) {
                        ListItem(
                            headlineContent = { Text(
                                when (cgmSessionState.value) {
                                    CGMSessionState.ACTIVE -> context.getString(R.string.cgm_stop_current_cgm_sensor)
                                    CGMSessionState.STOPPED -> context.getString(R.string.cgm_dexcom_g6_start_cgm_sensor)
                                    else -> context.getString(R.string.cgm_dexcom_g6_cgm_sensor_state, cgmSessionState.value?.str ?: "")
                                }
                            )},
                            leadingContent = {
                                when (cgmSessionState.value) {
                                    CGMSessionState.ACTIVE -> Icon(Icons.Filled.Close, contentDescription = null)
                                    CGMSessionState.STOPPED -> Icon(Icons.Filled.Settings, contentDescription = null)
                                    else -> Icon(Icons.Filled.Settings, contentDescription = null)
                                }
                            },
                            modifier = Modifier.clickable {
                                when (cgmSessionState.value) {
                                    CGMSessionState.ACTIVE -> { showStopG6CgmSessionMenu = true }
                                    CGMSessionState.STOPPED -> { showStartG6CgmSessionMenu = true }
                                    else -> {}
                                }
                            }
                        )

                        DropdownMenu(
                            expanded = showStartG6CgmSessionMenu,
                            onDismissRequest = { showStartG6CgmSessionMenu = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val cgmSetupG6TxId = ds.cgmSetupG6TxId.observeAsState()
                            val cgmSetupG6SensorCode = ds.cgmSetupG6SensorCode.observeAsState()

                            AlertDialog(
                                onDismissRequest = {showStartG6CgmSessionMenu = false},
                                title = {
                                    Text(context.getString(R.string.cgm_start_g6_cgm_session))
                                },
                                text = {
                                    LazyColumn(
                                        contentPadding = innerPadding,
                                        verticalArrangement = Arrangement.spacedBy(0.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 0.dp),
                                        content = {
                                            if (!canControl) {
                                                val reasonModel = determinePumpModel(deviceName.value ?: "")
                                                if (reasonModel != null) {
                                                    item {
                                                        Text(
                                                            context.getString(R.string.pumppan_model_unsupported_setting, pumpModelDisplayName(context, reasonModel)),
                                                            modifier = Modifier.padding(bottom = 8.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (startG6CgmSessionInProgressTxId == null) {
                                                item {
                                                    Text(context.getString(R.string.cgm_to_start_cgm_session_confirm))
                                                    Text("\n")
                                                }

                                                item {
                                                    DexcomG6TransmitterCode(
                                                        title = context.getString(R.string.cgm_transmitter_id),
                                                        value = cgmSetupG6TxId.value,
                                                        onValueChange = { it ->
                                                            ds.cgmSetupG6TxId.value = it
                                                        }
                                                    )
                                                }

                                                item {
                                                    Text("\n")
                                                    Text(context.getString(R.string.cgm_to_conn_to_an_existing_g6_cgm))
                                                    Text("\n")
                                                }

                                                item {
                                                    DexcomG6SensorCode(
                                                        title = context.getString(R.string.cgm_sensor_code),
                                                        value = cgmSetupG6SensorCode.value,
                                                        onValueChange = { it ->
                                                            ds.cgmSetupG6SensorCode.value = it
                                                        }
                                                    )
                                                }
                                            } else {
                                                item {
                                                    Text(context.getString(R.string.cgm_setting_transmitter_id_to, startG6CgmSessionInProgressTxId))
                                                }
                                            }
                                        }
                                    )
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            showStartG6CgmSessionMenu = false
                                        },
                                        modifier = Modifier.padding(top = 16.dp)
                                    ) {
                                        Text(context.getString(R.string.cgm_cancel))
                                    }
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            refreshScope.launch {
                                                startG6CgmSessionInProgressTxId = cgmSetupG6TxId.value
                                                ds.cgmSetupG6SensorCode.value = null
                                                sendPumpCommands(SendType.BUST_CACHE, listOf(
                                                    SetG6TransmitterIdRequest(startG6CgmSessionInProgressTxId)
                                                ))

                                                run repeatBlock@{
                                                    repeat(3) {
                                                        delay(250)
                                                        if (cgmSetupG6SensorCode.value == startG6CgmSessionInProgressTxId) {
                                                            return@repeatBlock
                                                        }
                                                    }
                                                }

                                                val sensorCode = cgmSetupG6SensorCode.value?.toIntOrNull() ?: 0

                                                sendPumpCommands(SendType.BUST_CACHE, listOf(
                                                    StartDexcomG6SensorSessionRequest(sensorCode)
                                                ))

                                                showStartG6CgmSessionMenu = false
                                                delay(250)
                                                sendPumpCommands(
                                                    SendType.BUST_CACHE,
                                                    listOf(CGMStatusRequest())
                                                )
                                            }
                                        },
                                        enabled = canControl && startG6CgmSessionInProgressTxId == null,
                                        modifier = Modifier.padding(top = 16.dp)
                                    ) {
                                        Text(context.getString(R.string.cgm_start_sensor))
                                    }
                                }
                            )

                        }

                        DropdownMenu(
                            expanded = showStopG6CgmSessionMenu,
                            onDismissRequest = { showStopG6CgmSessionMenu = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) {

                            AlertDialog(
                                onDismissRequest = {showStopG6CgmSessionMenu = false},
                                title = {
                                    Text(context.getString(R.string.cgm_stop_g6_cgm_session))
                                },
                                text = {
                                    Column {
                                        if (!canControl) {
                                            val reasonModel = determinePumpModel(deviceName.value ?: "")
                                            if (reasonModel != null) {
                                                Text(
                                                    context.getString(R.string.pumppan_model_unsupported_setting, pumpModelDisplayName(context, reasonModel)),
                                                    modifier = Modifier.padding(bottom = 8.dp)
                                                )
                                            }
                                        }
                                        Text(context.getString(R.string.cgm_dexcom_g6_sensor_will_be_stopped))
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            showStopG6CgmSessionMenu = false
                                        },
                                        modifier = Modifier.padding(top = 16.dp)
                                    ) {
                                        Text(context.getString(R.string.cgm_cancel))
                                    }
                                },
                                confirmButton = {
                                    TextButton(
                                        enabled = canControl,
                                        onClick = {
                                            refreshScope.launch {
                                                sendPumpCommands(SendType.BUST_CACHE, listOf(
                                                    StopDexcomCGMSensorSessionRequest()
                                                ))

                                                showStopG6CgmSessionMenu = false
                                                repeat(3) {
                                                    delay(250)
                                                    sendPumpCommands(
                                                        SendType.BUST_CACHE,
                                                        listOf(CGMStatusRequest())
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.padding(top = 16.dp)
                                    ) {
                                        Text(context.getString(R.string.cgm_stop_sensor))
                                    }
                                }
                            )

                        }
                    }
                }

                if (cgmSessionState.value != CGMSessionState.ACTIVE) {
                    item {
                        Box(
                        modifier = Modifier
                            .wrapContentSize(Alignment.TopStart)
                    ) {
                        ListItem(
                            headlineContent = { Text(
                                when (cgmSessionState.value) {
                                    CGMSessionState.ACTIVE -> context.getString(R.string.cgm_dexcom_g7_stop_cgm_sensor)
                                    CGMSessionState.STOPPED -> context.getString(R.string.cgm_dexcom_g7_start_cgm_sensor)
                                    else -> context.getString(R.string.cgm_dexcom_g7_cgm_sensor_state, cgmSessionState.value?.str ?: "")
                                }
                            )},
                            leadingContent = {
                                when (cgmSessionState.value) {
                                    CGMSessionState.ACTIVE -> Icon(Icons.Filled.Close, contentDescription = null)
                                    CGMSessionState.STOPPED -> Icon(Icons.Filled.Settings, contentDescription = null)
                                    else -> Icon(Icons.Filled.Settings, contentDescription = null)
                                }
                            },
                            modifier = Modifier.clickable {
                                when (cgmSessionState.value) {
                                    CGMSessionState.ACTIVE -> { showStopG7CgmSessionMenu = true }
                                    CGMSessionState.STOPPED -> { showStartG7CgmSessionMenu = true }
                                    else -> {}
                                }
                            }
                        )

                        DropdownMenu(
                            expanded = showStartG7CgmSessionMenu,
                            onDismissRequest = { showStartG7CgmSessionMenu = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val cgmSetupG7SensorCode = ds.cgmSetupG7SensorCode.observeAsState()

                            AlertDialog(
                                onDismissRequest = {showStartG7CgmSessionMenu = false},
                                title = {
                                    Text(context.getString(R.string.cgm_start_g7_cgm_session))
                                },
                                text = {
                                    LazyColumn(
                                        contentPadding = innerPadding,
                                        verticalArrangement = Arrangement.spacedBy(0.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 0.dp),
                                        content = {
                                            if (!canControl) {
                                                val reasonModel = determinePumpModel(deviceName.value ?: "")
                                                if (reasonModel != null) {
                                                    item {
                                                        Text(
                                                            context.getString(R.string.pumppan_model_unsupported_setting, pumpModelDisplayName(context, reasonModel)),
                                                            modifier = Modifier.padding(bottom = 8.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            item {
                                                Text(context.getString(R.string.cgm_to_start_cgm_session_enter_sensor_code))
                                                Text("\n")
                                            }

                                            item {
                                                DexcomG6SensorCode(
                                                    title = context.getString(R.string.cgm_sensor_code),
                                                    value = cgmSetupG7SensorCode.value,
                                                    onValueChange = { it ->
                                                        ds.cgmSetupG7SensorCode.value = it
                                                    }
                                                )
                                            }
                                        }
                                    )
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            showStartG7CgmSessionMenu = false
                                        },
                                        modifier = Modifier.padding(top = 16.dp)
                                    ) {
                                        Text(context.getString(R.string.cgm_cancel))
                                    }
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            refreshScope.launch {
                                                val enteredCode = cgmSetupG7SensorCode.value?.toIntOrNull()
                                                    ?: return@launch
                                                sendPumpCommands(
                                                    SendType.BUST_CACHE, listOf(
                                                        SetDexcomG7PairingCodeRequest(enteredCode)
                                                    )
                                                )

                                                run repeatBlock@{
                                                    repeat(3) {
                                                        delay(250)
                                                        sendPumpCommands(
                                                            SendType.BUST_CACHE, listOf(
                                                                GetSavedG7PairingCodeRequest()
                                                            )
                                                        )
                                                        if (ds.savedG7PairingCode.value == enteredCode) {
                                                            return@repeatBlock
                                                        }
                                                    }
                                                }

                                                showStartG7CgmSessionMenu = false
                                                delay(250)
                                                sendPumpCommands(
                                                    SendType.BUST_CACHE,
                                                    listOf(CGMStatusRequest())
                                                )
                                            }
                                        },
                                        enabled = canControl && cgmSetupG7SensorCode.value != null,
                                        modifier = Modifier.padding(top = 16.dp)
                                    ) {
                                        Text(context.getString(R.string.cgm_start_sensor))
                                    }
                                }
                            )
                        }
                    }
                }
                }


                item { Divider() }

                item {
                    Box(
                        modifier = Modifier
                            .wrapContentSize(Alignment.TopStart)
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    context.getString(R.string.cgm_back)
                                )
                            },
                            leadingContent = {
                                Icon(Icons.Filled.ArrowBack, contentDescription = null)
                            },
                            modifier = Modifier.clickable {
                                navigateBack()
                            }
                        )
                    }
                }
            }
        )
    }
}
val cgmActionsCommands = listOf(
    HomeScreenMirrorRequest(),
    CGMStatusRequest()
)

/**
 * 周期域：CGM 页只需要会话状态那一条。
 * 底栏 HomeMirror 归首页第二档负责，这里不重复问（一条请求只归一个域）。
 */
val cgmStatusCycleCommands: List<Message>
    get() = QueryDomainRequests.forDomain(
        QueryDomainRequests.CGM_STATUS,
        currentQueryContext(),
    )

val cgmActionsFields = listOf(
    dataStore.cgmSessionState
)

@Preview(showBackground = true)
@Composable
internal fun CGMActionsDefaultPreview() {
    ControlX2Theme() {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.White,
        ) {
            setUpPreviewState(LocalDataStore.current)
            CGMActions(
                sendMessage = { _, _ -> },
                sendPumpCommands = { _, _ -> },
                navigateBack = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
internal fun CGMActionsDefaultPreviewCgmStart() {
    ControlX2Theme() {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.White,
        ) {
            setUpPreviewState(LocalDataStore.current)
            LocalDataStore.current.cgmSetupG6TxId.value = "ABC123"
            LocalDataStore.current.cgmSetupG6SensorCode.value = "1234"
            CGMActions(
                sendMessage = { _, _ -> },
                sendPumpCommands = { _, _ -> },
                _startG6CgmSessionMenuState = true,
                navigateBack = {},
            )
        }
    }
}