# Workshop name

**Objective:** the owner changes the workshop name from Cuenta. Until now it was fixed at registration.
**Scope:** `PATCH /api/taller/nombre` (owner only) and a form in Cuenta. No migration. Branch `feat/nombre-taller` in both
repositories, from `main`, independent of `feat/explicar-diferencias`.
**Rules:** 1 to 120 characters, as in the registration; line breaks and control characters become a space; names may repeat
between workshops; refused while the workshop is closing (423). Links already sent show the new name.
**TDD:** on. Runner: `./mvnw` (server), Vitest (web).

- [x] T1 Server: rename endpoint, flow tests.
- [x] T2 Server: editing the name or the phone took the order counter back when an order was created at the same moment, so
  the next order repeated its number. Live since the phone edit (`52af233`). The edit now locks the workshop first.
  RED: counter 0 instead of 41 for both fields; GREEN after the lock (`TallerDatosConcurrencyIT`, PostgreSQL).
- [x] T3 Web: form in Cuenta, owner only; the open summaries refresh.
- [ ] T4 Owner looks at the screen.
- [ ] T5 Full server and web suites, then ask to publish: server first, then web.

**Observed (2026-12-31):** server focused 25 unit/flow and 2 PostgreSQL tests; web 73 focused tests, types and lint. By hand
on a local copy: rename seen in the header, Cuenta and the public tracking link.
**Next step:** T4.
