package com.kmx.kernelmanager.core

import android.os.Build
import com.topjohnwu.superuser.Shell

data class KernelInfo(
    val device: String = "",
    val android: String = "",
    val arch: String = "",
    val kernel: String = "",
    val cpuClusters: String = "—"
)

object SysfsProbe {
    private val candidatePaths = listOf(
        "/sys/devices/system/cpu/cpufreq",
        "/sys/class/kgsl/kgsl-3d0",
        "/sys/class/devfreq",
        "/sys/class/thermal",
        "/sys/class/power_supply",
        "/sys/block"
    )

    fun kernelInfo(): KernelInfo {
        val release = rootRead("/proc/sys/kernel/osrelease")
        val count = rootCommand("ls /sys/devices/system/cpu 2>/dev/null | grep -E '^cpu[0-9]+$' | wc -l")
            .trim().ifBlank { "—" }
        return KernelInfo(
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            android = Build.VERSION.RELEASE,
            arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            kernel = release,
            cpuClusters = count
        )
    }

    fun discover(): List<String> = candidatePaths.flatMap { path ->
        val output = rootCommand("if [ -d '$path' ]; then ls -1 '$path' 2>/dev/null | head -n 20 | sed 's#^#$path/#'; elif [ -e '$path' ]; then echo '$path'; fi")
        output.lineSequence().map { it.trim() }.filter { it.startsWith("/") }.toList()
    }.distinct().sorted()

    private fun rootRead(path: String): String =
        rootCommand("cat '$path' 2>/dev/null").trim()

    private fun rootCommand(command: String): String = try {
        val result = Shell.cmd(command).exec()
        if (result.isSuccess) result.out.joinToString("\n") else ""
    } catch (_: Throwable) {
        ""
    }
}
