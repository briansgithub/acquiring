/** Small shared helpers for the catalog release: hashing, logged child processes, downloads. */
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { pipeline } from 'node:stream/promises';
import { Readable, Transform } from 'node:stream';
import { createGunzip } from 'node:zlib';

export function sha256File(file) {
  const digest = createHash('sha256');
  const fd = fs.openSync(file, 'r');
  try {
    const buffer = Buffer.allocUnsafe(4 * 1024 * 1024);
    let read;
    while ((read = fs.readSync(fd, buffer, 0, buffer.length, null)) > 0) digest.update(buffer.subarray(0, read));
  } finally { fs.closeSync(fd); }
  return digest.digest('hex');
}

export const sha256Bytes = (bytes) => createHash('sha256').update(bytes).digest('hex');

export function writeJson(file, value) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const temporary = `${file}.${process.pid}.tmp`;
  fs.writeFileSync(temporary, JSON.stringify(value, null, 2) + '\n');
  fs.renameSync(temporary, file);
}

export const readJson = (file) => JSON.parse(fs.readFileSync(file, 'utf8'));

export function stamp(date = new Date()) {
  return date.toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);
}

export function makeLogger(logFile) {
  fs.mkdirSync(path.dirname(logFile), { recursive: true });
  return (message) => {
    const line = `[${new Date().toISOString()}] ${message}`;
    console.log(line);
    fs.appendFileSync(logFile, line + '\n');
  };
}

/**
 * Run a command, mirroring its output to the console and to logFile.
 * Resolves with { code, stdout } (stdout kept only when capture is set);
 * rejects with a readable error on non-zero exit unless allowFailure is set.
 */
export function runLogged(command, args, { cwd, env, logFile, capture = false, allowFailure = false, stdin, quiet = false } = {}) {
  return new Promise((resolve, reject) => {
    if (logFile) {
      fs.mkdirSync(path.dirname(logFile), { recursive: true });
      fs.appendFileSync(logFile, `\n$ ${command} ${args.join(' ')}\n`);
    }
    const child = spawn(command, args, { cwd, env: env || process.env, windowsHide: true, stdio: [stdin ? 'pipe' : 'ignore', 'pipe', 'pipe'] });
    if (stdin) { child.stdin.end(stdin); }
    const out = [];
    let outBytes = 0;
    const sink = logFile ? fs.createWriteStream(logFile, { flags: 'a' }) : null;
    child.stdout.on('data', (chunk) => {
      if (!quiet) { process.stdout.write(chunk); sink?.write(chunk); }
      if (capture) { out.push(chunk); outBytes += chunk.length; }
    });
    child.stderr.on('data', (chunk) => { process.stderr.write(chunk); sink?.write(chunk); });
    child.on('error', (error) => { sink?.end(); reject(error); });
    child.on('close', (code) => {
      sink?.end();
      const stdout = capture ? Buffer.concat(out, outBytes).toString('utf8') : '';
      if (code !== 0 && !allowFailure) {
        reject(new Error(`${path.basename(command)} ${args.slice(0, 3).join(' ')} exited with code ${code}`));
        return;
      }
      resolve({ code, stdout });
    });
  });
}

/** Last line of output that parses as a JSON object (the aural CLIs print their result that way). */
export function lastJsonLine(text) {
  const lines = text.trim().split(/\r?\n/).reverse();
  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed.startsWith('{')) continue;
    try { return JSON.parse(trimmed); } catch { /* keep looking */ }
  }
  throw new Error('No JSON result line in command output');
}

/** Fetch a URL (following redirects). Returns null on 404 when optional. */
export async function fetchBytes(url, { optional = false, fetcher = fetch } = {}) {
  const response = await fetcher(url, { redirect: 'follow', cache: 'no-store' });
  if (optional && response.status === 404) return null;
  if (!response.ok) throw new Error(`GET ${url} -> HTTP ${response.status}`);
  return Buffer.from(await response.arrayBuffer());
}

export async function fetchJson(url, options) {
  const bytes = await fetchBytes(url, options);
  return bytes == null ? null : { bytes, value: JSON.parse(bytes.toString('utf8')) };
}

/** Stream a URL to disk while hashing it; optionally gunzip into a second file. */
export async function downloadFile(url, destination, { gunzipTo, fetcher = fetch } = {}) {
  const response = await fetcher(url, { redirect: 'follow', cache: 'no-store' });
  if (!response.ok || !response.body) throw new Error(`GET ${url} -> HTTP ${response.status}`);
  fs.mkdirSync(path.dirname(destination), { recursive: true });
  const digest = createHash('sha256');
  let bytes = 0;
  const tap = new Transform({ transform(chunk, _encoding, done) { digest.update(chunk); bytes += chunk.length; done(null, chunk); } });
  const temporary = `${destination}.${process.pid}.part`;
  await pipeline(Readable.fromWeb(response.body), tap, fs.createWriteStream(temporary));
  fs.renameSync(temporary, destination);
  const result = { sha256: digest.digest('hex'), bytes };
  if (gunzipTo) result.gunzipped = await gunzipFile(destination, gunzipTo);
  return result;
}

export async function gunzipFile(source, destination) {
  const digest = createHash('sha256');
  let bytes = 0;
  const tap = new Transform({ transform(chunk, _encoding, done) { digest.update(chunk); bytes += chunk.length; done(null, chunk); } });
  const temporary = `${destination}.${process.pid}.part`;
  await pipeline(fs.createReadStream(source), createGunzip(), tap, fs.createWriteStream(temporary));
  fs.renameSync(temporary, destination);
  return { sha256: digest.digest('hex'), bytes };
}

/** Hash a remote file without keeping it. */
export async function hashUrl(url, { fetcher = fetch } = {}) {
  const response = await fetcher(url, { redirect: 'follow', cache: 'no-store' });
  if (!response.ok || !response.body) throw new Error(`GET ${url} -> HTTP ${response.status}`);
  const digest = createHash('sha256');
  let bytes = 0;
  for await (const chunk of Readable.fromWeb(response.body)) { digest.update(chunk); bytes += chunk.length; }
  return { sha256: digest.digest('hex'), bytes };
}

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export function formatMb(bytes) {
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}
