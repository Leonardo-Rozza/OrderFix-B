// Serves the published web as Cloudflare does: files first, with public/_headers, and the real Worker for the rest.
// The copy has no HTTPS, so it sends no HSTS, asks for no upgrade to HTTPS and allows requests over HTTP. The Dockerfile
// makes the other two changes: the check of the API address and the functions a browser hides without HTTPS.
import { readFileSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import { extname, join, normalize, resolve, sep } from 'node:path';
import worker from '/web/worker/index.ts';

const dist = resolve('/web/dist');
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.png': 'image/png',
  '.webp': 'image/webp', '.ico': 'image/x-icon', '.json': 'application/json', '.woff2': 'font/woff2', '.txt': 'text/plain', '.xml': 'application/xml',
  '.webmanifest': 'application/manifest+json' };
const isFile = (path) => { try { return statSync(path).isFile(); } catch { return false; } };

const rules = [];
for (const line of readFileSync(join(dist, '_headers'), 'utf8').split('\n')) {
  if (/^\//.test(line)) rules.push({ path: line.trim(), headers: {} });
  else if (/^\s+\S/.test(line)) rules.at(-1).headers[line.slice(0, line.indexOf(':')).trim()] = line.slice(line.indexOf(':') + 1).trim();
}
const headersFor = (path) => Object.assign({}, ...rules
  .filter((rule) => (rule.path.endsWith('*') ? path.startsWith(rule.path.slice(0, -1)) : rule.path === path)).map((rule) => rule.headers));

const asset = (pathname) => {
  let wanted;
  try { wanted = normalize(join(dist, decodeURIComponent(pathname))); } catch { return null; }
  if ((wanted !== dist && !wanted.startsWith(dist + sep)) || /[\\/]_[^\\/]*$/.test(wanted)) return null;
  const file = [wanted, `${wanted.replace(/[\\/]$/, '')}.html`, join(wanted, 'index.html')].find(isFile);
  if (!file) return null;
  return new Response(readFileSync(file), { headers: { 'Content-Type': types[extname(file)] ?? 'application/octet-stream', ...headersFor(pathname) } });
};
const env = { ASSETS: { fetch: async (request) => asset(new URL(request.url).pathname) ?? new Response(null, { status: 404 }) } };

createServer(async (req, res) => {
  try {
    const request = new Request(new URL(req.url, 'http://web'), { method: req.method });
    const answer = (['GET', 'HEAD'].includes(req.method) && asset(new URL(request.url).pathname)) || await worker.fetch(request, env);
    const headers = Object.fromEntries(answer.headers);
    delete headers['strict-transport-security'];
    const policy = headers['content-security-policy'];
    if (policy) headers['content-security-policy'] = policy.replace('; upgrade-insecure-requests', '').replace("connect-src 'self' https:", "connect-src 'self' http: https:");
    res.writeHead(answer.status, headers);
    res.end(req.method === 'HEAD' ? undefined : Buffer.from(await answer.arrayBuffer()));
  } catch {
    if (!res.headersSent) res.writeHead(400);
    res.end();
  }
}).listen(8081);
