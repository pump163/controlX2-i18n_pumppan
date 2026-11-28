package com.pumppan.controlx2.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BolusHelpMarkdownTest {

    @Test
    fun parse_headingsQuoteParagraphAndLists() {
        val markdown = """
            # 大剂量说明

            ## 向导

            > 风险提示

            普通段落。

            - 无序列表

            1. 有序列表
        """.trimIndent()

        val blocks = BolusHelpMarkdown.parse(markdown)

        assertEquals(6, blocks.size)
        assertTrue(blocks[0] is BolusHelpBlock.Title)
        assertTrue(blocks[1] is BolusHelpBlock.Heading)
        assertTrue(blocks[2] is BolusHelpBlock.Quote)
        assertTrue(blocks[3] is BolusHelpBlock.Paragraph)
        assertTrue(blocks[4] is BolusHelpBlock.Bullet)
        assertTrue(blocks[5] is BolusHelpBlock.Bullet)

        assertEquals("大剂量说明", (blocks[0] as BolusHelpBlock.Title).text.text)
        assertEquals("向导", (blocks[1] as BolusHelpBlock.Heading).text.text)
        assertEquals("风险提示", (blocks[2] as BolusHelpBlock.Quote).text.text)
        assertEquals("普通段落。", (blocks[3] as BolusHelpBlock.Paragraph).text.text)

        val unordered = blocks[4] as BolusHelpBlock.Bullet
        assertFalse(unordered.ordered)
        assertEquals("无序列表", unordered.text.text)

        val ordered = blocks[5] as BolusHelpBlock.Bullet
        assertTrue(ordered.ordered)
        assertEquals("有序列表", ordered.text.text)
    }

    @Test
    fun parse_inlineBold_keepsPlainText() {
        val blocks = BolusHelpMarkdown.parse("**警告**：不要自行加量。")
        val paragraph = blocks.single() as BolusHelpBlock.Paragraph

        assertEquals("警告：不要自行加量。", paragraph.text.text)
    }

    @Test
    fun parse_ignoresBlankLinesAndRules() {
        val blocks = BolusHelpMarkdown.parse("\n---\n\n段落\n\n---\n")
        assertEquals(1, blocks.size)
        assertEquals("段落", (blocks.single() as BolusHelpBlock.Paragraph).text.text)
    }
}
