// Storage double for prueba.sh: keeps what is PUT and refuses to replace it, as the bucket lock does. It checks no signature.
import { createHash } from 'node:crypto';
import { appendFileSync, existsSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';

const root = process.argv[2];
const etag = (body) => `"${createHash('md5').update(body).digest('hex')}"`;

createServer(async (request, response) => {
  const chunks = [];
  for await (const chunk of request) chunks.push(chunk);
  const body = Buffer.concat(chunks);
  const file = `${root}/${new URL(request.url, 'http://x').pathname.slice(1).replaceAll('/', '__')}`;
  const answer = (code, headers = {}, content = '') => response.writeHead(code, headers).end(content);
  if (request.method === 'POST') {
    appendFileSync(`${root}/avisos`, `${body}\n`);
    return answer(200);
  }
  if (request.method === 'PUT') {
    if (existsSync(`${root}/RECHAZAR`)) return answer(403);
    if (existsSync(file)) return answer(409);
    writeFileSync(file, body);
    return answer(200, { ETag: etag(body) });
  }
  if (!existsSync(file)) return answer(404);
  const saved = readFileSync(file);
  return answer(200, { ETag: etag(saved), 'Content-Length': saved.length, 'Last-Modified': 'Tue, 29 Dec 2026 07:00:00 GMT' }, request.method === 'HEAD' ? '' : saved);
}).listen(9000);
