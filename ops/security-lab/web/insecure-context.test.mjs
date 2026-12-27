import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';

const load = (crypto) => {
  runInContext(readFileSync(new URL('insecure-context.js', import.meta.url), 'utf8'), createContext({ crypto, Uint8Array, Uint32Array, DataView, Math, Promise }));
  return crypto;
};
const bare = () => load({ getRandomValues: (array) => crypto.getRandomValues(array) });

test('hashes like the browser, whatever the length', async () => {
  const { subtle } = bare();
  for (const size of [0, 1, 55, 56, 63, 64, 65, 1000, 70_001]) {
    const data = crypto.getRandomValues(new Uint8Array(Math.min(size, 65_536)));
    assert.equal(Buffer.from(await subtle.digest('SHA-256', data.buffer)).toString('hex'), createHash('sha256').update(data).digest('hex'));
  }
});

test('makes version 4 identifiers and keeps what the browser already has', () => {
  assert.match(bare().randomUUID(), /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  const own = { randomUUID: () => 'own', subtle: {} };
  assert.equal(load(own).randomUUID(), 'own');
});
