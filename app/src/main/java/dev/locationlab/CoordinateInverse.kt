package dev.locationlab

import kotlin.math.abs

/** Inverts a local, smooth map offset by repeatedly correcting the forward error. */
internal fun invertMapOffset(target: Point, forward: (Point) -> Point): Point? {
    var guess = target
    repeat(12) {
        val mapped = forward(guess)
        val latitudeError = target.latitude - mapped.latitude
        val longitudeError = (target.longitude - mapped.longitude + 540) % 360 - 180
        if (abs(latitudeError) < 1e-7 && abs(longitudeError) < 1e-7) return guess
        val latitude = guess.latitude + latitudeError
        if (latitude !in -90.0..90.0) return null
        guess = Point(latitude, (guess.longitude + longitudeError + 540) % 360 - 180)
    }
    return null
}
