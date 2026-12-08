// D9 本机同源 H5 服务：静态文件 + /api 反向代理到后端。
//
// 用途：新手路径下让浏览器用「同源 /api」访问后端，不需要在前端里手填后端地址，
// 也不需要另装反向代理。仅监听 127.0.0.1，不对外暴露。
//
// 用法：
//   node scripts/serve-local-h5.cjs --h5-dir dist/build/h5 --port 19292 --backend-port 19280
//   或 H5_DIR=... H5_PORT=... BACKEND_PORT=... node scripts/serve-local-h5.cjs
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');

const argValue = (name, fallback) => {
  const index = process.argv.indexOf(`--${name}`);
  return index > -1 && process.argv[index + 1] ? process.argv[index + 1] : fallback;
};

const H5_DIR = path.resolve(process.env.H5_DIR || argValue('h5-dir', 'dist/build/h5'));
const PORT = Number(process.env.H5_PORT || argValue('port', '19292'));
const BACKEND_PORT = Number(process.env.BACKEND_PORT || argValue('backend-port', '19280'));
const BACKEND_HOST = process.env.BACKEND_HOST || '127.0.0.1';

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.mp4': 'video/mp4',
  '.txt': 'text/plain; charset=utf-8',
  '.map': 'application/json; charset=utf-8'
};

const proxy = (request, response) => {
  const upstream = http.request({
    host: BACKEND_HOST,
    port: BACKEND_PORT,
    method: request.method,
    path: request.url.replace(/^\/api/, '') || '/',
    headers: { ...request.headers, host: `${BACKEND_HOST}:${BACKEND_PORT}` }
  }, (upstreamResponse) => {
    response.writeHead(upstreamResponse.statusCode || 502, upstreamResponse.headers);
    upstreamResponse.pipe(response);
  });
  upstream.on('error', (error) => {
    response.writeHead(502, { 'content-type': 'application/json; charset=utf-8' });
    response.end(JSON.stringify({ code: 502, message: `后端未就绪：${error.message}` }));
  });
  request.pipe(upstream);
};

const serveFile = (filePath, response) => {
  fs.readFile(filePath, (error, data) => {
    if (error) {
      response.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' });
      response.end('Not found');
      return;
    }
    response.writeHead(200, { 'content-type': MIME[path.extname(filePath).toLowerCase()] || 'application/octet-stream' });
    response.end(data);
  });
};

const server = http.createServer((request, response) => {
  if ((request.url || '').startsWith('/api')) {
    proxy(request, response);
    return;
  }
  const urlPath = decodeURIComponent((request.url || '/').split('?')[0]);
  const filePath = path.join(H5_DIR, urlPath === '/' ? 'index.html' : urlPath);
  if (!filePath.startsWith(H5_DIR)) {
    response.writeHead(403).end();
    return;
  }
  if (fs.existsSync(filePath) && fs.statSync(filePath).isFile()) {
    serveFile(filePath, response);
    return;
  }
  // 单页应用回退：未知路径交给前端路由。
  serveFile(path.join(H5_DIR, 'index.html'), response);
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`local h5 serving ${H5_DIR} on http://127.0.0.1:${PORT} (api -> ${BACKEND_HOST}:${BACKEND_PORT})`);
});
