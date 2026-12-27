package com.example.opendash.google

/** Map zoom chosen from riding speed: close in slow traffic, wide on the highway. */
object SpeedZoom {
    private fun at(kmh: Float): Int = when {
        kmh < 20f -> 18
        kmh < 45f -> 17
        kmh < 80f -> 16
        else -> 15
    }

    /**
     * Zoom for [kmh]. Zooms out as soon as a band is passed, but back in only once the
     * speed is 5 km/h below it, so the map does not hunt around a band edge.
     * [previous] is the last value returned, or null to start fresh.
     */
    fun level(kmh: Float, previous: Int?): Int {
        val now = at(kmh)
        if (previous == null || now <= previous) return now
        return maxOf(previous, at(kmh + 5f))
    }
}
