package dev.locationlab

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class RouteTest {
    @Test fun samplesAndClamps() {
        val route = Route(Point(20.0, 110.0), Point(22.0, 112.0), 2_000)
        assertEquals(route.start, route.positionAt(-1))
        assertEquals(Point(21.0, 111.0), route.positionAt(1_000))
        assertEquals(route.end, route.positionAt(3_000))
    }

    @Test fun crossesAntimeridian() {
        val route = Route(Point(0.0, 179.0), Point(0.0, -179.0), 2_000)
        assertEquals(Point(0.0, -180.0), route.positionAt(1_000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidCoordinates() {
        Point(Double.NaN, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDuration() {
        Route(Point(0.0, 0.0), Point(0.0, 0.0), 0)
    }

    @Test fun shortestPathAlsoWorksWestbound() {
        val route = Route(Point(0.0, -179.0), Point(0.0, 179.0), 2_000)
        assertEquals(-179.5, route.positionAt(500).longitude, 1e-9)
        assertEquals(180.0, abs(route.positionAt(1_000).longitude), 1e-9)
        assertEquals(179.5, route.positionAt(1_500).longitude, 1e-9)
    }

    @Test fun stationaryRouteKeepsItsPoint() {
        val point = Point(22.54, 114.05)
        val route = Route(point, point, 1_000)
        val sampled = route.positionAt(500)
        assertEquals(point.latitude, sampled.latitude, 1e-9)
        assertEquals(point.longitude, sampled.longitude, 1e-9)
    }

    @Test fun permitsMaximumDurationAndClampsExtremeTimestamps() {
        val route = Route(Point(-90.0, -180.0), Point(90.0, 180.0), 3_600_000)
        assertEquals(route.start, route.positionAt(Long.MIN_VALUE))
        assertEquals(route.end, route.positionAt(Long.MAX_VALUE))
    }
}
