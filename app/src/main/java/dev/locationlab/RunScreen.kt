package dev.locationlab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 运行页：大数字统计 + 实时高德地图 + 圆形结束键。
 * 风格沿用玻璃/卡片体系，配色跟主界面一致。
 */
@Composable
internal fun RunScreen(track: List<Point>, onStop: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var agreed by remember { mutableStateOf(false) }
    var meters by remember { mutableStateOf(TrackInjectState.meters) }
    var elapsed by remember { mutableStateOf(TrackInjectState.elapsedSeconds) }
    var live by remember { mutableStateOf<Point?>(null) }
    var bearing by remember { mutableStateOf(0f) }
    val trail = remember { mutableStateListOf<Point>() }
    var lastMeters by remember { mutableStateOf(0.0) }

    LaunchedEffect(Unit) {
        while (true) {
            meters = TrackInjectState.meters
            elapsed = TrackInjectState.elapsedSeconds
            bearing = TrackInjectState.bearing
            live = if (TrackInjectState.latitude == 0.0 && TrackInjectState.longitude == 0.0) null
            else Point(TrackInjectState.latitude, TrackInjectState.longitude)
            // 采样实际走过的点，形成一条逐渐生长的轨迹。
            // 相邻两点距离超过 30 m 视为"跳变"（服务重启 / 位置被别的会话改写），
            // 这时直接断开重画，避免地图上出现一条横穿操场的直线。
            // 里程回退说明注入被重启过（distance 归零），轨迹也要重来
            if (meters + 5.0 < lastMeters) {
                trail.clear()
            }
            lastMeters = meters
            live?.let { point ->
                val last = trail.lastOrNull()
                val step = last?.let { CampusRunDistance(it, point) } ?: 0.0
                when {
                    last == null -> trail.add(point)
                    step >= 30.0 -> {
                        trail.clear()
                        trail.add(point)
                    }
                    step >= 1.0 -> {
                        trail.add(point)
                        if (trail.size > 600) trail.removeAt(0)
                    }
                }
            }
            delay(500)
        }
    }

    val averagePaceSeconds = if (meters > 1.0) elapsed / (meters / 1000.0) else 0.0

    Box(Modifier.fillMaxSize().background(Glass.Page)) {
        Box(Modifier.fillMaxWidth().height(300.dp).background(Glass.ambient))
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
            GlassTopBar("计圈", "本机定位由本次会话接管") {}

            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StatsCard(
                    kilometers = meters / 1000.0,
                    elapsedSeconds = elapsed,
                    paceSeconds = averagePaceSeconds,
                    points = track.size,
                )

                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White),
                ) {
                    if (agreed) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                AmapPanel(
                                    ctx,
                                    lifecycle,
                                    track.firstOrNull(),
                                    onPick = {},
                                    report = {},
                                    replayMode = true,
                                )
                            },
                            update = { panel ->
                                panel.drawTrack(track, trailMode = true)
                                panel.drawTrail(trail.toList())
                                panel.drawLive(live, bearing)
                            },
                            onRelease = AmapPanel::release,
                        )
                    } else {
                        Column(
                            Modifier.fillMaxSize().padding(20.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("实时地图需要加载高德底图", fontSize = 14.sp, color = Glass.SecondaryLabel)
                            Spacer(Modifier.height(12.dp))
                            Button({ agreed = true }, shape = RoundedCornerShape(22.dp), modifier = Modifier.height(44.dp)) {
                                Text("加载地图", fontSize = 14.sp)
                            }
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.verticalGradient(listOf(Color(0xFF5B7BF0), Color(0xFF3B54CC))),
                            )
                            .clickable { onStop() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("结束", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}


@Composable
private fun StatsCard(kilometers: Double, elapsedSeconds: Double, paceSeconds: Double, points: Int) {
    ContentCard {
        Row(Modifier.fillMaxWidth()) {
            StatCell(
                value = String.format(Locale.ROOT, "%.2f", kilometers),
                label = "公里",
                modifier = Modifier.weight(1f),
            )
            StatCell(
                value = formatDuration(elapsedSeconds),
                label = "时长",
                modifier = Modifier.weight(1.2f),
            )
            StatCell(
                value = if (paceSeconds > 0) formatPace(paceSeconds) else "--'--\"",
                label = "配速",
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "轨迹 $points 个点 · 由本次会话生成",
            fontSize = 11.sp,
            color = Glass.TertiaryLabel,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
            color = Glass.Label,
            textAlign = TextAlign.Center,
        )
        Text(label, fontSize = 12.sp, color = Glass.SecondaryLabel)
    }
}

/** 两个坐标的球面距离（米），用于抽稀轨迹点。 */
private fun CampusRunDistance(a: Point, b: Point): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians((b.longitude - a.longitude + 540) % 360 - 180)
    val h = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
        Math.cos(Math.toRadians(a.latitude)) * Math.cos(Math.toRadians(b.latitude)) *
        Math.sin(dLon / 2) * Math.sin(dLon / 2)
    return 2 * 6_371_008.8 * Math.asin(Math.sqrt(h.coerceIn(0.0, 1.0)))
}

private fun formatDuration(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    return "%02d:%02d:%02d".format(total / 3600, (total % 3600) / 60, total % 60)
}



