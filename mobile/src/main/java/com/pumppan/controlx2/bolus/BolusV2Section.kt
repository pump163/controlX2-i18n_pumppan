package com.pumppan.controlx2.bolus

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import android.os.SystemClock
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.theme.CardBackground
import com.jwoglom.controlx2.presentation.theme.Elevation
import com.jwoglom.controlx2.presentation.theme.Spacing
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.Message
import androidx.compose.runtime.livedata.observeAsState
import com.pumppan.controlx2.bolus.state.BolusDelivery
import com.pumppan.controlx2.bolus.state.BolusDeliveryState
import com.pumppan.controlx2.bolus.state.BolusFlowState
import com.pumppan.controlx2.bolus.state.BolusLimits
import com.pumppan.controlx2.bolus.state.BolusOutcome
import com.pumppan.controlx2.bolus.state.BolusPanelMode
import com.pumppan.controlx2.bolus.state.BolusSource
import com.pumppan.controlx2.bolus.state.BolusStatusPresentation
import com.pumppan.controlx2.PumppanPrefs
import com.pumppan.controlx2.bolus.state.BolusTab
import com.pumppan.controlx2.bolus.state.BolusTabSession
import com.pumppan.controlx2.presentation.screens.sections.ScheduledBolusTab
import com.pumppan.controlx2.presentation.screens.sections.ScheduledPresetRequest
import com.pumppan.controlx2.bolus.state.PumpCapabilities
import com.pumppan.controlx2.bolus.state.PumpCapabilityProfile
import com.pumppan.controlx2.bolus.state.PumpSafetyLimits
import com.pumppan.controlx2.bolus.state.presentBolusStatus
import com.pumppan.controlx2.bolus.wizard.BolusWizardRuntime
import com.pumppan.controlx2.help.BolusHelpLauncher
import com.pumppan.controlx2.query.QueryCoordinatorHolder
import com.pumppan.controlx2.query.QueryDomainRequests
import kotlinx.coroutines.delay

/**
 * v2 大剂量分区：顶部三标签（大剂量 / 向导 / 预设），默认「大剂量」，与 [deliveryToPage] 映射配合。
 *
 * - **草稿单例**：唯一一份草稿放在 [BolusTabSession.draft]，标签只记来源标量；
 *   切标签、切高度档位都复用同一份，不新建第二份。
 * - **返回来源标签**：从哪个标签进流程就回哪个；来源未知 / 进程重建恢复失败 → 回「大剂量」。
 * - **高度两档**（全屏 / 半屏，默认全屏）：顶部把手拖动或点击切换；档位持久化到 [Prefs]。
 */
@Composable
fun BolusV2Section(
    innerPadding: PaddingValues,
    onBack: () -> Unit,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    openScheduledTab: Boolean = false,
) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }
    var session by rememberSaveable(stateSaver = BolusTabSession.Saver) { mutableStateOf(BolusTabSession()) }
    // 预设页只跳转到定时标签；具体套用/管理动作由定时页消费。
    var scheduledPresetRequest by remember { mutableStateOf<ScheduledPresetRequest?>(null) }
    // 每个标签各自的 rememberSaveable 状态（选中项、编辑中的条目、滚动位置）在切走后保留。
    val tabStateHolder = rememberSaveableStateHolder()
    // 首次进入默认全屏；之后沿用上次档位（持久化在既有 prefs 里）。
    var panelMode by rememberSaveable {
        mutableStateOf(BolusPanelMode.fromPref(prefs.bolusPanelMode()))
    }
    val coordinator = BolusRuntime.coordinator
    val mainDelivery = coordinator?.sessionState?.value
    val extendedDelivery = coordinator?.extendedState?.value
    // 页面只认「还在跑的那一槽」：主槽已落定而泵上另一笔延展仍在跑时，不能把页面打回草稿。
    val delivery = mainDelivery?.takeIf { !it.isFinished }
        ?: extendedDelivery?.takeIf { !it.isFinished }
        ?: mainDelivery
    val outcome = coordinator?.outcomeState?.value ?: BolusOutcome.Pending
    val page = deliveryToPage(delivery, outcome)

    // 延展结束补证（46 轮询）只在「大剂量」页开着时进行；离开即停，
    // 避免在首页 / 通知页等位置做无谓取证，加重 BLE 通信负担。立即段的 44 不受此门控。
    DisposableEffect(coordinator) {
        coordinator?.bolusPageVisible = true
        // 进页即补一条只读 44：恢复出来的旧会话（可能是泵上早已结束的上一笔）在没有新鲜证据前
        // 会被映射成「正在输注」，页面先看到「无法发起新的大剂量」；不等 10s 调度。
        coordinator?.requestEntryStatusRefresh()
        onDispose { coordinator?.bolusPageVisible = false }
    }

    // 相位非 DRAFT 时收回流程页并销毁草稿（§4.7）；进行中的输注由状态机页面照常展示，不清会话。
    // 向导来源的草稿被收回 = 已成功发送：向导输入随之清空（跨标签保留到此结束）。
    LaunchedEffect(page) {
        if (page != BolusEntryPage.DRAFT && session.draft != null) {
            if (session.draft?.source == BolusSource.CALC) BolusWizardRuntime.clear()
            session = session.clearDraft()
        }
    }

    // 进页 / 在大剂量与向导之间切换时，向泵主动问一次（委托协调器，2s 合并窗）。
    // 只等周期最坏要一整个 60s，中间没有任何回包，用户会以为程序卡死；切标签本来就会触发，
    // 说明「新鲜证据」是刚需，不该靠用户去点第二个标签换出来。
    // 预设标签不查：它只写草稿，可用性由流程第二步的检查统一把关。
    LaunchedEffect(session.tab) {
        when (session.tab) {
            BolusTab.BOLUS, BolusTab.WIZARD -> {
                // 44：这笔还在不在（含延展段的 46 由入口核对按需补发）
                QueryCoordinatorHolder.requestNow(QueryDomainRequests.BOLUS_OUTCOME)
                // 顶部「最后一次 …U 于 …」那一行
                QueryCoordinatorHolder.requestNow(QueryDomainRequests.BOLUS_LAST)
            }
            BolusTab.PRESETS -> Unit
            BolusTab.SCHEDULED -> Unit
        }
    }

    val dataStore = LocalDataStore.current
    val deviceName by dataStore.setupDeviceName.observeAsState()
    val model = remember(deviceName) { determinePumpModel(deviceName.orEmpty()) }
    // 三个入口（大剂量 / 向导 / 定时）共用同一套有效上限：
    // 机型能力档案 + 泵侧 Max Bolus 缓存（启动 / 安全限制页刷新）。
    // 页面不再各自发 GlobalMaxBolusSettingsRequest，只读 DataStore 的最近一次响应作即时值。
    val maxBolusResponse by dataStore.globalMaxBolusSettingsResponse.observeAsState()
    val limits = remember(model, maxBolusResponse?.maxBolus) {
        PumpSafetyLimits.effectiveBolusLimits(
            context = context,
            base = BolusLimits.forModel(model),
            liveMaxBolus = maxBolusResponse?.maxBolus,
        )
    }
    // 能力闸门唯一来源：发送前二次校验也查它（不依赖按钮置灰）。
    val profile: PumpCapabilityProfile = remember(model) { PumpCapabilities.forModel(model) }

    // 键盘弹出 → 临时升到全屏：半屏只剩 ~60% 高度，再加底栏会被压成一条缝。
    // 只在渲染上提升，不改写已持久化的档位；键盘收起后回到用户上次选的档位。
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val effectiveMode = if (imeVisible) BolusPanelMode.FULL else panelMode
    val dragThresholdPx = with(LocalDensity.current) { PANEL_DRAG_THRESHOLD.toPx() }

    fun requestMode(target: BolusPanelMode) {
        if (target == panelMode) return
        panelMode = target
        prefs.setBolusPanelMode(target.prefValue)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            // 页面用主题底色；卡片用首页同款白底/深色底，圆角 + 轻阴影划出边界。
            .background(MaterialTheme.colorScheme.background)
    ) {
        Card(
            // 与首页卡片同款（GlucoseHeroCard / TherapyMetricsCard）：
            // CardBackground 容器色、12dp 圆角、轻阴影；半透明 surfaceVariant 灰卡的大灰边去掉。
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            elevation = CardDefaults.cardElevation(
                defaultElevation = if (effectiveMode == BolusPanelMode.HALF) Elevation.Modal else Elevation.Card,
            ),
            shape = RoundedCornerShape(Spacing.CardCornerRadius),
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.Small)
                .then(
                    if (effectiveMode == BolusPanelMode.HALF) {
                        Modifier
                            // 先给最小高度再按比例取值，空间不足时保住最小可读高度。
                            .heightIn(min = MIN_HALF_HEIGHT)
                            .fillMaxHeight(BolusPanelMode.HALF_HEIGHT_FRACTION)
                    } else {
                        Modifier.fillMaxHeight()
                    }
                ),
        ) {
            Column(Modifier.fillMaxSize()) {
                // 把手固定在面板顶部：拖动过阈值切档，点击 toggle；标签栏在两种档位下都随之固定在顶部。
                BolusPanelHandle(
                    onTap = { requestMode(panelMode.toggled()) },
                    onDragEnd = { dragY -> requestMode(panelMode.afterDrag(dragY, dragThresholdPx)) },
                )
                // 「定时」是高手的低频/高频混合功能：控制页开关关着时严格隐藏，
                // 不做「未启用」占位（用户 2026-11-12 定）。隐藏后角落标也要跟着掉。
                val scheduledVisible = PumppanPrefs.scheduledVisible(context)
                val visibleTabs = remember(scheduledVisible) {
                    BolusTab.values().filter { it != BolusTab.SCHEDULED || scheduledVisible }
                }
                LaunchedEffect(visibleTabs) {
                    if (session.tab !in visibleTabs) session = session.select(BolusTab.BOLUS)
                }
                LaunchedEffect(openScheduledTab, scheduledVisible) {
                    if (openScheduledTab && scheduledVisible) session = session.select(BolusTab.SCHEDULED)
                }
                PrimaryTabRow(
                    selectedTabIndex = visibleTabs.indexOf(session.tab).coerceAtLeast(0),
                    // 标签栏透出外层灰卡底色，别用 PrimaryTabRow 默认的 surface，
                    // 否则顶部把手+标签是一整条黑带，和下方卡片断层。
                    containerColor = Color.Transparent,
                ) {
                    visibleTabs.forEach { tab ->
                        Tab(
                            selected = session.tab == tab,
                            onClick = { session = session.select(tab) },
                            text = { Text(stringResource(tabTitle(tab))) },
                        )
                    }
                }
                when (session.tab) {
                    BolusTab.BOLUS -> tabStateHolder.SaveableStateProvider(BolusTab.BOLUS.name) {
                        BolusTabPage(
                            session = session,
                            page = page,
                            delivery = delivery,
                            limits = limits,
                            profile = profile,
                            onSectionBack = onBack,
                            onExitFlow = { session = session.exitFlow() },
                            onSessionChange = { session = it },
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                        )
                    }

                    BolusTab.WIZARD -> tabStateHolder.SaveableStateProvider(BolusTab.WIZARD.name) {
                        BolusWizardTab(
                            session = session,
                            limits = limits,
                            profile = profile,
                            // 是否允许把结果交给确认页：与「大剂量」页新增入口同一判定（[allowsNewFlow]）。
                            // DONE（已完成 / 已取消）允许；DRAFT 除空闲外还包含「立即段已结束、只剩延展段在跑」——
                            // 泵接受此时再发起立即大剂量，形态限制由流程第二步的校验统一把关。
                            canStartFlow = page.allowsNewFlow(),
                            onSessionChange = { session = it },
                            sendPumpCommands = sendPumpCommands,
                        )
                    }

                    BolusTab.PRESETS -> tabStateHolder.SaveableStateProvider(BolusTab.PRESETS.name) {
                        BolusPresetsTab(
                            limits = limits,
                            onApply = { preset -> session = session.applyPreset(preset.appliedState(limits)) },
                            scheduledPresetsEnabled = scheduledVisible,
                            onOpenScheduledPreset = { index ->
                                scheduledPresetRequest = ScheduledPresetRequest(applyIndex = index)
                                session = session.select(BolusTab.SCHEDULED)
                            },
                            onManageScheduledPreset = { index ->
                                scheduledPresetRequest = ScheduledPresetRequest(manageIndex = index)
                                session = session.select(BolusTab.SCHEDULED)
                            },
                        )
                    }

                    BolusTab.SCHEDULED -> tabStateHolder.SaveableStateProvider(BolusTab.SCHEDULED.name) {
                        ScheduledBolusTab(
                            limits = limits,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            pendingRequest = scheduledPresetRequest,
                            onPendingRequestConsumed = { scheduledPresetRequest = null },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 「大剂量」标签的内容：有草稿 → 三步流程页；无草稿 → 三段式页面（提醒 / 状态 / 入口）。
 */
@Composable
private fun BolusTabPage(
    session: BolusTabSession,
    page: BolusEntryPage,
    delivery: BolusDelivery?,
    limits: BolusLimits,
    profile: PumpCapabilityProfile,
    onSectionBack: () -> Unit,
    onExitFlow: () -> Unit,
    onSessionChange: (BolusTabSession) -> Unit,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
) {
    val context = LocalContext.current
    val draft = session.draft
    if (draft != null) {
        BolusFlowScreen(
            state = draft,
            limits = limits,
            profile = profile,
            onStateChange = { onSessionChange(session.updateDraft(it)) },
            onExit = onExitFlow,
            sendMessage = sendMessage,
            sendPumpCommands = sendPumpCommands,
        )
        return
    }

    // 结局停留自动收起：只统计页面处于 RESUMED 的时间；切后台/离开时暂停，回来接着计。
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(page, limits.endingPageDismissMillis, lifecycle) {
        if (page != BolusEntryPage.DONE) return@LaunchedEffect
        var remaining = limits.endingPageDismissMillis
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (remaining <= 0L) return@repeatOnLifecycle
            val startedAt = SystemClock.elapsedRealtime()
            var completed = false
            try {
                delay(remaining)
                remaining = 0L
                completed = true
            } finally {
                if (!completed) remaining -= SystemClock.elapsedRealtime() - startedAt
            }
            // 必须走协调器入口：清会话之外还要复位结局并立刻推送 UI，
            // 否则页面会一直停在完成态，直到下一条泵报文才刷新。
            if (completed) BolusRuntime.coordinator?.dismissFinish()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // 段一 · 提醒：一行灰字，任何状态下都在，与当前这一笔无关。
        LastBolusReminder(
            modifier = Modifier.padding(bottom = 8.dp),
            onOpenHelp = {
                BolusHelpLauncher.open(context, BolusHelpLauncher.SECTION_BOLUS)
            },
        )
        // 段二 · 状态：标题固定「大剂量」+ 一句状态描述；状态变化只改这一句，不重排整页。
        Text(
            text = stringResource(R.string.dashboard_bolus),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        // 与首页卡片 / 底栏细条共用同一份派生（设计定案：同一份派生 + 三个薄渲染）。
        val connected by LocalDataStore.current.pumpConnected.observeAsState()
        val status = presentBolusStatus(
            delivery = delivery,
            outcome = BolusRuntime.coordinator?.outcomeState?.value ?: BolusOutcome.Pending,
            connected = connected == true,
            now = System.currentTimeMillis(),
            holder = BolusRuntime.coordinator?.holder,
        )
        StateDescription(status)
        // 硬约束：只有空闲（DRAFT）/ 已完成（DONE）才允许进输入页；进行中的相位
        // （立即段在输注 / 申请中 / 取消中 / 状态未知）不给入口，也不允许程序性进入。
        // DRAFT 还包含「立即段已结束、只剩延展段在跑」：泵允许此时再发起立即大剂量，
        // 但双波 / 方波会被流程第二步打回（见 BolusForm.validate）。
        // 与向导标签的 canStartFlow 共用 [allowsNewFlow]，两边不再各写一套判定。
        val startFlow = {
            if (page.allowsNewFlow()) {
                onSessionChange(session.startFlow(BolusTab.BOLUS))
            }
        }
        // 段三 · 入口加按键：空闲与完成态共用同一张表（只换段二那句文案）；
        // 输注期间整段不出现（取消行属于段二，见 BolusActionMenu）。
        when (page) {
            BolusEntryPage.DRAFT, BolusEntryPage.DONE -> BolusActionMenu(
                onNewBolus = startFlow,
                onBack = onSectionBack,
                sendPumpCommands = sendPumpCommands,
            )

            BolusEntryPage.CANCEL, BolusEntryPage.READONLY_CANCEL -> BolusActionMenu(
                onNewBolus = startFlow,
                onBack = onSectionBack,
                sendPumpCommands = sendPumpCommands,
                showNewBolus = false,
            )
        }
    }
}

/**
 * 面板把手：按住拖动过 [PANEL_DRAG_THRESHOLD] 切换档位（向下收半屏 / 向上扩全屏），
 * 轻点则 toggle。不做连续拖拽，也没引入 BottomSheet 的锚点体系——与顶部 TabRow 天然兼容。
 */
@Composable
private fun BolusPanelHandle(
    onTap: () -> Unit,
    onDragEnd: (Float) -> Unit,
) {
    var accumulated by remember { mutableStateOf(0f) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { accumulated = 0f },
                    onDragCancel = { accumulated = 0f },
                    onDragEnd = {
                        // 阈值判断放在 afterDrag 里，这里只交累计位移，避免两处各写一份。
                        onDragEnd(accumulated)
                        accumulated = 0f
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        accumulated += amount.y
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(40.dp)
                .height(4.dp)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(2.dp)),
        )
    }
}

private fun tabTitle(tab: BolusTab): Int = when (tab) {
    BolusTab.BOLUS -> R.string.dashboard_bolus
    BolusTab.WIZARD -> R.string.bolus_v2_tab_wizard
    BolusTab.SCHEDULED -> R.string.scheduled_tab_title
    BolusTab.PRESETS -> R.string.bolus_v2_entry_preset
}

/**
 * 段二 · 状态描述：**唯一**一句当前状态文案，文案由 [bolusStatusText] 统一映射
 * （与首页卡片 / 底栏细条同源），本组件只负责这里这一行的排版与着色。
 */
@Composable
private fun StateDescription(status: BolusStatusPresentation) {
    Text(
        text = bolusStatusText(status),
        style = MaterialTheme.typography.bodyMedium,
        color = if (status.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** 拖过这段距离即切档（轻点仍走 toggle）。 */
private val PANEL_DRAG_THRESHOLD = 24.dp

/** 半屏最小高度：把手 24 + 标签栏 ~48 + 底栏 ~72 + 内容留白，避免压成一条缝。 */
private val MIN_HALF_HEIGHT = 360.dp
