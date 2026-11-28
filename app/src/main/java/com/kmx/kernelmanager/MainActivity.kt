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
                    listOf("Overview", "CPU", "GPU", "Thermal", "Battery").forEach { tab ->
                        val icon = when (tab) {
                            "CPU" -> Icons.Rounded.Memory
                            "GPU" -> Icons.Rounded.Tune
                            "Thermal" -> Icons.Rounded.Thermostat
                            "Battery" -> Icons.Rounded.BatteryChargingFull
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
                        item { Overview(snapshot, rootGranted) }
                        item {
                            Text("Detected hardware", color = Cyan, fontSize = 11.sp, letterSpacing = 1.5.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                MetricCard("CPU POLICIES", snapshot.cpuPolicies.size.toString(), Modifier.weight(1f))
                                MetricCard("GPU", if (snapshot.gpu != null) "READY" else "—", Modifier.weight(1f))
                            }
                        }
                    }
                    "CPU" -> {
                        if (!rootGranted) item { EmptyRootCard() }
                        else if (snapshot.cpuPolicies.isEmpty()) item { InfoCard("CPU policies not detected", "This kernel did not expose cpufreq policies.") }
                        else items(snapshot.cpuPolicies, key = { it.path }) { policy ->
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
                    Text("KM X v0.2.0 • Hardware-aware controller", color = Color(0xFF667482),
                        fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun Overview(snapshot: DeviceSnapshot, root: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Text("DEVICE PROFILE", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Text(android.os.Build.MODEL, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("${android.os.Build.MANUFACTURER} • ${android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown"}",
                color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            KeyValue("Kernel", snapshot.kernel.ifBlank { "—" })
            KeyValue("Android", android.os.Build.VERSION.RELEASE)
        }
        GlassCard {
            Text("LIVE TELEMETRY", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("BATTERY", if (root) "${snapshot.batteryLevel}%" else "—", Modifier.weight(1f))
                MetricCard("BATTERY TEMP", if (root) snapshot.batteryTemp else "—", Modifier.weight(1f))
            }
            if (root) {
                Spacer(Modifier.height(10.dp))
                KeyValue("GPU clock", snapshot.gpu?.let { formatMHz(it.currentFreq) } ?: "—")
                KeyValue("GPU load", snapshot.gpu?.busy ?: "—")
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
