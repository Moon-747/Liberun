package dev.locationlab

data class Point(val latitude: Double, val longitude: Double) {
    init {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0) {
            "纬度须在 ±90 内，经度须在 ±180 内"
        }
    }
}

data class Route(val start: Point, val end: Point, val durationMs: Long) {
    init {
        require(durationMs in 1_000L..3_600_000L) { "时长须为 1 到 3600 秒" }
    }

    fun positionAt(elapsedMs: Long): Point {
        if (elapsedMs <= 0) return start
        if (elapsedMs >= durationMs) return end
        val fraction = elapsedMs.toDouble() / durationMs
        val delta = (end.longitude - start.longitude + 540) % 360 - 180
        return Point(
            start.latitude + (end.latitude - start.latitude) * fraction,
            (start.longitude + delta * fraction + 540) % 360 - 180,
        )
    }
}
