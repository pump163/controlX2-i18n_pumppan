@file:OptIn(ExperimentalMaterial3Api::class)

package com.pumppan.controlx2.presentation.screens.sections

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.pumppan.controlx2.bolus.BolusBottomBar
import com.pumppan.controlx2.bolus.BolusDeliveryEvidence
import com.pumppan.controlx2.bolus.bolusDeliveryEvidence
import com.pumppan.controlx2.bolus.state.BolusDoseIssue
import com.pumppan.controlx2.bolus.state.BolusDoseRules
import com.pumppan.controlx2.bolus.state.BolusDoseSegment
import com.pumppan.controlx2.bolus.state.BolusLimits
import com.pumppan.controlx2.ledger.BolusLedger
import com.pumppan.controlx2.ledger.deliveryEvidence
import com.pumppan.controlx2.PumppanPrefs
import com.pumppan.controlx2.scheduled.PlanIssue
import com.pumppan.controlx2.scheduled.ScheduledBolusChain
import com.pumppan.controlx2.scheduled.ScheduledBolusConfig
import com.pumppan.controlx2.scheduled.ScheduledBolusRuntime
import com.pumppan.controlx2.scheduled.ScheduledBolusSender
import com.pumppan.controlx2.scheduled.ScheduledPreset
import com.pumppan.controlx2.scheduled.ScheduledPresetLink
import com.pumppan.controlx2.scheduled.ScheduledPresetsStore
import com.pumppan.controlx2.scheduled.ScheduledPlan
import com.pumppan.controlx2.scheduled.validate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.pumppan.controlx2.bolus.LastBolusReminder
import com.pumppan.controlx2.help.BolusHelpLauncher
import com.jwoglom.pumpx2.pump.messages.Message

/** 预设页跳转过来的定时槽位操作：套用槽位或打开管理弹层。 */
data class ScheduledPresetRequest(
    val applyIndex: Int? = null,
    val manageIndex: Int? = null,
)

/**
 * 「定时」标签页（用户 2026-11-12 拍板的最终形态）。
 *
 * 三段式：提醒文案 → 6 个预约槽（模板） → 执行区。
 * 流程：填表 → [下一步] 校验并列出每笔的 时隔/时刻/剂量 → [执行] 发首笔 + 起链。
 * 执行中逐笔置灰；下一笔剂量只在倒数期可改，进入 T−2min 提醒态即锁死。
 */
@Composable
fun ScheduledBolusTab(
    limits: BolusLimits,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    pendingRequest: ScheduledPresetRequest? = null,
    onPendingRequestConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val dataStore = LocalDataStore.current
    val config = remember { ScheduledBolusConfig.load(context) }
    // 危险开关：开 = 到点自动输注（免两次确认）；关 = 到点前需两次确认。
    // 链在启动时按当时开关固化，这里只用于编辑页提示文案，不回溯已 arm 的旧链。
    val autoSendEnabled = remember { PumppanPrefs.scheduledAutoSend(context) }
    val scope = rememberCoroutineScope()
    val clock = remember { DateTimeFormatter.ofPattern("HH:mm") }

    // 有效上限（机型档案 + 泵侧 Max Bolus 缓存）由 BolusV2Section 统一注入；
    // 本页不再单独 observe / 查询，三个入口共用同一来源。

    // ---- 表单状态（三行，第一行只有剂量） ----
    val doses = remember { mutableStateListOf("", "", "") }
    val intervals = remember { mutableStateListOf("", "") }
    val times = remember { mutableStateListOf("", "") }
    val reminderMinutes = remember { mutableStateListOf("", "") }
    val reminderTimes = remember { mutableStateListOf("", "") }
    val reminderEnabled = remember { mutableStateListOf(false, false) }
    var absoluteMode by rememberSaveable { mutableStateOf(false) }

    var confirming by remember { mutableStateOf(false) }
    var confirmPlan by remember { mutableStateOf<ScheduledPlan?>(null) }
    var issues by remember { mutableStateOf<List<PlanIssue>>(emptyList()) }
    var preflight by remember { mutableStateOf<ScheduledBolusSender.Preflight?>(null) }
    var askExtendedUnknown by remember { mutableStateOf(false) }
    var executing by remember { mutableStateOf(false) }
    var fatalText by remember { mutableStateOf<String?>(null) }
    /** 首笔等链路时的剩余秒数；null = 不在等待。 */
    var waitingLinkRemaining by remember { mutableStateOf<Int?>(null) }
    /** 执行入口代际：旧协程不得回写新一次点击的链。 */
    var executionToken by remember { mutableStateOf(0) }

    // ---- 预约槽 ----
    val presets = remember { mutableStateListOf<ScheduledPreset>() }
    LaunchedEffect(Unit) {
        presets.clear()
        presets += ScheduledPresetsStore.load(context, config.maxPresetCount)
    }
    var sheetSlot by remember { mutableStateOf<Int?>(null) }
    var pendingApply by remember { mutableStateOf<Int?>(null) }
    var toastText by remember { mutableStateOf<String?>(null) }

    /** 套用槽位：把整条链的首笔剂量与各后续笔间隔、剂量灌回表单，绝对时刻永不进模板。 */
    fun applyPreset(index: Int) {
        val preset = presets.getOrNull(index) ?: return
        doses[0] = if (preset.firstDoseMilliunits > 0L) uPlain(preset.firstDoseMilliunits) else ""
        doses[1] = ""
        doses[2] = ""
        intervals[0] = ""
        intervals[1] = ""
        preset.links.forEachIndexed { i, link ->
            if (i < 2) {
                doses[i + 1] = uPlain(link.doseMilliunits)
                intervals[i] = (link.delayAfterPreviousMs / 60_000L).toString()
            }
        }
        reminderEnabled[0] = false
        reminderEnabled[1] = false
        reminderMinutes[0] = ""
        reminderMinutes[1] = ""
        reminderTimes[0] = ""
        reminderTimes[1] = ""
        toastText = context.getString(R.string.scheduled_preset_applied, index + 1)
    }

    fun setReminderEnabled(index: Int, enabled: Boolean) {
        reminderEnabled[index] = enabled
        if (!enabled) {
            reminderMinutes[index] = ""
            reminderTimes[index] = ""
        }
        issues = emptyList()
    }

    fun switchMode(absolute: Boolean) {
        absoluteMode = absolute
        issues = emptyList()
    }

    // 预设页只负责跳转；槽位套用/管理仍由本页消费，避免在两个标签里复制表单状态。
    LaunchedEffect(pendingRequest, presets) {
        val request = pendingRequest ?: return@LaunchedEffect
        request.manageIndex?.let { sheetSlot = it }
        request.applyIndex?.let { index ->
            if (intervals[0].isNotBlank() || intervals[1].isNotBlank() || doses.any { it.isNotBlank() }) {
                fatalText = context.getString(R.string.scheduled_preset_overwrite_confirm)
                pendingApply = index
            } else {
                applyPreset(index)
            }
        }
        onPendingRequestConsumed()
    }

    /** 用当前表单生成整条链模板：首笔剂量 + 各后续笔（间隔、剂量）。 */
    fun currentPresetFromForm(): ScheduledPreset? {
        val first = parseDose(doses[0]) ?: return null
        val links = mutableListOf<ScheduledPresetLink>()
        for (i in 0 until 2) {
            val dose = parseDose(doses[i + 1])
            if (dose == null) {
                if (doses[i + 1].isNotBlank()) return null
                if (i == 0 && doses[2].isNotBlank()) return null // 中间空、第三行有值 → 不合法
                continue
            }
            val minutes = intervals[i].trim().toLongOrNull() ?: return null
            links += ScheduledPresetLink(minutes * 60_000L, dose)
        }
        return ScheduledPreset(first, links)
    }
    LaunchedEffect(toastText) {
        toastText?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            toastText = null
        }
    }

    // ---- 运行态轮询（10s 一拍太粗，界面 1s 刷新即可） ----
    var snapshot by remember { mutableStateOf(ScheduledBolusRuntime.currentSnapshot()) }
    // 锁定修改的边界是「T−2 分钟提醒」，需要每秒重算一次，不能只等状态对象变化。
    var uiNow by remember { mutableStateOf(System.currentTimeMillis()) }
    val running = snapshot != null && !snapshot!!.isTerminal

    // 待确认按钮定位：进入确认态时把按钮滚入视口并聚焦；键盘可见时收起底栏右键。
    val confirmFocus = remember { FocusRequester() }
    val confirmReveal = remember { BringIntoViewRequester() }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    // 表单与链共用同一份计划：切页 / 中止后回到本页不再看到空输入框。
    // 只在整张表单都空时才回填，避免覆盖用户正在输入的值。
    LaunchedEffect(snapshot) {
        if (doses.any { it.isNotBlank() }) return@LaunchedEffect
        val plan = ScheduledBolusRuntime.currentPlan() ?: return@LaunchedEffect
        doses[0] = uPlain(plan.firstDoseMilliunits)
        plan.resolvedLinks().take(2).forEachIndexed { i, link ->
            doses[i + 1] = uPlain(link.doseMilliunits)
            intervals[i] = (link.delayAfterPreviousMs / 60_000L).toString()
            reminderEnabled[i] = link.reminder != null
            if (link.reminder == null) {
                reminderMinutes[i] = ""
                reminderTimes[i] = ""
            }
            link.reminder?.offsetAfterStartMs?.let { reminderMinutes[i] = (it / 60_000L).toString() }
            link.reminder?.absoluteAtMillis?.let { reminderTimes[i] = clock.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }
        }
    }

    LaunchedEffect(running) {
        while (true) {
            ScheduledBolusRuntime.tick(context)
            uiNow = System.currentTimeMillis()
            snapshot = ScheduledBolusRuntime.currentSnapshot()
            delay(1_000L)
        }
    }

    // 仅在进入/离开确认态那一帧定位一次，不绑每秒轮询，避免打断手动滚动。
    LaunchedEffect(snapshot?.state) {
        val state = snapshot?.state ?: return@LaunchedEffect
        if (state == ScheduledBolusChain.State.ALERTING || state == ScheduledBolusChain.State.WARNING) {
            scope.launch { confirmReveal.bringIntoView() }
            runCatching { confirmFocus.requestFocus() }
        }
    }

    fun buildPlan(now: Long, firstAtMillis: Long = now): ScheduledPlan? {
        val firstDose = parseDose(doses[0]) ?: return null
        val links = mutableListOf<ScheduledBolusChain.Link>()
        for (i in 0 until 2) {
            val dose = parseDose(doses[i + 1])
            if (dose == null) {
                if (doses[i + 1].isNotBlank()) return null
                if (i == 0 && doses[2].isNotBlank()) return null // 中间空、第三行有值 → 不合法
                continue
            }
            val reminder = if (!reminderEnabled[i]) {
                null
            } else if (absoluteMode) {
                val raw = reminderTimes[i].trim()
                if (raw.isBlank()) return null
                else {
                    val at = parseClock(raw, now) ?: return null
                    ScheduledBolusChain.Reminder(absoluteAtMillis = at)
                }
            } else {
                val raw = reminderMinutes[i].trim()
                if (raw.isBlank()) return null
                else {
                    val minutes = raw.toLongOrNull() ?: return null
                    ScheduledBolusChain.Reminder(offsetAfterStartMs = minutes * 60_000L)
                }
            }
            if (absoluteMode) {
                val at = parseClock(times[i], now) ?: return null
                links += ScheduledBolusChain.Link(
                    doseMilliunits = dose,
                    delayAfterPreviousMs = 0L,
                    absoluteAtMillis = at,
                    reminder = reminder,
                )
            } else {
                val minutes = intervals[i].trim().toLongOrNull() ?: return null
                links += ScheduledBolusChain.Link(
                    doseMilliunits = dose,
                    delayAfterPreviousMs = minutes * 60_000L,
                    reminder = reminder,
                )
            }
        }
        return ScheduledPlan(firstAtMillis = firstAtMillis, firstDoseMilliunits = firstDose, links = links)
    }

    fun goNext() {
        val now = System.currentTimeMillis()
        val plan = buildPlan(now)
        if (plan == null) {
            fatalText = context.getString(R.string.scheduled_ui_incomplete)
            return
        }
        val found = plan.validate(config, limits, now)
        if (found.isNotEmpty()) {
            issues = found
            return
        }
        issues = emptyList()
        confirmPlan = plan
        confirming = true
    }

    /**
     * 第三阶段「应用」：只改尚未锁定的后续笔，先校验、通过才更新内存链。
     * 不通过时保留原链，输入框留给用户继续改。
     */
    fun applyEditedPlan() {
        val base = ScheduledBolusRuntime.currentPlan() ?: return
        val now = System.currentTimeMillis()
        val draft = buildPlan(now, base.firstAtMillis)
        if (draft == null) {
            fatalText = context.getString(R.string.scheduled_ui_incomplete)
            return
        }
        val found = ScheduledBolusRuntime.applyPendingPlan(context, draft, now)
        snapshot = ScheduledBolusRuntime.currentSnapshot()
        if (found.isNotEmpty()) {
            issues = found
            return
        }
        issues = emptyList()
        toastText = context.getString(R.string.scheduled_ui_applied)
    }

    fun startExecution(extendedUnknownAccepted: Boolean) {
        val plan = confirmPlan ?: return
        val clickAt = System.currentTimeMillis()
        val refreshed = plan.copy(firstAtMillis = clickAt)
        val found = refreshed.validate(config, limits, clickAt)
        if (found.isNotEmpty()) {
            issues = found
            confirming = false
            return
        }

        // 点击即生成「本次唯一」的内存链：先进入 IDLE，后续等待/发送/判定全部读这条链。
        // 点击前界面上的时间只作参考，不参与任何判定。
        val token = ++executionToken
        executing = true
        waitingLinkRemaining = null
        fatalText = null
        scope.launch {
            var handedOff = false
            fun abortFirst(reason: ScheduledBolusChain.AbortReason, messageRes: Int? = null) {
                if (token != executionToken) return
                if (messageRes != null) fatalText = context.getString(messageRes)
                ScheduledBolusRuntime.cancel(context, reason)
                snapshot = ScheduledBolusRuntime.currentSnapshot()
                waitingLinkRemaining = null
                executing = false
            }

            try {
                val armIssues = ScheduledBolusRuntime.arm(context, refreshed, clickAt)
                if (armIssues.isNotEmpty()) {
                    issues = armIssues
                    confirming = false
                    executing = false
                    return@launch
                }
                snapshot = ScheduledBolusRuntime.currentSnapshot()

                val waitConfig = ScheduledBolusConfig.load(context)
                val deadline = clickAt + waitConfig.firstSendLinkWaitMs
                waitingLinkRemaining =
                    ((deadline - System.currentTimeMillis()) / 1_000L).coerceAtLeast(0L).toInt()

                // 首笔最多等 1 分钟链路；后续第 2/3 笔不走这里，到点后由 reconnectGraceMs（默认 3 分钟）兜底。
                while (true) {
                    if (token != executionToken) return@launch
                    val pf = ScheduledBolusSender.preflight(context, dataStore, sendPumpCommands)
                    preflight = pf

                    // 安全阀优先：计划外大剂量 / 延展大剂量一律立即判负，不继续等。
                    if (pf.foreignBolus) {
                        abortFirst(
                            ScheduledBolusChain.AbortReason.FOREIGN_BOLUS,
                            R.string.scheduled_preflight_foreign,
                        )
                        return@launch
                    }
                    if (pf.extendedActive) {
                        abortFirst(
                            ScheduledBolusChain.AbortReason.PREFLIGHT_FAILED,
                            R.string.scheduled_preflight_extended,
                        )
                        return@launch
                    }
                    if (pf.extendedUnknown && !extendedUnknownAccepted) {
                        ScheduledBolusRuntime.cancel(
                            context,
                            ScheduledBolusChain.AbortReason.PREFLIGHT_FAILED,
                        )
                        snapshot = ScheduledBolusRuntime.currentSnapshot()
                        waitingLinkRemaining = null
                        executing = false
                        askExtendedUnknown = true
                        return@launch
                    }
                    if (pf.linkFresh) break

                    val leftMs = deadline - System.currentTimeMillis()
                    if (leftMs <= 0L) {
                        abortFirst(
                            ScheduledBolusChain.AbortReason.PREFLIGHT_TIMEOUT,
                            R.string.scheduled_abort_preflight_timeout,
                        )
                        return@launch
                    }
                    waitingLinkRemaining = ((leftMs + 999L) / 1_000L).toInt()
                    delay(minOf(waitConfig.linkWaitPollMs, leftMs))
                }
                waitingLinkRemaining = null

                // 等待期间若用户改了首笔剂量，以链里的当前计划为准，避免发旧剂量。
                val dose = ScheduledBolusRuntime.currentPlan()?.firstDoseMilliunits
                    ?: refreshed.firstDoseMilliunits
                when (val result = ScheduledBolusSender.sendBolus(
                    context, dataStore, sendPumpCommands, sendMessage, dose,
                )) {
                    is ScheduledBolusSender.SendResult.Failed ->
                        fatalText = context.getString(result.reasonRes)

                    is ScheduledBolusSender.SendResult.Sent -> {
                        handedOff = true
                        // 发送器已在交出 -98 后认领首笔；这里只刷新界面，不重复推进。
                        confirming = false
                        executing = false
                        snapshot = ScheduledBolusRuntime.currentSnapshot()
                        toastText = context.getString(R.string.scheduled_exec_started)
                    }
                }
                if (fatalText != null) {
                    ScheduledBolusRuntime.cancel(
                        context,
                        ScheduledBolusChain.AbortReason.SEND_FAILED,
                    )
                    snapshot = ScheduledBolusRuntime.currentSnapshot()
                    executing = false
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // 页面销毁导致协程取消：IDLE 内存链不能留在后台无主等待。
                if (!handedOff && token == executionToken) {
                    ScheduledBolusRuntime.cancel(
                        context,
                        ScheduledBolusChain.AbortReason.PREFLIGHT_FAILED,
                    )
                }
                throw cancelled
            } finally {
                if (token == executionToken) {
                    waitingLinkRemaining = null
                    executing = false
                }
            }
        }
    }

    // 到点发送统一由 ScheduledBolusRuntime 的进程级发送器执行（Application 注册），
    // UI 只负责确认 / 取消，不再自己判断到点或调用 sendBolus。

    /** 底栏「清除」：一键清空表单与校验/确认残留，不动已保存的预设。 */
    fun clearForm() {
        for (i in doses.indices) doses[i] = ""
        for (i in intervals.indices) intervals[i] = ""
        for (i in times.indices) times[i] = ""
        for (i in reminderEnabled.indices) reminderEnabled[i] = false
        for (i in reminderMinutes.indices) reminderMinutes[i] = ""
        for (i in reminderTimes.indices) reminderTimes[i] = ""
        confirming = false
        confirmPlan = null
        issues = emptyList()
        preflight = null
        fatalText = null
        pendingApply = null
        askExtendedUnknown = false
        waitingLinkRemaining = null
        toastText = null
    }

    /** 底栏「＋」：把当前表单整条链存为一条新预设。 */
    fun addPresetFromForm() {
        if (presets.size >= config.maxPresetCount) {
            toastText = context.getString(R.string.scheduled_preset_full, config.maxPresetCount)
            return
        }
        val preset = currentPresetFromForm()
        if (preset == null) {
            toastText = context.getString(R.string.scheduled_preset_need_values)
            return
        }
        ScheduledPresetsStore.append(context, preset)
        reloadPresets(presets, context, config)
        toastText = context.getString(R.string.bolus_v2_preset_added)
    }

    /** 执行中取消：先让入口代际失效，再终止内存链，避免旧协程在取消后继续发首笔。 */
    fun cancelActiveRun() {
        executionToken++
        executing = false
        waitingLinkRemaining = null
        askExtendedUnknown = false
        ScheduledBolusRuntime.cancel(context)
        snapshot = ScheduledBolusRuntime.currentSnapshot()
    }

    val terminalNow = snapshot?.isTerminal == true
    val activeNow = snapshot != null && !terminalNow
    val confirmNow = confirming && confirmPlan != null

    // 第三阶段：只有草稿与运行时里的链存在差异时才允许「应用」。
    // 比对从当前尚未锁定的笔开始，已执行的首笔/前几笔不参与。
    val applyEnabled = run {
        val snap = snapshot
        if (snap == null || snap.isTerminal || confirming || executing) return@run false
        val base = ScheduledBolusRuntime.currentPlan() ?: return@run false
        val draft = buildPlan(uiNow, base.firstAtMillis) ?: return@run true
        if (draft.firstDoseMilliunits != base.firstDoseMilliunits) return@run true
        (snap.index until base.links.size).any { index ->
            draft.links.getOrNull(index) != base.links[index]
        }
    }

    // 内容区可滚动，操作栏固定在底部（与「大剂量」页同一套底栏样式）。
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
        item {
            LastBolusReminder(
                modifier = Modifier.padding(top = 8.dp),
                onOpenHelp = {
                    BolusHelpLauncher.open(context, BolusHelpLauncher.SECTION_SCHEDULED)
                },
            )
        }
        item {
            Text(
                text = stringResource(
                    if (autoSendEnabled) R.string.scheduled_tab_hint_auto
                    else R.string.scheduled_tab_hint,
                ),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // ---- 模式互锁（执行中锁死，避免表单语义与已 arm 的链分叉） ----
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !absoluteMode,
                    onClick = { switchMode(false) },
                    enabled = snapshot == null,
                    label = { Text(stringResource(R.string.scheduled_mode_relative)) },
                )
                FilterChip(
                    selected = absoluteMode,
                    onClick = { switchMode(true) },
                    enabled = snapshot == null,
                    label = { Text(stringResource(R.string.scheduled_mode_absolute)) },
                )
            }
        }

        // ---- 三笔输入：未开始时全可改；首笔开始后首行灰化，后两笔在倒数期仍可改 ----
        if (!confirming) {
            val snap = snapshot
            val hints = snap?.let { dueHints(it) } ?: emptyList()
            val clockText: (Long) -> String = { at ->
                Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(clock)
            }
            val firstLocked = snap != null
            // 链定稿后只允许改「链里真实存在的笔」：2 笔链的第 3 个空槽必须灰掉，
            // 不能因为界面固定画 3 行就把它当成可编辑的预约（真机复现）。
            val planNow = ScheduledBolusRuntime.currentPlan()
            val linkCount = planNow?.links?.size ?: 0
            fun rowEditable(linkIndex: Int): Boolean {
                if (snap == null) return true
                if (linkIndex < snap.index) return false
                if (linkIndex >= linkCount) return false
                val rowDue = hints.getOrNull(linkIndex) ?: return false
                // 用户口径：进入 T−2 分钟倒计时即锁定修改。
                return uiNow + config.advanceNoticeMs < rowDue
            }

            // 第三阶段起，输入框只改草稿；点「应用」才一次性校验并落链。
            // 这样非法值不会像以前那样一边打字一边写进运行时，也无从绕过 5 分钟下限。

            /** 行首提示：计划 / 预计 / 已开始 / 输注中 / 已执行。 */
            fun linkHint(linkIndex: Int): String? {
                if (snap == null) return null
                if (linkIndex >= linkCount) return context.getString(R.string.scheduled_row_unused)
                if (linkIndex < snap.index) return context.getString(R.string.scheduled_row_done)
                if (linkIndex == snap.index && snap.state == ScheduledBolusChain.State.ACTIVE) {
                    return context.getString(R.string.scheduled_row_running)
                }
                // 链已终止（完成 / 中止）：没发出去的笔不能再写「预计 HH:mm」，
                // 否则中止后看起来还像会发（真机 23:30 复现）。
                if (snap.isTerminal) return context.getString(R.string.scheduled_row_not_sent)
                val at = hints.getOrNull(linkIndex) ?: return null
                return context.getString(R.string.scheduled_row_due_at, clockText(at))
            }

            // 首笔的「已开始」时刻优先取内存链里的值；只靠 ledger 会退回 anchorAtMillis
            //（它已被后一笔推进，显示成错误时间）。
            BolusLedger.version.value
            val firstStartedAt = snap?.firstStartedAtMillis
                ?: snap?.knownBolusIds?.firstOrNull()?.let { BolusLedger.entry(it)?.startedAtMillis }
            val firstHint: String? = when {
                snap == null -> null
                // 首笔等待链路期间不能显示「预计 点击时刻」，那只是参考值。
                snap.state == ScheduledBolusChain.State.IDLE && waitingLinkRemaining != null ->
                    context.getString(R.string.scheduled_row_waiting_first)
                snap.state == ScheduledBolusChain.State.IDLE ->
                    context.getString(R.string.scheduled_row_planned_at, clockText(snap.dueAtMillis))
                else -> context.getString(
                    R.string.scheduled_row_started_at,
                    clockText(firstStartedAt ?: snap.firstSentAtMillis ?: snap.anchorAtMillis),
                )
            }

            item {
                PointRow(
                    index = 0,
                    dose = doses[0],
                    onDose = { doses[0] = it },
                    doseError = scheduledDoseError(doses[0], 1, limits),
                    timeLabel = null,
                    hint = firstHint,
                    enabled = !firstLocked,
                )
            }
            item {
                val linkIndex = 0
                PointRow(
                    index = 1,
                    dose = doses[1],
                    onDose = {
                        doses[1] = it
                        issues = emptyList()
                    },
                    doseError = scheduledDoseError(doses[1], 2, limits),
                    interval = if (absoluteMode) null else intervals[0],
                    onInterval = {
                        intervals[0] = it
                        issues = emptyList()
                    },
                    time = if (absoluteMode) times[0] else null,
                    onTime = {
                        times[0] = it
                        issues = emptyList()
                    },
                    reminderEnabled = reminderEnabled[0],
                    onReminderEnabledChange = { setReminderEnabled(0, it) },
                    reminderInterval = if (!absoluteMode) reminderMinutes[0] else null,
                    onReminderInterval = {
                        reminderMinutes[0] = it
                        issues = emptyList()
                    },
                    reminderTime = if (absoluteMode) reminderTimes[0] else null,
                    onReminderTime = {
                        reminderTimes[0] = it
                        issues = emptyList()
                    },
                    hint = linkHint(linkIndex),
                    enabled = rowEditable(linkIndex),
                )
            }
            item {
                val linkIndex = 1
                PointRow(
                    index = 2,
                    dose = doses[2],
                    onDose = {
                        doses[2] = it
                        issues = emptyList()
                    },
                    doseError = scheduledDoseError(doses[2], 3, limits),
                    interval = if (absoluteMode) null else intervals[1],
                    onInterval = {
                        intervals[1] = it
                        issues = emptyList()
                    },
                    time = if (absoluteMode) times[1] else null,
                    onTime = {
                        times[1] = it
                        issues = emptyList()
                    },
                    reminderEnabled = reminderEnabled[1],
                    onReminderEnabledChange = { setReminderEnabled(1, it) },
                    reminderInterval = if (!absoluteMode) reminderMinutes[1] else null,
                    onReminderInterval = {
                        reminderMinutes[1] = it
                        issues = emptyList()
                    },
                    reminderTime = if (absoluteMode) reminderTimes[1] else null,
                    onReminderTime = {
                        reminderTimes[1] = it
                        issues = emptyList()
                    },
                    hint = linkHint(linkIndex),
                    enabled = rowEditable(linkIndex),
                )
            }
            if (issues.isNotEmpty()) {
                item { IssueList(issues, limits) }
            }
        }

        // ---- 确认页 ----
        if (confirming && confirmPlan != null) {
            item {
                val plan = confirmPlan!!
                Text(stringResource(R.string.scheduled_confirm_title), style = MaterialTheme.typography.titleSmall)
                plan.timeline().forEachIndexed { index, point ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(
                            text = stringResource(
                                R.string.scheduled_point_index,
                                index + 1,
                            ),
                            maxLines = 1,
                            modifier = Modifier.weight(0.22f),
                        )
                        Text(
                            text = if (point.linkIndex < 0) "—" else intervalText(point.intervalFromPreviousMs),
                            maxLines = 1,
                            modifier = Modifier.weight(0.26f),
                        )
                        Text(
                            text = Instant.ofEpochMilli(point.atMillis).atZone(ZoneId.systemDefault())
                                .format(clock),
                            maxLines = 1,
                            modifier = Modifier.weight(0.27f),
                        )
                        Text(
                            uText(point.doseMilliunits) + " U",
                            maxLines = 1,
                            modifier = Modifier.weight(0.25f),
                        )
                    }
                }
                waitingLinkRemaining?.let { seconds ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.scheduled_waiting_link, seconds),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // ---- 执行态 ----
        if (snapshot != null) {
            item {
                val snapNow = snapshot!!
                val planNow = ScheduledBolusRuntime.currentPlan()
                val total = snapNow.runs.size + 1
                // 「已发出」而非「终态确认」：第二笔实际已输注时，终态回执可能还没回来，
                // 只数 terminalStatusId 会把 2 笔显示成 1 笔（真机 22:12 已复现）。
                val firstSent = snapNow.knownBolusIds.isNotEmpty() ||
                    snapNow.state == ScheduledBolusChain.State.SENDING ||
                    snapNow.state == ScheduledBolusChain.State.ACTIVE ||
                    snapNow.index >= 1
                val sentCount = (if (firstSent) 1 else 0) + snapNow.runs.count { it.bolusId != null }

                // 重组信号：流水收到新回执时刷新证据（只读，不回写流水）。
                BolusLedger.version.value
                // 首笔的泵侧回执在流水里（链只记 bolusId），按 bolusId 对账。
                val firstEntry = snapNow.knownBolusIds.firstOrNull()?.let { BolusLedger.entry(it) }
                val firstEvidence = firstEntry?.deliveryEvidence()
                    ?: bolusDeliveryEvidence(null, null, firstSent)
                val firstDone = firstEvidence != BolusDeliveryEvidence.NONE

                // 醒目状态卡：状态 + 进度 +（中止时）原因
                Surface(
                    color = when (snapNow.state) {
                        ScheduledBolusChain.State.CHAIN_ABORTED -> MaterialTheme.colorScheme.errorContainer
                        ScheduledBolusChain.State.DONE -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = stringResource(
                                R.string.scheduled_run_progress,
                                stateLabel(snapNow.state),
                                sentCount,
                                total,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (snapNow.state == ScheduledBolusChain.State.CHAIN_ABORTED) {
                            snapNow.abortReason?.let { reason ->
                                Spacer(Modifier.height(2.dp))
                                Text(abortLabel(reason), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                val dueList = dueHints(snapNow)
                fun clockOf(ms: Long): String =
                    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(clock)

                // 首笔也在执行态里露出来（以前只列第 2/3 笔，首笔打完看不见状态）。
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        text = if (firstDone) "✓" else "○",
                        modifier = Modifier.width(18.dp),
                        color = if (firstDone) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                    )
                    Text("1.", modifier = Modifier.weight(0.1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = uText(planNow?.firstDoseMilliunits ?: 0L) + " U",
                        modifier = Modifier.weight(0.4f),
                        color = if (firstDone) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when (firstEvidence) {
                            BolusDeliveryEvidence.DELIVERED ->
                                (firstEntry?.startedAtForRowMillis ?: snapNow.firstStartedAtMillis)
                                    ?.let { context.getString(R.string.scheduled_row_done_at, clockOf(it)) }
                                    ?: context.getString(R.string.scheduled_row_done)
                            BolusDeliveryEvidence.DELIVERING -> context.getString(R.string.scheduled_row_running)
                            BolusDeliveryEvidence.FAILED -> context.getString(R.string.scheduled_row_failed)
                            BolusDeliveryEvidence.SENT -> context.getString(
                                R.string.scheduled_row_sent_at,
                                // 已发出：优先内存链里的首笔发出时刻；
                                // 再退回流水 / anchor。不能只用 anchor：它会被后一笔推进。
                                clockOf(
                                    snapNow.firstSentAtMillis
                                        ?: firstEntry?.startedAtMillis
                                        ?: snapNow.anchorAtMillis,
                                ),
                            )
                            BolusDeliveryEvidence.NONE ->
                                if (snapNow.state == ScheduledBolusChain.State.IDLE) context.getString(
                                    R.string.scheduled_row_planned_at,
                                    clockOf(snapNow.dueAtMillis),
                                ) else context.getString(
                                    R.string.scheduled_row_due_at,
                                    clockOf(snapNow.dueAtMillis),
                                )
                        },
                        color = if (firstDone) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
                snapNow.runs.forEachIndexed { index, run ->
                    // 唯一口径：已发出 ≠ 已输注；只有泵回执 COMPLETE 才允许显示「已输注」。
                    val runEntry = run.bolusId?.let { BolusLedger.entry(it) }
                    val evidence = runEntry?.deliveryEvidence()
                        ?: bolusDeliveryEvidence(null, run.terminalStatusId, run.bolusId != null)
                    val done = evidence != BolusDeliveryEvidence.NONE
                    val atMillis = run.startedAtMillis ?: dueList.getOrNull(index)
                    val atText = atMillis?.let { clockOf(it) }
                    val startedAt = run.startedAtMillis ?: runEntry?.startedAtForRowMillis
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(
                            text = if (done) "✓" else "○",
                            modifier = Modifier.width(18.dp),
                            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary,
                        )
                        Text("${index + 2}.", modifier = Modifier.weight(0.1f),
                            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = "${uText(run.link.doseMilliunits)} U",
                            modifier = Modifier.weight(0.4f),
                            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (done) FontWeight.Normal else FontWeight.SemiBold,
                        )
                        Text(
                            text = when {
                                evidence == BolusDeliveryEvidence.DELIVERED ->
                                    startedAt?.let {
                                        context.getString(R.string.scheduled_row_done_at, clockOf(it))
                                    } ?: stringResource(R.string.scheduled_row_done)
                                evidence == BolusDeliveryEvidence.FAILED ->
                                    stringResource(R.string.scheduled_row_failed)
                                evidence == BolusDeliveryEvidence.DELIVERING ->
                                    stringResource(R.string.scheduled_row_running)
                                evidence == BolusDeliveryEvidence.SENT ->
                                    atText?.let { context.getString(R.string.scheduled_row_sent_at, it) }
                                        ?: stringResource(R.string.scheduled_row_running)
                                // 链已终止且这一笔没发出：写「未发出」，不要留着「预计 HH:mm」。
                                snapNow.isTerminal -> stringResource(R.string.scheduled_row_not_sent)
                                atText != null -> context.getString(R.string.scheduled_row_due_at, atText)
                                else -> stringResource(R.string.scheduled_row_pending)
                            },
                            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (!snapNow.isTerminal) {
                    Text(stringResource(R.string.scheduled_cancel_hint), fontSize = 12.sp)
                    // 到点前的提醒态（自动 / 确认）以及已确认待发、发送中，都把血糖趋势摆在界面上。
                    if (snapNow.state == ScheduledBolusChain.State.NOTIFIED ||
                        snapNow.state == ScheduledBolusChain.State.ALERTING ||
                        snapNow.state == ScheduledBolusChain.State.WARNING ||
                        snapNow.state == ScheduledBolusChain.State.ARMED ||
                        snapNow.state == ScheduledBolusChain.State.SENDING
                    ) {
                        val cgmValue = dataStore.cgmReading.value
                        val cgmAtMs = dataStore.cgmReadingAt.value ?: 0L
                        val arrow = dataStore.cgmDeltaArrow.value.orEmpty()
                        val unit = dataStore.glucoseUnitPreference.value ?: GlucoseUnit.MGDL
                        val stale = cgmValue == null || cgmAtMs == 0L ||
                            System.currentTimeMillis() - cgmAtMs > 15 * 60_000L
                        val readingText = when {
                            stale -> context.getString(R.string.scheduled_cgm_none)
                            unit == GlucoseUnit.MMOL -> String.format(
                                "%.1f mmol/L %s",
                                cgmValue!! * GlucoseConverter.MGDL_TO_MMOL_FACTOR,
                                arrow,
                            )
                            else -> String.format("%d mg/dL %s", cgmValue!!, arrow)
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(
                                    text = stringResource(
                                        if (snapNow.state == ScheduledBolusChain.State.ALERTING ||
                                            snapNow.state == ScheduledBolusChain.State.WARNING
                                        ) R.string.scheduled_cgm_check_title
                                        else R.string.scheduled_cgm_check_title_auto
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = context.getString(R.string.scheduled_cgm_current, readingText),
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }

                    // 自动路径 / 已确认待发：只展示「到点会自动执行」，不提供发送按钮。
                    when (snapNow.state) {
                        ScheduledBolusChain.State.NOTIFIED -> Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(
                                    text = context.getString(
                                        R.string.scheduled_auto_countdown,
                                        clockOf(snapNow.dueAtMillis),
                                        uText(snapNow.currentDoseMilliunits),
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.scheduled_auto_locked),
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        ScheduledBolusChain.State.ARMED -> Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(
                                    text = context.getString(
                                        R.string.scheduled_armed_at,
                                        clockOf(snapNow.dueAtMillis),
                                        uText(snapNow.currentDoseMilliunits),
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.scheduled_auto_locked),
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        ScheduledBolusChain.State.SENDING -> Text(
                            text = context.getString(
                                R.string.scheduled_sending_now,
                                uText(snapNow.currentDoseMilliunits),
                            ),
                            fontSize = 12.sp,
                        )

                        else -> Unit
                    }
                } else {
                    // 终止后由固定底栏提供唯一出口「完成」，这里不再重复放按钮。
                }
            }
        }

        // 待确认按钮独立成项：从通知/别处进入确认态时，直接滚入视口并聚焦，不用滑动找。
        snapshot?.let { snapNow ->
            when (snapNow.state) {
                ScheduledBolusChain.State.ALERTING -> item {
                    Button(
                        onClick = { ScheduledBolusRuntime.confirm(context) },
                        modifier = Modifier
                            .bringIntoViewRequester(confirmReveal)
                            .focusRequester(confirmFocus),
                    ) { Text(stringResource(R.string.scheduled_confirm_once)) }
                }
                ScheduledBolusChain.State.WARNING -> item {
                    Button(
                        onClick = { ScheduledBolusRuntime.secondConfirm(context) },
                        modifier = Modifier
                            .bringIntoViewRequester(confirmReveal)
                            .focusRequester(confirmFocus),
                    ) { Text(stringResource(R.string.scheduled_confirm_twice)) }
                }
                else -> Unit
            }
        }
        }

        // ---- 固定操作栏：编辑 [取消 / ＋ / 下一步]；确认 [取消 / ＋ / 执行]；执行后 [取消 / ＋ / 应用] ----
        BolusBottomBar {
            when {
                terminalNow -> Button(
                    onClick = {
                        ScheduledBolusRuntime.dismiss(context)
                        issues = emptyList()
                        fatalText = null
                        snapshot = ScheduledBolusRuntime.currentSnapshot()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.scheduled_ui_dismiss))
                }

                else -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            when {
                                executing -> cancelActiveRun()
                                activeNow -> cancelActiveRun()
                                confirmNow -> {
                                    // 第二阶段左键是「上一步」：退回输入页继续改，不取消预约。
                                    confirming = false
                                    confirmPlan = null
                                    issues = emptyList()
                                }
                                else -> clearForm()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(
                                when {
                                    executing -> R.string.scheduled_ui_cancel
                                    activeNow -> R.string.scheduled_ui_cancel
                                    confirmNow -> R.string.scheduled_ui_back
                                    else -> R.string.scheduled_ui_cancel_short
                                },
                            ),
                        )
                    }
                    if (!absoluteMode) {
                        OutlinedButton(
                            onClick = { addPresetFromForm() },
                            enabled = !executing,
                            modifier = Modifier.semantics {
                                contentDescription = context.getString(R.string.scheduled_preset_add_action)
                            },
                        ) {
                            Text("+", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    if (!imeVisible) {
                        Button(
                            onClick = {
                                when {
                                    confirmNow -> startExecution(false)
                                    activeNow -> applyEditedPlan()
                                    else -> goNext()
                                }
                            },
                            enabled = when {
                                confirmNow -> !executing
                                activeNow -> applyEnabled
                                else -> !executing
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(
                                    when {
                                        confirmNow -> R.string.scheduled_run
                                        activeNow -> R.string.scheduled_apply
                                        else -> R.string.scheduled_next
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    // 交互弹层与提示
    val slot = sheetSlot
    if (slot != null) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { sheetSlot = null },
            sheetState = sheetState,
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.scheduled_slot_manage))
                if (slot >= 0) {
                    TextButton(onClick = {
                        val preset = currentPresetFromForm()
                        if (preset == null) {
                            toastText = context.getString(R.string.scheduled_preset_need_values)
                            return@TextButton
                        }
                        ScheduledPresetsStore.upsert(context, slot, preset)
                        reloadPresets(presets, context, config)
                        sheetSlot = null
                    }) { Text(stringResource(R.string.scheduled_slot_overwrite)) }
                    TextButton(onClick = {
                        ScheduledPresetsStore.remove(context, slot)
                        reloadPresets(presets, context, config)
                        sheetSlot = null
                    }) { Text(stringResource(R.string.scheduled_slot_delete)) }
                }
                TextButton(onClick = {
                    val preset = currentPresetFromForm()
                    if (preset == null) {
                        toastText = context.getString(R.string.scheduled_preset_need_values)
                        return@TextButton
                    }
                    ScheduledPresetsStore.append(context, preset)
                    reloadPresets(presets, context, config)
                    sheetSlot = null
                }) { Text(stringResource(R.string.scheduled_slot_save_new)) }
                TextButton(onClick = { sheetSlot = null }) { Text(stringResource(R.string.scheduled_slot_cancel)) }
            }
        }
    }

    if (fatalText != null) {
        val pending = pendingApply
        AlertDialog(
            onDismissRequest = { fatalText = null; pendingApply = null },
            confirmButton = {
                TextButton(onClick = {
                    if (pending != null) {
                        applyPreset(pending)
                    }
                    fatalText = null
                    pendingApply = null
                }) { Text(stringResource(R.string.app_ok)) }
            },
            dismissButton = if (pending != null) {
                { TextButton(onClick = { fatalText = null; pendingApply = null }) { Text(stringResource(R.string.app_cancel)) } }
            } else null,
            text = { Text(fatalText!!) },
        )
    }

    if (askExtendedUnknown) {
        AlertDialog(
            onDismissRequest = { askExtendedUnknown = false },
            title = { Text(stringResource(R.string.scheduled_extended_unknown_title)) },
            text = { Text(stringResource(R.string.scheduled_extended_unknown_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askExtendedUnknown = false
                    startExecution(true)
                }) { Text(stringResource(R.string.scheduled_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { askExtendedUnknown = false }) {
                    Text(stringResource(R.string.scheduled_abort))
                }
            },
        )
    }
}

@Composable
private fun PointRow(
    index: Int,
    dose: String,
    onDose: (String) -> Unit,
    doseError: String? = null,
    interval: String? = null,
    onInterval: ((String) -> Unit)? = null,
    time: String? = null,
    onTime: ((String) -> Unit)? = null,
    reminderEnabled: Boolean = false,
    onReminderEnabledChange: ((Boolean) -> Unit)? = null,
    reminderInterval: String? = null,
    onReminderInterval: ((String) -> Unit)? = null,
    reminderTime: String? = null,
    onReminderTime: ((String) -> Unit)? = null,
    timeLabel: String? = null,
    /** 行首的状态提示（计划 / 预计 / 已开始 / 输注中）；为空即不显示。 */
    hint: String? = null,
    enabled: Boolean = true,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.scheduled_ui_point_n, index + 1),
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hint != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = hint,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        doseError?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = dose,
                onValueChange = { onDose(it.filter { c -> c.isDigit() || c == '.' }.take(6)) },
                label = { Text(stringResource(R.string.scheduled_ui_dose_u)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                enabled = enabled,
                isError = doseError != null,
                modifier = Modifier.weight(1f),
            )
            if (interval != null && onInterval != null) {
                OutlinedTextField(
                    value = interval,
                    onValueChange = { onInterval(it.filter { c -> c.isDigit() }.take(4)) },
                    label = { Text(stringResource(R.string.scheduled_field_interval)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    enabled = enabled,
                    // 左宽右窄：间隔文本长（Gap from previous），剂量框只需要放下 “x.x U”。
                    modifier = Modifier.weight(1.6f),
                )
            }
            if (time != null && onTime != null) {
                OutlinedTextField(
                    value = time,
                    onValueChange = { onTime(normalizeClockInput(it)) },
                    label = { Text(stringResource(R.string.scheduled_field_time)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier.weight(1.6f),
                )
            }
        }
        if ((reminderInterval != null && onReminderInterval != null) ||
            (reminderTime != null && onReminderTime != null)
        ) {
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = reminderEnabled,
                    onCheckedChange = onReminderEnabledChange,
                    enabled = enabled,
                )
                Text(
                    text = stringResource(R.string.scheduled_reminder_title),
                    fontSize = 12.sp,
                )
                if (reminderEnabled) {
                    if (reminderInterval != null && onReminderInterval != null) {
                        OutlinedTextField(
                            value = reminderInterval,
                            onValueChange = { onReminderInterval(it.filter { c -> c.isDigit() }.take(3)) },
                            label = { Text(stringResource(R.string.scheduled_field_reminder_interval)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = enabled,
                            modifier = Modifier.weight(1.6f),
                        )
                    }
                    if (reminderTime != null && onReminderTime != null) {
                        OutlinedTextField(
                            value = reminderTime,
                            onValueChange = { onReminderTime(normalizeClockInput(it)) },
                            label = { Text(stringResource(R.string.scheduled_field_reminder_time)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = enabled,
                            modifier = Modifier.weight(1.6f),
                        )
                    }
                }
            }
        }
    }
}

private fun uPlain(milliunits: Long): String =
    if (milliunits % 1000L == 0L) (milliunits / 1000L).toString()
    else String.format(java.util.Locale.US, "%.2f", milliunits / 1000.0)

@Composable
private fun IssueList(issues: List<PlanIssue>, limits: BolusLimits) {
    Column {
        issues.forEach { issue ->
            Text(
                text = issueText(issue, limits),
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
            )
        }
    }
}

private fun reloadPresets(
    into: MutableList<ScheduledPreset>,
    context: android.content.Context,
    config: ScheduledBolusConfig,
) {
    into.clear()
    into += ScheduledPresetsStore.load(context, config.maxPresetCount)
}

private fun parseDose(text: String): Long? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 1000).toLong() }

@Composable
private fun scheduledDoseError(text: String, step: Int, limits: BolusLimits): String? {
    val milliunits = parseDose(text) ?: return null
    if (milliunits > Int.MAX_VALUE.toLong()) {
        return stringResource(R.string.scheduled_issue_dose_range, step)
    }
    val check = BolusDoseRules.check(milliunits.toInt(), BolusDoseSegment.TOTAL, limits)
    if (check.isValid) return null
    return when (check.issue) {
        BolusDoseIssue.BELOW_MINIMUM, BolusDoseIssue.NEGATIVE ->
            stringResource(R.string.scheduled_issue_dose_below_min, step)
        BolusDoseIssue.ABOVE_MAXIMUM ->
            stringResource(R.string.scheduled_issue_dose_range, step)
        BolusDoseIssue.NOT_ALIGNED ->
            stringResource(R.string.scheduled_issue_dose_step, step, uText(limits.bolusIncrementMilliunits.toLong()))
        null -> null
    }
}

/** 把 4 位 `hhmm` 或 `HH:mm` 落到「今天」；不跨天，所以不加日期修正。 */
private fun parseClock(text: String, now: Long): Long? {
    val clean = text.trim().replace(":", "")
    if (clean.length != 4) return null
    val hour = clean.substring(0, 2).toIntOrNull() ?: return null
    val minute = clean.substring(2, 4).toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    val date = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    return LocalDateTime.of(date, java.time.LocalTime.of(hour, minute))
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/** 时刻输入只保留 4 位数字；凑满 4 位后显示为 `HH:mm`。 */
private fun normalizeClockInput(raw: String): String {
    val digits = raw.filter { it.isDigit() }.take(4)
    if (digits.length < 4) return digits
    val hour = digits.substring(0, 2).toIntOrNull() ?: return digits
    val minute = digits.substring(2, 4).toIntOrNull() ?: return digits
    if (hour !in 0..23 || minute !in 0..59) return digits
    return digits.substring(0, 2) + ":" + digits.substring(2, 4)
}

private fun uText(milliunits: Long): String =
    String.format(java.util.Locale.US, "%.2f", milliunits / 1000.0)

/**
 * 每笔（`runs` 下标）仍然有效的应付时刻。
 *
 * **槽位口径**：`runs[0]` 是第 2 笔、`runs[1]` 是第 3 笔，首笔不在 runs 里。
 * 因此 IDLE 状态下的 `dueAtMillis` 是「首笔」的计划时刻，不能直接当 runs[0] 的时刻；
 * 必须先从首笔锚点加一次 `runs[0]` 的 delay 才是第 2 笔，否则第 2/3 行会整体前移一格
 * （真机 2026-11-13 22:59 复现：第 2 笔显示 22:59、第 3 笔显示 23:05，应为 23:04 / 23:10）。
 */
private fun dueHints(snap: ScheduledBolusChain.Snapshot): List<Long?> {
    val out = MutableList<Long?>(snap.runs.size) { null }
    if (snap.runs.isEmpty()) return out

    // 当前这一槽的基准：IDLE = 首笔计划时刻（还没进链）；其余 = 当前 run 的应付时刻。
    var prev = if (snap.state == ScheduledBolusChain.State.IDLE) {
        snap.anchorAtMillis
    } else {
        snap.dueAtMillis
    }
    for (i in snap.index until snap.runs.size) {
        prev = if (i == snap.index && snap.state != ScheduledBolusChain.State.IDLE) {
            // 非 IDLE：当前 run 的 due 已经是这一笔自己的时刻，直接用。
            snap.dueAtMillis
        } else {
            // IDLE 的第 1 个 run / 后续每一笔：上一槽 + 本笔间隔。
            prev + snap.runs[i].link.delayAfterPreviousMs
        }
        out[i] = prev
    }
    return out
}

private fun intervalText(ms: Long): String {
    val minutes = ms / 60_000L
    return if (minutes >= 60) "${minutes / 60}h${minutes % 60}m" else "+${minutes}m"
}

@Composable
private fun stateLabel(state: ScheduledBolusChain.State): String = stringResource(
    when (state) {
        ScheduledBolusChain.State.IDLE -> R.string.scheduled_state_idle
        ScheduledBolusChain.State.COUNTING -> R.string.scheduled_state_counting
        ScheduledBolusChain.State.NOTIFIED -> R.string.scheduled_state_notified
        ScheduledBolusChain.State.ALERTING -> R.string.scheduled_state_alerting
        ScheduledBolusChain.State.WARNING -> R.string.scheduled_state_warning
        ScheduledBolusChain.State.ARMED -> R.string.scheduled_state_armed
        ScheduledBolusChain.State.SENDING -> R.string.scheduled_state_sending
        ScheduledBolusChain.State.ACTIVE -> R.string.scheduled_state_active
        ScheduledBolusChain.State.DONE -> R.string.scheduled_state_done
        ScheduledBolusChain.State.CHAIN_ABORTED -> R.string.scheduled_state_aborted
    },
)

@Composable
private fun abortLabel(reason: ScheduledBolusChain.AbortReason): String = stringResource(
    when (reason) {
        ScheduledBolusChain.AbortReason.USER_CANCELLED -> R.string.scheduled_abort_user_cancelled
        ScheduledBolusChain.AbortReason.CONFIRM_TIMEOUT -> R.string.scheduled_abort_confirm_timeout
        ScheduledBolusChain.AbortReason.MISSED -> R.string.scheduled_abort_missed
        ScheduledBolusChain.AbortReason.LINK_LOSS -> R.string.scheduled_abort_link_loss
        ScheduledBolusChain.AbortReason.FOREIGN_BOLUS -> R.string.scheduled_abort_foreign_bolus
        ScheduledBolusChain.AbortReason.PUMP_ABORTED -> R.string.scheduled_abort_pump_aborted
        ScheduledBolusChain.AbortReason.SEND_FAILED -> R.string.scheduled_abort_send_failed
        ScheduledBolusChain.AbortReason.SEND_UNKNOWN -> R.string.scheduled_abort_send_unknown
        ScheduledBolusChain.AbortReason.GRACE_EXPIRED -> R.string.scheduled_abort_grace_expired
        ScheduledBolusChain.AbortReason.FEATURE_DISABLED -> R.string.scheduled_abort_feature_disabled
        ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT -> R.string.scheduled_abort_crosses_midnight
        ScheduledBolusChain.AbortReason.PREFLIGHT_FAILED -> R.string.scheduled_abort_preflight_failed
        ScheduledBolusChain.AbortReason.PREFLIGHT_TIMEOUT -> R.string.scheduled_abort_preflight_timeout
        ScheduledBolusChain.AbortReason.INTERVAL_TOO_SHORT -> R.string.scheduled_abort_interval_short
    },
)

@Composable
private fun issueText(issue: PlanIssue, limits: BolusLimits): String {
    // 计划/运行时的所有 step 已统一为 1 基界面笔号，这里不再做二次位移。
    val step = when (issue) {
        is PlanIssue.DoseOutOfRange -> issue.step
        is PlanIssue.DoseOffIncrement -> issue.step
        is PlanIssue.CrossesMidnight -> issue.step
        is PlanIssue.NegativeInterval -> issue.step
        is PlanIssue.IntervalTooShort -> issue.step
        is PlanIssue.IntervalTooLong -> issue.step
        is PlanIssue.LinkLocked -> issue.step
        is PlanIssue.ReminderOffsetTooSmall -> issue.step
        is PlanIssue.ReminderOffsetTooLarge -> issue.step
        is PlanIssue.ReminderBeforeLink -> issue.step
        else -> 0
    }
    return when (issue) {
        is PlanIssue.TooFewLinks -> "至少 ${issue.min} 笔"
        is PlanIssue.TooManyLinks -> "最多 ${issue.max} 笔"
        is PlanIssue.NegativeInterval -> "第 $step 笔时间早于上一笔"
        is PlanIssue.CrossesMidnight -> "整链越过了 24:00（第 $step 笔）"
        is PlanIssue.DoseOutOfRange -> "第 $step 笔剂量超出范围"
        is PlanIssue.DoseOffIncrement -> "第 $step 笔剂量不是 ${issue.incrementMilliunits / 1000.0} U 的整数倍"
        is PlanIssue.IntervalTooShort -> "第 $step 笔间隔少于 ${issue.minMs / 60_000} 分钟"
        is PlanIssue.IntervalTooLong -> "第 $step 笔间隔多于 ${issue.maxMs / 60_000} 分钟"
        is PlanIssue.FirstTimeInPast -> "第一笔时刻已经过去"
        is PlanIssue.LinkLocked -> "第 $step 笔已锁定，不能修改"
        is PlanIssue.ReminderOffsetTooSmall -> stringResource(
            R.string.scheduled_reminder_issue_too_short,
            step,
            issue.minMs / 60_000L,
        )
        is PlanIssue.ReminderOffsetTooLarge -> stringResource(
            R.string.scheduled_reminder_issue_too_long,
            step,
            issue.maxMs / 60_000L,
        )
        is PlanIssue.ReminderBeforeLink -> stringResource(
            R.string.scheduled_reminder_issue_before_link,
            step,
        )
        else -> ""
    }
}
