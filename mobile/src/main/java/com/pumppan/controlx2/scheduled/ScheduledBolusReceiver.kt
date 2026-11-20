package com.pumppan.controlx2.scheduled

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 定时大剂量的闹钟入口（用户 2026-11-12 选定的宿主）。
 *
 * 只做两件事：推进状态机（[ScheduledBolusRuntime.tick]）与取消。
 * 到点后的真正发送由 [ScheduledBolusRuntime] 在进程级发送器里完成
 * （Application 已注册），本接收器不直接拼 `-98`；确认模式下未确认到点即由状态机作废。
 */
class ScheduledBolusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ScheduledBolusAlarms.ACTION_TICK -> ScheduledBolusRuntime.tick(context)
            ScheduledBolusAlarms.ACTION_CANCEL -> ScheduledBolusRuntime.cancel(context)
        }
    }
}
