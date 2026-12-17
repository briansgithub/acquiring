# Acquiring catalog contract

The mobile applications consume a gzip-compressed SQLite database named `catalog.db.gz`. Decompression produces `catalog.db`, whose schema is defined by `schema.sql` and described for validation by `contract.json`.

The catalog is replaceable product data. User-owned data such as playlists must live in a separate database and must never be included in an atomic catalog swap.

Before installation, clients must:

1. Decompress into a staging file beside the live database.
2. Require the declared schema version, tables, columns, and indexes.
3. Require `PRAGMA quick_check` to return `ok`.
4. Require at least the declared minimum number of browse rows and ensure every browse row has a non-null chord payload.
5. Replace the live file atomically when supported, retaining a recoverable backup otherwise.

The database and gzip archive are release artifacts and are intentionally excluded from Git.

## Release manifest

Every release also publishes `catalog-manifest.json` ([example](manifest.example.json)) on the `v1.0.0-data` channel and inside its fixed-path release `catalog-<yyyymmdd>-<snapshot12>`. Clients use it to detect and fetch updates:

- `snapshotId` is the SHA-256 of the uncompressed `catalog.db`. A client stores it after a successful install; a different value on the channel means an update is available.
- `downloadUrl` is the fixed-path `catalog.db.gz` for that snapshot. Clients download from it, not from the channel URL, so a release landing mid-download can't mix two snapshots.
- `files[0].compressedChecksum` / `compressedByteSize` let the client verify the download before installing, and show its size.
- `songCount` / `browseRows` are for display ("+N songs").

If the manifest is missing or invalid, clients fall back to `v1.0.0-data/catalog.db.gz` and the checks above. The same file is the source manifest for `pwa/scripts/catalog/package_catalog.py --kind songs`. Releases are produced by `tooling/commands/Release-Catalog.ps1` ([runbook](../../docs/catalog-release.md)).
