/**
 * GitHub release operations through the gh CLI (GH_TOKEN is honoured by gh).
 * `run(args, options)` is injectable so tests never touch GitHub.
 */
import fs from 'node:fs';
import path from 'node:path';
import { runLogged, sha256File } from './lib.mjs';

export function makeGitHub({ repo, run, logFile, gh = 'gh' }) {
  const exec = run || ((args, options = {}) => runLogged(gh, args, { logFile, capture: true, ...options }));
  const api = async (endpoint) => JSON.parse((await exec(['api', endpoint], { quiet: true })).stdout);

  /** Find a release by tag, drafts included (the tags endpoint hides drafts). */
  async function findRelease(tag) {
    for (let page = 1; page <= 5; page++) {
      const releases = await api(`repos/${repo}/releases?per_page=100&page=${page}`);
      const match = releases.find((release) => release.tag_name === tag);
      if (match) return match;
      if (releases.length < 100) return null;
    }
    return null;
  }

  /** Create a draft release (or reuse one left by an interrupted run) and upload files to it. */
  async function draftWithAssets({ tag, title, notesFile, files }) {
    const existing = await findRelease(tag);
    if (existing && !existing.draft) throw new Error(`Release ${tag} is already published; refusing to modify a fixed-path release`);
    if (!existing) {
      await exec(['release', 'create', tag, '--repo', repo, '--draft', '--latest=false', '--title', title, '--notes-file', notesFile, ...files]);
    } else {
      await exec(['release', 'upload', tag, '--repo', repo, '--clobber', ...files]);
    }
    return findRelease(tag);
  }

  /**
   * Check every uploaded asset against the local file. GitHub reports a
   * sha256 digest per asset; older assets without one are downloaded and hashed.
   */
  async function verifyAssets(tag, files, { scratchDir } = {}) {
    const release = await findRelease(tag);
    if (!release) throw new Error(`Release ${tag} not found`);
    const results = [];
    for (const file of files) {
      const name = path.basename(file);
      const asset = release.assets.find((entry) => entry.name === name);
      if (!asset) throw new Error(`${tag}: asset ${name} missing after upload`);
      const local = sha256File(file);
      let remote = typeof asset.digest === 'string' && asset.digest.startsWith('sha256:') ? asset.digest.slice(7) : null;
      if (!remote) {
        const target = path.join(scratchDir || path.dirname(file), `.verify-${name}`);
        await exec(['release', 'download', tag, '--repo', repo, '--pattern', name, '--output', target, '--clobber']);
        remote = sha256File(target);
        fs.rmSync(target, { force: true });
      }
      if (remote !== local || asset.size !== fs.statSync(file).size) {
        throw new Error(`${tag}: ${name} on GitHub does not match the local file (remote ${remote}, local ${local})`);
      }
      results.push({ name, sha256: local, size: asset.size });
    }
    return results;
  }

  async function publishDraft(tag) {
    await exec(['release', 'edit', tag, '--repo', repo, '--draft=false', '--latest=false']);
  }

  async function uploadClobber(tag, files) {
    await exec(['release', 'upload', tag, '--repo', repo, '--clobber', ...files]);
  }

  async function download(tag, pattern, directory) {
    fs.mkdirSync(directory, { recursive: true });
    await exec(['release', 'download', tag, '--repo', repo, '--pattern', pattern, '--dir', directory, '--clobber']);
    return path.join(directory, pattern);
  }

  async function authCheck() {
    const user = await api('user');
    return user.login;
  }

  return { findRelease, draftWithAssets, verifyAssets, publishDraft, uploadClobber, download, authCheck };
}
