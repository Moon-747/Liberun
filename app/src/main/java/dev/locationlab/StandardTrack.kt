package dev.locationlab

import kotlin.math.*

/**
 * 用两个弯道圆心拟合跑道闭环。
 *
 * 三个量互相约束：单圈 = 2×直道 + 2π×半径，三者只能自由指定两个，第三个自动算：
 *  - 只给弯心距离 → 直道 = 两点距离，半径由单圈反推；
 *  - 给 [straightOverride] → 直道按指定值，弯心只用来定方向/中心，半径再由单圈反推；
 *  - 给 [radiusOverride] → 半径按指定值，其余反推。
 *
 * [curveAspect] 让弯道可以不是正圆（1.0 = 标准半圆；>1 弯道更"尖长"，<1 更"扁"），
 * 用来贴合实际跑道上略微不标准的弯道外形。
 */
internal fun standardTrack(
    first: Point,
    second: Point,
    lapMeters: Double = 400.0,
    radiusOverride: Double? = null,
    straightOverride: Double? = null,
    curveAspect: Double = 1.0,
): List<Point> {
    val latitude = (first.latitude + second.latitude) / 2
    val longitudeDelta = (second.longitude - first.longitude + 540) % 360 - 180
    val longitude = first.longitude + longitudeDelta / 2
    val latitudeMeters = PI * 6_371_008.8 / 180
    val longitudeMeters = latitudeMeters * cos(Math.toRadians(latitude))
    require(abs(latitude) < 85) { "标准模板只支持纬度 85° 以内" }
    val east = longitudeDelta * longitudeMeters
    val north = (second.latitude - first.latitude) * latitudeMeters
    val centers = hypot(east, north)
    require(centers in 20.0..200.0) {
        "两个弯道中心需相距 20–200 米（当前 ${"%.1f".format(centers)} 米），请重新点选"
    }
    val angle = atan2(north, east)
    val steps = 48
    val aspect = curveAspect.coerceIn(0.55, 1.8)

    val straight = straightOverride?.takeIf { it in 10.0..220.0 } ?: centers
    val chordFactor = 4 * steps * sin(PI / (2 * steps))
    val autoRadius = (lapMeters - 2 * straight) / chordFactor
    val radius = radiusOverride?.takeIf { it in 8.0..90.0 } ?: autoRadius
    require(radius in 8.0..90.0) {
        "按单圈 ${lapMeters.toInt()} 米、直道 ${"%.1f".format(straight)} 米算出的半径是 ${
            "%.1f".format(autoRadius)
        } 米，不合理：请直接把半径填上（例如 36.5）或调整单圈/直道"
    }

    return buildList {
        for (end in listOf(1, -1)) {
            val arcStart = if (end > 0) -PI / 2 else PI / 2
            for (i in 0..steps) {
                val arc = arcStart + PI * i / steps
                val x = end * straight / 2 + radius * cos(arc)
                val y = radius * aspect * sin(arc)
                val lat = latitude + (x * sin(angle) + y * cos(angle)) / latitudeMeters
                val lon = longitude + (x * cos(angle) - y * sin(angle)) / longitudeMeters
                add(Point(lat, (lon + 540) % 360 - 180))
            }
        }
    }
}
