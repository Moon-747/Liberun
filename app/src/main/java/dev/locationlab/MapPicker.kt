package dev.locationlab

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.net.http.HttpResponseCache
import android.util.Log
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.*

@Composable
fun MapPicker(point: Point?, verify: Boolean, onVerify: (Boolean) -> Unit,
              onPick: (Point) -> Unit, status: String, onClose: () -> Unit,
              trackNodes: List<Point>? = null, onUndo: () -> Unit = {},
              trackHint: String? = null, replayPosition: Point? = null,
              systemPosition: Point? = null,
              livePosition: Point? = null, liveBearing: Float? = null,
              replayControls: (@Composable () -> Unit)? = null) {
    val pick = rememberUpdatedState(onPick)
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var agreed by rememberSaveable { mutableStateOf(false) }
    var osm by rememberSaveable { mutableStateOf(false) }
    var mapStatus by rememberSaveable { mutableStateOf("") }
    var locationStatus by remember { mutableStateOf("") }
    var requestCount by remember { mutableStateOf(0) }
    var focusRequest by remember { mutableStateOf<Pair<Int, Point>?>(null) }
    val locationPermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    fun hasLocationPermission() = locationPermissions.any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocationPermission()) requestCount++
        else locationStatus = "未授予位置权限，可继续在地图上手动选点"
    }
    LaunchedEffect(agreed, osm) {
        if (agreed && !osm && replayControls == null && BuildConfig.AMAP_CONFIGURED && point == null &&
            requestCount == 0 && hasLocationPermission()
        ) requestCount++
    }
    LaunchedEffect(requestCount) {
        if (requestCount == 0) return@LaunchedEffect
        locationStatus = "正在获取当前位置…"
        try {
            val location = currentDevicePoint(context.applicationContext)
            if (location == null) locationStatus = "暂未获取当前位置，请检查系统定位后重试"
            else {
                focusRequest = requestCount to location
                locationStatus = "已定位到当前位置"
            }
        } catch (error: IllegalStateException) {
            locationStatus = error.message ?: "当前位置暂不可用"
        } catch (error: SecurityException) {
            locationStatus = "位置权限不可用，请检查系统设置"
        }
    }
    LaunchedEffect(agreed, osm) {
        if (agreed && !osm && mapStatus.isEmpty()) {
            delay(12_000)
            if (mapStatus.isEmpty()) mapStatus = "高德地图加载较慢，请检查网络和 Key"
        }
    }
    Dialog(onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        replayControls != null -> "校园跑地图回放"
                        trackNodes == null -> "地图选点"
                        else -> "绘制校园跑道"
                    },
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClose) { Text("返回") }
                }
                val mapModifier = Modifier.fillMaxWidth().weight(1f)
                when {
                    osm -> AndroidView(
                        modifier = mapModifier,
                        factory = { TileMap(it, point) { selected -> pick.value(selected) } },
                        onRelease = TileMap::release,
                    )
                    BuildConfig.AMAP_CONFIGURED && agreed -> AndroidView(
                        modifier = mapModifier,
                        factory = {
                            AmapPanel(it, lifecycle, point, { selected -> pick.value(selected) },
                                { message -> mapStatus = message }, replayMode = replayControls != null)
                        },
                        update = { panel ->
                            trackNodes?.let(panel::drawTrack)
                            panel.drawLive(livePosition, liveBearing)
                            panel.drawReplayPosition(replayPosition)
                            if (replayControls != null) panel.drawSystemPosition(systemPosition)
                            panel.focusOnLocation(focusRequest)
                        },
                        onRelease = AmapPanel::release,
                    )
                    else -> Column(mapModifier.padding(16.dp), verticalArrangement = Arrangement.Center) {
                        if (BuildConfig.AMAP_CONFIGURED) {
                            Text("高德地图 SDK 会连接高德服务以加载地图。请阅读高德开放平台隐私政策后选择是否启用。")
                            TextButton({
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://lbs.amap.com/pages/privacy/"))) }
                            }) { Text("高德开放平台隐私政策") }
                            Button({ agreed = true }) { Text("同意并加载高德地图") }
                        } else {
                            Text("高德地图尚未配置。请在项目 local.properties 中设置 AMAP_API_KEY 并重新构建。")
                        }
                        if (trackNodes == null) TextButton({ osm = true }) { Text("尝试 OpenStreetMap 底图") }
                    }
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (osm) TextButton({
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://www.openstreetmap.org/copyright"))) }
                    }) { Text("© OpenStreetMap contributors") }
                    if (!osm && agreed) Text(mapStatus.ifEmpty { "正在加载高德地图…" })
                    if (!osm && agreed && replayControls == null) {
                        TextButton({
                            if (hasLocationPermission()) requestCount++
                            else requestPermission.launch(locationPermissions)
                        }) { Text("定位到当前位置") }
                        if (locationStatus.isNotEmpty()) Text(locationStatus, style = MaterialTheme.typography.bodySmall)
                    }
                    if (replayControls != null) {
                        replayControls()
                    } else if (trackNodes == null) {
                        Text(point?.let { String.format(Locale.ROOT, "WGS-84  %.6f, %.6f", it.latitude, it.longitude) }
                            ?: "轻点地图设置测试坐标")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("系统接口验证", Modifier.weight(1f))
                            Switch(verify, onVerify)
                        }
                    } else {
                        Text(trackHint ?: "沿跑道依次点选 · 已选 ${trackNodes.size} 点")
                        TextButton(onUndo, enabled = trackNodes.isNotEmpty()) { Text("撤销上一点") }
                    }
                    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private data class Tile(val z: Int, val x: Int, val y: Int)

private class TileMap(context: Context, point: Point?, private val pick: (Point) -> Unit) : View(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cache = LruCache<Tile, Bitmap>(72)
    private val pending = mutableSetOf<Tile>()
    private val failed = LruCache<Tile, Boolean>(128)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val density = resources.displayMetrics.density
    private val size = 256.0 * density
    private var zoom = 13
    private val initial = point ?: Point(22.54, 114.05)
    private var x = longitudeX(initial.longitude)
    private var y = latitudeY(initial.latitude)
    private var marker = point
    private var zoomRatio = 1f
    private val world get() = size * (1 shl zoom)

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            zoomRatio = 1f
            return true
        }
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomRatio *= detector.scaleFactor
            if (zoomRatio > 1.45f || zoomRatio < 0.69f) {
                adjustZoom(if (zoomRatio > 1) 1 else -1)
                zoomRatio = 1f
            }
            return true
        }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true
        override fun onScroll(first: MotionEvent?, current: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!scale.isInProgress && current.pointerCount == 1) {
                x = wrap(x + dx / world)
                y = (y + dy / world).coerceIn(0.0, 1.0)
                invalidate()
            }
            return true
        }
        override fun onDoubleTap(event: MotionEvent): Boolean {
            adjustZoom(1)
            return true
        }
        override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
            if (!visibleTile) return false
            val tx = wrap(x + (event.x - width / 2.0) / world)
            val ty = (y + (event.y - height / 2.0) / world).coerceIn(0.0, 1.0)
            val selected = Point(Math.toDegrees(atan(sinh(PI * (1 - 2 * ty)))), tx * 360 - 180)
            marker = selected
            pick(selected)
            invalidate()
            performClick()
            return true
        }
    })
    private var visibleTile = false

    init {
        contentDescription = "地图，可拖动、缩放和点选"
        runCatching {
            if (HttpResponseCache.getInstalled() == null) {
                HttpResponseCache.install(File(context.cacheDir, "map-http"), 32L * 1024 * 1024)
            }
        }.onFailure { Log.w("LocationLabMap", "Map cache unavailable", it) }
    }

    override fun performClick() = super.performClick()
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scale.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    private fun adjustZoom(delta: Int) {
        zoom = (zoom + delta).coerceIn(1, 19)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xffe5e9ef.toInt())
        val n = 1 shl zoom
        val left = x * world - width / 2.0
        val top = y * world - height / 2.0
        visibleTile = false
        var waiting = false
        for (column in floor(left / size).toInt()..floor((left + width) / size).toInt()) {
            for (row in floor(top / size).toInt()..floor((top + height) / size).toInt()) {
                if (row !in 0 until n) continue
                val tile = Tile(zoom, Math.floorMod(column, n), row)
                val bitmap = cache.get(tile)
                if (bitmap != null) {
                    visibleTile = true
                    val px = column * size - left
                    val py = row * size - top
                    rect.set(px.toFloat(), py.toFloat(), (px + size).toFloat(), (py + size).toFloat())
                    canvas.drawBitmap(bitmap, null, rect, paint)
                } else if (failed.get(tile) == null) {
                    waiting = true
                    request(tile)
                }
            }
        }
        if (!visibleTile) {
            paint.color = 0xff343b48.toInt()
            paint.textSize = 14 * density
            paint.textAlign = Paint.Align.CENTER
            val message = if (waiting) "正在加载底图…" else "底图加载失败，请联网后重开地图"
            if (contentDescription != message) contentDescription = message
            canvas.drawText(message, width / 2f, height / 2f, paint)
        } else if (contentDescription != "地图，可拖动、缩放和点选") {
            contentDescription = "地图，可拖动、缩放和点选"
        }
        marker?.let {
            val dx = wrap(longitudeX(it.longitude) - x + 0.5) - 0.5
            val px = (width / 2.0 + dx * world).toFloat()
            val py = (latitudeY(it.latitude) * world - top).toFloat()
            paint.color = -1
            canvas.drawCircle(px, py, 9 * density, paint)
            paint.color = 0xff6049ab.toInt()
            canvas.drawCircle(px, py, 6 * density, paint)
        }
    }

    private fun request(tile: Tile) {
        if (pending.size >= 12 || !pending.add(tile)) return
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { download(tile) }
            pending.remove(tile)
            if (bitmap == null) failed.put(tile, true) else cache.put(tile, bitmap)
            invalidate()
        }
    }

    private fun download(tile: Tile): Bitmap? = runCatching {
        val connection = URL("https://tile.openstreetmap.org/${tile.z}/${tile.x}/${tile.y}.png")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("User-Agent", "LocationLab/0.1 (dev.locationlab)")
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            connection.disconnect()
        }
    }.onFailure { Log.w("LocationLabMap", "Tile request failed", it) }.getOrNull()

    fun release() {
        scope.cancel()
        cache.evictAll()
    }

    private fun longitudeX(longitude: Double) = (longitude + 180) / 360
    private fun latitudeY(latitude: Double) =
        (1 - asinh(tan(Math.toRadians(latitude.coerceIn(-85.05112878, 85.05112878)))) / PI) / 2
    private fun wrap(value: Double) = value - floor(value)
}

