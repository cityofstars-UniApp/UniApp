# Android host

UniApp ships a single APK. All application modules, resources and tests live in [android/](../android/). The [root Gradle settings](../settings.gradle.kts) map each module to a folder without creating an `:android` project. Run Gradle from the repository root.

| Module | Owns | Project dependencies |
| --- | --- | --- |
| [`:composeApp`](../android/composeApp/) | Application composition root, Activity, theme, home cards, Settings and navigation | `:shared`, `:feature-sample`, `:feature-capture`, `:feature-webview`, `:core-credentials`, `:integration-github`, `:integration-llm` |
| [`:shared`](../android/shared/) | Entry metadata, registration checks and UI-free credential and GitHub contracts | None |
| [`:core-credentials`](../android/core-credentials/) | Keystore-backed provider credentials, masking and provider-bound restricted readers | `:shared` |
| [`:integration-github`](../android/integration-github/) | Saved-token validation and minimal Gist creation | `:shared`, `:core-credentials` |
| [`:integration-llm`](../android/integration-llm/) | OpenCode Go validation, model catalog, single-shot chat and typed LLM contracts | `:shared`, `:core-credentials` |
| [`:feature-sample`](../android/feature-sample/) | Public entry and installer, private screen | `:shared` |
| [`:feature-capture`](../android/feature-capture/) | Capture controls, Android services, record screens, Capture Room database, private screenshots, sentence batch pushes and Ask AI | `:shared`, `:integration-llm` |
| [`:feature-webview`](../android/feature-webview/) | HTTPS navigation, loading and recovery, and the embedded system WebView lifecycle | `:shared` |

## Trace a home card

1. [UniAppApplication.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/UniAppApplication.kt) initializes [Assembly.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/Assembly.kt), which binds Capture's service dependencies and pairs each public entry with its route installer. The assembly registers Sample, Capture and SentenceVocab in that order.
2. [MainActivity.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/MainActivity.kt) builds the [registry](../android/shared/src/main/java/com/cityofstars/uniapp/shared/SubAppRegistry.kt) before creating the navigation graph. The registry rejects blank fields, duplicate IDs, duplicate routes and the reserved home route. It has no Compose dependency.
3. [HomeScreen.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/HomeScreen.kt) renders the registered entries or guidance for an empty list. Tapping a card navigates to the same route the host passed to the installer.
4. [Sample.kt](../android/feature-sample/src/main/java/com/cityofstars/uniapp/sample/Sample.kt) installs the destination and owns its UI. The Back button calls the host's return callback.

[Capture.kt](../android/feature-capture/src/main/java/com/cityofstars/uniapp/capture/Capture.kt) installs the Capture controls, Records, detail and Trash. Application assembly creates one Capture instance, starts trash and orphan cleanup, and supplies retention days from the host's [Settings](../android/composeApp/src/main/java/com/cityofstars/uniapp/SettingsScreen.kt). Capture exposes the pending count to the assembly, which supplies supporting text to the home card. The Capture database owns record metadata and the screenshot store owns the final crops under private `files/screenshots/`.

The assembly supplies SentenceVocab's fixed start URL, connectivity check and Back action to [WebViewScreen.kt](../android/feature-webview/src/main/java/com/cityofstars/uniapp/webview/WebViewScreen.kt). The route owns its WebView session and releases it on exit. The system WebView retains site storage across sessions and app restarts.

## GitHub companion services

The host Settings route owns GitHub token entry. [Assembly.kt](../android/composeApp/src/main/java/com/cityofstars/uniapp/Assembly.kt) supplies the screen with the configuration contract and the save-and-validate flow. It supplies the GitHub adapter with the credential reader and passes the adapter's create-only Gist contract and a network availability check to Capture. The adapter validates with one read-only request after the token is stored. The APK excludes encrypted credential preferences, screenshots, and the Capture database files from backup and device transfer.

Capture's pending list invokes [PushService](../android/feature-capture/src/main/java/com/cityofstars/uniapp/capture/push/PushService.kt) when the user taps **Push**. Capture takes one snapshot of marked pending records and sends sentence and source metadata in one JSON file in a secret Gist. After the adapter confirms HTTP 201, Capture deletes each snapshot record and its local screenshot through the record store.

## Settings and Ask AI

Home and Capture open the same host Settings hub for Capture retention and the GitHub and LLM integration pages. HostSettings stores the OpenCode Go model ID and system prompt. The assembly supplies current settings and a provider-bound key reader to OpenCode Go, and injects the text-only LLM service into Capture.

The existing Capture result overlay sends the current sentence and the chosen instruction or question when the user asks. The session ID, request state and answer live in the overlay session. Capture saves its regular sentence and screenshot record through the same repository.

## Connect a feature

Create its module under `android/`, declare its logical name and directory in the root settings, add the dependency to the [host build](../android/composeApp/build.gradle.kts) and register the pair in the assembly list. Keep the generic home screen, navigation and shared services independent of the feature. See the [test guide](testing.md) for verification and the [architecture decisions](architecture-decisions.md) for ownership rules.
