import { createHash } from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';

export const NORMALIZER_VERSION = 'aural-normalizer-1';
export function canonical(value) {
  if (Array.isArray(value)) return value.map(canonical);
  if (value && typeof value === 'object') return Object.fromEntries(Object.keys(value).sort().filter(k => value[k] !== undefined).map(k => [k, canonical(value[k])]));
  return value;
}
export const stableJson = value => JSON.stringify(canonical(value));
export const hash = value => createHash('sha256').update(typeof value === 'string' || ArrayBuffer.isView(value) ? value : stableJson(value)).digest('hex');
export function hashFile(file) {
  const fd = fs.openSync(file, 'r'), buffer = Buffer.allocUnsafe(1024 * 1024), digest = createHash('sha256');
  try { let count; while ((count = fs.readSync(fd, buffer)) > 0) digest.update(buffer.subarray(0, count)); return digest.digest('hex'); }
  finally { fs.closeSync(fd); }
}
/** Fingerprint local static imports, including shared theory dependencies. */
export function moduleFingerprint(entry) {
  const root = new URL('.', entry), seen = new Map();
  function visit(url) {
    if (seen.has(url.href)) return;
    const source = fs.readFileSync(url, 'utf8');
    seen.set(url.href, [path.relative(fileURLToPath(root), fileURLToPath(url)).replaceAll('\\', '/'), hash(source)]);
    for (const match of source.matchAll(/(?:\bfrom\s*|\bimport\s*)['"](\.[^'"]+)['"]/g)) visit(new URL(match[1], url));
  }
  visit(entry);
  return hash([...seen.values()].sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0));
}
export function openDatabase(file, readOnly = false) { return new DatabaseSync(file, { readOnly }); }
export function transaction(db, fn) {
  db.exec('BEGIN IMMEDIATE');
  try { const result = fn(); db.exec('COMMIT'); return result; }
  catch (error) { db.exec('ROLLBACK'); throw error; }
}
const TRANSIENT_RENAME_ERRORS = new Set(['EPERM', 'EACCES', 'EBUSY']);
/** Windows antivirus and indexers briefly hold freshly written files open; retry the rename before failing. */
export function renameWithRetry(from, to, { attempts = 20, delayMs = 500 } = {}) {
  for (let attempt = 1; ; attempt++) {
    try { fs.renameSync(from, to); return attempt; }
    catch (error) {
      if (attempt >= attempts || !TRANSIENT_RENAME_ERRORS.has(error.code)) throw error;
      Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, delayMs);
    }
  }
}
