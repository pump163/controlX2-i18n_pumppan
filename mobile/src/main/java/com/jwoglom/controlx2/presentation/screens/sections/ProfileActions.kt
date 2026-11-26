@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterialApi::class
)

package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem

import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.components.HeaderLine
import com.jwoglom.controlx2.presentation.components.Line
import com.jwoglom.controlx2.presentation.components.LoadSpinner
import com.jwoglom.controlx2.presentation.screens.sections.components.dialogs.AddProfileDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.dialogs.AddSegmentDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.dialogs.EditSegmentDialog
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.presentation.util.currentQueryContext
import com.jwoglom.controlx2.shared.capability.Capability
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.pumppan.controlx2.pumpModelDisplayName
import com.jwoglom.controlx2.shared.util.canControlPump

import com.pumppan.controlx2.ui.rowTitleColor
import com.pumppan.controlx2.query.QueryCoordinatorHolder
import com.pumppan.controlx2.query.QueryDomainRequests
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.MinsTime
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import timber.log.Timber
import androidx.compose.ui.res.stringResource
import com.jwoglom.controlx2.R

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProfileActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    _changeCartridgeMenuState: Boolean = false,
    _fillTubingMenuState: Boolean = false,
    _fillCannulaMenuState: Boolean = false,
    navigateBack: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()

    var showProfileDetails by remember { mutableStateOf<IDPManager.Profile?>(null) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var showAddSegmentDialog by remember { mutableStateOf<IDPManager.Profile?>(null) }
    var showEditSegmentDialog by remember { mutableStateOf<Pair<IDPManager.Profile, Int>?>(null) } // Profile and segment index

    val context = LocalContext.current
    val ds = LocalDataStore.current
    val deviceName = ds.setupDeviceName.observeAsState()
    val canControl = canControlPump(determinePumpModel(deviceName.value ?: ""), Capability.PROFILE_EDIT)
    val readonlyReason = if (!canControl) {
        determinePumpModel(deviceName.value ?: "")?.let {
            stringResource(R.string.pumppan_model_unsupported_setting, pumpModelDisplayName(it))
        }
    } else null

    val refreshScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(true) }

    fun fetchDataStoreFields(type: SendType) {
        sendPumpCommands(type,
            ds.idpManager.value?.nextMessages() ?: IDPManager().nextMessages()
        )
    }

    fun waitForLoaded() = refreshScope.launch {
        if (!Prefs(context).serviceEnabled()) return@launch
        var sinceLastFetchTime = 0
        var attempts = 0
        var round = 0
        val messagesSent = mutableSetOf<ByteArray>()
        while (true) {
            if (ds.idpManager.value?.isComplete == true) {
                break
            }

            if (ds.idpManager.value == null) {
                delay(250)
                continue
            }

            val nextMessages = ds.idpManager.value!!.nextMessages()
            if (messagesSent.containsAll(nextMessages.map { it.cargo })) {
                Timber.i("profileActions round${round} loading: remaining ${nextMessages?.size} sent ${messagesSent.size}")
                if (sinceLastFetchTime >= 2500) {
                    Timber.i("profileActions round${round} loading re-fetching with standard")
                    sendPumpCommands(SendType.STANDARD, nextMessages)
                    sinceLastFetchTime = 0
                    attempts++
                }
            } else {
                // there are new messages to send
                round++
                sinceLastFetchTime = 0
                attempts = 0
                Timber.i("profileActions round${round} sent: remaining ${nextMessages?.size} sent ${messagesSent.size}")
                sendPumpCommands(SendType.STANDARD, nextMessages)
                messagesSent.addAll(nextMessages.map { it.cargo })
            }


            delay(250)
            sinceLastFetchTime += 250
        }
        Timber.i("profileActions loading done: ${ds.idpManager}")
        refreshing = false
    }

    fun refresh() = refreshScope.launch {
        if (!Prefs(context).serviceEnabled()) return@launch
        Timber.i("reloading profileActions with force")
        refreshing = true

        profileActionsFields.forEach { field -> field.value = null }
        fetchDataStoreFields(SendType.BUST_CACHE)
    }

    val state = rememberPullRefreshState(refreshing, ::refresh)

    // 可见性订阅：周期由查询器按该域统一节拍，页面只保留首帧/下拉/连接补拉。
    DisposableEffect(Unit) {
        onDispose { QueryCoordinatorHolder.setVisible(QueryDomainRequests.PROFILE, false) }
    }

    LifecycleStateObserver(lifecycleOwner = LocalLifecycleOwner.current, onStop = {
        QueryCoordinatorHolder.setVisible(QueryDomainRequests.PROFILE, false)
        refreshScope.cancel()
    }) {
        Timber.i("reloading profileActions from onStart lifecyclestate")
        QueryCoordinatorHolder.setVisible(QueryDomainRequests.PROFILE, true)
        fetchDataStoreFields(SendType.STANDARD)
    }


    LaunchedEffect(refreshing) {
        waitForLoaded()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pullRefresh(state)
    ) {
        val idpManager = ds.idpManager.observeAsState()
        PullRefreshIndicator(
            refreshing || idpManager.value?.isComplete() == false,
            state,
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
                    HeaderLine(stringResource(R.string.profile_actions))
                    HorizontalDivider()

                    val model = determinePumpModel(deviceName.value ?: "")
                    if (model == KnownDeviceModel.TSLIM_X2) {
                        Line(stringResource(R.string.pumppan_model_unsupported_setting, pumpModelDisplayName(model)))
                        Line("")
                    }
                }

                if (idpManager.value?.isComplete == true) {
                    if (idpManager.value?.profiles?.isEmpty() == true) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .wrapContentSize(Alignment.TopStart)
                            ) {
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            context.getString(R.string.profile_no_profiles_present)
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            context.getString(R.string.profile_configure_at_least_one_first)
                                        )
                                    },
                                )
                            }

                        }
                    }
                    idpManager.value?.profiles?.forEachIndexed { profileIndex, profile ->
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .wrapContentSize(Alignment.TopStart)
                            ) {
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            profile.idpSettingsResponse.name
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            buildAnnotatedString {
                                                append(stringResource(R.string.profile_idp_id_in_slot, profile.idpSettingsResponse.idpId, profileIndex))
                                                if (idpManager.value?.activeProfile?.idpId == profile.idpId) {
                                                    append(stringResource(R.string.profile_active_profile))
                                                }
                                            }
                                        )
                                    },
                                    leadingContent = {
                                        if (idpManager.value?.activeProfile?.idpId == profile.idpId) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        } else {
                                            Icon(Icons.Filled.Menu, contentDescription = null)
                                        }
                                    },
                                    modifier = Modifier.clickable {
                                        refreshScope.launch {
                                            showProfileDetails = profile
                                        }
                                    }
                                )

                                DropdownMenu(
                                    expanded = showProfileDetails?.idpId == profile.idpId,
                                    onDismissRequest = { },
                                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                                ) {
                                    AlertDialog(
                                        onDismissRequest = {
                                            showProfileDetails = null
                                        },
                                        dismissButton = {
                                            TextButton(
                                                onClick = {
                                                    showProfileDetails = null
                                                },
                                                modifier = Modifier.padding(top = 16.dp)
                                            ) {
                                                Text(stringResource(R.string.profile_back))
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().fillMaxHeight(0.8f),
                                        properties = DialogProperties(
                                            usePlatformDefaultWidth = false
                                        ),
                                        confirmButton = {},
                                        title = {
                                            Text(stringResource(R.string.profile_profile, profile.idpSettingsResponse.name))
                                        },
                                        text = {
                                            LazyColumn(
                                                contentPadding = innerPadding,
                                                verticalArrangement = Arrangement.spacedBy(0.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .fillMaxHeight()
                                                    .padding(horizontal = 0.dp),
                                                content = {
                                                    profile.segments?.forEachIndexed { segmentIndex, segment ->
                                                        item {
                                                            ListItem(
                                                                headlineContent = {
                                                                    Text(
                                                                        buildAnnotatedString {
                                                                            append("${segmentIndex}. ")
                                                                            withStyle(
                                                                                style = SpanStyle(
                                                                                    fontWeight = FontWeight.Bold
                                                                                )
                                                                            ) {
                                                                                append("${MinsTime(segment.profileStartTime)}")
                                                                            }
                                                                            append(": ")
                                                                            append(stringResource(R.string.profile_u_hr, InsulinUnit.from1000To1(segment.profileBasalRate.toLong())))
                                                                        }
                                                                    )
                                                                },
                                                                supportingContent = {
                                                                    Text(buildAnnotatedString {
                                                                        append(stringResource(R.string.profile_carb_ratio, segment.profileCarbRatio))
                                                                        append("\n")
                                                                        append(stringResource(R.string.profile_isf, segment.profileISF))
                                                                        append("\n")
                                                                        append(stringResource(R.string.profile_target_bg_segment, segment.profileTargetBG))
                                                                        append("\n")
                                                                    })
                                                                },
                                                                modifier = Modifier.clickable {
                                                                    refreshScope.launch {
                                                                        showEditSegmentDialog = Pair(profile, segmentIndex)
                                                                    }
                                                                }
                                                            )
                                                        }

                                                    }

                                                    item {
                                                        Divider()
                                                    }

                                                    item {
                                                        ListItem(
                                                            headlineContent = {
                                                                Text(context.getString(R.string.profile_add_segment))
                                                            },
                                                            leadingContent = {
                                                                Icon(
                                                                    Icons.Filled.Add,
                                                                    contentDescription = null,
                                                                )
                                                            },
                                                            modifier = Modifier.clickable {
                                                                refreshScope.launch {
                                                                    showAddSegmentDialog = profile
                                                                }
                                                            }
                                                        )
                                                    }

                                                    item {
                                                        ListItem(
                                                            headlineContent = {
                                                                Text(context.getString(R.string.profile_delete_profile))
                                                            },
                                                            leadingContent = {
                                                                Icon(
                                                                    Icons.Filled.Delete,
                                                                    contentDescription = null,
                                                                )
                                                            },
                                                            colors = ListItemDefaults.colors(
                                                                headlineColor = rowTitleColor(!canControl),
                                                                leadingIconColor = rowTitleColor(!canControl),
                                                            ),
                                                            modifier = Modifier.clickable(enabled = canControl) {
                                                                refreshScope.launch {
                                                                    sendPumpCommands(
                                                                        SendType.BUST_CACHE, listOf(
                                                                            profile.deleteProfileMessage()
                                                                        )
                                                                    )
                                                                    showProfileDetails = null
                                                                    refresh()
                                                                }
                                                            }
                                                        )
                                                    }

                                                    item {
                                                        ListItem(
                                                            headlineContent = {
                                                                Text(context.getString(R.string.profile_set_active_profile))
                                                            },
                                                            supportingContent = {
                                                                if (idpManager.value?.activeProfile?.idpId == profile.idpId) {
                                                                    Text(context.getString(R.string.profile_is_already_active))
                                                                }
                                                            },
                                                            leadingContent = {
                                                                Icon(
                                                                    Icons.Filled.CheckCircle,
                                                                    contentDescription = null,
                                                                )
                                                            },
                                                            colors = ListItemDefaults.colors(
                                                                headlineColor = rowTitleColor(!canControl),
                                                                leadingIconColor = rowTitleColor(!canControl),
                                                            ),
                                                            modifier = Modifier.clickable(enabled = canControl) {
                                                                if (idpManager.value?.activeProfile?.idpId != profile.idpId) {
                                                                    refreshScope.launch {
                                                                        sendPumpCommands(
                                                                            SendType.BUST_CACHE,
                                                                            listOf(
                                                                                profile.setActiveProfileMessage()
                                                                            )
                                                                        )
                                                                        showProfileDetails = null
                                                                        refresh()
                                                                    }
                                                                }
                                                            }
                                                        )
                                                    }
                                                }
                                            )
                                        }
                                    )

                                }

                            }
                        }
                    }
                }
                else {
                    item {
                        LoadSpinner(stringResource(R.string.profile_loading_profiles))
                    }
                }
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .wrapContentSize(Alignment.TopStart)
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    context.getString(R.string.profile_add_new_profile)
                                )
                            },
                            supportingContent = {
                                Text(context.getString(R.string.profile_create_new_insulin_delivery_profile))
                            },
                            leadingContent = {
                                Icon(Icons.Filled.Add, contentDescription = null)
                            },
                            modifier = Modifier.clickable {
                                showAddProfileDialog = true
                            }
                        )
                    }
                }

                item { Divider() }

                item {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .wrapContentSize(Alignment.BottomStart)
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    context.getString(R.string.profile_back)
                                )
                            },
                            supportingContent = {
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

    // Add Profile Dialog
    if (showAddProfileDialog) {
        AddProfileDialog(
            enabled = canControl,
            reasonText = readonlyReason,
            onDismiss = { showAddProfileDialog = false },
            onConfirm = { profileName, carbRatioInt, basalRateMilliunits, targetBGInt, isfInt, insulinDurationInt, carbEntryEnabled ->
                refreshScope.launch {
                    try {
                        val message = (ds.idpManager.value ?: IDPManager()).createNewProfileMessage(
                            profileName,
                            carbRatioInt,
                            basalRateMilliunits,
                            targetBGInt,
                            isfInt,
                            insulinDurationInt,
                            carbEntryEnabled
                        )

                        sendPumpCommands(
                            SendType.BUST_CACHE,
                            listOf(message)
                        )

                        showAddProfileDialog = false
                        refresh()
                    } catch (e: Exception) {
                        Timber.e(e, "Error creating profile")
                    }
                }
            }
        )
    }

    // Add Segment Dialog
    showAddSegmentDialog?.let { profile ->
        key(profile.idpId) {
            AddSegmentDialog(
                enabled = canControl,
                reasonText = readonlyReason,
                profile = profile,
                onDismiss = { showAddSegmentDialog = null },
                onConfirm = { startTime, basalRateFloat, carbRatioLong, targetBGInt, isfInt ->
                    refreshScope.launch {
                        sendPumpCommands(
                            SendType.BUST_CACHE,
                            listOf(
                                profile.createSegmentMessage(
                                    startTime,
                                    basalRateFloat,
                                    carbRatioLong,
                                    targetBGInt,
                                    isfInt
                                )
                            )
                        )
                        showAddSegmentDialog = null
                        showProfileDetails = null
                        refresh()
                    }
                }
            )
        }
    }

    // Edit Segment Dialog
    showEditSegmentDialog?.let { (profile, segmentIndex) ->
        profile.segments?.getOrNull(segmentIndex)?.let { segment ->
            key("${profile.idpId}-$segmentIndex") {
                EditSegmentDialog(
                    enabled = canControl,
                    reasonText = readonlyReason,
                    profile = profile,
                    segment = segment,
                    segmentIndex = segmentIndex,
                    onDismiss = { showEditSegmentDialog = null },
                    onConfirm = { startTime, basalRateFloat, carbRatioLong, targetBGInt, isfInt ->
                        refreshScope.launch {
                            sendPumpCommands(
                                SendType.BUST_CACHE,
                                listOf(
                                    profile.createSegmentMessage(
                                        startTime,
                                        basalRateFloat,
                                        carbRatioLong,
                                        targetBGInt,
                                        isfInt
                                    )
                                )
                            )
                            showEditSegmentDialog = null
                            showProfileDetails = null
                            refresh()
                        }
                    }
                )
            }
        }
    }
}

// On initial load and reloads, we only need to load the base profile data (aka empty-state IDPManager)
// so we don't use the global IDPManager in dataStore
val profileActionsCommands: List<Message>
    get() = QueryDomainRequests.forDomain(
        QueryDomainRequests.PROFILE,
        currentQueryContext(),
    )

val profileActionsFields = listOf(
    dataStore.idpManager
)

@Preview(showBackground = true)
@Composable
internal fun ProfileActionsDefaultPreview() {
    ControlX2Theme() {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.White,
        ) {
            setUpPreviewState(LocalDataStore.current)
            ProfileActions(
                sendMessage = { _, _ -> },
                sendPumpCommands = { _, _ -> },
                navigateBack = {},
            )
        }
    }
}
