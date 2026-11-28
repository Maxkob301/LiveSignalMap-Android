package com.livesignalmap.mobile.data.speedtest.ndt7

internal fun interface MonotonicClock {

    fun nowNanos(): Long

    companion object {
        val SYSTEM = MonotonicClock {
            System.nanoTime()
        }
    }
}