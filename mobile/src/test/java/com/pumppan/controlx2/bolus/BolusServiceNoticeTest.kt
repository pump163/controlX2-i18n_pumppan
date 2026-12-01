package com.pumppan.controlx2.bolus

import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * 常驻通知大剂量视图桥的回归测试。
 *
 * 回归点：终态视图接管时必须清掉进行中视图；否则终态 TTL 过期后，
 * `noticeView()` 会回退到残留的「输注中」视图，常驻通知长期挂着正在输注。
 */
@RunWith(RobolectricTestRunner::class)
class BolusServiceNoticeTest {

    @After
    fun tearDown() {
        BolusServiceNotice.clear()
    }

    private fun runningView() = BolusNoticeView(
        title = "正在输注大剂量",
        body = "0.05 U",
        bigText = "0.05 U",
        ongoing = true,
        startedAtMillis = 1L,
        terminal = false,
        actions = emptyList(),
    )

    private fun doneView() = BolusNoticeView(
        title = "大剂量已完成",
        body = "0.05 U",
        bigText = "0.05 U",
        ongoing = false,
        startedAtMillis = null,
        terminal = true,
        actions = emptyList(),
    )

    @Test
    fun `terminal view clears active view so TTL expiry does not fall back to running`() {
        BolusServiceNotice.setView(runningView())
        BolusServiceNotice.showTerminalView(doneView(), 10_000L)
        assertEquals(doneView(), BolusServiceNotice.noticeView())

        // TTL 回调跑完后，进行中视图不应残留，常驻应回退到默认服务状态。
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertNull(BolusServiceNotice.noticeView())
    }

    @Test
    fun `new active view replaces terminal view`() {
        BolusServiceNotice.showTerminalView(doneView(), 0L)
        BolusServiceNotice.setView(runningView())
        assertEquals(runningView(), BolusServiceNotice.noticeView())
    }
}
