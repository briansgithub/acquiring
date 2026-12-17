import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { renameWithRetry } from './common.mjs';

function failingRename(code, failures) {
  const original = fs.renameSync;
  let calls = 0;
  fs.renameSync = (...args) => {
    calls++;
    if (calls <= failures) throw Object.assign(new Error(`${code}: simulated lock`), { code });
    return original(...args);
  };
  return { calls: () => calls, restore: () => { fs.renameSync = original; } };
}

test('renameWithRetry waits out a transient Windows lock', () => {
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'aural-rename-test-'));
  const stub = failingRename('EPERM', 2);
  try {
    fs.mkdirSync(path.join(temp, '.build-x'));
    assert.equal(renameWithRetry(path.join(temp, '.build-x'), path.join(temp, 'x'), { delayMs: 1 }), 3);
    assert.ok(fs.existsSync(path.join(temp, 'x')));
  } finally {
    stub.restore();
    fs.rmSync(temp, { recursive: true, force: true });
  }
});

test('renameWithRetry gives up after its attempts and on non-transient errors', () => {
  const locked = failingRename('EBUSY', Infinity);
  try {
    assert.throws(() => renameWithRetry('a', 'b', { attempts: 3, delayMs: 1 }), { code: 'EBUSY' });
    assert.equal(locked.calls(), 3);
  } finally { locked.restore(); }
  const missing = failingRename('ENOENT', Infinity);
  try {
    assert.throws(() => renameWithRetry('a', 'b', { attempts: 3, delayMs: 1 }), { code: 'ENOENT' });
    assert.equal(missing.calls(), 1);
  } finally { missing.restore(); }
});
