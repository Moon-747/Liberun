package dev.locationlab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.util.Log
import android.widget.FrameLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.CoordinateConverter
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.Polyline
import com.amap.api.maps.model.PolylineOptions

internal class AmapPanel(
    context: Context,
    private val lifecycle: Lifecycle,
    initial: Point?,
    onPick: (Point) -> Unit,
    report: (String) -> Unit,
    private val replayMode: Boolean = false,
) : FrameLayout(context), DefaultLifecycleObserver {
    private var mapView: TextureMapView? = null
    private var line: Polyline? = null
    private var trail: Polyline? = null
    private var marker: Marker? = null
    private var replayMarker: Marker? = null
    private var systemMarker: Marker? = null
    private var liveMarker: Marker? = null
    private var arrowIcon: BitmapDescriptor? = null
    private var pointsToDraw: List<Point> = emptyList()
    private var toMap: ((Point) -> LatLng)? = null
    private var lastFocusRequest = 0

    init {
        contentDescription = "高德地图"
        try {
            MapsInitializer.updatePrivacyShow(context.applicationContext, true, true)
            MapsInitializer.updatePrivacyAgree(context.applicationContext, true)
            val view = TextureMapView(context)
            mapView = view
            addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            view.onCreate(Bundle())
            val map = view.map
            val converter = CoordinateConverter(context.applicationContext)
                .from(CoordinateConverter.CoordType.GPS)
            fun toMap(point: Point): LatLng =
                checkNotNull(converter.coord(LatLng(point.latitude, point.longitude)).convert())
            this.toMap = ::toMap
            val center = toMap(initial ?: Point(22.54, 114.05))
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(center, if (replayMode) 17f else 13f))
            if (!replayMode) marker = initial?.let { map.addMarker(MarkerOptions().position(center)) }
            map.setOnMapLoadedListener { report("高德地图已加载") }
            map.setOnMapClickListener { target ->
                if (replayMode) return@setOnMapClickListener
                try {
                    val selected = checkNotNull(invertMapOffset(Point(target.latitude, target.longitude)) { guess ->
                        val shifted = toMap(guess)
                        Point(shifted.latitude, shifted.longitude)
                    })
                    (marker ?: map.addMarker(MarkerOptions().position(target)).also { marker = it })
                        ?.position = target
                    onPick(selected)
                } catch (error: RuntimeException) {
                    Log.w("LocationLabMap", "AMap coordinate conversion failed", error)
                    report("选点坐标转换失败，请尝试范围内的另一处位置")
                }
            }
            lifecycle.addObserver(this)
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "AMap initialization failed", error)
            report("高德地图初始化失败，请检查 Key 和网络")
            release()
        }
    }

    override fun onResume(owner: LifecycleOwner) { mapView?.onResume() }
    override fun onPause(owner: LifecycleOwner) { mapView?.onPause() }
    override fun onDestroy(owner: LifecycleOwner) { release() }

    fun focusOnLocation(request: Pair<Int, Point>?) {
        if (request == null || request.first == lastFocusRequest) return
        val convert = toMap ?: return
        val map = mapView?.map ?: return
        try {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(convert(request.second), 17f))
            lastFocusRequest = request.first
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "Failed to center map on device location", error)
        }
    }

    /** 计划轨迹：trailMode = true 时画得更淡一些，给实际轨迹让位。 */
    fun drawTrack(points: List<Point>, trailMode: Boolean = false) {
        if (points == pointsToDraw) return
        val convert = toMap ?: return
        val map = mapView?.map ?: return
        try {
            val linePoints = (if (points.size >= 3) points + points.first() else points).map(convert)
            line?.remove()
            line = null
            if (linePoints.size >= 2) {
                line = map.addPolyline(
                    PolylineOptions().addAll(linePoints)
                        .width(if (trailMode) 8f else 12f)
                        .color(if (trailMode) 0x55245ac8 else 0xff245ac8.toInt()),
                )
            }
            if (!replayMode) {
                val last = points.lastOrNull()?.let(convert)
                if (last == null) {
                    marker?.remove()
                    marker = null
                } else {
                    (marker ?: map.addMarker(MarkerOptions().position(last)).also { marker = it })?.position = last
                }
            }
            pointsToDraw = points.toList()
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "Could not render campus track", error)
        }
    }

    /** 实际走过的轨迹：越跑越长的一条线。 */
    fun drawTrail(points: List<Point>) {
        val convert = toMap ?: return
        val map = mapView?.map ?: return
        if (points.size < 2) return
        try {
            val linePoints = points.map(convert)
            val active = trail
            if (active == null) {
                trail = map.addPolyline(
                    PolylineOptions().addAll(linePoints).width(14f).color(0xff1a73e8.toInt()).zIndex(2f),
                )
            } else {
                active.points = linePoints
            }
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "Could not render trail", error)
        }
    }

    fun drawReplayPosition(point: Point?) {
        val convert = toMap ?: return
        val map = mapView?.map ?: return
        if (point == null) return
        try {
            val target = convert(point)
            val active = replayMarker
            if (active == null) {
                replayMarker = map.addMarker(
                    MarkerOptions().position(target)
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
                        .title("校园跑 · 模拟位置"),
                )
            } else {
                active.position = target
            }
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "Could not render playback position", error)
        }
    }

    fun drawSystemPosition(point: Point?) {
        if (point == null) {
            systemMarker?.remove()
            systemMarker = null
            return
        }
        val convert = toMap ?: return
        val map = mapView?.map ?: return
        try {
            val target = convert(point)
            val active = systemMarker
            if (active == null) {
                systemMarker = map.addMarker(
                    MarkerOptions().position(target)
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
                        .zIndex(2f)
                        .title("Android 回读 · mock"),
                )
            } else {
                active.position = target
            }
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "Could not render system callback position", error)
        }
    }

    /** 注入中的实时位置 + 朝向箭头：rotateAngle 与 Location.bearing 一致（0=正北，顺时针）。 */
    fun drawLive(point: Point?, bearing: Float?) {
        val convert = toMap ?: return
        val map = mapView?.map ?: return
        if (point == null) {
            liveMarker?.remove()
            liveMarker = null
            return
        }
        try {
            val target = convert(point)
            val icon = arrowIcon ?: arrowIconOf().also { arrowIcon = it }
            val active = liveMarker
            if (active == null) {
                liveMarker = map.addMarker(
                    MarkerOptions().position(target)
                        .icon(icon)
                        .anchor(0.5f, 0.5f)
                        .setFlat(true)
                        .rotateAngle(bearing ?: 0f)
                        .zIndex(3f)
                        .title("注入中 · 朝向前进方向"),
                )
            } else {
                active.position = target
                active.rotateAngle = bearing ?: 0f
            }
        } catch (error: RuntimeException) {
            Log.w("LocationLabMap", "Could not render live position", error)
        }
    }

    /** 画一支朝北的箭头，rotateAngle 负责旋转。 */
    private fun arrowIconOf(): BitmapDescriptor {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xff1a73e8.toInt()
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xffffffff.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val arrow = Path().apply {
            moveTo(size / 2f, 6f)
            lineTo(size - 12f, size - 12f)
            lineTo(size / 2f, size - 30f)
            lineTo(12f, size - 12f)
            close()
        }
        canvas.drawPath(arrow, fill)
        canvas.drawPath(arrow, stroke)
        return BitmapDescriptorFactory.fromBitmap(bitmap)
    }

    fun release() {
        lifecycle.removeObserver(this)
        val view = mapView ?: return
        mapView = null
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
        view.onDestroy()
        removeAllViews()
    }
}


