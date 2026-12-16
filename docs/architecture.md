# Android host

UniApp ships a single APK. All application modules, resources and tests live in [android/](../android/). The [root Gradle settings](../settings.gradle.kts) map each module to a folder without creating an `:android` project. Run Gradle from the repository root.

| Module | Owns | Project dependencies |
| --- | --- | --- |
| [`:composeApp`](../android/composeApp/) | Activity, theme, home cards, empty state, assembly and navigation | `:shared`, `:feature-sample` |
| [`:shared`](../android/shared/) | Entry metadata and registration checks | None |
| [`:feature-sample`](../android/feature-sample/) | Public entry and installer, private screen | `:shared` |

## Trace a home card

1. [Assembly.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/Assembly.kt) pairs each public entry with its route installer. This is the host's only feature-specific source file.
2. [MainActivity.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/MainActivity.kt) builds the [registry](../android/shared/src/main/java/com/cityofstars/uniapp/shared/SubAppRegistry.kt) before creating the navigation graph. The registry rejects blank fields, duplicate IDs, duplicate routes and the reserved home route. It has no Compose dependency.
3. [HomeScreen.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/HomeScreen.kt) renders the registered entries or guidance for an empty list. Tapping a card navigates to the same route the host passed to the installer.
4. [Sample.kt](../android/feature-sample/src/main/java/com/cityofstars/uniapp/sample/Sample.kt) installs the destination and owns its UI. The Back button calls the host's return callback.

## Connect a feature

Create its module under `android/`, declare its logical name and directory in the root settings, add the dependency to the [host build](../android/composeApp/build.gradle.kts) and register the pair in the assembly list. Keep the generic home screen, navigation and shared services independent of the feature. See the [test guide](testing.md) for verification and the [architecture decisions](../architecture-decisions.md) for ownership rules.
