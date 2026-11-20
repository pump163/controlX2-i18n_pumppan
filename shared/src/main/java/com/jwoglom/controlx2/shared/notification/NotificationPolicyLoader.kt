package com.jwoglom.controlx2.shared.notification

import android.content.Context
import java.io.FileNotFoundException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * `assets/notification-policy/` 的读取链路，口径与 [QueryPolicyLoader] 一致：
 *
 * - `base.json` 是公共默认层；
 * - `notification-policy/<platform>/<model>.json` 只写差异，深合并到 base；
 * - 覆盖层缺文件/坏文件 → 继续用 base；base 坏 → 回退代码内默认；
 * - 进程启动读一次，不做热更新；配置改了要重启进程；
 * - 单字段错 → 用默认值并记诊断；结构性错 → 整份拒绝回退；
 * - Critical fail-open：`CLINICAL.CRITICAL` 不能被配置成关闭/静默/降级。
 *
 * 当前 mobile 侧初始化；wear 侧尚未接入，但四格路径与解析器已经共用。
 */
object NotificationPolicyLoader {

    const val BASE_ASSET = "notification-policy/base.json"

    @Volatile
    private var current: NotificationPolicy? = null

    /** 在 Application.onCreate 调用一次；任何异常都在内部消化。 */
    fun initialize(
        context: Context,
        platform: NotificationPlatform,
        model: NotificationPumpModel,
    ) {
        val composed = mutableListOf<String>()
        val overlayErrors = mutableListOf<String>()
        try {
            val baseText = readAsset(context, BASE_ASSET)
            composed += BASE_ASSET
            var root = JSONObject(baseText)

            val overlay = overlayAssetName(platform, model)
            if (assetExists(context, overlay)) {
                try {
                    root = deepMerge(root, JSONObject(readAsset(context, overlay)))
                    composed += overlay
                } catch (t: Throwable) {
                    overlayErrors += "overlay:$overlay:${t.javaClass.simpleName}"
                }
            }

            val parsed = parse(root.toString(), platform, model, System.currentTimeMillis())
            current = parsed.copy(
                diagnostics = parsed.diagnostics.copy(
                    composedFrom = composed,
                    rejected = parsed.diagnostics.rejected + overlayErrors,
                ),
            )
            Timber.i("NotificationPolicyLoader loaded %s", current!!.summary())
        } catch (t: Throwable) {
            val fallback = fallbackPolicy(platform, model, System.currentTimeMillis()).copy(
                diagnostics = NotificationPolicyDiagnostics(
                    rejected = listOf("load:${t.javaClass.simpleName}") + overlayErrors,
                    composedFrom = composed,
                ),
            )
            current = fallback
            Timber.w(t, "NotificationPolicyLoader fell back to built-in policy")
        }
    }

    /** 组合 base 与覆盖层，供 [initialize] 与单测共用。 */
    internal fun compose(baseText: String, overlayTexts: List<String>): String {
        var root = JSONObject(baseText)
        for (text in overlayTexts) root = deepMerge(root, JSONObject(text))
        return root.toString()
    }

    /** 覆盖层路径：`notification-policy/<platform>/<model>.json`。 */
    internal fun overlayAssetName(
        platform: NotificationPlatform,
        model: NotificationPumpModel,
    ): String = "notification-policy/${platform.key}/${model.key}.json"

    /** 供单测直接喂文本；生产路径只经 [initialize]。 */
    internal fun parse(
        text: String,
        platform: NotificationPlatform,
        model: NotificationPumpModel,
        loadedAtMillis: Long,
    ): NotificationPolicy {
        val root = JSONObject(text)
        val diag = Diag()

        val schemaVersion = readInt(
            root, "schemaVersion", 1, 1, 99, diag, "schemaVersion",
        )
        val thresholds = parseThresholds(root.optJSONObject("thresholds"), diag)
        val service = parseService(root.optJSONObject("service"), diag)

        val entries = NotificationRegistry.DEFAULT_ENTRIES.toMutableMap()
        val configured = root.optJSONObject("entries")
        if (configured == null) {
            diag.missingKeys += "entries"
        } else {
            for (key in configured.keys()) {
                val base = NotificationRegistry.DEFAULT_ENTRIES[key]
                if (base == null) {
                    diag.unknownKeys += "entries.$key"
                    continue
                }
                val obj = configured.optJSONObject(key)
                if (obj == null) {
                    diag.typeMismatch += "entries.$key"
                    continue
                }
                entries[key] = parseEntry(base, obj, diag)
            }
        }
        for (key in NotificationRegistry.KNOWN_KEYS) {
            if (configured?.has(key) != true) diag.missingKeys += "entries.$key"
        }

        return NotificationPolicy(
            schemaVersion = schemaVersion,
            source = NotificationPolicySource.ASSET,
            hash = hash(text),
            loadedAtMillis = loadedAtMillis,
            platform = platform,
            model = model,
            service = service,
            thresholds = thresholds,
            entries = entries,
            diagnostics = diag.toDiagnostics(),
        )
    }

    fun current(): NotificationPolicy {
        return current ?: fallbackPolicy(
            NotificationPlatform.MOBILE,
            NotificationPumpModel.SLIMX2,
            0L,
        ).also { current = it }
    }

    // ------------------------------------------------------------------
    // 解析
    // ------------------------------------------------------------------

    private fun parseService(obj: JSONObject?, diag: Diag): ServiceNotificationPolicy {
        val defaults = NotificationRegistry.DEFAULT_SERVICE
        val title = readString(
            obj, "titleKey", defaults.titleKey, diag, "service.titleKey",
        )
        val text = readString(
            obj, "textKey", defaults.textKey, diag, "service.textKey",
        )
        return ServiceNotificationPolicy(
            titleKey = title,
            textKey = text,
            bolusStatusTtlMs = readLong(
                obj, "bolusStatusTtlMs", defaults.bolusStatusTtlMs, 0L, 600_000L,
                diag, "service.bolusStatusTtlMs",
            ),
        )
    }

    private fun parseThresholds(obj: JSONObject?, diag: Diag): NotificationThresholds {
        val d = NotificationRegistry.DEFAULT_THRESHOLDS
        var warn = readLong(
            obj, "warnUnknownMs", d.warnUnknownMs, 1_000L, 3_600_000L,
            diag, "thresholds.warnUnknownMs",
        )
        var critical = readLong(
            obj, "criticalUnknownMs", d.criticalUnknownMs, 1_000L, 3_600_000L,
            diag, "thresholds.criticalUnknownMs",
        )
        if (critical < warn) {
            diag.rejected += "thresholds.criticalUnknownMs<warnUnknownMs"
            critical = warn
        }
        var dueGrace = readLong(
            obj, "dueGraceMs", d.dueGraceMs, 0L, 600_000L,
            diag, "thresholds.dueGraceMs",
        )
        var dueCritical = readLong(
            obj, "dueCriticalMs", d.dueCriticalMs, 0L, 3_600_000L,
            diag, "thresholds.dueCriticalMs",
        )
        if (dueCritical < dueGrace) {
            diag.rejected += "thresholds.dueCriticalMs<dueGraceMs"
            dueCritical = dueGrace
        }
        return NotificationThresholds(
            warnUnknownMs = warn,
            criticalUnknownMs = critical,
            clinicalRepeatMs = readLong(
                obj, "clinicalRepeatMs", d.clinicalRepeatMs, 1_000L, 3_600_000L,
                diag, "thresholds.clinicalRepeatMs",
            ),
            maxClinicalRepeats = readInt(
                obj, "maxClinicalRepeats", d.maxClinicalRepeats, 1, 10,
                diag, "thresholds.maxClinicalRepeats",
            ),
            dueGraceMs = dueGrace,
            dueCriticalMs = dueCritical,
            terminalTtlMs = readLong(
                obj, "terminalTtlMs", d.terminalTtlMs, 0L, 86_400_000L,
                diag, "thresholds.terminalTtlMs",
            ),
        )
    }

    private fun parseEntry(base: NotificationSpec, obj: JSONObject, diag: Diag): NotificationSpec {
        val path = "entries.${base.key}"
        var family = readEnum(obj, "family", base.family, diag, "$path.family")
        if (base.family == NotificationFamily.CLINICAL &&
            family != NotificationFamily.CLINICAL
        ) {
            diag.rejected += "$path.family locked=CLINICAL"
            family = NotificationFamily.CLINICAL
        }

        var level = readEnum(obj, "level", base.level, diag, "$path.level")
        var severity = readEnum(obj, "severity", base.severity, diag, "$path.severity")
        if (family == NotificationFamily.CLINICAL) {
            if (base.severity == NotificationSeverity.CRITICAL &&
                severity != NotificationSeverity.CRITICAL
            ) {
                diag.rejected += "$path.severity locked=CRITICAL"
                severity = NotificationSeverity.CRITICAL
            } else if (severity == NotificationSeverity.INFO) {
                diag.rejected += "$path.severity must be WARNING or CRITICAL"
                severity = NotificationSeverity.WARNING
            }
        } else if (severity != NotificationSeverity.INFO) {
            diag.rejected += "$path.severity forced=INFO for $family"
            severity = NotificationSeverity.INFO
        }

        var enabled = obj.optBoolean("enabled", base.enabled)
        when (family) {
            NotificationFamily.SERVICE,
            NotificationFamily.PROGRESS,
            NotificationFamily.CLINICAL -> if (!enabled) {
                diag.rejected += "$path.enabled locked=true for $family"
                enabled = true
            }
            NotificationFamily.NOISE -> if (enabled) {
                diag.rejected += "$path.enabled forced=false for NOISE"
                enabled = false
            }
            NotificationFamily.GENERAL -> Unit
        }

        var interrupt = readEnum(
            obj, "interrupt", base.interrupt, diag, "$path.interrupt",
        )
        val critical = family == NotificationFamily.CLINICAL &&
            severity == NotificationSeverity.CRITICAL
        if (critical) {
            if (level != NotificationLevel.L2) {
                diag.rejected += "$path.level forced=L2 for CLINICAL.CRITICAL"
                level = NotificationLevel.L2
            }
            enabled = true
            if (interrupt != NotificationInterrupt.ALARM_UNTIL_ACK) {
                diag.rejected += "$path.interrupt forced=ALARM_UNTIL_ACK for CLINICAL.CRITICAL"
                interrupt = NotificationInterrupt.ALARM_UNTIL_ACK
            }
        } else if (family == NotificationFamily.NOISE) {
            if (interrupt != NotificationInterrupt.NONE) {
                diag.rejected += "$path.interrupt forced=NONE for NOISE"
            }
            interrupt = NotificationInterrupt.NONE
            level = NotificationLevel.L4
            enabled = false
        } else if (interrupt == NotificationInterrupt.ALARM_UNTIL_ACK) {
            diag.rejected += "$path.interrupt rejected=ALARM_UNTIL_ACK outside CLINICAL.CRITICAL"
            interrupt = NotificationInterrupt.NONE
        }

        val terminalTtl = if (critical) {
            if (obj.has("terminalTtlMs")) {
                val raw = obj.opt("terminalTtlMs")
                val value = when (raw) {
                    is Number -> raw.toLong()
                    is String -> raw.toLongOrNull()
                    else -> null
                }
                if (value != null && value != 0L) {
                    diag.rejected += "$path.terminalTtlMs forced=0 for CLINICAL.CRITICAL"
                }
            }
            0L
        } else {
            readNullableLong(
                obj, "terminalTtlMs", base.terminalTtlMs, 0L, 86_400_000L,
                diag, "$path.terminalTtlMs",
            )
        }

        return base.copy(
            family = family,
            level = level,
            severity = severity,
            enabled = enabled,
            interrupt = interrupt,
            latchUntilResolved = readBoolean(
                obj, "latchUntilResolved", base.latchUntilResolved,
                diag, "$path.latchUntilResolved",
            ),
            terminalTtlMs = terminalTtl,
            warnUnknownMs = readNullableLong(
                obj, "warnUnknownMs", base.warnUnknownMs, 1_000L, 3_600_000L,
                diag, "$path.warnUnknownMs",
            ),
            criticalUnknownMs = readNullableLong(
                obj, "criticalUnknownMs", base.criticalUnknownMs, 1_000L, 3_600_000L,
                diag, "$path.criticalUnknownMs",
            ),
            repeatMs = readNullableLong(
                obj, "repeatMs", base.repeatMs, 1_000L, 3_600_000L,
                diag, "$path.repeatMs",
            ),
            maxRepeats = readNullableInt(
                obj, "maxRepeats", base.maxRepeats, 1, 10,
                diag, "$path.maxRepeats",
            ),
            dueGraceMs = readNullableLong(
                obj, "dueGraceMs", base.dueGraceMs, 0L, 600_000L,
                diag, "$path.dueGraceMs",
            ),
            dueCriticalMs = readNullableLong(
                obj, "dueCriticalMs", base.dueCriticalMs, 0L, 3_600_000L,
                diag, "$path.dueCriticalMs",
            ),
            textKey = readStringOrNull(obj, "textKey", base.textKey, diag, "$path.textKey"),
            actions = parseActions(obj, base.actions, diag, path),
        )
    }

    private fun parseActions(
        obj: JSONObject,
        defaults: Set<NotificationAction>,
        diag: Diag,
        path: String,
    ): Set<NotificationAction> {
        val arr = obj.optJSONArray("actions") ?: return defaults
        val out = mutableSetOf<NotificationAction>()
        for (i in 0 until arr.length()) {
            val raw = arr.optString(i, "")
            val action = NotificationAction.values().firstOrNull { it.name == raw }
            if (action == null) {
                diag.typeMismatch += "$path.actions[$i]=$raw"
            } else {
                out += action
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // 基础读取
    // ------------------------------------------------------------------

    private fun deepMerge(base: JSONObject, overlay: JSONObject): JSONObject {
        val out = JSONObject(base.toString())
        for (key in overlay.keys()) {
            if (key == "note") continue
            val incoming = overlay.opt(key)
            val existing = out.opt(key)
            out.put(
                key,
                if (incoming is JSONObject && existing is JSONObject) {
                    deepMerge(existing, incoming)
                } else {
                    incoming
                },
            )
        }
        return out
    }

    private fun assetExists(context: Context, name: String): Boolean {
        return try {
            context.assets.open(name).use { true }
        } catch (e: FileNotFoundException) {
            false
        }
    }

    private fun readAsset(context: Context, name: String): String {
        return context.assets.open(name).use { it.readBytes().decodeToString() }
    }

    private fun hash(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return bytes.joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }.take(12)
    }

    private fun fallbackPolicy(
        platform: NotificationPlatform,
        model: NotificationPumpModel,
        loadedAtMillis: Long,
    ): NotificationPolicy = NotificationPolicy(
        schemaVersion = 1,
        source = NotificationPolicySource.FALLBACK,
        hash = "fallback",
        loadedAtMillis = loadedAtMillis,
        platform = platform,
        model = model,
        service = NotificationRegistry.DEFAULT_SERVICE,
        thresholds = NotificationRegistry.DEFAULT_THRESHOLDS,
        entries = NotificationRegistry.DEFAULT_ENTRIES,
        diagnostics = NotificationPolicyDiagnostics(),
    )

    private fun readString(
        obj: JSONObject?,
        key: String,
        default: String,
        diag: Diag,
        path: String,
    ): String {
        if (obj == null || !obj.has(key)) {
            diag.missingKeys += path
            return default
        }
        val raw = obj.optString(key, "")
        if (raw.isBlank()) {
            diag.typeMismatch += "$path=blank"
            return default
        }
        return raw
    }

    private fun readStringOrNull(
        obj: JSONObject,
        key: String,
        default: String?,
        diag: Diag,
        path: String,
    ): String? {
        if (!obj.has(key)) return default
        val raw = obj.optString(key, "")
        if (raw.isBlank()) {
            diag.typeMismatch += "$path=blank"
            return default
        }
        return raw
    }

    private fun readBoolean(
        obj: JSONObject,
        key: String,
        default: Boolean,
        diag: Diag,
        path: String,
    ): Boolean {
        if (!obj.has(key)) return default
        val raw = obj.opt(key)
        if (raw is Boolean) return raw
        if (raw is String) {
            raw.toBooleanStrictOrNull()?.let { return it }
        }
        diag.typeMismatch += path
        return default
    }

    private fun readLong(
        obj: JSONObject?,
        key: String,
        default: Long,
        min: Long,
        max: Long,
        diag: Diag,
        path: String,
    ): Long {        if (obj == null || !obj.has(key)) {
            diag.missingKeys += path
            return default
        }
        val raw = obj.opt(key)
        val value = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull()
            else -> null
        }
        if (value == null) {
            diag.typeMismatch += path
            return default
        }
        if (value !in min..max) {
            diag.rejected += "$path=$value out of [$min,$max]"
            return value.coerceIn(min, max)
        }
        return value
    }

    private fun readNullableLong(
        obj: JSONObject,
        key: String,
        default: Long?,
        min: Long,
        max: Long,
        diag: Diag,
        path: String,
    ): Long? {
        if (!obj.has(key)) return default
        val raw = obj.opt(key)
        val value = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull()
            else -> null
        }
        if (value == null) {
            diag.typeMismatch += path
            return default
        }
        if (value !in min..max) {
            diag.rejected += "$path=$value out of [$min,$max]"
            return value.coerceIn(min, max)
        }
        return value
    }

    private fun readInt(
        obj: JSONObject?,
        key: String,
        default: Int,
        min: Int,
        max: Int,
        diag: Diag,
        path: String,
    ): Int {
        if (obj == null || !obj.has(key)) {
            diag.missingKeys += path
            return default
        }
        val raw = obj.opt(key)
        val value = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
        if (value == null) {
            diag.typeMismatch += path
            return default
        }
        if (value !in min..max) {
            diag.rejected += "$path=$value out of [$min,$max]"
            return value.coerceIn(min, max)
        }
        return value
    }

    private fun readNullableInt(
        obj: JSONObject,
        key: String,
        default: Int?,
        min: Int,
        max: Int,
        diag: Diag,
        path: String,
    ): Int? {
        if (!obj.has(key)) return default
        val raw = obj.opt(key)
        val value = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
        if (value == null) {
            diag.typeMismatch += path
            return default
        }
        if (value !in min..max) {
            diag.rejected += "$path=$value out of [$min,$max]"
            return value.coerceIn(min, max)
        }
        return value
    }

    private inline fun <reified T : Enum<T>> readEnum(
        obj: JSONObject,
        key: String,
        default: T,
        diag: Diag,
        path: String,
    ): T {
        if (!obj.has(key)) return default
        val raw = obj.optString(key, "")
        val parsed = enumValues<T>().firstOrNull { it.name == raw }
        if (parsed == null) {
            diag.typeMismatch += "$path=$raw"
            return default
        }
        return parsed
    }

    private class Diag {
        val missingKeys = mutableListOf<String>()
        val typeMismatch = mutableListOf<String>()
        val unknownKeys = mutableListOf<String>()
        val rejected = mutableListOf<String>()

        fun toDiagnostics(): NotificationPolicyDiagnostics = NotificationPolicyDiagnostics(
            missingKeys = missingKeys.toList(),
            typeMismatch = typeMismatch.toList(),
            unknownKeys = unknownKeys.toList(),
            rejected = rejected.toList(),
        )
    }
}
