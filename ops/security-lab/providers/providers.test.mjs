import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { test } from 'node:test';
import { createLab } from './providers.mjs';

const settings = {
  mpToken: 'lab-token', mpSecret: 'lab-secret', collectorId: 11, applicationId: 22,
  resendKey: 'lab-resend', googleClientId: 'lab-client', r2KeyId: 'labkey',
};
const setup = () => {
  const notices = [];
  const lab = createLab(settings, async (url, options) => { notices.push({ url, ...options }); return { status: 200 }; });
  const provider = (host, method, path, body, headers = {}) =>
    lab.provider({ host, method, url: path, headers, body: Buffer.from(body ?? '') });
  const mp = (method, path, body) => {
    const answer = provider('api.mercadopago.com', method, path, body && JSON.stringify(body), { authorization: 'Bearer lab-token' });
    return { status: answer.status, body: JSON.parse(answer.body) };
  };
  const desk = async (method, path, body) => {
    const answer = await lab.desk({ method, url: path, headers: {}, body: Buffer.from(body ? JSON.stringify(body) : '') });
    return { status: answer.status, body: JSON.parse(answer.body) };
  };
  const subscribe = (start) => mp('POST', '/preapproval', {
    reason: 'PRO', external_reference: 'ref-1',
    auto_recurring: { frequency: 1, frequency_type: 'months', transaction_amount: 14900, currency_id: 'ARS', ...(start && { start_date: start }) },
  }).body;
  return { notices, provider, mp, desk, subscribe };
};

test('an approved card charges at once and sends signed notices', async () => {
  const { mp, desk, subscribe, notices } = setup();
  const created = subscribe();
  assert.equal(created.status, 'pending');
  assert.match(created.init_point, /^https:\/\/www\.mercadopago\.com\.ar\//);
  const bought = await desk('POST', `/mercado-pago/${created.id}/confirmar?tarjeta=APRO`);
  assert.equal(bought.body.status, 'authorized');
  const [invoice] = mp('GET', `/authorized_payments/search?preapproval_id=${created.id}&limit=12&offset=0`).body.results;
  const payment = mp('GET', `/v1/payments/${invoice.payment.id}`).body;
  assert.deepEqual([payment.status, payment.transaction_amount, payment.transaction_amount_refunded, payment.collector_id],
    ['approved', 14900, 0, 11]);
  assert.deepEqual(notices.map((n) => new URL(n.url).searchParams.get('type')),
    ['subscription_preapproval', 'subscription_authorized_payment', 'payment']);
  const { url, headers } = notices[2];
  const [, ts, v1] = headers['x-signature'].match(/^ts=(\d+),v1=(\w+)$/);
  const manifest = `id:${new URL(url).searchParams.get('data.id')};request-id:${headers['x-request-id']};ts:${ts};`;
  assert.equal(v1, createHmac('sha256', 'lab-secret').update(manifest).digest('hex'));
});

test('a rejected first card cancels the subscription, and a cancelled one cannot change', async () => {
  const { mp, desk, subscribe } = setup();
  const { id } = subscribe();
  await desk('POST', `/mercado-pago/${id}/confirmar?tarjeta=FUND`);
  assert.equal(mp('GET', `/preapproval/${id}`).body.status, 'cancelled');
  assert.equal(mp('PUT', `/preapproval/${id}`, { status: 'cancelled' }).status, 400);
  assert.equal((await desk('POST', `/mercado-pago/${id}/cobrar`)).status, 409);
});

test('a first charge in the future authorizes without charging', async () => {
  const { mp, desk, subscribe } = setup();
  const { id } = subscribe(new Date(Date.now() + 20 * 86_400_000).toISOString());
  await desk('POST', `/mercado-pago/${id}/confirmar?tarjeta=APRO`);
  assert.equal(mp('GET', `/preapproval/${id}`).body.status, 'authorized');
  assert.equal(mp('GET', `/authorized_payments/search?preapproval_id=${id}&limit=12`).body.results.length, 0);
});

test('a refund is seen in the payment and never exceeds it', async () => {
  const { mp, desk, subscribe } = setup();
  const { id } = subscribe();
  const { body } = await desk('POST', `/mercado-pago/${id}/confirmar?tarjeta=APRO`);
  const payment = body.cobros[0].payment.id;
  assert.equal((await desk('POST', `/mercado-pago/pagos/${payment}/devolver?monto=99999`)).status, 400);
  await desk('POST', `/mercado-pago/pagos/${payment}/devolver`);
  const read = mp('GET', `/v1/payments/${payment}`).body;
  assert.deepEqual([read.status, read.transaction_amount_refunded], ['refunded', 14900]);
});

test('providers reject a request without its key, and Mercado Pago a page of 20', () => {
  const { provider, mp } = setup();
  assert.equal(provider('api.mercadopago.com', 'GET', '/preapproval/x').status, 401);
  assert.equal(provider('api.resend.com', 'POST', '/emails', '{}').status, 401);
  assert.equal(provider('a.r2.cloudflarestorage.com', 'GET', '/lab/x').status, 403);
  assert.equal(provider('example.com', 'GET', '/').status, 404);
  assert.equal(mp('GET', '/authorized_payments/search?preapproval_id=x&limit=20').status, 400);
});

test('an email ends in the mailbox of its recipient only', async () => {
  const { provider, desk } = setup();
  const sent = provider('api.resend.com', 'POST', '/emails',
    JSON.stringify({ from: 'x', to: ['Ana@norte.test'], subject: 'Hola', html: '<p>1</p>' }), { authorization: 'Bearer lab-resend' });
  assert.equal(sent.status, 200);
  assert.equal(sent.headers['content-type'], 'application/json');
  assert.equal((await desk('GET', '/correo?para=ana@norte.test')).body[0].subject, 'Hola');
  assert.equal((await desk('GET', '/correo?para=otra@norte.test')).body.length, 0);
});

test('a photo is stored once, read back with its identity and deleted', () => {
  const { provider } = setup();
  const auth = { authorization: 'AWS4-HMAC-SHA256 Credential=labkey/20261227/auto/s3/aws4_request, x' };
  const r2 = (method, body, headers = {}) => provider('a.r2.cloudflarestorage.com', method, '/lab/ordenfix-private/1', body, { ...auth, ...headers });
  const put = { 'content-type': 'image/png', 'if-none-match': '*', 'x-amz-meta-asset': 'a1', 'x-amz-meta-uploaded': '5' };
  assert.match(r2('GET').body.toString(), /<Code>NoSuchKey<\/Code>/);
  assert.equal(r2('PUT', 'foto', put).status, 200);
  assert.equal(r2('PUT', 'otra', put).status, 412);
  const read = r2('GET');
  assert.deepEqual([read.body.toString(), read.headers['x-amz-meta-asset'], read.headers['content-type']], ['foto', 'a1', 'image/png']);
  assert.equal(r2('DELETE').status, 204);
  assert.equal(r2('HEAD').status, 404);
});

test('a Google token answers with the identity it was made for', async () => {
  const { provider, desk } = setup();
  const { body } = await desk('POST', '/google/token', { email: 'ana@gmail.test', name: 'Ana' });
  const info = provider('oauth2.googleapis.com', 'POST', '/tokeninfo', `access_token=${body.access_token}`);
  assert.equal(JSON.parse(info.body).aud, 'lab-client');
  const user = provider('openidconnect.googleapis.com', 'GET', '/v1/userinfo', '', { authorization: `Bearer ${body.access_token}` });
  assert.equal(JSON.parse(user.body).email, 'ana@gmail.test');
  assert.equal(JSON.parse(user.body).sub, JSON.parse(info.body).sub);
  assert.equal(provider('oauth2.googleapis.com', 'POST', '/tokeninfo', 'access_token=inventado').status, 400);
});
