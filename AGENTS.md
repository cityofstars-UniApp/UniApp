# UniApp

UniApp is an offline, single-APK Android host for personal tools. The M0 shell shows one Sample card, opens its Compose screen and returns home. User-facing text defaults to English.

## Start with the task

Run Gradle from the repository root. App sources and tests live under `android/`. Check `git status` and read any nested `AGENTS.md` on the path you edit.

| Task | Read first | Go deeper when needed |
| --- | --- | --- |
| Understand scope | [MVP milestones](mvp-requirements.md#8-milestones) | [Host requirements and acceptance](mvp-requirements.md#fr-1-host-shell-and-aggregated-home-screen) |
| Change a screen or integrate a feature | [Module map and entry flow](docs/architecture.md) | [Architecture decisions](architecture-decisions.md) |
| Set up or build | [Build guide](docs/development.md) | [JDK, SDK and emulator](docs/development/environment.md) |
| Verify a change | [Test guide](docs/testing.md) | Run the checks for the affected behavior and report any device gaps. |
| Edit documentation or record a decision | [Documentation rules](docs/AGENTS.md) | [Agent Notes](docs/agent-notes/README.md) |
| Prepare a PR or change automation | [Feature workflow](feature-workflow.md) | [GitHub rules](.github/AGENTS.md) |

## Preserve module boundaries

- Keep feature-specific wiring in the [assembly list](android/composeApp/src/main/java/com/cityofstars/uniapp/Assembly.kt). Generic home and navigation code consume entries.
- Keep `:shared` free of UI dependencies. Features own their screens and never depend on the host or each other.
- Keep machine paths, local configuration and build outputs out of commits.
