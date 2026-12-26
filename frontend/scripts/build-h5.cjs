const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

// The local server reads dist/build/h5 while users are chatting. Keep the
// previous hashed chunks available for tabs that lazy-load pages after a build.
const root = path.resolve(__dirname, '..');
const live = path.join(root, 'dist/build/h5');
fs.mkdirSync(live, { recursive: true });
const stage = fs.mkdtempSync(path.join(path.dirname(live), '.h5-'));
try {
  const result = spawnSync(process.execPath, [path.join(__dirname, 'uni.cjs'), 'build', ...process.argv.slice(2)], {
    cwd: root, stdio: 'inherit', env: { ...process.env, UNI_OUTPUT_DIR: stage }
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    process.exitCode = result.status ?? 1;
  } else {
    const index = path.join(stage, 'index.html');
    if (!fs.statSync(index).size) throw new Error('Empty H5 index');
    for (const name of fs.readdirSync(stage)) {
      if (name === 'index.html') continue;
      fs.cpSync(path.join(stage, name), path.join(live, name), {
        recursive: true, filter: (src, dest) => fs.statSync(src).isDirectory()
          || !fs.existsSync(dest) || !fs.readFileSync(src).equals(fs.readFileSync(dest))
      });
    }
    fs.renameSync(index, path.join(live, 'index.html'));
  }
} finally {
  fs.rmSync(stage, { recursive: true, force: true });
}
