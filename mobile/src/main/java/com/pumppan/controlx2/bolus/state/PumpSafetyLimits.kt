package com.pumppan.controlx2.bolus.state

import android.content.Context
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.pumppan.controlx2.PumppanPrefs

/**
 * 泵侧安全上限（Max Bolus / Max Basal）的**单一来源**。
 *
 * 设计口径（2026-11-19 用户确认）：
 * - 泵上的这两个值很少改，不跟普通状态一样周期查询；
 * - App 启动且泵已连接时读一次，进入「安全限制」页时再读一次；
 * - 三个大剂量入口（大剂量、向导、定时）都从这里取有效上限，不再各自发请求。
 *
 * 缓存只保存泵侧实际值，读取时 <=0 视为无效并回落机型能力档案。
 */
object PumpSafetyLimits {

    /**
     * App 进程内只允许启动刷新一次。
     *
     * 这里用进程级闩锁而不是 Activity 级：旋转屏幕 / 重进 Activity 不算“启动 App”，
     * 不应重复发请求。进程被杀后对象重建，下一次启动自然会重新读一次。
     */
    @Volatile
    private var startupRefreshConsumed = false

    /**
     * 需要启动刷新时返回 true，并把本次进程的额度用掉。
     * 调用方只有在泵已连接时才应调用；未连接不要消耗额度。
     */
    fun consumeStartupRefresh(): Boolean = synchronized(this) {
        if (startupRefreshConsumed) {
            false
        } else {
            startupRefreshConsumed = true
            true
        }
    }

    fun maxBolusMilliunits(context: Context): Int? =
        PumppanPrefs.pumpMaxBolusMilliunits(context)

    fun maxBasalMilliunits(context: Context): Long? =
        PumppanPrefs.pumpMaxBasalMilliunits(context)

    /** 把泵侧 Max Bolus 写入缓存；<=0 不覆盖旧值。 */
    fun recordMaxBolus(context: Context, response: GlobalMaxBolusSettingsResponse) {
        val value = response.maxBolus
        if (value > 0) {
            PumppanPrefs.setPumpMaxBolusMilliunits(context, value)
        }
    }

    /** 把泵侧 Max Basal 写入缓存；<=0 不覆盖旧值。 */
    fun recordMaxBasal(context: Context, response: BasalLimitSettingsResponse) {
        val value = response.basalLimit
        if (value > 0) {
            PumppanPrefs.setPumpMaxBasalMilliunits(context, value)
        }
    }

    /**
     * 计算当前有效的 [BolusLimits]。
     *
     * 缓存已存在时**优先用缓存**：DataStore 里的响应可能在换泵 / 重连后仍是旧值，
     * 直接拿它当“实时值”会短暂放宽上限。缓存由启动查询与安全限制页写入，
     * 写入时就来自真实响应；缓存缺失时才退回本次传入的 [liveMaxBolus]。
     */
    fun effectiveBolusLimits(
        context: Context,
        base: BolusLimits,
        liveMaxBolus: Int? = null,
    ): BolusLimits {
        val pumpMax = maxBolusMilliunits(context) ?: liveMaxBolus?.takeIf { it > 0 }
        return base.withPumpMaxBolus(pumpMax)
    }

    /**
     * 临基校验用的有效 Max Basal，单位 milliunits/hr。
     *
     * 与 [effectiveBolusLimits] 同一口径：优先用缓存，缓存缺失才退回本次 DataStore 的响应。
     * 临基页面只在缓存缺失时补查一次，不把安全上限变成周期查询。
     */
    fun effectiveMaxBasalMilliunits(
        context: Context,
        liveMaxBasal: Long? = null,
    ): Long? =
        maxBasalMilliunits(context) ?: liveMaxBasal?.takeIf { it > 0 }
}
