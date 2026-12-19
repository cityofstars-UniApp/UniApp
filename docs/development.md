# Build UniApp on Windows

Follow the [environment setup](development/environment.md) to select JDK 17, check the Android SDK and prepare a device. Open the repository root in Android Studio. The [module map](architecture.md) explains how the Gradle project names correspond to folders under `android/`.

Run these commands in PowerShell from the repository root.

```powershell
.\gradlew.bat projects :composeApp:assembleDebug
```

Check that Gradle lists the projects in the [module map](architecture.md). The host build includes Sample, Capture and the GitHub companion services in `android/composeApp/build/outputs/apk/debug/composeApp-debug.apk`.

With the intended test device connected, install the APK and open **UniApp**.

```powershell
adb install -r .\android\composeApp\build\outputs\apk\debug\composeApp-debug.apk
adb shell am start -n com.cityofstars.uniapp/.MainActivity
```

The home screen should show Sample followed by Capture. Continue with the [test checklist](testing.md).
