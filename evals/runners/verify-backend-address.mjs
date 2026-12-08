import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  isBackendAddress, isRelativeBackendAddress, normalizeBackendAddress
} from '../../softwareCup_front/softwareCup_front/config/backendAddress.js';

const H5 = { allowRelative: true };
const APP = { allowRelative: false };

test('absolute http and https addresses are accepted with host, port and path', () => {
  assert.equal(normalizeBackendAddress(' http://127.0.0.1:8080 '), 'http://127.0.0.1:8080');
  assert.equal(normalizeBackendAddress('http://192.168.1.8:8080/'), 'http://192.168.1.8:8080');
  assert.equal(normalizeBackendAddress('https://api.example.com/a3'), 'https://api.example.com/a3');
  assert.equal(normalizeBackendAddress('https://api.example.com/a3/', APP), 'https://api.example.com/a3');
});

test('same-origin relative paths are accepted on H5 only', () => {
  assert.equal(normalizeBackendAddress('/api', H5), '/api');
  assert.equal(normalizeBackendAddress(' /api/ ', H5), '/api');
  assert.equal(normalizeBackendAddress('/a3-backend', H5), '/a3-backend');
  assert.equal(isRelativeBackendAddress('/api'), true);
  assert.equal(isRelativeBackendAddress('http://127.0.0.1:8080'), false);
  assert.throws(() => normalizeBackendAddress('/api', APP), { message: /App 需要填写/ });
  assert.equal(isBackendAddress('/api', APP), false);
});

test('restricted relative paths reject anything that could leave the origin or change the request', () => {
  for (const value of ['//evil.example.com/api', '///api', '/api?x=1', '/api#top', '/a b', '/a//b', '/a/./b', '/a/../b', '/api/', 'api', './api']) {
    const expected = value === '/api/';
    assert.equal(isBackendAddress(value, H5), expected, value);
  }
  assert.throws(() => normalizeBackendAddress('//evil.example.com/api', H5), { message: /\/\// });
  assert.throws(() => normalizeBackendAddress('/api?x=1', H5), { message: /同源路径/ });
  assert.throws(() => normalizeBackendAddress('/a/../b', H5), { message: /同源路径/ });
});

test('malformed absolute addresses are rejected instead of being stored as typed', () => {
  for (const value of ['', '   ', 'localhost:8080', 'ftp://127.0.0.1', 'javascript:alert(1)', 'http://', 'http:///api', 'http://a b', 'http://host?x=1', 'http://u@h']) {
    assert.equal(isBackendAddress(value, H5), false, JSON.stringify(value));
    assert.throws(() => normalizeBackendAddress(value, H5));
  }
  assert.throws(() => normalizeBackendAddress('', H5), { message: '请输入后端服务地址' });
  assert.throws(() => normalizeBackendAddress('ftp://127.0.0.1', H5), { message: /http:\/\/ 或 https:\/\// });
});
