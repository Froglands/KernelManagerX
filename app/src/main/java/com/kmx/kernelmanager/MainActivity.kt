package com.kmx.kernelmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kmx.kernelmanager.core.*
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private val Bg = Color(0xFF080B10)
private val Panel = Color(0xFF141B25)
private val Cyan = Color(0xFF62E6D5)
private val Muted = Color(0xFF9AA9B8)
private val Orange = Color(0xFFFFB45C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        setContent { KernelManagerXApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KernelManagerXApp() {
    var rootGranted by remember { mutableStateOf(false) }
    var rootMessage by remember { mutableStateOf("Checking root access…") }
    var snapshot by remember { mutableStateOf(DeviceSnapshot()) }
    var selectedTab by remember { mutableStateOf("Overview") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var noticeGood by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    suspend fun refresh() {
        busy = true
        val rootResult = withContext(Dispatchers.IO) { RootAccess.check() }
        rootGranted = rootResult.first
        rootMessage = rootResult.second
        snapshot = if (rootGranted) withContext(Dispatchers.IO) { KernelController.snapshot() } else DeviceSnapshot()
        busy = false
    }

    LaunchedEffect(Unit) { refresh() }

    // Keep telemetry fresh while the dashboard is visible and root is available.
    LaunchedEffect(rootGranted, selectedTab) {
        if (!rootGranted) return@LaunchedEffect
        val interval = when (selectedTab) {
            "CPU", "GPU" -> 900L
            "RAM", "zRAM" -> 1100L
            else -> 1500L
        }
        while (rootGranted) {
            delay(interval)
            if (!busy) snapshot = withContext(Dispatchers.IO) { KernelController.snapshot() }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Cyan, background = Bg, surface = Panel,
        onPrimary = Color(0xFF06110F), onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(
            containerColor = Bg,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("KERNEL MANAGER X", fontSize = 11.sp, color = Muted, letterSpacing = 2.sp)
                            Text("Device Control", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    },
                    actions = {
                        IconButton(onClick = { scope.launch { refresh() } }, enabled = !busy) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Rounded.Refresh, "Refresh", tint = Cyan)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF0D131B)) {
                    listOf("Overview", "Live", "CPU", "GPU", "RAM", "zRAM", "Thermal", "Battery").forEach { tab ->
                        val icon = when (tab) {
                            "CPU" -> Icons.Rounded.Memory
                            "GPU" -> Icons.Rounded.Tune
                            "RAM" -> Icons.Rounded.Memory
                            "zRAM" -> Icons.Rounded.Compress
                            "Thermal" -> Icons.Rounded.Thermostat
                            "Battery" -> Icons.Rounded.BatteryChargingFull
                            "Overview" -> Icons.Rounded.Dashboard
                            "Live" -> Icons.Rounded.MonitorHeart
                            else -> Icons.Rounded.Dashboard
                        }
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            icon = { Icon(icon, null) },
                            label = { Text(tab, fontSize = 9.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Cyan, selectedTextColor = Cyan,
                                indicatorColor = Color(0xFF203A40),
                                unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ROOT POWERED KERNEL CONTROL", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                            Text("KM X", color = Cyan, fontSize = 32.sp, fontWeight = FontWeight.Black)
                        }
                        Surface(color = if (rootGranted) Color(0xFF15352F) else Color(0xFF3A2A19),
                            shape = RoundedCornerShape(50)) {
                            Text(if (rootGranted) "ROOT ACTIVE" else "ROOT REQUIRED",
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                color = if (rootGranted) Cyan else Orange, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Security, null, tint = if (rootGranted) Cyan else Orange)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(if (rootGranted) "Root access granted" else "Root access required", fontWeight = FontWeight.Bold)
                                Text(rootMessage, color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
                when (selectedTab) {
                    "Overview" -> {
                        item {
                            Overview(snapshot, rootGranted, enabled = !busy, onCpuCoreToggle = { core, online ->
                                scope.launch {
                                    busy = true
                                    val result = withContext(Dispatchers.IO) { KernelController.setCpuCoreOnline(core, online) }
                                    noticeGood = result.first
                                    notice = result.second
                                    refresh()
                                    snackbar.showSnackbar(notice)
                                }
                            })
                        }
                    }
                    "Live" -> {
                        item { LiveMonitor(snapshot, rootGranted) }
                        item {
                            CpuCoreControlCard(snapshot.cpuCores, enabled = !busy, onToggle = { core, online ->
                                scope.launch {
                                    busy = true
                                    val result = withContext(Dispatchers.IO) { KernelController.setCpuCoreOnline(core, online) }
                                    noticeGood = result.first
                                    notice = result.second
                                    refresh()
                                    snackbar.showSnackbar(notice)
                                }
                            })
                        }
                    }
                    "CPU" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else item {
                            GlassCard {
                                Text("LIVE CPU MONITOR", color = Cyan, fontWeight = FontWeight.Bold)
                                Text("Updates every 0.9 seconds", color = Muted, fontSize = 10.sp)
                                snapshot.cpuCores.forEach { core ->
                                    KeyValue("CPU ${core.id} • ${core.clusterLabel}",
                                        if (core.isOnline) "${core.usagePercent.toInt()}% • ${formatMHz(core.currentFreq)}" else "Offline")
                                }
                            }
                        }
                        if (rootGranted && snapshot.cpuPolicies.isEmpty()) item { InfoCard("CPU policies not detected", "This kernel did not expose cpufreq policies.") }
                        else {
                            item {
                                CpuCoreControlCard(snapshot.cpuCores, enabled = !busy, onToggle = { core, online ->
                                    scope.launch {
                                        busy = true
                                        val result = withContext(Dispatchers.IO) { KernelController.setCpuCoreOnline(core, online) }
                                        noticeGood = result.first
                                        notice = result.second
                                        refresh()
                                        snackbar.showSnackbar(notice)
                                    }
                                })
                            }
                            items(snapshot.cpuPolicies, key = { it.path }) { policy ->
                            CpuPolicyCard(policy, onApply = { min, max ->
                                scope.launch {
                                    busy = true
                                    val result = withContext(Dispatchers.IO) { KernelController.setCpuRange(policy, min, max) }
                                    noticeGood = result.first
                                    notice = result.second
                                    refresh()
                                    snackbar.showSnackbar(notice)
                                }
                            }, onGovernor = { governor ->
                                scope.launch {
                                    busy = true
                                    val result = withContext(Dispatchers.IO) { KernelController.setCpuGovernor(policy, governor) }
                                    noticeGood = result.first
                                    notice = result.second
                                    refresh()
                                    snackbar.showSnackbar(notice)
                                }
                            }, enabled = !busy)
                            }
                        }
                    }
                    "GPU" -> {
                        val gpu = snapshot.gpu
                        if (!rootGranted) item { EmptyRootCard() }
                        else if (gpu == null) item { InfoCard("GPU control interface not detected", "This kernel does not expose a recognized GPU devfreq control interface. CPU, thermal, and battery features can still work.") }
                        else item {
                            GpuCard(gpu, enabled = !busy, onApply = { min, max ->
                                scope.launch {
                                    busy = true
                                    val result = withContext(Dispatchers.IO) { KernelController.setGpuRange(gpu, min, max) }
                                    noticeGood = result.first
                                    notice = result.second
                                    refresh()
                                    snackbar.showSnackbar(notice)
                                }
                            })
                        }
                    }
                    "RAM" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else item {
                            val m = snapshot.memory
                            val pct = if (m.totalMb > 0) m.usedMb.toFloat() / m.totalMb else 0f
                            GlassCard {
                                Text("LIVE RAM MONITOR", color = Cyan, fontWeight = FontWeight.Bold)
                                Text("${(pct * 100).toInt()}%", fontSize = 34.sp, color = Cyan, fontWeight = FontWeight.Bold)
                                LinearProgressIndicator(progress = { pct.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(9.dp), color = Cyan)
                                KeyValue("Used", "${m.usedMb} MB")
                                KeyValue("Available", "${m.availableMb} MB")
                                KeyValue("Total", "${m.totalMb} MB")
                                Text("Live refresh: 1.1 seconds", color = Muted, fontSize = 10.sp)
                            }
                        }
                    }
                    "zRAM" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else item {
                            val m = snapshot.memory
                            val pct = if (m.zramTotalMb > 0) m.zramUsedMb.toFloat() / m.zramTotalMb else 0f
                            GlassCard {
                                Text("LIVE zRAM MONITOR", color = Cyan, fontWeight = FontWeight.Bold)
                                Text("${(pct * 100).toInt()}%", fontSize = 34.sp, color = Color(0xFF9C8CFF), fontWeight = FontWeight.Bold)
                                LinearProgressIndicator(progress = { pct.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(9.dp), color = Color(0xFF9C8CFF))
                                KeyValue("Used", "${m.zramUsedMb} MB")
                                KeyValue("Virtual size", "${m.zramTotalMb} MB")
                                KeyValue("Original", "${m.zramOriginalMb} MB")
                                KeyValue("Compressed", "${m.zramCompressedMb} MB")
                                Text("Live refresh: 1.1 seconds", color = Muted, fontSize = 10.sp)
                            }
                        }
                    }
                    "Thermal" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else {
                            item { InfoCard("Thermal sensors", "Only recognized temperature sensors are shown. Invalid sentinel values and level indicators are excluded.") }
                            items(snapshot.thermals) { sensor ->
                                RowCard {
                                    Column(Modifier.weight(1f)) {
                                        Text(sensor.name, fontWeight = FontWeight.Medium)
                                        Text("Kernel thermal zone", color = Muted, fontSize = 10.sp)
                                    }
                                    Text(String.format(Locale.US, "%.1f°C", sensor.celsius),
                                        color = if (sensor.celsius >= 60) Orange else Cyan, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    "Battery" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else item {
                            GlassCard {
                                Text("BATTERY STATUS", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                                Text("${snapshot.batteryLevel}%", fontSize = 38.sp, color = Cyan, fontWeight = FontWeight.Bold)
                                Text(snapshot.batteryStatus, color = Muted)
                                HorizontalDivider(color = Color(0xFF293440))
                                KeyValue("Temperature", snapshot.batteryTemp)
                                KeyValue("Voltage", snapshot.batteryVoltage)
                                KeyValue("Current", snapshot.batteryCurrent)
                                Text("Monitoring only. Charging controls are not enabled in this build.", color = Orange, fontSize = 11.sp)
                            }
                        }
                    }
                }
                item {
                    Text("KM X v0.3.0 • Hardware-aware controller", color = Color(0xFF667482),
                        fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun LiveMonitor(snapshot: DeviceSnapshot, root: Boolean) {
    var ramHistory by remember { mutableStateOf(listOf<Float>()) }
    var zramHistory by remember { mutableStateOf(listOf<Float>()) }
    var gpuHistory by remember { mutableStateOf(listOf<Float>()) }
    LaunchedEffect(snapshot.memory.usedMb, snapshot.memory.zramUsedMb, snapshot.gpu?.busy) {
        fun append(old: List<Float>, value: Float) = (old + value.coerceIn(0f, 100f)).takeLast(48)
        val mem = snapshot.memory
        ramHistory = append(ramHistory, if (mem.totalMb > 0) mem.usedMb * 100f / mem.totalMb else 0f)
        zramHistory = append(zramHistory, if (mem.zramTotalMb > 0) mem.zramUsedMb * 100f / mem.zramTotalMb else 0f)
        gpuHistory = append(gpuHistory, snapshot.gpu?.busy?.filter { it.isDigit() || it == '.' }?.toFloatOrNull() ?: 0f)
    }
    val cores = snapshot.cpuCores
    val memory = snapshot.memory
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Text("LIVE MONITOR", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("${android.os.Build.MODEL} • ${cores.count { it.isOnline }} / ${cores.size} cores online", color = Muted, fontSize = 11.sp)
            Text("Telemetry refreshes every 2.5 seconds", color = Muted, fontSize = 10.sp)
        }
        Text("CPU PER CORE", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        if (cores.isEmpty()) InfoCard("CPU core telemetry unavailable", "This kernel does not expose per-core online state.")
        else cores.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { core ->
                    Surface(modifier = Modifier.weight(1f), color = Color(0xFF050A0D), shape = RoundedCornerShape(8.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Cyan.copy(alpha = 0.8f))) {
                        Column(Modifier.padding(vertical = 18.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("CPU ${core.id} • ${if (core.isOnline) core.usagePercent.toInt() else 0}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (core.isOnline && core.currentFreq > 0) formatMHz(core.currentFreq) else "Offline", color = Cyan, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(core.clusterLabel, color = Muted, fontSize = 10.sp)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("GPU", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        if (snapshot.gpu != null) {
            MetricHistoryChart("GPU LOAD", gpuHistory, snapshot.gpu.busy, Cyan)
            GlassCard { KeyValue("GPU", snapshot.gpu.name); KeyValue("Current frequency", formatMHz(snapshot.gpu.currentFreq)); KeyValue("Maximum frequency", formatMHz(snapshot.gpu.maxFreq)); KeyValue("Governor", snapshot.gpu.governor.ifBlank { "—" }) }
        } else InfoCard("GPU telemetry unavailable", "No supported GPU devfreq interface was detected.")
        Text("MEMORY", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        if (root && memory.totalMb > 0) MetricHistoryChart("RAM USAGE", ramHistory, "${memory.usedMb} / ${memory.totalMb} MB", Cyan, "Used ${memory.usedMb} MB • Free ${memory.availableMb} MB")
        else InfoCard("RAM telemetry unavailable", "Memory statistics are not exposed.")
        if (root && memory.zramTotalMb > 0) MetricHistoryChart("zRAM USAGE", zramHistory, "${memory.zramUsedMb} / ${memory.zramTotalMb} MB", Color(0xFF9C8CFF), "Original ${memory.zramOriginalMb} MB • Compressed ${memory.zramCompressedMb} MB")
        else InfoCard("zRAM unavailable", "No active zRAM statistics were detected.")
    }
}

@Composable
private fun MetricHistoryChart(title: String, values: List<Float>, current: String, tint: Color, detail: String = "") {
    GlassCard {
        Text(title, color = Muted, fontSize = 10.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
        Text(current, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val points = values.takeLast(48)
            if (points.size >= 2) {
                val path = androidx.compose.ui.graphics.Path()
                points.forEachIndexed { index, value ->
                    val x = size.width * index / (points.size - 1).toFloat()
                    val y = size.height * (1f - value.coerceIn(0f, 100f) / 100f)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                drawLine(tint.copy(alpha = 0.18f), androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            }
        }
        if (detail.isNotBlank()) Text(detail, color = Muted, fontSize = 10.sp)
    }
}
@Composable
private fun Overview(
    snapshot: DeviceSnapshot,
    root: Boolean,
    enabled: Boolean,
    onCpuCoreToggle: (CpuCore, Boolean) -> Unit
) {
    val memory = snapshot.memory
    val ramFraction = if (memory.totalMb > 0) memory.usedMb.toFloat() / memory.totalMb else 0f
    val zramFraction = if (memory.zramTotalMb > 0) memory.zramUsedMb.toFloat() / memory.zramTotalMb else 0f
    val cpuCurrent = snapshot.cpuPolicies.maxOfOrNull { it.currentFreq } ?: 0L
    val cpuLabel = if (cpuCurrent > 0) formatMHz(cpuCurrent) else "—"
    val gpuLabel = snapshot.gpu?.let { formatMHz(it.currentFreq) } ?: "Not detected"
    val gpuLoad = snapshot.gpu?.busy?.takeIf { it.isNotBlank() } ?: "—"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("DEVICE OVERVIEW", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                    Text(android.os.Build.MODEL, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("${android.os.Build.MANUFACTURER} • ${android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown"}",
                        color = Muted, fontSize = 11.sp)
                }
                Surface(color = Color(0xFF15352F), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Speed, null, tint = Cyan)
                        Text("LIVE", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            KeyValue("Android", android.os.Build.VERSION.RELEASE)
            KeyValue("Kernel", snapshot.kernel.ifBlank { "—" })
            KeyValue("CPU load avg", if (root) memory.loadAverage else "—")
        }

        Text("PERFORMANCE", color = Cyan, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryTile("CPU CLOCK", cpuLabel, "${snapshot.cpuPolicies.size} policies", Icons.Rounded.Memory, Modifier.weight(1f))
            TelemetryTile("GPU CLOCK", gpuLabel, "Load $gpuLoad", Icons.Rounded.Tune, Modifier.weight(1f))
        }

        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Memory, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("CPU", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            snapshot.cpuCores.chunked(4).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { core ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (core.isOnline) formatMHz(core.currentFreq) else "OFF", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("CPU ${core.id}", color = Muted, fontSize = 9.sp)
                            Text("${core.usagePercent.toInt()}%", color = Cyan, fontSize = 10.sp)
                        }
                    }
                    repeat(4 - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            KeyValue("System load", if (root) memory.loadAverage else "—")
            KeyValue("Little cluster max freq", snapshot.cpuPolicies.firstOrNull()?.let { formatMHz(it.maxFreq) } ?: "—")
            KeyValue("Big cluster max freq", snapshot.cpuPolicies.lastOrNull()?.let { formatMHz(it.maxFreq) } ?: "—")
            KeyValue("Governor", snapshot.cpuPolicies.map { it.governor }.distinct().joinToString(" / ").ifBlank { "—" })
        }

        Text("MEMORY", color = Cyan, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Storage, null, tint = Cyan)
                Spacer(Modifier.width(9.dp))
                Text("RAM usage", fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(if (root && memory.totalMb > 0) "${(ramFraction * 100).toInt()}%" else "—",
                    color = Cyan, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(9.dp))
            LinearProgressIndicator(
                progress = { if (root) ramFraction.coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = Cyan, trackColor = Color(0xFF263440)
            )
            Spacer(Modifier.height(8.dp))
            KeyValue("Used", if (root && memory.totalMb > 0) "${memory.usedMb} MB" else "—")
            KeyValue("Available", if (root && memory.totalMb > 0) "${memory.availableMb} MB" else "—")
            KeyValue("Total", if (root && memory.totalMb > 0) "${memory.totalMb} MB" else "—")
        }

        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Compress, null, tint = Cyan)
                Spacer(Modifier.width(9.dp))
                Text("zRAM compression", fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(if (root && memory.zramTotalMb > 0) "${(zramFraction * 100).toInt()}%" else "Not detected",
                    color = if (memory.zramTotalMb > 0) Cyan else Muted, fontSize = 11.sp)
            }
            if (root && memory.zramTotalMb > 0) {
                Spacer(Modifier.height(9.dp))
                LinearProgressIndicator(
                    progress = { zramFraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = Color(0xFF9C8CFF), trackColor = Color(0xFF263440)
                )
                Spacer(Modifier.height(8.dp))
                KeyValue("Used in RAM", "${memory.zramUsedMb} MB")
                KeyValue("Original data", "${memory.zramOriginalMb} MB")
                KeyValue("Compressed data", "${memory.zramCompressedMb} MB")
                KeyValue("Virtual size", "${memory.zramTotalMb} MB")
                val saved = (memory.zramOriginalMb - memory.zramCompressedMb).coerceAtLeast(0)
                KeyValue("Approx. compression saving", "$saved MB")
            } else {
                Text("No active zRAM device or statistics exposed by this kernel.", color = Muted, fontSize = 11.sp)
            }
        }

        Text("THERMALS & POWER", color = Cyan, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryTile("BATTERY", if (root) "${snapshot.batteryLevel}%" else "—",
                if (root) snapshot.batteryTemp else "—", Icons.Rounded.BatteryChargingFull, Modifier.weight(1f))
            TelemetryTile("HOTTEST SENSOR", if (root) snapshot.thermals.firstOrNull()?.let { String.format(Locale.US, "%.1f°C", it.celsius) } ?: "—" else "—",
                "${snapshot.thermals.size} sensors", Icons.Rounded.Thermostat, Modifier.weight(1f))
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.BatteryChargingFull, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("BATTERY", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            KeyValue("Charge level", if (root) "${snapshot.batteryLevel}%" else "—")
            KeyValue("Status", if (root) snapshot.batteryStatus else "—")
            KeyValue("Temperature", if (root) snapshot.batteryTemp else "—")
            KeyValue("Voltage", if (root) snapshot.batteryVoltage else "—")
            KeyValue("Current", if (root) snapshot.batteryCurrent else "—")
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Settings, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("SYSTEM", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            KeyValue("Load average", if (root) memory.loadAverage else "—")
            KeyValue("Android", android.os.Build.VERSION.RELEASE)
            KeyValue("Kernel", snapshot.kernel.ifBlank { "—" })
            KeyValue("Architecture", android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "—")
        }
        Text("Telemetry is discovered from available kernel interfaces. Unsupported readings are shown as unavailable, never simulated.",
            color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun TelemetryTile(
    title: String,
    value: String,
    detail: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    Surface(modifier, color = Color(0xFF111B25), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Cyan, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(title, color = Muted, fontSize = 9.sp, letterSpacing = 0.8.sp)
            }
            Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(detail, color = Muted, fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun CpuCoreControlCard(
    cores: List<CpuCore>,
    enabled: Boolean,
    onToggle: (CpuCore, Boolean) -> Unit
) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Memory, null, tint = Cyan)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("CPU CORE CONTROL", fontWeight = FontWeight.Bold)
                Text("\${cores.count { it.isOnline }} / \${cores.size} cores online", color = Muted, fontSize = 10.sp)
            }
            Surface(color = Color(0xFF15352F), shape = RoundedCornerShape(50)) {
                Text("HOTPLUG", Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (cores.isEmpty()) {
            Text("CPU core online controls are not exposed by this kernel.", color = Muted, fontSize = 11.sp)
        } else {
            Spacer(Modifier.height(8.dp))
            cores.forEach { core ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("CPU \${core.id}", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text(
                            when {
                                !core.canToggle -> "Always online / not controllable"
                                core.isOnline -> "Online"
                                else -> "Offline"
                            },
                            color = if (core.isOnline) Cyan else Muted,
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = core.isOnline,
                        onCheckedChange = { onToggle(core, it) },
                        enabled = enabled && core.canToggle
                    )
                }
            }
        }
        Text("CPU0 is protected. The app also prevents disabling the last online core.",
            color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun CpuPolicyCard(
    policy: CpuPolicy,
    enabled: Boolean,
    onApply: (Long, Long) -> Unit,
    onGovernor: (String) -> Unit
) {
    var minIndex by remember(policy.path, policy.minFreq, policy.frequencies) {
        mutableFloatStateOf(policy.frequencies.indexOf(policy.minFreq).coerceAtLeast(0).toFloat())
    }
    var maxIndex by remember(policy.path, policy.maxFreq, policy.frequencies) {
        mutableFloatStateOf(policy.frequencies.indexOf(policy.maxFreq).coerceAtLeast(0).toFloat())
    }
    var governor by remember(policy.path, policy.governor) { mutableStateOf(policy.governor) }
    var expanded by remember { mutableStateOf(false) }
    val freqs = policy.frequencies
    val safeMaxIndex = maxIndex.coerceAtLeast(minIndex).coerceAtMost((freqs.size - 1).coerceAtLeast(0).toFloat())
    val safeMinIndex = minIndex.coerceAtMost(safeMaxIndex)
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(policy.label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("CPUs ${policy.relatedCpus} • ${policy.driver}", color = Muted, fontSize = 10.sp)
            }
            Surface(color = Color(0xFF15352F), shape = RoundedCornerShape(50)) {
                Text(policy.governor.uppercase(), Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (freqs.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            KeyValue("Minimum", formatMHz(freqs[safeMinIndex.toInt()]))
            Slider(value = safeMinIndex, onValueChange = { minIndex = it.coerceAtMost(maxIndex) },
                valueRange = 0f..(freqs.size - 1).toFloat(), steps = (freqs.size - 2).coerceAtLeast(0), enabled = enabled)
            KeyValue("Maximum", formatMHz(freqs[safeMaxIndex.toInt()]))
            Slider(value = safeMaxIndex, onValueChange = { maxIndex = it.coerceAtLeast(minIndex) },
                valueRange = 0f..(freqs.size - 1).toFloat(), steps = (freqs.size - 2).coerceAtLeast(0), enabled = enabled)
            Text("Current: ${formatMHz(policy.currentFreq)} • Hardware table: ${freqs.size} steps",
                color = Muted, fontSize = 10.sp)
            Spacer(Modifier.height(8.dp))
            Box {
                OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text("Governor: $governor")
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Rounded.ArrowDropDown, null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    policy.governors.forEach { item ->
                        DropdownMenuItem(text = { Text(item) }, onClick = {
                            governor = item
                            expanded = false
                            onGovernor(item)
                        })
                    }
                }
            }
            Button(
                onClick = { onApply(freqs[safeMinIndex.toInt()], freqs[safeMaxIndex.toInt()]) },
                enabled = enabled && freqs.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color(0xFF06110F))
            ) { Text("Apply CPU limits", fontWeight = FontWeight.Bold) }
        } else {
            Text("Frequency table unavailable; manual writes are disabled.", color = Orange, fontSize = 11.sp)
        }
        Text("WALT hispeed: ${policy.waltHispeedFreq.ifBlank { "—" }} • load: ${policy.waltHispeedLoad.ifBlank { "—" }}",
            color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun GpuCard(gpu: GpuInfo, enabled: Boolean, onApply: (Long, Long) -> Unit) {
    var minIndex by remember(gpu.minFreq, gpu.frequencies) {
        mutableFloatStateOf(gpu.frequencies.indexOf(gpu.minFreq).coerceAtLeast(0).toFloat())
    }
    var maxIndex by remember(gpu.maxFreq, gpu.frequencies) {
        mutableFloatStateOf(gpu.frequencies.indexOf(gpu.maxFreq).coerceAtLeast(0).toFloat())
    }
    val freqs = gpu.frequencies
    val safeMax = maxIndex.coerceAtLeast(minIndex).coerceAtMost((freqs.size - 1).coerceAtLeast(0).toFloat())
    val safeMin = minIndex.coerceAtMost(safeMax)
    GlassCard {
        Text("GPU CONTROL INTERFACE", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
        Text(gpu.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Governor: ${gpu.governor} • Load: ${gpu.busy.ifBlank { "—" }}", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        KeyValue("Current clock", formatMHz(gpu.currentFreq))
        KeyValue("Minimum", formatMHz(if (freqs.isNotEmpty()) freqs[safeMin.toInt()] else gpu.minFreq))
        if (freqs.isNotEmpty()) Slider(value = safeMin, onValueChange = { minIndex = it.coerceAtMost(maxIndex) },
            valueRange = 0f..(freqs.size - 1).toFloat(), steps = (freqs.size - 2).coerceAtLeast(0), enabled = enabled)
        KeyValue("Maximum", formatMHz(if (freqs.isNotEmpty()) freqs[safeMax.toInt()] else gpu.maxFreq))
        if (freqs.isNotEmpty()) Slider(value = safeMax, onValueChange = { maxIndex = it.coerceAtLeast(minIndex) },
            valueRange = 0f..(freqs.size - 1).toFloat(), steps = (freqs.size - 2).coerceAtLeast(0), enabled = enabled)
        Button(
            onClick = { if (freqs.isNotEmpty()) onApply(freqs[safeMin.toInt()], freqs[safeMax.toInt()]) },
            enabled = enabled && freqs.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color(0xFF06110F))
        ) { Text("Apply GPU limits", fontWeight = FontWeight.Bold) }
        Text("GPU frequencies are read from the driver's own available table.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = Panel.copy(alpha = 0.96f), shape = RoundedCornerShape(22.dp), tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color(0xFF101820), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
            Text(value, color = Cyan, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InfoCard(title: String, description: String) {
    GlassCard {
        Text(title, fontWeight = FontWeight.Bold)
        Text(description, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun EmptyRootCard() = InfoCard("Root access required",
    "Grant Kernel Manager X superuser permission in your root manager (for example KernelSU, KernelSU-Next, or Magisk). Kernel controls remain unavailable until root is verified.")

@Composable
private fun RowCard(content: @Composable RowScope.() -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun KeyValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 11.sp)
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

private fun formatMHz(value: Long): String = when {
    value >= 10_000_000L -> String.format(Locale.US, "%.0f MHz", value / 1_000_000.0) // Devfreq reports Hz
    value >= 100_000L -> String.format(Locale.US, "%.0f MHz", value / 1000.0)       // cpufreq reports kHz
    else -> "$value kHz"
}
