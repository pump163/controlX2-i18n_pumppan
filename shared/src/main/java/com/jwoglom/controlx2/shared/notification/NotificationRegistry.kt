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
    // v2 建成了 IMPORTANCE_MIN，MIUI 会把常驻通知折叠成纯“静默”样式，快捷按钮点不出来。
    // v3 用 LOW，仍被 MIUI 当成低重要性通知、收起态不渲染 action；通道重要级别创建后不可改，
    // 因此迁到 v4：DEFAULT + 无声音/无震动，按普通通知展示动作按钮，但不打断。
    const val SERVICE_CHANNEL_ID = "controlx2.service.v4"
    /**
     * 常驻通知的独立分组键。
     *
     * Android 7+（以及 MIUI）会把同应用未指定 group 的多条通知自动并组，
     * 折叠态只显示组摘要，常驻通知上的 action 按钮就不会渲染。
     * 给常驻通知固定一个独立 group key，使它不参与自动并组，
     * 与 media FGS 通知规避自动分组的做法一致。
     */
    const val SERVICE_NOTIFICATION_GROUP = "controlx2.service.foreground"
    /** 旧 v3 服务通道：importance=LOW 且无法原地升级，启动时删除后改用 v4。 */
    const val LEGACY_SERVICE_CHANNEL_ID = "controlx2.service.v3"
    /** 更旧的 v2 服务通道：IMPORTANCE_MIN，启动时一并清理。 */
    const val LEGACY_SERVICE_V2_CHANNEL_ID = "controlx2.service.v2"
    const val CLIENT_SERVICE_CHANNEL_ID = "ControlX2 Client Service"
    /** 旧上游服务通道：手机端已无创建点，启动时删除；手表端是另一个包，不受影响。 */
    const val LEGACY_BACKGROUND_CHANNEL_ID = "ControlX2 Background Notification"
    const val BOLUS_LEGACY_CHANNEL_ID = "Confirm Bolus"
    const val BOLUS_PROGRESS_CHANNEL_ID = "pumppan_bolus_v2"
    /** 旧定时链通道：实测没有起到通知作用，已无创建点；启动时删除。 */
    const val LEGACY_SCHEDULED_BOLUS_CHANNEL_ID = "scheduled_bolus"
    const val APP_UPDATE_CHANNEL_ID = "ControlX2 App Updates"

    // ---- P1 预留通道：先登记，创建动作仍由对应 renderer 负责 ----
    /** 临床 Critical：HIGH、声音/震动/heads-up；只有确认的临床异常才允许使用。 */
    const val CLINICAL_ALERT_CHANNEL_ID = "controlx2.clinical.v1"
    /** 临床 Warning：LOW、静默；用于 UNKNOWN 满 60s 等「需要核对但不必打断」的状态。 */
    const val CLINICAL_WARNING_CHANNEL_ID = "controlx2.clinical.warning.v1"
    /** 旧定时进度通道：LOW 重要性无法在确认窗 heads-up，启动时清理。 */
    const val LEGACY_SCHEDULED_PROGRESS_CHANNEL_ID = "controlx2.scheduled.progress.v1"
    /** 旧定时混合通道：进度/取消/两次确认共用 HIGH，启动时清理。 */
    const val LEGACY_SCHEDULED_ALERT_CHANNEL_ID = "controlx2.scheduled.alert.v1"
    /** 定时链进度通道：静默展示等待、发送中、输注中和终态摘要；事后提醒也并入此通道。 */
    const val SCHEDULED_PROGRESS_CHANNEL_ID = "controlx2.scheduled.progress.v2"
    /** 定时确认通道：HIGH/闹钟用途，只用于两次确认打断。 */
    const val SCHEDULED_CONFIRM_CHANNEL_ID = "controlx2.scheduled.confirm.v1"
    /** 旧后续笔提醒通道：已并入进度通道，启动时清理残留。 */
    const val LEGACY_SCHEDULED_REMINDER_CHANNEL_ID = "controlx2.scheduled.reminder.v1"

    // ---- 现有通知 ID ----
    const val SERVICE_NOTIFICATION_ID = 1
    const val CLIENT_SERVICE_NOTIFICATION_ID = 2
    const val APP_UPDATE_NOTIFICATION_ID = 100
    const val BOLUS_V2_NOTIFICATION_ID = 3001
    const val SCHEDULED_CHAIN_NOTIFICATION_ID = 4102
    const val SCHEDULED_CONFIRM_NOTIFICATION_ID = 4103
    const val SCHEDULED_REMINDER_NOTIFICATION_ID_BASE = 4121

    // ---- P1 预留 ID：与 3001 / 4102 不冲突 ----
    const val BOLUS_CLINICAL_NOTIFICATION_ID = 3100

    // ---- 策略 key ----
    const val KEY_CONNECTION_ALERT = "connection.alert"
    const val KEY_BOLUS_PROGRESS = "bolus.progress"
    const val KEY_BOLUS_FAILURE = "bolus.failure"
    const val KEY_BOLUS_UNKNOWN = "bolus.unknown"
    const val KEY_SCHEDULED_PROGRESS = "scheduled.progress"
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
