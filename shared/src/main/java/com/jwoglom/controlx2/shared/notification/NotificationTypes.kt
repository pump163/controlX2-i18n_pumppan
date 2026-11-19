package com.jwoglom.controlx2.shared.notification

/** 通知族。族本身是行为结构，不放配置；配置只能给已知 key 选族内策略值。 */
enum class NotificationFamily {
    /** 前台服务存活通知，必须常驻。 */
    SERVICE,

    /** 进行中会话（大剂量/定时链），单会话单条、原地变形。 */
    PROGRESS,

    /** 临床报警，只用于大剂量异常；Critical 才允许打断。 */
    CLINICAL,

    /** 通用通知，例如蓝牙断联、更新、维护；不响、不 heads-up。 */
    GENERAL,

    /** 噪声，不发系统通知，只进 App 状态条。 */
    NOISE,
}

/** 通知级别。L0 服务 → L1 进行中 → L2 临床 → L3 通用 → L4 噪声。 */
enum class NotificationLevel {
    L0, L1, L2, L3, L4,
}

/** 临床严重度。只有 CLINICAL 有实际意义，其余族会被强制为 INFO。 */
enum class NotificationSeverity {
    INFO, WARNING, CRITICAL,
}

/** 中断策略。只有 CLINICAL.CRITICAL 允许 ALARM_UNTIL_ACK。 */
enum class NotificationInterrupt {
    NONE, ALERT_ONCE, ALARM_UNTIL_ACK,
}

/** 配置矩阵的平台轴。 */
enum class NotificationPlatform(val key: String) {
    MOBILE("mobile"),
    WEAR("wear"),
}

/** 配置矩阵的型号轴；AUTO 由手机侧映射为 SLIMX2（与 QueryPolicyLoader 口径一致）。 */
enum class NotificationPumpModel(val key: String) {
    SLIMX2("slimx2"),
    MOBI("mobi"),
}

/** 动作注册表的逻辑名；真正的 PendingIntent / requestCode 留在代码里。 */
enum class NotificationAction {
    OPEN_APP,
    OPEN_BOLUS,
    OPEN_TEMP_RATE,
    CANCEL_BOLUS,
    DISMISS,
    ACK_UNKNOWN,
    OPEN_SCHEDULED,
}

/** 本次策略来自资产还是代码兜底。 */
enum class NotificationPolicySource {
    ASSET,
    FALLBACK,
}
