// Runs the Worker's fetch handler in Node with GitHub's API mocked: node --test test/
import assert from 'node:assert/strict';
import { afterEach, beforeEach, test } from 'node:test';

import worker, { MAX_BODY } from '../src/index.js';

const env = { APP_KEY: 'k3y', GITHUB_TOKEN: 'ghp_test', GITHUB_REPO: 'me/repo' };
let calls;
let githubReply;
const realFetch = globalThis.fetch;

beforeEach(() => {
  calls = [];
  githubReply = () => new Response(JSON.stringify({ number: 7, html_url: 'https://github.com/me/repo/issues/7' }), { status: 201 });
  globalThis.fetch = async (url, init) => {
    calls.push({ url, init });
    return githubReply();
  };
});
afterEach(() => {
  globalThis.fetch = realFetch;
});

const report = (body, { key = 'k3y', method = 'POST', path = '/report' } = {}) =>
  new Request(`https://relay.example${path}`, {
    method,
    headers: { 'X-App-Key': key, 'Content-Type': 'application/json' },
    body: method === 'POST' ? (typeof body === 'string' ? body : JSON.stringify(body)) : undefined,
  });

test('creates the issue with the secret token and returns its number', async () => {
  const res = await worker.fetch(report({ title: 'Refresh fails', body: 'It crashed', labels: ['bug', 'admin'] }), env);
  assert.equal(res.status, 201);
  assert.deepEqual(await res.json(), { number: 7, url: 'https://github.com/me/repo/issues/7' });
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, 'https://api.github.com/repos/me/repo/issues');
  assert.equal(calls[0].init.headers.Authorization, 'Bearer ghp_test');
  assert.ok(calls[0].init.headers['User-Agent']);
  const sent = JSON.parse(calls[0].init.body);
  assert.equal(sent.title, 'Refresh fails');
  assert.match(sent.body, /^It crashed/);
  assert.deepEqual(sent.labels, ['bug']); // unknown labels are dropped
});

test('rejects a wrong or missing app key without calling GitHub', async () => {
  assert.equal((await worker.fetch(report({ body: 'x' }, { key: 'nope' }), env)).status, 401);
  assert.equal((await worker.fetch(report({ body: 'x' }, { key: '' }), env)).status, 401);
  assert.equal(calls.length, 0);
});

test('only POST /report is served', async () => {
  assert.equal((await worker.fetch(report(null, { method: 'GET' }), env)).status, 405);
  assert.equal((await worker.fetch(report({ body: 'x' }, { path: '/' }), env)).status, 404);
});

test('validates the report', async () => {
  assert.equal((await worker.fetch(report('{not json'), env)).status, 400);
  assert.equal((await worker.fetch(report({ title: 't', body: '   ' }), env)).status, 400);
  assert.equal((await worker.fetch(report({ body: 'x'.repeat(MAX_BODY + 1) }), env)).status, 413);
  assert.equal(calls.length, 0);
  // A missing title gets a default.
  await worker.fetch(report({ body: 'ok' }), env);
  assert.equal(JSON.parse(calls[0].init.body).title, 'Bug report');
});

test('GitHub errors become 502 without leaking details', async () => {
  githubReply = () => new Response('{"message":"Bad credentials"}', { status: 401 });
  const res = await worker.fetch(report({ body: 'x' }), env);
  assert.equal(res.status, 502);
  const { error } = await res.json();
  assert.match(error, /401/);
  assert.doesNotMatch(error, /credentials/);
});

test('honours the optional rate limiter', async () => {
  const limited = { ...env, LIMITER: { limit: async () => ({ success: false }) } };
  assert.equal((await worker.fetch(report({ body: 'x' }), limited)).status, 429);
  assert.equal(calls.length, 0);
});

test('refuses to run half-configured', async () => {
  assert.equal((await worker.fetch(report({ body: 'x' }), { APP_KEY: 'k3y' })).status, 500);
});
