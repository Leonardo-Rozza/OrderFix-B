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

(pending)

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers); check S1, S3, S6 in code.
- [ ] T1 Owner decisions.
- [ ] T2 Backend fixes (TDD).
- [ ] T3 Frontend fixes (TDD).
- [ ] T4 Full checks, e2e, hands-on, deploy with the owner's go-ahead.
