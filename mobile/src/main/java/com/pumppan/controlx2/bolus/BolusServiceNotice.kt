package com.pumppan.controlx2.bolus

import android.os.Handler
import android.os.Looper

/**
 * 大剂量会话 → 常驻通知副标题的进程内桥。
 *
 * `CommService` 的常驻通知原先只认识 `currentPumpData.statusText`，完全不知道大剂量会话；
 * 这个对象只承载「输注中 / 刚完成」这一条临时副标题，不持久化、不参与泵通信。
 *
 * - 输注中：`activeText` 非空，服务侧同时隐藏大剂量按钮；
 * - 终态：`terminalText` 覆盖显示 `bolusStatusTtlMs`，到点自动清空并恢复默认正文；
 * - 服务未创建 / 已销毁时 `onChange` 为 null，写入仍保留，服务重建后读得到。
 */
object BolusServiceNotice {

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeText: String? = null

    @Volatile
    private var terminalText: String? = null

    /** 服务侧注册的刷新回调；由 `CommService` 在 onCreate/onDestroy 设置/清空。 */
    @Volatile
    var onChange: (() -> Unit)? = null

    private val clearTerminal = Runnable {
        terminalText = null
        onChange?.invoke()
    }

    fun setActive(text: String?) {
        if (activeText == text) return
        activeText = text
        onChange?.invoke()
    }

    fun showTerminal(text: String, ttlMs: Long) {
        handler.removeCallbacks(clearTerminal)
        terminalText = text
        onChange?.invoke()
        if (ttlMs > 0L) {
            handler.postDelayed(clearTerminal, ttlMs)
        }
    }

    /** 服务读取的当前副标题：终态优先，其次输注中。 */
    fun subtitle(): String? = terminalText ?: activeText

    /** 输注中隐藏「大剂量」按钮；终态恢复按钮。 */
    fun hideBolusAction(): Boolean = activeText != null

    fun clear() {
        handler.removeCallbacks(clearTerminal)
        activeText = null
        terminalText = null
        onChange?.invoke()
    }
}
