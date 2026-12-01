package com.pumppan.controlx2.bolus

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.shortTime24
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.controlx2.shared.notification.NotificationPolicyLoader
import com.jwoglom.controlx2.shared.notification.NotificationRegistry
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse.CurrentBolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV3Response
import com.pumppan.controlx2.bolus.state.BolusDelivery
import com.pumppan.controlx2.bolus.state.BolusDeliveryState
import com.pumppan.controlx2.bolus.state.BolusLegPhase
import com.pumppan.controlx2.bolus.state.BolusOutcome
import com.pumppan.controlx2.bolus.state.BolusProgramKind
import com.pumppan.controlx2.bolus.state.CancelStatus
import timber.log.Timber

/**
 * 大剂量 V2 进度通知的统一驱动接口。
 * 协调器只依赖这个接口，工厂 [PumppanBolusNotifierFactory] 决定用新实现还是旧实现。
 */
interface BolusProgressNotifier {
    fun onMessage(message: Message)
    fun refresh()
    fun dismiss()
}

/**
 * 旧实现适配器：`USE_NEW=false` 时行为与切换前完全一致（逐次委托，不做任何改造）。
 */
class BolusNotificationsAdapter(
    private val legacy: BolusNotifications,
) : BolusProgressNotifier {
    override fun onMessage(message: Message) = legacy.onMessage(message)
    override fun refresh() = legacy.refresh()
    override fun dismiss() = legacy.dismiss()
}

/**
 * 大剂量 V2 通知的不可变快照。
 *
 * `phase/bolusId/剂量文案/开始与预计结束/connected/可取消/终结态/已关闭` 全部在快照里定格，
 * 渲染是 `snapshot + outcome → content` 的纯函数；驱动只在快照变化时 `notify`。
 */
data class PumppanBolusSnapshot(
    val phase: BolusDeliveryState,
    val bolusId: Int?,
    val doseText: String?,
    val extendedDoseText: String?,
    val startText: String?,
    val endText: String?,
    val connected: Boolean,
    val cancellable: Boolean,
    val terminal: Boolean,
    val dismissed: Boolean,
    /** 已点过一次「取消」，正在等第二次确认；此时不再直接发 `-96`。 */
    val awaitingCancelConfirm: Boolean,
    /** UNKNOWN 下用户已点「我已核对」：只停止升级，仍保留通知直到拿到确认 / 终态。 */
    val unknownAcknowledged: Boolean = false,
    /** 本次是否含立即段（纯方波为 false）。 */
    val hasImmediateLeg: Boolean = true,
    /** 延展段是否真的在跑；用于渲染「延后段正在输注」专项文案。 */
    val extendedRunning: Boolean = false,
)

/**
 * 快照 → 通知内容（纯函数，不读 Android 资源，只返回资源 id 与文案参数）。
 * 取消二次确认态使用独立的确认文案，其余完全复用 V2 既有内容映射。
 */
internal fun PumppanBolusSnapshot.toContent(outcome: BolusOutcome): BolusNotificationContent? {
    if (awaitingCancelConfirm) {
        return BolusNotificationContent(
            R.string.bolus_v2_notif_cancel_confirm_title,
            R.string.bolus_v2_notif_cancel_confirm_body,
        )
    }
    if (phase == BolusDeliveryState.UNKNOWN && unknownAcknowledged) {
        return BolusNotificationContent(
            R.string.bolus_notif_title_unknown_acknowledged,
            R.string.bolus_notif_body_unknown_acknowledged,
        )
    }
    val deliveryForContent = BolusDelivery(
        state = phase,
        bolusId = bolusId,
        hasImmediateLeg = hasImmediateLeg,
        startedAtMillis = null,
        expectedEndAtMillis = null,
        lastEvidenceAtMillis = 0L,
        // 合成快照只服务于文案：把「延展在跑」翻译成 BolusDelivery 的判据，
        // 不要用 expectedEndAtMillis（它只是展示值，不是运行证据）。
        immediateLegDoneAtMillis = if (extendedRunning) 0L else null,
        hasExtendedLeg = if (extendedRunning) true else null,
        finishedAtMillis = if (terminal) 0L else null,
    )
    return contentFor(
        delivery = deliveryForContent,
        outcome = outcome,
        connected = connected,
        doseText = doseText,
        extendedDoseText = extendedDoseText,
        startText = startText,
        endText = endText,
    )
}

/**
 * 立即段仍在输注（含确认中 / 未确认 / 输注中 / 取消中）时隐藏常驻通知的大剂量按钮。
 * 判据复用 [BolusDelivery.legPhase]：靠「45 bolusId=0」的立即段结束证据区分，
 * 双波的立即段一结束就恢复按钮；纯延展段全程不隐藏。
 */
internal fun shouldHideBolusAction(current: BolusDelivery): Boolean =
    current.legPhase == BolusLegPhase.IMMEDIATE

/**
 * 新实现（D1）：
 * - **独立低优先级渠道**：不使用 legacy 的 `Confirm Bolus` / `IMPORTANCE_HIGH`；
 * - **事件驱动**：只在快照变化时渲染，没有每秒 ticker，也没有无条件 `notify`；
 * - **取消二次确认**：第一次点「取消」只进入确认态，第二次点「确认取消」才走既有
 *   `ACTION_V2_CANCEL`（经 `BolusSessionHolder.requestCancel` 节流后发 `-96`）；
 * - **生命周期**：驱动挂在协调器（进程级）上；`enabled()` 为 false 或没有活动会话时
 *   直接停止渲染并撤掉通知，不再有 Activity 销毁后仍刷旧内容的问题。
 *
 * 边界（不要绕过）：`BolusManager.confirmBolusRequest` 在进入任何接收器之前就会发出
 * 「待确认」通知。v2 的 phone 请求由 `CommService` 传 `autoApprove=true`，该入口会跳过
 * 旧通知与旧确认对话框（确认交给 v2 页面），因此 v2 下不会再有「确认」通知；
 * wear / legacy 路径仍走旧链路，二者并存只发生在这些模式下。
 */
class PumppanBolusNotifier(
    context: Context,
    private val enabled: () -> Boolean,
    private val delivery: () -> BolusDelivery?,
    private val outcome: () -> BolusOutcome,
    private val connected: () -> Boolean,
    private val cancelStatus: () -> CancelStatus = { CancelStatus.IDLE },
) : BolusProgressNotifier {
    private val appContext: Context = context.applicationContext

    // 从泵报文里抓到的剂量/时间事实；按 bolusId 切换清空。
    private var factsBolusId: Int? = null
    private var immediateMilliunits: Long? = null
    private var extendedMilliunits: Long? = null
    private var deliveredMilliunits: Long? = null
    private var deliveredImmediateMilliunits: Long? = null
    private var deliveredExtendedMilliunits: Long? = null
    private var startTimeText: String? = null

    private var dismissedBolusId: Int? = null
    private var terminalShown = false

    /** 普通/向导终态已写入常驻副标题的 bolusId；避免每次刷新重置 30 秒计时。 */
    private var serviceTerminalBolusId: Int? = null

    /** UNKNOWN 已点「我已核对」的 bolusId；换会话或拿到终态即清空。 */
    private var unknownAcknowledgedBolusId: Int? = null

    /**
     * P5 临床提醒。它只负责“泵拒绝/失败/中止立即 Critical、UNKNOWN 60s/3min 升级”；
     * `evaluate()` 返回 true 时，本进度通知必须撤掉，避免同一会话挂两条。
     */
    private val clinical = BolusClinicalNotifier(
        context = appContext,
        enabled = enabled,
        delivery = delivery,
        outcome = outcome,
        unknownAcknowledged = { current ->
            current.bolusId != null && current.bolusId == unknownAcknowledgedBolusId
        },
    )

    /** 只用于「取消二次确认」：已武装的 bolusId。 */
    private var armedCancelBolusId: Int? = null

    private var hasPosted = false
    private var lastSnapshot: PumppanBolusSnapshot? = null
    private var lastOutcome: BolusOutcome? = null

    init {
        V2NotifierReceiver.target = this
        ensureReceiverRegistered()
        ensureChannel()
    }

    override fun onMessage(message: Message) {
        if (!enabled()) return
        try {
            when (message) {
                is CurrentBolusStatusResponse -> {
                    if (message.status == CurrentBolusStatus.REQUESTING ||
                        message.status == CurrentBolusStatus.DELIVERING
                    ) {
                        if (message.bolusId != 0) {
                            switchFacts(message.bolusId)
                            immediateMilliunits = message.requestedVolume
                            if (startTimeText == null && message.timestamp > 0) {
                                startTimeText = formatPumpTime(message.timestamp)
                            }
                        }
                    }
                }

                is ExtendedBolusStatusResponse -> {
                    if (message.bolusStatus != 0 && message.bolusId != 0) {
                        switchFacts(message.bolusId)
                        extendedMilliunits = message.requestedVolume
                        if (message.timestamp > 0) startTimeText = formatPumpTime(message.timestamp)
                    }
                }

                is ExtendedBolusStatusV2Response -> {
                    if (message.bolusStatus != 0 && message.bolusId != 0) {
                        switchFacts(message.bolusId)
                        extendedMilliunits = message.requestedVolume
                        if (message.timestamp > 0) startTimeText = formatPumpTime(message.timestamp)
                    }
                }

                is LastBolusStatusAbstractResponse -> {
                    val id = message.bolusId
                    if (id != 0 && id == factsBolusId) {
                        deliveredMilliunits = message.deliveredVolume
                        // X2 的 -91/-92 是按腿返回；立即腿先到时不能覆盖整笔的已输注，
                        // 否则终态只显示 0.5U（或只显示延展 1.5U）。
                        if (isExtendedLegMessage(message)) {
                            deliveredExtendedMilliunits = message.deliveredVolume
                        } else {
                            deliveredImmediateMilliunits = message.deliveredVolume
                        }
                    }
                }

                else -> Unit
            }
        } catch (e: Exception) {
            Timber.w(e, "bolus-v2-notif: 忽略解析失败的通知事实 %s", message.javaClass.simpleName)
        }
        sync()
    }

    override fun refresh() {
        if (!enabled()) return
        sync()
    }

    override fun dismiss() {
        if (!enabled()) return
        dismissedBolusId = delivery()?.bolusId
        armedCancelBolusId = null
        unknownAcknowledgedBolusId = null
        BolusServiceNotice.setView(null)
        cancelNotification()
        hasPosted = false
    }

    /** UNKNOWN 下点「我已核对」：只停止升级，不撤销通知，也不代表输注成功。 */
    internal fun onUnknownAcknowledged() {
        val current = delivery() ?: return
        if (current.state != BolusDeliveryState.UNKNOWN) return
        unknownAcknowledgedBolusId = current.bolusId
        lastSnapshot = null
        sync()
    }

    /** 第一次点「取消」：只进入确认态，不发任何泵指令。 */
    internal fun onCancelArmRequested() {
        val current = delivery() ?: return
        armedCancelBolusId = current.bolusId
        // 立即重绘为确认态（快照会变化，但仍走同一渲染入口）。
        lastSnapshot = null
        sync()
    }

    /** 确认态里点「继续输注」：退出确认态，不改会话。 */
    internal fun onCancelArmAborted() {
        armedCancelBolusId = null
        lastSnapshot = null
        sync()
    }

    private fun sync() {
        // V2 关闭即停止：撤掉通知，不再有任何后续刷新。
        if (!enabled()) {
            armedCancelBolusId = null
            unknownAcknowledgedBolusId = null
            hasPosted = false
            lastSnapshot = null
            clinical.clear()
            BolusServiceNotice.setActive(null)
            BolusServiceNotice.setView(null)
            cancelNotification()
            return
        }

        val current = delivery()
        if (current == null) {
            val previousPhase = lastSnapshot?.phase
            armedCancelBolusId = null
            unknownAcknowledgedBolusId = null
            lastSnapshot = null
            clinical.clear()
            BolusServiceNotice.setActive(null)
            BolusServiceNotice.setView(null)
            // UNKNOWN 闩锁一旦没有对应会话，必须撤掉，不能留下永久通知。
            if (!terminalShown || previousPhase == BolusDeliveryState.UNKNOWN) {
                cancelNotification()
            }
            return
        }

        // P5：临床异常优先接管。只要它已经展示（失败/UNKNOWN 升级），
        // 就撤掉 3001，保证同一会话只有一条系统通知；点按统一去通知页。
        if (clinical.evaluate()) {
            armedCancelBolusId = null
            hasPosted = false
            lastSnapshot = null
            BolusServiceNotice.setActive(null)
            BolusServiceNotice.setView(null)
            cancelNotification()
            return
        }

        // 普通大剂量 / 向导的成功终态：不依赖 3001 是否启用，统一撤掉 3001 并写入常驻视图。
        // 延展（双波延展段、纯方波）继续走常驻视图，并在策略 TTL 后自动关闭。
        if (current.isFinished && outcome() == BolusOutcome.Success && !current.hasExtendedSession()) {
            if (current.bolusId != serviceTerminalBolusId) {
                serviceTerminalBolusId = current.bolusId ?: -1
                BolusServiceNotice.setActive(null)
                cancelNotification()
                val doneBody = serviceDoneText(current)
                val doneView = BolusNoticeView(
                    title = appContext.getString(R.string.bolus_notif_title_done),
                    body = doneBody,
                    bigText = doneBody,
                    ongoing = false,
                    startedAtMillis = null,
                    terminal = true,
                    actions = listOf(
                        BolusNoticeAction(
                            R.drawable.confirm,
                            appContext.getString(R.string.bolus_notif_action_dismiss),
                            selfPendingIntent(ACTION_DISMISS, 2042),
                        ),
                    ),
                )
                BolusServiceNotice.showTerminalView(
                    doneView,
                    NotificationPolicyLoader.current().service.bolusStatusTtlMs,
                )
                lastSnapshot = null
                hasPosted = false
                terminalShown = true
            }
            return
        }
        if (!current.isFinished) serviceTerminalBolusId = null

        // 策略驱动：进度与「未知」分属两个 key，分别可被配置关闭。
        val policy = NotificationPolicyLoader.current()
        val policyKey = if (current.state == BolusDeliveryState.UNKNOWN) {
            NotificationRegistry.KEY_BOLUS_UNKNOWN
        } else {
            NotificationRegistry.KEY_BOLUS_PROGRESS
        }
        if (!policy.spec(policyKey).enabled) {
            armedCancelBolusId = null
            unknownAcknowledgedBolusId = null
            hasPosted = false
            lastSnapshot = null
            BolusServiceNotice.setActive(null)
            BolusServiceNotice.setView(null)
            cancelNotification()
            return
        }

        if (current.bolusId != dismissedBolusId) dismissedBolusId = null
        if (armedCancelBolusId != current.bolusId) armedCancelBolusId = null
        if (current.state != BolusDeliveryState.UNKNOWN ||
            unknownAcknowledgedBolusId != current.bolusId
        ) {
            unknownAcknowledgedBolusId = null
        }

        val terminal = current.isFinished
        if (!terminal) terminalShown = false
        if (terminal && current.bolusId == dismissedBolusId) {
            BolusServiceNotice.setView(null)
            cancelNotification()
            return
        }
        // 已核对过的 UNKNOWN 允许用户手动关掉；同一笔不再重绘，直到状态变化。
        if (!terminal &&
            current.state == BolusDeliveryState.UNKNOWN &&
            current.bolusId == dismissedBolusId
        ) {
            BolusServiceNotice.setView(null)
            cancelNotification()
            return
        }

        val armed = armedCancelBolusId != null && current.state == BolusDeliveryState.ACTIVE
        val snapshot = PumppanBolusSnapshot(
            phase = current.state,
            bolusId = current.bolusId,
            doseText = doseTextFor(current),
            extendedDoseText = extendedMilliunits?.let { twoDecimalPlaces1000Unit(it) },
            startText = startTimeText,
            endText = current.expectedEndAtMillis?.let(::formatLocalMillis),
            connected = connected(),
            cancellable = current.state == BolusDeliveryState.ACTIVE &&
                current.bolusId != null &&
                cancelStatus() != CancelStatus.SENDING,
            terminal = terminal,
            dismissed = false,
            awaitingCancelConfirm = armed,
            unknownAcknowledged = current.state == BolusDeliveryState.UNKNOWN &&
                current.bolusId != null &&
                current.bolusId == unknownAcknowledgedBolusId,
            hasImmediateLeg = current.hasImmediateLeg,
            extendedRunning = current.legPhase == BolusLegPhase.EXTENDED,
        )

        if (snapshot == lastSnapshot && outcome() == lastOutcome) {
            // 快照没变 → 不重绘。这就是「不再每秒 notify」的落点。
            return
        }

        val content = try {
            snapshot.toContent(outcome())
        } catch (e: Exception) {
            Timber.e(e, "bolus-v2-notif: 生成通知内容失败，已忽略")
            null
        } ?: run {
            lastSnapshot = null
            cancelNotification()
            return
        }

        // 走到这里的终态只可能是延展会话：保留 3001，由 timeoutAfter 在策略 TTL 后自动关闭。
        try {
            post(snapshot, content, current)
        } catch (e: Exception) {
            // 通知渲染失败（资源/格式/系统限制）只记日志，不能让启动或消息回调崩溃。
            Timber.e(e, "bolus-v2-notif: 发送通知失败，已忽略")
            return
        }
        lastSnapshot = snapshot
        lastOutcome = outcome()
        hasPosted = true

        if (terminal) {
            terminalShown = true
            armedCancelBolusId = null
            BolusServiceNotice.setActive(null)
        } else {
            when {
                current.legPhase == BolusLegPhase.EXTENDED -> BolusServiceNotice.setActive(
                    appContext.getString(R.string.bolus_v2_service_extended_running),
                    hideBolus = false,
                )
                current.state == BolusDeliveryState.ACTIVE ||
                    current.state == BolusDeliveryState.CANCELLING -> BolusServiceNotice.setActive(
                    snapshot.doseText?.let {
                        appContext.getString(R.string.bolus_v2_service_bolus_running, it)
                    },
                    hideBolus = shouldHideBolusAction(current),
                )
                // 立即段已发出请求、尚未被泵确认时同样不能再发起，按钮先隐藏。
                current.state == BolusDeliveryState.CONFIRMING ||
                    current.state == BolusDeliveryState.UNCONFIRMED -> BolusServiceNotice.setActive(
                    null,
                    hideBolus = shouldHideBolusAction(current),
                )
                else -> BolusServiceNotice.setActive(null)
            }
        }
    }

    /** 有延展事实（双波或纯方波）才把终态留在 3001。 */
    private fun BolusDelivery.hasExtendedSession(): Boolean =
        extendedMilliunits != null || isExtendedBolus

    /**
     * 取消按钮文案按当前在跑的腿区分：取消动作本身只能停当前这条腿。
     * 延展腿（纯方波 / 双波延展段）→ 取消延展；立即腿 → 取消立即；证据不足分辨不出 → 兜底取消大剂量。
     */
    private fun cancelActionRes(current: BolusDelivery): Int = when {
        current.programKind == BolusProgramKind.PURE_EXTENDED ||
            current.legPhase == BolusLegPhase.EXTENDED -> R.string.bolus_v2_cancel_extended
        current.legPhase == BolusLegPhase.IMMEDIATE -> R.string.bolus_v2_cancel_immediate
        else -> R.string.bolus_notif_action_cancel
    }

    private fun serviceDoneText(current: BolusDelivery): String =
        doseTextFor(current)?.let { appContext.getString(R.string.bolus_v2_service_bolus_done, it) }
            ?: appContext.getString(R.string.bolus_v2_service_bolus_done_no_dose)

    private fun post(
        snapshot: PumppanBolusSnapshot,
        content: BolusNotificationContent,
        current: BolusDelivery,
    ) {
        val title = appContext.getString(content.titleRes)
        val text = if (content.textArgs.isEmpty()) {
            appContext.getString(content.textRes)
        } else {
            appContext.getString(content.textRes, *content.textArgs.toTypedArray<Any>())
        }

        val unknown = snapshot.phase == BolusDeliveryState.UNKNOWN
        // 未核对的 UNKNOWN 保持常驻；已核对后降为普通可关闭提醒。
        val ongoing = isLiveState(snapshot.phase) || (unknown && !snapshot.unknownAcknowledged)
        val startedAt = if (ongoing && !unknown) current.startedAtMillis else null

        val actions = mutableListOf<BolusNoticeAction>()
        if (unknown && !snapshot.unknownAcknowledged) {
            actions += BolusNoticeAction(
                R.drawable.confirm,
                appContext.getString(R.string.bolus_notif_action_ack_unknown),
                selfPendingIntent(ACTION_ACK_UNKNOWN, 2043),
            )
        }

        if (snapshot.awaitingCancelConfirm) {
            actions += BolusNoticeAction(
                R.drawable.decline,
                appContext.getString(R.string.bolus_v2_notif_action_confirm_cancel),
                legacyCancelPendingIntent(),
            )
            actions += BolusNoticeAction(
                R.drawable.confirm,
                appContext.getString(R.string.bolus_v2_notif_action_keep),
                selfPendingIntent(ACTION_ARM_ABORT, 2041),
            )
        } else if (snapshot.cancellable) {
            actions += BolusNoticeAction(
                R.drawable.decline,
                appContext.getString(cancelActionRes(current)),
                selfPendingIntent(ACTION_ARM_CANCEL, 2040),
            )
        }

        if (!ongoing) {
            actions += BolusNoticeAction(
                R.drawable.confirm,
                appContext.getString(R.string.bolus_notif_action_dismiss),
                selfPendingIntent(ACTION_DISMISS, 2042),
            )
        }

        val view = BolusNoticeView(
            title = title,
            body = text,
            bigText = text,
            ongoing = ongoing,
            startedAtMillis = startedAt,
            terminal = snapshot.terminal,
            actions = actions,
        )

        // 终态（延展等）按策略保留一段可见时间；UNKNOWN 是闩锁态，不设 TTL。
        if (snapshot.terminal && !unknown) {
            val ttl = NotificationPolicyLoader.current()
                .spec(NotificationRegistry.KEY_BOLUS_PROGRESS)
                .terminalTtlMs ?: 0L
            BolusServiceNotice.showTerminalView(view, ttl)
        } else {
            BolusServiceNotice.setView(view)
        }
    }

    private fun ensureChannel() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.bolus_v2_notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = appContext.getString(R.string.bolus_v2_notif_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureReceiverRegistered() {
        synchronized(RECEIVER_LOCK) {
            if (receiverRegistered) return
            ContextCompat.registerReceiver(
                appContext,
                V2NotifierReceiver,
                IntentFilter().apply {
                    addAction(ACTION_ARM_CANCEL)
                    addAction(ACTION_ARM_ABORT)
                    addAction(ACTION_DISMISS)
                    addAction(ACTION_ACK_UNKNOWN)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    private fun cancelNotification() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NotificationRegistry.BOLUS_V2_NOTIFICATION_ID)
        hasPosted = false
    }

    /**
     * 第二次确认才用到既有接收器的 `ACTION_V2_CANCEL`：
     * 它走 `BolusSessionHolder.requestCancel`（节流 / 断连 fail-fast / 不盲取消），
     * 与 App 内取消同一条决策链路。
     */
    private fun legacyCancelPendingIntent(): PendingIntent {
        val intent = Intent(appContext, BolusNotificationBroadcastReceiver::class.java).apply {
            putExtra("action", BolusNotificationBroadcastReceiver.ACTION_V2_CANCEL)
        }
        return PendingIntent.getBroadcast(
            appContext,
            2020,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** 本文件内的动态接收器只处理「武装 / 放弃 / 关闭」，不触碰泵指令。 */
    private fun selfPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).setPackage(appContext.packageName)
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun doseTextFor(current: BolusDelivery): String? {
        val milliunits = when {
            current.legPhase == BolusLegPhase.EXTENDED -> extendedMilliunits ?: immediateMilliunits
            current.isFinished -> totalDeliveredMilliunits() ?: deliveredMilliunits ?: totalMilliunits()
            else -> immediateMilliunits ?: extendedMilliunits
        } ?: return null
        return twoDecimalPlaces1000Unit(milliunits)
    }

    private fun totalDeliveredMilliunits(): Long? = when {
        deliveredImmediateMilliunits == null -> deliveredExtendedMilliunits
        deliveredExtendedMilliunits == null -> deliveredImmediateMilliunits
        else -> deliveredImmediateMilliunits!! + deliveredExtendedMilliunits!!
    }

    private fun isExtendedLegMessage(message: LastBolusStatusAbstractResponse): Boolean = when (message) {
        is LastBolusStatusV2Response -> message.extendedBolusDuration > 0
        is LastBolusStatusV3Response -> message.extendedBolusDuration > 0
        else -> false
    }

    private fun totalMilliunits(): Long? = when {
        immediateMilliunits == null -> extendedMilliunits
        extendedMilliunits == null -> immediateMilliunits
        else -> immediateMilliunits!! + extendedMilliunits!!
    }

    private fun switchFacts(bolusId: Int) {
        if (factsBolusId == bolusId) return
        factsBolusId = bolusId
        immediateMilliunits = null
        extendedMilliunits = null
        deliveredMilliunits = null
        deliveredImmediateMilliunits = null
        deliveredExtendedMilliunits = null
        startTimeText = null
    }

    // 通知里的开始 / 预计结束时刻与页面同源：统一走 shortTime24（24 小时制）。
    private fun formatPumpTime(pumpTimestampSeconds: Long): String =
        shortTime24(
            pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(pumpTimestampSeconds)),
        )

    private fun formatLocalMillis(millis: Long): String =
        shortTime24(java.time.Instant.ofEpochMilli(millis))

    private fun isLiveState(state: BolusDeliveryState): Boolean = when (state) {
        BolusDeliveryState.ACTIVE, BolusDeliveryState.CANCELLING -> true
        else -> false
    }

    /**
     * 动态接收器：`RECEIVER_NOT_EXPORTED`，只在进程内把通知按钮事件转回本实例。
     * 进程级单例（[target] 指向最新协调器的通知器），不做 unregister，避免多 Activity
     * 反复注册/注销造成的事件丢失。
     */
    private object V2NotifierReceiver : BroadcastReceiver() {
        @Volatile
        var target: PumppanBolusNotifier? = null

        override fun onReceive(context: Context?, intent: Intent?) {
            val notifier = target ?: return
            when (intent?.action) {
                ACTION_ARM_CANCEL -> notifier.onCancelArmRequested()
                ACTION_ARM_ABORT -> notifier.onCancelArmAborted()
                ACTION_DISMISS -> notifier.dismiss()
                ACTION_ACK_UNKNOWN -> notifier.onUnknownAcknowledged()
            }
        }
    }

    companion object {
        /** 独立渠道：低优先级，不与 legacy 的 `Confirm Bolus`（IMPORTANCE_HIGH）共用。 */
        const val CHANNEL_ID = NotificationRegistry.BOLUS_PROGRESS_CHANNEL_ID

        /**
         * 启动对账：没有可恢复的活跃会话时，撤掉上一进程留下的 3001。
         * 只清理自己的大剂量进度通知，不碰服务常驻通知 / 定时链通知。
         */
        fun reconcileStale(context: Context, hasActiveSession: Boolean) {
            if (hasActiveSession) return
            val manager = context.applicationContext
                .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(NotificationRegistry.BOLUS_V2_NOTIFICATION_ID)
            // P5 临床提醒同样按会话对账；没有可恢复会话时不能留下跨进程的旧门铃。
            manager.cancel(NotificationRegistry.BOLUS_CLINICAL_NOTIFICATION_ID)
            Timber.d("bolus-v2-notif: 启动对账撤销无会话的 3001/3100")
        }

        private const val ACTION_ARM_CANCEL = "com.pumppan.controlx2.bolus.V2_CANCEL_ARM"
        private const val ACTION_ARM_ABORT = "com.pumppan.controlx2.bolus.V2_CANCEL_ABORT"
        private const val ACTION_DISMISS = "com.pumppan.controlx2.bolus.V2_DISMISS"
        private const val ACTION_ACK_UNKNOWN = "com.pumppan.controlx2.bolus.V2_ACK_UNKNOWN"

        private val RECEIVER_LOCK = Any()
        @Volatile
        private var receiverRegistered = false
    }
}

/**
 * 唯一切换点：协调器只调用 `create(...)`，`USE_NEW=false` 即完全回退到旧实现。
 * 上面的 [PumppanBolusNotifier] 与这里都只做加法，旧 `BolusNotifications` 文件保持原样。
 */
object PumppanBolusNotifierFactory {
    const val USE_NEW = true

    fun create(
        context: Context,
        enabled: () -> Boolean,
        delivery: () -> BolusDelivery?,
        outcome: () -> BolusOutcome,
        connected: () -> Boolean,
        cancelStatus: () -> CancelStatus,
        refreshIntervalMillis: Long,
    ): BolusProgressNotifier = if (USE_NEW) {
        PumppanBolusNotifier(
            context = context,
            enabled = enabled,
            delivery = delivery,
            outcome = outcome,
            connected = connected,
            cancelStatus = cancelStatus,
        )
    } else {
        BolusNotificationsAdapter(
            BolusNotifications(
                context = context,
                enabled = enabled,
                delivery = delivery,
                outcome = outcome,
                connected = connected,
                cancelStatus = cancelStatus,
                refreshIntervalMillis = refreshIntervalMillis,
            )
        )
    }
}
