package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class PumpClockTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val phoneNow = Instant.parse("2026-11-26T12:00:00Z") // 20:00 local
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalTimeZone)
        PumpClock.reset()
    }

    @Test
    fun updateFromPump_positiveDrift_shiftsDisplayBackToPhoneClock() {
        val expected = PumpClock.expectedPumpTimeSec(phoneNow, zone)

        assertTrue(PumpClock.updateFromPump(TimeSinceResetResponse(expected + 90, 0), null, phoneNow, zone))
        assertEquals(90L, PumpClock.currentOffsetSeconds())

        assertEquals(
            LocalDateTime.of(2026, 11, 26, 20, 0, 0),
            PumpClock.pumpTimeSecToPhoneLocal(expected + 90)
        )
    }

    @Test
    fun updateFromPump_negativeDrift_shiftsDisplayForward() {
        val expected = PumpClock.expectedPumpTimeSec(phoneNow, zone)

        assertTrue(PumpClock.updateFromPump(TimeSinceResetResponse(expected - 120, 0), null, phoneNow, zone))
        assertEquals(-120L, PumpClock.currentOffsetSeconds())

        assertEquals(
            LocalDateTime.of(2026, 11, 26, 20, 0, 0),
            PumpClock.pumpTimeSecToPhoneLocal(expected - 120)
        )
    }

    @Test
    fun updateFromPump_isThrottledToOncePerDay() {
        val expected = PumpClock.expectedPumpTimeSec(phoneNow, zone)
        assertTrue(PumpClock.updateFromPump(TimeSinceResetResponse(expected + 10, 0), null, phoneNow, zone))

        // A noisy response one hour later must not move the display.
        assertFalse(
            PumpClock.updateFromPump(
                TimeSinceResetResponse(expected + 3600 + 10, 0),
                null,
                phoneNow.plusSeconds(3600),
                zone
            )
        )
        assertEquals(10L, PumpClock.currentOffsetSeconds())

        // After 24 hours a new measurement is accepted.
        assertTrue(
            PumpClock.updateFromPump(
                TimeSinceResetResponse(expected + 86400 + 30, 0),
                null,
                phoneNow.plusSeconds(86400),
                zone
            )
        )
        assertEquals(30L, PumpClock.currentOffsetSeconds())
    }

    @Test
    fun updateFromPump_rejectsAbsurdValues() {
        val expected = PumpClock.expectedPumpTimeSec(phoneNow, zone)
        assertFalse(
            PumpClock.updateFromPump(
                TimeSinceResetResponse(expected + 20L * 24 * 60 * 60, 0),
                null,
                phoneNow,
                zone
            )
        )
        assertNull(PumpClock.currentOffsetSeconds())
    }

    @Test
    fun noMeasurement_behavesLikeOldCode() {
        val expected = PumpClock.expectedPumpTimeSec(phoneNow, zone)
        assertEquals(
            LocalDateTime.of(2026, 11, 26, 20, 8, 20),
            PumpClock.pumpTimeSecToPhoneLocal(expected + 500)
        )
        assertEquals(
            expected,
            PumpClock.estimatedCurrentPumpTimeSec(phoneNow, zone)
        )
    }

    @Test
    fun pumpTimeToLocalTz_stillAppliesPhoneTimezone() {
        val pumpSec = PumpClock.expectedPumpTimeSec(phoneNow, zone)
        val local = PumpClock.pumpTimeSecToPhoneLocal(pumpSec)
        assertEquals(LocalDateTime.of(2026, 11, 26, 20, 0, 0), local)

        val instant = PumpClock.pumpTimeSecToPhoneInstant(pumpSec)
        // 20:00 Asia/Shanghai == 12:00Z.
        assertEquals(phoneNow, instant)
    }
}
