package com.example.opendash.google

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedZoomTest {
    @Test fun widensWithSpeed() {
        assertEquals(18, SpeedZoom.level(0f, null))
        assertEquals(17, SpeedZoom.level(30f, 18))
        assertEquals(16, SpeedZoom.level(60f, 17))
        assertEquals(15, SpeedZoom.level(100f, 16))
    }

    @Test fun doesNotHuntAtABandEdge() {
        assertEquals(17, SpeedZoom.level(17f, 17))
        assertEquals(18, SpeedZoom.level(14f, 17))
    }
}
