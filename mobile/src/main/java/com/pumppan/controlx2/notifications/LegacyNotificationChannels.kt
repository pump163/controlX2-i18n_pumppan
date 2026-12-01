package com.pumppan.controlx2.notifications

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.jwoglom.controlx2.shared.notification.NotificationRegistry
import timber.log.Timber

/**
 * 启动时清理「已经没有创建点/发送点」的旧通知通道。
 *
 * 只删确认过没有活引用的通道：
 * - `controlx2.service.v3`：importance=LOW 无法原地升级，被 v4 取代；
 * - `controlx2.service.v2`：被 v3 取代；
 * - `ControlX2 Background Notification`：旧上游通道，手机端已不再使用；
 * - `scheduled_bolus` / `controlx2.scheduled.progress.v1` / `controlx2.scheduled.alert.v1`：旧定时链通道，
 *   已拆分为静默进度通道与独立 HIGH 确认通道；
 * - `controlx2.scheduled.reminder.v1`：旧后续笔提醒通道，已并入进度通道。
 *
 * `Confirm Bolus` 仍由 `BolusManager` 使用，不能删。
 *
 * 删除通道会一并清掉用户对该旧通道的设置；旧通道已不再产生通知，
 * 留着只会让 MIUI 的通知类别页出现同名重复项。
 */
object LegacyNotificationChannels {

    private val LEGACY_IDS = listOf(
        NotificationRegistry.LEGACY_SERVICE_CHANNEL_ID,
        NotificationRegistry.LEGACY_SERVICE_V2_CHANNEL_ID,
        NotificationRegistry.LEGACY_BACKGROUND_CHANNEL_ID,
        NotificationRegistry.LEGACY_SCHEDULED_BOLUS_CHANNEL_ID,
        NotificationRegistry.LEGACY_SCHEDULED_PROGRESS_CHANNEL_ID,
        NotificationRegistry.LEGACY_SCHEDULED_ALERT_CHANNEL_ID,
        NotificationRegistry.LEGACY_SCHEDULED_REMINDER_CHANNEL_ID,
    )

    fun deleteOnStartup(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        LEGACY_IDS.forEach { id ->
            if (manager.getNotificationChannel(id) != null) {
                manager.deleteNotificationChannel(id)
                Timber.i("Deleted legacy notification channel: %s", id)
            }
        }
    }
}
