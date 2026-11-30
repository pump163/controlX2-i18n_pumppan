package com.pumppan.controlx2.scheduled

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.notification.NotificationRegistry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 定时大剂量的**单条链级通知**。
 *
 * - 进度态使用静默进度通知；确认态切换到独立 HIGH 确认通知；
 * - 确认态在通知上提供第一次/第二次确认，点通知本身不等于确认；
 * - 终态保留一条可查看的完成/中止提示，不再立即撤回。
 */
object ScheduledBolusNotifications {

    private const val REQUEST_OPEN = 0
    private const val REQUEST_CANCEL = 1
    private const val REQUEST_CONFIRM = 2
    private const val REQUEST_SECOND_CONFIRM = 3
    private const val TERMINAL_TTL_MS = 600_000L

    private const val PROGRESS_CHANNEL_ID = NotificationRegistry.SCHEDULED_PROGRESS_CHANNEL_ID
    private const val CONFIRM_CHANNEL_ID = NotificationRegistry.SCHEDULED_CONFIRM_CHANNEL_ID
    private const val PROGRESS_NOTIFICATION_ID = NotificationRegistry.SCHEDULED_CHAIN_NOTIFICATION_ID
    private const val CONFIRM_NOTIFICATION_ID = NotificationRegistry.SCHEDULED_CONFIRM_NOTIFICATION_ID
    private const val REMINDER_CHANNEL_ID = NotificationRegistry.SCHEDULED_REMINDER_CHANNEL_ID
    private const val REMINDER_ID_BASE = NotificationRegistry.SCHEDULED_REMINDER_NOTIFICATION_ID_BASE

    /** 旧版每笔到点通知的 ID 基数；保留只用于清理升级前的残留通知。 */
    private const val LEGACY_DUE_ALERT_ID_BASE = 4300
    private const val LEGACY_MAX_LINKS = 8

    private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

    private fun ensureProgressChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            context.getString(R.string.scheduled_progress_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.scheduled_progress_channel_name)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setBypassDnd(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureConfirmChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val alarmSound = RingtoneManager.getActualDefaultRingtoneUri(
            context,
            RingtoneManager.TYPE_ALARM,
        )
        val channel = NotificationChannel(
            CONFIRM_CHANNEL_ID,
            context.getString(R.string.scheduled_confirm_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.scheduled_confirm_channel_name)
            setShowBadge(true)
            enableVibration(true)
            enableLights(true)
            setSound(alarmSound, audioAttributes)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            // 尚未申请 ACCESS_NOTIFICATION_POLICY；这里不承诺穿透勿扰。
            setBypassDnd(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureReminderChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            REMINDER_CHANNEL_ID,
            context.getString(R.string.scheduled_reminder_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.scheduled_reminder_channel_name)
            setShowBadge(true)
            enableVibration(false)
            enableLights(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** 按链快照渲染唯一一条运行通知；`IDLE` 不渲染，终态走 [showTerminal]。 */
    fun showChain(context: Context, snapshot: ScheduledBolusChain.Snapshot) {
        if (snapshot.state == ScheduledBolusChain.State.IDLE) {
            cancel(context)
            return
        }
        if (snapshot.isTerminal) {
            showTerminal(context, snapshot, snapshot.abortReason)
            return
        }

        val human = snapshot.index + 2
        val total = snapshot.runs.size + 1
        val dose = doseText(snapshot.currentDoseMilliunits)
        val due = clockText(snapshot.dueAtMillis)

        val (title, text) = when (snapshot.state) {
            ScheduledBolusChain.State.COUNTING -> {
                context.getString(R.string.scheduled_notif_counting_title, human, total) to
                    context.getString(R.string.scheduled_notif_counting_text, due, dose)
            }

            ScheduledBolusChain.State.NOTIFIED -> {
                context.getString(R.string.scheduled_notif_locked_title, human, total) to
                    context.getString(R.string.scheduled_notif_auto_text, due, dose)
            }

            ScheduledBolusChain.State.ALERTING -> {
                context.getString(R.string.scheduled_notif_confirm_title, human, total) to
                    context.getString(R.string.scheduled_notif_confirm_text, due)
            }

            ScheduledBolusChain.State.WARNING -> {
                context.getString(R.string.scheduled_notif_warning_title, human) to
                    context.getString(R.string.scheduled_notif_warning_text, due, dose)
            }

            ScheduledBolusChain.State.ARMED -> {
                context.getString(R.string.scheduled_notif_armed_title, human) to
                    context.getString(R.string.scheduled_notif_armed_text, due, dose)
            }

            ScheduledBolusChain.State.SENDING -> {
                context.getString(R.string.scheduled_notif_sending_title, human) to
                    context.getString(R.string.scheduled_notif_sending_text, dose)
            }

            ScheduledBolusChain.State.ACTIVE -> {
                context.getString(R.string.scheduled_notif_active_title, human) to
                    context.getString(R.string.scheduled_notif_active_text, dose)
            }

            else -> return
        }

        when (snapshot.state) {
            ScheduledBolusChain.State.ALERTING,
            ScheduledBolusChain.State.WARNING -> showConfirm(context, snapshot.state, title, text)
            else -> showProgress(context, snapshot.state, title, text)
        }
    }

    /** 终态提示：完成保留「完成于 HH:mm」，中止保留原因；用户手动关闭或超时后清除。 */
    fun showTerminal(
        context: Context,
        snapshot: ScheduledBolusChain.Snapshot,
        reason: ScheduledBolusChain.AbortReason?,
    ) {
        ensureProgressChannel(context)
        cancelConfirm(context)
        val open = openPendingIntent(context)
        val (title, text) = if (snapshot.state == ScheduledBolusChain.State.DONE) {
            val finishedAt = snapshot.runs.lastOrNull()
                ?.let { it.startedAtMillis ?: it.sentAtMillis }
                ?: System.currentTimeMillis()
            context.getString(R.string.scheduled_notif_done_title) to
                context.getString(R.string.scheduled_notif_done_text, clockText(finishedAt))
        } else {
            context.getString(R.string.scheduled_notif_aborted_title) to
                context.getString(R.string.scheduled_notif_aborted_text, abortReasonText(context, reason))
        }

        val builder = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setTimeoutAfter(TERMINAL_TTL_MS)

        runCatching { NotificationManagerCompat.from(context).notify(PROGRESS_NOTIFICATION_ID, builder.build()) }
    }

    private fun showProgress(
        context: Context,
        state: ScheduledBolusChain.State,
        title: String,
        text: String,
    ) {
        ensureProgressChannel(context)
        cancelConfirm(context)
        val open = openPendingIntent(context)
        val cancel = broadcastPendingIntent(
            context,
            ScheduledBolusAlarms.ACTION_CANCEL,
            REQUEST_CANCEL,
        )

        val builder = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

        builder.addAction(0, context.getString(R.string.scheduled_bolus_action_cancel), cancel)

        runCatching { NotificationManagerCompat.from(context).notify(PROGRESS_NOTIFICATION_ID, builder.build()) }
    }

    private fun showConfirm(
        context: Context,
        state: ScheduledBolusChain.State,
        title: String,
        text: String,
    ) {
        ensureConfirmChannel(context)
        cancelProgress(context)
        val open = openPendingIntent(context)
        val cancel = broadcastPendingIntent(
            context,
            ScheduledBolusAlarms.ACTION_CANCEL,
            REQUEST_CANCEL,
        )
        val confirm = broadcastPendingIntent(
            context,
            ScheduledBolusAlarms.ACTION_CONFIRM,
            REQUEST_CONFIRM,
        )
        val secondConfirm = broadcastPendingIntent(
            context,
            ScheduledBolusAlarms.ACTION_SECOND_CONFIRM,
            REQUEST_SECOND_CONFIRM,
        )

        val builder = NotificationCompat.Builder(context, CONFIRM_CHANNEL_ID)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)

        when (state) {
            ScheduledBolusChain.State.ALERTING -> builder.addAction(
                0,
                context.getString(R.string.scheduled_bolus_action_confirm),
                confirm,
            )
            ScheduledBolusChain.State.WARNING -> builder.addAction(
                0,
                context.getString(R.string.scheduled_bolus_action_second_confirm),
                secondConfirm,
            )
            else -> Unit
        }
        builder.addAction(0, context.getString(R.string.scheduled_bolus_action_cancel), cancel)

        runCatching { NotificationManagerCompat.from(context).notify(CONFIRM_NOTIFICATION_ID, builder.build()) }
    }

    private fun openPendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_OPEN,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_SCHEDULED, true)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun broadcastPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, ScheduledBolusReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun cancel(context: Context) {
        cancelProgress(context)
        cancelConfirm(context)
    }

    private fun cancelProgress(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(PROGRESS_NOTIFICATION_ID) }
    }

    private fun cancelConfirm(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(CONFIRM_NOTIFICATION_ID) }
    }

    /** 展示后续笔的独立提醒；不是胰岛素确认动作，不携带确认/取消按钮。 */
    fun showReminder(
        context: Context,
        snapshot: ScheduledBolusChain.Snapshot,
        index: Int,
    ) {
        val run = snapshot.runs.getOrNull(index) ?: return
        val reminder = run.link.reminder ?: return
        val atMillis = reminder.absoluteAtMillis
            ?: reminder.offsetAfterStartMs?.let { offset ->
                run.startedAtMillis?.let { it + offset }
            } ?: return
        ensureReminderChannel(context)
        val ttlMs = ScheduledBolusConfig.load(context).reminderTtlMs
        val title = context.getString(R.string.scheduled_reminder_title)
        val text = context.getString(
            R.string.scheduled_reminder_text,
            index + 2,
            doseText(run.link.doseMilliunits),
            clockText(atMillis),
        )
        val builder = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openPendingIntent(context))
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setTimeoutAfter(ttlMs)

        runCatching {
            NotificationManagerCompat.from(context).notify(REMINDER_ID_BASE + index, builder.build())
        }
    }

    fun cancelReminders(context: Context) {
        for (index in 0 until 2) {
            runCatching {
                NotificationManagerCompat.from(context).cancel(REMINDER_ID_BASE + index)
            }
        }
    }

    /** 清理旧版「每笔到点」通知的残留；新实现不再创建这些 ID。 */
    fun cancelLegacyDue(context: Context) {
        for (i in 0 until LEGACY_MAX_LINKS) {
            runCatching {
                NotificationManagerCompat.from(context)
                    .cancel(LEGACY_DUE_ALERT_ID_BASE + i)
            }
        }
    }

    private fun abortReasonText(
        context: Context,
        reason: ScheduledBolusChain.AbortReason?,
    ): String = when (reason) {
        ScheduledBolusChain.AbortReason.USER_CANCELLED -> context.getString(R.string.scheduled_abort_user_cancelled)
        ScheduledBolusChain.AbortReason.CONFIRM_TIMEOUT -> context.getString(R.string.scheduled_abort_confirm_timeout)
        ScheduledBolusChain.AbortReason.MISSED -> context.getString(R.string.scheduled_abort_missed)
        ScheduledBolusChain.AbortReason.LINK_LOSS -> context.getString(R.string.scheduled_abort_link_loss)
        ScheduledBolusChain.AbortReason.FOREIGN_BOLUS -> context.getString(R.string.scheduled_abort_foreign_bolus)
        ScheduledBolusChain.AbortReason.PUMP_ABORTED -> context.getString(R.string.scheduled_abort_pump_aborted)
        ScheduledBolusChain.AbortReason.SEND_FAILED -> context.getString(R.string.scheduled_abort_send_failed)
        ScheduledBolusChain.AbortReason.SEND_UNKNOWN -> context.getString(R.string.scheduled_abort_send_unknown)
        ScheduledBolusChain.AbortReason.GRACE_EXPIRED -> context.getString(R.string.scheduled_abort_grace_expired)
        ScheduledBolusChain.AbortReason.FEATURE_DISABLED -> context.getString(R.string.scheduled_abort_feature_disabled)
        ScheduledBolusChain.AbortReason.CROSSES_MIDNIGHT -> context.getString(R.string.scheduled_abort_crosses_midnight)
        ScheduledBolusChain.AbortReason.PREFLIGHT_FAILED -> context.getString(R.string.scheduled_abort_preflight_failed)
        ScheduledBolusChain.AbortReason.PREFLIGHT_TIMEOUT -> context.getString(R.string.scheduled_abort_preflight_timeout)
        ScheduledBolusChain.AbortReason.INTERVAL_TOO_SHORT -> context.getString(R.string.scheduled_abort_interval_short)
        null -> context.getString(R.string.scheduled_abort_unknown)
    }

    private fun clockText(atMillis: Long): String =
        Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault()).format(clockFormat)

    private fun doseText(milliunits: Long): String =
        String.format(Locale.US, "%.2f", milliunits / 1000.0)

    /** 从通知进入 App 时携带；MainActivity 据此定位到大剂量分区的「定时」标签。 */
    const val EXTRA_OPEN_SCHEDULED = "pumppan.open_scheduled"
}
