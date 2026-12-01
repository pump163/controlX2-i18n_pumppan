package com.pumppan.controlx2.bolus

import android.app.PendingIntent
import android.os.Handler
import android.os.Looper
import androidx.annotation.DrawableRes

/** 常驻通知上的一个大剂量业务动作。 */
data class BolusNoticeAction(
    @DrawableRes val icon: Int,
    val label: String,
    val pendingIntent: PendingIntent,
)

/**
 * 大剂量会话要渲染到常驻通知（id=1）的完整视图。
 *
 * 全方案后 3001 不再独立张贴：进行中 / 终态的标题、正文、时长与动作都由这个视图
 * 交给常驻通知；`null` 表示常驻通知回退到默认服务状态。
 */
data class BolusNoticeView(
    val title: String?,
    val body: String?,
    val bigText: String?,
    val ongoing: Boolean,
    val startedAtMillis: Long?,
    val terminal: Boolean,
    val actions: List<BolusNoticeAction>,
)

/**
 * 大剂量会话 → 常驻通知的进程内桥。
 *
 * `CommService` 的常驻通知原先只认识 `currentPumpData.statusText`，完全不知道大剂量会话；
 * 这个对象只承载「输注中 / 刚完成」这条临时视图，不持久化、不参与泵通信。
 *
 * - 立即段输注中：`activeText` 非空且 `hideBolusButton=true`，服务侧隐藏大剂量按钮；
 * - 延展段进行中：`activeText` 显示延展状态，但按钮保留，允许再发起普通大剂量；
 * - 终态：`terminalView` 覆盖显示 `bolusStatusTtlMs`，到点自动清空并恢复默认正文；
 * - 服务未创建 / 已销毁时 `onChange` 为 null，写入仍保留，服务重建后读得到。
 */
object BolusServiceNotice {

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeText: String? = null

    @Volatile
    private var terminalText: String? = null

    @Volatile
    private var hideBolusButton = false

    @Volatile
    private var view: BolusNoticeView? = null

    @Volatile
    private var terminalView: BolusNoticeView? = null

    /** 服务侧注册的刷新回调；由 `CommService` 在 onCreate/onDestroy 设置/清空。 */
    @Volatile
    var onChange: (() -> Unit)? = null

    private val clearTerminal = Runnable {
        terminalText = null
        terminalView = null
        onChange?.invoke()
    }

    /**
     * @param hideBolus true 仅用于立即段正在输注；延展段进行中必须传 false。
     */
    fun setActive(text: String?, hideBolus: Boolean = false) {
        if (activeText == text && hideBolusButton == hideBolus) return
        activeText = text
        hideBolusButton = hideBolus
        onChange?.invoke()
    }

    /** 进行中视图：覆盖常驻通知标题/正文/动作；进入新会话或清空时传 null。 */
    fun setView(next: BolusNoticeView?) {
        terminalView = null
        if (view == next) {
            onChange?.invoke()
            return
        }
        view = next
        onChange?.invoke()
    }

    /** 终态视图：保留 [ttlMs] 后自动清空并恢复默认服务状态。 */
    fun showTerminalView(next: BolusNoticeView, ttlMs: Long) {
        handler.removeCallbacks(clearTerminal)
        terminalText = null
        // 终态取代进行中：清掉进行中视图，避免 TTL 过期后回退到残留的「输注中」常驻视图。
        view = null
        terminalView = next
        onChange?.invoke()
        if (ttlMs > 0L) {
            handler.postDelayed(clearTerminal, ttlMs)
        }
    }

    /** 服务读取的当前副标题：终态优先，其次输注中。 */
    fun subtitle(): String? = terminalText ?: activeText

    /** 服务读取的常驻大剂量视图：终态优先，其次进行中。 */
    fun noticeView(): BolusNoticeView? = terminalView ?: view

    /** 只有立即段输注中才隐藏「大剂量」按钮；延展进行中按钮保留。 */
    fun hideBolusAction(): Boolean = hideBolusButton

    fun clear() {
        handler.removeCallbacks(clearTerminal)
        activeText = null
        terminalText = null
        hideBolusButton = false
        view = null
        terminalView = null
        onChange?.invoke()
    }
}
