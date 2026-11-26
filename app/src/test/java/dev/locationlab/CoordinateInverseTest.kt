package dev.locationlab

import org.junit.Assert.*
import org.junit.Test

class CoordinateInverseTest {
    @Test fun identity() {
        val point = Point(22.54, 114.05)
        assertEquals(point, invertMapOffset(point) { it })
    }

    @Test fun recoversKnownOffset() {
        val point = invertMapOffset(Point(22.543, 114.056)) {
            Point(it.latitude + 0.003, it.longitude + 0.006)
        }
        assertNotNull(point)
        assertEquals(22.54, point!!.latitude, 1e-7)
        assertEquals(114.05, point.longitude, 1e-7)
    }

    @Test fun rejectsNonConvergingTransform() {
        assertNull(invertMapOffset(Point(22.54, 114.05)) { Point(30.0, 110.0) })
    }

    @Test fun recoversPositionDependentOffset() {
        val origin = Point(22.54, 114.05)
        val forward: (Point) -> Point = {
            Point(it.latitude + 0.003 + 0.02 * (it.longitude - 114),
                it.longitude + 0.006 + 0.01 * (it.latitude - 22.5))
        }
        val recovered = requireNotNull(invertMapOffset(forward(origin), forward))
        assertEquals(origin.latitude, recovered.latitude, 1e-7)
        assertEquals(origin.longitude, recovered.longitude, 1e-7)
    }

    @Test fun wrapsLongitudeWhenUndoingAnOffset() {
        val recovered = requireNotNull(invertMapOffset(Point(0.0, -179.99)) {
            Point(it.latitude, (it.longitude + 0.02 + 540) % 360 - 180)
        })
        assertEquals(179.99, recovered.longitude, 1e-7)
    }

    @Test fun rejectsCorrectionBeyondPole() {
        assertNull(invertMapOffset(Point(89.999, 10.0)) {
            Point(it.latitude - 0.01, it.longitude)
        })
    }
}
