# Kernel Manager X

Root-powered Android kernel manager built with Kotlin, Jetpack Compose and libsu.

## Current source release: v0.2.0

The complete Android Studio project is packaged in `KernelManagerX-v0.2.0-source.zip` (repository root). Upload the source bundle from the chat attachment to this exact path before running the GitHub Actions build.

### v0.2.0 features
- Mandatory root verification through libsu.
- Dynamic CPU cpufreq policy discovery.
- Per-cluster CPU minimum/maximum frequency controls.
- CPU governor selection limited to kernel-advertised governors.
- CPU write read-back verification.
- Qualcomm KGSL/Devfreq GPU discovery and min/max controls.
- GPU write read-back verification.
- Filtered CPU/GPU/battery/charger/AP/DDR thermal monitoring.
- Battery capacity, temperature, voltage, current and status telemetry.
- GitHub Actions debug APK build workflow.

### Initial device profile
- Codename: kunzite
- Platform: parrot
- Kernel: Linux 6.6.118
- CPU: policy0 (CPU 0-3), policy4 (CPU 4-7)
- CPU driver: qcom-cpufreq-hw
- Governor: walt
- GPU: Qualcomm Adreno 710
- GPU governor: msm-adreno-tz

## Build
The GitHub Actions workflow builds a debug APK from the source bundle. Open Actions and run **Android Debug APK**, or push a commit to main.

## Safety
No on-boot writes or charging controls are enabled. CPU/GPU changes are checked against the driver's advertised frequency table and verified by reading values back. SELinux, thermal policy, or the driver may still reject or override writes. Test carefully on the target device.
