# Module review: Seguimiento (public customer tracking page)

Branches: `review/seguimiento` in both repos, cut from `main` (backend c777d96, frontend e01a8aa).
Gentle AI review is off for this module (owner decision 2026-12-18, see the Usuarios review).

## Objective

The end customer opens the tracking link (usually from WhatsApp) on a phone, understands where their
repair is, answers a budget, and can reach the workshop. Nothing internal leaks, and the workshop can
share the link easily.

## Map (2026-12-18, two read-only mappers, key claims checked by the parent)

- Token: `reparaciones.codigo_seguimiento`, 8 chars from a 32-letter alphabet (~40 bits),
  `SecureRandom`, plain text, unique index, one per repair (warranty claims get their own). No expiry,
  rotation or revocation; only a deactivated or closing workshop cuts access (same neutral 404).
- Public API `/api/seguimiento`: `GET /{codigo}` → codigo, estado (enum name), marca, modelo, taller
  name, fechaIngreso, fechaEstimadaEntrega, latest presupuesto. `POST /{codigo}/presupuesto/aprobar|rechazar`
  `{presupuestoId}`. Rate limit in memory per IP: GET 60/min, POST 10/10 min.
- Not exposed: customer data, serial/IMEI, credentials, technician, payments, internal notes, photos.
- Frontend: `/seguimiento/:codigo` (`SeguimientoPage`), outside the guards, `publicClient`. Five-step
  timeline, budget with confirm dialog, 409 `PRESUPUESTO_DESACTUALIZADO` refresh, 429 countdown.
  Sentry scrubs the code. Workshop side: "Avisar al cliente" (wa.me built by the backend) and
  `SeguimientoCard` with the code and "Ver página".

## Findings

Backend:
- S1 (low) `PresupuestoResponseDTO` sent publicly includes `reparacionId` (internal DB id) and
  `createdAt`. Public responses should carry only what the page shows.
- S2 (medium) `presupuesto.observaciones` is shown to the customer; check that the workshop form says so.
- S3 (medium) Answering a budget can succeed while the repair state does not move:
  `intentarTransicion` skips illegal transitions silently (`PresupuestoService.java:276`), leaving
  a budget APROBADO on a repair in, for example, NO_REPARABLE or COMPLETADO.
- S4 (medium, product) The workshop is not told when the customer answers, and nothing records
  that the answer came from the customer rather than the workshop.
- S5 (medium, product) The link never expires; after ENTREGADO the page stays readable forever.
- S6 (low) Lookup is case-sensitive; a code typed in lower case gives 404. The alphabet is upper-case
  only, so the backend can upper-case the input.
- S7 (low) A second answer gives 400 "ya fue respondido" rather than an idempotent success; the page
  already guards double clicks.
- S8 (low) The public GET sends no `Cache-Control: no-store`.

Frontend:
- SF1 (high, product) No way to contact the workshop from the page, while several messages say
  "contactá al taller". `Taller` has `telefono` and `emailContacto`; no address column.
- SF2 (medium) No `noindex` and no `no-referrer` for `/seguimiento/*`.
- SF3 (medium) After answering, only a toast; nothing on the page says what was decided and what
  happens next (`fechaRespuesta` is available).
- SF4 (medium) NO_REPARABLE and LISTO_SIN_REPARAR light the "Listo para retirar" step with no
  explanation that the device was not repaired; waiting states do not say what the workshop waits for.
- SF5 (medium) "Avisar al cliente" is disabled with only a `title` when the customer has no phone
  (owner rule: the reason must be visible).
- SF6 (medium) The workshop has no "Copiar link"; without a customer phone there is no way to share it.
- SF7 (low) "Revisa la propuesta" breaks the voseo.
- SF8 (low) Generic tab title; empty estimated date shows "—" without meaning; the active step has no
  `aria-current`.

## Decisions

- D1 (2026-12-18) Workshop contact on the page: a WhatsApp button ("Escribile al taller por
  WhatsApp", message prefilled with the repair code) and a "Llamar" link, from `Taller.telefono`.
  No address. When the workshop has no phone, the page explains it and the workshop side asks to
  load one.
- D2 (2026-12-18) Link lifetime: for 30 days after the repair closes (ENTREGADO, CANCELADO,
  ABANDONADO) the page shows everything as today; after that it shows only "Esta reparación ya
  terminó" with the workshop contact (no device, no budget). Closed date source: the repair's closing
  timestamp (writer confirms which field holds it).
- D3 (2026-12-18) Customer answer to a budget: the repair shows "El cliente aprobó/rechazó el
  presupuesto el DD/MM a las HH:MM", the titular gets a short email (after commit; skipped when mail
  is off), and the answer is recorded as coming from the customer (not from a workshop user).
- D4 (2026-12-18) `observaciones` stays public; the workshop form labels it "Nota para el cliente
  (la ve en el link)" so nobody writes internal notes there.

- D5 (2026-12-18) The titular can edit the workshop phone from the Cuenta screen (today it is only
  shown there and set at registration); the missing-phone hint on the workshop side points there.
- D6 (2026-12-18, resolves H1) WhatsApp numbers are completed for Argentina when the link is built:
  a number typed with `+`, `00` or starting with 54 is kept; otherwise the leading 0 and the mobile
  "15" are removed and 54 9 is added when that leaves 10 digits. Phone fields show the number that
  WhatsApp will use ("Para WhatsApp se va a usar +54 9 11 4555-0199"), or ask for the area code when it
  cannot be completed. Applies to the workshop contact, "Avisar al cliente" and the client card, and
  to numbers already stored. Accepted limit: a landline on WhatsApp Business gets an extra 9.
- Parent calls (no product impact): S3 — answering a budget whose repair is no longer in a state that
  can take the answer is refused (409 with a clear code) instead of a silent skip; S7 — repeating the
  same answer returns 200 with the current state, a different answer after one returns 409.

## Working setup

- TDD on (source: the module-review method). Runners: backend `./mvnw` with JDK 21 (Corretto 21),
  frontend `npx vitest run`, e2e `scripts/e2e-docker.sh`.
- Delivery: work-unit commits on `review/seguimiento` in each repo, merged into `main` and pushed only
  after the owner's go-ahead (backend first). Each task is its own slice.
- Gentle AI review: off (owner decision 2026-12-18). Ordinary checks still run.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers); check S1, S3, S6 in code.
- [x] T1 Owner decisions D1–D4 (2026-12-18).
- [x] T2 Backend fixes (TDD): workshop phone in the public DTO (D1), post-close minimal response after
  30 days (D2), customer-answer record + titular email + fields for the workshop mark (D3), S1 public
  budget DTO, S3, S6, S7, S8. Route: delegated writer (2+ non-trivial files). Commit `ad25599`.
  - V57: `reparaciones.cerrada_en` (stamped on the first move to a terminal state; terminal states have
    no exit) with backfill `COALESCE(fecha_entrega, updated_at, created_at)`; `presupuestos.respondido_por`
    (CLIENTE/TALLER, NULL for older answers).
  - Public GET: `tallerTelefono`, `finalizada`; budget is `PresupuestoPublicoDTO` without `reparacionId`
    and `createdAt`. Expired link → `{codigo, finalizada:true, taller, tallerTelefono}`; POST on it → 404.
  - New 409 codes `PRESUPUESTO_YA_RESPONDIDO`, `PRESUPUESTO_NO_RESPONDIBLE` (public path only; the
    workshop-side silent skip is unchanged). `REPARACION_CERRADA` kept for a closed repair. Same answer → 200.
  - Owner email `PresupuestoRespondidoNotifier` after commit; workshop DTO gets `respondidoPor`.
  - Evidence: `SeguimientoPublicoTests` RED (5 failures, 8 errors) → GREEN 14/14 (S8 was already sent by
    Spring Security defaults, made explicit). `./mvnw clean verify -Pit-fast`: 2229 unit / 764 IT, 0
    failures (writer). Parent spot check `SeguimientoPublicoTests,PresupuestoFlowTests,
    PresupuestoRespondidoNotifierTest`: pass.
- [x] T3 Frontend fixes (TDD): SF1–SF8, D1–D4, new 409 codes. Route: delegated writer. Frontend commits
  `cf4e45d` (public page), `47c5cea` (e2e fixtures), `bc69e07` (workshop side: Copiar link, visible
  reason on "Avisar al cliente", customer answer mark, "Nota para el cliente" label, missing-phone hint).
  - Evidence: `SeguimientoPage.test.tsx` RED 16/34 → GREEN 36/36; workshop-side 7 new tests RED → GREEN;
    `npx vitest run` 178 files / 1966 tests pass; `tsc -b`, build OK; `eslint src e2e` clean. `npm run lint`
    fails only on the gitignored `release-validation.local/` folder (pre-existing, not this change).
    Two tests (NO_REPARABLE/LISTO_SIN_REPARAR steps, new 409 mutation cases) were added after the code.
  - Open: the workshop cannot edit its phone anywhere (set only at registration), so the missing-phone
    hint cannot say where to load it.
- [x] T3b Workshop phone editable from Cuenta (D5): backend endpoint (ADMIN only) + frontend form +
  hint link (TDD). Route: delegated writer (both repos). Backend `52af233` (`PATCH /api/taller/telefono`,
  ADMIN, `@TelefonoValido`, required, 423 while closing), frontend `1fefb21`. Evidence:
  `TallerTelefonoTests` RED 4/6 → GREEN 6/6 (parent re-run 6/6); frontend new tests RED → GREEN; verify
  and full vitest green (writer).
- Hands-on finding H1 (2026-12-18): wa.me links use the phone digits as typed. A local number such as
  "11 4555-0199" gives `wa.me/1145550199`, which WhatsApp cannot resolve (needs 54 9 …). Same for the
  existing "Avisar al cliente" (backend `ReparacionConsultaService.linkWhatsapp`) and the client card;
  the code comment says the user must type the country code, but no form says so. Pending owner decision.
- [x] T3c WhatsApp number completion (D6) in backend and frontend + preview under phone fields (TDD).
  Route: delegated writer (both repos). Backend `aa3035a` (`TelefonoWhatsapp.normalizar`, used by
  `linkWhatsapp`), frontend `54bfffe` (`whatsappNumber`, `TelefonoWhatsappAyuda` under the workshop,
  client and quick-intake phone fields). Shared 13-case table in both suites; RED → GREEN; `verify` BUILD
  SUCCESS, vitest 180 files / 2001 tests (writer).
- Hands-on 2026-12-18 (local stack, fresh DB `ordenfix_seguimiento`, mobile 375px): missing-phone hint →
  "Cargalo en Cuenta" → invalid phone error → saved; public page shows WhatsApp (`wa.me/549…`) + Llamar,
  robots noindex, referrer no-referrer, `Cache-Control: no-store`, lower-case code works, no internal ids;
  "Avisar al cliente" link `wa.me/5491155550101`; preview "+54 9 1145550199" and the area-code hint;
  customer approval → persistent "Presupuesto aprobado el 18/12 a las 14:58" and repair EN_PROCESO;
  workshop shows "El cliente aprobó el presupuesto el 18/12 a las 14:58"; same answer 200, opposite 409
  `PRESUPUESTO_YA_RESPONDIDO`; repair closed 40 days ago → "Esta reparación ya terminó" + contact, POST 404.
  E2E runs: 177/177 after T3; 175 + 2 flaky (kanban.mobile, navigation-mobile on webkit) after T3b and again after T3c.
- [x] T4 Full checks, e2e, hands-on, deploy with the owner's go-ahead.
  - 2026-12-18, owner go-ahead. Backend `main` fast-forwarded to `b2c123d` and pushed; Railway deployment for `b2c123d`
    reached success and the previous one went inactive; `/actuator/health` UP (V57 applied at startup).
  - Frontend `main` fast-forwarded to `54bfffe` and pushed after the backend was live. Production check:
    `/seguimiento/<unknown code>` serves the new bundle ("Código no encontrado" with the new wording), meta robots
    `noindex`, meta referrer `no-referrer`, and the Vercel response headers `X-Robots-Tag: noindex, nofollow` and
    `Referrer-Policy: no-referrer` (the vercel.json rule wins on Vercel).
  - Not checked in production: the owner email and a real tracking code (no production test data used).
