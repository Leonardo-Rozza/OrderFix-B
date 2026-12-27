// Serves the built web and forwards /api to the local backend, so the whole trial has one origin behind the tunnel.
// Usage: node server.mjs <dist> <port> <backend port> <local folder>
import { appendFileSync, createReadStream, existsSync, statSync } from 'node:fs';
import { createServer, request } from 'node:http';
import { extname, join, normalize, resolve, sep } from 'node:path';

const [dist, port, backendPort, local] = [resolve(process.argv[2]), +process.argv[3], +process.argv[4], resolve(process.argv[5])];
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.webp': 'image/webp', '.ico': 'image/x-icon', '.json': 'application/json', '.woff2': 'font/woff2' };

const forward = (req, res, isNotice) => {
  const note = (status) => isNotice
    && appendFileSync(join(local, 'avisos.log'), `${new Date().toISOString()} ${req.method} ${req.url} ${status}\n`);
  // Case 4 of the guide: with this file present the notices are lost, as if the service were down.
  if (isNotice && existsSync(join(local, 'sin-avisos'))) {
    note('503 (apagado)');
    req.resume();
    res.writeHead(503).end();
    return;
  }
  // What Mercado Pago signed, to check a rejected signature by hand. Test accounts only, and it stays in the ignored folder.
  if (isNotice) appendFileSync(join(local, 'firmas.jsonl'), `${JSON.stringify({ at: new Date().toISOString(), url: req.url, headers: req.headers })}\n`);
  const upstream = request({ host: '127.0.0.1', port: backendPort, path: req.url, method: req.method, headers: req.headers },
    (answer) => {
      note(answer.statusCode);
      res.writeHead(answer.statusCode, answer.headers);
      answer.pipe(res);
    });
  upstream.on('error', () => {
    note('502');
    if (!res.headersSent) res.writeHead(502);
    res.end();
  });
  req.pipe(upstream);
};

createServer((req, res) => {
  const { pathname } = new URL(req.url, 'http://local');
  if (pathname.startsWith('/api/')) return forward(req, res, pathname === '/api/pagos/webhook');
  let file;
  try {
    file = normalize(join(dist, decodeURIComponent(pathname)));
  } catch {
    return res.writeHead(400).end();
  }
  // Names starting with "_" are not pages: hosting rules and local leftovers never go out through the tunnel.
  const servable = file.startsWith(dist + sep) && !file.includes(`${sep}_`) && existsSync(file) && statSync(file).isFile();
  if (!servable) file = join(dist, 'index.html');
  res.writeHead(200, { 'content-type': types[extname(file)] ?? 'application/octet-stream', 'cache-control': 'no-store' });
  createReadStream(file).pipe(res);
}).listen(port, '127.0.0.1');
