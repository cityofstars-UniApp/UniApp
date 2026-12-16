# Android test guide

Start with the [build setup](development.md). Run these checks from the repository root.

## Local tests

```powershell
.\gradlew.bat :shared:testDebugUnitTest :composeApp:testDebugUnitTest
.\gradlew.bat :composeApp:lintDebug :feature-sample:lintDebug :shared:lintDebug
```

The [registry suite](../android/shared/src/test/java/com/cityofstars/uniapp/shared/SubAppRegistryTest.kt) covers an empty list, a snapshot of one entry, duplicate IDs and routes, the reserved home route and blank metadata. The app runs the [Compose tests](../android/composeApp/src/uiTest/java/com/cityofstars/uniapp/NavigationTest.kt) with Robolectric. The [host build script](../android/composeApp/build.gradle.kts) assigns the same UI sources to `testDebug` and `androidTest`.

Local results are under `android/<module>/build/reports/tests/testDebugUnitTest/index.html`. Check `android/<module>/build/reports/lint-results-debug.html` for lint findings.

## Device tests

[Prepare a test device](development/environment.md#prepare-a-test-device). With one emulator or phone online, run the connected suite. Its report is at `android/composeApp/build/reports/androidTests/connected/debug/index.html`.

```powershell
.\gradlew.bat :composeApp:connectedDebugAndroidTest
```

AndroidJUnitRunner runs the same Compose cases on Android. Two cases open the sole Sample card from the production assembly and return using the page button or system Back. The third supplies an empty assembly to check guidance and the absence of clickable entries. Zero registered apps and zero enabled apps have the same input here. This test does not exercise a settings switch.

## Manual acceptance

1. Install the Debug APK on a physical device. Disconnect networking and cold start UniApp.
2. Check that the English home screen shows one Sample card with an icon and available status.
3. Open Sample. Check the loaded message and use Back to return. Repeat with system Back.
4. Switch system light and dark themes. Repeat the flow and check text contrast and layout.
5. Record the device, Android version, results and any skipped steps. Keep emulator and physical device results separate.
