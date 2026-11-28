# Kernel Manager X

**Kernel Manager X (KMX)** is a root-powered Android kernel manager designed for a broad range of Android devices. It is not tied to one phone model, chipset vendor, or root solution.

## v0.3.0 — Dynamic hardware discovery

### Implemented
- Root shell verification by effective UID (`uid=0`), without assuming KernelSU-Next specifically.
- Runtime discovery of CPU cpufreq policies, frequencies, and governors.
- CPU min/max controls validated against the kernel's advertised frequency table.
- Dynamic GPU devfreq discovery using available frequency tables and control nodes.
- Qualcomm KGSL preference when present, with generic GPU/devfreq fallback for other vendor implementations that expose compatible nodes.
- GPU min/max controls with validation and read-back verification.
- Generic thermal-zone discovery with invalid/sentinel filtering.
- Battery supply discovery by its reported power-supply type, with a conventional battery-path fallback.
- Unsupported controls are reported unavailable rather than simulated.

### Compatibility model
KMX targets rooted Android devices. Actual controls depend on kernel interfaces, vendor drivers, Android version, root manager, SELinux policy, and device configuration. A device can support CPU and battery features without exposing a supported GPU control interface.

Current limitations: GPU support is not yet universal. Mali, PowerVR, and vendor-specific interfaces that do not expose compatible devfreq nodes need dedicated backends. Per-app profiles, boot-time profiles, charging controls, advanced scheduler controls, and broad device-matrix testing are not yet implemented.

## Build
Requirements: JDK 17, Android SDK Platform 36, Android Build Tools 36.0.0, Gradle 8.11.1.

```bash
gradle --no-daemon :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

GitHub Actions builds the debug APK from `KernelManagerX-v0.3.0-source.zip` on pushes to `main` or by manual dispatch. Download the artifact named `KernelManagerX-debug-v0.3.0` from the completed workflow run.

## Safety
- Root access is required for privileged controls.
- No automatic boot-time writes or charging controls are enabled.
- CPU/GPU values are checked against driver-advertised frequency tables.
- Every write is verified by reading the value back.
- Kernel drivers, thermal frameworks, SELinux, or vendor services may reject or override changes.
- Incorrect tuning can cause instability, overheating, or battery drain. Test incrementally.

**Universal is the compatibility goal, not a claim that every feature already works on every Android device.**
