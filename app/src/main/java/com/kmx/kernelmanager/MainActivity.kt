package com.kmx.kernelmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
        // 300 ms target polling while the app is foregrounded and root is available.
        // A refresh is skipped while a control write is in progress.
        while (rootGranted) {
            val started = System.nanoTime()
            if (!busy) snapshot = withContext(Dispatchers.IO) { KernelController.snapshot() }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            delay((300L - elapsedMs).coerceAtLeast(0L))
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
                    listOf("Overview", "CPU", "GPU", "RAM", "zRAM", "Thermal", "Battery", "Display").forEach { tab ->
                        val icon = when (tab) {
                            "CPU" -> Icons.Rounded.Memory
                            "GPU" -> Icons.Rounded.Tune
                            "RAM" -> Icons.Rounded.Memory
                            "zRAM" -> Icons.Rounded.Compress
                            "Thermal" -> Icons.Rounded.Thermostat
                            "Battery" -> Icons.Rounded.BatteryChargingFull
                            "Display" -> Icons.Rounded.Tune
                            "Overview" -> Icons.Rounded.Dashboard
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
                    "CPU" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else item {
                            GlassCard {
                                Text("LIVE CPU MONITOR", color = Cyan, fontWeight = FontWeight.Bold)
                                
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
                            GpuCard(gpu, displayName = snapshot.graphics.renderer.takeIf { it != "—" } ?: "GPU", enabled = !busy, onApply = { min, max ->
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
                    "Display" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else item { DisplayControlCard() }
                    }
                    "Battery" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else {
                            item {
                                GlassCard {
                                    Text("BATTERY", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                                    Text("${snapshot.batteryLevel}%", fontSize = 38.sp, color = Cyan, fontWeight = FontWeight.Bold)
                                    KeyValue("Status", snapshot.batteryStatus)
                                    KeyValue("Health", snapshot.batteryHealth)
                                    KeyValue("Temperature", snapshot.batteryTemp)
                                    KeyValue("Voltage", snapshot.batteryVoltage)
                                    KeyValue("Current", snapshot.batteryCurrent)
                                    KeyValue("Charge counter", snapshot.batteryChargeCounter)
                                    KeyValue("Cycle count", snapshot.batteryCycleCount)
                                    KeyValue("Technology", snapshot.batteryTechnology)
                                }
                            }
                            item {
                                GlassCard {
                                    Text("USB POWER", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                                    KeyValue("Connection", if (snapshot.usbOnline == "1") "Connected" else if (snapshot.usbOnline == "0") "Disconnected" else snapshot.usbOnline)
                                    KeyValue("Type", snapshot.usbType)
                                    KeyValue("USB voltage", snapshot.usbVoltage)
                                    KeyValue("USB current", snapshot.usbCurrent)
                                    KeyValue("Input power", snapshot.usbPower)
                                }
                            }
                        }
                    }
                }
                item { TabDescriptionCard(selectedTab) }
            }
        }
    }
}

@Composable
private fun TabDescriptionCard(tab: String) {
    val description = when (tab) {
        "Overview" -> "A live summary of CPU, GPU, memory, battery and thermal activity. Values depend on the telemetry exposed by your device kernel."
        "CPU" -> "Monitor per-core frequency and utilization, manage supported CPU online states, and tune CPU frequency policies and governors. Unsupported controls are hidden."
        "GPU" -> "Inspect GPU load, clock speed and driver information. Frequency limits are available only when the GPU driver exposes a writable devfreq interface."
        "RAM" -> "Track physical memory usage and available memory. Android reclaims cached memory automatically, so free memory is not the same as unused performance."
        "zRAM" -> "View compressed swap usage and compression statistics. These values are read-only; changing zRAM configuration requires device-specific kernel support."
        "Thermal" -> "Review valid temperature sensors reported by the kernel. Sensor labels and availability vary by device, and this page does not disable thermal protection."
        "Battery" -> "Monitor battery health, temperature, voltage, current and charging input. USB readings appear only when the charging driver exports those measurements."
        "Display" -> "Adjust screen brightness, refresh rate and Night Light color temperature. Some options depend on Android version, display modes and vendor implementation."
        else -> "Device telemetry and controls are discovered dynamically from the running system."
    }
    GlassCard {
        Text("ABOUT THIS TAB", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(5.dp))
        Text(description, color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
    }
}

private object DisplayController {
    private fun command(value: String): Pair<Boolean, String> {
        val result = Shell.cmd(value).exec()
        return result.isSuccess to result.out.joinToString("\n")
    }
    fun read(value: String): String = command(value).second.trim().lineSequence().lastOrNull().orEmpty()
    fun supportedRefreshRates(): List<Int> {
        val output = command("dumpsys display 2>/dev/null").second
        return Regex("fps=([0-9]+(?:\\.[0-9]+)?)").findAll(output)
            .mapNotNull { it.groupValues[1].toDoubleOrNull()?.toInt() }
            .filter { it in 30..240 }.distinct().sorted()
    }
    fun apply(brightness: Int, nightLight: Boolean, temperature: Int, refreshRate: Int?): Pair<Boolean, String> {
        val commands = mutableListOf(
            "settings put system screen_brightness_mode 0",
            "settings put system screen_brightness ${brightness.coerceIn(1, 255)}",
            "settings put secure night_display_color_temperature ${temperature.coerceIn(1000, 10000)}",
            "settings put secure night_display_activated ${if (nightLight) 1 else 0}"
        )
        if (refreshRate != null) {
            commands += "settings put system peak_refresh_rate $refreshRate"
            commands += "settings put system min_refresh_rate $refreshRate"
        }
        return command(commands.joinToString(" && "))
    }
}

@Composable
private fun DisplayControlCard() {
    var brightness by remember { mutableFloatStateOf(128f) }
    var temperature by remember { mutableFloatStateOf(5000f) }
    var nightLight by remember { mutableStateOf(false) }
    var rates by remember { mutableStateOf(emptyList<Int>()) }
    var selectedRate by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf("Loading display settings…") }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val b = DisplayController.read("settings get system screen_brightness").toFloatOrNull()
            val t = DisplayController.read("settings get secure night_display_color_temperature").toFloatOrNull()
            val n = DisplayController.read("settings get secure night_display_activated")
            val r = DisplayController.supportedRefreshRates()
            val currentRate = DisplayController.read("settings get system peak_refresh_rate").toFloatOrNull()
            Triple(b, t, Triple(n, r, currentRate))
        }.let { values ->
            brightness = (values.first ?: 128f).coerceIn(1f, 255f)
            temperature = (values.second ?: 5000f).coerceIn(1000f, 10000f)
            nightLight = values.third.first == "1"
            rates = values.third.second
            selectedRate = values.third.second.firstOrNull { it == values.third.third?.toInt() }
            message = "Settings loaded. Apply to save changes."
        }
        loading = false
    }
    GlassCard {
        Text("SCREEN BRIGHTNESS", color = Cyan, fontWeight = FontWeight.Bold)
        KeyValue("Brightness", "${brightness.toInt()} / 255")
        Slider(value = brightness, onValueChange = { brightness = it }, valueRange = 1f..255f, enabled = !loading)
        HorizontalDivider(color = Color(0xFF293440))
        Spacer(Modifier.height(10.dp))
        Text("REFRESH RATE", color = Cyan, fontWeight = FontWeight.Bold)
        if (rates.isEmpty()) {
            Text("Supported display modes could not be detected. Refresh-rate control is unavailable on this device.", color = Muted, fontSize = 11.sp)
        } else {
            Text("Select a detected mode", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                rates.forEach { rate ->
                    FilterChip(selected = selectedRate == rate, onClick = { selectedRate = rate }, label = { Text("${rate} Hz") })
                }
            }
        }
        HorizontalDivider(color = Color(0xFF293440))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("NIGHT LIGHT", color = Cyan, fontWeight = FontWeight.Bold)
                Text("Warmer screen tones reduce blue light at night.", color = Muted, fontSize = 10.sp)
            }
            Switch(checked = nightLight, onCheckedChange = { nightLight = it })
        }
        KeyValue("Color temperature", "${temperature.toInt()} K")
        Slider(value = temperature, onValueChange = { temperature = it }, valueRange = 1000f..10000f, enabled = nightLight)
        Button(onClick = {
            loading = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { DisplayController.apply(brightness.toInt(), nightLight, temperature.toInt(), selectedRate) }
                message = if (result.first) "Display settings applied." else "Could not apply all settings: ${result.second}"
                loading = false
            }
        }, enabled = !loading, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color(0xFF06110F))) {
            Text(if (loading) "Please wait…" else "Apply display settings", fontWeight = FontWeight.Bold)
        }
        Text(message, color = Muted, fontSize = 10.sp)
        Text("Refresh-rate and Night Light settings may be overridden by the device manufacturer or automatic display policies. RGB calibration and vendor color profiles are not exposed unless the device provides a supported interface.", color = Muted, fontSize = 10.sp)
    }
}
@Composable
private fun Overview(snapshot: DeviceSnapshot, root: Boolean, enabled: Boolean, onCpuCoreToggle: (CpuCore, Boolean) -> Unit) {
    val m = snapshot.memory
    val ram = if (m.totalMb > 0) m.usedMb.toFloat() / m.totalMb else 0f
    val zram = if (m.zramTotalMb > 0) m.zramUsedMb.toFloat() / m.zramTotalMb else 0f
    val little = snapshot.cpuPolicies.firstOrNull()
    val big = snapshot.cpuPolicies.lastOrNull()
    val gpu = snapshot.gpu
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Memory, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("CPU", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            if (snapshot.cpuCores.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    snapshot.cpuCores.forEach { core ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (core.isOnline) formatMHz(core.currentFreq) else "OFF", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("CPU${core.id}", color = Muted, fontSize = 9.sp)
                            Text("${core.usagePercent.toInt()}%", color = Cyan, fontSize = 9.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            KeyValue("System load", if (root) m.loadAverage else "—")
            KeyValue("Little cluster max freq", little?.let { formatMHz(it.maxFreq) } ?: "—")
            KeyValue("Big cluster max freq", big?.let { formatMHz(it.maxFreq) } ?: "—")
            KeyValue("Governor", snapshot.cpuPolicies.map { it.governor }.distinct().joinToString(" / ").ifBlank { "—" })
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tune, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("GPU", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            if (gpu == null) Text("—", color = Muted)
            else {
                KeyValue("Usage", gpu.busy)
                KeyValue("Current freq", formatMHz(gpu.currentFreq))
                KeyValue("Max freq", formatMHz(gpu.maxFreq))
            }
            KeyValue("Vendor", snapshot.graphics.vendor)
            KeyValue("Renderer", snapshot.graphics.renderer)
            KeyValue("OpenGL version", snapshot.graphics.version)
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Storage, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("MEMORY", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            Text("RAM", fontWeight = FontWeight.Bold)
            KeyValue("Total", if (root) "${m.totalMb} MiB" else "—")
            KeyValue("Free", if (root) "${m.availableMb} MiB (${((1f - ram) * 100).toInt()}%)" else "—")
            KeyValue("Used", if (root) "${m.usedMb} MiB (${(ram * 100).toInt()}%)" else "—")
            LinearProgressIndicator(progress = { if (root) ram.coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Cyan, trackColor = Color(0xFF263440))
            Spacer(Modifier.height(8.dp))
            Text("zRAM", fontWeight = FontWeight.Bold)
            KeyValue("Total", if (root) "${m.zramTotalMb} MiB" else "—")
            KeyValue("Used", if (root) "${m.zramUsedMb} MiB (${(zram * 100).toInt()}%)" else "—")
            KeyValue("Original / compressed", if (root) "${m.zramOriginalMb} / ${m.zramCompressedMb} MiB" else "—")
            LinearProgressIndicator(progress = { if (root) zram.coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Color(0xFF9C8CFF), trackColor = Color(0xFF263440))
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.BatteryChargingFull, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("BATTERY", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            KeyValue("Capacity", if (root) "${snapshot.batteryLevel}%" else "—")
            KeyValue("Status", if (root) snapshot.batteryStatus else "—")
            KeyValue("Temperature", if (root) snapshot.batteryTemp else "—")
            KeyValue("Voltage", if (root) snapshot.batteryVoltage else "—")
            KeyValue("Current", if (root) snapshot.batteryCurrent else "—")
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Thermostat, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("THERMAL", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            snapshot.thermals.take(4).forEach { sensor ->
                KeyValue(sensor.name, String.format(Locale.US, "%.1f°C", sensor.celsius))
            }
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Settings, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("SYSTEM", color = Cyan, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            KeyValue("Android", android.os.Build.VERSION.RELEASE)
            KeyValue("Kernel", snapshot.kernel.ifBlank { "—" })
            KeyValue("Architecture", android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "—")
        }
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
                Text("${cores.count { it.isOnline }} / ${cores.size} cores online", color = Muted, fontSize = 10.sp)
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
                        Text("CPU ${core.id}", fontWeight = FontWeight.Medium, fontSize = 13.sp)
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
private fun GpuCard(gpu: GpuInfo, displayName: String, enabled: Boolean, onApply: (Long, Long) -> Unit) {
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
        Text("GPU CONTROL", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
        Text(displayName, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
