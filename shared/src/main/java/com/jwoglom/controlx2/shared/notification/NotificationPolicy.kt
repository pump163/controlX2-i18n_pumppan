package com.jwoglom.controlx2.shared.notification

/**
 * 单个通知 key 的策略值。
 *
 * `null` 表示“沿用 [NotificationThresholds] 的同名字段”，不是 0。
 * 所有字段都是可配置的策略值；族/通道/ID/动作类型不在这里。
 */
data class NotificationSpec(
    val key: String,
    val family: NotificationFamily,
    val level: NotificationLevel,
    val severity: NotificationSeverity = NotificationSeverity.INFO,
    val enabled: Boolean = true,
    val interrupt: NotificationInterrupt = NotificationInterrupt.NONE,
    /** UNKNOWN 等不确定态是否闩锁到“确认 / 解决”，不随超时自动消失。 */
    val latchUntilResolved: Boolean = false,
    val terminalTtlMs: Long? = null,
    val warnUnknownMs: Long? = null,
    val criticalUnknownMs: Long? = null,
    val textKey: String? = null,
    val actions: Set<NotificationAction> = emptySet(),
)

 /** 公共阈值；单个 key 可在 [NotificationSpec] 里覆盖。 */
data class NotificationThresholds(
    val warnUnknownMs: Long = 60_000L,
    val criticalUnknownMs: Long = 180_000L,
    val terminalTtlMs: Long = 600_000L,
)

/** 常驻通知里由 policy 驱动的行为值。 */
data class ServiceNotificationPolicy(
    /** 大剂量终态副标题在常驻通知上停留的时长；0 = 不显示。 */
    val bolusStatusTtlMs: Long = 30_000L,
)

 /** 解析诊断；与 QueryPolicyLoader 一样，坏字段不阻断启动。 */
data class NotificationPolicyDiagnostics(
    val missingKeys: List<String> = emptyList(),
    val typeMismatch: List<String> = emptyList(),
    val unknownKeys: List<String> = emptyList(),
    val rejected: List<String> = emptyList(),
    val composedFrom: List<String> = emptyList(),
)

 /** 一次启动内生效的通知策略。 */
data class NotificationPolicy(
    val schemaVersion: Int,
    val source: NotificationPolicySource,
    val hash: String,
    val loadedAtMillis: Long,
    val platform: NotificationPlatform,
    val model: NotificationPumpModel,
    val service: ServiceNotificationPolicy,
    val thresholds: NotificationThresholds,
    val entries: Map<String, NotificationSpec>,
    val diagnostics: NotificationPolicyDiagnostics,
) {
    fun spec(key: String): NotificationSpec =
        entries[key] ?: error("unknown notification key: $key")

    /** 全局阈值 + 该 key 的覆盖值。 */
    fun thresholdsFor(key: String): NotificationThresholds {
        val spec = entries[key] ?: return thresholds
        return thresholds.copy(
            warnUnknownMs = spec.warnUnknownMs ?: thresholds.warnUnknownMs,
            criticalUnknownMs = spec.criticalUnknownMs ?: thresholds.criticalUnknownMs,
            terminalTtlMs = spec.terminalTtlMs ?: thresholds.terminalTtlMs,
        )
    }

    fun summary(): String =
        "platform=${platform.key} model=${model.key} source=$source entries=${entries.size} " +
            "from=${diagnostics.composedFrom.joinToString(",")}"
}
