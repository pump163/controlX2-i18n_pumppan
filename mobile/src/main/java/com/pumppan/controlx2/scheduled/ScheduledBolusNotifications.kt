package com.pumppan.controlx2.scheduled

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
 * 定时大剂量的**单条链级通知**（2026-11-20 简化口径）。
 *
 * - 整条链只用一个固定 ID（[NOTIFICATION_ID]），状态变化时原地改文案，不再为每笔另发通知；
 * - 始终带「取消预约」动作，锁屏也能用；
 * - 点通知只回 App 的定时页，**不把点通知等同于确认**。
 *
 * 先做最小版本：文案随状态切换 + 直接取消；到点发声等后续再补。
 */
object ScheduledBolusNotifications {

    // 旧通道 `scheduled_bolus` 实测在部分 ROM 上不展示，改用登记过的定时进度通道。
    // LOW：不响不震，但保留展开样式和动作按钮。整条链只用这一条独立通知，
    // 状态变化时原地切换文案与可用动作；当前先做最小实现（文案 + 取消）。
    const val CHANNEL_ID = NotificationRegistry.SCHEDULED_PROGRESS_CHANNEL_ID
    const val NOTIFICATION_ID = NotificationRegistry.SCHEDULED_CHAIN_NOTIFICATION_ID

    /** 旧版每笔到点通知的 ID 基数；保留只用于清理升级前的残留通知。 */
    private const val LEGACY_DUE_ALERT_ID_BASE = 4300
    private const val LEGACY_MAX_LINKS = 8

    private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.scheduled_bolus_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.scheduled_bolus_channel_name)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 按链快照渲染唯一一条通知。
     *
     * `IDLE`/终态不渲染：`IDLE` 还没发起，终态由 [cancel] 统一撤掉，避免留下过期文案。
     */
    fun showChain(context: Context, snapshot: ScheduledBolusChain.Snapshot) {
        if (snapshot.state == ScheduledBolusChain.State.IDLE || snapshot.isTerminal) {
            cancel(context)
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

        show(context, title, text)
    }

    private fun show(context: Context, title: String, text: String) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_SCHEDULED, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, ScheduledBolusReceiver::class.java)
                .setAction(ScheduledBolusAlarms.ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .addAction(0, context.getString(R.string.scheduled_bolus_action_cancel), cancel)

        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build()) }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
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

    private fun clockText(atMillis: Long): String =
        Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault()).format(clockFormat)

    private fun doseText(milliunits: Long): String =
        String.format(Locale.US, "%.2f", milliunits / 1000.0)

    /** 从通知进入 App 时用于定位到预约界面；当前只作标记，不改变导航。 */
    const val EXTRA_OPEN_SCHEDULED = "pumppan.open_scheduled"
}
