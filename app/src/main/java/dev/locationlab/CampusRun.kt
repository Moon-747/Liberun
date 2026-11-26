package dev.locationlab

import kotlin.math.*
import kotlin.random.Random

private const val EARTH_RADIUS_METERS = 6_371_008.8
private const val MIN_SEGMENT_METERS = 0.05

class CampusTrack(points: List<Point>) {
    private data class Segment(val start: Point, val end: Point, val length: Double)

    private val segments: List<Segment>
    private val inputIsClockwise: Boolean
    val lapMeters: Double
    val start: Point

    init {
        require(points.size >= 3 && points.distinct().size >= 3) { "闭合跑道至少需要三个不同的点" }
        start = points.first()
        val closed = points + start
        val edges = closed.zipWithNext().map { (from, to) ->
            Segment(from, to, distanceMeters(from, to))
        }
        require(edges.all { it.length < 10_000 }) { "单段超过 10 公里，请补充跑道节点" }
        segments = edges.filter { it.length >= MIN_SEGMENT_METERS }
        require(segments.size >= 3) { "跑道节点过于接近" }
        lapMeters = segments.sumOf { it.length }
        val twiceArea = segments.sumOf {
            wrapLongitude(it.start.longitude - start.longitude) * (it.end.latitude - start.latitude) -
                wrapLongitude(it.end.longitude - start.longitude) * (it.start.latitude - start.latitude)
        }
        require(abs(twiceArea) > 1e-15) { "跑道需要围成有面积的闭环" }
        inputIsClockwise = twiceArea < 0
    }

    fun pointAt(distanceMeters: Double, clockwise: Boolean = true): Point {
        require(distanceMeters.isFinite() && distanceMeters >= 0)
        val offset = distanceMeters % lapMeters
        if (offset < 1e-8 || lapMeters - offset < 1e-8) return start
        var remaining = if (clockwise == inputIsClockwise) offset else lapMeters - offset
        for (segment in segments) {
            if (remaining <= segment.length) {
                val ratio = remaining / segment.length
                val longitudeDelta = wrapLongitude(segment.end.longitude - segment.start.longitude)
                return Point(
                    segment.start.latitude + ratio * (segment.end.latitude - segment.start.latitude),
                    wrapLongitude(segment.start.longitude + ratio * longitudeDelta),
                )
            }
            remaining -= segment.length
        }
        return start
    }
}

data class PaceRange(val fastestSecondsPerKm: Int, val slowestSecondsPerKm: Int) {
    init {
        require(fastestSecondsPerKm in 60..3600 && slowestSecondsPerKm in fastestSecondsPerKm..3600) {
            "配速范围须按从快到慢填写，允许 1–60 分钟/公里"
        }
    }
}

data class RunSplit internal constructor(val meters: Double, val paceSecondsPerKm: Int) {
    val durationSeconds: Double get() = meters * paceSecondsPerKm / 1000.0
}

class CampusRunPlan private constructor(
    val track: CampusTrack,
    val totalMeters: Double,
    val clockwise: Boolean,
    val splits: List<RunSplit>,
) {
    val fullLaps: Int get() = floor(totalMeters / track.lapMeters + 1e-10).toInt()
    val remainingMeters: Double get() = (totalMeters - fullLaps * track.lapMeters).coerceAtLeast(0.0)
    val durationSeconds: Double get() = splits.sumOf { it.durationSeconds }
    val averagePaceSecondsPerKm: Double get() = durationSeconds * 1000 / totalMeters
    val end: Point get() = track.pointAt(totalMeters, clockwise)

    fun distanceAt(elapsedSeconds: Double): Double {
        require(elapsedSeconds.isFinite())
        if (elapsedSeconds <= 0) return 0.0
        if (elapsedSeconds >= durationSeconds) return totalMeters
        var seconds = elapsedSeconds
        var meters = 0.0
        for (split in splits) {
            if (seconds <= split.durationSeconds) {
                return meters + seconds * 1000 / split.paceSecondsPerKm
            }
            seconds -= split.durationSeconds
            meters += split.meters
        }
        return totalMeters
    }

    fun positionAt(elapsedSeconds: Double): Point = track.pointAt(distanceAt(elapsedSeconds), clockwise)

    companion object {
        fun generate(
            track: CampusTrack,
            totalMeters: Double,
            pace: PaceRange,
            clockwise: Boolean = true,
            random: Random = Random.Default,
            previousPlan: CampusRunPlan? = null,
        ): CampusRunPlan {
            require(totalMeters in 10.0..100_000.0) { "总里程须在 10 米至 100 公里之间" }
            val splits = buildList {
                var remaining = totalMeters
                var previous: Int? = null
                while (remaining > 0) {
                    val distance = min(1000.0, remaining)
                    val low = previous?.let { max(pace.fastestSecondsPerKm, it - 15) }
                        ?: pace.fastestSecondsPerKm
                    val high = previous?.let { min(pace.slowestSecondsPerKm, it + 15) }
                        ?: pace.slowestSecondsPerKm
                    val priorFirstPace = previousPlan?.splits?.firstOrNull()?.paceSecondsPerKm
                    val seconds = if (previous == null && low < high && priorFirstPace != null &&
                        priorFirstPace in low..high
                    ) {
                        val candidate = random.nextInt(low, high)
                        if (candidate >= priorFirstPace) candidate + 1 else candidate
                    } else {
                        random.nextInt(low, high + 1)
                    }
                    add(RunSplit(distance, seconds))
                    previous = seconds
                    remaining -= distance
                }
            }
            return CampusRunPlan(track, totalMeters, clockwise, splits)
        }
    }
}

private fun distanceMeters(from: Point, to: Point): Double {
    val latitudeDelta = Math.toRadians(to.latitude - from.latitude)
    val longitudeDelta = Math.toRadians(wrapLongitude(to.longitude - from.longitude))
    val a = sin(latitudeDelta / 2).pow(2) +
        cos(Math.toRadians(from.latitude)) * cos(Math.toRadians(to.latitude)) * sin(longitudeDelta / 2).pow(2)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

private fun wrapLongitude(longitude: Double) = (longitude + 540) % 360 - 180
