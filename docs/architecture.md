# Acquiring product architecture

Acquiring is a monorepo containing three platform applications:

- [`pwa/`](../pwa/README.md) — React and TypeScript progressive web app.
- `android/` — Kotlin and Jetpack Compose application.
- `ios/` — Swift and SwiftUI application.

The applications do not share runtime code. They share contracts and behavioral fixtures under `contracts/`, allowing each platform to use its native UI, persistence, audio, and concurrency frameworks.

The [Sacred Ring web prototype](../web/README.md) is archived. Its implementation and behavior are historical.

## UI terminology

The **Aural Quiz UI** is the adaptive ear-training curriculum. On Android its entry is `AuralQuizScreen.kt`; `AuralCurriculum` remains the learning-domain model. The Library button reads **Aural Quiz · learn by ear**.

The **Playback UI** is the song/section page formerly called Quiz, including both **Full-chord** and **Root-only** modes. Android uses `PlaybackDestination.kt`, `PlaybackView.kt`, and the `Playback*` components/audio types. Naming changes do not change playback behavior or stored preferences. Historical documentation and other-platform source may still use the former Quiz names.

## Shared boundaries

The downloadable catalog is a replaceable, read-mostly SQLite database packaged as gzip. Its schema and validation requirements live in `contracts/catalog/`. Platform-owned records such as playlists and preferences live outside that catalog so an atomic catalog update cannot erase user data.

Music-theory parity is specified by `contracts/fixtures/corpus_parity.json`. The archived Sacred Ring engine and Android execute the corpus against their chord engines. The iOS shell only validates that the corpus is bundled and decodable until the Swift chord engine is implemented.

## Data flow

1. Catalog tooling under `tooling/_Research_testing/hooktheory_catalog/` harvests into the research catalog.
2. `tooling/commands/Release-Catalog.ps1` ([runbook](./catalog-release.md)) exports the canonical schema-v3 `catalog.db.gz`, validates and diffs it, writes `catalog-manifest.json`, rebuilds the Aural bundle and PWA chunks, and publishes them as fixed-path GitHub releases before advancing the `v1.0.0-data` channel.
3. Clients read the channel manifest, download to a staging location, validate the contract and checksum, and atomically replace the live catalog.
4. User data remains in a separate platform-owned store.

## Releases

Android and iOS use independent release tag namespaces (`android/v…` and `ios/v…`). The `web/v…` namespace records historical Sacred Ring releases. See the [PWA guide](../pwa/README.md) for current web build and verification commands.
