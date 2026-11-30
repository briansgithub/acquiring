# Acquiring

Acquiring is a three-platform music-theory and ear-training product. The monorepo contains separate native/runtime implementations that share catalog and behavioral contracts.

## Applications

| Platform | Location | Technology |
| --- | --- | --- |
| Web (PWA) | [`pwa/`](pwa/README.md) | React, TypeScript, Vite |
| Android | `android/` | Kotlin and Jetpack Compose |
| iOS | `ios/` | Swift and SwiftUI |

The applications remain platform-native. Cross-platform agreement is enforced through `contracts/`, not shared runtime code.

The [Sacred Ring web prototype](web/README.md) is archived for historical research.

## Quick start

Follow the [Acquiring PWA quick start](pwa/README.md) to run the current web app.

Run Android unit tests:

```powershell
android\gradlew.bat -p android testDebugUnitTest
```

Open `ios/Acquiring.xcodeproj` in Xcode to build the iOS application.

Development utilities, catalog research, validation harnesses, and operational
commands are grouped under `tooling/` so the three application directories stay
prominent at the repository root.

## Runtime data

Bulky catalog, playback, and harvest data lives outside Git in `acquiring_data/` by default. Set `ACQUIRING_DATA` or copy `acquiring_data.config.json.example` to `acquiring_data.config.json` to use another location. Legacy Sacred Ring configuration names remain readable for one compatibility release; see `docs/data-root.md` for precedence and migration safety.

## Documentation

- `docs/architecture.md` — product and platform boundaries
- `docs/data-root.md` — runtime-data location and compatibility rules
- [Archived Sacred Ring architecture](docs/web-architecture.md) — prototype engine and oracle internals
- `docs/porting-plan.md` — sole active Android-to-iOS execution plan and review contract
- `docs/feature-parity.md` — stable F001–F055 capability inventory and platform status
- `docs/android-app-analysis.md` — audited final Android behavior behind the parity inventory
- `contracts/catalog/` — downloadable SQLite catalog contract
- `contracts/fixtures/` — shared behavioral fixtures
- `tooling/` — development, validation, catalog, and operational utilities
