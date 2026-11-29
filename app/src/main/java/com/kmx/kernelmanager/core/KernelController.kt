package com.kmx.kernelmanager.core

import com.topjohnwu.superuser.Shell
import java.util.Locale

data class CpuPolicy(
    val path: String,
    val label: String,
    val relatedCpus: String,
    val driver: String,
    val governor: String,
    val governors: List<String>,
    val frequencies: List<Long>,
    val minFreq: Long,
    val maxFreq: Long,
    val currentFreq: Long,
    val waltHispeedFreq: String,
    val waltHispeedLoad: String
)

data class GraphicsInfo(
    val vendor: String = "—",
    val renderer: String = "—",
    val version: String = "—"
)

data class GpuInfo(
    val path: String,
    val name: String,
    val governor: String,
    val governors: List<String>,
    val frequencies: List<Long>,
    val minFreq: Long,
    val maxFreq: Long,
    val currentFreq: Long,
    val busy: String
)

data class ThermalReading(val name: String, val celsius: Double)

data class CpuCore(
    val id: Int,
    val isOnline: Boolean,
    val canToggle: Boolean,
    val usagePercent: Float = 0f,
    val currentFreq: Long = 0L,
    val clusterLabel: String = "CPU"
)

data class MemoryInfo(
    val totalMb: Long = 0,
    val usedMb: Long = 0,
    val availableMb: Long = 0,
    val zramTotalMb: Long = 0,
    val zramUsedMb: Long = 0,
    val zramOriginalMb: Long = 0,
    val zramCompressedMb: Long = 0,
    val loadAverage: String = "—"
)

data class DeviceSnapshot(
    val kernel: String = "Unknown",
    val cpuPolicies: List<CpuPolicy> = emptyList(),
    val cpuCores: List<CpuCore> = emptyList(),
    val gpu: GpuInfo? = null,
    val graphics: GraphicsInfo = GraphicsInfo(),
    val thermals: List<ThermalReading> = emptyList(),
    val memory: MemoryInfo = MemoryInfo(),
    val batteryLevel: String = "—",
    val batteryTemp: String = "—",
    val batteryVoltage: String = "—",
    val batteryCurrent: String = "—",
    val batteryStatus: String = "—",
    val batteryHealth: String = "—",
    val batteryTechnology: String = "—",
    val batteryChargeCounter: String = "—",
    val batteryCycleCount: String = "—",
    val usbOnline: String = "—",
    val usbType: String = "—",
    val usbVoltage: String = "—",
    val usbCurrent: String = "—",
    val usbCurrentLimit: String = "—",
    val usbCurrentSource: String = "—",
    val usbPower: String = "—",
    val errors: List<String> = emptyList()
)

object KernelController {
    private const val DEVFREQ_ROOT = "/sys/class/devfreq"
    private const val KGSL_PATH = "/sys/class/kgsl/kgsl-3d0"
    private val previousCpuTicks = mutableMapOf<String, Pair<Long, Long>>()
    @Volatile private var cachedGraphicsInfo: GraphicsInfo? = null
    @Volatile private var cachedPowerSupplyPaths: Pair<Long, List<String>>? = null
    @Volatile private var lastSnapshot: DeviceSnapshot? = null
    fun cachedSnapshot(): DeviceSnapshot? = lastSnapshot
    private fun powerSupplyPaths(): List<String> {
        val now = System.currentTimeMillis()
        cachedPowerSupplyPaths?.let { if (now - it.first < 5_000L) return it.second }
        val paths = execute("ls -d /sys/class/power_supply/* 2>/dev/null").second.lineSequence()
            .map(String::trim).filter { it.startsWith("/sys/class/power_supply/") }.toList()
        cachedPowerSupplyPaths = now to paths
        return paths
    }

    fun execute(command: String): Pair<Boolean, String> {
        return try {
            val result = Shell.cmd(command).exec()
            val output = (result.out + result.err).joinToString("\n").trim()
            result.isSuccess to output
        } catch (t: Throwable) {
            false to (t.message ?: "Root command failed")
        }
    }

    private fun read(path: String): String {
        val (ok, out) = execute("cat '$path' 2>/dev/null")
        return if (ok) out.trim() else ""
    }

    private fun readLong(path: String): Long? = read(path).toLongOrNull()

    private fun listLongs(path: String): List<Long> =
        read(path).split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }.distinct().sorted()

    fun snapshot(): DeviceSnapshot {
        val cpuCores = execute("ls -d /sys/devices/system/cpu/cpu[0-9]* 2>/dev/null").second
            .lineSequence()
            .mapNotNull { path ->
                val id = path.substringAfterLast("cpu").toIntOrNull() ?: return@mapNotNull null
                val onlinePath = "$path/online"
                val onlineValue = if (id == 0) "1" else read(onlinePath)
                if (onlineValue != "0" && onlineValue != "1") return@mapNotNull null
                CpuCore(id = id, isOnline = onlineValue == "1",
                    canToggle = id != 0 && execute("[ -e '$onlinePath' ] && [ -w '$onlinePath' ]").first)
            }
            .sortedBy { it.id }
            .toList()

        val cpuTickLines = read("/proc/stat").lineSequence()
            .filter { it.startsWith("cpu") && it.length > 3 && it[3].isDigit() }
            .toList()
        val cpuUsage = mutableMapOf<Int, Float>()
        synchronized(previousCpuTicks) {
            cpuTickLines.forEach { line ->
                val parts = line.trim().split(Regex("\\s+"))
                val id = parts[0].removePrefix("cpu").toIntOrNull() ?: return@forEach
                val ticks = parts.drop(1).mapNotNull(String::toLongOrNull)
                if (ticks.size >= 4) {
                    val idle = ticks[3] + (ticks.getOrNull(4) ?: 0L)
                    val total = ticks.sum()
                    val previous = previousCpuTicks[parts[0]]
                    if (previous != null) {
                        val totalDelta = total - previous.first
                        val idleDelta = idle - previous.second
                        if (totalDelta > 0) cpuUsage[id] =
                            (((totalDelta - idleDelta).toFloat() / totalDelta) * 100f).coerceIn(0f, 100f)
                    }
                    previousCpuTicks[parts[0]] = total to idle
                }
            }
        }

        val policies = mutableListOf<CpuPolicy>()
        val policyPaths = execute("ls -d /sys/devices/system/cpu/cpufreq/policy* 2>/dev/null").second
            .lineSequence().map(String::trim)
            .filter { it.startsWith("/sys/devices/system/cpu/cpufreq/policy") }
            .sortedBy { it.substringAfterLast("policy").toIntOrNull() ?: Int.MAX_VALUE }
        for (path in policyPaths) {
            val freqs = listLongs("$path/scaling_available_frequencies")
            policies += CpuPolicy(
                path = path,
                label = "CPU Cluster ${policies.size + 1}",
                relatedCpus = read("$path/related_cpus"),
                driver = read("$path/scaling_driver"),
                governor = read("$path/scaling_governor"),
                governors = read("$path/scaling_available_governors").split(Regex("\\s+")).filter(String::isNotBlank),
                frequencies = freqs,
                minFreq = readLong("$path/scaling_min_freq") ?: 0,
                maxFreq = readLong("$path/scaling_max_freq") ?: 0,
                currentFreq = readLong("$path/scaling_cur_freq") ?: 0,
                waltHispeedFreq = read("$path/walt/hispeed_freq"),
                waltHispeedLoad = read("$path/walt/hispeed_load")
            )
        }

        // Discover GPU/devfreq controllers dynamically instead of assuming a Qualcomm KGSL path.
        val devfreqPaths = execute("ls -d $DEVFREQ_ROOT/* 2>/dev/null").second
            .lineSequence()
            .map(String::trim)
            .filter { it.startsWith("$DEVFREQ_ROOT/") }
            .filter { execute("[ -r '$it/available_frequencies' ] && [ -r '$it/min_freq' ] && [ -r '$it/max_freq' ]").first }
            .toList()
        val gpuPath = devfreqPaths.firstOrNull { it.contains("kgsl", true) }
            ?: devfreqPaths.firstOrNull { path ->
                val label = read("$path/name") + " " + path.substringAfterLast('/')
                label.contains("gpu", true) || label.contains("mali", true) ||
                    label.contains("adreno", true) || label.contains("kgsl", true)
            }
        val gpu = gpuPath?.let { path ->
            val label = read("$path/name").ifBlank { path.substringAfterLast('/') }
            val kgslBusy = if (path.contains("kgsl", true)) read("$KGSL_PATH/gpu_busy_percentage") else ""
            GpuInfo(
                path = path,
                name = label,
                governor = read("$path/governor"),
                governors = read("$path/available_governors").split(Regex("\\s+")).filter(String::isNotBlank),
                frequencies = listLongs("$path/available_frequencies"),
                minFreq = readLong("$path/min_freq") ?: 0,
                maxFreq = readLong("$path/max_freq") ?: 0,
                currentFreq = readLong("$path/cur_freq") ?: if (path.contains("kgsl", true)) readLong("$KGSL_PATH/gpuclk") ?: 0 else 0,
                busy = kgslBusy.ifBlank { read("$path/load") }.ifBlank { "Not exposed" }
            )
        }

        // Graphics strings are static for the running system; query once instead of on every refresh.
        val graphicsInfo = cachedGraphicsInfo ?: run {
            val line = execute("dumpsys SurfaceFlinger 2>/dev/null | grep -iE 'GLES:|GL_VENDOR|GL_RENDERER|GL_VERSION|OpenGL ES' | head -n 3").second
                .lineSequence().firstOrNull { it.contains("GLES:", true) || it.contains("OpenGL ES", true) }.orEmpty()
            val values = line.substringAfter(':', line).split(',').map(String::trim)
            val parsed = GraphicsInfo(
                vendor = values.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "—",
                renderer = values.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "—",
                version = values.drop(2).joinToString(", ").ifBlank { "—" }
            )
            cachedGraphicsInfo = parsed
            parsed
        }

        val thermals = mutableListOf<ThermalReading>()
        val thermalList = execute("ls -d /sys/class/thermal/thermal_zone* 2>/dev/null").second
        thermalList.lineSequence().filter { it.startsWith("/sys/class/thermal/thermal_zone") }.forEach { zone ->
            val type = read("$zone/type")
            val raw = read("$zone/temp").toLongOrNull() ?: return@forEach
            // Qualcomm thermal values can be millidegrees Celsius. Ignore level indicators and invalid sentinels.
            val normalizedType = type.lowercase(Locale.ROOT)
            // Linux thermal zones normally report millidegrees; exclude level/step counters and sentinels.
            if (raw in 1000..150000 && !normalizedType.contains("level") &&
                !normalizedType.contains("step") && !normalizedType.contains("state")) {
                thermals += ThermalReading(type.ifBlank { zone.substringAfterLast("/") }, raw / 1000.0)
            }
        }

        // RAM and zRAM telemetry: values are read from Linux procfs/sysfs when exposed.
        val memInfo = read("/proc/meminfo")
        fun memKb(key: String): Long = Regex("(?m)^$key:\\s+(\\d+)\\s+kB").find(memInfo)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val memTotal = memKb("MemTotal")
        val memAvailable = memKb("MemAvailable").takeIf { it > 0 } ?: (memKb("MemFree") + memKb("Buffers") + memKb("Cached"))
        val zramPath = execute("ls -d /sys/block/zram* 2>/dev/null").second.lineSequence()
            .map(String::trim).firstOrNull { it.startsWith("/sys/block/zram") }
        val zramStats = zramPath?.let { read("$it/mm_stat").split(Regex("\\s+")).mapNotNull(String::toLongOrNull) }.orEmpty()
        val zramDiskBytes = zramPath?.let { readLong("$it/disksize") } ?: 0L
        val zramMemoryBytes = zramStats.getOrNull(2) ?: 0L
        val zramOriginalBytes = zramStats.getOrNull(0) ?: 0L
        val zramCompressedBytes = zramStats.getOrNull(1) ?: 0L
        val loadAverage = read("/proc/loadavg").split(Regex("\\s+")).take(3).joinToString(" ").ifBlank { "—" }
        val memoryInfo = MemoryInfo(
            totalMb = memTotal / 1024,
            usedMb = (memTotal - memAvailable).coerceAtLeast(0) / 1024,
            availableMb = memAvailable / 1024,
            zramTotalMb = zramDiskBytes / 1_048_576,
            zramUsedMb = zramMemoryBytes / 1_048_576,
            zramOriginalMb = zramOriginalBytes / 1_048_576,
            zramCompressedMb = zramCompressedBytes / 1_048_576,
            loadAverage = loadAverage
        )

        val powerSupplyPaths = powerSupplyPaths()
        val batteryPath = powerSupplyPaths.firstOrNull { read("$it/type").equals("Battery", ignoreCase = true) }
            ?: powerSupplyPaths.firstOrNull { it.substringAfterLast('/').equals("battery", true) }
        fun battery(name: String) = batteryPath?.let { read("$it/$name") }.orEmpty()
        // current_max is only a negotiated ceiling; never display it as live current.
        val usbPath = powerSupplyPaths.map { path ->
            val type = read("$path/type").uppercase(Locale.ROOT)
            val name = path.substringAfterLast('/').lowercase(Locale.ROOT)
            val score = when { type == "USB" || type == "USB_C" -> 100; name.contains("usb") && name.contains("pd") -> 95; name.contains("usb") -> 90; name.contains("charger") -> 40; else -> 0 }
            path to score
        }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        fun usb(name: String) = usbPath?.let { read("$it/$name") }.orEmpty()
        fun microUnits(value: String, divisor: Double, suffix: String): String = value.toLongOrNull()?.let { String.format(Locale.US, "%.2f %s", it / divisor, suffix) } ?: "—"
        val usbVoltageRaw = usb("voltage_now").ifBlank { usb("input_voltage_now") }
        val inputCurrentRaw = usb("input_current_now")
        val measuredCurrentRaw = usb("current_now")
        val usbCurrentSource = when { inputCurrentRaw.toLongOrNull() != null -> "input_current_now"; measuredCurrentRaw.toLongOrNull() != null -> "current_now"; else -> "" }
        val usbCurrentRaw = if (usbCurrentSource == "input_current_now") inputCurrentRaw else measuredCurrentRaw
        val usbVoltage = microUnits(usbVoltageRaw, 1_000_000.0, "V")
        val usbCurrent = microUnits(usbCurrentRaw, 1000.0, "mA")
        val usbCurrentLimit = microUnits(usb("current_max"), 1000.0, "mA")
        val usbPower = if (usbVoltageRaw.toLongOrNull() != null && usbCurrentRaw.toLongOrNull() != null) {
            val watts = usbVoltageRaw.toLong() / 1_000_000.0 * kotlin.math.abs(usbCurrentRaw.toLong()) / 1_000_000.0
            String.format(Locale.US, "%.2f W", watts)
        } else "—"
        return DeviceSnapshot(
            kernel = read("/proc/sys/kernel/osrelease"),
            cpuPolicies = policies,
            cpuCores = cpuCores.map { core ->
                val policy = policies.firstOrNull { policy ->
                    core.id in policy.relatedCpus.split(Regex("\\s+")).mapNotNull(String::toIntOrNull)
                }
                core.copy(
                    usagePercent = cpuUsage[core.id] ?: 0f,
                    currentFreq = readLong("/sys/devices/system/cpu/cpu${core.id}/cpufreq/scaling_cur_freq") ?: policy?.currentFreq ?: 0L,
                    clusterLabel = policy?.label ?: "CPU"
                )
            },
            gpu = gpu,
            graphics = graphicsInfo,
            thermals = thermals.sortedByDescending { it.celsius },
            memory = memoryInfo,
            batteryLevel = battery("capacity").ifBlank { "—" },
            batteryTemp = battery("temp").toLongOrNull()?.let { String.format(Locale.US, "%.1f°C", it / 10.0) } ?: "—",
            batteryVoltage = battery("voltage_now").toLongOrNull()?.let { String.format(Locale.US, "%.2f V", it / 1_000_000.0) } ?: "—",
            batteryCurrent = battery("current_now").toLongOrNull()?.let { String.format(Locale.US, "%.0f mA", it / 1000.0) } ?: "—",
            batteryStatus = battery("status").ifBlank { "—" },
            batteryHealth = battery("health").ifBlank { "—" },
            batteryTechnology = battery("technology").ifBlank { "—" },
            batteryChargeCounter = battery("charge_counter").toLongOrNull()?.let { String.format(Locale.US, "%.0f mAh", it / 1000.0) } ?: "—",
            batteryCycleCount = battery("cycle_count").ifBlank { "—" },
            usbOnline = usb("online").ifBlank { "—" },
            usbType = usb("type").ifBlank { "—" },
            usbVoltage = usbVoltage,
            usbCurrent = usbCurrent,
            usbCurrentLimit = usbCurrentLimit,
            usbCurrentSource = usbCurrentSource.ifBlank { "Live USB current not exposed by driver" },
            usbPower = usbPower
        ).also { lastSnapshot = it }
    }


    fun setCpuCoreOnline(core: CpuCore, online: Boolean): Pair<Boolean, String> {
        if (!core.canToggle || core.id == 0) return false to "This CPU core cannot be toggled."
        val onlineCores = execute("grep -l '^1$' /sys/devices/system/cpu/cpu[0-9]*/online 2>/dev/null").second
        // CPU0 is always online and commonly has no separate online sysfs node.
        val onlineCount = onlineCores.lineSequence().count { it.isNotBlank() } + 1
        if (!online && onlineCount <= 1) return false to "At least one CPU core must remain online."
        val path = "/sys/devices/system/cpu/cpu${core.id}/online"
        val result = execute("echo ${if (online) 1 else 0} > '$path'")
        if (!result.first) return false to "Kernel rejected CPU core toggle: ${result.second}"
        val expected = if (online) "1" else "0"
        return if (read(path) == expected) true to "CPU${core.id} ${if (online) "enabled" else "disabled"} and verified."
        else false to "CPU core state could not be verified."
    }
    fun setCpuRange(policy: CpuPolicy, newMin: Long, newMax: Long): Pair<Boolean, String> {
        if (newMin > newMax) return false to "Minimum frequency cannot exceed maximum."
        if (policy.frequencies.isNotEmpty() &&
            (newMin !in policy.frequencies || newMax !in policy.frequencies)) {
            return false to "Frequency is not in the kernel's available frequency table."
        }
        val currentMin = readLong("${policy.path}/scaling_min_freq") ?: return false to "Cannot read current minimum."
        val currentMax = readLong("${policy.path}/scaling_max_freq") ?: return false to "Cannot read current maximum."
        val minPath = "${policy.path}/scaling_min_freq"
        val maxPath = "${policy.path}/scaling_max_freq"

        // Keep every intermediate min/max pair valid to avoid transient EINVAL.
        val commands = when {
            newMax < currentMin -> "echo $newMin > '$minPath' && echo $newMax > '$maxPath'"
            newMin > currentMax -> "echo $newMax > '$maxPath' && echo $newMin > '$minPath'"
            else -> "echo $newMin > '$minPath' && echo $newMax > '$maxPath'"
        }
        val result = execute(commands)
        if (!result.first) return false to "Kernel rejected CPU range: ${result.second}"
        val verifiedMin = readLong(minPath)
        val verifiedMax = readLong(maxPath)
        return if (verifiedMin == newMin && verifiedMax == newMax) true to "CPU limits applied and verified."
        else false to "Write returned, but read-back verification did not match."
    }

    fun setCpuGovernor(policy: CpuPolicy, governor: String): Pair<Boolean, String> {
        if (governor !in policy.governors) return false to "Governor is not listed by this kernel."
        val path = "${policy.path}/scaling_governor"
        val result = execute("echo '$governor' > '$path'")
        if (!result.first) return false to "Governor write failed: ${result.second}"
        return if (read(path) == governor) true to "Governor applied and verified."
        else false to "Governor read-back did not match."
    }

    fun setGpuRange(gpu: GpuInfo, newMin: Long, newMax: Long): Pair<Boolean, String> {
        if (newMin > newMax) return false to "GPU minimum cannot exceed maximum."
        if (gpu.frequencies.isNotEmpty() &&
            (newMin !in gpu.frequencies || newMax !in gpu.frequencies)) {
            return false to "GPU frequency is not in the driver's available table."
        }
        val minPath = "${gpu.path}/min_freq"
        val maxPath = "${gpu.path}/max_freq"
        val currentMin = readLong(minPath) ?: return false to "Cannot read GPU minimum."
        val currentMax = readLong(maxPath) ?: return false to "Cannot read GPU maximum."
        val commands = when {
            newMax < currentMin -> "echo $newMin > '$minPath' && echo $newMax > '$maxPath'"
            newMin > currentMax -> "echo $newMax > '$maxPath' && echo $newMin > '$minPath'"
            else -> "echo $newMin > '$minPath' && echo $newMax > '$maxPath'"
        }
        val result = execute(commands)
        if (!result.first) return false to "GPU driver rejected limits: ${result.second}"
        return if (readLong(minPath) == newMin && readLong(maxPath) == newMax)
            true to "GPU limits applied and verified."
        else false to "GPU read-back verification failed."
    }
}
