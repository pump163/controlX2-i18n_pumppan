package com.jwoglom.controlx2

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.ActivityCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.common.base.Strings
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModelFactory
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.MobileApp
import com.jwoglom.controlx2.presentation.navigation.BolusInputPrefill
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchRequest
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchTarget
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.sections.messagePairToJson
import com.jwoglom.controlx2.presentation.screens.sections.verbosePumpMessage
import com.jwoglom.controlx2.presentation.util.ShouldLogToFile
import com.jwoglom.controlx2.presentation.util.currentQueryContext
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.pumpx2.shared.Hex
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.controlx2.shared.util.triggerAppReload
import com.jwoglom.controlx2.shared.util.shortTime
import com.jwoglom.controlx2.shared.util.shortTime24
import com.jwoglom.controlx2.shared.util.shortTimeAgo
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.controlx2.shared.util.extractPumpSid
import com.jwoglom.controlx2.util.determinePumpModel
import com.jwoglom.controlx2.pump.pairing.PairingCodeEntry
import com.pumppan.controlx2.PumppanPrefs
import com.pumppan.controlx2.bolus.BolusEntryCoordinator
import com.pumppan.controlx2.bolus.BolusRouter
import com.pumppan.controlx2.bolus.BolusRuntime
import com.pumppan.controlx2.ledger.BolusLedger
import com.pumppan.controlx2.scheduled.ScheduledBolusNotifications
import com.pumppan.controlx2.scheduled.ScheduledBolusRuntime
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.models.StatusMessage
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.EnterChangeCartridgeModeResponse
import com.jwoglom.pumpx2.pump.messages.response.control.EnterFillTubingModeResponse
import com.jwoglom.pumpx2.pump.messages.response.control.ExitChangeCartridgeModeResponse
import com.jwoglom.pumpx2.pump.messages.response.control.ExitFillTubingModeResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteBgEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.DetectingCartridgeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.ExitFillTubingModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillTubingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.PumpingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMGlucoseAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusCResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CgmStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse.CurrentBolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GetSavedG7PairingCodeResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.pumppan.controlx2.bolus.state.PumpCapabilities
import com.pumppan.controlx2.bolus.state.PumpSafetyLimits
import com.pumppan.controlx2.debug.MockPumpState
import com.pumppan.controlx2.query.PageSettingsPrewarm
import com.pumppan.controlx2.query.QueryDomainRequests
import com.pumppan.controlx2.query.SettingsQueryBackoff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Objects
import java.util.function.Supplier
import kotlin.system.exitProcess
import com.jwoglom.controlx2.R


var dataStore = DataStore()
val LocalDataStore = compositionLocalOf { dataStore }

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_OPEN_BOLUS = "com.jwoglom.controlx2.action.OPEN_BOLUS"
        const val ACTION_OPEN_TEMP_RATE = "com.jwoglom.controlx2.action.OPEN_TEMP_RATE"
        /** 临床通知只做门铃：点按直接落到 App 通知页，不在系统通知里重复处理细节。 */
        const val ACTION_OPEN_NOTIFICATIONS = "com.jwoglom.controlx2.action.OPEN_NOTIFICATIONS"
        const val EXTRA_OPEN_BOLUS = "open_bolus"
        const val EXTRA_OPEN_TEMP_RATE = "open_temp_rate"
        const val EXTRA_BOLUS_UNITS = "units"
        const val EXTRA_BOLUS_CARBS = "carbs"
        const val EXTRA_BOLUS_BG = "bg"
        const val EXTRA_TEMP_RATE_PERCENT = "percent"
        const val EXTRA_TEMP_RATE_HOURS = "hours"
        const val EXTRA_TEMP_RATE_MINUTES = "minutes"

        private const val REQUEST_BT_PERMISSIONS = 2
    }

    // pumppan: 语言开关只对 Activity 生效（Application/Service 由 PumppanApplication 覆盖）
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.pumppan.controlx2.PumppanLocale.wrap(newBase))
    }

    private lateinit var messageBus: MessageBus
    private lateinit var messageListener: MessageListener
    private val sheetLaunchRequestState = mutableStateOf<SheetLaunchRequest?>(null)

    /** 通知门铃的落点：默认首页，临床通知点按后跳到通知页。 */
    private val landingSectionState = mutableStateOf(LandingSection.DASHBOARD)
    private val openScheduledTabState = mutableStateOf(false)
    private var btPermissionsRequestInFlight = false
    // 蓝牙关闭时只在本次进程内主动请求一次开启。否则用户按 15 分钟提示关掉蓝牙后，
    // 每次 onResume 都会重新弹系统「请求开启蓝牙」，把层级提示盖住并形成死循环。
    private var btEnablePromptShown = false
    private var notificationPermissionRequestInFlight = false

    private val applicationScope = CoroutineScope(SupervisorJob())
    private var pageSettingsPrewarmJob: Job? = null

    // S1/S2 收敛：泵侧大剂量报文消费与对账全部在协调器内部完成（LEGACY 下零请求、零 timer）；
    // 开关判断只在 BolusRouter，本 Activity 不含任何 v2 条件分支。
    // 必须在 onCreate 里构造：Activity 构造期还没有 attach，此时取 applicationContext
    // 会 NPE（mBase == null），BolusNotifications 的构造链会直接崩在启动阶段。
    private lateinit var bolusEntry: BolusEntryCoordinator
    private val historyLogDb by lazy { HistoryLogDatabase.getDatabase(this) }
    private val historyLogRepo by lazy { HistoryLogRepo(historyLogDb.historyLogDao()) }
    // hack: the ViewModel references the current pumpSid, so that streaming works in the UI, which we store lazily in the app preferences
    private val historyLogViewModel: HistoryLogViewModel by viewModels {
        HistoryLogViewModelFactory(historyLogRepo, Prefs(applicationContext).currentPumpSid())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Timber.d("mobile UIActivity onCreate $savedInstanceState")
        super.onCreate(savedInstanceState)
        bolusEntry = BolusEntryCoordinator(
            sendPumpCommands = { type, msgs -> sendPumpCommands(type, msgs) },
            isPumpConnected = { dataStore.pumpConnected.value == true },
            scope = applicationScope,
            mode = { BolusRouter.controllerMode(this) },
            notificationContext = this,
            // 无会话探测要按真实型号取 X2 覆盖间隔；不能只看 PumppanPrefs 的 AUTO 档。
            deviceModel = { determinePumpModel(dataStore.setupDeviceName.value ?: "") },
        ).also { BolusRuntime.coordinator = it }
        // 通知页大剂量流水：配置只在进程内注入一次（阈值可配，默认 60 s / 20 笔）。
        BolusLedger.configure(
            terminalGraceMs = PumppanPrefs.ledgerTerminalGraceMs(this),
            maxEpisodes = PumppanPrefs.ledgerMaxEpisodes(this),
            adoptTerminalWithinMs = PumppanPrefs.ledgerAdoptTerminalMs(this),
            retentionMs = PumppanPrefs.ledgerRetentionMs(this),
            purgeIntervalMs = PumppanPrefs.ledgerPurgeIntervalMs(this),
        )
        setupTimber(
            "MUA",
            context = this,
            logToFile = true,
            shouldLog = ShouldLogToFile(this),
            writeCharacteristicFailedCallback = writeCharacteristicFailedCallback
        )
        val startDestination = determineStartDestination()
        Timber.d("startDestination=%s", startDestination)
        logIncomingIntent("onCreate", intent)
        if (intent?.action == ACTION_OPEN_NOTIFICATIONS) {
            landingSectionState.value = LandingSection.NOTIFICATIONS
        }
        if (intent?.getBooleanExtra(ScheduledBolusNotifications.EXTRA_OPEN_SCHEDULED, false) == true) {
            landingSectionState.value = LandingSection.SCHEDULED_BOLUS
            openScheduledTabState.value = true
        }
        if (startDestination == Screen.Landing.route) {
            sheetLaunchRequestState.value = parseSheetLaunchRequest(intent, "onCreate")
        }

        setContent {
            MobileApp(
                startDestination = startDestination,
                sendMessage = { path, message -> sendMessage(path, message) },
                sendPumpCommands = { type, messages -> sendPumpCommands(type, messages) },
                sendServiceBolusRequest = { bolusId, bolusParameters, unitBreakdown, dataSnapshot, timeSinceReset ->
                    sendServiceBolusRequest(
                        bolusId,
                        bolusParameters,
                        unitBreakdown,
                        dataSnapshot,
                        timeSinceReset
                    )
                },
                sendServiceBolusCancel = {
                    sendMessage(
                        MessagePaths.TO_SERVER_BOLUS_CANCEL,
                        "".toByteArray()
                    )
                },
                historyLogViewModel = historyLogViewModel,
                landingSection = landingSectionState.value,
                openScheduledTab = openScheduledTabState.value,
                sheetLaunchRequest = sheetLaunchRequestState.value,
                onSheetLaunchHandled = { handledRequestId ->
                    if (sheetLaunchRequestState.value?.requestId == handledRequestId) {
                        sheetLaunchRequestState.value = null
                    }
                }
            )
        }

        // Load glucose unit preference into DataStore
        val savedGlucoseUnit = Prefs(applicationContext).glucoseUnit()
        if (savedGlucoseUnit != null) {
            dataStore.glucoseUnitPreference.value = savedGlucoseUnit
        } else {
            // Default to mg/dL if not set
            dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL
        }

        // 调试旁路：模拟器无真机泵时灌入 mock 泵状态与历史曲线；默认关闭，不接 BLE/CommService。
        if (PumppanPrefs.debugMockPumpEnabled(this)) {
            val mockPrefs = Prefs(applicationContext)
            var mockSid = mockPrefs.currentPumpSid()
            if (mockSid <= 0) {
                mockSid = MockPumpState.DEFAULT_PUMP_SID
                mockPrefs.setCurrentPumpSid(mockSid)
            }
            MockPumpState.seed(dataStore, mockSid)
            applicationScope.launch(Dispatchers.IO) {
                MockPumpState.seedHistoryLogs(historyLogRepo, mockSid)
            }
        }

        // Always initialize MessageBus (factory handles Play Services fallback internally)
        messageBus = MessageBusFactory.createMessageBus(this)
        messageListener = object : MessageListener {
            override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
                handleMessageReceived(path, data, sourceNodeId)
            }
        }
        messageBus.addMessageListener(messageListener)
        // 泵侧安全上限（Max Bolus / Max Basal）只在 App 启动且泵已连接时读一次；
        // 三个大剂量入口只读本地缓存，不再各自发请求。未连接时不消耗这次额度。
        dataStore.pumpConnected.observe(
            this,
            object : androidx.lifecycle.Observer<Boolean> {
                override fun onChanged(value: Boolean) {
                    if (value) {
                        refreshPumpSafetyLimitsOnStartup()
                        schedulePageSettingsPrewarmOnStartup()
                        // App 在泵已连上后才启动/回到前台时，`pump-connected` 广播已经错过；
                        // 这里补一次大剂量对账意图，避免延展状态要等下一条周期报文才更新。
                        bolusEntry.onPumpConnected()
                    }
                }
            },
        )
        // Show warning dialog if Play Services missing (non-blocking)
        checkPlayServicesAndInitialize()

        startCommServiceWithPreconditions()
    }

    private val writeCharacteristicFailedCallback: (String) -> Unit = { uuid ->
        sendMessage(MessagePaths.TO_SERVER_WRITE_CHARACTERISTIC_FAILED_CALLBACK, uuid.toByteArray())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        logIncomingIntent("onNewIntent", intent)

        if (determineStartDestination() != Screen.Landing.route) {
            Timber.i("Ignoring sheet launch while app is not in Landing flow")
            return
        }

        if (intent.action == ACTION_OPEN_NOTIFICATIONS) {
            landingSectionState.value = LandingSection.NOTIFICATIONS
            return
        }
        if (intent.getBooleanExtra(ScheduledBolusNotifications.EXTRA_OPEN_SCHEDULED, false)) {
            landingSectionState.value = LandingSection.SCHEDULED_BOLUS
            openScheduledTabState.value = true
            return
        }

        parseSheetLaunchRequest(intent, "onNewIntent")?.let {
            sheetLaunchRequestState.value = it
        }
    }

    override fun onResume() {
        Timber.i("activity onResume")
//        if (!mApiClient.isConnected && !mApiClient.isConnecting) {
//            mApiClient.connect()
//        }

        if (!Prefs(applicationContext).tosAccepted()) {
            Timber.i("BTPermissionsCheck not started because TOS not accepted")
        } else if (!Prefs(applicationContext).serviceEnabled()) {
            Timber.i("BTPermissionsCheck not started because service not enabled")
        } else if (notificationPermissionRequestInFlight || btPermissionsRequestInFlight) {
            Timber.i("BTPermissionsCheck not started because a permission request is already in flight")
        } else {
            startBTPermissionsCheck()
        }

        // Request service status when resuming, in case app was started in background
        if (dataStore.pumpSetupStage.value == PumpSetupStage.WAITING_PUMP_FINDER_INIT &&
            Prefs(applicationContext).serviceEnabled()) {
            Timber.i("onResume: requesting service status (currently in WAITING_PUMP_FINDER_INIT)")
            sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS, "".toByteArray())
        }

        super.onResume()
    }

    override fun onStop() {
        super.onStop()
    }

    override fun onDestroy() {
        if (::messageBus.isInitialized && ::messageListener.isInitialized) {
            messageBus.removeMessageListener(messageListener)
        }
        super.onDestroy()
    }

    private fun startCommServiceWithPreconditions() {
        if (!Prefs(applicationContext).tosAccepted()) {
            Timber.i("commService not started because first TOS not accepted")
        } else if (!Prefs(applicationContext).serviceEnabled()) {
            Timber.i("commService not started because service not enabled")
        } else if (notificationPermissionRequestInFlight) {
            Timber.i("commService not started because notification permission request is in flight")
        } else if (!hasCommServicePermissions()) {
            Timber.i("commService not started because required permissions are not granted yet")
            startBTPermissionsCheck()
        } else {
            startCommService()
        }
    }

    private fun hasCommServicePermissions(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true
        }

        val hasConnectedDevicePermission =
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        if (!hasConnectedDevicePermission) {
            return false
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            checkSelfPermission(Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    private fun startCommService() {
        val role = Prefs(applicationContext).deviceRole()
        when (role) {
            DeviceRole.PUMP_HOST -> {
                Timber.i("starting CommService (pump-host mode)")
                val intent = Intent(applicationContext, CommService::class.java)
                if (Build.VERSION.SDK_INT >= 26) {
                    applicationContext.startForegroundService(intent)
                } else {
                    applicationContext.startService(intent)
                }
                applicationContext.bindService(intent, commServiceConnection, BIND_AUTO_CREATE)
            }
            DeviceRole.CLIENT -> {
                Timber.i("starting MobileClientService (client mode)")
                val intent = Intent(applicationContext, MobileClientService::class.java)
                if (Build.VERSION.SDK_INT >= 26) {
                    applicationContext.startForegroundService(intent)
                } else {
                    applicationContext.startService(intent)
                }
                applicationContext.bindService(intent, commServiceConnection, BIND_AUTO_CREATE)
            }
        }
    }

    private val commServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            //retrieve an instance of the service here from the IBinder returned
            //from the onBind method to communicate with
            Timber.i("CommService onServiceConnected")
            // Request service status now that we're ready to receive it
            sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS, "".toByteArray())
        }

        override fun onServiceDisconnected(name: ComponentName) {
            Timber.i("CommService onServiceDisconnected")
        }
    }


    private fun checkPlayServicesAndInitialize(): Boolean {
        val availability = GoogleApiAvailability.getInstance()
        val resultCode = availability.isGooglePlayServicesAvailable(this)
        if (resultCode == ConnectionResult.SUCCESS) {
            return true
        } else {
            when (resultCode) {
                ConnectionResult.API_UNAVAILABLE -> {
                    AlertDialog.Builder(this)
                        .setMessage(
                            """
                        The 'Wear OS' application is not installed on this device.
                        This is required due to the current implementation.
                        To resolve, install the 'Wear OS' app from Google Play.
                        """.trimIndent()
                        )
                        .setPositiveButton(this.getString(R.string.app_install)) { _, _ ->
                            openPlayStore("com.google.android.wearable.app")
                        }
                        .show()
                }
                else -> {
                    if (availability.isUserResolvableError(resultCode)) {
                        availability.getErrorDialog(this, resultCode, 1000) {
                            exitProcess(0)
                        }?.show()
                    } else {
                        AlertDialog.Builder(this)
                            .setTitle(this.getString(R.string.app_error_conn_to_google_play_services))
                            .setMessage(this.getString(R.string.app_error_code_result, resultCode))
                            .setPositiveButton(this.getString(R.string.app_ok)) { d, _ -> d.cancel() }
                            .show()
                    }
                }
            }
            return false
        }
    }

    private fun sendMessage(path: String, message: ByteArray) {
        Timber.i("mobile sendMessage: $path ${String(message)}")
        messageBus.sendMessage(path, message, MessageBusSender.MOBILE_UI)
    }

    private fun sendPumpCommands(type: SendType, msgs: List<Message>) {
        if (msgs.isEmpty()) return
        if (dataStore.pumpConnected.value != true) {
            Timber.w("Skipping sendPumpCommands while pump disconnected: %s", msgs)
            return
        }
        if (type == SendType.DEBUG_PROMPT) {
            synchronized (dataStore.debugPromptAwaitingResponses) {
                val awaiting = dataStore.debugPromptAwaitingResponses.value ?: mutableSetOf()
                awaiting.addAll(msgs.map { it.responseClass.name })
                dataStore.debugPromptAwaitingResponses.value = awaiting
                Timber.d("added %s to debugPromptAwaitingResponses = %s", msgs, dataStore.debugPromptAwaitingResponses.value)
            }
        }
        sendMessage("${MessagePaths.PREFIX_TO_PUMP}${type.slug}", PumpMessageSerializer.toBulkBytes(msgs))
    }

    /**
     * App 启动时只读一次泵侧安全上限。
     *
     * 必须等 `pumpConnected == true` 才发；`sendPumpCommands` 在断连时会直接丢弃。
     * 进程内只允许一次（[PumpSafetyLimits.consumeStartupRefresh]），旋转屏幕不重复。
     */
    private fun refreshPumpSafetyLimitsOnStartup() {
        if (dataStore.pumpConnected.value != true) return
        if (!PumpSafetyLimits.consumeStartupRefresh()) return
        Timber.i("startup refresh of pump safety limits")
        sendPumpCommands(
            SendType.BUST_CACHE,
            QueryDomainRequests.forDomain(QueryDomainRequests.SAFETY_LIMITS, currentQueryContext()),
        )
    }

    /**
     * 控制页三个只读设置子页的冷启动预热。
     *
     * 与安全限制的区别：
     * - 安全限制立即读：大剂量入口随时可能用到上限，不能等；
     * - 这三个页面延时 [PageSettingsPrewarm.DELAY_MS] 读：避开启动首屏查询与 BLE 建链，
     *   只为首帧缓存服务，晚一分钟不影响任何可执行动作。
     *
     * 页面已经加载过的域会跳过，避免用户在 1 分钟内打开页面后又被重复查一遍。
     * 一次进程只做一轮；连接中途断开则本次放弃，等下一次连接回调再重新计时。
     */
    private fun schedulePageSettingsPrewarmOnStartup() {
        if (PageSettingsPrewarm.isWarmed()) return
        if (pageSettingsPrewarmJob?.isActive == true) return
        pageSettingsPrewarmJob = applicationScope.launch {
            delay(PageSettingsPrewarm.DELAY_MS)
            if (PageSettingsPrewarm.isWarmed()) return@launch
            if (dataStore.pumpConnected.value != true) return@launch
            val pending = PageSettingsPrewarm.domains.filterNot { domain ->
                when (domain) {
                    QueryDomainRequests.PROFILE ->
                        dataStore.idpManager.value?.isComplete == true
                    QueryDomainRequests.PUMP_GLOBALS ->
                        dataStore.pumpGlobalsResponse.value != null
                    QueryDomainRequests.CONTROL_IQ_SETTINGS ->
                        dataStore.controlIQEnabled.value != null &&
                            dataStore.controlIQSleepScheduleResponse.value != null
                    else -> false
                }
            }
            if (pending.isEmpty()) {
                PageSettingsPrewarm.markWarmed()
                return@launch
            }
            Timber.i("startup prewarm of settings pages: %s", pending)
            // 逐域发送：一个域最多 2 条请求，域间留 1s 让回包窗口合上，
            // 避免把三个慢变配置域在同一个 bulk 里打成一次尖峰。
            for (domain in pending) {
                if (dataStore.pumpConnected.value != true) return@launch
                sendPumpCommands(
                    SendType.BUST_CACHE,
                    QueryDomainRequests.forDomain(domain, currentQueryContext()),
                )
                delay(PageSettingsPrewarm.BATCH_GAP_MS)
            }
            PageSettingsPrewarm.markWarmed()
        }
    }

    /**
     * PROFILE 域的稳定签名：只在完整加载后调用。
     *
     * 只看泵回包 cargo（设置 + 每个分段），另外带上槽位与「是否激活」，
     * 这样切换激活配置也会被当成变化，不会误退到 15 分钟。
     */
    private fun profileSignature(manager: IDPManager): String? {
        if (!manager.isComplete) return null
        return manager.profiles.joinToString("|") { profile ->
            val settingsCargo = profile.idpSettingsResponse.getCargo()?.contentToString().orEmpty()
            val segmentsCargo = profile.segments.joinToString(",") {
                it.getCargo()?.contentToString().orEmpty()
            }
            "${profile.profileIndex}:${profile.isActiveProfile}:$settingsCargo:$segmentsCargo"
        }
    }

    /** CONTROL_IQ_SETTINGS 域的稳定签名：CIQ 配置 + 睡眠时段两份都到齐才算完整。 */
    private fun ciqSettingsSignature(): String? {
        val info = dataStore.controlIQInfoResponse.value ?: return null
        val sleep = dataStore.controlIQSleepScheduleResponse.value ?: return null
        return "${info.getCargo()?.contentToString().orEmpty()}|" +
            sleep.getCargo()?.contentToString().orEmpty()
    }

    private fun sendServiceBolusRequest(bolusId: Int, params: BolusParameters, unitBreakdown: BolusCalcUnits, dataSnapshot: BolusCalcDataSnapshotResponse, timeSinceReset: TimeSinceResetResponse) {
        val numUnits = InsulinUnit.from1To1000(params.units)
        val numCarbs = params.carbsGrams
        val bgValue = params.glucoseMgdl

        // 请求侧掩码取自 pump-capabilities.json（encodings.requestBitmask.values）。
        // 禁止用库内 BolusType 推导：1.9.3 起该枚举语义已重构（CORRECTION 2→8），按名字改会静默改变发给泵的字节。
        val requestBitmask = PumpCapabilities.forModel(null).requestBitmask
        var bolusTypeBitmask = requestBitmask["FOOD2"] ?: 8

        val foodVolume = InsulinUnit.from1To1000(unitBreakdown.fromCarbs)
        if (foodVolume > 0) {
            bolusTypeBitmask = bolusTypeBitmask or (requestBitmask["FOOD1"] ?: 1)
        }

        var corrVolume = InsulinUnit.from1To1000(unitBreakdown.fromBG) + InsulinUnit.from1To1000(unitBreakdown.fromIOB)
        if (corrVolume > 0) {
            bolusTypeBitmask = bolusTypeBitmask or (requestBitmask["CORRECTION"] ?: 2)
        } else {
            corrVolume = 0 // negative correction volume is not passed through
        }

        val preCommands: MutableList<Message> = mutableListOf()
        if (bgValue > 0 && timeSinceReset.pumpTimeSecondsSinceReset > 0) {
            val autopopBg = when {
                !dataSnapshot.isAutopopAllowed -> false
                dataSnapshot.correctionFactor == 0 -> false
                bgValue != dataSnapshot.correctionFactor -> false
                else -> true
            }
            val remoteBgRequest = RemoteBgEntryRequest(
                bgValue,
                false, // useForCgmCalibration
                autopopBg,
                timeSinceReset.pumpTimeSecondsSinceReset,
                bolusId
            )
            Timber.i("sendServiceBolusRequest: sending remoteBgRequest=$remoteBgRequest")
            preCommands.add(remoteBgRequest)
        }

        if (numCarbs > 0 && timeSinceReset.pumpTimeSecondsSinceReset > 0) {
            val remoteCarbRequest = RemoteCarbEntryRequest(
                numCarbs,
                timeSinceReset.pumpTimeSecondsSinceReset,
                bolusId
            )
            Timber.i("sendServiceBolusRequest: sending remoteCarbRequest=$remoteCarbRequest")
            preCommands.add(remoteCarbRequest)
        }

        if (preCommands.isNotEmpty()) {
            this.sendPumpCommands(SendType.STANDARD, preCommands)
        }

        val iobUnits = dataSnapshot.iob
        val bolusRequest = InitiateBolusRequest(
            numUnits,
            bolusId,
            bolusTypeBitmask,
            foodVolume,
            corrVolume,
            numCarbs,
            bgValue,
            iobUnits
        )

        Timber.i("sendServiceBolusRequest: numUnits=$numUnits numCarbs=$numCarbs bgValue=$bgValue foodVolume=$foodVolume corrVolume=$corrVolume iobUnits=$iobUnits: bolusRequest=$bolusRequest preCommands=$preCommands")
        this.sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_PHONE, PumpMessageSerializer.toBytes(bolusRequest))
    }


    private var bolusConfirmDialog: AlertDialog? = null

    private fun showBolusConfirmDialog(units: String, requestBytes: ByteArray, source: String, autoApproveTimeout: Int) {
        bolusConfirmDialog?.dismiss()

        val message = if (autoApproveTimeout > 0) {
            this.getString(R.string.app_units_auto_approve, units, source, autoApproveTimeout)
        } else {
            this.getString(R.string.app_units_press_confirm_deliver, units, source)
        }

        bolusConfirmDialog = AlertDialog.Builder(this)
            .setTitle(this.getString(R.string.app_bolus_request))
            .setMessage(message)
            .setPositiveButton(this.getString(R.string.app_confirm_u, units)) { dialog, _ ->
                val intent = Intent(applicationContext, BolusNotificationBroadcastReceiver::class.java).apply {
                    putExtra("action", "INITIATE")
                    putExtra("request", requestBytes)
                }
                val confirmPendingIntent = android.app.PendingIntent.getBroadcast(
                    this, 2001, intent,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_ONE_SHOT
                )
                confirmPendingIntent.send()
                dialog.dismiss()
            }
            .setNegativeButton(this.getString(R.string.app_reject)) { dialog, _ ->
                val intent = Intent(applicationContext, BolusNotificationBroadcastReceiver::class.java).apply {
                    putExtra("action", "REJECT")
                }
                val rejectPendingIntent = android.app.PendingIntent.getBroadcast(
                    this, 2000, intent,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_ONE_SHOT
                )
                rejectPendingIntent.send()
                dialog.dismiss()
            }
            .setCancelable(false)
            .show()
    }

    // Message received from Wear or CommService via MessageBus
    private fun handleMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
        Timber.i("phone messageReceived: $path: ${String(data)} from $sourceNodeId")
        val inInitialSetupFlow = !Prefs(applicationContext).pumpSetupComplete() || !Prefs(applicationContext).appSetupComplete()
        when (path) {
            MessagePaths.TO_SERVER_START_COMM -> {
                when (String(data)) {
                    "skip_notif_permission" -> {
                        startBTPermissionsCheck()
                        dataStore.pumpSetupStage.value =
                            dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.WAITING_PUMPX2_INIT)
                    }
                    else -> {
                        launchNotificationPermissionRequest { isGranted ->
                            if (isGranted) {
                                startBTPermissionsCheck()
                                dataStore.pumpSetupStage.value =
                                    dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.WAITING_PUMPX2_INIT)
                            } else {
                                dataStore.pumpSetupStage.value =
                                    dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PERMISSIONS_NOT_GRANTED)
                            }
                        }
                    }
                }
            }

            MessagePaths.TO_SERVER_COMM_STARTED -> {
                if (inInitialSetupFlow) {
                    dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_SEARCHING_FOR_PUMP)
                } else {
                    Timber.i("comm-started: setup complete, skipping setup-stage transition")
                }
                // Acknowledge receipt to stop periodic sender
                sendMessage(MessagePaths.TO_SERVER_SERVICE_STATUS_ACKNOWLEDGED, "".toByteArray())
            }

            MessagePaths.TO_SERVER_START_PUMP_FINDER -> {
                when (String(data)) {
                    "skip_notif_permission" -> {
                        startBTPermissionsCheck()
                        dataStore.pumpSetupStage.value =
                            dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.WAITING_PUMP_FINDER_INIT)
                    }
                    else -> {
                        launchNotificationPermissionRequest { isGranted ->
                            if (isGranted) {
                                startBTPermissionsCheck()
                                dataStore.pumpSetupStage.value =
                                    dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.WAITING_PUMP_FINDER_INIT)
                            } else {
                                dataStore.pumpSetupStage.value =
                                    dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PERMISSIONS_NOT_GRANTED)
                            }
                        }
                    }
                }
            }

            MessagePaths.TO_SERVER_PUMP_FINDER_STARTED -> {
                if (inInitialSetupFlow) {
                    dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS)
                } else {
                    Timber.i("pump-finder-started: setup complete, skipping setup-stage transition")
                }
                // Acknowledge receipt to stop periodic sender
                sendMessage(MessagePaths.TO_SERVER_SERVICE_STATUS_ACKNOWLEDGED, "".toByteArray())
            }

            MessagePaths.FROM_PUMP_PUMP_FINDER_FOUND_PUMPS -> {
                dataStore.pumpFinderPumps.value = String(data).split(";").map {
                    Pair(it.substringBefore("="), it.substringAfter("="))
                }
                if (dataStore.pumpSetupStage.value == PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS) {
                    dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMP_FINDER_SELECT_PUMP)
                }
            }

            MessagePaths.FROM_PUMP_PUMP_FINDER_PUMP_DISCOVERED -> {
                val payload = String(data)
                val discoveredKey = payload.substringBefore(";;")
                val discoveredName = discoveredKey.substringBefore("=")
                val discoveredMac = Strings.emptyToNull(discoveredKey.substringAfter("=", "")) ?: ""
                val readyStateRaw = Strings.emptyToNull(payload.substringAfter(";;", "UNKNOWN")) ?: "UNKNOWN"
                val readyState = try {
                    PumpReadyState.valueOf(readyStateRaw)
                } catch (_: IllegalArgumentException) {
                    PumpReadyState.UNKNOWN
                }

                Timber.i("pump-finder-pump-discovered: name=$discoveredName mac=$discoveredMac readyState=$readyState")
                if (dataStore.setupDeviceName.value == null || dataStore.setupDeviceName.value == discoveredName) {
                    dataStore.setupDeviceName.value = discoveredName
                    dataStore.pumpReadyState.value = readyState
                }
            }

            MessagePaths.TO_SERVER_SET_PAIRING_CODE -> {
                val pairingCodeText = String(data)
                Toast.makeText(applicationContext, this.getString(R.string.app_set_pair_code_text, pairingCodeText), Toast.LENGTH_SHORT).show()
                when (dataStore.pumpSetupStage.value) {
                    PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP -> {
                        Prefs(applicationContext).setPumpFinderServiceEnabled(false)
                        PairingCodeEntry.applyForInitialPumpComm(
                            context = applicationContext,
                            code = pairingCodeText,
                            sendMessage = ::sendMessage,
                        )
                    }
                    PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE -> {
                        PairingCodeEntry.applyForRePair(
                            context = applicationContext,
                            code = pairingCodeText,
                            sendMessage = ::sendMessage,
                        )
                    }
                    else -> {
                        Timber.w(
                            "TO_SERVER_SET_PAIRING_CODE: unexpected stage=%s, ignoring",
                            dataStore.pumpSetupStage.value,
                        )
                    }
                }
            }

            MessagePaths.TO_SERVER_APP_RELOAD -> {
                triggerAppReload(applicationContext)
            }

            MessagePaths.TO_SERVER_CONNECTED -> {
                dataStore.watchConnected.value = true
            }

            MessagePaths.FROM_PUMP_PUMP_DISCOVERED -> {
                val payload = String(data)
                val setupDeviceName = payload.substringBefore(";;")
                val readyState = Strings.emptyToNull(payload.substringAfter(";;", "UNKNOWN")) ?: "UNKNOWN"
                Timber.i("pump-discovered: name=$setupDeviceName readyState=$readyState")
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_PUMP_DISCOVERED)
                dataStore.setupDeviceName.value = setupDeviceName
                dataStore.pumpReadyState.value = PumpReadyState.valueOf(readyState)
                extractPumpSid(setupDeviceName)?.let {
                    dataStore.pumpSid.value = it
                }
            }

            MessagePaths.FROM_PUMP_PUMP_MODEL -> {
                dataStore.setupDeviceModel.value = String(data)
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_PUMP_MODEL_METADATA)
            }

            MessagePaths.FROM_PUMP_INITIAL_PUMP_CONNECTION -> {
                dataStore.setupDeviceName.value = String(data)
                extractPumpSid(String(data))?.let {
                    dataStore.pumpSid.value = it
                }
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_INITIAL_PUMP_CONNECTION)
            }

            MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE -> {
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_SENDING_PAIRING_CODE)
            }

            MessagePaths.FROM_PUMP_MISSING_PAIRING_CODE -> {
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE)
            }

            MessagePaths.FROM_PUMP_INVALID_PAIRING_CODE -> {
                Timber.w("invalid-pairing-code with code: ${PumpState.getPairingCode(applicationContext)}")
                PumpState.setPairingCode(applicationContext, "")
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE)
                sendMessage(MessagePaths.TO_SERVER_STOP_COMM, "invalid_pairing_code".toByteArray())
            }

            MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR -> {
                val payload = String(data)
                Timber.w("pump-critical-error: $payload")
                try {
                    val presentation = com.jwoglom.controlx2.pump.ErrorPresentation.fromJson(payload)
                    val now = Instant.now()
                    val prev = dataStore.pumpCriticalError.value
                    val coalesced = if (prev != null && prev.presentation.name == presentation.name) {
                        // Dedupe per (name, retryAttempt) for PAIRING_PROMPT_NOT_ACCEPTED_YET so
                        // pumpx2's per-tick retry storm doesn't inflate the counter.
                        if (presentation.name == "PAIRING_PROMPT_NOT_ACCEPTED_YET" &&
                            prev.presentation.extra == presentation.extra) {
                            prev.copy(lastSeenAt = now)
                        } else {
                            prev.copy(
                                presentation = presentation, // refresh body in case extras changed
                                lastSeenAt = now,
                                occurrences = prev.occurrences + 1,
                            )
                        }
                    } else {
                        com.jwoglom.controlx2.presentation.PumpCriticalErrorState(
                            presentation = presentation,
                            firstSeenAt = now,
                            lastSeenAt = now,
                            occurrences = 1,
                            errorStage = dataStore.pumpSetupStage.value,
                        )
                    }
                    dataStore.pumpCriticalError.value = coalesced
                } catch (e: Exception) {
                    Timber.e(e, "Failed to parse pump-critical-error payload: $payload")
                }
            }

            MessagePaths.FROM_PUMP_PUMP_CONNECTED -> {
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_PUMP_CONNECTED)
                dataStore.setupDeviceName.value = String(data)
                extractPumpSid(String(data))?.let {
                    dataStore.pumpSid.value = it
                }
                dataStore.pumpConnected.value = true
                dataStore.pumpLastConnectionTimestamp.value = Instant.now()
                // Auto-clear any stale critical-error banner once we're successfully connected.
                dataStore.pumpCriticalError.value = null
                // S2：连上/重连后做一次只读对账（LEGACY 下内部直接返回）
                bolusEntry.onPumpConnected()
            }

            // on explicit disconnection
            MessagePaths.FROM_PUMP_PUMP_DISCONNECTED -> {
                // Mock 旁路：模拟器无保存外设，CommService 预检会上报断开，忽略以保留 mock 连接态。
                if (PumppanPrefs.debugMockPumpEnabled(this)) return
                dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_PUMP_DISCONNECTED)
                dataStore.setupDeviceModel.value = String(data)
                dataStore.pumpConnected.value = false
                bolusEntry.onPumpDisconnected()
            }

            // on implicit disconnection (i.e. we didn't get the explicit disconnect)
            MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED -> {
                // Mock 旁路：同上，忽略无外设触发的隐式断连。
                if (PumppanPrefs.debugMockPumpEnabled(this)) return
                if (dataStore.pumpConnected.value == true) {
                    Timber.i("tracked implicit disconnection (before pump-disconnected)")
                    dataStore.pumpSetupStage.value = dataStore.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMPX2_PUMP_DISCONNECTED)
                    dataStore.pumpConnected.value = false
                    bolusEntry.onPumpDisconnected()
                }
            }

            MessagePaths.TO_SERVER_BOLUS_CONFIRM_DIALOG -> {
                val parts = String(data).split("|")
                if (parts.size >= 3) {
                    val requestHex = parts[0]
                    val source = parts[1]
                    val autoApproveTimeout = parts[2].toIntOrNull() ?: 0
                    val requestBytes = Hex.decodeHex(requestHex)
                    val request = PumpMessageSerializer.fromBytes(requestBytes) as? com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
                    if (request != null) {
                        val units = com.jwoglom.controlx2.shared.util.twoDecimalPlaces(
                            com.jwoglom.pumpx2.pump.messages.models.InsulinUnit.from1000To1(request.totalVolume))
                        runOnUiThread {
                            showBolusConfirmDialog(units, requestBytes, source, autoApproveTimeout)
                        }
                    }
                }
            }

            MessagePaths.FROM_PUMP_RECEIVE_MESSAGE -> {
                val pumpMessage = PumpMessageSerializer.fromBytes(data)
                onPumpMessageReceived(pumpMessage, false)
                dataStore.pumpLastMessageTimestamp.value = Instant.now()
            }
            MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE -> {
                val pumpMessage = PumpMessageSerializer.fromBytes(data)
                onPumpMessageReceived(pumpMessage, true)
                dataStore.pumpLastMessageTimestamp.value = Instant.now()
            }

            MessagePaths.FROM_PUMP_DEBUG_MESSAGE_CACHE -> {
                val processed = PumpMessageSerializer.fromDebugMessageCacheBytes(data)
                dataStore.debugMessageCache.value = processed
            }

            MessagePaths.FROM_PUMP_DEBUG_HISTORYLOG_CACHE -> {
                val processed = PumpMessageSerializer.fromDebugHistoryLogCacheBytes(data)
                var mp = dataStore.historyLogCache.value
                if (mp == null) {
                     mp = mutableMapOf()
                }
                mp.putAll(processed)
                dataStore.historyLogCache.value = mp
            }
        }
    }

    private fun onPumpMessageReceived(message: Message, cached: Boolean) {
        // 定时大剂量的「链路是否新鲜」判据：任何一条真实回包都刷新这个时间戳。
        dataStore.pumpLastMessageTimestamp.value = Instant.now()
        bolusEntry.onPumpMessage(message)
        if (dataStore.debugPromptAwaitingResponses.value?.contains(message.javaClass.name) == true) {
            synchronized (dataStore.debugPromptAwaitingResponses) {
                val awaiting = dataStore.debugPromptAwaitingResponses.value ?: mutableSetOf()
                awaiting.remove(message.javaClass.name)
                dataStore.debugPromptAwaitingResponses.value = awaiting
                Timber.d("removed %s from debugPromptAwaitingResponses = %s", message.javaClass.name, dataStore.debugPromptAwaitingResponses.value)
            }
            fun setClipboard(str: String) {
                val clipboard: ClipboardManager =
                    getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText(str, str)
                clipboard.setPrimaryClip(clip)
            }
            val verboseStr = verbosePumpMessage(message)
            AlertDialog.Builder(this)
                .setMessage(verboseStr)
                .setNeutralButton(this.getString(R.string.app_copy_json)) { dialog, which ->
                    setClipboard(messagePairToJson(Pair(message, Instant.now())))
                }
                .setNegativeButton(this.getString(R.string.app_copy)) { dialog, which ->
                    setClipboard(verboseStr)
                }
                .setPositiveButton(this.getString(R.string.app_ok)) { dialog, which -> dialog.cancel() }
                .show()
        }

        // Always process error handlers first
        when (message) {
            is StatusMessage -> {
                if (!message.isStatusOK) {
                    unsuccessfulAlert(message.messageName())
                    return
                }
            }
        }

        if (NotificationBundle.isNotificationResponse(message)) {
            synchronized(dataStore.notificationBundle) {
                val updated = (dataStore.notificationBundle.value ?: NotificationBundle()).add(message)
                // re-create to trigger state update via object change
                dataStore.notificationBundle.value = NotificationBundle(updated)
            }
        }

        if (IDPManager.isIDPManagerResponse(message)) {
            synchronized(dataStore.idpManager) {
                val updated = (dataStore.idpManager.value ?: IDPManager()).processMessage(message)
                // re-create to trigger state update via object change
                val newIdpManager = IDPManager(updated)
                dataStore.idpManager.value = newIdpManager

                // Upload profile to Nightscout when all profile data is loaded
                if (newIdpManager.isComplete) {
                    SettingsQueryBackoff.observe(
                        QueryDomainRequests.PROFILE,
                        profileSignature(newIdpManager),
                    )
                    com.jwoglom.controlx2.sync.nightscout.NightscoutSyncWorker
                        .uploadProfileIfRunning(newIdpManager)
                }
            }
        }
        when (message) {
            is CurrentBatteryAbstractResponse -> {
                dataStore.batteryPercent.value = message.batteryPercent
                if (message is CurrentBatteryV2Response) {
                    dataStore.batteryCharging.value = message.isCharging()
                }
            }
            is ControlIQIOBResponse -> {
                dataStore.iobUnits.value = InsulinUnit.from1000To1(message.pumpDisplayedIOB)
                dataStore.iobUpdatedAtMillis.value = System.currentTimeMillis()
            }
            is ControlIQInfoAbstractResponse -> {
                dataStore.controlIQMode.value = when (message.currentUserModeType) {
                    ControlIQInfoAbstractResponse.UserModeType.STANDARD -> UserMode.NONE
                    ControlIQInfoAbstractResponse.UserModeType.SLEEP -> UserMode.SLEEP
                    ControlIQInfoAbstractResponse.UserModeType.EXERCISE -> UserMode.EXERCISE
                    else -> UserMode.UNKNOWN
                }
                dataStore.controlIQInfoResponse.value = message
                // Extract CIQ fields via reflection since abstract getters are package-private in Java
                try {
                    val closedLoopMethod = message.javaClass.getMethod("getClosedLoopEnabled")
                    val weightMethod = message.javaClass.getMethod("getWeight")
                    val tdiMethod = message.javaClass.getMethod("getTotalDailyInsulin")
                    dataStore.controlIQEnabled.value = closedLoopMethod.invoke(message) as Boolean
                    dataStore.controlIQWeight.value = weightMethod.invoke(message) as Int
                    dataStore.controlIQTotalDailyInsulin.value = tdiMethod.invoke(message) as Int
                } catch (e: Exception) {
                    Timber.w(e, "Failed to extract CIQ info fields")
                }
                dataStore.controlIQWeightUnit.value = when (message.weightUnit) {
                    ControlIQInfoAbstractResponse.WeightUnit.POUNDS -> this.getString(R.string.app_lbs)
                    ControlIQInfoAbstractResponse.WeightUnit.KILOGRAMS -> this.getString(R.string.app_kg)
                    else -> ""
                }
                SettingsQueryBackoff.observe(
                    QueryDomainRequests.CONTROL_IQ_SETTINGS,
                    ciqSettingsSignature(),
                )
            }
            is ControlIQSleepScheduleResponse -> {
                dataStore.controlIQSleepScheduleResponse.value = message
                SettingsQueryBackoff.observe(
                    QueryDomainRequests.CONTROL_IQ_SETTINGS,
                    ciqSettingsSignature(),
                )
            }
            is BasalLimitSettingsResponse -> {
                dataStore.basalLimitSettingsResponse.value = message
                PumpSafetyLimits.recordMaxBasal(this, message)
            }
            is InsulinStatusResponse -> {
                dataStore.cartridgeRemainingUnits.value = message.currentInsulinAmount
            }
            is LastBolusStatusAbstractResponse -> {

                dataStore.lastBolusStatus.value = if (message.timestamp > 0)
                    "${twoDecimalPlaces1000Unit(message.deliveredVolume)}u at ${shortTime24(pumpTimeToLocalTz(message.timestampInstant))}"
                else
                    null
                dataStore.lastBolusStatusResponse.value = message
                // 大剂量流水：终态 V1/V2 都接；V2 才有 requestedVolume（设计 §19.2 规则 2）。
                BolusLedger.onLastBolusStatus(
                    bolusId = message.bolusId,
                    bolusStatusId = message.bolusStatusId,
                    deliveredMilliUnits = message.deliveredVolume,
                    requestedMilliUnits = (message as? LastBolusStatusV2Response)?.requestedVolume,
                    extendedDurationSec = message.extendedBolusDuration,
                    now = System.currentTimeMillis(),
                    // 泵侧完成时刻：既用于展示，也用于「旧终态回放」的补录窗口判定。
                    reportedAtMillis = if (message.timestamp > 0) {
                        pumpTimeToLocalTz(message.timestampInstant).toEpochMilli()
                    } else {
                        null
                    },
                )
                // 定时大剂量：只有本链登记的 bolusId 才会被链认领，其他终态一律忽略。
                ScheduledBolusRuntime.onTerminal(this, message.bolusId, message.bolusStatusId)
                // 泵历史里的「最近一笔大剂量」：记录时刻落在向导否决窗口内时，IOB 视为不可靠。
                if (message.timestamp > 0) {
                    dataStore.lastInfusionAtMillis.value =
                        pumpTimeToLocalTz(message.timestampInstant).toEpochMilli()
                }
            }
            is HomeScreenMirrorResponse -> {
                dataStore.controlIQStatus.value = when (message.apControlStateIcon) {
                    HomeScreenMirrorResponse.ApControlStateIcon.STATE_GRAY -> this.getString(R.string.app_on)
                    HomeScreenMirrorResponse.ApControlStateIcon.STATE_GRAY_RED_BIQ_CIQ_BASAL_SUSPENDED -> this.getString(R.string.app_suspended)
                    HomeScreenMirrorResponse.ApControlStateIcon.STATE_GRAY_BLUE_CIQ_INCREASE_BASAL -> this.getString(R.string.app_increase)
                    HomeScreenMirrorResponse.ApControlStateIcon.STATE_GRAY_ORANGE_CIQ_ATTENUATION_BASAL -> this.getString(R.string.app_reduced)
                    else -> this.getString(R.string.app_ciq_off)
                }
                dataStore.cgmStatusText.value = when (message.cgmAlertIcon) {
                    HomeScreenMirrorResponse.CGMAlertIcon.STARTUP_1, HomeScreenMirrorResponse.CGMAlertIcon.STARTUP_2, HomeScreenMirrorResponse.CGMAlertIcon.STARTUP_3, HomeScreenMirrorResponse.CGMAlertIcon.STARTUP_4 -> this.getString(R.string.app_starting_up)
                    HomeScreenMirrorResponse.CGMAlertIcon.CALIBRATE, HomeScreenMirrorResponse.CGMAlertIcon.STARTUP_CALIBRATE, HomeScreenMirrorResponse.CGMAlertIcon.CHECKMARK_BLOOD_DROP -> this.getString(R.string.app_calibration_needed)
                    HomeScreenMirrorResponse.CGMAlertIcon.ERROR_HIGH_WEDGE, HomeScreenMirrorResponse.CGMAlertIcon.ERROR_LOW_WEDGE -> this.getString(R.string.app_error)
                    HomeScreenMirrorResponse.CGMAlertIcon.REPLACE_SENSOR -> this.getString(R.string.app_replace_sensor)
                    HomeScreenMirrorResponse.CGMAlertIcon.REPLACE_TRANSMITTER -> this.getString(R.string.app_replace_transmitter)
                    HomeScreenMirrorResponse.CGMAlertIcon.OUT_OF_RANGE -> this.getString(R.string.app_out_of_range)
                    HomeScreenMirrorResponse.CGMAlertIcon.FAILED_SENSOR -> this.getString(R.string.app_sensor_failed)
                    HomeScreenMirrorResponse.CGMAlertIcon.TRIPLE_DASHES -> "---"
                    else -> ""
                }
                dataStore.cgmHighLowState.value = when (message.cgmAlertIcon) {
                    HomeScreenMirrorResponse.CGMAlertIcon.LOW -> "LOW"
                    HomeScreenMirrorResponse.CGMAlertIcon.HIGH -> "HIGH"
                    else -> "IN_RANGE"
                }
                dataStore.cgmDeltaArrow.value = message.cgmTrendIcon.arrow()
                dataStore.basalStatus.value = when (message.basalStatusIcon) {
                    HomeScreenMirrorResponse.BasalStatusIcon.BASAL -> BasalStatus.ON
                    HomeScreenMirrorResponse.BasalStatusIcon.ZERO_BASAL -> BasalStatus.ZERO
                    HomeScreenMirrorResponse.BasalStatusIcon.TEMP_RATE -> BasalStatus.TEMP_RATE
                    HomeScreenMirrorResponse.BasalStatusIcon.ZERO_TEMP_RATE -> BasalStatus.ZERO_TEMP_RATE
                    HomeScreenMirrorResponse.BasalStatusIcon.SUSPEND -> BasalStatus.PUMP_SUSPENDED
                    HomeScreenMirrorResponse.BasalStatusIcon.HYPO_SUSPEND_BASAL_IQ -> BasalStatus.BASALIQ_SUSPENDED
                    HomeScreenMirrorResponse.BasalStatusIcon.INCREASE_BASAL -> BasalStatus.CONTROLIQ_INCREASED
                    HomeScreenMirrorResponse.BasalStatusIcon.ATTENUATED_BASAL -> BasalStatus.CONTROLIQ_REDUCED
                    else -> BasalStatus.UNKNOWN
                }
                dataStore.cartridgeRemainingEstimate.value = message.remainingInsulinPlusIcon
            }
            is CurrentBasalStatusResponse -> {
                dataStore.basalRate.value = "${twoDecimalPlaces1000Unit(message.currentBasalRate)}u"
                // Temp Rate 的百分比基准是 Personal Profile 基础率，不是已叠加 Temp Rate 后的实际值。
                dataStore.profileBasalRate.value = "${twoDecimalPlaces1000Unit(message.profileBasalRate)}u"
            }
            is TempRateResponse -> {
                dataStore.tempRateActive.value = message.active
                dataStore.tempRateDetails.value = message
            }
            is CGMGlucoseAlertSettingsResponse -> {
                // Only enabled alerts are meaningful as chart warning lines. Thresholds outside
                // the chart's fixed 30-410 mg/dL axis are ignored rather than clamped silently.
                dataStore.cgmHighAlertThreshold.value = message.highGlucoseAlertThreshold
                    .takeIf { message.highGlucoseAlertEnabled != 0 && it in 40..400 }
                dataStore.cgmLowAlertThreshold.value = message.lowGlucoseAlertThreshold
                    .takeIf { message.lowGlucoseAlertEnabled != 0 && it in 40..400 }
            }
            is CGMStatusResponse -> {
                dataStore.cgmSessionState.value = when (message.sessionState) {
                    CGMStatusResponse.SessionState.SESSION_ACTIVE -> CGMSessionState.ACTIVE
                    CGMStatusResponse.SessionState.SESSION_STOPPED -> CGMSessionState.STOPPED
                    CGMStatusResponse.SessionState.SESSION_START_PENDING -> CGMSessionState.STARTING
                    CGMStatusResponse.SessionState.SESSION_STOP_PENDING -> CGMSessionState.STOPPING
                    else -> null
                }
                dataStore.cgmSessionStartedPumpTimeSec.value =
                    message.sensorStartedTimestamp.takeIf {
                        message.sessionState == CGMStatusResponse.SessionState.SESSION_ACTIVE
                    }
                if (message.sessionState == CGMStatusResponse.SessionState.SESSION_STOPPED) {
                    // 会话停了就没有“当前探头”；避免校准页拿旧型号继续放行。
                    dataStore.cgmSensorType.value = null
                }
                dataStore.cgmSessionExpireRelative.value = when (message.sessionState) {
                    CGMStatusResponse.SessionState.SESSION_ACTIVE -> shortTimeAgo(
                            pumpTimeToLocalTz(message.sensorStartedTimestampInstant)
                                .plus(10, ChronoUnit.DAYS),
                        prefix = this.getString(R.string.units_in),
                        suffix = this.getString(R.string.app_left),
                        nowText = this.getString(R.string.units_now))
                    else -> ""
                }
                dataStore.cgmSessionExpireExact.value = when (message.sessionState) {
                    CGMStatusResponse.SessionState.SESSION_ACTIVE -> shortTime(
                        pumpTimeToLocalTz(message.sensorStartedTimestampInstant)
                            .plus(10, ChronoUnit.DAYS),
                        this.getString(R.string.units_m),
                        this.getString(R.string.units_am),
                        this.getString(R.string.units_pm))
                    else -> ""
                }
                dataStore.cgmTransmitterStatus.value = when (message.transmitterBatteryStatus) {
                    CGMStatusResponse.TransmitterBatteryStatus.ERROR -> this.getString(R.string.app_error)
                    CGMStatusResponse.TransmitterBatteryStatus.EXPIRED -> this.getString(R.string.app_expired)
                    CGMStatusResponse.TransmitterBatteryStatus.OK -> this.getString(R.string.app_ok)
                    CGMStatusResponse.TransmitterBatteryStatus.OUT_OF_RANGE -> "OOR"
                    else -> ""
                }
            }
            is CgmStatusV2Response -> {
                // Mobi 专用（min API 3.5）：补上 X2 的 CGMStatusResponse 缺失的探头型号。
                dataStore.cgmSensorType.value = message.cgmSensorType
                dataStore.cgmSessionStartedPumpTimeSec.value =
                    message.sensorStartedTimestamp.takeIf {
                        message.sessionState == CgmStatusV2Response.SessionState.SESSION_ACTIVE
                    }
            }
            is CGMStatusCResponse -> {
                // API 3.8+ 的通用状态回包，字段与 V2 同语义。
                dataStore.cgmSessionState.value = when (message.sessionState) {
                    CGMStatusCResponse.SessionState.SESSION_ACTIVE -> CGMSessionState.ACTIVE
                    CGMStatusCResponse.SessionState.STATUS_STOPPED -> CGMSessionState.STOPPED
                    CGMStatusCResponse.SessionState.STATUS_START_PENDING -> CGMSessionState.STARTING
                    CGMStatusCResponse.SessionState.SESSION_STOP_PENDING -> CGMSessionState.STOPPING
                    else -> null
                }
                dataStore.cgmSensorType.value = when (message.cgmSensorType) {
                    CGMStatusCResponse.CgmSensorType.DEXCOM_G6 ->
                        CgmStatusV2Response.CgmSensorType.DEXCOM_G6
                    CGMStatusCResponse.CgmSensorType.DEXCOM_G7 ->
                        CgmStatusV2Response.CgmSensorType.DEXCOM_G7
                    CGMStatusCResponse.CgmSensorType.FSL2 ->
                        CgmStatusV2Response.CgmSensorType.FSL2
                    else -> null
                }
                dataStore.cgmSessionStartedPumpTimeSec.value =
                    message.sensorStartedTimestamp.takeIf {
                        message.sessionState == CGMStatusCResponse.SessionState.SESSION_ACTIVE
                    }
            }
            is CurrentEGVGuiDataResponse -> {
                dataStore.cgmReading.value = message.cgmReading
                dataStore.cgmDelta.value = message.trendRate
                // 向导只认「有真实读数」的 CGM；不可用 / 无效时把时间置空，让它按读不到处理，
                // 不做 LastBG 回落（用户 2026-11-08 口径）。
                val usable = message.egvStatus == CurrentEGVGuiDataResponse.EGVStatus.VALID ||
                    message.egvStatus == CurrentEGVGuiDataResponse.EGVStatus.LOW ||
                    message.egvStatus == CurrentEGVGuiDataResponse.EGVStatus.HIGH
                dataStore.cgmReadingAt.value = if (usable) System.currentTimeMillis() else null
            }
            is GetSavedG7PairingCodeResponse -> {
                dataStore.savedG7PairingCode.value = message.pairingCode
            }
            is BolusCalcDataSnapshotResponse -> {
                if (!cached) {
                    dataStore.bolusCalcDataSnapshot.value = message
                    dataStore.bolusCalcDataSnapshotAt.value = System.currentTimeMillis()
                }
            }
            is LastBGResponse -> {
                dataStore.bolusCalcLastBG.value = message
            }
            is PumpGlobalsResponse -> {
                dataStore.pumpGlobalsResponse.value = message
                SettingsQueryBackoff.observe(
                    QueryDomainRequests.PUMP_GLOBALS,
                    message.getCargo()?.contentToString(),
                )
            }
            is GlobalMaxBolusSettingsResponse -> {
                dataStore.maxBolusAmount.value = message.maxBolus
                dataStore.globalMaxBolusSettingsResponse.value = message
                PumpSafetyLimits.recordMaxBolus(this, message)
            }
            is HistoryLogStatusResponse -> {
                dataStore.historyLogStatus.value = message
            }
            is BolusPermissionResponse -> {
                dataStore.bolusPermissionResponse.value = message
                PumpStateSupplier.inProgressBolusId = Supplier { message.bolusId }
            }
            is RemoteBgEntryResponse -> {
                dataStore.remoteBgEntryResponse.value = message
                // 校准只认本次请求的真实回包；缓存回包不能当成“刚校准成功”。
                if (!cached) {
                    dataStore.remoteBgEntryResponseAt.value = System.currentTimeMillis()
                }
            }
            is RemoteCarbEntryResponse -> {
                dataStore.bolusCarbEntryResponse.value = message
            }
            is InitiateBolusResponse -> {
                Timber.i(
                    "bolusProbe: InitiateBolusResponse bolusId=%s status=%s statusType=%s statusTypeId=%s",
                    message.bolusId, message.status, message.statusType ?: "UNKNOWN", message.statusTypeId
                )
                dataStore.bolusInitiateResponse.value = message
                // 本机发送的大剂量：不论泵是否接受，都按「刚有输注动作」保守处理。
                dataStore.lastInfusionAtMillis.value = System.currentTimeMillis()
                runOnUiThread { bolusConfirmDialog?.dismiss() }
            }
            is CancelBolusResponse -> {
                if (dataStore.bolusCancelResponse.value == null || message.wasCancelled()) {
                    dataStore.bolusCancelResponse.value = message
                    PumpStateSupplier.inProgressBolusId = Supplier { null }
                } else {
                    Timber.w("skipping population of bolusCancelResponse: $message because a successful cancellation already existed in the state: ${dataStore.bolusCancelResponse.value}");
                }
            }
            is CurrentBolusStatusResponse -> {
                dataStore.bolusCurrentResponse.value = message
                // 泵真相层：正在准备 / 正在输注的大剂量会让 IOB 与建议剂量方向性失真。
                dataStore.bolusDelivering.value = message.bolusId != 0 &&
                    (message.status == CurrentBolusStatus.REQUESTING ||
                        message.status == CurrentBolusStatus.DELIVERING)
                dataStore.bolusStatusUpdatedAtMillis.value = System.currentTimeMillis()
                // 大剂量流水：开笔 / 续笔；空态只记录「没有活动大剂量」，不判中止（设计 §19.2 规则 3）。
                BolusLedger.onCurrentBolusStatus(
                    statusId = message.statusId,
                    bolusId = message.bolusId,
                    requestedMilliUnits = message.requestedVolume,
                    now = System.currentTimeMillis(),
                )
            }
            is ExtendedBolusStatusResponse -> {
                dataStore.extendedBolusActive.value = message.bolusStatus != 0 &&
                    message.bolusId != 0 && message.duration > 0
                dataStore.extendedBolusUpdatedAtMillis.value = System.currentTimeMillis()
                // 大剂量流水：47 是纯延展唯一可用的「在输」证据；45 对纯延展全程为零（D14）。
                BolusLedger.onExtendedBolusStatus(
                    bolusStatus = message.bolusStatus,
                    bolusId = message.bolusId,
                    requestedMilliUnits = message.requestedVolume,
                    durationSec = message.duration,
                    now = System.currentTimeMillis(),
                )
            }
            is ExtendedBolusStatusV2Response -> {
                dataStore.extendedBolusActive.value = message.bolusStatus != 0 &&
                    message.bolusId != 0 && message.duration > 0
                dataStore.extendedBolusUpdatedAtMillis.value = System.currentTimeMillis()
                // V2（-73）与 47 同字段；同样喂给流水，避免只收到 V2 的机型漏笔。
                BolusLedger.onExtendedBolusStatus(
                    bolusStatus = message.bolusStatus,
                    bolusId = message.bolusId,
                    requestedMilliUnits = message.requestedVolume,
                    durationSec = message.duration,
                    now = System.currentTimeMillis(),
                )
            }
            is TimeSinceResetResponse -> {
                dataStore.timeSinceResetResponse.value = message
                // 校准用泵时间必须是本次请求的真实回包；缓存命中的时间不能当“刚取到”。
                if (!cached) {
                    dataStore.timeSinceResetResponseAt.value = System.currentTimeMillis()
                }
            }
            is LoadStatusResponse -> {
                dataStore.loadStatusResponse.value = message
            }

            is EnterChangeCartridgeModeStateStreamResponse -> {
                dataStore.enterChangeCartridgeState.value = message
            }
            is DetectingCartridgeStateStreamResponse -> {
                dataStore.detectingCartridgeState.value = message
            }
            is FillTubingStateStreamResponse -> {
                dataStore.fillTubingState.value = message
            }
            is ExitFillTubingModeStateStreamResponse -> {
                dataStore.exitFillTubingState.value = message
            }
            is FillCannulaStateStreamResponse -> {
                dataStore.fillCannulaState.value = message
            }
            is PumpingStateStreamResponse -> {
                dataStore.pumpingState.value = message
            }
            is EnterChangeCartridgeModeResponse -> {
                if (!message.isStatusOK) {
                    unsuccessfulAlert(message.messageName())
                } else {
                    dataStore.inChangeCartridgeMode.value = true
                }
            }
            is ExitChangeCartridgeModeResponse -> {
                if (message.status != 0) {
                    unsuccessfulAlert(message.messageName())
                } else {
                    dataStore.inChangeCartridgeMode.value = false
                }
            }
            is EnterFillTubingModeResponse -> {
                if (!message.isStatusOK) {
                    unsuccessfulAlert(message.messageName())
                } else {
                    dataStore.inFillTubingMode.value = true
                }
            }
            is ExitFillTubingModeResponse -> {
                if (!message.isStatusOK) {
                    unsuccessfulAlert(message.messageName())
                } else {
                    dataStore.inFillTubingMode.value = false
                }
            }

        }
    }

    private fun unsuccessfulAlert(req: String) {
        AlertDialog.Builder(this@MainActivity)
            .setTitle(this.getString(R.string.app_failed_pump_request))
            .setMessage(this.getString(R.string.app_req_not_successful_pump_ret_error, req))
            .setPositiveButton(this.getString(R.string.app_ok), null)
            .show()
    }

    /**
     * BT permissions
     */

    private fun startBTPermissionsCheck() {
        if (btPermissionsRequestInFlight) {
            Timber.i("startBTPermissionsCheck skipped because a Bluetooth permission request is already in flight")
            return
        }

        val missingPermissions = getMissingPermissions(getRequiredPermissions())
        if (missingPermissions.isNotEmpty()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                btPermissionsRequestInFlight = true
                requestPermissions(missingPermissions, REQUEST_BT_PERMISSIONS)
            }
            return
        }

        if (getBluetoothManager().getAdapter() != null) {
            if (!isBluetoothEnabled()) {
                if (btEnablePromptShown) {
                    Timber.i("startBTPermissionsCheck: Bluetooth is off, enable prompt already shown this process")
                    return
                }
                val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                if (ActivityCompat.checkSelfPermission(
                        this,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    return
                }
                val REQUEST_ENABLE_BT = 1
                btEnablePromptShown = true
                startActivityForResult(
                    enableBtIntent,
                    REQUEST_ENABLE_BT
                )
            } else {
                checkPermissions()
            }
        } else {
            Timber.e("This device has no Bluetooth hardware")
        }
    }

    private fun getBluetoothManager(): BluetoothManager {
        return Objects.requireNonNull(
            getSystemService(BLUETOOTH_SERVICE) as BluetoothManager,
            this.getString(R.string.app_cannot_get_bluetooth_manager)
        )
    }

    private fun isBluetoothEnabled(): Boolean {
        val bluetoothAdapter = getBluetoothManager().adapter ?: return false
        return bluetoothAdapter.isEnabled
    }

    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val missingPermissions = getMissingPermissions(getRequiredPermissions())
            if (missingPermissions.size > 0) {
                val ACCESS_LOCATION_REQUEST = 2
                requestPermissions(
                    missingPermissions,
                    ACCESS_LOCATION_REQUEST
                )
            } else {
                permissionsGranted()
            }
        }
    }

    private fun getMissingPermissions(requiredPermissions: Array<String>): Array<String> {
        val missingPermissions: MutableList<String> = ArrayList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            for (requiredPermission in requiredPermissions) {
                if (applicationContext.checkSelfPermission(requiredPermission) != PackageManager.PERMISSION_GRANTED) {
                    missingPermissions.add(requiredPermission)
                }
            }
        }
        return missingPermissions.toTypedArray()
    }

    private fun getRequiredPermissions(): Array<String> =
        BluetoothPermissions.required(Build.VERSION.SDK_INT, applicationInfo.targetSdkVersion)

    private fun permissionsGranted() {
        // Check if Location services are on because they are required to make scanning work for SDK < 31
        val targetSdkVersion = applicationInfo.targetSdkVersion
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && targetSdkVersion < Build.VERSION_CODES.S) {
            if (checkLocationServices()) {
                startCommServiceWithPreconditions()
            }
        } else {
            startCommServiceWithPreconditions()
        }
    }

    private fun areLocationServicesEnabled(): Boolean {
        val locationManager =
            applicationContext.getSystemService(LOCATION_SERVICE) as LocationManager
        if (locationManager == null) {
            Timber.e("could not get location manager")
            return false
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            val isGpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val isNetworkEnabled =
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            isGpsEnabled || isNetworkEnabled
        }
    }

    private fun checkLocationServices(): Boolean {
        return if (!areLocationServicesEnabled()) {
            AlertDialog.Builder(this)
                .setTitle(this.getString(R.string.app_location_services_are_not_enabled))
                .setMessage(this.getString(R.string.app_scan_bt_requires_locations_services)) // Want to enable?
                .setPositiveButton(
                    this.getString(R.string.app_enable)
                ) { dialogInterface, i ->
                    dialogInterface.cancel()
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
                .setNegativeButton(
                    this.getString(R.string.app_cancel)
                ) { dialog, which -> // if this button is clicked, just close
                    // the dialog box and do nothing
                    dialog.cancel()
                }
                .create()
                .show()
            false
        } else {
            true
        }
    }

    @Deprecated("This method has been deprecated in favor of using the Activity Result API\n      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt\n      contracts for common intents available in\n      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for\n      testing, and allow receiving results in separate, testable classes independent from your\n      activity. Use\n      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)} passing\n      in a {@link RequestMultiplePermissions} object for the {@link ActivityResultContract} and\n      handling the result in the {@link ActivityResultCallback#onActivityResult(Object) callback}.")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode != REQUEST_BT_PERMISSIONS) {
            Timber.i("Ignoring onRequestPermissionsResult for unrelated requestCode=$requestCode")
            return
        }

        btPermissionsRequestInFlight = false

        // Check if all permission were granted
        var allGranted = true
        for (result in grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                allGranted = false
                break
            }
        }
        if (allGranted) {
            permissionsGranted()
        } else {
            AlertDialog.Builder(this)
                .setTitle(this.getString(R.string.app_perm_required_for_bt_scan))
                .setMessage(this.getString(R.string.app_requires_nearby_location))
                .setPositiveButton(
                    this.getString(R.string.app_retry)
                ) { dialogInterface, i ->
                    dialogInterface.cancel()
                    checkPermissions()
                }
                .create()
                .show()
        }
    }

    /**
     * Notification permission
     */
    private var requestNotificationCallback: (Boolean) -> Unit = {}
    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        notificationPermissionRequestInFlight = false
        val callback = requestNotificationCallback
        requestNotificationCallback = {}
        callback(isGranted)
    }

    private fun launchNotificationPermissionRequest(callback: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            callback(true)
            return
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            callback(true)
            return
        }
        if (notificationPermissionRequestInFlight) {
            Timber.i("Notification permission request already in flight")
            return
        }

        notificationPermissionRequestInFlight = true
        requestNotificationCallback = callback
        requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }



    private fun openPlayStore(pkg: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
        }
    }

    private fun parseSheetLaunchRequest(intent: Intent?, source: String): SheetLaunchRequest? {
        if (intent == null) {
            Timber.i("parseSheetLaunchRequest[$source]: null intent")
            return null
        }

        val uri = intent.data
        val path = uri?.path?.trim('/')?.lowercase()

        val openBolus =
            intent.action == ACTION_OPEN_BOLUS ||
                intent.getBooleanExtra(EXTRA_OPEN_BOLUS, false) ||
                path == "bolus"

        val openTempRate =
            intent.action == ACTION_OPEN_TEMP_RATE ||
                intent.getBooleanExtra(EXTRA_OPEN_TEMP_RATE, false) ||
                path == "temp-rate" ||
                path == "temp_rate" ||
                path == "temprate"

        Timber.i("parseSheetLaunchRequest[%s]: action=%s uri=%s path=%s openBolus=%s openTempRate=%s",
            source, intent.action, uri, path, openBolus, openTempRate)

        if (openBolus == openTempRate) {
            Timber.i("parseSheetLaunchRequest[%s]: no unique target selected", source)
            return null
        }

        return when {
            openBolus -> {
                val prefill = parseBolusInputPrefill(intent, uri)
                val target = SheetLaunchTarget.Bolus(
                    prefill = prefill
                )
                SheetLaunchRequest(target = target).also {
                    Timber.i("Parsed bolus sheet launch request [%s] id=%s prefill=%s",
                        source, it.requestId, prefill)
                }
            }
            openTempRate -> {
                val prefill = parseTempRateInputPrefill(intent, uri)
                val target = SheetLaunchTarget.TempRate(
                    prefill = prefill
                )
                SheetLaunchRequest(target = target).also {
                    Timber.i("Parsed temp rate sheet launch request [%s] id=%s prefill=%s",
                        source, it.requestId, prefill)
                }
            }
            else -> null
        }
    }

    private fun logIncomingIntent(source: String, intent: Intent?) {
        if (intent == null) {
            Timber.i("Incoming intent [%s]: null", source)
            return
        }
        val extras = intent.extras
        val extrasSummary = if (extras == null) {
            "none"
        } else {
            extras.keySet().joinToString(prefix = "{", postfix = "}") { key ->
                "$key=${extras.get(key)}"
            }
        }

        Timber.i(
            "Incoming intent [%s]: action=%s data=%s scheme=%s host=%s path=%s query=%s extras=%s",
            source,
            intent.action,
            intent.dataString,
            intent.data?.scheme,
            intent.data?.host,
            intent.data?.path,
            intent.data?.query,
            extrasSummary
        )
    }

    private fun parseBolusInputPrefill(intent: Intent, uri: Uri?): BolusInputPrefill? {
        val unitsRawValue = sanitizeDecimalValue(readLaunchValue(intent, uri, EXTRA_BOLUS_UNITS))
        val carbsRawValue = sanitizeIntegerValue(readLaunchValue(intent, uri, EXTRA_BOLUS_CARBS))
        val glucoseRawValue = sanitizeIntegerValue(readLaunchValue(intent, uri, EXTRA_BOLUS_BG))

        if (unitsRawValue == null && carbsRawValue == null && glucoseRawValue == null) {
            return null
        }
        return BolusInputPrefill(
            unitsRawValue = unitsRawValue,
            carbsRawValue = carbsRawValue,
            glucoseRawValue = glucoseRawValue
        )
    }

    private fun parseTempRateInputPrefill(intent: Intent, uri: Uri?): TempRateInputPrefill? {
        val percentRawValue = sanitizeIntegerValue(readLaunchValue(intent, uri, EXTRA_TEMP_RATE_PERCENT))
        val hoursRawValue = sanitizeIntegerValue(readLaunchValue(intent, uri, EXTRA_TEMP_RATE_HOURS))
        val minutesRawValue = sanitizeIntegerValue(readLaunchValue(intent, uri, EXTRA_TEMP_RATE_MINUTES))

        if (percentRawValue == null && hoursRawValue == null && minutesRawValue == null) {
            return null
        }
        return TempRateInputPrefill(
            percentRawValue = percentRawValue,
            hoursRawValue = hoursRawValue,
            minutesRawValue = minutesRawValue
        )
    }

    private fun readLaunchValue(intent: Intent, uri: Uri?, key: String): String? {
        val fromExtras = intent.extras?.get(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (fromExtras != null) {
            return fromExtras
        }
        return uri?.getQueryParameter(key)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun sanitizeIntegerValue(raw: String?): String? {
        val filtered = raw?.filter { it.isDigit() } ?: return null
        if (filtered.isEmpty()) {
            return null
        }
        return filtered.trimStart('0').ifEmpty { "0" }
    }

    private fun sanitizeDecimalValue(raw: String?): String? {
        if (raw == null) {
            return null
        }

        var filtered = raw.filter { it.isDigit() || it == '.' }
        if (filtered.isEmpty()) {
            return null
        }

        val firstDot = filtered.indexOf('.')
        if (firstDot >= 0) {
            val integral = filtered.substring(0, firstDot + 1)
            val fractional = filtered.substring(firstDot + 1).replace(".", "")
            filtered = integral + fractional
            if (filtered.length - firstDot > 3) {
                filtered = filtered.substring(0, firstDot + 3)
            }
        }

        if (filtered == ".") {
            return null
        }

        val parsed = filtered.toDoubleOrNull() ?: return null
        if (parsed < 0) {
            return null
        }
        return filtered
    }

    private fun determineStartDestination(): String {
        val prefs = Prefs(applicationContext)
        return when {
            !prefs.tosAccepted() -> Screen.FirstLaunch.route
            // In CLIENT mode the watch handles pump pairing — the phone has no
            // pump-finder service running, so PumpSetup would wait forever.
            prefs.deviceRole() == DeviceRole.CLIENT ->
                if (!prefs.appSetupComplete()) Screen.AppSetup.route
                else Screen.Landing.route
            !prefs.pumpSetupComplete() -> Screen.PumpSetup.route
            !prefs.appSetupComplete() -> Screen.AppSetup.route
            else -> Screen.Landing.route
        }
    }
}
