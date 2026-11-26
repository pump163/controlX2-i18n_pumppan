package com.jwoglom.controlx2.shared.util

import android.content.SharedPreferences
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.math.abs

/**
 * The pump has its own clock. On the t:slim X2 the phone cannot set it (unlike Mobi),
 * so pump history timestamps and the phone clock drift apart independently.
 *
 * Policy:
 * - Anything sent to the pump (history-log range filters, command payloads) stays in
 *   the pump's raw `pumpTimeSec` domain.
 * - Anything shown to the user or uploaded to Nightscout uses the phone clock.
 * - The offset is measured from the existing `TimeSinceResetResponse` and refreshed at
 *   most once per day. No extra polling request is added.
 *
 * When no measurement is available this behaves exactly like the old code (offset 0).
 */
object PumpClock {
    private const val KEY_OFFSET_SECONDS = "pump-clock-offset-seconds"
    private const val KEY_MEASURED_AT_MS = "pump-clock-offset-measured-at-ms"
    private const val REFRESH_INTERVAL_MS = 24L * 60 * 60 * 1000
    /** Reject absurd values (wrong year / unset clock), not legitimate timezone-sized offsets. */
    private const val MAX_PLAUSIBLE_OFFSET_SECONDS = 14L * 24 * 60 * 60

    @Volatile
    private var offsetSeconds: Long = 0L

    @Volatile
    private var hasMeasuredOffset: Boolean = false

    @Volatile
    private var lastMeasuredAtMs: Long = 0L

    fun load(prefs: SharedPreferences?) {
        if (prefs == null || !prefs.contains(KEY_OFFSET_SECONDS)) {
            reset()
            return
        }
        offsetSeconds = prefs.getLong(KEY_OFFSET_SECONDS, 0L)
        lastMeasuredAtMs = prefs.getLong(KEY_MEASURED_AT_MS, 0L)
        hasMeasuredOffset = true
    }

    /**
     * Record the pump clock against the phone clock.
     *
     * Returns true when a new offset was accepted. Existing measurements younger than
     * 24 hours are ignored so a single noisy BLE response cannot move the display.
     */
    fun updateFromPump(
        response: TimeSinceResetResponse?,
        prefs: SharedPreferences? = null,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val pumpNow = response?.currentTime ?: return false
        if (pumpNow <= 0L) return false

        val expected = expectedPumpTimeSec(now, zone)
        val measured = pumpNow - expected
        if (abs(measured) > MAX_PLAUSIBLE_OFFSET_SECONDS) return false

        val due = !hasMeasuredOffset ||
            lastMeasuredAtMs <= 0L ||
            (now.toEpochMilli() - lastMeasuredAtMs) >= REFRESH_INTERVAL_MS
        if (!due) return false

        offsetSeconds = measured
        hasMeasuredOffset = true
        lastMeasuredAtMs = now.toEpochMilli()
        prefs?.edit()
            ?.putLong(KEY_OFFSET_SECONDS, measured)
            ?.putLong(KEY_MEASURED_AT_MS, lastMeasuredAtMs)
            ?.apply()
        return true
    }

    /** Pump seconds expected if the pump were exactly on the phone's local wall clock. */
    fun expectedPumpTimeSec(
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val localOffset = zone.rules.getOffset(now).totalSeconds
        return now.epochSecond + localOffset - Dates.JANUARY_1_2008_UNIX_EPOCH
    }

    /**
     * Estimated current pump time for outbound range filters.
     * This deliberately stays in the pump domain; display code must use the *ToPhone* helpers.
     */
    fun estimatedCurrentPumpTimeSec(
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = expectedPumpTimeSec(now, zone) + activeOffsetSeconds()

    /** Raw pump seconds -> phone-local wall clock. */
    fun pumpTimeSecToPhoneLocal(pumpTimeSec: Long): LocalDateTime {
        val corrected = pumpTimeSec - activeOffsetSeconds()
        return LocalDateTime.ofEpochSecond(
            corrected + Dates.JANUARY_1_2008_UNIX_EPOCH,
            0,
            ZoneOffset.UTC,
        )
    }

    /** Raw pump seconds -> real instant, accounting for both drift and the phone timezone. */
    fun pumpTimeSecToPhoneInstant(pumpTimeSec: Long): Instant {
        return pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(pumpTimeSec))
    }

    /**
     * Correct a pump-wall-clock instant (encoded as UTC) to a real instant.
     * This is the single place that applies the measured drift, so every existing
     * `pumpTimeToLocalTz` caller also picks up the correction.
     */
    fun pumpTimeToLocalTz(time: Instant): Instant {
        val corrected = time.minusSeconds(activeOffsetSeconds())
        val zoneOffset = TimeZone.getDefault().getOffset(corrected.toEpochMilli()) / 1000L
        return corrected.minusSeconds(zoneOffset)
    }

    fun currentOffsetSeconds(): Long? = if (hasMeasuredOffset) offsetSeconds else null

    fun lastMeasuredAtMillis(): Long = lastMeasuredAtMs

    private fun activeOffsetSeconds(): Long = if (hasMeasuredOffset) offsetSeconds else 0L

    /** Test-only reset; production code must call [load]. */
    fun reset() {
        offsetSeconds = 0L
        hasMeasuredOffset = false
        lastMeasuredAtMs = 0L
    }
}
