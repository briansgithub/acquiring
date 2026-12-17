/**
 * catalog-manifest.json: the one small file every client (and the PWA chunk
 * packager) reads to learn what the current song catalog is.
 *
 * Its `files` entry uses the same shape as the Aural delivery manifest, so
 * pwa/scripts/catalog/package_catalog.py --kind songs accepts it unchanged
 * when catalog.db.gz sits beside it.
 */
import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { sha256File } from './lib.mjs';

export const CATALOG_MANIFEST_NAME = 'catalog-manifest.json';

export function catalogReleaseTag(snapshotId, date = new Date()) {
  if (!/^[0-9a-f]{64}$/.test(snapshotId)) throw new Error('snapshotId must be a lowercase SHA-256');
  const day = date.toISOString().slice(0, 10).replace(/-/g, '');
  return `catalog-${day}-${snapshotId.slice(0, 12)}`;
}

export function releaseAssetUrl(repo, tag, name) {
  return `https://github.com/${repo}/releases/download/${tag}/${name}`;
}

export function countCatalog(dbPath) {
  const db = new DatabaseSync(dbPath, { readOnly: true });
  try {
    const one = (sql) => db.prepare(sql).get().c;
    return {
      songCount: one('SELECT COUNT(*) AS c FROM songs'),
      browseRows: one('SELECT COUNT(*) AS c FROM song_browse_entries'),
      schemaVersion: db.prepare('PRAGMA user_version').get().user_version,
    };
  } finally { db.close(); }
}

/** Build (not write) the manifest for an exported catalog.db + catalog.db.gz pair. */
export function buildCatalogManifest({ dbPath, gzPath, repo, date = new Date(), hash = sha256File, counts = countCatalog }) {
  const snapshotId = hash(dbPath);
  const { songCount, browseRows, schemaVersion } = counts(dbPath);
  const releaseTag = catalogReleaseTag(snapshotId, date);
  return {
    schemaVersion,
    snapshotId,
    generatedAt: date.toISOString(),
    releaseTag,
    songCount,
    browseRows,
    downloadUrl: releaseAssetUrl(repo, releaseTag, 'catalog.db.gz'),
    files: [{
      name: 'catalog.db',
      byteSize: fs.statSync(dbPath).size,
      checksum: snapshotId,
      compressedByteSize: fs.statSync(gzPath).size,
      compressedChecksum: hash(gzPath),
    }],
  };
}

export function writeCatalogManifest(manifest, directory) {
  const file = path.join(directory, CATALOG_MANIFEST_NAME);
  fs.writeFileSync(file, JSON.stringify(manifest, null, 2) + '\n');
  return file;
}

/** Shape check used on manifests read back from GitHub (and by rollback). */
export function validateCatalogManifest(manifest) {
  const problems = [];
  if (!manifest || typeof manifest !== 'object') return ['manifest is not an object'];
  if (!/^[0-9a-f]{64}$/.test(manifest.snapshotId || '')) problems.push('snapshotId');
  if (!Number.isInteger(manifest.songCount) || manifest.songCount <= 0) problems.push('songCount');
  if (typeof manifest.downloadUrl !== 'string' || !manifest.downloadUrl.startsWith('https://')) problems.push('downloadUrl');
  const file = Array.isArray(manifest.files) && manifest.files.find((entry) => entry.name === 'catalog.db');
  if (!file) problems.push('files[catalog.db]');
  else {
    for (const key of ['checksum', 'compressedChecksum']) if (!/^[0-9a-f]{64}$/.test(file[key] || '')) problems.push(`files.${key}`);
    for (const key of ['byteSize', 'compressedByteSize']) if (!Number.isInteger(file[key]) || file[key] <= 0) problems.push(`files.${key}`);
  }
  return problems;
}
