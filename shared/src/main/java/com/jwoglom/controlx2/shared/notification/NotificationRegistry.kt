package com.jwoglom.controlx2.shared.notification

/**
 * 通知域的唯一常量表。
 *
 * 这里只放“行为结构”：通道 ID、通知 ID、requestCode 预留、默认策略 key。
 * 通道 importance 创建后不可改，所以不放配置；通知 ID / requestCode 放这里，
 * 避免各业务文件再各自硬编码一套。
 */
object NotificationRegistry {

    // ---- 现有通道（改动前先确认没有第二条创建路径） ----
    // v2 建成了 IMPORTANCE_MIN，系统/MIUI 会把常驻通知折叠成纯“静默”样式，
    // 快捷按钮虽然已经 addAction 也点不出来。通道重要级别创建后不可改，
    // 因此升到 v3 并用 LOW：仍然不响不震，但保留展开与动作按钮。
    const val SERVICE_CHANNEL_ID = "controlx2.service.v3"
    const val CLIENT_SERVICE_CHANNEL_ID = "ControlX2 Client Service"
    const val LEGACY_BACKGROUND_CHANNEL_ID = "ControlX2 Background Notification"
    const val BOLUS_LEGACY_CHANNEL_ID = "Confirm Bolus"
    const val BOLUS_PROGRESS_CHANNEL_ID = "pumppan_bolus_v2"
    /** 旧定时链通道：实测没有起到通知作用，不迁移、不兼容；新链用 SCHEDULED_PROGRESS_CHANNEL_ID。 */
    const val LEGACY_SCHEDULED_BOLUS_CHANNEL_ID = "scheduled_bolus"
    const val APP_UPDATE_CHANNEL_ID = "ControlX2 App Updates"

    // ---- P1 预留通道：先登记，创建动作仍由对应 renderer 负责 ----
    /** 临床 Critical：HIGH、声音/震动/heads-up；只有确认的临床异常才允许使用。 */
    const val CLINICAL_ALERT_CHANNEL_ID = "controlx2.clinical.v1"
    /** 临床 Warning：LOW、静默；用于 UNKNOWN 满 60s 等「需要核对但不必打断」的状态。 */
    const val CLINICAL_WARNING_CHANNEL_ID = "controlx2.clinical.warning.v1"
    const val SCHEDULED_PROGRESS_CHANNEL_ID = "controlx2.scheduled.progress.v1"

    // ---- 现有通知 ID ----
    const val SERVICE_NOTIFICATION_ID = 1
    const val CLIENT_SERVICE_NOTIFICATION_ID = 2
    const val APP_UPDATE_NOTIFICATION_ID = 100
    const val BOLUS_V2_NOTIFICATION_ID = 3001
    const val SCHEDULED_CHAIN_NOTIFICATION_ID = 4102
    const val SCHEDULED_DUE_NOTIFICATION_ID_BASE = 4300

    // ---- P1 预留 ID：与 3001 / 4102 / 4300+ 不冲突 ----
    const val BOLUS_CLINICAL_NOTIFICATION_ID = 3100

    // ---- 策略 key ----
    const val KEY_SERVICE_FOREGROUND = "service.foreground"
    const val KEY_CONNECTION_ALERT = "connection.alert"
    const val KEY_BOLUS_PROGRESS = "bolus.progress"
    const val KEY_BOLUS_FAILURE = "bolus.failure"
    const val KEY_BOLUS_UNKNOWN = "bolus.unknown"
    const val KEY_SCHEDULED_PROGRESS = "scheduled.progress"
    const val KEY_SCHEDULED_DUE = "scheduled.due"
    const val KEY_UPDATE_APP = "update.app"
    const val KEY_MAINTENANCE = "maintenance"
    const val KEY_NOISE_QUERY = "noise.query"

    val DEFAULT_THRESHOLDS = NotificationThresholds()

    val DEFAULT_SERVICE = ServiceNotificationPolicy()

    /**
     * 内置默认表。配置缺 key 时用这里的值，未知 key 会被解析器拒绝。
     * 新增通知必须同时在这里登记 key，不能只往 JSON 里塞。
     */
    val DEFAULT_ENTRIES: Map<String, NotificationSpec> = linkedMapOf(
        KEY_SERVICE_FOREGROUND to NotificationSpec(
            key = KEY_SERVICE_FOREGROUND,
            family = NotificationFamily.SERVICE,
            level = NotificationLevel.L0,
            enabled = true,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 0L,
            textKey = DEFAULT_SERVICE.textKey,
            actions = setOf(
                NotificationAction.OPEN_APP,
                NotificationAction.OPEN_BOLUS,
                NotificationAction.OPEN_TEMP_RATE,
            ),
        ),
        KEY_CONNECTION_ALERT to NotificationSpec(
            key = KEY_CONNECTION_ALERT,
            family = NotificationFamily.GENERAL,
            level = NotificationLevel.L3,
            enabled = false,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 0L,
            actions = setOf(NotificationAction.OPEN_APP),
        ),
        KEY_BOLUS_PROGRESS to NotificationSpec(
            key = KEY_BOLUS_PROGRESS,
            family = NotificationFamily.PROGRESS,
            level = NotificationLevel.L1,
            enabled = true,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 600_000L,
            actions = setOf(
                NotificationAction.OPEN_APP,
                NotificationAction.CANCEL_BOLUS,
            ),
        ),
        KEY_BOLUS_FAILURE to NotificationSpec(
            key = KEY_BOLUS_FAILURE,
            family = NotificationFamily.CLINICAL,
            level = NotificationLevel.L2,
            severity = NotificationSeverity.CRITICAL,
            enabled = true,
            interrupt = NotificationInterrupt.ALARM_UNTIL_ACK,
            terminalTtlMs = 0L,
            actions = setOf(
                NotificationAction.OPEN_APP,
                NotificationAction.DISMISS,
            ),
        ),
        KEY_BOLUS_UNKNOWN to NotificationSpec(
            key = KEY_BOLUS_UNKNOWN,
            family = NotificationFamily.CLINICAL,
            level = NotificationLevel.L2,
            severity = NotificationSeverity.WARNING,
            enabled = true,
            interrupt = NotificationInterrupt.NONE,
            latchUntilResolved = true,
            terminalTtlMs = 600_000L,
            warnUnknownMs = 60_000L,
            criticalUnknownMs = 180_000L,
            actions = setOf(
                NotificationAction.OPEN_APP,
                NotificationAction.ACK_UNKNOWN,
            ),
        ),
        KEY_SCHEDULED_PROGRESS to NotificationSpec(
            key = KEY_SCHEDULED_PROGRESS,
            family = NotificationFamily.PROGRESS,
            level = NotificationLevel.L1,
            enabled = true,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 600_000L,
            actions = setOf(
                NotificationAction.OPEN_APP,
                NotificationAction.OPEN_SCHEDULED,
                NotificationAction.CANCEL_BOLUS,
            ),
        ),
        KEY_SCHEDULED_DUE to NotificationSpec(
            key = KEY_SCHEDULED_DUE,
            family = NotificationFamily.PROGRESS,
            level = NotificationLevel.L1,
            enabled = true,
            interrupt = NotificationInterrupt.ALERT_ONCE,
            terminalTtlMs = 600_000L,
            dueGraceMs = 60_000L,
            dueCriticalMs = 300_000L,
            actions = setOf(
                NotificationAction.OPEN_APP,
                NotificationAction.OPEN_SCHEDULED,
            ),
        ),
        KEY_UPDATE_APP to NotificationSpec(
            key = KEY_UPDATE_APP,
            family = NotificationFamily.GENERAL,
            level = NotificationLevel.L3,
            enabled = true,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 600_000L,
            actions = setOf(NotificationAction.OPEN_APP),
        ),
        KEY_MAINTENANCE to NotificationSpec(
            key = KEY_MAINTENANCE,
            family = NotificationFamily.GENERAL,
            level = NotificationLevel.L3,
            enabled = true,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 600_000L,
            actions = setOf(NotificationAction.OPEN_APP),
        ),
        KEY_NOISE_QUERY to NotificationSpec(
            key = KEY_NOISE_QUERY,
            family = NotificationFamily.NOISE,
            level = NotificationLevel.L4,
            enabled = false,
            interrupt = NotificationInterrupt.NONE,
            terminalTtlMs = 0L,
        ),
    )

    val KNOWN_KEYS: Set<String> = DEFAULT_ENTRIES.keys
}
