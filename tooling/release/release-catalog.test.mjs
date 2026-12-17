import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { gzipSync } from 'node:zlib';
import { DatabaseSync } from 'node:sqlite';
import { buildCatalogManifest, catalogReleaseTag, validateCatalogManifest, writeCatalogManifest } from './catalogManifest.mjs';
import { decideRelease, diffSlugs, readSlugs } from './catalogDiff.mjs';
import { makeGitHub } from './github.mjs';
import { parseArgs, loadConfig, runStages, STAGE_NAMES } from './release-catalog.mjs';
import { sha256File } from './lib.mjs';

const created = [];
test.after(() => { for (const dir of created) fs.rmSync(dir, { recursive: true, force: true }); });

function tempDir() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'catalog-release-test-'));
  created.push(dir);
  return dir;
}

function makeCatalog(file, slugs) {
  const db = new DatabaseSync(file);
  db.exec('CREATE TABLE songs(slug TEXT PRIMARY KEY, artist TEXT, title TEXT, url TEXT, status TEXT, dataBlob BLOB)');
  db.exec('CREATE TABLE song_browse_entries(slug TEXT PRIMARY KEY)');
  db.exec('PRAGMA user_version = 3');
  for (const slug of slugs) {
    db.prepare('INSERT INTO songs VALUES (?,?,?,?,?,?)').run(slug, 'a', 't', `https://x/${slug}`, 'ok', Buffer.from('x'));
    db.prepare('INSERT INTO song_browse_entries VALUES (?)').run(slug);
  }
  db.close();
  fs.writeFileSync(`${file}.gz`, gzipSync(fs.readFileSync(file)));
}

test('manifest describes the exported pair and is accepted by its own validator', () => {
  const dir = tempDir();
  const db = path.join(dir, 'catalog.db');
  makeCatalog(db, ['a', 'b', 'c']);
  const date = new Date('2026-12-18T10:00:00Z');
  const manifest = buildCatalogManifest({ dbPath: db, gzPath: `${db}.gz`, repo: 'owner/repo', date });
  assert.equal(manifest.schemaVersion, 3);
  assert.equal(manifest.songCount, 3);
  assert.equal(manifest.browseRows, 3);
  assert.equal(manifest.snapshotId, sha256File(db));
  assert.equal(manifest.files[0].compressedChecksum, sha256File(`${db}.gz`));
  assert.equal(manifest.releaseTag, `catalog-20261218-${manifest.snapshotId.slice(0, 12)}`);
  assert.equal(manifest.downloadUrl, `https://github.com/owner/repo/releases/download/${manifest.releaseTag}/catalog.db.gz`);
  assert.deepEqual(validateCatalogManifest(manifest), []);
  const written = JSON.parse(fs.readFileSync(writeCatalogManifest(manifest, dir), 'utf8'));
  assert.deepEqual(written, manifest);
});

test('manifest validator names what is wrong', () => {
  assert.deepEqual(validateCatalogManifest(null), ['manifest is not an object']);
  const problems = validateCatalogManifest({ snapshotId: 'nope', songCount: 0, downloadUrl: 'http://x', files: [] });
  assert.deepEqual(problems, ['snapshotId', 'songCount', 'downloadUrl', 'files[catalog.db]']);
  assert.throws(() => catalogReleaseTag('ABC'), /SHA-256/);
});

test('diff and release decision rules', () => {
  const dir = tempDir();
  makeCatalog(path.join(dir, 'old.db'), ['a', 'b', 'c']);
  makeCatalog(path.join(dir, 'new.db'), ['b', 'c', 'd', 'e']);
  const diff = diffSlugs(readSlugs(path.join(dir, 'old.db')), readSlugs(path.join(dir, 'new.db')));
  assert.deepEqual(diff, { previousCount: 3, nextCount: 4, added: ['d', 'e'], removed: ['a'] });

  assert.equal(decideRelease({ diff, previousSnapshotId: 'x', nextSnapshotId: 'y' }).action, 'release');
  assert.equal(decideRelease({ diff, previousSnapshotId: 'x', nextSnapshotId: 'x' }).action, 'nothing');
  assert.equal(decideRelease({ diff, previousSnapshotId: 'x', nextSnapshotId: 'x', force: true }).action, 'release');

  const unchanged = { previousCount: 3, nextCount: 3, added: [], removed: [] };
  assert.equal(decideRelease({ diff: unchanged, previousSnapshotId: 'x', nextSnapshotId: 'y' }).action, 'nothing');
  assert.equal(decideRelease({ diff: unchanged, previousSnapshotId: 'x', nextSnapshotId: 'y', force: true }).action, 'release');

  const shrink = { previousCount: 1000, nextCount: 990, added: [], removed: new Array(10).fill('s') };
  const refused = decideRelease({ diff: shrink, previousSnapshotId: 'x', nextSnapshotId: 'y' });
  assert.equal(refused.action, 'refuse');
  assert.match(refused.reason, /1000 -> 990/);
  assert.equal(decideRelease({ diff: shrink, previousSnapshotId: 'x', nextSnapshotId: 'y', allowShrink: true }).action, 'release');
  const small = { previousCount: 1000, nextCount: 996, added: [], removed: new Array(4).fill('s') };
  assert.equal(decideRelease({ diff: small, previousSnapshotId: 'x', nextSnapshotId: 'y' }).action, 'release');
});

function fakeGh(releases) {
  const calls = [];
  const run = async (args) => {
    calls.push(args);
    if (args[0] === 'api') {
      if (args[1] === 'user') return { stdout: JSON.stringify({ login: 'me' }) };
      return { stdout: JSON.stringify(releases) };
    }
    if (args[0] === 'release' && args[1] === 'create') {
      releases.push({ tag_name: args[2], draft: true, assets: [] });
    }
    return { stdout: '' };
  };
  return { calls, gh: makeGitHub({ repo: 'o/r', run }) };
}

test('assets are verified against GitHub digests before a draft is published', async () => {
  const dir = tempDir();
  const file = path.join(dir, 'catalog.db.gz');
  fs.writeFileSync(file, 'payload');
  const digest = `sha256:${sha256File(file)}`;
  const releases = [{ tag_name: 'catalog-1', draft: true, assets: [{ name: 'catalog.db.gz', size: 7, digest }] }];
  const { gh, calls } = fakeGh(releases);
  assert.equal(await gh.authCheck(), 'me');
  assert.deepEqual(await gh.verifyAssets('catalog-1', [file]), [{ name: 'catalog.db.gz', sha256: sha256File(file), size: 7 }]);

  releases[0].assets[0].digest = 'sha256:' + '0'.repeat(64);
  await assert.rejects(gh.verifyAssets('catalog-1', [file]), /does not match/);

  await gh.publishDraft('catalog-1');
  assert.deepEqual(calls.at(-1), ['release', 'edit', 'catalog-1', '--repo', 'o/r', '--draft=false', '--latest=false']);
});

test('a published fixed-path release is never modified', async () => {
  const { gh } = fakeGh([{ tag_name: 'catalog-1', draft: false, assets: [] }]);
  await assert.rejects(gh.draftWithAssets({ tag: 'catalog-1', title: 't', notesFile: 'n', files: [] }), /already published/);
});

test('a new draft is created with --latest=false, and an interrupted draft is re-uploaded', async () => {
  const { gh, calls } = fakeGh([]);
  await gh.draftWithAssets({ tag: 'catalog-2', title: 't', notesFile: 'n.md', files: ['a.gz'] });
  assert.deepEqual(calls.find((args) => args[1] === 'create'), ['release', 'create', 'catalog-2', '--repo', 'o/r', '--draft', '--latest=false', '--title', 't', '--notes-file', 'n.md', 'a.gz']);
  await gh.draftWithAssets({ tag: 'catalog-2', title: 't', notesFile: 'n.md', files: ['a.gz'] });
  assert.deepEqual(calls.at(-2), ['release', 'upload', 'catalog-2', '--repo', 'o/r', '--clobber', 'a.gz']);
});

test('argument parsing and config defaults', () => {
  const options = parseArgs(['--dry-run', '--yes', '--config', 'c.json']);
  assert.equal(options.dryRun, true);
  assert.equal(options.yes, true);
  assert.equal(options.config, 'c.json');
  assert.deepEqual(options.explicit.sort(), ['dryRun', 'yes']);
  assert.throws(() => parseArgs(['--bogus']), /Unknown argument/);
  assert.throws(() => parseArgs(['--rollback']), /needs a value/);
  assert.throws(() => parseArgs(['--rollback', 'x', '--dry-run']), /cannot be combined/);

  const dir = tempDir();
  const file = path.join(dir, 'release.config.json');
  fs.writeFileSync(file, JSON.stringify({ hooktheoryAuthorized: true, aural: { heapMb: 4096 } }));
  const config = loadConfig(file);
  assert.equal(config.hooktheoryAuthorized, true);
  assert.equal(config.aural.heapMb, 4096);
  assert.equal(config.aural.normalizedFile, 'aural-corpus/normalized-mode-v2.db');
  assert.equal(config.channelTag, 'v1.0.0-data');
});

function stageContext(options = {}) {
  const runDir = tempDir();
  const state = { runId: 'test', status: 'running', options, stages: {} };
  return { state, opts: options, runDir, save() {}, result: (name) => state.stages[name]?.result || {} };
}

function recordingStages(overrides = {}) {
  const ran = [];
  const stages = Object.fromEntries(STAGE_NAMES.map((name) => [name, async (ctx) => {
    ran.push(name);
    return overrides[name] ? overrides[name](ctx) : { name };
  }]));
  return { ran, stages };
}

test('stages run in order and a resumed run skips finished ones', async () => {
  const ctx = stageContext({});
  const failing = recordingStages({ publish: () => { throw new Error('network'); } });
  await assert.rejects(runStages(ctx, failing.stages), /network/);
  assert.deepEqual(failing.ran, STAGE_NAMES.slice(0, STAGE_NAMES.indexOf('publish') + 1));
  assert.equal(ctx.state.stages.publish.status, 'failed');
  assert.equal(ctx.state.status, 'failed');

  const resumed = recordingStages();
  assert.equal(await runStages(ctx, resumed.stages), 'complete');
  assert.deepEqual(resumed.ran, ['publish', 'verify-live', 'report']);
});

test('dry run skips backup and sync and stops after confirm', async () => {
  const ctx = stageContext({ dryRun: true });
  const { ran, stages } = recordingStages({ confirm: (c) => { c.stop = 'dry-run-complete'; return {}; } });
  assert.equal(await runStages(ctx, stages), 'dry-run-complete');
  assert.deepEqual(ran, ['preflight', 'export', 'validate', 'manifest', 'aural', 'pwa', 'confirm']);
  assert.equal(ctx.state.stages.sync.reason, 'dry run');
  assert.equal(ctx.state.stages.publish.status, 'skipped');
});

test('nothing to release stops after validate but still reports', async () => {
  const ctx = stageContext({ skipSync: true });
  const { ran, stages } = recordingStages({ validate: () => ({ decision: { action: 'nothing', reason: 'same' } }) });
  assert.equal(await runStages(ctx, stages), 'nothing-to-release');
  assert.deepEqual(ran, ['preflight', 'backup', 'export', 'validate', 'report']);
  assert.equal(ctx.state.stages.sync.reason, '--skip-sync');
});
