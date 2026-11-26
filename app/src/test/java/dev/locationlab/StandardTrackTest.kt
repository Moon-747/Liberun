package dev.locationlab

import org.junit.Assert.*
import org.junit.Test

class StandardTrackTest {
    @Test fun fitsFourHundredMetersOnRotatedAxis() {
        val nodes = standardTrack(Point(22.54, 114.05), Point(22.54054, 114.05054))
        assertEquals(98, nodes.size)
        assertEquals(400.0, CampusTrack(nodes).lapMeters, 0.05)
    }

    @Test fun fitsAcrossDateLine() {
        val nodes = standardTrack(Point(0.0, 179.99965), Point(0.0, -179.99965))
        assertEquals(400.0, CampusTrack(nodes).lapMeters, 0.05)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCoincidentAnchors() {
        val point = Point(22.54, 114.05)
        standardTrack(point, point)
    }
}
