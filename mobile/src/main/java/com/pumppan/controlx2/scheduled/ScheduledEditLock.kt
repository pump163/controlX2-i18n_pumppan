package com.pumppan.controlx2.scheduled

/**
 * 某一笔是否已进入「不可修改」窗口。
 *
 * 原时刻和改后时刻任一落入 `now + advanceNoticeMs` 之内都算锁定：
 * - 把已锁定的笔改到更晚，不能解锁；
 * - 把未来的笔改到锁定窗口内，也不能绕过。
 */
internal fun isScheduledEditLocked(
    originalAtMillis: Long,
    updatedAtMillis: Long,
    nowMillis: Long,
    advanceNoticeMs: Long,
): Boolean {
    val lockFromMillis = nowMillis + advanceNoticeMs
    return lockFromMillis >= originalAtMillis || lockFromMillis >= updatedAtMillis
}
