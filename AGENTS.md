# Acquiring Repository Agent Instructions

Before modifying playback, audio synthesis, chord/melody interpretation, or playback UI code in this repository:

1. **Read [`docs/STRICT_REQUIREMENTS.md`](docs/STRICT_REQUIREMENTS.md)** and verify your planned changes do not violate any listed requirement (`SR-01` through `SR-15`).
2. **Update `docs/STRICT_REQUIREMENTS.md`** whenever a user clarifies a non-negotiable behavioral invariant or a regression reveals a missing contract.
3. **Verification gate for Android changes:** Always run:
   ```powershell
   android\gradlew.bat -p android testDebugUnitTest compileDebugAndroidTestKotlin
   ```
   before declaring work complete (and never skip `DatabaseMelodyPlaybackTest` when `acquiring_data/catalog/harvested_songs.db` is present locally).
4. See [`docs/INDEX.md`](docs/INDEX.md) for architecture, chord oracle, and platform parity guides.
