# Review: Excel export

Branch `review/excel-export` in both repos. Gentle AI review stays off (owner moved on from Seguimiento without
re-enabling it; ask again after this module). TDD on: backend `./mvnw clean verify -Pit-fast` (JDK 21), frontend
`npx vitest run`, e2e only through `scripts/e2e-docker.sh`.

## Objective

Make the "Reporte operativo · Excel" useful for a workshop owner: readable labels, workshop header, totals, a sane
scope, and clear UI states. Keep the existing protection (password proof, ADMIN only, caps, tenant isolation).

## Current state (mapped 2026-12-18)

- `POST /api/export/excel` (`controller/ExportController.java:38`), ADMIN only, single-use password proof, 3 downloads
  per 15 min per user, wrapped by `ProtectedExcelExportService` (REPEATABLE_READ, 50,000-row and 16/32 MB caps,
  re-authorization after build). `GET` is retired (410). Not allowed in RESTRICTED mode (423).
- `service/impl/ExportService.java` builds 4 sheets with XSSF in memory: Clientes, Órdenes (19 columns), Cobros,
  Presupuestos. Whole history, no parameters.
- Already done (the roadmap item was stale): frozen header row, autofilter, ARS currency format, date formats,
  header styling, zebra rows, print setup, formula-injection quote prefix.
- Frontend: Dashboard "Exportar a Excel" link (owner only) to `/cuenta/exportacion#excel`
  (`AccountExportPage.tsx:254`), password modal, blob download with the server filename.
- No plan gating: FREE owners can export (intended per `ExportService.java:37-41`).

## Findings

- F1 No workshop header: row 0 is the column header only (`ExportService.java:222-228`).
- F2 No totals row in Órdenes, Cobros or Presupuestos.
- F3 Raw enum names shown to users: Estado (`:120`), Estado de pago (`:127`), Método (`:164`), Tipo (`:185`)
  print `EN_REPARACION`, `PARCIAL`, etc.
- F4 Cancelled repairs carry their computed Total like any other order (`:109`); a sum would overstate money.
- F5 Órdenes has no guaranteed order (`ReparacionRepository.findAllByTallerId` has no ORDER BY).
- F6 `nombre + " " + apellido` and `marca + " " + modelo` print "null" when a part is missing (`:114`, `:116`).
- F7 Whole history only; a large shop hits the 50,000-row cap with a generic capacity error.
- F8 Possible N+1: `calcularTotal()` walks repuestos per order; cobro/presupuesto rows load their reparación lazily.
- F9 Formula guard checks only the first character (`:362-367`); leading whitespace before `=` is not covered.
  Low risk (cells are strings), but cheap to close.
- F10 Dashboard button shows for a restricted workshop and only fails on the next page; no visible reason.
- F11 The 403 copy lumps together employee, unverified email and expired session (`AccountExportPage.tsx:32`).
- F12 Test gaps: header/footer content, currency format string, filename, cancelled/annulled handling, row order.
- Note only: the download rate limit is in-memory per JVM; fine while Railway runs one instance.

## Decisions

- D1 (owner, "1"): the owner picks the period when downloading: "Este mes" (default), "Mes anterior" or
  "Todo el historial". Órdenes filter by fecha de ingreso, Cobros and Presupuestos by their date; Clientes always
  export in full. Months follow the Argentine business calendar.
- D2 (owner, "1"): cancelled and abandoned orders stay in the sheet with a readable state ("Cancelado",
  "Abandonado", the same labels the app shows) but are left out of the totals row.

Implementation choices (parent, no product impact):
- API: optional query parameter `periodo` = `MES_ACTUAL` | `MES_ANTERIOR` | `TODO` on `POST /api/export/excel`.
  A missing parameter means `TODO`, so the frontend still in production during the deploy window keeps working.
- Totals are values computed in Java (not formulas), in a labelled row below the data and outside the autofilter
  range. Órdenes: Total, Cobrado, Pendiente de cobro, Excedente without CANCELADO/ABANDONADO. Cobros: Monto
  without annulled cobros. Presupuestos: no totals (a budget is not money received).
- Workshop header rows above the column header: workshop name, generation date and time, and the period.

## Tasks

- [x] T1 Backend: report content fixes (F1-F6, F8, F9, F12) plus the decisions. Route: delegated writer (2+ non-trivial files).
  - `336a992` feat(export). Contract: `POST /api/export/excel?periodo=MES_ACTUAL|MES_ANTERIOR|TODO`, missing = TODO,
    anything else 400 `SOLICITUD_INVALIDA` before the proof is spent. Filenames `ordenfix-export-2026-12.xlsx` and
    `ordenfix-export-historial-2026-12-18.xlsx`. Rows 0-2 workshop header, row 3 column header (frozen, filtered),
    blank row then totals: Órdenes "Total (sin canceladas ni abandonadas)", Cobros "Total cobrado (sin anulados)".
    Spanish labels, Órdenes by fecha de ingreso then id, null-safe names, fetch joins, whitespace formula guard.
  - Follow-up (parent, inline): order states use the app labels ("Cancelado", "Abandonado") instead of a feminine
    variant, so the column does not mix genders. RED: ExportServiceTest 2 failures; GREEN: export tests exit 0.
  - Checks: writer RED 68 tests / 9 failures / 12 errors, GREEN focused classes; `./mvnw clean verify -Pit-fast`
    BUILD SUCCESS, unit 2286, IT 766, 0 failures (10 pre-existing skips).
- [x] T2 Frontend: button and page states (F10, F11) plus the decisions. Route: delegated writer.
  - Frontend `7d81900` feat(export): radio group "Período del reporte" (Este mes default, Mes anterior, Todo el
    historial; months in Argentine time), the period is locked when the password modal opens and shown in its title,
    a visible line on what the report contains, 400/423 messages, Dashboard button disabled with a visible reason
    when restricted or the email is unverified (normally unreachable: route guards redirect first).
  - F11: the backend returns one code (`EXPORTACION_NO_PERMITIDA`) for employee and unverified email, so one clearer
    403 message instead of separate ones.
  - Checks: writer RED then GREEN per file; full vitest 181 files / 2019 tests, `tsc -b`, eslint, build clean.
    Parent spot check: the 5 export test files, 60/60.
- [x] T3 Full checks, e2e, hands-on on the local stack (open the file), deploy with the owner's go-ahead.
  - Deploy 2026-12-18 with the owner's go-ahead: backend `main` at `2148337`, Railway deployment success (previous one
    inactive), health UP; then frontend `main` at `7d81900`, Vercel deployment success, the production
    `AccountExportPage` chunk contains "Período del reporte". Not checked in production: a real download (needs the
    owner's password).
  - E2E `scripts/e2e-docker.sh`: 176 passed, 1 flaky (`navigation-mobile.spec.ts:84` on mobile-webkit, unrelated and
    flaky in earlier reviews), exit 0. `npm run test:e2e:export-real` not run: it needs local Playwright browsers.
  - Hands-on (local stack, DB `ordenfix_seguimiento`): real download with `periodo=MES_ACTUAL` returned 200 and
    `ordenfix-export-2026-12.xlsx`; contents read back: workshop name, "Generado el 18/12/2026 17:30", "Período:
    diciembre 2026", Spanish labels, totals rows; `periodo=BOGUS` returned 400 `SOLICITUD_INVALIDA`. After 5 password
    confirmations in 15 minutes the next ones returned 429, as designed. UI: radio group with "Este mes (diciembre
    2026)" selected, the explanation line, and the modal title "Descargar reporte Excel · noviembre 2026" after
    choosing the previous month.
  - Local note: only `DESCARGAR_EXPORTACION` proofs work locally; `EXPORTAR` (ZIP) answers 503 because
    `exports.jobs.enabled` is off.
