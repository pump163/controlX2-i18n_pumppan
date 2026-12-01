package com.pumppan.controlx2.scheduled

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.jwoglom.controlx2.MainActivity

/**
 * 定时大剂量的时间宿主：**`AlarmManager` + `BroadcastReceiver`**（用户 2026-11-12 选定）。
 *
 * 选它而不是前台服务的原因：预约粒度是「分钟级」，不需要常驻进程；
 * 活跃链只存在内存，进程被杀/重启后不恢复、不补发，只清理遗留闹钟。
 *
 * 主链 TICK 与后续笔 REMINDER 都走 `setAlarmClock`：它在 Doze、厂商待机和通知
 * 优先级上都高于普通 `setExactAndAllowWhileIdle`；MIUI 待机下普通精确闹钟会被
 * 批量压批（实测延迟约 2 分钟），alarmClock 不被压批。
 */
object ScheduledBolusAlarms {

    const val ACTION_TICK = "com.pumppan.controlx2.scheduled.action.TICK"
    const val ACTION_CANCEL = "com.pumppan.controlx2.scheduled.action.CANCEL"
    const val ACTION_CONFIRM = "com.pumppan.controlx2.scheduled.action.CONFIRM"
    const val ACTION_SECOND_CONFIRM = "com.pumppan.controlx2.scheduled.action.SECOND_CONFIRM"
    const val ACTION_REMINDER = "com.pumppan.controlx2.scheduled.action.REMINDER"

    private const val REQUEST_OPEN = 4100
    private const val REQUEST_TICK = 4101
    private const val REQUEST_REMINDER_BASE = 4121
    const val EXTRA_REMINDER_INDEX = "pumppan.reminder_index"

    /** 在 [atMillis] 触发一次 [ACTION_TICK]；同一时刻只有一个待触发闹钟（新排程覆盖旧的）。 */
    fun schedule(context: Context, atMillis: Long, now: Long = System.currentTimeMillis()) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = maxOf(atMillis, now + 1_000L)
        val pending = pending(context)
        val info = AlarmManager.AlarmClockInfo(triggerAt, openPendingIntent(context))
        manager.setAlarmClock(info, pending)
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context))
    }

    /**
     * 为后续笔安排独立提醒；索引 0/1 对应链内第 2/3 笔。
     *
     * 与主链 TICK 同级走 `setAlarmClock`：普通 `setExactAndAllowWhileIdle` 在 MIUI 待机下
     * 会被批量延后（实测息屏累积、亮屏后才派发，延迟约 2 分钟）；alarmClock 在
     * Doze / 厂商待机里都不被压批，代价是会在系统时钟列表留一条提醒条目。
     */
    fun scheduleReminder(context: Context, index: Int, atMillis: Long, now: Long = System.currentTimeMillis()) {
        if (index < 0) return
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = maxOf(atMillis, now + 1_000L)
        val pending = reminderPending(context, index)
        val info = AlarmManager.AlarmClockInfo(triggerAt, openPendingIntent(context))
        manager.setAlarmClock(info, pending)
    }

    fun cancelReminder(context: Context, index: Int) {
        context.getSystemService(AlarmManager::class.java)?.cancel(reminderPending(context, index))
    }

    fun cancelReminders(context: Context, count: Int = 2) {
        for (index in 0 until count) cancelReminder(context, index)
    }

    private fun pending(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_TICK,
            Intent(context, ScheduledBolusReceiver::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ScheduledBolusNotifications.EXTRA_OPEN_SCHEDULED, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun reminderPending(context: Context, index: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_REMINDER_BASE + index,
            Intent(context, ScheduledBolusReceiver::class.java)
                .setAction(ACTION_REMINDER)
                .putExtra(EXTRA_REMINDER_INDEX, index),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
