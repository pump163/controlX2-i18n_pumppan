package com.pumppan.controlx2.scheduled

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 定时大剂量的闹钟入口（用户 2026-11-12 选定的宿主）。
 *
 * 只做状态机入口：推进闹钟、取消、第一次确认与第二次确认。
 * 到点后的真正发送由 [ScheduledBolusRuntime] 在进程级发送器里完成
 * （Application 已注册），本接收器不直接拼 `-98`；确认模式下未确认到点即由状态机作废。
 */
class ScheduledBolusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ScheduledBolusAlarms.ACTION_TICK -> ScheduledBolusRuntime.tick(context)
            ScheduledBolusAlarms.ACTION_CANCEL -> ScheduledBolusRuntime.cancel(context)
            ScheduledBolusAlarms.ACTION_CONFIRM -> ScheduledBolusRuntime.confirm(context)
            ScheduledBolusAlarms.ACTION_SECOND_CONFIRM -> ScheduledBolusRuntime.secondConfirm(context)
            ScheduledBolusAlarms.ACTION_REMINDER -> ScheduledBolusRuntime.showReminder(
                context,
                intent.getIntExtra(ScheduledBolusAlarms.EXTRA_REMINDER_INDEX, -1),
            )
        }
    }
}
