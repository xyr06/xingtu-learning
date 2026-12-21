const path = require('node:path');
const { spawnSync } = require('node:child_process');
process.env.UNI_INPUT_DIR = path.resolve(__dirname, '..');
const packagePath = require.resolve('@dcloudio/vite-plugin-uni/package.json');
const pkg = require(packagePath);
const bin = typeof pkg.bin === 'string' ? pkg.bin : pkg.bin.uni;
const result = spawnSync(process.execPath, [path.resolve(path.dirname(packagePath), bin), ...process.argv.slice(2)], {
  stdio: 'inherit', env: process.env, cwd: process.env.UNI_INPUT_DIR
});
if (result.error) throw result.error;
process.exit(result.status ?? 1);
