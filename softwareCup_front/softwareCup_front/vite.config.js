import { defineConfig } from 'vite';
import uni from '@dcloudio/vite-plugin-uni';
import { readFileSync } from 'node:fs';

// Read only public port settings; private model/OSS values never enter Vite's client environment.
const ports = {};
try {
  const config = readFileSync(new URL('../../配置类/.env.agent.local', import.meta.url), 'utf8');
  for (const line of config.split(/\r?\n/)) {
    const match = line.trim().match(/^(BACKEND_PORT|H5_PORT)\s*=\s*(\d+)$/);
    if (match) ports[match[1]] = Number(match[2]);
  }
} catch (error) {
  if (error.code !== 'ENOENT') throw error;
}

export default defineConfig({
  plugins: [uni()],
  server: {
    host: '127.0.0.1',
    port: ports.H5_PORT || 19292,
    strictPort: true,
    proxy: {
      '/api': {
        target: `http://127.0.0.1:${ports.BACKEND_PORT || 19280}`,
        changeOrigin: true,
        rewrite: path => path.replace(/^\/api/, '')
      }
    }
  }
});
