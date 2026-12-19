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

For a physical device, enable USB debugging, authorize the computer and check `adb devices`. For an emulator, inspect acceleration and available virtual devices first.

```powershell
& "$env:ANDROID_HOME\emulator\emulator-check.exe" accel
& "$env:ANDROID_HOME\emulator\emulator.exe" -list-avds
```

The local AVD is named `svc_test`. Substitute an existing AVD name or create one in Device Manager. Run the following in a separate terminal with the same environment. Read-only mode and disabled snapshots keep the test session temporary.

```powershell
& "$env:ANDROID_HOME\emulator\emulator.exe" -avd svc_test -read-only -no-snapshot -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -accel on
```

In the build terminal, run `adb devices`. When multiple targets are connected, set `$env:ANDROID_SERIAL` to the intended serial before using adb. Check that `adb shell getprop sys.boot_completed` prints `1`. If an emulator stays offline, verify that Windows Hypervisor Platform is available to the shell running the emulator. Close a temporary emulator with `adb -s <emulator-serial> emu kill` using its actual serial.

Return to the [build guide](../development.md) or run the [device tests](../testing.md#device-tests).
