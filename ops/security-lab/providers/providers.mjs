// Stands in for Mercado Pago, Resend, Google and R2 inside the disposable copy, so no real account or key is ever on
// that machine. The application calls their usual addresses; Docker resolves them here. State lives in memory.
//
// "provider" answers the application over HTTPS. "desk" is what a person would do outside of the application: confirm
// a subscription with a card, open a mailbox, choose a Google account.
import { createHmac, randomBytes, randomInt, randomUUID } from 'node:crypto';

const MAX_PHOTOS = 500;
const json = (status, value) => ({ status, headers: { 'content-type': 'application/json' }, body: JSON.stringify(value) });
const nextMonth = (from) => {
  const date = new Date(from);
  date.setUTCMonth(date.getUTCMonth() + 1);
  return date.toISOString();
};

export function createLab(settings, send = fetch) {
  const subscriptions = new Map();
  const payments = new Map();
  const mails = [];
  const identities = new Map();
  const photos = new Map();

  // ---- Mercado Pago ----
  const newId = () => randomInt(10_000_000_000, 99_999_999_999);
  const invoicesOf = (id) => [...payments.values()].filter((entry) => entry.invoice.preapproval_id === id).map((entry) => entry.invoice);
  const view = (subscription) => ({ ...subscription, cobros: invoicesOf(subscription.id) });

  async function notify(type, id) {
    const [requestId, ts] = [randomUUID(), Date.now()];
    const v1 = createHmac('sha256', settings.mpSecret).update(`id:${id};request-id:${requestId};ts:${ts};`).digest('hex');
    try {
      const answer = await send(`${settings.webhookUrl ?? 'http://api:8080/api/pagos/webhook'}?data.id=${id}&type=${type}`, {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-request-id': requestId, 'x-signature': `ts=${ts},v1=${v1}` },
        body: JSON.stringify({ id: newId(), type, action: 'updated', data: { id: String(id) } }),
      });
      return `${type} ${answer.status}`;
    } catch {
      return `${type} sin respuesta`;
    }
  }

  function charge(subscription, approved) {
    const now = new Date().toISOString();
    const amount = subscription.auto_recurring.transaction_amount;
    const status = approved ? 'approved' : 'rejected';
    const detail = approved ? 'accredited' : 'cc_rejected_insufficient_amount';
    const shared = { external_reference: subscription.external_reference, currency_id: subscription.auto_recurring.currency_id, transaction_amount: amount };
    const payment = {
      ...shared, id: newId(), status, status_detail: detail, collector_id: settings.collectorId, transaction_amount_refunded: 0,
      operation_type: 'recurring_payment', date_last_updated: now, date_approved: approved ? now : null,
    };
    const invoice = {
      ...shared, id: newId(), preapproval_id: subscription.id, status: approved ? 'processed' : 'recycling', retry_attempt: 0,
      debit_date: now, date_created: now, last_modified: now, payment: { id: payment.id, status, status_detail: detail },
    };
    payments.set(payment.id, { payment, invoice });
    if (approved) subscription.next_payment_date = nextMonth(now);
    return [['subscription_authorized_payment', invoice.id], ['payment', payment.id]];
  }

  function mercadoPago({ method, headers, body }, url) {
    if (headers.authorization !== `Bearer ${settings.mpToken}`) return json(401, { message: 'invalid access token' });
    const [, resource, id] = url.pathname.match(/^\/(preapproval|authorized_payments|v1\/payments)(?:\/([^/]+))?$/) ?? [];
    if (resource === 'preapproval' && !id && method === 'POST') {
      const request = JSON.parse(body);
      const created = {
        id: randomBytes(16).toString('hex'), status: 'pending', reason: request.reason, external_reference: request.external_reference,
        payer_id: 0, collector_id: settings.collectorId, application_id: settings.applicationId, auto_recurring: request.auto_recurring,
        next_payment_date: request.auto_recurring.start_date ?? new Date().toISOString(),
      };
      created.init_point = `https://www.mercadopago.com.ar/subscriptions/checkout?preapproval_id=${created.id}`;
      subscriptions.set(created.id, created);
      return json(201, created);
    }
    if (resource === 'preapproval' && id) {
      const subscription = subscriptions.get(id);
      if (!subscription) return json(404, { message: 'not found' });
      if (method === 'GET') return json(200, subscription);
      if (subscription.status === 'cancelled') return json(400, { message: 'You can not modify a cancelled preapproval.' });
      const change = JSON.parse(body);
      if (change.status) subscription.status = change.status;
      Object.assign(subscription.auto_recurring, change.auto_recurring);
      return json(200, subscription);
    }
    if (resource === 'authorized_payments' && id === 'search') {
      const [limit, offset] = [Number(url.searchParams.get('limit') ?? 12), Number(url.searchParams.get('offset') ?? 0)];
      if (limit >= 20) return json(400, { message: 'Invalid value for limit' });
      const [byPayment, bySubscription] = [url.searchParams.get('payment_id'), url.searchParams.get('preapproval_id')];
      const found = [...payments.values()].map((entry) => entry.invoice).reverse()
        .filter((invoice) => (byPayment ? String(invoice.payment.id) === byPayment : invoice.preapproval_id === bySubscription));
      return json(200, { paging: { offset, limit, total: found.length }, results: found.slice(offset, offset + limit) });
    }
    if (resource === 'authorized_payments') {
      const found = [...payments.values()].find((entry) => String(entry.invoice.id) === id);
      return found ? json(200, found.invoice) : json(404, { message: 'not found' });
    }
    const found = payments.get(Number(id));
    return found ? json(200, found.payment) : json(404, { message: 'not found' });
  }

  async function buyer(method, path, query) {
    const [, id, action] = path.match(/^\/mercado-pago\/(?!pagos\/)([^/]+)(?:\/(\w+))?$/) ?? [];
    const [, paymentId] = path.match(/^\/mercado-pago\/pagos\/(\d+)\/devolver$/) ?? [];
    if (paymentId && method === 'POST') {
      const entry = payments.get(Number(paymentId));
      if (!entry) return json(404, { error: 'No existe ese pago' });
      const { payment, invoice } = entry;
      const amount = Number(query.get('monto') ?? payment.transaction_amount - payment.transaction_amount_refunded);
      const total = payment.transaction_amount_refunded + amount;
      if (payment.status !== 'approved' || !(amount > 0) || total > payment.transaction_amount) return json(400, { error: 'No se puede devolver ese importe' });
      payment.transaction_amount_refunded = total;
      payment.date_last_updated = new Date().toISOString();
      if (total === payment.transaction_amount) payment.status = invoice.payment.status = 'refunded';
      return json(200, { payment, avisos: [await notify('payment', payment.id)] });
    }
    const subscription = subscriptions.get(id);
    if (!subscription) return json(404, { error: 'No existe esa suscripción' });
    if (method === 'GET' && !action) return json(200, view(subscription));
    const approved = query.get('tarjeta') !== 'FUND';
    const from = { confirmar: 'pending', cobrar: 'authorized', pausar: 'authorized' }[action];
    if (method !== 'POST' || !(from || action === 'cancelar')) return json(404, { error: 'No existe esa acción' });
    if (from ? subscription.status !== from : subscription.status === 'cancelled') return json(409, { error: `Está ${subscription.status}` });
    let notices = [['subscription_preapproval', subscription.id]];
    if (action === 'pausar') subscription.status = 'paused';
    if (action === 'cancelar') subscription.status = 'cancelled';
    if (action === 'cobrar') notices = charge(subscription, approved);
    if (action === 'confirmar') {
      subscription.status = 'authorized';
      // Mercado Pago ignores a first charge less than about a day ahead and charges at once.
      const start = Date.parse(subscription.auto_recurring.start_date ?? 0);
      if (start < Date.now() + 86_400_000) notices.push(...charge(subscription, approved));
      if (!approved) subscription.status = 'cancelled';
    }
    const sent = [];
    for (const [type, target] of notices) sent.push(await notify(type, target));
    return json(200, { ...view(subscription), avisos: sent });
  }

  // ---- Resend ----
  function resend({ method, headers, body }, url) {
    if (headers.authorization !== `Bearer ${settings.resendKey}`) return json(401, { message: 'API key is invalid' });
    if (method !== 'POST' || url.pathname !== '/emails') return json(404, { message: 'not found' });
    const { to, subject, text, html } = JSON.parse(body);
    mails.push({ fecha: new Date().toISOString(), to: to.map((address) => address.toLowerCase()), subject, text, html });
    if (mails.length > 1_000) mails.shift();
    return json(200, { id: randomUUID() });
  }

  // ---- Google ----
  function google({ headers, body }, url) {
    if (url.pathname === '/tokeninfo') {
      const identity = identities.get(new URLSearchParams(body.toString()).get('access_token'));
      if (!identity) return json(400, { error: 'invalid_token' });
      return json(200, { aud: settings.googleClientId, azp: settings.googleClientId, sub: identity.sub, scope: 'openid email profile', expires_in: '3000' });
    }
    const identity = identities.get((headers.authorization ?? '').replace(/^Bearer /, ''));
    return identity ? json(200, identity) : json(401, { error: 'invalid_token' });
  }

  // ---- Cloudflare R2 ----
  function r2({ method, headers, body }, url) {
    const xml = (status, code) => ({ status, headers: { 'content-type': 'application/xml' }, body: Buffer.from(`<Error><Code>${code}</Code></Error>`) });
    if (!(headers.authorization ?? '').startsWith(`AWS4-HMAC-SHA256 Credential=${settings.r2KeyId}/`)) return xml(403, 'AccessDenied');
    const key = url.pathname;
    const stored = photos.get(key);
    if (method === 'PUT') {
      if (stored) return xml(412, 'PreconditionFailed');
      if (photos.size >= MAX_PHOTOS) return xml(507, 'LabIsFull');
      const kept = Object.fromEntries(Object.entries(headers).filter(([name]) => name === 'content-type' || name.startsWith('x-amz-meta-')));
      photos.set(key, { headers: kept, body: Buffer.from(body) });
      return { status: 200, headers: {}, body: Buffer.alloc(0) };
    }
    if (method === 'DELETE') {
      photos.delete(key);
      return { status: 204, headers: {}, body: Buffer.alloc(0) };
    }
    return stored ? { status: 200, ...stored } : xml(404, 'NoSuchKey');
  }

  return {
    provider(request) {
      const url = new URL(request.url, 'https://provider');
      if (request.host === 'api.mercadopago.com') return mercadoPago(request, url);
      if (request.host === 'api.resend.com') return resend(request, url);
      if (['oauth2.googleapis.com', 'openidconnect.googleapis.com'].includes(request.host)) return google(request, url);
      if (request.host?.endsWith('.r2.cloudflarestorage.com')) return r2(request, url);
      return json(404, { message: 'unknown provider' });
    },
    async desk({ method, url: target, body }) {
      const url = new URL(target, 'http://desk');
      if (url.pathname.startsWith('/mercado-pago/')) return buyer(method, url.pathname, url.searchParams);
      if (method === 'GET' && url.pathname === '/correo') {
        const address = (url.searchParams.get('para') ?? '').toLowerCase();
        return json(200, mails.filter((mail) => mail.to.includes(address)).reverse());
      }
      if (method === 'POST' && url.pathname === '/google/token') {
        const { email, name, verified = true, sub = createHmac('sha256', 'sub').update(String(email)).digest('hex').slice(0, 21) } = JSON.parse(body);
        const token = `lab-${randomBytes(24).toString('hex')}`;
        identities.set(token, { sub, email, name, email_verified: verified });
        return json(200, { access_token: token });
      }
      return json(200, {
        ayuda: 'Simulador de servicios externos. No es parte de OrdenFix.',
        rutas: ['POST /mercado-pago/{preapproval_id}/confirmar?tarjeta=APRO|FUND', 'POST /mercado-pago/{preapproval_id}/cobrar?tarjeta=APRO|FUND',
          'POST /mercado-pago/{preapproval_id}/pausar', 'POST /mercado-pago/{preapproval_id}/cancelar', 'GET /mercado-pago/{preapproval_id}',
          'POST /mercado-pago/pagos/{payment_id}/devolver?monto=1000', 'GET /correo?para=persona@taller.test', 'POST /google/token {"email","name"}'],
      });
    },
  };
}
