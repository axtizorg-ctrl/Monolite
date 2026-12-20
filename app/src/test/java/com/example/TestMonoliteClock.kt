package com.example

import com.example.data.MonoliteClock
import java.util.Calendar
import java.util.TimeZone

class TestMonoliteClock(
    initialWallMillis: Long = 1798350000000L, // 2026-12-27T05:40:00Z
    initialElapsedMillis: Long = 1_000_000L
) : MonoliteClock {
    private var wallMillis: Long = initialWallMillis
    private var elapsedMillis: Long = initialElapsedMillis

    override fun nowMillis(): Long = wallMillis
    override fun elapsedRealtimeMillis(): Long = elapsedMillis

    fun setDateTime(
        year: Int,
        monthCalendarConstant: Int,
        day: Int,
        hour24: Int,
        minute: Int,
        second: Int = 0,
        timeZoneId: String = TimeZone.getDefault().id
    ) {
        val tz = TimeZone.getTimeZone(timeZoneId)
        val cal = Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthCalendarConstant)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }
        wallMillis = cal.timeInMillis
    }

    fun advanceMillis(millis: Long) {
        wallMillis += millis
        elapsedMillis += millis
    }

    fun advanceSeconds(seconds: Long) = advanceMillis(seconds * 1000L)

    fun advanceMinutes(minutes: Long) = advanceSeconds(minutes * 60L)

    fun advanceDays(days: Long) = advanceSeconds(days * 86_400L)

    /**
     * Shifts ONLY wall clock (simulates user editing device time or NTP jump)
     * while monotonic elapsedRealtime keeps ticking normally.
     */
    fun shiftWallClockMinutes(deltaMinutes: Long) {
        wallMillis += deltaMinutes * 60_000L
    }

    /**
     * Simulates a device reboot: wall clock advances by [downtimeSeconds], while monotonic
     * elapsedRealtime resets back to [bootElapsedMillis].
     */
    fun simulateReboot(downtimeSeconds: Long, bootElapsedMillis: Long = 200L) {
        wallMillis += downtimeSeconds * 1000L
        elapsedMillis = bootElapsedMillis
    }
}
