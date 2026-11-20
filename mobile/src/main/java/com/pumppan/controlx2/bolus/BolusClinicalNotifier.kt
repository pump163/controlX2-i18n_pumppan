package com.pumppan.controlx2.bolus

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.notification.NotificationPolicyLoader
import com.jwoglom.controlx2.shared.notification.NotificationRegistry
import com.pumppan.controlx2.bolus.state.BolusDelivery
import com.pumppan.controlx2.bolus.state.BolusDeliveryState
import com.pumppan.controlx2.bolus.state.BolusOutcome
import timber.log.Timber

/**
 * 大剂量「临床提醒」渲染器（P5）。
 *
 * 设计边界（2026-11-19 用户口径）：
 * - **系统通知只当门铃**：不承载剂量、时间、处理动作等细节；
 * - 通知页已有导航角标、警示条目和流水卡，点通知直接把人送过去即可；
 * - 泵拒绝 / 输注失败 / 输注中止立即 Critical；
 * - UNKNOWN 满 `warnUnknownMs`（默认 60s）转静默 Warning，
 *   满 `criticalUnknownMs`（默认 3min）升级为 Critical；
 * - 同一会话只保留一条临床通知，出现时由 [PumppanBolusNotifier] 撤掉 3001。
 *
 * 所有阈值和开关都从 `notification-policy` 的 `bolus.failure` / `bolus.unknown`
 * 读取，业务层不再硬编码时长。
 */
class BolusClinicalNotifier(
    context: Context,
    private val enabled: () -> Boolean,
    private val delivery: () -> BolusDelivery?,
    private val outcome: () -> BolusOutcome,
    /** 已在 3001 上点过「我已核对」：只停止升级，不撤销临床判定的语义。 */
    private val unknownAcknowledged: (BolusDelivery) -> Boolean = { false },
) {
    private val appContext: Context = context.applicationContext
    private val manager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val handler = Handler(Looper.getMainLooper())

    private enum class Severity { NONE, WARNING, CRITICAL }

    private data class Shown(
        val bolusId: Int?,
        val severity: Severity,
        val failure: Boolean,
    )

    private var shown: Shown? = null
    private var scheduledAtMillis: Long = 0L
    private val evaluateRunnable = Runnable {
        scheduledAtMillis = 0L
        evaluate()
    }

    init {
        ensureChannels()
    }

    /**
     * 每次会话快照变化时调用。返回 true 表示临床通知已经接管，
     * 调用方应撤掉普通进度通知 3001，避免同一会话挂两条。
     */
    fun evaluate(): Boolean {
        if (!enabled()) {
            clear()
            return false
        }

        val current = delivery()
        if (current == null) {
            clear()
            return false
        }

        val policy = NotificationPolicyLoader.current()

        // 1) 泵拒绝 / 输注失败 / 输注中止：立即 Critical。
        //    `Failed(fromCancel)` 也走这里：取消未被泵确认，仍可能继续输注。
        val failed = outcome() as? BolusOutcome.Failed
        if (failed != null) {
            if (!policy.spec(NotificationRegistry.KEY_BOLUS_FAILURE).enabled) {
                clear()
                return false
            }
            showFailure(current)
            return true
        }

        // 2) UNKNOWN：60s Warning，3min Critical。
        if (current.state == BolusDeliveryState.UNKNOWN && !current.isFinished) {
            val spec = policy.spec(NotificationRegistry.KEY_BOLUS_UNKNOWN)
            if (!spec.enabled || unknownAcknowledged(current)) {
                clear()
                return false
            }

            val thresholds = policy.thresholdsFor(NotificationRegistry.KEY_BOLUS_UNKNOWN)
            val elapsed = (System.currentTimeMillis() - current.lastEvidenceAtMillis)
                .coerceAtLeast(0L)

            when {
                elapsed >= thresholds.criticalUnknownMs -> {
                    showUnknown(current, Severity.CRITICAL)
                    true
                }

                elapsed >= thresholds.warnUnknownMs -> {
                    showUnknown(current, Severity.WARNING)
                    // 警告态继续排 3 分钟升级，不能等下一次消息回调。
                    scheduleAt(
                        current,
                        thresholds.criticalUnknownMs - elapsed,
                    )
                    true
                }

                else -> {
                    clear()
                    scheduleAt(current, thresholds.warnUnknownMs - elapsed)
                    false
                }
            }
        }

        clear()
        return false
    }

    /** 通知页已接管时撤掉临床通知；保留 3001 的恢复入口。 */
    fun clear() {
        cancelSchedule()
        val previous = shown ?: return
        manager.cancel(NotificationRegistry.BOLUS_CLINICAL_NOTIFICATION_ID)
        shown = null
        Timber.d("bolus-clinical: 撤销 %s", previous)
    }

    private fun showFailure(current: BolusDelivery) {
        val key = Shown(current.bolusId, Severity.CRITICAL, failure = true)
        if (shown == key) return

        post(
            channelId = NotificationRegistry.CLINICAL_ALERT_CHANNEL_ID,
            severity = Severity.CRITICAL,
            title = appContext.getString(R.string.bolus_clinical_failure_title),
            text = appContext.getString(R.string.bolus_clinical_failure_body),
        )
        shown = key
    }

    private fun showUnknown(current: BolusDelivery, severity: Severity) {
        val key = Shown(current.bolusId, severity, failure = false)
        if (shown == key) return

        val title = if (severity == Severity.CRITICAL) {
            R.string.bolus_clinical_unknown_critical_title
        } else {
            R.string.bolus_clinical_unknown_warning_title
        }
        val body = if (severity == Severity.CRITICAL) {
            R.string.bolus_clinical_unknown_critical_body
        } else {
            R.string.bolus_clinical_unknown_warning_body
        }

        post(
            channelId = if (severity == Severity.CRITICAL) {
                NotificationRegistry.CLINICAL_ALERT_CHANNEL_ID
            } else {
                NotificationRegistry.CLINICAL_WARNING_CHANNEL_ID
            },
            severity = severity,
            title = appContext.getString(title),
            text = appContext.getString(body),
        )
        shown = key
    }

    private fun post(
        channelId: String,
        severity: Severity,
        title: String,
        text: String,
    ) {
        val critical = severity == Severity.CRITICAL
        val builder = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.bolus_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openNotificationsPendingIntent())
            .setAutoCancel(true)
            // 同一严重度只提醒一次；从 Warning 升 Critical 时会重新打断一次。
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setShowWhen(false)
            .setCategory(
                if (critical) NotificationCompat.CATEGORY_ALARM
                else NotificationCompat.CATEGORY_STATUS
            )
            .setPriority(
                if (critical) NotificationCompat.PRIORITY_MAX
                else NotificationCompat.PRIORITY_LOW
            )

        if (critical) {
            // 高优先级通道本身带声音/震动；这里显式声明，避免被厂商定制通道覆盖。
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
        } else {
            builder.setSilent(true)
        }

        builder.addAction(
            R.drawable.confirm,
            appContext.getString(R.string.bolus_clinical_action_review),
            openNotificationsPendingIntent(),
        )

        manager.notify(NotificationRegistry.BOLUS_CLINICAL_NOTIFICATION_ID, builder.build())
    }

    /**
     * 直达 App 通知页，而不是只打开首页。通知页已有导航图标、警示条目和流水卡，
     * 系统通知不再重复这些内容。
     */
    private fun openNotificationsPendingIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_NOTIFICATIONS
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            2030,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * 只负责推进「60s → 3min」这一条时间线；进程内的 Handler，
     * 不依赖 ticker（UNKNOWN 后 ticker 会退出）。
     */
    private fun scheduleAt(current: BolusDelivery, delayMillis: Long) {
        if (delayMillis <= 0L) return
        val at = current.lastEvidenceAtMillis + delayMillis
        if (scheduledAtMillis == at) return
        cancelSchedule()
        scheduledAtMillis = at
        handler.postDelayed(evaluateRunnable, delayMillis)
        Timber.d("bolus-clinical: %dms 后复评 bolusId=%s", delayMillis, current.bolusId)
    }

    private fun cancelSchedule() {
        if (scheduledAtMillis == 0L) return
        scheduledAtMillis = 0L
        handler.removeCallbacks(evaluateRunnable)
    }

    private fun ensureChannels() {
        val warning = NotificationChannel(
            NotificationRegistry.CLINICAL_WARNING_CHANNEL_ID,
            appContext.getString(R.string.bolus_clinical_channel_name_warning),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = appContext.getString(R.string.bolus_clinical_channel_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        val critical = NotificationChannel(
            NotificationRegistry.CLINICAL_ALERT_CHANNEL_ID,
            appContext.getString(R.string.bolus_clinical_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = appContext.getString(R.string.bolus_clinical_channel_description)
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(warning)
        manager.createNotificationChannel(critical)
    }
}
