# Module review: Usuarios y empleados

## Objective

Make employee management, sign-in identity and the personal account correct, safe and self-explanatory:
one email is one account whatever its capitalization, no request answers 500 for a valid-looking input,
deactivating someone really ends their sessions, and the ADMIN can fix a mistake without support.

Branches: `review/usuarios` in both repos, cut from `main` (backend f53a404, frontend 241bbef).
Engram mirror `odd/usuarios/tasks`: pending (Engram tools unavailable in the 2026-12-18 session).

## Module map (two delegated read-only mappers, 2026-12-18)

Backend (`src/main/java/.../mvgrreparacionesbackend`):
- Roles are only `ADMIN` (the titular, one per workshop, V26 partial unique index) and `USER` (employee).
  "Técnico" is any user set in `reparaciones.tecnico_id`; only the ADMIN assigns (`ReparacionCampos:47`).
- `User`: `email` globally unique (V1, case-sensitive), `username` ≤ 50 not unique, `active`,
  `emailVerificado`, `tokenVersion`, `taller`. No audit fields, no phone.
- `UsuarioController` (`/api/usuarios`, ADMIN only): POST create (ADMIN sets the initial password, role
  forced to USER, verification email sent after commit), GET list (no paging), GET one, PATCH
  `{active}` (role immutable, cannot deactivate yourself). No delete, no edit of name or email.
- `GET /api/perfil` (any role), `POST /api/cuenta/baja-acceso` (USER leaves the workshop, bumps
  `tokenVersion`). Passwords change only through "olvidé mi contraseña" by email.
- Employees must verify their email before operating (`JwtFilter:81-90`).
- FREE: only the titular (402 `EMPLEADOS_PLAN_FREE` on create; 403 `PLAN_FREE_SOLO_TITULAR` at sign-in).
  PRO: no employee limit.

Frontend (`src/`): `UsuariosPage.tsx` (list, status pill toggles active, plan notice),
`UsuarioFormModal.tsx` (name, email, password ≥ 6), `AccountPage.tsx` (read-only account data),
`AccountMenu.tsx`, `AccountAccessExitPage.tsx` (employee leaves), `LoginPage.tsx` (titular-only notice).
Roles in the frontend: `'ADMIN' | 'USER'`; "Empleados" nav is `adminOnly`.

## Findings

Confirmed in code (RED tests will prove the behavior):
- U1 Emails are not normalized anywhere in the backend (create, register, login, reset, verification
  resend; `UsuarioRepository` `existsByEmail`/`findByEmail` exact; V1 `UNIQUE` is case-sensitive).
  `Juan@x.com` and `juan@x.com` can be two accounts, and signing in with a different capitalization
  fails.
- U2 Passwords longer than 72 bytes answer 500. Spring Security 7.0.5 `BCrypt` throws
  `IllegalArgumentException("password cannot be more than 72 bytes")`, and the DTOs allow 100
  characters (`CrearUsuarioRequestDTO:26`, `RegisterRequestDto:21`, `ResetPasswordRequestDto:8`);
  the generic handler answers 500.
- U3 Deactivation by the ADMIN does not bump `tokenVersion` (`UsuarioService:106-108`), unlike
  baja-acceso. The block is immediate while inactive, but if the ADMIN reactivates within 30 minutes the
  old token works again.
- U4 "Ya existe una cuenta con ese email." (`UsuarioService:49`) tells any ADMIN that an email is
  registered in another workshop.
- U5 A mistake cannot be fixed: name and email are not editable and there is no delete. A wrong email
  keeps the address taken, the employee can never verify, and the ADMIN cannot resend the verification
  from the app.
- U6 No password change while signed in, for anyone. The ADMIN knows the employee's initial password and
  has no way to reset it.
- U7 Stale comment `User.java:40` ("verificación suave") contradicts the hard block in `JwtFilter`.
- U8 To verify: `WorkshopClosureReauthenticationService:192` and `ExportReauthenticationService:199` look
  up by email; check they reject an old `tokenVersion`.
- Accepted: employees can read datos-cobro and the QR (`RolTests:178`, on purpose). No audit of who
  deactivated whom (low, not in this review).

Frontend:
- UF1 Tapping the status pill deactivates an employee at once, with no confirmation
  (`UsuariosPage.tsx:117`).
- UF2 Your own pill is disabled with only a `title` (no `BotonConMotivo`), invisible on touch and to
  screen readers.
- UF3 The pill shows the state ("Activo") but acts as the action, without an accessible name; the toast
  says "Empleado actualizado" for both directions.
- UF4 `isPending` is shared: every pill locks while one row saves, without showing which.
- UF5 Create errors have no code mapping; the raw server message is shown.
- UF6 The same role has four names: "Administrador titular", "Titular del taller", "Administrador",
  "Empleado". The form field "Usuario" is really the person's name.
- UF7 "(vos)" compares emails, not ids (`UsuariosPage.tsx:78`).
- UF8 "Verificación de email no disponible" is unclear; there is no resend action for the ADMIN.
- UF9 `AccountPage` is read-only: no name edit, no password change (ties to U6).
- UF10 Password rules: min 6, max 100 in the forms; must match U2 (max 72 bytes).
- Accepted: no route-level role guard; `/usuarios` shows "Solo para administradores" to employees.

- U4 accepted: public registration (`LegacyRegistrationAccountWriter:56`) already tells anyone that an
  email is taken, so hiding it from an authenticated ADMIN gains nothing. It gets a code (`EMAIL_EN_USO`)
  so the frontend can show a clear message.

## Decisions

- D1 (owner, 2026-12-18: "1"). Employees join by email invitation: the ADMIN enters name and email, the
  employee opens a link and chooses their own password, and opening it verifies the email. A wrong email
  is fixed by correcting it and sending the invitation again.

## Design (Claude's defaults, not owner decisions)

- Invitation reuses `users` and `auth_tokens`: new `TipoAuthToken.INVITACION`, 7 days
  (`cuenta.invitacion-horas`, default 168), single use, SHA-256 hash like the others. The employee row is
  created at invite time with an unusable random password hash and `emailVerificado=false`, so it counts
  as "pending" and cannot sign in.
- Pending = `emailVerificado=false`. This also covers employees created before invitations; the ADMIN can
  send them an invitation, which replaces any password the ADMIN chose.
- `POST /api/auth/invitacion/aceptar {token, nuevaPassword}` (public): sets the password, verifies the
  email, bumps `tokenVersion`, burns the token. Expired, used or unknown tokens answer one neutral 400
  `INVITACION_INVALIDA`.
- ADMIN, only on a pending employee: `POST /api/usuarios/{id}/invitacion` (send again; previous
  invitation tokens stop working) and email correction in `PATCH /api/usuarios/{id}`. Name is editable
  for any employee. No delete: an employee with history is deactivated.
- Signed-in user: `PATCH /api/perfil {username}` and `POST /api/cuenta/password {passwordActual,
  nuevaPassword}`; the password change bumps `tokenVersion` and returns a fresh session so other sessions
  end and this one continues.
- Emails are trimmed and lower-cased at every entry point. Migration V56 aborts with a clear message if
  two users differ only by case or spaces, lower-cases the rest and adds `CHECK (email = lower(email))`.
  Before deploying, the owner runs the duplicate query in Railway (it is in the migration header).
- Passwords: 6 to 72 bytes (UTF-8) everywhere; longer answers 400 `PASSWORD_DEMASIADO_LARGA`, never 500.
- Deactivation by the ADMIN bumps `tokenVersion`.

## Working setup

- TDD on, as in the previous reviews (source: the module-review method). Runners: backend `./mvnw` with
  JDK 21 (`JAVA_HOME=~/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home`), frontend
  `npx vitest run`, e2e `scripts/e2e-docker.sh`.
- Delivery: as in the previous module reviews, work-unit commits on `review/usuarios` in each repo,
  merged into `main` and pushed only after the owner's go-ahead. The forecast is above 400 lines, so each
  task below is its own slice.
- Gentle AI review: off for this module and the next one. The owner decided this on 2026-12-18 because
  the reviewer login failed; clone-local RDD was disabled in both repos (global stays on). Ordinary
  checks still run: tests, `verify`, e2e and hands-on.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers) and confirm U1–U3 in code.
- [x] T1 Owner decisions (D1).
- [x] T2 Backend fixes (TDD): U1 normalization and V56, U2 72-byte limit, U3 token on deactivation, U7
  comment, U8 check. Route: delegated writer. Commit `8fe9007`.
  - RED observed in `UsuariosIdentidadTests` (10 of 13) and `UsersEmailLowercaseMigrationIT` (2 of 2).
  - V56 pauses the V33/V38 closure triggers on `users` only around its UPDATE (a closed workshop
    otherwise refuses it, P0033). This needs the migration role to own `users`, as Flyway does.
  - U8: no gap. Both reauthentication services call `JwtUtils.validateToken`, which compares
    `tokenVersion`. Tokens issued before the deploy with a mixed-case email stop matching; those users sign in again.
  - `./mvnw clean verify -Pit-fast`: 2169 unit / 764 IT, 0 failures, 10 skipped. Parent spot check:
    `UsuariosIdentidadTests` 13/13.
  - Gentle AI: medium; declined 2026-12-18 when the owner turned reviews off.
- [x] T3 Frontend fixes on the current screens (TDD): UF1–UF8, UF10. Route: delegated writer, in
  parallel with T2 (different repo). Frontend commit `d9293ec`.
  - RED observed per test (UsuariosPage 13, UsuarioFormModal, errors, password, mutations, Register,
    ResetPassword, AccountPage, useSessionIdentity).
  - vitest 171 files / 1885 tests, typecheck, eslint `src e2e`, build OK. Parent spot check: UsuariosPage
    and UsuarioFormModal 28/28. Playwright not run yet.
  - Gentle AI: medium, granted 2026-12-18, but the reviewer could not run (expired `claude` login).
    Left unreviewed when the owner turned reviews off.
- [x] T4 Backend invitations, profile name and password change (TDD). Route: delegated writer, after T2.
  Commit `9a8b60e`.
  - RED observed: `UsuariosInvitacionTests` 19/19 and `CuentaPasswordYNombreTests` 7/9 failed before the
    code; GREEN 19/19 and 9/9. Rate-limit test for the two new routes added after the code (no RED).
  - `./mvnw clean verify -Pit-fast`: 2198 unit / 764 IT, 0 failures, 10 skipped.
  - No migration: `auth_tokens.tipo` has no CHECK (VARCHAR 30), so `INVITACION` needs no V57.
  - Decisions: `password` in `POST /api/usuarios` is optional; if a legacy client still sends it, the old
    path stays (ADMIN password + verification email), without it the employee is invited. Property is
    `cuenta.invitacion-horas=168` as in the design (other tokens use `auth.token.*`). Wrong current
    password is 400 `PASSWORD_ACTUAL_INCORRECTA` (a 401 would sign the user out). Resend needs an active
    pending employee (`USUARIO_NO_PENDIENTE`, `USUARIO_INACTIVO`); email change only on pending others
    (`EMAIL_NO_EDITABLE`). Invitation and password change share the `account` rate-limit quota per IP.
  - Gentle AI: off for this module (owner decision).
- [x] T5 Frontend invitation flow, accept page, pending state, Cuenta edits (TDD). Route: delegated
  writer, after T3 and T4. Frontend commits `2b3418c` and `a452989`.
  - The create form sends only `{username, email}`; pending rows read "Invitación pendiente" and show
    "Reenviar invitación" (it explains why when the employee is deactivated). An "Editar" modal edits the name and, while
    pending, the email. Public `/invitacion` page creates the password and sends the user to login.
  - Cuenta: "Tu nombre" (`PATCH /perfil`) and "Cambiar contraseña" (`POST /cuenta/password`, replaces the
    stored token). Both are hidden while the workshop is closing, because JwtFilter answers 423
    `CUENTA_EN_CIERRE` to them (`a452989`).
  - RED observed (10 files / 29 tests, then 1 for the restricted case). vitest 176 files / 1928 tests,
    typecheck, eslint `src e2e`, build OK. Parent spot check: AceptarInvitacionPage and UsuariosPage 29/29.
  - Gap: the e2e suite does not cover invite, resend or edit on Usuarios, because there are no mock handlers for them; hands-on covers them.
- [ ] T6 Full checks, e2e, hands-on on the local stack, deploy with the owner's go-ahead.
  - Hands-on (local stack on a fresh database, V56 applied, mail off; invitation tokens inserted by
    hand): inviting with a mixed-case email stores it lower-case; editing the email of a pending
    employee works; `/invitacion` creates the password and verifies the email; signing in with an
    upper-case email works; Cuenta name edit works; a wrong current password errors inline without
    signing out; the right one bumps `token_version` and keeps the session.
  - Found and fixed: badges overlapping on phones (`2efeb3e`, then `e01a8aa` puts badges on one line
    and actions on the next); accepting an invitation, or resetting the password, while another
    session is open left the user inside that session (`6c964d6`, `5af50cd`); the access-exit e2e
    looked for "Contraseña actual", which Cuenta now has (`4e741ac`).
  - With mail off, no invitation token is created and the toast still says it was sent; same
    as the existing verification and reset emails. Production has mail on.
  - Frontend: vitest 176 files / 1930 tests, typecheck, eslint, build OK. Docker e2e: 175 passed,
    2 flaky on mobile WebKit (board and navigation timing, unrelated; passed on retry); after
    `e01a8aa`, `mobile.spec.ts` 48/48.
  - Backend: `./mvnw clean verify -Pit-fast` green after T4 (2198 unit / 764 IT).
  - Before deploy: the owner runs the V56 duplicate query in Railway; backend first, then frontend.
