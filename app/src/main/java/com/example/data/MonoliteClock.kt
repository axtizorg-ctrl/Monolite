package com.example.data

import android.os.SystemClock

/**
 * Injectable time provider so accelerated-time tests can control wall time and monotonic uptime
 * cleanly without altering production defaults.
 */
interface MonoliteClock {
    fun nowMillis(): Long
    fun elapsedRealtimeMillis(): Long
}

object SystemMonoliteClock : MonoliteClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
}
