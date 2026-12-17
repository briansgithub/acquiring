# Catalog release runbook

One command publishes an updated song catalog, the matching Aural example bundle, and the PWA chunks:

```powershell
.\tooling\commands\Release-Catalog.ps1
```

It runs on **machine1** by default. Start it from the mirror path (`C:\Users\user1\Desktop\Projects\acquiring\tooling\commands\Release-Catalog.ps1`) or from any checkout; it never writes into the checkout it was started from.

## What a run does

| Stage | Work | Leaves this machine? |
| --- | --- | --- |
| preflight | Node 24+, Python, free disk, `gh` token, Wi-Fi guard (`blockedSsids`), Hooktheory authorization flag | no |
| backup | SQLite backup of `hooktheory_catalog.db` to `catalog/backups/pre_release_<runId>.db` (last 5 kept) | no |
| sync | `cli/sync-catalog.js`: Wayback and Meili discovery, harvest, verify | Hooktheory requests |
| export | `scripts/drop-dead-rows-and-rebuild.js`: schema-v3 `catalog.db` + `catalog.db.gz`, unloadable rows dropped, the minimum song count read from `contracts/catalog/contract.json` | no |
| validate | `validateCatalogContract.mjs`, then a slug diff against the catalog currently on the channel. Refuses if more than 0.5% of songs would disappear; stops with "nothing to release" if no song was added or removed | downloads the published catalog |
| manifest | `catalog-manifest.json` (snapshot, counts, sizes, checksums, fixed-path download URL) | no |
| aural | `build.mjs`, then `catalog-export.mjs`, then `catalog-evidence.mjs`, then `prepare-delivery.mjs` + `verifyDelivery`. The published popularity overlay is reused unchanged. Skipped as "unchanged" if the channel already serves this Aural snapshot | no |
| pwa | `pwa/scripts/catalog/package_catalog.py` for songs (and Aural when it changed). Uploaded only when `pwa.host` is configured | no |
| confirm | Prints the summary (also saved as `SUMMARY.txt`) and asks y/N. `-DryRun` stops here | no |
| publish | Draft fixed-path releases `catalog-<yyyymmdd>-<snapshot12>` and `aural-catalog-v3-<snapshot12>`. GitHub's per-asset SHA-256 is checked against the local file before each draft is published. Then the channel `v1.0.0-data` is advanced: `catalog.db.gz`, then `catalog-manifest.json`, then `aural-catalog-manifest-v3.json` | yes |
| verify-live | Public download of the channel and fixed-path assets, compared by SHA-256 and size (retries while GitHub propagates) | reads only |
| report | `RELEASE.md`, a push alert (`alertScript`), pruning of old run output and old Aural build products this tool created | no |

Fixed-path releases are never modified once published, which is what makes rollback possible. They are created with `--latest=false`, so they never become the repository's "Latest" release.

## Layout

Everything lives under the release root (machine1: `H:\Desktop\projects\machine1\acquiring-release`; elsewhere `%USERPROFILE%\acquiring-release`, or `-ReleaseRoot` / `ACQUIRING_RELEASE_ROOT`). The script refuses a root inside a Syncthing folder.

```
acquiring-release\
  repo\                  run-only clone; each new run checks out origin/main (detached)
  acquiring_data\        data root for releases (ACQUIRING_DATA)
    release\runs\<runId>\  state.json, one log per stage, diff.json, SUMMARY.txt, RELEASE.md
    release\published\     cached copy of the published catalog, for diffs
  out\<runId>\           song\, aural\delivery\, pwa\ (last 3 runs kept)
  logs\                  PowerShell transcripts
  release.config.json
  release.secrets.json   { "githubToken": "..." }; readable only by you
```

**Data ownership:** after `-Setup`, machine1's `acquiring_data` copy is the research catalog that grows. BigBoy's copy is no longer updated by releases. Re-run `-Setup -ReseedData` only if you deliberately want to start over from BigBoy's copy (the old one is moved aside, not deleted).

## First-time setup (machine1)

1. `Release-Catalog.ps1 -Setup` clones the repo, seeds `acquiring_data` from the mirror with a local robocopy (about 53 GB), writes `release.config.json` and `release.secrets.json`, and runs `npm ci`.
2. Put a fine-grained GitHub token with **Contents: read and write** on `briansgithub/acquiring` in `release.secrets.json`. It's needed because `gh`'s stored login can't be read over SSH. The token is passed to `gh` as `GH_TOKEN` and is never logged.
3. `Release-Catalog.ps1 -DryRun` builds and verifies every artifact without uploading.

## Everyday use

| Command | Effect |
| --- | --- |
| `Release-Catalog.ps1` | Full release; asks before publishing |
| `Release-Catalog.ps1 -DryRun` | Everything up to the confirm step; no Hooktheory requests, no uploads |
| `Release-Catalog.ps1 -Detach` | Same as a full run, but in a scheduled task that survives SSH disconnects. Without a console it stops at confirm: read `SUMMARY.txt`, then run `-Resume -Yes` |
| `Release-Catalog.ps1 -Resume` | Continue the last unfinished run from its failed stage, with the code it started with |
| `Release-Catalog.ps1 -Resume -Yes` | Continue and publish without asking |
| `Release-Catalog.ps1 -SkipSync` | Release what is already harvested |
| `Release-Catalog.ps1 -Force` | Release even when no songs were added or removed (payload or display-name fixes) |
| `Release-Catalog.ps1 -AllowShrink` | Accept a drop of more than 0.5% of songs |
| `Release-Catalog.ps1 -Rollback <tag>` | Point the channel back at a fixed-path release (`catalog-…` or `aural-catalog-v3-…`), then verify |

A run on the hotspot SSID in `blockedSsids` stops before uploading anything. Switch networks and run `-Resume`.

## `release.config.json`

| Key | Default | Meaning |
| --- | --- | --- |
| `repo`, `channelTag` | `briansgithub/acquiring`, `v1.0.0-data` | Where releases go |
| `hooktheoryAuthorized` | `true` from `-Setup` | Records Hooktheory's written authorization; a live sync refuses to run without it |
| `python` | `python` | Interpreter for the PWA packager |
| `minFreeGb` | 15 | Preflight disk floor |
| `blockedSsids` | `["wifi spot"]` | Networks that must not carry ~1 GB of uploads |
| `maxShrinkFraction` | 0.005 | Largest allowed song-count drop without `-AllowShrink` |
| `aural.normalizedFile`, `aural.corpusDir`, `aural.catalogDir` | `release/aural-normalized.db`, `aural-corpus`, `aural-catalog-v3` | Aural build inputs and outputs, relative to the data root. The normalized cache belongs to the release: its scope records this data root's absolute paths, so the first run on a machine rescans every section (an older cache from another path is refused by `build.mjs`) |
| `aural.popularityDb` | published overlay | Use a different popularity overlay |
| `aural.minFreeRamGb` | 8 | Preflight warns below this much free RAM. The Aural build peaks above 5 GB; on a 16 GB PC with a normal desktop load it pages and takes hours (BigBoy's first dry run: about 2 h for the analysis snapshot alone) |
| `pwa.host` | `null` | `{ "baseUrl": "https://…", "uploadCommand": ["rclone","copy","{dir}","r2:bucket/{kind}/{snapshot}"], "sourcesUploadCommand": [...] }` |
| `alertScript` | `system-scripts\shared\notify\agent-alert.ps1` if present | Push alert when a run finishes |

## How clients pick it up

- **Android and iOS** read `v1.0.0-data/catalog-manifest.json`, compare its `snapshotId` with the installed catalog, offer the update, and download the fixed-path `downloadUrl`, checking `compressedChecksum`. Older app versions keep downloading `v1.0.0-data/catalog.db.gz`, which every release still refreshes.
- **Aural** bundles are found through `v1.0.0-data/aural-catalog-manifest-v3.json`, as before.
- **PWA** reads `catalog-sources.json`. The release builds the chunks every time; they go live only once `pwa.host` is configured. GitHub release downloads don't send CORS headers, so the host has to be something like R2 or same-origin Pages.

## Tests

```powershell
npm run test:catalog-release
npm run test:catalog-sync-safety
```
