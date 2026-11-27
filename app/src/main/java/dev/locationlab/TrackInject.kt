package dev.locationlab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** 注入器对外暴露的运行状态，供界面读取。 */
internal object TrackInjectState {
    @Volatile var running = false
    @Volatile var status = "待机"
    @Volatile var meters = 0.0
    @Volatile var laps = 0
    @Volatile var latitude = 0.0
    @Volatile var longitude = 0.0
    @Volatile var bearing = 0f
    @Volatile var speedKmh = 0.0
    @Volatile var paceSecondsPerKm = 0.0
    @Volatile var elapsedSeconds = 0.0
    @Volatile var trackPoints: List<Point> = emptyList()
    /** "track" 跑圈 / "pin" 定点 */
    @Volatile var mode: String = "track"
    @Volatile var pinPoint: Point? = null
    @Volatile var lapMeters = 400.0
}

/**
 * 把跑道折线持续顶替成 gps / network / fused 的定位。
 *
 * 轨迹不是完美椭圆：叠加了缓慢的横向摆动（相当于跑者在跑道里轻微走线）、
 * 双频配速波动，并把 bearing 按实际位移方向连续计算，箭头始终朝前进方向。
 */
internal class TrackInjectService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val added = mutableListOf<String>()
    private var wakeLock: PowerManager.WakeLock? = null
    private var stalledFrames = 0
    private var lastTrackLats: String? = null
    private var lastTrackLons: String? = null
    private var lastSpeed = 9.2
    private var lastClockwise = false

    // 轨迹状态
    private var distanceMeters = 0.0
    private var baseSpeedMps = 2.55
    private var lastTickNanos = 0L
    private var startedAtNanos = 0L
    private var latRef = 0.0
    private var lonRef = 0.0
    private var cosLat = 1.0
    private var lastEast = 0.0
    private var lastNorth = 0.0
    private var hasLast = false
    private var bearingDeg = 0f
    private var phaseA = 0.0
    private var phaseB = 0.0
    private var phaseC = 0.0
    private var phaseD = 0.0
    private var phaseE = 0.0

    override fun onCreate() {
        super.onCreate()
        createChannel()
        readSavedConfig()
    }

    private val prefs by lazy { getSharedPreferences("track-inject", Context.MODE_PRIVATE) }

    /** 上次运行中的轨迹：进程被系统杀掉后，START_STICKY 拉起时用来自动续跑。 */
    private fun readSavedConfig() {
        if (!prefs.getBoolean("running", false)) return
        lastTrackLats = prefs.getString("lats", null)
        lastTrackLons = prefs.getString("lons", null)
        lastSpeed = prefs.getFloat("speed", 9.2f).toDouble()
        lastClockwise = prefs.getBoolean("clockwise", false)
    }

    private fun saveConfig(lats: String, lons: String, speed: Double, clockwise: Boolean) {
        prefs.edit()
            .putBoolean("running", true)
            .putString("lats", lats)
            .putString("lons", lons)
            .putFloat("speed", speed.toFloat())
            .putBoolean("clockwise", clockwise)
            .apply()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LocationLab:inject").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.edit().putBoolean("running", false).apply()
                stopInjecting()
                stopSelf()
            }
            ACTION_START -> {
                startForegroundInternal()
                // 两条入口都要兼容：界面传 DoubleArray，adb 传逗号分隔字符串
                val latsText = intent.getStringExtra(EXTRA_LATS_STR)
                    ?: intent.getDoubleArrayExtra(EXTRA_LATS)?.joinToString(",")
                    ?: lastTrackLats
                val lonsText = intent.getStringExtra(EXTRA_LONGS_STR)
                    ?: intent.getDoubleArrayExtra(EXTRA_LONGS)?.joinToString(",")
                    ?: lastTrackLons
                if (latsText != null && lonsText != null) {
                    lastTrackLats = latsText
                    lastTrackLons = lonsText
                    lastSpeed = intent.getDoubleExtra(EXTRA_SPEED, lastSpeed)
                    lastClockwise = intent.getBooleanExtra(EXTRA_CLOCKWISE, lastClockwise)
                    saveConfig(latsText, lonsText, lastSpeed, lastClockwise)
                }
                begin(intent)
            }
            null -> {
                // 被系统杀掉后 START_STICKY 重新拉起：按上次的轨迹自动续跑
                if (prefs.getBoolean("running", false)) {
                    startForegroundInternal()
                    Log.i(TAG, "restart after system kill, resuming saved track")
                    begin(null)
                }
            }
        }
        return START_STICKY
    }

    private fun begin(intent: Intent?) {
        job?.cancel()
        val lats = parseArray(lastTrackLats) ?: intent?.getDoubleArrayExtra(EXTRA_LATS)
        val lons = parseArray(lastTrackLons) ?: intent?.getDoubleArrayExtra(EXTRA_LONGS)
        // 定点模式：不跑圈，只把设备钉在一个坐标上
        val pinLat = intent?.getDoubleExtra(EXTRA_PIN_LAT, Double.NaN) ?: Double.NaN
        val pinLon = intent?.getDoubleExtra(EXTRA_PIN_LON, Double.NaN) ?: Double.NaN
        val pin = if (!pinLat.isNaN() && !pinLon.isNaN()) Point(pinLat, pinLon) else null
        val pinMode = pin != null
        val points = if (pinMode) {
            listOf(pin!!)
        } else {
            if (lats == null || lons == null || lats.size != lons.size || lats.size < 3) {
                TrackInjectState.status = "跑道点不足，请重新在地图上生成"
                TrackInjectState.running = false
                return
            }
            lats.indices.map { Point(lats[it], lons[it]) }
        }
        val track = if (pinMode) {
            null
        } else {
            try {
                CampusTrack(points)
            } catch (error: IllegalArgumentException) {
                TrackInjectState.status = "跑道无效：${error.message}"
                TrackInjectState.running = false
                Log.w(TAG, "invalid track", error)
                return
            }
        }

        val speedKmh = (intent?.getDoubleExtra(EXTRA_SPEED, lastSpeed) ?: lastSpeed).coerceIn(1.0, 40.0)
        val clockwise = intent?.getBooleanExtra(EXTRA_CLOCKWISE, lastClockwise) ?: lastClockwise
        baseSpeedMps = speedKmh / 3.6

        added.clear()
        val manager = getSystemService(LocationManager::class.java)
        if (manager == null) {
            TrackInjectState.status = "系统定位服务不可用"
            return
        }
        val report = StringBuilder()
        for (name in PROVIDERS) {
            // 自愈：先清掉上次残留（含 enabled=false 的 stub），再建源
            runCatching { manager.setTestProviderEnabled(name, false) }
            runCatching { manager.removeTestProvider(name) }
            try {
                addTestProvider(manager, name)
                manager.setTestProviderEnabled(name, true)
                added += name
                report.append(name).append(":OK ")
            } catch (error: RuntimeException) {
                report.append(name).append(':').append(error.javaClass.simpleName).append(' ')
                Log.w(TAG, "add/enable failed: $name", error)
            }
        }
        if (added.isEmpty()) {
            TrackInjectState.status = "未能建立测试源：请把本应用设为模拟位置信息应用"
            TrackInjectState.running = false
            return
        }

        // 轨迹起点作为局部 ENU 原点
        latRef = points.first().latitude
        lonRef = points.first().longitude
        cosLat = cos(Math.toRadians(latRef))

        phaseA = Random.nextDouble(0.0, TWO_PI)
        phaseB = Random.nextDouble(0.0, TWO_PI)
        phaseC = Random.nextDouble(0.0, TWO_PI)
        phaseD = Random.nextDouble(0.0, TWO_PI)
        phaseE = Random.nextDouble(0.0, TWO_PI)

        distanceMeters = 0.0
        hasLast = false
        bearingDeg = 0f
        lastTickNanos = 0L
        startedAtNanos = SystemClock.elapsedRealtimeNanos()
        stalledFrames = 0
        acquireWakeLock()
        InjectWatchdogReceiver.schedule(this, true)

        TrackInjectState.trackPoints = points
        TrackInjectState.pinPoint = pin
        TrackInjectState.mode = if (pin != null) "pin" else "track"
        TrackInjectState.lapMeters = track?.lapMeters ?: 0.0
        TrackInjectState.meters = 0.0
        TrackInjectState.laps = 0
        TrackInjectState.speedKmh = speedKmh
        TrackInjectState.running = true
        TrackInjectState.status = report.toString().trim()
        Log.i(TAG, "start ${report.toString().trim()} lap=${track?.lapMeters ?: -1.0} pin=${pin != null}")

        job = scope.launch {
            while (isActive) {
              try {
                val now = SystemClock.elapsedRealtimeNanos()
                val elapsedSeconds = (now - startedAtNanos) / 1e9
                val rawDt = if (lastTickNanos == 0L) 0.0 else (now - lastTickNanos) / 1e9
                lastTickNanos = now
                // 系统把进程冻住再唤醒时，dt 可能是几十秒：截断到 2 秒，避免位置瞬移
                val dt = rawDt.coerceAtMost(2.0)
                if (rawDt > 3.0) stalledFrames++

                // 配速：两个不同周期的正弦叠加，像真实跑者的节奏起伏
                val pace = baseSpeedMps * (1.0 +
                    0.055 * sin(elapsedSeconds / 14.0 + phaseA) +
                    0.020 * sin(elapsedSeconds / 3.7 + phaseB))
                if (TrackInjectState.pinPoint == null) {
                    distanceMeters += pace.coerceAtLeast(0.4) * dt
                }

                val currentTrack = track
                val pin = TrackInjectState.pinPoint
                val latitude: Double
                val longitude: Double
                if (pin != null) {
                    // 定点模式：坐标不动，bearing 归零
                    latitude = pin.latitude
                    longitude = pin.longitude
                    bearingDeg = 0f
                    hasLast = false
                } else if (currentTrack != null) {
                    val base = currentTrack.pointAt(distanceMeters, clockwise)
                    val ahead = currentTrack.pointAt(distanceMeters + 2.0, clockwise)
                    // 闭环取点：起跑头 2 米要绕到圈尾，否则 pointAt 会收到负里程
                    val behindDistance =
                        if (distanceMeters >= 2.0) distanceMeters - 2.0 else distanceMeters - 2.0 + currentTrack.lapMeters
                    val behind = currentTrack.pointAt(behindDistance, clockwise)

                    // 局部 ENU（米）
                    val bx = (base.longitude - lonRef) * METERS_PER_DEG * cosLat
                    val by = (base.latitude - latRef) * METERS_PER_DEG
                    val ax = (ahead.longitude - lonRef) * METERS_PER_DEG * cosLat
                    val ay = (ahead.latitude - latRef) * METERS_PER_DEG
                    val cx = (behind.longitude - lonRef) * METERS_PER_DEG * cosLat
                    val cy = (behind.latitude - latRef) * METERS_PER_DEG

                    val tx = ax - cx
                    val ty = ay - cy
                    val tlen = hypot(tx, ty).coerceAtLeast(1e-6)
                    val nx = -ty / tlen
                    val ny = tx / tlen

                    // 横向偏移 = 逐圈漂移 + 短周期小抖。
                    // 漂移周期取圈长的非整数倍（1.37 / 0.61 圈），每圈同里程处位置都不同，圈与圈不重合；
                    // 幅度合计 ≤1.5 m，仍在跑道宽度量级内。
                    val lapLength = currentTrack.lapMeters.coerceAtLeast(1.0)
                    val perLapDrift =
                        0.75 * sin(TWO_PI * distanceMeters / (lapLength * 1.37) + phaseD) +
                        0.30 * sin(TWO_PI * distanceMeters / (lapLength * 0.61) + phaseE)
                    val shortWobble = 0.22 * sin(distanceMeters / 9.7 + phaseA) +
                        0.10 * sin(distanceMeters / 2.9 + phaseC) +
                        0.05 * sin(distanceMeters / 1.1 + phaseB)
                    val lateral = perLapDrift + shortWobble

                    val east = bx + nx * lateral
                    val north = by + ny * lateral
                    latitude = latRef + north / METERS_PER_DEG
                    longitude = lonRef + east / (METERS_PER_DEG * cosLat)

                    // bearing 按真实位移方向计算（每移动 ≥0.4 m 更新一次，再做平滑）
                    if (hasLast) {
                        val dEast = east - lastEast
                        val dNorth = north - lastNorth
                        if (hypot(dEast, dNorth) >= 0.4) {
                            val raw = Math.toDegrees(atan2(dEast, dNorth)).toFloat()
                            bearingDeg = smoothBearing(bearingDeg, raw)
                        }
                    } else {
                        bearingDeg = Math.toDegrees(atan2(tx, ty)).toFloat()
                    }
                    lastEast = east
                    lastNorth = north
                    hasLast = true
                } else {
                    latitude = latRef
                    longitude = lonRef
                }

                TrackInjectState.meters = distanceMeters
                TrackInjectState.elapsedSeconds = elapsedSeconds
                TrackInjectState.laps = currentTrack?.let { floor(distanceMeters / it.lapMeters).toInt() } ?: 0
                TrackInjectState.latitude = latitude
                TrackInjectState.longitude = longitude
                TrackInjectState.bearing = bearingDeg
                TrackInjectState.speedKmh = pace * 3.6
                TrackInjectState.paceSecondsPerKm = 1000.0 / pace.coerceAtLeast(0.1)

                var errors = 0
                for (name in added) {
                    try {
                        manager.setTestProviderLocation(name, build(name, latitude, longitude, pace.toFloat()))
                    } catch (error: RuntimeException) {
                        errors++
                        Log.w(TAG, "publish failed: $name", error)
                    }
                }
                TrackInjectState.status = String.format(
                    Locale.ROOT,
                    "%s %.0f 米 / %d 圈 · 配速 %s · %.6f,%.6f · %.0f°",
                    if (errors == 0) "注入中" else "部分失败",
                    distanceMeters, TrackInjectState.laps,
                    formatPace(TrackInjectState.paceSecondsPerKm), latitude, longitude, bearingDeg,
                )
                notifyProgress()
              } catch (error: RuntimeException) {
                // 单帧异常不能让注入循环整个挂掉
                TrackInjectState.status = "单帧异常：" + (error.message ?: error.javaClass.simpleName)
                Log.w(TAG, "tick failed", error)
              }
              delay(TICK_MS)
            }
        }
    }

    /** 角度平滑：处理 0/360 环绕，避免箭头跳一下。 */
    private fun smoothBearing(previous: Float, next: Float): Float {
        var delta = next - previous
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        val smoothed = previous + delta * 0.45f
        return ((smoothed % 360f) + 360f) % 360f
    }

    /** 秒/公里 → "6'30"" */
    private fun formatPace(secondsPerKm: Double): String {
        if (secondsPerKm <= 0.0 || !secondsPerKm.isFinite()) return "--"
        val total = secondsPerKm.roundToInt()
        return "%d'%02d\"".format(total / 60, total % 60)
    }

    private fun parseArray(value: String?): DoubleArray? {
        if (value.isNullOrBlank()) return null
        val parsed = value.split(',').mapNotNull { it.trim().toDoubleOrNull() }
        return if (parsed.size < 3) null else parsed.toDoubleArray()
    }

    @Suppress("DEPRECATION")
    private fun addTestProvider(manager: LocationManager, name: String) {
        if (Build.VERSION.SDK_INT >= 31) {
            manager.addTestProvider(
                name,
                ProviderProperties.Builder()
                    .setAccuracy(ProviderProperties.ACCURACY_FINE)
                    .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                    .setHasAltitudeSupport(true)
                    .setHasSpeedSupport(true)
                    .setHasBearingSupport(true)
                    .build(),
            )
        } else {
            manager.addTestProvider(
                name, false, true, false, false, true, true, true,
                ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE,
            )
        }
    }

    private fun build(provider: String, latitude: Double, longitude: Double, speedMps: Float): Location =
        Location(provider).apply {
            this.latitude = latitude
            this.longitude = longitude
            accuracy = 4.5f
            speed = speedMps
            bearing = bearingDeg
            altitude = 18.5
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            extras = Bundle().apply {
                putInt("satellites", 9)
                putInt("maxCn0", 25)
                putInt("meanCn0", 16)
            }
        }

    private fun stopInjecting() {
        job?.cancel()
        job = null
        val manager = getSystemService(LocationManager::class.java)
        val report = StringBuilder()
        if (manager != null) {
            // 不依赖 added：即使服务被系统重启过，也把三个 provider 都尝试清一遍
            for (name in (added + PROVIDERS).distinct()) {
                runCatching { manager.setTestProviderEnabled(name, false) }
                try {
                    manager.removeTestProvider(name)
                    report.append(name).append(":已移除 ")
                } catch (error: RuntimeException) {
                    report.append(name).append(":移除失败 ")
                    Log.w(TAG, "remove failed: $name", error)
                }
            }
        }
        added.clear()
        releaseWakeLock()
        InjectWatchdogReceiver.schedule(this, false)
        TrackInjectState.running = false
        TrackInjectState.status = "已停止 · ${report.toString().trim()}"
        Log.i(TAG, "stop ${report.toString().trim()}")
        runCatching { stopForeground(true) }
    }

    private fun startForegroundInternal() {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("Liberun 计圈中")
            .setContentText("顶替 gps / network / fused")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFY_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFY_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "轨迹计圈", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun notifyProgress() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        manager.notify(
            NOTIFY_ID,
            builder
                .setContentTitle(String.format(Locale.ROOT, "%.0f 米 · %d 圈", TrackInjectState.meters, TrackInjectState.laps))
                .setContentText(String.format(Locale.ROOT, "配速 %s · 停顿 %d 次",
                    formatPace(TrackInjectState.paceSecondsPerKm), stalledFrames))
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true)
                .build(),
        )
    }

    override fun onDestroy() {
        if (TrackInjectState.running) stopInjecting()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "LocationLabInject"
        private const val CHANNEL_ID = "locationlab.inject"
        private const val NOTIFY_ID = 41
        private const val TICK_MS = 500L
        private const val METERS_PER_DEG = 111_194.9
        private const val TWO_PI = Math.PI * 2
        private val PROVIDERS = listOf("gps", "network", "fused")

        const val ACTION_START = "dev.locationlab.INJECT_START"
        const val ACTION_STOP = "dev.locationlab.INJECT_STOP"
        const val EXTRA_LATS = "lats"
        const val EXTRA_LONGS = "lons"
        const val EXTRA_LATS_STR = "latsStr"
        const val EXTRA_LONGS_STR = "lonsStr"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_CLOCKWISE = "clockwise"
        const val EXTRA_PIN_LAT = "pinLat"
        const val EXTRA_PIN_LON = "pinLon"

        fun start(context: Context, points: List<Point>, speedKmh: Double, clockwise: Boolean) {
            val intent = Intent(context, TrackInjectService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LATS, points.map { it.latitude }.toDoubleArray())
                putExtra(EXTRA_LONGS, points.map { it.longitude }.toDoubleArray())
                putExtra(EXTRA_SPEED, speedKmh)
                putExtra(EXTRA_CLOCKWISE, clockwise)
            }
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        /** 定点模式：把设备定位钉在一个坐标上。 */
        fun startPin(context: Context, point: Point) {
            val intent = Intent(context, TrackInjectService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PIN_LAT, point.latitude)
                putExtra(EXTRA_PIN_LON, point.longitude)
                putExtra(EXTRA_SPEED, 0.0)
            }
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TrackInjectService::class.java).apply { action = ACTION_STOP })
        }
    }
}















