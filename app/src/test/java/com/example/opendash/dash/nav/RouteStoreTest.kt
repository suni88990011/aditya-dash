package com.example.opendash.dash.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteStoreTest {
    // About 11 km of road running north.
    private val line = listOf(GeoPoint(19.20, 73.13), GeoPoint(19.25, 73.13), GeoPoint(19.30, 73.13))

    @Test fun usesASavedRouteFromItsStartOrPartWay() {
        assertTrue(RouteStore.isUsable(GeoPoint(19.20, 73.131), line))
        assertTrue(RouteStore.isUsable(GeoPoint(19.27, 73.14), line))
    }

    @Test fun ignoresASavedRouteThatStartsFarAway() {
        assertFalse(RouteStore.isUsable(GeoPoint(18.52, 73.85), line))
        assertFalse(RouteStore.isUsable(GeoPoint(19.25, 73.13), emptyList()))
    }

    @Test fun sameSavedPlaceAlwaysHasTheSameFile() {
        assertEquals("19.2403_73.1305.json", RouteStore.fileName(GeoPoint(19.24031, 73.13049)))
    }
}
