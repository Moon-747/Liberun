package dev.locationlab

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 主界面：选弯心 → 调参数 → 开始注入。说明文字都收进 [GuideScreen]。
 */
@Composable
internal fun TrackInjectScreen(openMap: Boolean = false, openPin: Boolean = false, onClose: (() -> Unit)? = null) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf(openMap) }
    var showGuide by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(openPin) }
    var showRun by remember { mutableStateOf(TrackInjectState.running) }
    var anchors by remember { mutableStateOf(listOf<Point>()) }
    var nodes by remember { mutableStateOf(listOf<Point>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var lapText by remember { mutableStateOf("400") }
    var radiusText by remember { mutableStateOf("") }
    var straightText by remember { mutableStateOf("") }
    var aspectText by remember { mutableStateOf("") }
    var paceText by remember { mutableStateOf("6:30") }
    var clockwise by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(TrackInjectState.running) }
    var status by remember { mutableStateOf(TrackInjectState.status) }
    var meters by remember { mutableStateOf(TrackInjectState.meters) }
    var laps by remember { mutableStateOf(TrackInjectState.laps) }
    var livePoint by remember { mutableStateOf<Point?>(null) }
    var paceLive by remember { mutableStateOf(0.0) }

    val fineLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            fineLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            running = TrackInjectState.running
            status = TrackInjectState.status
            meters = TrackInjectState.meters
            laps = TrackInjectState.laps
            paceLive = TrackInjectState.paceSecondsPerKm
            livePoint = if (TrackInjectState.latitude == 0.0 && TrackInjectState.longitude == 0.0) null
            else Point(TrackInjectState.latitude, TrackInjectState.longitude)
            // 已经在跑时直接进入运行页（包括被系统拉起续跑的情况）
            if (running && !editing && TrackInjectState.trackPoints.size >= 3) showRun = true
            delay(500)
        }
    }

    LaunchedEffect(lapText, radiusText, straightText, aspectText, anchors) {
        val first = anchors.getOrNull(0)
        val second = anchors.getOrNull(1)
        if (first != null && second != null) {
            nodes = try {
                standardTrack(
                    first,
                    second,
                    lapMeters = lapText.trim().toDoubleOrNull() ?: 400.0,
                    radiusOverride = radiusText.trim().toDoubleOrNull(),
                    straightOverride = straightText.trim().toDoubleOrNull(),
                    curveAspect = aspectText.trim().toDoubleOrNull() ?: 1.0,
                )
            } catch (invalid: IllegalArgumentException) {
                error = invalid.message
                emptyList()
            }
        }
    }

    val track = remember(nodes) {
        nodes.takeIf { it.size >= 3 }?.let { runCatching { CampusTrack(it) }.getOrNull() }
    }

    Box(Modifier.fillMaxSize().background(Glass.Page)) {
        Box(Modifier.fillMaxWidth().height(320.dp).background(Glass.ambient))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
            GlassTopBar("Liberun", "轨迹计圈") {
                TextButton({ showGuide = true }) { Text("说明", color = Glass.Tint, fontSize = 14.sp) }
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

                ContentCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { editing = true },
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text(
                                if (anchors.isEmpty()) "选择弯心" else "重选弯心",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        FilledTonalButton(
                            onClick = { showPin = true },
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("定点", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (track != null) {
                        Text(
                            String.format(Locale.ROOT, "单圈 %.1f 米 · %d 个点", track.lapMeters, nodes.size),
                            fontSize = 12.sp,
                            color = Glass.SecondaryLabel,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    error?.let {
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                    }
                }

                ContentCard(title = "跑道参数") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactField("单圈（米）", lapText, { lapText = it }, Modifier.weight(1f))
                        CompactField("半径", radiusText, { radiusText = it }, Modifier.weight(1f), "自动")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactField("直道", straightText, { straightText = it }, Modifier.weight(1f), "两点")
                        CompactField("弯道形状", aspectText, { aspectText = it }, Modifier.weight(1f), "1.0")
                    }
                }

                ContentCard(title = "配速") {
                    CompactField("分钟 / 公里", paceText, { paceText = it }, Modifier.fillMaxWidth())
                    val pace = parsePace(paceText)
                    Text(
                        pace?.let {
                            String.format(Locale.ROOT, "单圈约 %.0f 秒 · 折合 %.1f km/h", it * 0.4 * 60, 60 / it)
                        } ?: "格式 6:30 或 6.5",
                        fontSize = 12.sp,
                        color = Glass.SecondaryLabel,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Checkbox(clockwise, { clockwise = it })
                        Text("顺时针", fontSize = 14.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (nodes.size < 3) {
                                error = "先选两个弯心"
                            } else {
                                error = null
                                TrackInjectService.start(
                                    context.applicationContext,
                                    nodes,
                                    paceToKmh(paceText),
                                    clockwise,
                                )
                                showRun = true
                            }
                        },
                        enabled = nodes.size >= 3,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1.2f).height(46.dp),
                    ) { Text("开始计圈", fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                    OutlinedButton(
                        onClick = {
                            TrackInjectService.stop(context.applicationContext)
                            showRun = false
                        },
                        enabled = running,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) { Text("停止", fontSize = 14.sp, color = Glass.SecondaryLabel) }
                }

                ContentCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (running) "运行中" else "待机",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Glass.Label,
                            modifier = Modifier.weight(1f),
                        )
                        if (paceLive > 0.0) {
                            Text(formatPace(paceLive), fontSize = 13.sp, color = Glass.SecondaryLabel)
                        }
                    }
                    if (running) {
                        Text(
                            String.format(Locale.ROOT, "%.0f 米 · %d 圈", meters, laps),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                            color = Glass.Label,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        livePoint?.let {
                            Text(
                                String.format(Locale.ROOT, "%.6f, %.6f · %.0f°", it.latitude, it.longitude, TrackInjectState.bearing),
                                fontSize = 12.sp,
                                color = Glass.SecondaryLabel,
                            )
                        }
                    } else {
                        val note = status.takeIf { it.isNotBlank() && it != "待机" && !it.startsWith("待机") }
                        if (note != null) {
                            Text(note, fontSize = 12.sp, color = Glass.SecondaryLabel, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }

                KeepAliveCard()
                Spacer(Modifier.height(24.dp))
            }
        }

        if (showGuide) GuideScreen { showGuide = false }
        if (showPin) PointPinScreen { showPin = false }
        val runTrack = if (nodes.size >= 3) nodes else TrackInjectState.trackPoints
        if (showRun && runTrack.size >= 3) {
            RunScreen(track = runTrack) {
                TrackInjectService.stop(context.applicationContext)
                showRun = false
            }
        }
    }

    if (editing) {
        MapPicker(
            point = anchors.lastOrNull() ?: if (running && TrackInjectState.latitude != 0.0) {
                Point(TrackInjectState.latitude, TrackInjectState.longitude)
            } else null,
            verify = false,
            onVerify = {},
            onPick = { picked ->
                if (nodes.size >= 3) {
                    nodes = emptyList()
                    anchors = listOf(picked)
                    error = null
                } else {
                    val first = anchors.firstOrNull()
                    if (first == null) {
                        anchors = listOf(picked)
                        error = null
                    } else {
                        anchors = listOf(first, picked)
                        error = null
                    }
                }
            },
            status = error.orEmpty(),
            onClose = { editing = false },
            trackNodes = if (nodes.size >= 3) nodes else anchors,
            onUndo = {
                nodes = emptyList()
                anchors = emptyList()
                error = null
            },
            trackHint = when {
                nodes.size >= 3 -> "已生成闭环 · 再点地图可重选"
                anchors.isEmpty() -> "点一个弯道的圆心（内场一侧）"
                else -> "再点对面弯道的圆心"
            },
            livePosition = if (running && TrackInjectState.latitude != 0.0) {
                Point(TrackInjectState.latitude, TrackInjectState.longitude)
            } else null,
            liveBearing = TrackInjectState.bearing,
        )
    }
}

@Composable
private fun CompactField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label, fontSize = 12.sp) },
        placeholder = placeholder?.let { { Text(it, fontSize = 13.sp, color = Glass.TertiaryLabel) } },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
    )
}

@Composable
private fun KeepAliveCard() {
    val context = LocalContext.current
    val powerManager = context.getSystemService(android.os.PowerManager::class.java)
    var whitelisted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            whitelisted = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
            delay(1000)
        }
    }
    ContentCard(title = "后台保活") {
        OutlinedButton(
            onClick = {
                val intent = android.content.Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:${context.packageName}"),
                )
                runCatching { context.startActivity(intent) }
            },
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
        ) {
            Text(
                if (whitelisted) "已在电池优化白名单" else "加入电池优化白名单",
                fontSize = 14.sp,
                color = if (whitelisted) Glass.TertiaryLabel else Glass.Tint,
            )
        }
    }
}

/** 解析 "6:30" / "6'30" / "6.5"（分钟/公里）。 */
internal fun parsePace(text: String): Double? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val sep = t.indexOfFirst { it == ':' || it == '\'' || it == '’' || it == '分' }
    val value = if (sep > 0) {
        val minutes = t.substring(0, sep).toDoubleOrNull() ?: return null
        val seconds = t.substring(sep + 1).filter { c -> c.isDigit() || c == '.' }.toDoubleOrNull() ?: 0.0
        minutes + seconds / 60.0
    } else {
        t.toDoubleOrNull() ?: return null
    }
    return value.takeIf { it > 0.0 }
}

internal fun paceToKmh(text: String): Double {
    val pace = parsePace(text) ?: 6.5
    return (60.0 / pace).coerceIn(1.0, 40.0)
}

internal fun formatPace(secondsPerKm: Double): String {
    if (secondsPerKm <= 0.0 || !secondsPerKm.isFinite()) return "--"
    val total = Math.round(secondsPerKm).toInt()
    return "%d'%02d\"".format(total / 60, total % 60)
}






