import assert from 'node:assert/strict';
import { register } from 'node:module';
import { beforeEach, test } from 'node:test';

// Load the uni-app API module without Vite by supplying its runtime URL module.
const runtime = 'data:text/javascript,' + encodeURIComponent(`
  export let BASE_URL = 'https://fixture-one.invalid';
  export function setUrl(value) { BASE_URL = value; }
`);
register('data:text/javascript,' + encodeURIComponent(`
  export function resolve(specifier, context, next) {
    if (specifier === '@/utils/accountScope.js') {
      return next(${JSON.stringify(new URL('../../frontend/utils/accountScope.js', import.meta.url).href)}, context);
    }
    return next(specifier === '@/config/runtime.js' ? ${JSON.stringify(runtime)} : specifier, context);
  }
`));

const { setUrl } = await import(runtime);
const { default: request, clearRequestCache } = await import('../../frontend/api/request.js');
const storage = new Map();
const requests = [];
globalThis.uni = {
  getStorageSync: key => storage.get(key),
  removeStorageSync: key => storage.delete(key),
  request: request => requests.push(request),
  showToast: () => { throw new Error('An invalidated request displayed a toast'); },
  reLaunch: () => { throw new Error('An invalidated request redirected the current login'); }
};

beforeEach(() => {
  requests.length = 0;
  clearRequestCache();
  storage.set('token', 'first-login');
  setUrl('https://fixture-one.invalid');
});

function respond(index, value, header, statusCode = 200) {
  requests[index].success({ statusCode, data: { code: statusCode, data: value }, header });
}

test('private no-store and revalidation responses are fetched again', async () => {
  for (const [index, header] of [
    { 'cache-control': 'private, NO-STORE' }, { 'Cache-Control': ['no-cache', 'no-transform'] }
  ].entries()) {
    const result = request({ url: '/private' });
    assert.equal(requests.length, index + 1);
    respond(index, 'fixture', header);
    assert.equal((await result).data, 'fixture');
  }
  const fresh = request({ url: '/private' });
  respond(2, 'refetched');
  assert.equal((await fresh).data, 'refetched');
});

test('switching logins drops a late response and cannot sign out the new user', async () => {
  const oldData = request({ url: '/account' });
  const oldAuth = request({ url: '/run' });
  storage.set('token', 'second-login');
  const current = request({ url: '/account' });
  respond(0, 'old data');
  respond(1, null, {}, 401);
  respond(2, 'new data');
  await assert.rejects(oldData, { code: 'STALE_REQUEST_CONTEXT' });
  await assert.rejects(oldAuth, { code: 'STALE_REQUEST_CONTEXT' });
  assert.equal(storage.get('token'), 'second-login');
  assert.equal((await current).data, 'new data');
  assert.equal((await request({ url: '/account' })).data, 'new data');
  assert.equal(requests.length, 3);
});

test('moving to another backend with the same token bypasses old results', async () => {
  const cached = request({ url: '/cached' });
  respond(0, 'old server');
  await cached;
  const old = request({ url: '/pending' });
  setUrl('https://fixture-two.invalid');
  const fresh = request({ url: '/cached' });
  assert.equal(requests[2].url, 'https://fixture-two.invalid/cached');
  respond(1, 'old pending data');
  respond(2, 'new server');
  await assert.rejects(old, { code: 'STALE_REQUEST_CONTEXT' });
  assert.equal((await fresh).data, 'new server');
});

test('clearing a pending GET cannot repopulate the cache or remove a replacement request', async () => {
  const old = request({ url: '/items' });
  clearRequestCache('/items');
  const replacement = request({ url: '/items' });
  respond(0, ['old']);
  assert.deepEqual((await old).data, ['old']);
  const coalesced = request({ url: '/items' });
  assert.equal(requests.length, 2);
  respond(1, ['new']);
  assert.deepEqual((await replacement).data, ['new']);
  assert.deepEqual((await coalesced).data, ['new']);
});

test('a successful deletion clears GET responses started while the mutation was pending', async () => {
  const deletion = request({ url: '/items/one', method: 'DELETE' });
  const stale = request({ url: '/items' });
  respond(1, ['one']);
  await stale;
  respond(0, true);
  await deletion;
  const afterDeletion = request({ url: '/items' });
  assert.equal(requests.length, 3);
  respond(2, []);
  assert.deepEqual((await afterDeletion).data, []);
});
