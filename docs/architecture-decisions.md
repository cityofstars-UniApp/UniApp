# UniApp Architecture Decisions — Host Foundation

> Version: v2.2 (2026-11-25) | Companion: [mvp-requirements.md](mvp-requirements.md)
> Scope: The Android host and its module boundaries for Sample, Capture, SentenceVocab, and the native GitHub companion services.

## 1. Selection conclusions

| # | Decision | Conclusion | Rationale |
|---|---|---|---|
| D1 | Overall shape | Plain microkernel: shell + island modules + a few shared services | No ecosystem distribution, no runtime swapping — heavier shapes are pure maintenance cost |
| D2 | Sub-app registration | Gradle modules supply implementations and the code-level registry supplies entries | A WebView entry can reuse the shared container while the registry stays compile-time |
| D3 | Page UI | Single Activity + Compose NavHost | The officially recommended direction, no legacy baggage |
| D4 | Integration shape | Native pages, a shared WebView container and Capture's system overlay | A feature's interaction determines which tier it uses |
| D5 | Cross-platform | **No KMP; start Android-only** | Privileged capabilities cannot be replicated on iOS, sub-app shapes unknown — don't bet; `:shared` keeps only the portability discipline (§5) |
| D6 | Dependency injection | Manual assembly | The host composition root constructs implementations and supplies narrow interfaces to consumers |

## 2. Frame of reference

**In spirit we take DSH's three disciplines; in mechanism we do not take VSCode's; in scale we are far smaller than DSH.**

- Taken: ① service registry (obtained through the container, never importing someone else's implementation) ② typed events (events as extension points) ③ reversible registration (every registration comes with rollback).
- The host uses compiled modules and a code-level registry. Each entry binds a feature implementation to a route.
- This is not a compromise but a third thing — a plain microkernel. This project's biggest risk is **over-engineering**: in a single-person repo, every extra layer of indirection is pure maintenance cost.

## 3. Module layout (Android-only)

```
UniApp/
├── settings.gradle.kts
└── android/
    ├── composeApp/
    ├── shared/
    ├── feature-sample/
    ├── feature-capture/
    ├── feature-webview/
    ├── core-credentials/
    └── integration-github/
```

[Gradle settings](../settings.gradle.kts) map the seven project names directly to their directories. See the [module and source map](architecture.md) for ownership and entry points. The shared contract layer is a plain Android library.

**Dependency direction** is from `:composeApp` to the three feature modules, the two companion service modules and `:shared`. The feature modules and `:core-credentials` depend on `:shared`. `:integration-github` depends on `:shared` and `:core-credentials`.

- The assembly registers the entries and installs the routes. The home screen and navigation consume those registrations.
- Feature modules depend on UI-free contracts. The assembly supplies the concrete capabilities each route needs, including the Gist adapter for Capture and the start URL for SentenceVocab.
- Host settings live in `:composeApp`. Each feature owns its screens and feature-specific state.

**Entry integration** uses `SubAppEntry` for UI-free metadata (ID, display name and route). The assembly invokes each feature's typed Compose integration API.

**Where shared business capabilities are planned (LLM as the example)**. The foundation `:shared` holds only host-necessary contracts and services, **no business capabilities**. Capabilities like LLM that "multiple sub-apps might share" follow the rule of three:

1. The first user appears → the capability is **hard-coded inside that user's own feature module** (no new module);
2. A second user appears → create the `:integration-llm` module and sink the capability out of the first module; the interface lives in that integration module, never in `:shared` (keeping the foundation from fattening on business capabilities);
3. Credential implementations belong in `:core-credentials`. Credential configuration and status contracts in `:shared` expose masked values. The host composition root supplies restricted plaintext access to native integrations that require it. HTTP dependencies stay outside `:shared`.

Dependency direction: `:feature-a ──► :integration-llm ──► :shared`. Integration modules are peers of feature modules (both are library modules); integration never depends on any feature.

Feature libraries own screens or containers that the host can mount. Integration libraries implement capabilities invoked through typed contracts. All module dependencies resolve at build time.

**Data storage: unambiguous ownership, implement on demand**.

1. **Foundation data** → host-owned configuration. Encrypted credentials belong to `:core-credentials`.
2. **Feature data** belongs to the feature that uses it. Capture owns its Room records and screenshot files. The system WebView owns site storage for SentenceVocab.
3. **Future business data** → whichever module owns the data: entities, DAOs, repositories, and migrations follow the data owner. When Room appears, prefer per-ownership database files over independent sub-apps sharing business tables; a separate database is this project's default strategy, not Room's only supported shape.

No prebuilt `storage/` package, Room factory, unified backup, or orphan-data cleanup; extract infrastructure free of business knowledge only when duplication actually appears. Removing a module and deleting user data are distinct operations; on-disk data is never auto-deleted. Future cross-module access goes through the data owner's exported query/export contracts; the event bus only notifies — it never substitutes for a persistent data source.

## 4. Three integration tiers

| Tier | Shape | When enabled |
|---|---|---|
| ① Native page | Compose page + NavHost route | Sample and Capture |
| ② WebView | The host registers each entry and supplies its HTTPS start URL to a common Compose container | SentenceVocab |
| ③ System overlay | WindowManager hosts the cross-app overlay and the feature manages its permissions and lifecycle | Capture |

The WebView tier treats hosted content as untrusted. The host exposes zero native bridge and no credentials. WebView navigation stays in the single Activity and is limited to HTTPS main documents. The system handles site storage, while each Compose route owns the native WebView and its load deadline.

## 5. Platform strategy: start Android-only

- **Not doing**: KMP three-layer source sets, expect/actual, platform-availability fields. Rationale: ① privileged capabilities are iOS-forbidden, so the cross-platform ceiling is low; ② future sub-app shapes are unknown — don't bet; ③ the structural tax is pure cost before the second platform arrives.
- **Portability discipline (the only retained rule)**: `:shared` has no UI/Compose dependency; platform-sensitive points (Keystore, file paths) concentrate in a few classes. This discipline is what a microkernel demands of its contract layer — it has nothing to do with KMP.
- **If iOS is proposed**: re-evaluate platform APIs, dependencies, storage, and UI portability, then decide on KMP source sets and platform implementations. The current isolation helps migration but promises neither "just shuffle directories" nor "sub-apps need no changes".
- The UI approach (SwiftUI shell vs. Compose Multiplatform) is decided independently then.

## 6. Technology stack

| Purpose | Choice | Notes |
|---|---|---|
| Language | Kotlin 2.x | |
| Page UI | Jetpack Compose + Navigation | Single Activity |
| DI | Manual assembly | Host composition root |
| Events | StateFlow / SharedFlow | Typed events |
| Config | DataStore | Non-sensitive config |
| Credentials | Android Keystore + encrypted at rest | Keystore manages the encryption keys; ciphertext at rest; plaintext persistence or logging forbidden |
| Files | Chosen on demand | Capture manages its private screenshot directory |
| Serialization | kotlinx-serialization on demand | Not added without a real encoding need |
| Network, databases, etc. | **Nothing prebuilt** | Pulled in by the first consumer |

## 7. Mapping the DSH three disciplines

| DSH discipline | Landing in this project |
|---|---|
| ① Service assembly | Host composition root + `:shared` contract interfaces |
| ② Typed events | Host-level SharedFlow event contracts; subscribers declare subscriptions, zero cross-module holding |
| ③ Reversible registration | Subscriptions cancel with their coroutine scope; external listeners and resources are released explicitly in `onDispose`/`finally`. Removing a Compose page does not automatically roll back system registrations |

## 8. Guardrails (matter more than the architecture)

1. **Extract on actual reuse**: implement a first need in its owning module; evaluate extraction only when a second real user appears. Host-generic services go to `:shared`, shared business capabilities to `:integration-*`; code never auto-sinks into the foundation.
2. **No empty modules**: add modules when they own an implemented capability with a defined boundary.
3. **One application**. Register Sample, Capture and SentenceVocab in the host. Each route uses the same Activity and navigation graph.
4. **Central assembly, isolated internals**: integration changes are confined to module declarations, dependencies, and the assembly list; the generic host UI and shared services never follow business changes.
5. **Verify registration and exit**. Exercise the shipped entries through the home screen and verify the empty state with an empty registry.

## 9. Negative list (explicitly not introduced)

- ❌ dex dynamic loading, runtime plugin frameworks (RePlugin/VirtualAPK, etc.)
- ❌ Declarative plugin manifests (JSON manifest), API freezing, activation-event systems
- ❌ Sub-app processes
- ❌ Dependency injection frameworks
- ❌ **KMP source-set structure and expect/actual** (re-evaluated when iOS is proposed)
- ❌ Kotlin/Wasm / Web target
- ❌ Prebuilt consumer-less shared services
