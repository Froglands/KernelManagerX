# Kernel Manager X

**Kernel Manager X (KMX)** is a root-powered Android kernel management app designed for a broad range of Android devices and kernel implementations.

KMX is **not limited to Redmi Note 15 5G, Qualcomm, or any single phone model**. It discovers kernel interfaces at runtime and should expose only controls supported by the current device.

## Project goals

- Broad Android compatibility through runtime capability detection.
- Root access through supported root solutions; KernelSU and KernelSU-Next are primary test environments.
- Clean AMOLED-friendly interface.
- Validated kernel controls instead of assuming every device has identical sysfs paths.
- Graceful feature degradation: unsupported controls are unavailable, never simulated.

## Compatibility

KMX targets rooted Android devices. Actual feature availability depends on the device, kernel, vendor drivers, Android version, root implementation, SELinux policy, and exposed kernel interfaces.

| Subsystem | Current approach |
| --- | --- |
| CPU | Discovers `/sys/devices/system/cpu/cpufreq/policy*`; uses each policy's advertised frequencies and governors |
| GPU | Current controller supports Qualcomm KGSL/devfreq interfaces; other GPU backends are planned |
| Thermal | Reads valid thermal-zone data and filters invalid sensor values |
| Battery | Reads standard power-supply telemetry when exposed |
| Root | Verifies root access at runtime before privileged operations |

A device may support CPU and battery features while lacking a supported GPU control interface. This is normal. Not every Android device exposes the same controls.

## Current release: v0.2.0

Implemented:
- Mandatory root verification.
- Device and kernel information.
- CPU policy discovery and per-cluster frequency controls.
- Governor selection restricted to kernel-advertised options.
- Validation and read-back verification after CPU writes.
- Qualcomm KGSL/devfreq GPU discovery and validated min/max controls.
- Thermal telemetry with invalid-value filtering.
- Battery capacity, temperature, voltage, current, and status telemetry.

Not yet implemented:
- Full GPU backend coverage (Mali, PowerVR, and other Adreno interfaces).
- Per-app profiles and automation.
- Boot-time profile application.
- Charging controls and advanced scheduler/WALT tuning.
- Automated compatibility testing across a broad device matrix.

**v0.2.0 is an early development build, not a claim of universal hardware support or full feature parity with mature kernel managers.** Compatibility is capability-based and must be validated on each device/kernel combination.

## Build

Requirements:
- JDK 17
- Android SDK Platform 36
- Android Build Tools 36.0.0
- Gradle 8.11.1

From the Android project root:

```bash
gradle --no-daemon :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions

The repository workflow builds a debug APK when changes are pushed to `main`, or when manually started from the Actions tab. Download the generated artifact from the completed workflow run.

## Safety and limitations

- Root access is required for privileged controls.
- No automatic boot-time writes are enabled in this release.
- Frequency values are restricted to those advertised by the active kernel interface.
- Writes are checked by reading values back from the kernel.
- Drivers, thermal frameworks, SELinux, or vendor services may reject or override changes.
- Incorrect tuning can cause instability, overheating, battery drain, or boot problems. Use conservative settings and test incrementally.

## Contributing

Bug reports should include device model, Android version, kernel version, root solution, and relevant read-only interface output. Never share private keys, tokens, or credentials.
