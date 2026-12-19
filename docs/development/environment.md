# Android environment on Windows

Use PowerShell from the repository root. The Gradle wrapper supplies Gradle. Android Studio is optional for command-line builds.

## Toolchain

| Component | Project configuration | Where to check |
| --- | --- | --- |
| Java | JDK 17 for Gradle and the Kotlin toolchain | `JAVA_HOME`, Android Studio Gradle JDK, `jvmToolchain(17)` |
| Gradle | 8.14.3 with a distribution checksum | [Wrapper properties](../../gradle/wrapper/gradle-wrapper.properties) |
| Build plugins | Android Gradle Plugin 8.9.2, Kotlin Android and Compose compiler 2.1.10 | [Root build script](../../build.gradle.kts) |
| Android SDK | Platform 35, Build Tools 36.0.0, Platform Tools | SDK Manager and the module build scripts |
| UI and testing | Compose BOM, Material 3, Navigation Compose, JUnit, Robolectric and AndroidX Test | [Version catalog](../../gradle/libs.versions.toml) |

The app supports Android 11 (API 30) and later. Install the Android Emulator and a compatible system image only for virtual device tests. The local reference device uses Android 15 (API 35), Google APIs and x86_64.

## Set up a shell

The following example uses the local Windows installation. Replace either path if your JDK or SDK lives elsewhere. These assignments affect the current shell only.

```powershell
$env:JAVA_HOME = Join-Path $HOME '.gradle\jdks\jdk-17.0.12+7'
$env:ANDROID_HOME = 'C:\Program Files (x86)\Android\android-sdk'
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"

& "$env:JAVA_HOME\bin\java.exe" -version
Get-Item "$env:ANDROID_HOME\platforms\android-35\android.jar", "$env:ANDROID_HOME\build-tools\36.0.0\aapt2.exe"
adb version
.\gradlew.bat --version
```

Check the Gradle launcher and daemon JVMs before building. If either uses the IDE's bundled JDK 25, select JDK 17 under Android Studio's Gradle settings and check the shell's `JAVA_HOME`. An untracked root `local.properties` can supply `sdk.dir` to Gradle. The device commands below use `ANDROID_HOME` directly.

The first build needs access to the Gradle distribution and dependency repositories. The first Robolectric run can also fetch an Android runtime. Use `--offline` for Gradle after the required artifacts are cached. The host and local Capture flows run offline. GitHub token validation requires network access.

## Prepare a test device

For a physical device, enable USB debugging, authorize the computer and check `adb devices`. The automated virtual-device lane uses a disposable `svc_test` AVD. [Its PowerShell data file](../../scripts/android-device-profile.psd1) is the source for both local setup and CI.

| Setting | Canonical value |
| --- | --- |
| Device and image | Pixel 5 (`pixel_5`), `system-images;android-35;google_apis;x86_64` |
| Display | 1080 × 2340 at 440 dpi |
| Resources | 2 GB RAM, 4 vCPUs, 6 GiB data partition |
| Build Tools | 36.0.0 |
| Boot flags | `-no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader -accel on` |

The local reference emulator version is **37.2.13.0** (build **16740729**). Use PowerShell 7.3 or later with the JDK 17 and SDK environment above. First check acceleration, then create or recreate the worktree's `svc_test` and install any missing SDK packages.

```powershell
& "$env:ANDROID_HOME\emulator\emulator.exe" -accel-check
./scripts/test-android-device.ps1 -InstallSdk -CreateOnly
```

The script puts the device under `build/device-avd/` using a scoped `ANDROID_AVD_HOME`. Close any emulator using port 5554 before starting the lane. Run this command for cold-boot parity with GitHub Actions.

```powershell
./scripts/test-android-device.ps1
```

The run recreates the worktree AVD, wipes its data, and binds `ANDROID_SERIAL=emulator-5554` for both connected tasks. It waits for Android and the package manager, unlocks the display, disables animations and device networking, and collects logs before shutdown. The Capture tests grant and verify the permissions on that disposable device. If acceleration fails on Windows, check Windows Hypervisor Platform before running the lane.

Return to the [build guide](../development.md) or run the [device tests](../testing.md#device-tests).
