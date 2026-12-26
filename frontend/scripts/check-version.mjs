import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';

const read = name => readFileSync(new URL('../' + name, import.meta.url), 'utf8');
const { version } = JSON.parse(read('package.json'));
const lock = JSON.parse(read('package-lock.json'));
const manifest = read('manifest.json'); // uni-app allows comments in this file
const field = key => manifest.match(new RegExp('^\\s*"' + key + '"\\s*:\\s*"([^"]+)"', 'm'))?.[1];
assert.equal(lock.version, version, 'package-lock.json version mismatch');
assert.equal(lock.packages[''].version, version, 'root package version mismatch');
assert.equal(field('versionName'), version, 'manifest.json versionName mismatch');
assert.match(field('versionCode'), /^[1-9]\d*$/, 'invalid versionCode');
const tag = process.argv[2] || (process.env.GITHUB_REF_TYPE === 'tag' && process.env.GITHUB_REF_NAME);
if (tag) assert.equal(tag, 'v' + version, 'release tag mismatch');
console.log('v' + version + ' (build ' + field('versionCode') + ')');
