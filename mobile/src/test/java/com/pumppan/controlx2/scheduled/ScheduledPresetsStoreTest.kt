package com.pumppan.controlx2.scheduled

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 定时预设模板：整条链（首笔 + 后续笔）持久化口径，含旧版扁平格式迁移。
 */
class ScheduledPresetsStoreTest {

    @Test
    fun `three-dose chain round-trips through json`() {
        val preset = ScheduledPreset(
            firstDoseMilliunits = 50L,
            links = listOf(
                ScheduledPresetLink(1_200_000L, 50L),
                ScheduledPresetLink(900_000L, 50L),
            ),
        )

        val parsed = ScheduledPresetsStore.parse(ScheduledPresetsStore.encode(listOf(preset)).toString())

        assertEquals(1, parsed.size)
        val back = parsed.first()
        assertEquals(50L, back.firstDoseMilliunits)
        assertEquals(2, back.links.size)
        assertEquals(1_200_000L, back.links[0].delayAfterPreviousMs)
        assertEquals(50L, back.links[0].doseMilliunits)
        assertEquals(900_000L, back.links[1].delayAfterPreviousMs)
        assertEquals(50L, back.links[1].doseMilliunits)
    }

    @Test
    fun `first-dose-only preset keeps empty links`() {
        val preset = ScheduledPreset(firstDoseMilliunits = 100L, links = emptyList())

        val parsed = ScheduledPresetsStore.parse(ScheduledPresetsStore.encode(listOf(preset)).toString())

        assertEquals(1, parsed.size)
        assertEquals(100L, parsed.first().firstDoseMilliunits)
        assertTrue(parsed.first().links.isEmpty())
    }

    @Test
    fun `legacy flat format migrates to a single link with empty first dose`() {
        val legacy = """[{"delay":1200000,"dose":50}]"""

        val parsed = ScheduledPresetsStore.parse(legacy)

        assertEquals(1, parsed.size)
        val back = parsed.first()
        assertEquals(0L, back.firstDoseMilliunits)
        assertEquals(1, back.links.size)
        assertEquals(1_200_000L, back.links[0].delayAfterPreviousMs)
        assertEquals(50L, back.links[0].doseMilliunits)
    }

    @Test
    fun `invalid links and empty presets are filtered out`() {
        val raw = """
            [
              {"first": 50, "links": [{"delay": 0, "dose": 50}, {"delay": 600000, "dose": 0}]},
              {"first": 0, "links": []},
              {"first": 80, "links": [{"delay": 300000, "dose": 40}]}
            ]
        """.trimIndent()

        val parsed = ScheduledPresetsStore.parse(raw)

        // 首笔有效即保留（非法后续笔被剔除）；首笔与后续笔全空的条目才整条过滤。
        assertEquals(2, parsed.size)
        val firstOnly = parsed[0]
        assertEquals(50L, firstOnly.firstDoseMilliunits)
        assertTrue(firstOnly.links.isEmpty())
        val back = parsed[1]
        assertEquals(80L, back.firstDoseMilliunits)
        assertEquals(1, back.links.size)
        assertEquals(300_000L, back.links[0].delayAfterPreviousMs)
        assertEquals(40L, back.links[0].doseMilliunits)
    }

    @Test
    fun `preset is configured when first dose or any link is valid`() {
        assertTrue(ScheduledPreset(50L, emptyList()).isConfigured)
        assertTrue(ScheduledPreset(0L, listOf(ScheduledPresetLink(600_000L, 50L))).isConfigured)
        assertFalse(ScheduledPreset(0L, emptyList()).isConfigured)
    }
}
