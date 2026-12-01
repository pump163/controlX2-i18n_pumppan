package com.pumppan.controlx2.scheduled

import android.content.Context
import com.pumppan.controlx2.PumppanPrefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * 预约槽（模板）：**存整条定时链的剂量与相对时隔，不存绝对时间**。
 *
 * 这是刻意留白：绝对时间一旦落进模板，第二天再套用就是过期值。套用时只把首笔剂量与各后续笔
 * 的间隔、剂量灌进当前表单，绝对时刻永远由执行前的那一刻现算。
 *
 * - [firstDoseMilliunits]：首笔剂量（mU）。
 * - [links]：后续笔，顺序即第 2、第 3 笔；每条含相对上一笔的间隔与剂量。
 *
 * 槽位数由 [ScheduledBolusConfig.maxPresetCount] 决定（默认 6），超出的条目读写时直接丢弃。
 */
data class ScheduledPresetLink(
    val delayAfterPreviousMs: Long,
    val doseMilliunits: Long,
)

data class ScheduledPreset(
    val firstDoseMilliunits: Long,
    val links: List<ScheduledPresetLink>,
) {
    /** 是否含有可回填内容：首笔有效，或至少一条后续笔有效。 */
    val isConfigured: Boolean
        get() = firstDoseMilliunits > 0L || links.any { it.doseMilliunits > 0L }
}

object ScheduledPresetsStore {

    fun load(context: Context, limit: Int = ScheduledBolusConfig.load(context).maxPresetCount): List<ScheduledPreset> {
        val raw = PumppanPrefs.scheduledPresetsJson(context) ?: return emptyList()
        return runCatching { parse(raw).take(limit.coerceAtLeast(0)) }.getOrElse {
            clear(context)
            emptyList()
        }
    }

    fun save(context: Context, presets: List<ScheduledPreset>, limit: Int = ScheduledBolusConfig.load(context).maxPresetCount) {
        PumppanPrefs.setScheduledPresetsJson(context, encode(presets.take(limit.coerceAtLeast(0))).toString())
    }

    /** 覆盖指定槽位；越界或超上限一律忽略，不抛异常。 */
    fun upsert(context: Context, index: Int, preset: ScheduledPreset) {
        val limit = ScheduledBolusConfig.load(context).maxPresetCount
        if (index !in 0 until limit) return
        val current = load(context, limit).toMutableList()
        while (current.size <= index) current += ScheduledPreset(0L, emptyList())
        current[index] = preset
        save(context, current, limit)
    }

    /** 追加到第一个空槽；满了返回 -1。 */
    fun append(context: Context, preset: ScheduledPreset): Int {
        val limit = ScheduledBolusConfig.load(context).maxPresetCount
        val current = load(context, limit).toMutableList()
        if (current.size >= limit) return -1
        current += preset
        save(context, current, limit)
        return current.lastIndex
    }

    fun remove(context: Context, index: Int) {
        val limit = ScheduledBolusConfig.load(context).maxPresetCount
        val current = load(context, limit).toMutableList()
        if (index !in current.indices) return
        current.removeAt(index)
        save(context, current, limit)
    }

    fun clear(context: Context) = PumppanPrefs.setScheduledPresetsJson(context, null)

    internal fun encode(presets: List<ScheduledPreset>): JSONArray = JSONArray().apply {
        presets.forEach { preset ->
            val links = JSONArray()
            preset.links.forEach { link ->
                links.put(JSONObject()
                    .put("delay", link.delayAfterPreviousMs)
                    .put("dose", link.doseMilliunits))
            }
            put(JSONObject()
                .put("first", preset.firstDoseMilliunits)
                .put("links", links))
        }
    }

    internal fun parse(raw: String): List<ScheduledPreset> {
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.getJSONObject(i)
            if (obj.has("first")) parseChain(obj) else parseLegacy(obj)
        }.filter { it.isConfigured }
    }

    private fun parseChain(obj: JSONObject): ScheduledPreset {
        val first = obj.optLong("first", 0L)
        val links = obj.optJSONArray("links")?.let { linksArr ->
            (0 until linksArr.length()).mapNotNull { j ->
                val linkObj = linksArr.getJSONObject(j)
                val delay = linkObj.optLong("delay", 0L)
                val dose = linkObj.optLong("dose", 0L)
                if (delay > 0L && dose > 0L) ScheduledPresetLink(delay, dose) else null
            }
        }.orEmpty()
        return ScheduledPreset(first, links)
    }

    /** 旧版扁平格式 `{delay, dose}`：仅一条后续笔、无首笔；迁移时保留，首笔留空待回填。 */
    private fun parseLegacy(obj: JSONObject): ScheduledPreset {
        val delay = obj.optLong("delay", 0L)
        val dose = obj.optLong("dose", 0L)
        val link = if (delay > 0L && dose > 0L) listOf(ScheduledPresetLink(delay, dose)) else emptyList()
        return ScheduledPreset(0L, link)
    }
}
