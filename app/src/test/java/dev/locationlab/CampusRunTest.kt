package dev.locationlab

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CampusRunTest {
    private val start = Point(0.0, 0.0)
    private val corners = listOf(start, Point(0.0, 0.001), Point(0.001, 0.001), Point(0.001, 0.0))
    private val track = CampusTrack(corners)

    @Test fun loopDistanceAndPartialLap() {
        assertEquals(444.78, track.lapMeters, 0.02)
        val plan = CampusRunPlan.generate(track, track.lapMeters * 6 + 100, PaceRange(330, 375))
        assertEquals(6, plan.fullLaps)
        assertEquals(100.0, plan.remainingMeters, 1e-8)
        val expected = track.pointAt(100.0)
        assertEquals(expected.latitude, plan.end.latitude, 1e-9)
        assertEquals(expected.longitude, plan.end.longitude, 1e-9)
        assertEquals(start, track.pointAt(track.lapMeters * 6))
    }

    @Test fun clockwiseAndCounterclockwiseDoNotDependOnInputOrder() {
        val reverse = CampusTrack(listOf(start) + corners.drop(1).reversed())
        val clockwise = track.pointAt(50.0, clockwise = true)
        val counter = track.pointAt(50.0, clockwise = false)
        assertTrue(clockwise.latitude > 0 && clockwise.longitude == 0.0)
        assertTrue(counter.longitude > 0 && counter.latitude == 0.0)
        assertEquals(clockwise.latitude, reverse.pointAt(50.0, clockwise = true).latitude, 1e-9)
        assertEquals(counter.longitude, reverse.pointAt(50.0, clockwise = false).longitude, 1e-9)
    }

    @Test fun generatedSplitsStayWithinRangeAndStepLimit() {
        val paces = (0..15).map { seed ->
            val plan = CampusRunPlan.generate(track, 2500.0, PaceRange(330, 375), random = Random(seed))
            assertEquals(listOf(1000.0, 1000.0, 500.0), plan.splits.map { it.meters })
            assertTrue(plan.averagePaceSecondsPerKm in 330.0..375.0)
            plan.splits.map { it.paceSecondsPerKm }.also { values ->
                assertTrue(values.all { it in 330..375 })
                assertTrue(values.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) <= 15 })
            }
        }
        assertTrue(paces.distinct().size > 1)
    }

    @Test fun elapsedTimeUsesWeightedFinalSplitAndClamps() {
        val plan = CampusRunPlan.generate(track, 1250.0, PaceRange(360, 360))
        assertEquals(450.0, plan.durationSeconds, 1e-8)
        assertEquals(360.0, plan.averagePaceSecondsPerKm, 1e-8)
        assertEquals(0.0, plan.distanceAt(-5.0), 1e-8)
        assertEquals(1000.0, plan.distanceAt(360.0), 1e-8)
        assertEquals(1125.0, plan.distanceAt(405.0), 1e-8)
        assertEquals(plan.end, plan.positionAt(500.0))
    }

    @Test fun regeneratingChangesPaceEvenForASinglePartialSplit() {
        val range = PaceRange(330, 331)
        val first = CampusRunPlan.generate(track, 250.0, range, random = Random(1))
        val second = CampusRunPlan.generate(track, 250.0, range, random = Random(1), previousPlan = first)
        assertNotEquals(first.splits.single().paceSecondsPerKm, second.splits.single().paceSecondsPerKm)
    }

    @Test fun playbackMarkerAndDistanceAdvanceTogether() {
        val plan = CampusRunPlan.generate(track, 400.0, PaceRange(300, 300))
        val first = plan.positionAt(3.0)
        val second = plan.positionAt(6.0)
        assertNotEquals(first, second)
        assertEquals(10.0, plan.distanceAt(3.0), 1e-8)
        assertEquals(20.0, plan.distanceAt(6.0), 1e-8)
        assertEquals(track.pointAt(20.0), second)
        assertEquals(plan.end, plan.positionAt(120.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCollinearTrack() {
        CampusTrack(listOf(start, Point(0.0, 0.001), Point(0.0, 0.002)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsReversedPaceRange() { PaceRange(375, 330) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDistance() { CampusRunPlan.generate(track, Double.NaN, PaceRange(330, 375)) }
}
