/** Compare a freshly exported song catalog with the published one and decide whether to ship it. */
import { DatabaseSync } from 'node:sqlite';

export function readSlugs(dbPath) {
  const db = new DatabaseSync(dbPath, { readOnly: true });
  try {
    return db.prepare('SELECT slug FROM songs ORDER BY slug').all().map((row) => row.slug);
  } finally { db.close(); }
}

export function diffSlugs(previous, next) {
  const before = new Set(previous);
  const after = new Set(next);
  const added = next.filter((slug) => !before.has(slug));
  const removed = previous.filter((slug) => !after.has(slug));
  return { previousCount: before.size, nextCount: after.size, added, removed };
}

/**
 * Release gate. Pure so the rules are tested directly.
 *  - shrinking by more than maxShrinkFraction is refused (a broken harvest
 *    or export would otherwise silently delete songs for every user)
 *  - an identical snapshot, or no added/removed songs, is "nothing to release"
 *    unless forced (display-name or payload-only changes need --force)
 */
export function decideRelease({ diff, previousSnapshotId, nextSnapshotId, force = false, allowShrink = false, maxShrinkFraction = 0.005 }) {
  if (previousSnapshotId && previousSnapshotId === nextSnapshotId) {
    return force
      ? { action: 'release', reason: 'identical snapshot, forced' }
      : { action: 'nothing', reason: 'the export is byte-identical to the published catalog' };
  }
  if (!diff) return { action: 'release', reason: 'no published catalog to compare against' };
  const shrink = diff.previousCount ? (diff.previousCount - diff.nextCount) / diff.previousCount : 0;
  if (shrink > maxShrinkFraction && !allowShrink) {
    return {
      action: 'refuse',
      reason: `song count would drop ${diff.previousCount} -> ${diff.nextCount} (${(shrink * 100).toFixed(2)}%, limit ${(maxShrinkFraction * 100).toFixed(2)}%); re-run with -AllowShrink if intended`,
    };
  }
  if (diff.added.length === 0 && diff.removed.length === 0 && !force) {
    return { action: 'nothing', reason: 'no songs added or removed (use -Force to ship payload-only changes)' };
  }
  return { action: 'release', reason: `+${diff.added.length} / -${diff.removed.length} songs` };
}
