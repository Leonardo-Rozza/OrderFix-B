import { readFileSync } from 'node:fs';
import { createServer as http } from 'node:http';
import { createServer as https } from 'node:https';
import { createLab } from './providers.mjs';

const { env } = process;
const lab = createLab({
  mpToken: env.MP_ACCESS_TOKEN, mpSecret: env.MP_WEBHOOK_SECRET, collectorId: Number(env.MP_COLLECTOR_ID),
  applicationId: Number(env.MP_APPLICATION_ID), resendKey: env.API_KEY_RESEND, googleClientId: env.GOOGLE_CLIENT_ID,
  r2KeyId: env.R2_ACCESS_KEY_ID,
});

const listener = (answer) => async (req, res) => {
  try {
    const parts = [];
    let size = 0;
    for await (const part of req) {
      size += part.length;
      if (size > 9_000_000) return res.writeHead(413).end();
      parts.push(part);
    }
    const host = req.headers.host?.split(':')[0];
    const { status, headers, body } = await answer({ host, method: req.method, url: req.url, headers: req.headers, body: Buffer.concat(parts) });
    res.writeHead(status, { ...headers, ...(status !== 204 && { 'content-length': Buffer.byteLength(body) }) });
    res.end(req.method === 'HEAD' ? undefined : body);
  } catch (error) {
    console.error(req.method, req.headers.host, req.url.split('?')[0], error.message);
    if (!res.headersSent) res.writeHead(400);
    res.end();
  }
};

https({ key: readFileSync('/tls/providers.key'), cert: readFileSync('/tls/providers.crt') }, listener(lab.provider)).listen(443);
http(listener(lab.desk)).listen(8082);
