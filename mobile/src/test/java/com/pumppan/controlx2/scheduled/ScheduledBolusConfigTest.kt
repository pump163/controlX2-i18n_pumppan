package com.pumppan.controlx2.scheduled

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 首笔/后续笔等待窗口的配置口径（用户 2026-11-22）：
 * - 首笔点「执行」后最多等 1 分钟链路；
 * - 后续第 2/3 笔到点后最多等 3 分钟，相对 5 分钟链间隔留 2 分钟。
 */
class ScheduledBolusConfigTest {

    @Test
    fun `defaults match first-one-minute and later-three-minutes`() {
        val config = ScheduledBolusConfig()

        assertEquals(60_000L, config.firstSendLinkWaitMs)
        assertEquals(1_000L, config.linkWaitPollMs)
        assertEquals(180_000L, config.reconnectGraceMs)
    }

    @Test
    fun `normalized clamps wait window and poll interval`() {
        val tooLarge = ScheduledBolusConfig(
            firstSendLinkWaitMs = 999_999L,
            linkWaitPollMs = 99_999L,
        ).normalized()
        assertEquals(300_000L, tooLarge.firstSendLinkWaitMs)
        assertEquals(5_000L, tooLarge.linkWaitPollMs)

        val tooSmall = ScheduledBolusConfig(
            firstSendLinkWaitMs = -1L,
            linkWaitPollMs = 1L,
        ).normalized()
        assertEquals(0L, tooSmall.firstSendLinkWaitMs)
        assertEquals(200L, tooSmall.linkWaitPollMs)
    }

    @Test
    fun `json limits feed the new wait fields`() {
        val parsed = ScheduledBolusConfig.parse(
            """
            {
              "default": {
                "limits": {
                  "scheduledFirstSendLinkWaitMs": 60000,
                  "scheduledLinkWaitPollMs": 1000,
                  "scheduledReconnectGraceMs": 180000
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(60_000L, parsed.firstSendLinkWaitMs)
        assertEquals(1_000L, parsed.linkWaitPollMs)
        assertEquals(180_000L, parsed.reconnectGraceMs)
    }
}
