package com.pumppan.controlx2.scheduled

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduledEditLockTest {

    private val now = 1_000L
    private val advance = 120_000L // T−2 分钟

    @Test
    fun `link not inside advance window stays editable`() {
        assertFalse(isScheduledEditLocked(now + advance + 1, now + advance + 1, now, advance))
    }

    @Test
    fun `link at advance boundary is locked`() {
        assertTrue(isScheduledEditLocked(now + advance, now + advance, now, advance))
    }

    @Test
    fun `locked link cannot be unlocked by moving it later`() {
        // 原定 1 分钟后，已进入 T−2；改成 10 分钟后也必须继续锁定。
        assertTrue(isScheduledEditLocked(now + 60_000, now + 600_000, now, advance))
    }

    @Test
    fun `future link moved into advance window is locked`() {
        assertTrue(isScheduledEditLocked(now + 600_000, now + 60_000, now, advance))
    }

    @Test
    fun `future link moved farther away stays editable`() {
        assertFalse(isScheduledEditLocked(now + 600_000, now + 900_000, now, advance))
    }
}
