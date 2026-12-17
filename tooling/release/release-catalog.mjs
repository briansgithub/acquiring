#!/usr/bin/env node
/**
 * One command for a song-catalog release: sync -> export -> validate/diff ->
 * manifest -> Aural rebuild -> PWA chunks -> confirm -> publish -> verify-live
 * -> report. Every stage is recorded in <dataRoot>/release/runs/<runId>/state.json
 * so `--resume` continues where a run stopped. Nothing leaves this machine
 * before the confirm stage; `--dry-run` stops there.
 *
 * Normally started through tooling/commands/Release-Catalog.ps1 (docs/catalog-release.md).
 *
 *   node tooling/release/release-catalog.mjs [--config file] [--release-root dir]
 *        [--dry-run] [--resume] [--yes] [--skip-sync] [--force] [--allow-shrink]
 *        [--rollback <tag>]
 */
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import readline from 'node:readline/promises';
import { createRequire } from 'node:module';
import { fileURLToPath, pathToFileURL } from 'node:url';
import {
  sha256File, sha256Bytes, writeJson, readJson, stamp, makeLogger, runLogged, lastJsonLine,
  fetchBytes, fetchJson, downloadFile, gunzipFile, hashUrl, sleep, formatMb,
} from './lib.mjs';
import {
  CATALOG_MANIFEST_NAME, buildCatalogManifest, writeCatalogManifest, validateCatalogManifest, releaseAssetUrl,
} from './catalogManifest.mjs';
import { readSlugs, diffSlugs, decideRelease } from './catalogDiff.mjs';
import { makeGitHub } from './github.mjs';

const require = createRequire(import.meta.url);
const HERE = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(HERE, '..', '..');
const CATALOG_MODULE = path.join(REPO_ROOT, 'tooling', '_Research_testing', 'hooktheory_catalog');
const AURAL_MANIFEST_CHANNEL = 'aural-catalog-manifest-v3.json';
const AURAL_MANIFEST_RELEASE = 'aural-catalog-manifest.json';

export const DEFAULT_CONFIG = {
  repo: 'briansgithub/acquiring',
  channelTag: 'v1.0.0-data',
  hooktheoryAuthorized: false,
  python: 'python',
  minFreeGb: 15,
  blockedSsids: ['wifi spot'],
  maxShrinkFraction: 0.005,
  keepOutRuns: 3,
  keepResearchBackups: 5,
  aural: {
    // Release-owned cache. Its scope records this data root's absolute paths, so a cache built
    // elsewhere is never reused; the first run on a machine rescans every section.
    normalizedFile: 'release/aural-normalized.db',
    corpusDir: 'aural-corpus',
    catalogDir: 'aural-catalog-v3',
    popularityDb: null,
    heapMb: 8192,
    minFreeRamGb: 8,
  },
  // { baseUrl, uploadCommand: [...], sourcesUploadCommand: [...] } with {dir} {kind} {snapshot} {file} placeholders.
  pwa: { host: null },
  alertScript: null,
};

export const STAGE_NAMES = ['preflight', 'backup', 'sync', 'export', 'validate', 'manifest', 'aural', 'pwa', 'confirm', 'publish', 'verify-live', 'report'];

// ----------------------------------------------------------------- options

export function parseArgs(argv) {
  const options = { dryRun: false, resume: false, yes: false, skipSync: false, force: false, allowShrink: false, rollback: null, config: null, releaseRoot: null };
  const flags = { '--dry-run': 'dryRun', '--resume': 'resume', '--yes': 'yes', '--skip-sync': 'skipSync', '--force': 'force', '--allow-shrink': 'allowShrink' };
  const explicit = new Set();
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (flags[arg]) { options[flags[arg]] = true; explicit.add(flags[arg]); }
    else if (arg === '--rollback') options.rollback = requireValue(argv, ++i, arg);
    else if (arg === '--config') options.config = requireValue(argv, ++i, arg);
    else if (arg === '--release-root') options.releaseRoot = requireValue(argv, ++i, arg);
    else throw new Error(`Unknown argument: ${arg}`);
  }
  if (options.rollback && (options.dryRun || options.resume)) throw new Error('--rollback cannot be combined with --dry-run or --resume');
  options.explicit = [...explicit];
  return options;
}

function requireValue(argv, index, flag) {
  const value = argv[index];
  if (!value || value.startsWith('--')) throw new Error(`${flag} needs a value`);
  return value;
}

export function loadConfig(file) {
  const user = file && fs.existsSync(file) ? readJson(file) : {};
  return {
    ...DEFAULT_CONFIG,
    ...user,
    aural: { ...DEFAULT_CONFIG.aural, ...(user.aural || {}) },
    pwa: { ...DEFAULT_CONFIG.pwa, ...(user.pwa || {}) },
  };
}

// ------------------------------------------------------------ run context

function createContext(options) {
  const config = loadConfig(options.config);
  const dataRootModule = require(path.join(REPO_ROOT, 'tooling', 'lib', 'dataRoot.js'));
  const dataRoot = dataRootModule.resolveDataRoot();
  const releaseRoot = path.resolve(options.releaseRoot || (options.config ? path.dirname(options.config) : path.join(dataRoot, 'release')));
  const releaseData = path.join(dataRoot, 'release');
  const paths = {
    dataRoot,
    catalogDir: dataRootModule.getCatalogDir(),
    releaseRoot,
    releaseData,
    runsRoot: path.join(releaseData, 'runs'),
    publishedCache: path.join(releaseData, 'published'),
    outRoot: path.resolve(config.outRoot || path.join(releaseRoot, 'out')),
  };
  return { config, options, paths, dataRootModule };
}

function resolveData(ctx, relative) {
  return path.isAbsolute(relative) ? relative : path.join(ctx.paths.dataRoot, relative);
}

function latestUnfinishedRun(runsRoot) {
  if (!fs.existsSync(runsRoot)) return null;
  const candidates = fs.readdirSync(runsRoot).filter((name) => /^\d{8}-\d{6}$/.test(name)).sort().reverse();
  for (const runId of candidates) {
    const file = path.join(runsRoot, runId, 'state.json');
    if (!fs.existsSync(file)) continue;
    const state = readJson(file);
    if (!['complete', 'nothing-to-release', 'dry-run-complete'].includes(state.status)) return state;
  }
  return null;
}

function openRun(ctx) {
  const { options, paths } = ctx;
  let state;
  if (options.resume) {
    state = latestUnfinishedRun(paths.runsRoot);
    if (!state) throw new Error(`No unfinished release run under ${paths.runsRoot} to resume`);
    // Flags given now (e.g. --yes, --force) refine the stored ones; the rest are kept.
    for (const key of options.explicit) state.options[key] = options[key];
    state.resumedAt = [...(state.resumedAt || []), new Date().toISOString()];
  } else {
    const runId = stamp();
    state = { runId, startedAt: new Date().toISOString(), status: 'running', options: { ...options, explicit: undefined }, stages: {} };
  }
  state.status = 'running';
  const runDir = path.join(paths.runsRoot, state.runId);
  const outDir = path.join(paths.outRoot, state.runId);
  fs.mkdirSync(runDir, { recursive: true });
  fs.mkdirSync(outDir, { recursive: true });
  ctx.state = state;
  ctx.opts = state.options;
  ctx.runDir = runDir;
  ctx.outDir = outDir;
  ctx.songDir = path.join(outDir, 'song');
  ctx.auralDir = path.join(outDir, 'aural');
  ctx.pwaDir = path.join(outDir, 'pwa');
  ctx.save = () => writeJson(path.join(runDir, 'state.json'), state);
  ctx.result = (name) => state.stages[name]?.result || {};
  ctx.childEnv = (extra = {}) => ({ ...process.env, ACQUIRING_DATA: paths.dataRoot, ACQUIRING_ANDROID_DIR: ctx.songDir, ...extra });
  ctx.gh = makeGitHub({ repo: ctx.config.repo, logFile: path.join(runDir, 'github.log') });
  ctx.save();
  return state;
}

// ------------------------------------------------------------------ stages

async function stagePreflight(ctx, log, logFile) {
  const major = Number(process.versions.node.split('.')[0]);
  if (major < 24) throw new Error(`Node 24+ is required (node:sqlite); found ${process.version}`);
  const python = (await runLogged(ctx.config.python, ['--version'], { capture: true, logFile })).stdout.trim();
  const freeGb = {};
  for (const dir of [ctx.paths.outRoot, ctx.paths.dataRoot]) {
    const stats = fs.statfsSync(dir);
    freeGb[dir] = Math.floor((stats.bavail * stats.bsize) / 1024 ** 3);
    if (freeGb[dir] < ctx.config.minFreeGb) throw new Error(`Only ${freeGb[dir]} GB free on ${dir}; need ${ctx.config.minFreeGb} GB`);
  }
  for (const file of ['hooktheory_catalog.db']) {
    if (!fs.existsSync(path.join(ctx.paths.catalogDir, file))) throw new Error(`Research catalog missing: ${path.join(ctx.paths.catalogDir, file)} (run Release-Catalog.ps1 -Setup)`);
  }
  let ghUser = null;
  let ssid = null;
  if (!ctx.opts.dryRun) {
    if (!ctx.opts.skipSync && !ctx.config.hooktheoryAuthorized) {
      throw new Error('release.config.json must set "hooktheoryAuthorized": true before a live sync (or pass -SkipSync)');
    }
    ghUser = await ctx.gh.authCheck().catch((error) => {
      throw new Error(`gh cannot reach GitHub as an authenticated user (${error.message}). Put a token in release.secrets.json (see docs/catalog-release.md).`);
    });
    ssid = await currentSsid(logFile);
    if (ssid && ctx.config.blockedSsids.some((blocked) => blocked.toLowerCase() === ssid.toLowerCase())) {
      throw new Error(`Connected to "${ssid}", which is on blockedSsids; a release uploads ~1 GB. Switch networks and re-run with -Resume.`);
    }
  }
  log(`node ${process.version}, ${python}, gh user ${ghUser || '(dry run: not checked)'}, ssid ${ssid || '(none)'}`);
  // The Aural build peaks above 5 GB of private memory; without that much free RAM it pages for hours.
  const freeRamGb = Math.floor(os.freemem() / 1024 ** 3);
  if (freeRamGb < ctx.config.aural.minFreeRamGb) {
    log(`WARNING: only ${freeRamGb} GB of RAM free; the Aural build wants ${ctx.config.aural.minFreeRamGb} GB and will be very slow. Close other programs, or run on machine1.`);
  }
  return { node: process.version, python, ghUser, ssid, freeGb, freeRamGb, dataRoot: ctx.paths.dataRoot };
}

async function currentSsid(logFile) {
  if (process.platform !== 'win32') return null;
  const { stdout } = await runLogged('netsh', ['wlan', 'show', 'interfaces'], { capture: true, allowFailure: true, quiet: true, logFile });
  const match = stdout.match(/^\s*SSID\s*:\s*(.+)$/m);
  return match ? match[1].trim() : null;
}

async function stageBackup(ctx, log) {
  const Database = require('better-sqlite3');
  const source = path.join(ctx.paths.catalogDir, 'hooktheory_catalog.db');
  const backups = path.join(ctx.paths.catalogDir, 'backups');
  fs.mkdirSync(backups, { recursive: true });
  const destination = path.join(backups, `pre_release_${ctx.state.runId}.db`);
  const db = new Database(source, { readonly: true, fileMustExist: true });
  try { await db.backup(destination); } finally { db.close(); }
  const existing = fs.readdirSync(backups).filter((name) => /^pre_release_\d{8}-\d{6}\.db$/.test(name)).sort();
  const pruned = existing.slice(0, Math.max(0, existing.length - ctx.config.keepResearchBackups));
  for (const name of pruned) fs.rmSync(path.join(backups, name), { force: true });
  log(`Backed up research catalog to ${destination} (${formatMb(fs.statSync(destination).size)}); pruned ${pruned.length}`);
  return { destination, pruned };
}

async function stageSync(ctx, log, logFile) {
  const { stdout } = await runLogged(process.execPath, ['cli/sync-catalog.js'], {
    cwd: CATALOG_MODULE, env: ctx.childEnv({ HOOKTHEORY_CATALOG_AUTHORIZED: '1' }), logFile, capture: true,
  });
  if (/already running/.test(stdout)) throw new Error('Another catalog sync holds the lock; wait for it to finish, then re-run with -Resume');
  log('Sync complete');
  return { ok: true };
}

async function stageExport(ctx, log, logFile) {
  fs.rmSync(ctx.songDir, { recursive: true, force: true });
  fs.mkdirSync(ctx.songDir, { recursive: true });
  await runLogged(process.execPath, ['scripts/drop-dead-rows-and-rebuild.js'], { cwd: CATALOG_MODULE, env: ctx.childEnv(), logFile });
  const dbPath = path.join(ctx.songDir, 'catalog.db');
  const gzPath = `${dbPath}.gz`;
  for (const file of [dbPath, gzPath]) if (!fs.existsSync(file)) throw new Error(`Export did not produce ${file}`);
  log(`Exported ${formatMb(fs.statSync(dbPath).size)} / ${formatMb(fs.statSync(gzPath).size)} gz`);
  return { dbPath, gzPath };
}

/** The catalog currently on the channel, cached locally by snapshot. */
async function loadPublished(ctx, log) {
  const { repo, channelTag } = ctx.config;
  const cache = ctx.paths.publishedCache;
  fs.mkdirSync(cache, { recursive: true });
  const manifest = await fetchJson(releaseAssetUrl(repo, channelTag, CATALOG_MANIFEST_NAME), { optional: true });
  if (manifest && validateCatalogManifest(manifest.value).length === 0) {
    const { snapshotId, downloadUrl } = manifest.value;
    const cached = path.join(cache, `catalog-${snapshotId}.db`);
    if (!fs.existsSync(cached)) {
      log(`Downloading published catalog ${snapshotId.slice(0, 12)} for comparison`);
      const gz = path.join(cache, 'download.db.gz');
      const { gunzipped } = await downloadFile(downloadUrl, gz, { gunzipTo: `${cached}.part-db` });
      fs.rmSync(gz, { force: true });
      if (gunzipped.sha256 !== snapshotId) throw new Error('Published catalog does not match its own manifest');
      fs.renameSync(`${cached}.part-db`, cached);
    }
    return { snapshotId, dbPath: cached, manifest: manifest.value };
  }
  // Before the first manifest-based release only catalog.db.gz exists on the channel.
  log('No catalog-manifest.json on the channel yet; downloading catalog.db.gz for comparison');
  const gz = path.join(cache, 'channel-catalog.db.gz');
  const temporary = path.join(cache, 'channel-catalog.db');
  const { gunzipped } = await downloadFile(releaseAssetUrl(repo, channelTag, 'catalog.db.gz'), gz, { gunzipTo: temporary });
  fs.rmSync(gz, { force: true });
  const cached = path.join(cache, `catalog-${gunzipped.sha256}.db`);
  fs.renameSync(temporary, cached);
  return { snapshotId: gunzipped.sha256, dbPath: cached, manifest: null };
}

function prunePublishedCache(cache, keep) {
  const files = fs.readdirSync(cache).filter((name) => /^catalog-[0-9a-f]{64}\.db$/.test(name))
    .map((name) => ({ name, time: fs.statSync(path.join(cache, name)).mtimeMs }))
    .sort((a, b) => b.time - a.time);
  for (const { name } of files.filter((file) => !keep.includes(file.name)).slice(1)) fs.rmSync(path.join(cache, name), { force: true });
}

async function stageValidate(ctx, log, logFile) {
  const { dbPath } = ctx.result('export');
  await runLogged(process.execPath, [path.join(REPO_ROOT, 'tooling', 'scripts', 'validateCatalogContract.mjs'), dbPath], { cwd: REPO_ROOT, logFile });
  const published = await loadPublished(ctx, log);
  const nextSnapshotId = sha256File(dbPath);
  const diff = diffSlugs(readSlugs(published.dbPath), readSlugs(dbPath));
  const decision = decideRelease({
    diff, previousSnapshotId: published.snapshotId, nextSnapshotId,
    force: ctx.opts.force, allowShrink: ctx.opts.allowShrink, maxShrinkFraction: ctx.config.maxShrinkFraction,
  });
  writeJson(path.join(ctx.runDir, 'diff.json'), { previousSnapshotId: published.snapshotId, nextSnapshotId, ...diff });
  prunePublishedCache(ctx.paths.publishedCache, [path.basename(published.dbPath)]);
  log(`Songs ${diff.previousCount} -> ${diff.nextCount} (+${diff.added.length} / -${diff.removed.length}); decision: ${decision.action} (${decision.reason})`);
  if (decision.action === 'refuse') throw new Error(`Refusing to release: ${decision.reason}`);
  return {
    decision, previousSnapshotId: published.snapshotId, nextSnapshotId,
    previousCount: diff.previousCount, nextCount: diff.nextCount,
    added: diff.added.length, removed: diff.removed.length, addedSample: diff.added.slice(0, 15), removedSample: diff.removed.slice(0, 15),
  };
}

async function stageManifest(ctx, log) {
  const { dbPath, gzPath } = ctx.result('export');
  const manifest = buildCatalogManifest({ dbPath, gzPath, repo: ctx.config.repo });
  const file = writeCatalogManifest(manifest, ctx.songDir);
  log(`Manifest ${manifest.releaseTag}: ${manifest.songCount} songs`);
  return { file, releaseTag: manifest.releaseTag, snapshotId: manifest.snapshotId, songCount: manifest.songCount, compressedByteSize: manifest.files[0].compressedByteSize };
}

async function resolvePopularity(ctx, log, channelAural) {
  if (ctx.config.aural.popularityDb) return resolveData(ctx, ctx.config.aural.popularityDb);
  const entry = channelAural?.value?.files?.find((file) => file.name === 'aural-popularity.db');
  if (!entry) throw new Error('No popularity overlay on the channel; set aural.popularityDb in release.config.json');
  const cached = path.join(ctx.paths.publishedCache, `aural-popularity-${entry.checksum.slice(0, 12)}.db`);
  if (fs.existsSync(cached) && sha256File(cached) === entry.checksum) return cached;
  log('Downloading the published popularity overlay (it is reused unchanged)');
  const gz = path.join(ctx.paths.publishedCache, 'aural-popularity.db.gz');
  const { gunzipped } = await downloadFile(entry.url, gz, { gunzipTo: cached });
  fs.rmSync(gz, { force: true });
  if (gunzipped.sha256 !== entry.checksum) throw new Error('Published popularity overlay does not match its manifest');
  return cached;
}

async function stageAural(ctx, log, logFile) {
  const aural = ctx.config.aural;
  // The Aural tools read song identity from the research catalog, as the published bundles did.
  const songDb = path.join(ctx.paths.catalogDir, 'hooktheory_catalog.db');
  const normalizedFile = resolveData(ctx, aural.normalizedFile);
  const corpusDir = resolveData(ctx, aural.corpusDir);
  const catalogDir = resolveData(ctx, aural.catalogDir);
  const heap = `--max-old-space-size=${aural.heapMb}`;
  const env = ctx.childEnv();

  log('Aural 1/4: normalize + analysis snapshot (build.mjs)');
  const build = lastJsonLine((await runLogged(process.execPath, [heap, path.join(REPO_ROOT, 'tooling', 'aural-corpus', 'build.mjs'),
    '--catalog', songDb, '--normalized-file', normalizedFile, '--output', corpusDir], { cwd: REPO_ROOT, env, logFile, capture: true })).stdout);

  log('Aural 2/4: example-song catalog (catalog-export.mjs)');
  const exported = lastJsonLine((await runLogged(process.execPath, [heap, path.join(REPO_ROOT, 'tooling', 'aural-corpus', 'catalog-export.mjs'),
    normalizedFile, songDb, catalogDir], { cwd: REPO_ROOT, env, logFile, capture: true })).stdout);
  const snapshotId = exported.snapshotId;
  const short = snapshotId.slice(0, 12);
  const catalogManifest = path.join(catalogDir, `${snapshotId}.db.json`);

  log('Aural 3/4: matching evidence (catalog-evidence.mjs)');
  fs.mkdirSync(ctx.auralDir, { recursive: true });
  const evidence = path.join(ctx.auralDir, `aural-evidence-${short}.db`);
  fs.rmSync(evidence, { force: true });
  await runLogged(process.execPath, [path.join(REPO_ROOT, 'tooling', 'aural-corpus', 'catalog-evidence.mjs'),
    path.join(build.destination, 'analysis.db'), path.join(catalogDir, `${snapshotId}.db`), evidence], { cwd: REPO_ROOT, env, logFile });

  const channelAural = await fetchJson(releaseAssetUrl(ctx.config.repo, ctx.config.channelTag, AURAL_MANIFEST_CHANNEL), { optional: true });
  const popularity = await resolvePopularity(ctx, log, channelAural);
  recordAuralHistory(ctx, { analysisDir: build.destination, analysisReused: Boolean(build.reusedSnapshot), catalogDb: path.join(catalogDir, `${snapshotId}.db`), catalogReused: Boolean(exported.reused) });

  if (channelAural?.value?.snapshotId === snapshotId) {
    log(`Aural snapshot ${short} is already published; nothing to deliver`);
    return { unchanged: true, snapshotId };
  }

  log('Aural 4/4: compressed delivery (prepare-delivery.mjs)');
  const tag = `aural-catalog-v3-${short}`;
  const deliveryDir = path.join(ctx.auralDir, 'delivery');
  fs.rmSync(deliveryDir, { recursive: true, force: true });
  const { prepareDelivery, verifyDelivery } = await import(pathToFileURL(path.join(REPO_ROOT, 'tooling', 'aural-corpus', 'prepare-delivery.mjs')).href);
  const bundle = await prepareDelivery({ manifest: catalogManifest, popularity, evidence, output: deliveryDir, tag });
  await verifyDelivery(deliveryDir);
  fs.copyFileSync(path.join(deliveryDir, AURAL_MANIFEST_RELEASE), path.join(deliveryDir, AURAL_MANIFEST_CHANNEL));
  const compressed = bundle.files.reduce((sum, file) => sum + file.compressedByteSize, 0);
  log(`Aural delivery ${tag}: ${formatMb(compressed)} compressed`);
  return { unchanged: false, snapshotId, tag, deliveryDir, compressedByteSize: compressed, files: bundle.files.map((file) => `${file.name}.gz`) };
}

function recordAuralHistory(ctx, entry) {
  const file = path.join(ctx.paths.releaseData, 'aural-history.json');
  const history = fs.existsSync(file) ? readJson(file) : [];
  history.push({ runId: ctx.state.runId, at: new Date().toISOString(), ...entry });
  writeJson(file, history);
}

function fill(template, values) {
  return template.map((part) => part.replace(/\{(\w+)\}/g, (_, key) => (key in values ? values[key] : `{${key}}`)));
}

async function stagePwa(ctx, log, logFile) {
  const packager = path.join(REPO_ROOT, 'pwa', 'scripts', 'catalog', 'package_catalog.py');
  const jobs = [{ kind: 'songs', manifest: ctx.result('manifest').file, snapshot: ctx.result('manifest').snapshotId }];
  const aural = ctx.result('aural');
  if (!aural.unchanged && aural.deliveryDir) jobs.push({ kind: 'aural', manifest: path.join(aural.deliveryDir, AURAL_MANIFEST_CHANNEL), snapshot: aural.snapshotId });
  const packages = [];
  for (const job of jobs) {
    const output = path.join(ctx.pwaDir, `${job.kind}-${job.snapshot.slice(0, 12)}`);
    const result = lastJsonLine((await runLogged(ctx.config.python, [packager, '--source-manifest', job.manifest, '--output', output, '--kind', job.kind],
      { cwd: REPO_ROOT, logFile, capture: true })).stdout);
    if (!result.complete) throw new Error(`PWA packaging for ${job.kind} did not complete`);
    const manifestFile = path.join(output, 'manifest.json');
    if (sha256File(manifestFile) !== result.manifestChecksum) throw new Error(`PWA ${job.kind} manifest checksum mismatch`);
    packages.push({ kind: job.kind, snapshot: job.snapshot, dir: output, manifestChecksum: result.manifestChecksum, chunks: result.chunks });
    log(`PWA ${job.kind}: ${result.chunks} chunks, manifest ${result.manifestChecksum.slice(0, 12)}`);
  }
  const host = ctx.config.pwa.host;
  if (!host?.baseUrl) log('PWA host not configured (release.config.json pwa.host); chunks are built but will not be uploaded');
  return { packages, hostConfigured: Boolean(host?.baseUrl) };
}

function summarize(ctx) {
  const v = ctx.result('validate');
  const m = ctx.result('manifest');
  const a = ctx.result('aural');
  const p = ctx.result('pwa');
  return [
    `Run ${ctx.state.runId}${ctx.opts.dryRun ? ' (dry run)' : ''}`,
    `Songs: ${v.previousCount} -> ${v.nextCount} (+${v.added} / -${v.removed}) — ${v.decision?.reason || ''}`,
    v.addedSample?.length ? `  added e.g.: ${v.addedSample.slice(0, 8).join(', ')}` : null,
    v.removedSample?.length ? `  removed e.g.: ${v.removedSample.slice(0, 8).join(', ')}` : null,
    `Song release: ${m.releaseTag} (${formatMb(m.compressedByteSize || 0)})`,
    a.unchanged ? `Aural: unchanged (${a.snapshotId?.slice(0, 12)})` : `Aural release: ${a.tag} (${formatMb(a.compressedByteSize || 0)})`,
    `PWA: ${(p.packages || []).map((pkg) => `${pkg.kind} ${pkg.chunks} chunks`).join(', ') || 'none'}${p.hostConfigured ? '' : ' (no host configured: not uploaded)'}`,
    `Channel: ${ctx.config.repo}@${ctx.config.channelTag}`,
  ].filter(Boolean).join('\n');
}

async function stageConfirm(ctx, log) {
  const summary = summarize(ctx);
  fs.writeFileSync(path.join(ctx.runDir, 'SUMMARY.txt'), summary + '\n');
  console.log(`\n${summary}\n`);
  if (ctx.opts.dryRun) {
    log(`Dry run complete. Artifacts: ${ctx.outDir}`);
    ctx.stop = 'dry-run-complete';
    return { dryRun: true };
  }
  if (!ctx.opts.yes) {
    if (!process.stdin.isTTY) throw new Error('Confirmation needed: re-run with -Resume -Yes to publish');
    const prompt = readline.createInterface({ input: process.stdin, output: process.stdout });
    const answer = (await prompt.question('Publish this release to GitHub? [y/N] ')).trim().toLowerCase();
    prompt.close();
    if (answer !== 'y' && answer !== 'yes') throw new Error('Not confirmed; nothing was published. Re-run with -Resume to be asked again.');
  }
  return { confirmedAt: new Date().toISOString() };
}

async function publishFixed(ctx, log, { tag, title, notes, files }) {
  const existing = await ctx.gh.findRelease(tag);
  if (existing && !existing.draft) {
    log(`${tag} already published (resumed run); verifying its assets`);
    await ctx.gh.verifyAssets(tag, files, { scratchDir: ctx.runDir });
    return;
  }
  const notesFile = path.join(ctx.runDir, `${tag}.notes.md`);
  fs.writeFileSync(notesFile, notes);
  log(`Uploading draft ${tag}`);
  await ctx.gh.draftWithAssets({ tag, title, notesFile, files });
  await ctx.gh.verifyAssets(tag, files, { scratchDir: ctx.runDir });
  await ctx.gh.publishDraft(tag);
  log(`Published ${tag}`);
}

async function stagePublish(ctx, log, logFile) {
  const { repo, channelTag } = ctx.config;
  const exported = ctx.result('export');
  const manifest = ctx.result('manifest');
  const validate = ctx.result('validate');
  const aural = ctx.result('aural');
  const day = new Date().toISOString().slice(0, 10);

  await publishFixed(ctx, log, {
    tag: manifest.releaseTag,
    title: `Song catalog ${day} · ${manifest.songCount.toLocaleString('en-US')} songs`,
    notes: `Song catalog snapshot \`${manifest.snapshotId}\`.\n\n+${validate.added} / -${validate.removed} songs versus \`${validate.previousSnapshotId}\`.\n\nPublished by tooling/release/release-catalog.mjs; clients read it through \`${channelTag}/${CATALOG_MANIFEST_NAME}\`.\n`,
    files: [exported.gzPath, manifest.file],
  });
  if (!aural.unchanged) {
    await publishFixed(ctx, log, {
      tag: aural.tag,
      title: `Aural example catalog v3 ${aural.snapshotId.slice(0, 12)}`,
      notes: `Aural catalog snapshot \`${aural.snapshotId}\`, built from song catalog \`${manifest.snapshotId}\`.\n`,
      files: [...aural.files.map((name) => path.join(aural.deliveryDir, name)), path.join(aural.deliveryDir, AURAL_MANIFEST_RELEASE)],
    });
  }

  // Advance the channel: the catalog first, then its manifest, then the Aural
  // manifest (Android checks Aural only after a catalog install).
  log(`Advancing ${channelTag}`);
  await ctx.gh.uploadClobber(channelTag, [exported.gzPath]);
  await ctx.gh.uploadClobber(channelTag, [manifest.file]);
  if (!aural.unchanged) await ctx.gh.uploadClobber(channelTag, [path.join(aural.deliveryDir, AURAL_MANIFEST_CHANNEL)]);

  const pwa = await publishPwa(ctx, log, logFile);
  return { songTag: manifest.releaseTag, auralTag: aural.unchanged ? null : aural.tag, pwa, repo };
}

async function publishPwa(ctx, log, logFile) {
  const host = ctx.config.pwa.host;
  const packages = ctx.result('pwa').packages || [];
  if (!host?.baseUrl || !host.uploadCommand) return { uploaded: false };
  const sourcesFile = path.join(ctx.paths.releaseData, 'pwa-sources.json');
  const current = fs.existsSync(sourcesFile) ? readJson(sourcesFile) : { schemaVersion: 'acquiring-pwa-catalog-sources-1', catalogs: [] };
  for (const pkg of packages) {
    const [command, ...args] = fill(host.uploadCommand, { dir: pkg.dir, kind: pkg.kind, snapshot: pkg.snapshot });
    log(`Uploading PWA ${pkg.kind} chunks`);
    await runLogged(command, args, { cwd: REPO_ROOT, logFile });
    const base = host.baseUrl.replace(/\/$/, '');
    current.catalogs = current.catalogs.filter((entry) => entry.kind !== pkg.kind);
    current.catalogs.push({ kind: pkg.kind, manifestUrl: `${base}/${pkg.kind}/${pkg.snapshot}/manifest.json`, manifestSha256: pkg.manifestChecksum });
  }
  const outFile = path.join(ctx.pwaDir, 'catalog-sources.json');
  writeJson(outFile, current);
  if (host.sourcesUploadCommand) {
    const [command, ...args] = fill(host.sourcesUploadCommand, { file: outFile });
    await runLogged(command, args, { cwd: REPO_ROOT, logFile });
  }
  writeJson(sourcesFile, current);
  return { uploaded: true, sourcesFile: outFile };
}

async function verifyLive(ctx, log, { song = true, aural = true } = {}) {
  const { repo, channelTag } = ctx.config;
  const manifestStage = ctx.result('manifest');
  const auralStage = ctx.result('aural');
  for (let attempt = 1; ; attempt++) {
    try {
      const checks = [];
      if (song) {
        const local = fs.readFileSync(manifestStage.file);
        const live = await fetchBytes(releaseAssetUrl(repo, channelTag, CATALOG_MANIFEST_NAME));
        if (sha256Bytes(live) !== sha256Bytes(local)) throw new Error('channel catalog-manifest.json differs from the local one');
        const manifest = JSON.parse(local.toString('utf8'));
        const gz = await hashUrl(releaseAssetUrl(repo, channelTag, 'catalog.db.gz'));
        if (gz.sha256 !== manifest.files[0].compressedChecksum) throw new Error('channel catalog.db.gz differs from the manifest');
        const fixed = await hashUrl(manifest.downloadUrl);
        if (fixed.sha256 !== manifest.files[0].compressedChecksum) throw new Error('fixed-path catalog.db.gz differs from the manifest');
        checks.push(`song ${manifest.releaseTag} ok`);
      }
      if (aural && auralStage && !auralStage.unchanged && auralStage.deliveryDir) {
        const local = fs.readFileSync(path.join(auralStage.deliveryDir, AURAL_MANIFEST_CHANNEL));
        const live = await fetchBytes(releaseAssetUrl(repo, channelTag, AURAL_MANIFEST_CHANNEL));
        if (sha256Bytes(live) !== sha256Bytes(local)) throw new Error('channel Aural manifest differs from the local one');
        for (const file of JSON.parse(local.toString('utf8')).files) {
          const response = await fetch(file.url, { method: 'HEAD', redirect: 'follow' });
          if (!response.ok || Number(response.headers.get('content-length')) !== file.compressedByteSize) throw new Error(`${file.name}.gz is not served at the expected size`);
        }
        checks.push(`aural ${auralStage.tag} ok`);
      }
      log(`Live check: ${checks.join('; ') || 'nothing to check'}`);
      return { checks };
    } catch (error) {
      if (attempt >= 6) throw error;
      log(`Live check attempt ${attempt} failed (${error.message}); GitHub may still be propagating, retrying in 20 s`);
      await sleep(20_000);
    }
  }
}

async function stageReport(ctx, log, logFile) {
  const lines = [
    `# Catalog release ${ctx.state.runId}`,
    '',
    `Status: ${ctx.stop || 'complete'}`,
    '',
    '```',
    summarize(ctx),
    '```',
    '',
    `Logs and state: ${ctx.runDir}`,
    `Artifacts: ${ctx.outDir}`,
  ];
  const report = path.join(ctx.runDir, 'RELEASE.md');
  fs.writeFileSync(report, lines.join('\n') + '\n');
  pruneOutRuns(ctx);
  pruneAuralHistory(ctx, log);
  const v = ctx.result('validate');
  const message = ctx.stop === 'nothing-to-release'
    ? `Catalog release ${ctx.state.runId}: nothing to release (${v.decision?.reason})`
    : `Catalog release ${ctx.state.runId} published: +${v.added}/-${v.removed} songs, ${ctx.result('manifest').releaseTag}`;
  await alert(ctx, message, logFile);
  log(`Report: ${report}`);
  return { report };
}

function pruneOutRuns(ctx) {
  if (!fs.existsSync(ctx.paths.outRoot)) return;
  const runs = fs.readdirSync(ctx.paths.outRoot).filter((name) => /^\d{8}-\d{6}$/.test(name) && name !== ctx.state.runId).sort();
  for (const name of runs.slice(0, Math.max(0, runs.length - (ctx.config.keepOutRuns - 1)))) {
    fs.rmSync(path.join(ctx.paths.outRoot, name), { recursive: true, force: true });
  }
}

/** Delete Aural build products this tool created, except the two most recent. Never touches anything it did not create. */
function pruneAuralHistory(ctx, log) {
  const file = path.join(ctx.paths.releaseData, 'aural-history.json');
  if (!fs.existsSync(file)) return;
  const history = readJson(file);
  const created = [];
  for (const entry of history) {
    if (!entry.analysisReused) created.push(entry.analysisDir);
    if (!entry.catalogReused) created.push(entry.catalogDb, `${entry.catalogDb}.json`);
  }
  const recent = history.slice(-2).flatMap((entry) => [entry.analysisDir, entry.catalogDb, `${entry.catalogDb}.json`]);
  const inside = (target) => path.resolve(target).toLowerCase().startsWith(path.resolve(ctx.paths.dataRoot).toLowerCase() + path.sep);
  for (const target of new Set(created)) {
    if (!target || recent.includes(target) || !inside(target) || !fs.existsSync(target)) continue;
    fs.rmSync(target, { recursive: true, force: true });
    log(`Pruned old Aural build product ${target}`);
  }
}

async function alert(ctx, message, logFile) {
  const script = ctx.config.alertScript;
  if (!script || process.platform !== 'win32' || !fs.existsSync(script)) return;
  await runLogged('powershell', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', script, '-Message', message], { logFile, allowFailure: true });
}

export const STAGES = {
  preflight: stagePreflight,
  backup: stageBackup,
  sync: stageSync,
  export: stageExport,
  validate: stageValidate,
  manifest: stageManifest,
  aural: stageAural,
  pwa: stagePwa,
  confirm: stageConfirm,
  publish: stagePublish,
  'verify-live': (ctx, log) => verifyLive(ctx, log),
  report: stageReport,
};

function skipReason(ctx, name) {
  if (ctx.opts.dryRun && (name === 'backup' || name === 'sync')) return 'dry run';
  if (ctx.opts.skipSync && name === 'sync') return '--skip-sync';
  return null;
}

export async function runStages(ctx, stages = STAGES) {
  const { state } = ctx;
  for (const name of STAGE_NAMES) {
    const record = (state.stages[name] ||= { status: 'pending' });
    if (record.status === 'done' || record.status === 'skipped') continue;
    if (ctx.stop && name !== 'report') { record.status = 'skipped'; record.reason = ctx.stop; ctx.save(); continue; }
    if (ctx.stop === 'dry-run-complete' && name === 'report') { record.status = 'skipped'; record.reason = ctx.stop; ctx.save(); continue; }
    const reason = skipReason(ctx, name);
    if (reason) { record.status = 'skipped'; record.reason = reason; ctx.save(); continue; }
    const logFile = path.join(ctx.runDir, `${name}.log`);
    const log = makeLogger(logFile);
    record.status = 'running';
    record.startedAt = new Date().toISOString();
    ctx.save();
    log(`=== ${name} ===`);
    try {
      record.result = (await stages[name](ctx, log, logFile)) || {};
      record.status = 'done';
      record.finishedAt = new Date().toISOString();
    } catch (error) {
      record.status = 'failed';
      record.error = error.message;
      state.status = 'failed';
      ctx.save();
      throw error;
    }
    if (name === 'validate' && record.result.decision?.action === 'nothing') ctx.stop = 'nothing-to-release';
    ctx.save();
  }
  state.status = ctx.stop || 'complete';
  state.finishedAt = new Date().toISOString();
  ctx.save();
  return state.status;
}

async function rollback(ctx) {
  const { repo, channelTag } = ctx.config;
  const tag = ctx.options.rollback;
  const runDir = path.join(ctx.paths.runsRoot, `rollback-${stamp()}`);
  const log = makeLogger(path.join(runDir, 'rollback.log'));
  const gh = makeGitHub({ repo, logFile: path.join(runDir, 'github.log') });
  const release = await gh.findRelease(tag);
  if (!release || release.draft) throw new Error(`${tag} is not a published release`);
  if (tag.startsWith('catalog-')) {
    const manifestFile = await gh.download(tag, CATALOG_MANIFEST_NAME, runDir);
    const gzFile = await gh.download(tag, 'catalog.db.gz', runDir);
    const manifest = readJson(manifestFile);
    const problems = validateCatalogManifest(manifest);
    if (problems.length) throw new Error(`${tag} manifest is invalid: ${problems.join(', ')}`);
    if (sha256File(gzFile) !== manifest.files[0].compressedChecksum) throw new Error(`${tag} catalog.db.gz does not match its manifest`);
    log(`Rolling ${channelTag} back to ${tag} (${manifest.songCount} songs)`);
    await gh.uploadClobber(channelTag, [gzFile]);
    await gh.uploadClobber(channelTag, [manifestFile]);
    await verifyLive({ config: ctx.config, result: (name) => (name === 'manifest' ? { file: manifestFile } : {}) }, log, { aural: false });
  } else if (tag.startsWith('aural-catalog-v3-')) {
    const bundle = await gh.download(tag, AURAL_MANIFEST_RELEASE, runDir);
    const channelFile = path.join(runDir, AURAL_MANIFEST_CHANNEL);
    fs.copyFileSync(bundle, channelFile);
    log(`Rolling ${channelTag} Aural manifest back to ${tag}`);
    await gh.uploadClobber(channelTag, [channelFile]);
    const live = await fetchBytes(releaseAssetUrl(repo, channelTag, AURAL_MANIFEST_CHANNEL));
    if (sha256Bytes(live) !== sha256File(channelFile)) throw new Error('Channel Aural manifest did not update');
  } else {
    throw new Error('Rollback tags start with catalog- or aural-catalog-v3-');
  }
  log('Rollback complete');
}

async function main() {
  const options = parseArgs(process.argv.slice(2));
  const ctx = createContext(options);
  fs.mkdirSync(ctx.paths.releaseData, { recursive: true });
  fs.mkdirSync(ctx.paths.outRoot, { recursive: true });
  const { acquireLock, releaseLock } = require(path.join(CATALOG_MODULE, 'lib', 'runGuard.js'));
  const lockFile = path.join(ctx.paths.releaseData, '.release_lock');
  const lock = acquireLock(lockFile, { label: 'release-catalog' });
  if (!lock.acquired) throw new Error(`Another release is running (pid ${lock.holder?.pid}, started ${lock.holder?.startedAt})`);
  try {
    if (options.rollback) { await rollback(ctx); return; }
    openRun(ctx);
    console.log(`Release run ${ctx.state.runId} — data ${ctx.paths.dataRoot}, output ${ctx.outDir}, host ${os.hostname()}`);
    const status = await runStages(ctx);
    console.log(`\nRelease run ${ctx.state.runId}: ${status}`);
  } finally {
    releaseLock(lockFile);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  main().catch((error) => {
    console.error(`\nRelease stopped: ${error.message}`);
    console.error('Fix the cause, then re-run with -Resume to continue from the failed stage.');
    process.exitCode = 1;
  });
}

export { gunzipFile, summarize, verifyLive, createContext, openRun };
